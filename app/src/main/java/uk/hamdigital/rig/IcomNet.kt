// The IC-705 over WiFi (no lead): Icom's network protocol - the one the RS-BA1 software and the radio's remote
// settings use - through FT8CN's implementation (MIT; package uk.hamdigital.icom). The radio sends its receive audio
// (12 kHz, 16-bit) and CI-V replies; the app sends CI-V commands, PTT and transmit audio. On the IC-705: MENU > SET >
// WLAN Set (connect it to the same WiFi as the phone, or use its own access point), and WLAN Set > Remote Settings >
// Network User1 for the user name and password; the radio's IP address is shown under WLAN Set > Connection Status.
//
// Keeping the link up (found on the air, 0.8.2):
//  - The app's traffic is pinned to the phone's WiFi network (bindProcessToNetwork). Android may route an app's
//    packets over mobile data, where the radio cannot be reached ("sendto failed: EPERM").
//  - The phone's WiFi is watched: when it drops the link waits; when it is back, the link is made again.
//  - A watchdog: the radio serves one remote session at a time and ignores a new one while an old one it was not told
//    about is still open, and FT8CN's code asks "are you ready" only once. So if the login has not succeeded within
//    10 s, or the radio has sent no CI-V for 8 s (60 s after a fresh login, while it lets go of an old session's CI-V
//    stream), the app logs out and tries again (5 s, then 10, 20, 30 s apart).
//  - Nothing is sent on the CI-V or audio stream before the radio has given its port (0.8.4): an early send failed
//    with EINVAL and FT8CN's code then closed the whole connection.
//  - Logging out properly (disconnect) when the app is closed, so the radio is not left with a stale session.
package uk.hamdigital.rig

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import uk.hamdigital.audio.AudioIn
import uk.hamdigital.audio.GatewayAudioReceiver
import uk.hamdigital.icom.IComWifiRig
import uk.hamdigital.tailnet.Tailnet
import uk.hamdigital.icom.IcomCivUdp
import uk.hamdigital.icom.IcomUdpBase
import uk.hamdigital.icom.WifiRig
import java.net.Inet4Address
import java.net.InetAddress
import java.util.Timer
import java.util.TimerTask
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.schedule

private fun IcomUdpBase?.recoveryCheckpoint(innerSeq: Short = 0): IcomStreamCheckpoint? {
    val udp = this ?: return null
    if (udp.localId == 0 || udp.remoteId == 0 || udp.localPort !in 1..65535 || udp.rigPort !in 1..65535) return null
    return IcomStreamCheckpoint(udp.localId, udp.remoteId, udp.localPort, udp.rigPort, udp.trackedSeq, innerSeq)
}

internal enum class NetworkRoutePreference { DEFAULT, WIFI }

internal fun suppressBackgroundWatchdog(
    background: Boolean,
    hasRig: Boolean,
    loggedIn: Boolean,
    lastTransientErrorMs: Long,
    nowMs: Long,
    windowMs: Long = 30_000L,
): Boolean = background && hasRig && loggedIn && lastTransientErrorMs > 0L &&
    nowMs - lastTransientErrorMs < windowMs

internal fun transientBackgroundNetworkError(background: Boolean, message: String?): Boolean {
    if (!background || message.isNullOrBlank()) return false
    val lower = message.lowercase()
    return lower.contains("eperm") || lower.contains("operation not permitted") ||
        lower.contains("enetunreach") || lower.contains("network is unreachable") ||
        lower.contains("ehostunreach") || lower.contains("no route to host")
}

internal fun chooseNetworkRoute(local: Boolean, onVpn: Boolean, hasWifi: Boolean, hasDefault: Boolean, tryAlternate: Boolean): NetworkRoutePreference =
    when {
        !hasDefault -> NetworkRoutePreference.WIFI
        !local || onVpn -> NetworkRoutePreference.DEFAULT
        tryAlternate && hasWifi -> NetworkRoutePreference.DEFAULT
        hasWifi -> NetworkRoutePreference.WIFI
        else -> NetworkRoutePreference.DEFAULT
    }

internal fun usableDetectedCivAddress(known: Boolean, address: Int): Boolean =
    known && address in 1..0xFE

internal enum class ReceiveAction { NORMAL, PROBE, WAIT, RECONNECT }

/** Give a transient receive gap a chance to clear without discarding the radio's single login. */
internal fun receiveAction(now: Long, lastAudio: Long, transmitting: Boolean, probing: Boolean): ReceiveAction = when {
    lastAudio <= 0L || now - lastAudio <= 3_000L -> ReceiveAction.NORMAL
    transmitting || now - lastAudio >= 8_000L -> ReceiveAction.RECONNECT
    probing -> ReceiveAction.WAIT
    else -> ReceiveAction.PROBE
}

/** Leave bandwidth for the normal polls when a previously active stream falls behind. */
internal fun memoryLinkReady(now: Long, lastAudio: Long, lastControl: Long): Boolean =
    lastControl > 0L && now - lastControl <= 1_500L && (lastAudio <= 0L || now - lastAudio <= 1_000L)

object IcomNet {
    private const val TAG = "IcomNet"                 // logcat tag
    @Volatile var rig: IComWifiRig? = null; private set // the connection, while open
    @Volatile internal var voiceInput: NetworkVoiceInput? = null
        private set
    internal val voiceStatus = MutableStateFlow<VoiceInputStatus?>(null)

    internal fun acceptVoiceInput(data: List<Int>) {
        val session = voiceInput ?: return
        session.accept(data)
        if (voiceInput === session) voiceStatus.value = session.status
    }

    private fun detachVoiceInput(): NetworkVoiceInput? {
        val old = voiceInput
        voiceInput = null
        voiceStatus.value = null
        return old
    }

    internal fun releaseVoiceInput(session: NetworkVoiceInput? = voiceInput, token: Long? = null) {
        session ?: return
        session.release(token)
        if (voiceInput === session) voiceStatus.value = session.status
    }

    private val gatewayReceivers = java.util.concurrent.ConcurrentHashMap<IComWifiRig, GatewayAudioReceiver>()
    val status = MutableStateFlow("")                 // what is happening
    val scope get() = Ic705.scopeStream.frames
    fun scopeFresh(): Boolean = Ic705.scopeStream.fresh()
    /** CI-V round-trip latency in milliseconds; -1 until the first reply. */
    val latencyMs = MutableStateFlow(-1L)
    @Volatile private var civQueryNs = 0L
    val loginState = MutableStateFlow(false)
    // A retry still owns the selected route. Do not change transports until logout has finished.
    internal enum class RouteUse { IDLE, ACTIVE, RELEASING }
    internal val routeUse = MutableStateFlow(RouteUse.IDLE)
    /** The generation whose credentials were accepted; it may still be waiting for the CI-V/audio transport. */
    val authAcceptedGeneration = MutableStateFlow(0L)
    /** The generation whose current target has completed the full transport login. */
    val authenticatedGeneration = MutableStateFlow(0L)
    @Volatile var loggedIn = false; private set       // the radio accepted us

    private data class Target(val ip: String, val port: Int, val user: String, val password: String,
                              val civPort: Int, val audioPort: Int, val generation: Long,
                              val gatewayMode: Boolean, val embedded: Boolean)
    private data class ResolvedTarget(
        val endpoint: String,
        val local: Boolean,
        val resolved: Boolean = true,
        val address: InetAddress? = null,
        val network: Network? = null,
    )
    @Volatile private var target: Target? = null      // what to stay connected to (null: not wanted)
    @Volatile private var wifi: Network? = null       // the phone's WiFi network, while up
    @Volatile private var startedMs = 0L              // when this connection attempt began
    @Volatile private var lastCivMs = 0L              // when the radio last sent CI-V (or, before any, when we logged in)
    @Volatile private var probingAudio = false
    @Volatile private var civSeen = false
    @Volatile private var authSucceeded = false
    @Volatile private var authSucceededMs = 0L
    @Volatile private var retries = 0                 // failed attempts in a row (for the back-off)
    @Volatile private var retryPaused = false         // credentials rejected: wait for the user to edit them
    @Volatile private var autoLoginSuppressed = false
    @Volatile private var nextTryMs = 0L              // when the next attempt may start
    private var watchdog: Timer? = null               // checks the link every 2 s
    private var cm: ConnectivityManager? = null
    @Volatile private var callbackOn = false                    // WiFi callback registered
    private val lifecycleLock = Any()
    private val pttLock = Any()
    @Volatile private var closing = true
    @Volatile private var activeLocal = false
    @Volatile private var activeRouteUsesWifi = false
    @Volatile private var activeNetwork: Network? = null
    @Volatile private var activeAddress: InetAddress? = null
    private val routeEpoch = AtomicLong(0L)
    @Volatile private var mobileNetwork: Network? = null
    @Volatile private var vpnNetwork: Network? = null
    private val networkCallbackLock = Any()
    private val networkCallbacks = ArrayList<ConnectivityManager.NetworkCallback>()
    @Volatile private var authRetryNotBeforeMs = 0L
    private val dnsExecutor = java.util.concurrent.ThreadPoolExecutor(
        0, 4, 30L, TimeUnit.SECONDS, java.util.concurrent.SynchronousQueue(),
        { runnable -> Thread(runnable, "icom-dns").apply { isDaemon = true } },
        java.util.concurrent.ThreadPoolExecutor.AbortPolicy(),
    )
    @Volatile private var pttRequested = false
    @Volatile private var pttRequestedAtMs = 0L
    @Volatile private var pttAuthorizedUntilMs = 0L
    @Volatile private var powerOnAfterLogin = false
    @Volatile private var powerWakeDeadlineMs = 0L
    private val powerWakeRun = AtomicLong(0L)
    @Volatile private var appBackground = false
    @Volatile private var resumeProbeDeadlineMs = 0L
    @Volatile private var backgroundTransportErrorMs = 0L
    private var pttSafety: Timer? = null
    @Volatile private var appContext: Context? = null
    private val connectionGeneration = AtomicLong(0L)
    private val openingGeneration = AtomicLong(0L)
    @Volatile private var pendingOpen = false

    /** Stay connected to the radio (connecting now, and again whenever the link is lost). */
    fun connect(ctx: Context, ip: String, port: Int, user: String, password: String,
                civPort: Int = 50002, audioPort: Int = 50003, powerOn: Boolean = false,
                modelId: String = uk.hamdigital.core.RigModels.AUTO): Long {
        if (ip.isBlank()) { status.value = "请输入电台的 IP 地址或域名"; return 0L }
        val embedded = Tailnet.enabled(ctx)
        if (embedded && Tailnet.signedOut(ctx)) {
            status.value = "请先在连接页登录内置 Tailscale"
            return 0L
        }
        appContext = ctx.applicationContext
        if (!Ic705.configureModel(modelId, Ic705.civAddress)) {
            status.value = "上一会话仍在释放，请稍候再登录"
            return 0L
        }
        autoLoginSuppressed = false
        val generation = connectionGeneration.incrementAndGet()
        val oldRig = synchronized(pttLock) {
            closing = true
            pttRequested = false
            rig
        }
        // Invalidate old callbacks before the potentially slow stop/unkey path.
        // Do not hold pttLock while stopping the stream: PTT start takes streamLock then pttLock.
        uk.hamdigital.audio.VoiceTx.stop()
        uk.hamdigital.core.TxControl.stopAll()
        closeAllGatewayReceivers()
        if (oldRig != null) {
            synchronized(pttLock) {
                if (rig === oldRig) {
                    repeat(4) { runCatching { oldRig.quickUnkey() } }
                    Ic705.pttReleaseSent()
                }
            }
        }
        powerWakeRun.incrementAndGet()
        powerOnAfterLogin = powerOn
        loggedIn = false
        loginState.value = false
        authAcceptedGeneration.value = 0L
        authenticatedGeneration.value = 0L
        authSucceeded = false
        authSucceededMs = 0L
        latencyMs.value = -1L
        civQueryNs = 0L
        activeNetwork = null
        activeAddress = null
        routeEpoch.incrementAndGet()
        val gateway = uk.hamdigital.core.RigModels.requiresGateway(modelId)
        val effective = effectiveIcomPorts(modelId, port, civPort, audioPort)
        target = Target(ip.trim(), effective.control, user, password, effective.serial, effective.audio, generation, gateway, embedded)
        routeUse.value = RouteUse.ACTIVE
        if (embedded) status.value = "正在检查内置 Tailscale 节点和路由…"
        retries = 0; nextTryMs = 0; retryPaused = false
        pendingOpen = false
        authRetryNotBeforeMs = 0L
        uk.hamdigital.RadioService.linkTargetChanged(true)
        watchWifi(ctx.applicationContext)
        Thread({ open() }, "icom-open").start()
        if (watchdog == null) {
            val timer = Timer("icom-watchdog", true)
            watchdog = timer
            fun next(): Unit = timer.schedule(object : TimerTask() {
                override fun run() {
                    try { check() } finally { if (watchdog === timer) next() }
                }
            }, 2000)
            next()
        }
        if (pttSafety == null) {
            val timer = Timer("ptt-safety", true)
            pttSafety = timer
            fun next(): Unit = timer.schedule(object : TimerTask() {
                override fun run() {
                    try { forceUnkeyIfIdle() } finally { if (pttSafety === timer) next() }
                }
            }, 300)
            next()
        }
        return generation
    }

    fun suppressAutoLogin() { autoLoginSuppressed = true }
    fun allowAutoLogin() { autoLoginSuppressed = false }
    fun autoLoginAllowed(): Boolean = !autoLoginSuppressed
    fun hasActiveTarget(): Boolean = target != null

    /** Snapshot of the actual transport, independent of the selected profile. Never expose its password. */
    internal fun <T> readTarget(select: (Long, String, String, Int, Int, Int, Boolean) -> T): T? {
        val t = target ?: return null
        if (t.generation != connectionGeneration.get()) return null
        return select(t.generation, t.ip, t.user, t.port, t.civPort, t.audioPort, t.gatewayMode)
    }

    fun syncCivAddress(address: Int) {
        if (!loggedIn) {
            Ic705.civAddress = address and 0xFF
            rig?.controlUdp?.civUdp?.setCivAddress(address and 0xFF)
        }
    }

    /** Stop: log out and do not reconnect. [then] runs once the logout has been sent - stop the background service only
     *  then, or Android cuts the app off the network before the radio hears it leave (0.8.5). */
    fun disconnect(then: (() -> Unit)? = null) {
        uk.hamdigital.core.PttLock.lock()
        // Close the login gate before a trailing audio packet can claim this session again.
        synchronized(pttLock) {
            closing = true
            loggedIn = false
            loginState.value = false
        }
        powerOnAfterLogin = false
        activeNetwork = null
        activeRouteUsesWifi = false
        activeLocal = false
        powerWakeRun.incrementAndGet()
        authAcceptedGeneration.value = 0L
        authenticatedGeneration.value = 0L
        val generation = target?.generation
        watchdog?.cancel()
        watchdog = null
        pttSafety?.cancel()
        pttSafety = null
        openingGeneration.set(0L)
        uk.hamdigital.RadioService.linkTargetChanged(false)
        forceUnkey()
        Ic705.netConnected(false, "WiFi 连接已关闭")
        close("WiFi 连接已关闭", { then?.invoke() }, generation, stop = true)
    }

    private fun isPrivateAddress(address: InetAddress): Boolean {
        if (address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress) return true
        val bytes = address.address
        return when (bytes.size) {
            4 -> (bytes[0].toInt() and 0xff) == 100 && (bytes[1].toInt() and 0xff) in 64..127
            16 -> ((bytes[0].toInt() and 0xfe) == 0xfc)
            else -> false
        }
    }

    private fun isIpLiteral(value: String): Boolean {
        if (value.contains(':')) return true
        val parts = value.split('.')
        return parts.size == 4 && parts.all { part ->
            part.isNotEmpty() && part.all(Char::isDigit) && part.toIntOrNull() in 0..255
        }
    }

    private fun networkCaps(network: Network?): NetworkCapabilities? =
        network?.let { cm?.getNetworkCapabilities(it) }

    private fun isNetworkVisible(network: Network): Boolean = networkCaps(network) != null

    private fun isWifiNetwork(network: Network?): Boolean =
        networkCaps(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true

    private fun isCellularNetwork(network: Network?): Boolean =
        networkCaps(network)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true

    private fun isVpnNetwork(network: Network?): Boolean =
        networkCaps(network)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true

    private fun routeMatches(network: Network, address: InetAddress): Boolean {
        val properties = cm?.getLinkProperties(network) ?: return false
        return runCatching { properties.routes.any { it.matches(address) } }.getOrDefault(false)
    }

    private fun candidateNetworks(localHint: Boolean): List<Network> {
        val all = LinkedHashSet<Network>()
        val default = cm?.activeNetwork
        listOfNotNull(vpnNetwork, wifi, mobileNetwork, default).forEach { all += it }
        runCatching { cm?.allNetworks?.forEach { all += it } }
        return all.filter(::isNetworkVisible).sortedBy { network ->
            when {
                localHint && isVpnNetwork(network) -> 0
                localHint && isWifiNetwork(network) -> 1
                !localHint && network == default -> 0
                !localHint && isVpnNetwork(network) -> 1
                !localHint && isCellularNetwork(network) -> 2
                !localHint && isWifiNetwork(network) -> 3
                network == default -> 4
                else -> 5
            }
        }
    }

    private fun chooseNetworkForAddress(address: InetAddress, preferred: Network? = null): Network? {
        val visible = candidateNetworks(isPrivateAddress(address))
        val ordered = buildList {
            preferred?.takeIf { it in visible }?.let(::add)
            addAll(visible)
        }.distinct()
        val matching = ordered.filter { routeMatches(it, address) }
        if (isPrivateAddress(address)) {
            return matching.firstOrNull(::isVpnNetwork)
                ?: matching.firstOrNull(::isWifiNetwork)
                ?: ordered.firstOrNull(::isVpnNetwork)
                ?: ordered.firstOrNull(::isWifiNetwork)
        }
        val default = cm?.activeNetwork
        return matching.firstOrNull { it == default }
            ?: matching.firstOrNull(::isVpnNetwork)
            ?: matching.firstOrNull(::isCellularNetwork)
            ?: matching.firstOrNull(::isWifiNetwork)
            ?: (default?.takeIf(::isNetworkVisible))
            ?: ordered.firstOrNull(::isVpnNetwork)
            ?: ordered.firstOrNull(::isCellularNetwork)
            ?: ordered.firstOrNull(::isWifiNetwork)
    }

    private fun resolveOnNetwork(host: String, network: Network?, timeoutMs: Long = 1500L): List<InetAddress>? {
        val task = try {
            dnsExecutor.submit<List<InetAddress>> {
                if (network != null) network.getAllByName(host).toList()
                else InetAddress.getAllByName(host).toList()
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            return null
        }
        return try {
            task.get(timeoutMs.coerceAtLeast(250L), TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            task.cancel(true)
            null
        }
    }

    private fun resolveTarget(host: String, preferredNetwork: Network? = null): ResolvedTarget {
        val raw = host.trim().removePrefix("[").removeSuffix("]")
        val h = raw.lowercase()
        val localName = h == "localhost" || h.endsWith(".local")
        if (isIpLiteral(h)) {
            runCatching { InetAddress.getByName(h) }.getOrNull()?.let { direct ->
                return ResolvedTarget(
                    direct.hostAddress ?: h,
                    isPrivateAddress(direct),
                    address = direct,
                    network = chooseNetworkForAddress(direct, preferredNetwork),
                )
            }
        }

        val networks = buildList {
            preferredNetwork?.let(::add)
            addAll(candidateNetworks(localName))
        }.distinct()
        val deadline = System.currentTimeMillis() + 2_500L
        for (network in networks) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0L) break
            val addresses = resolveOnNetwork(h, network, minOf(1_500L, remaining)) ?: continue
            val ipv4 = addresses.filterIsInstance<Inet4Address>()
            val selected = ipv4.firstOrNull(::isPrivateAddress) ?: ipv4.firstOrNull() ?: addresses.firstOrNull() ?: continue
            return ResolvedTarget(
                selected.hostAddress ?: h,
                localName || isPrivateAddress(selected),
                address = selected,
                network = chooseNetworkForAddress(selected, network),
            )
        }
        val fallbackRemaining = deadline - System.currentTimeMillis()
        val fallback = if (fallbackRemaining > 0L) resolveOnNetwork(h, null, minOf(1_500L, fallbackRemaining)) else null
        val selected = fallback?.filterIsInstance<Inet4Address>()?.firstOrNull() ?: fallback?.firstOrNull()
        return if (selected != null) {
            ResolvedTarget(
                selected.hostAddress ?: h,
                localName || isPrivateAddress(selected),
                address = selected,
                network = chooseNetworkForAddress(selected),
            )
        } else {
            ResolvedTarget(h, localName, resolved = false)
        }
    }

    private fun routeName(network: Network?): String = when {
        network == null -> "可用网络"
        isVpnNetwork(network) -> "VPN"
        network == wifi || isWifiNetwork(network) -> "Wi-Fi"
        network == mobileNetwork || isCellularNetwork(network) -> "4G/5G"
        else -> "默认网络"
    }

    private fun watchWifi(app: Context) {
        val c = app.getSystemService(ConnectivityManager::class.java) ?: return
        synchronized(networkCallbackLock) {
            if (callbackOn) return
            cm = c
            if (!registerNetworkCallbacks(c)) {
                status.value = "网络状态监听注册失败，将继续定时重试"
                return
            }
            callbackOn = true
        }
    }

    private fun registerNetworkCallbacks(c: ConnectivityManager): Boolean {
        return try {
            // A WiFi network without internet is still useful for a radio LAN. Requesting it explicitly
            // prevents Android from dropping it in favour of mobile data.
            val wifiRequest = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val wifiCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    wifi = network
                    onNetworkRoutePossiblyChanged(network)
                }
                override fun onLost(network: Network) {
                    if (wifi == network) wifi = null
                    if (activeNetwork == network) restartProvisionalAttempt("Wi-Fi 已断开，正在切换线路")
                }
            }
            c.requestNetwork(wifiRequest, wifiCallback)
            networkCallbacks += wifiCallback

            val mobileRequest = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR).build()
            val mobileCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    mobileNetwork = network
                    if (wifi == null || activeNetwork == network) onNetworkRoutePossiblyChanged(network)
                }
                override fun onLost(network: Network) {
                    if (mobileNetwork == network) mobileNetwork = null
                    if (activeNetwork == network) restartProvisionalAttempt("4G/5G 已断开，正在切换线路")
                }
            }
            c.requestNetwork(mobileRequest, mobileCallback)
            networkCallbacks += mobileCallback

            val vpnRequest = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_VPN).build()
            val vpnCallback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    vpnNetwork = network
                    onNetworkRoutePossiblyChanged(network)
                }
                override fun onLost(network: Network) {
                    if (vpnNetwork == network) vpnNetwork = null
                    if (activeNetwork == network) restartProvisionalAttempt("VPN 已断开，正在切换线路")
                }
            }
            c.requestNetwork(vpnRequest, vpnCallback)
            networkCallbacks += vpnCallback

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val defaultCallback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        onNetworkRoutePossiblyChanged(network)
                    }
                    override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                        onNetworkRoutePossiblyChanged(network)
                    }
                    override fun onLost(network: Network) {
                        if (activeNetwork == network) restartProvisionalAttempt("默认网络已断开，正在切换线路")
                    }
                }
                c.registerDefaultNetworkCallback(defaultCallback)
                networkCallbacks += defaultCallback
            }
            true
        } catch (error: Exception) {
            Log.w(TAG, "network callback registration failed", error)
            networkCallbacks.forEach { runCatching { c.unregisterNetworkCallback(it) } }
            networkCallbacks.clear()
            callbackOn = false
            false
        }
    }

    private fun onNetworkRoutePossiblyChanged(network: Network) {
        if (target?.embedded != false || loggedIn) return
        val address = activeAddress
        if (address != null) {
            if (chooseNetworkForAddress(address) == activeNetwork) return
            routeEpoch.incrementAndGet()
            restartProvisionalAttempt("网络已变化，立即切换线路")
            return
        }
        if (activeNetwork == network && (openingGeneration.get() != 0L || rig != null)) return
        routeEpoch.incrementAndGet()
        restartProvisionalAttempt("网络已变化，立即切换线路")
    }

    private fun kickOpenNow() {
        val t = target ?: return
        if (loggedIn || retryPaused) return
        if (System.currentTimeMillis() < authRetryNotBeforeMs) return
        nextTryMs = 0
        if (openingGeneration.get() == t.generation) {
            pendingOpen = true
            return
        }
        pendingOpen = false
        Thread({ open() }, "icom-network-open").start()
    }

    private fun restartProvisionalAttempt(reason: String) {
        if (loggedIn) return
        val t = target ?: return
        if (System.currentTimeMillis() < authRetryNotBeforeMs) return
        retries = 0
        nextTryMs = 0
        retryPaused = false
        val current = rig
        if (current == null) {
            status.value = reason
            kickOpenNow()
            return
        }
        if (closing) {
            nextTryMs = 0
            return
        }
        status.value = reason
        close(reason, {
            if (target?.generation == t.generation && !loggedIn) {
                nextTryMs = 0
                kickOpenNow()
            }
        }, expectedGeneration = t.generation)
    }

    private fun open() {                              // one connection attempt
        val t = target ?: return
        if (retryPaused) return
        if (connectionGeneration.get() != t.generation) return
        if (System.currentTimeMillis() < authRetryNotBeforeMs) return
        if (cm?.activeNetwork == null && wifi == null && mobileNetwork == null && vpnNetwork == null) {
            status.value = if (activeLocal) "等待手机 Wi-Fi、VPN 或可用网络" else "等待手机网络"
            scheduleRetry(fast = true)
            return
        }
        val previousOpening = openingGeneration.getAndSet(t.generation)
        if (previousOpening == t.generation) return
        try {
            val epoch = routeEpoch.get()
            // Pin the route to this generation. A missing tailnet route must never
            // cause credentials to be sent to a same-address host on the LAN.
            val resolved = if (t.embedded) {
                val ctx = appContext ?: return
                val result = Tailnet.poll(ctx, "resolve", t.ip)
                if (target !== t || connectionGeneration.get() != t.generation) return
                if (result.state != "Ready") {
                    status.value = result.description
                    scheduleRetry()
                    return
                }
                ResolvedTarget(result.ip, local = false)
            } else resolveTarget(t.ip, activeNetwork)
            if (routeEpoch.get() != epoch) {
                status.value = "网络已变化，正在重新选路…"
                nextTryMs = 0
                kickOpenNow()
                return
            }
            synchronized(lifecycleLock) {
                if (target !== t || connectionGeneration.get() != t.generation) return
                if (routeEpoch.get() != epoch) {
                    scheduleRetry(fast = true)
                    return
                }
                openLocked(t, resolved)
            }
        } finally {
            openingGeneration.compareAndSet(t.generation, 0L)
            if (pendingOpen && target?.generation == t.generation && !loggedIn && !retryPaused) {
                pendingOpen = false
                Thread({ open() }, "icom-network-open").start()
            }
        }
    }

    private fun openLocked(t: Target, resolved: ResolvedTarget) {
        if (!resolved.resolved) {
            status.value = "地址解析超时，请检查网络或 DNS"
            scheduleRetry()
            return
        }
        val local = resolved.local
        if (target !== t || connectionGeneration.get() != t.generation) return
        synchronized(pttLock) { closing = true }
        closeNow(null, expected = rig)                   // (any earlier attempt)
        if (target !== t || connectionGeneration.get() != t.generation) return
        activeLocal = local
        activeAddress = resolved.address
        if (!t.embedded) cm?.bindProcessToNetwork(null)
        val defaultNetwork = cm?.activeNetwork
        val selectedNetwork = resolved.network?.takeIf(::isNetworkVisible)
            ?: resolved.address?.let { chooseNetworkForAddress(it) }
        val w = selectedNetwork
        if (!t.embedded && w == null) {
            status.value = if (local) "等待可到达电台的 Wi-Fi、VPN 或网络" else "等待手机网络"
            scheduleRetry(fast = true)
            return
        }
        // Do not re-bind when Android already routes through this network. On Android 7 a redundant
        // bindSocket on the default interface can make LAN UDP leave through the wrong interface.
        val socketNetwork = w.takeIf { it != defaultNetwork }
        activeNetwork = w
        activeRouteUsesWifi = !isVpnNetwork(w) && isWifiNetwork(w)
        val route = if (t.embedded) "内置 Tailscale" else routeName(w)
        // Recovery uses an OS socket and local port numbers from an earlier session.
        val previousReleased = !t.embedded && w != null && appContext?.let {
            runCatching { IcomSessionRecovery.releasePrevious(it, t.ip, resolved.endpoint, t.port, w) }
                .getOrDefault(false)
        } == true
        status.value = when {
            previousReleased -> "正在释放上次异常会话并通过 $route 连接 ${t.ip}…"
            retries == 0 -> "正在通过 $route 直连 ${t.ip}…"
            else -> "正在通过 $route 直连 ${t.ip}（第 ${retries + 1} 次）…"
        }
        if (uk.hamdigital.BuildConfig.DEBUG) Log.d(TAG, "open ${t.ip}:${t.port} try ${retries + 1}")
        val datagrams = if (t.embedded) Tailnet.factory(resolved.endpoint) else null
        val r = IComWifiRig(resolved.endpoint, t.port, t.user, t.password, t.civPort, t.audioPort, socketNetwork, t.gatewayMode, datagrams)
        r.setSurviveBackgroundTransportErrors(appBackground)
        val gatewayFormatLogged = java.util.concurrent.atomic.AtomicBoolean(false)
        val gatewayReceiver = if (t.gatewayMode) GatewayAudioReceiver { frame ->
            if (r === rig && target === t && connectionGeneration.get() == t.generation && !closing) {
                val channels = frame.channels.coerceAtLeast(1)
                val samples = frame.pcm.size / (2 * channels)
                if (samples > 0) {
                    val mono = ShortArray(samples)
                    for (i in 0 until samples) {
                        if (channels == 1) {
                            val at = i * 2
                            mono[i] = ((frame.pcm[at].toInt() and 0xFF) or (frame.pcm[at + 1].toInt() shl 8)).toShort()
                        } else {
                            var mix = 0
                            for (channel in 0 until channels) {
                                val at = (i * channels + channel) * 2
                                mix += (frame.pcm[at].toInt() and 0xFF) or (frame.pcm[at + 1].toInt() shl 8)
                            }
                            mono[i] = (mix / channels).toShort()
                        }
                    }
                    AudioIn.netAudio(mono, samples, frame.sampleRate)
                    if (gatewayFormatLogged.compareAndSet(false, true)) {
                        Log.i(TAG, "网关音频格式：${frame.sampleRate} Hz，${frame.channels} 声道，${frame.pcm.size} 字节/帧")
                    }
                }
            }
        } else null
        if (gatewayReceiver != null) gatewayReceivers[r] = gatewayReceiver
        r.onStatus = WifiRig.OnStatus { msg, ok ->   // login and network messages
            if (closing || r !== rig || target !== t || connectionGeneration.get() != t.generation) return@OnStatus
            if (uk.hamdigital.BuildConfig.DEBUG) Log.d(TAG, "status: $msg ($ok)")
            if (ok) {
                if (!alignDetectedModel(t, r)) return@OnStatus
                if (!authSucceeded) {
                    authAcceptedGeneration.value = t.generation
                    authSucceeded = true
                    authSucceededMs = System.currentTimeMillis()
                }
                if (!loggedIn) saveSessionCheckpoint(t, r)
                if (!loggedIn && civReady(r)) markLoggedIn(t, r, msg)
                if (!loggedIn) status.value = "认证成功，正在等待串口/音频通道…"
            } else if (msg == IComWifiRig.TRANSIENT_BACKGROUND_NETWORK) {
                status.value = "后台网络暂不可用，返回前台后继续恢复"
                backgroundTransportErrorMs = System.currentTimeMillis()
                if (appBackground) return@OnStatus
                close("后台网络未恢复，正在重新连接", expectedGeneration = t.generation)
                scheduleRetry()
            } else if (msg.contains("认证成功")) {
                if (!alignDetectedModel(t, r)) return@OnStatus
                if (authSucceededMs == 0L) {
                    authSucceeded = true
                    authSucceededMs = System.currentTimeMillis()
                    authAcceptedGeneration.value = t.generation
                }
                if (!loggedIn) {
                    saveSessionCheckpoint(t, r)
                    status.value = msg
                    loginState.value = false
                    if (powerOnAfterLogin) startPowerWake(t, r)
                }
            } else {
                status.value = msg
                runCatching { sendAtuOffDirect(r) }
                Ic705.stopAtuForSafety()
                synchronized(pttLock) {
                    closing = true
                    if (r === rig) {
                        runCatching { r.quickUnkey() }
                        detachVoiceInput()?.close()
                    }
                }
                loggedIn = false
                loginState.value = false
                authenticatedGeneration.value = 0L
                if (msg.contains("认证未通过") || msg.contains("拒绝用户名或密码")) authAcceptedGeneration.value = 0L
                Ic705.netConnected(false, msg)
                closeGatewayReceiver(r)
                rig = null
                if (msg.contains("认证未通过") || msg.contains("拒绝用户名或密码")) {
                    retryPaused = false
                    retries = 0
                    authRetryNotBeforeMs = System.currentTimeMillis() + 120_000L
                    nextTryMs = authRetryNotBeforeMs
                    status.value = msg + "；APP 会在 2 分钟后自动重试"
                } else if (msg.contains("拒绝传输会话") || msg.contains("0x50")) {
                    scheduleRetry(fast = true)
                } else {
                    scheduleRetry(fast = activeLocal)
                }
            }
        }
        r.setOnDataEvents(object : WifiRig.OnDataEvents {
            override fun onReceivedCivData(data: ByteArray) {
                if (r === rig && target === t && connectionGeneration.get() == t.generation) {
                    lastCivMs = System.currentTimeMillis(); civSeen = true; observeCivLatency(data); Ic705.netFrame(data)
                    touchSessionCheckpoint(t, r)
                }
            }
            override fun onReceivedWaveData(sequence: Int, data: ByteArray) {
                if (closing || r !== rig || target !== t || connectionGeneration.get() != t.generation) return
                if (t.gatewayMode) {
                    gatewayReceiver?.accept(sequence, data)
                } else {
                    val n = data.size / 2
                    val s = ShortArray(n) { i -> ((data[2 * i].toInt() and 0xFF) or (data[2 * i + 1].toInt() shl 8)).toShort() }
                    AudioIn.netAudio(s, n, 48000)
                }
                touchSessionCheckpoint(t, r)
                if (!loggedIn) markLoggedIn(t, r, "电台传输通道已就绪")
            }
        })
        synchronized(pttLock) {
            if (target !== t || connectionGeneration.get() != t.generation) {
                closeGatewayReceiver(r)
                return
            }
            rig = r
            probingAudio = false
            closing = false
            startedMs = System.currentTimeMillis()
            loggedIn = false
            loginState.value = false
            authSucceeded = false
            authSucceededMs = 0L
        }
        Thread({
            if (target !== t || connectionGeneration.get() != t.generation || rig !== r || closing) {
                runCatching { r.close() }
                return@Thread
            }
            try { r.start() } catch (e: Exception) {
            val why = "连接失败：" + (e.message ?: "未知错误")
            status.value = why
            if (r === rig) closeNow(why, expected = r)
        } }, "icom-net").start()
    }

    /**
     * Apply a detected CI-V model only when the capability packet actually supplied it.
     * The transport path (direct or RS-BA1 gateway) is a user/server decision and must not
     * be changed from the radio model alone, otherwise a gateway can be torn down in a loop.
     */
    private fun alignDetectedModel(t: Target, r: IComWifiRig): Boolean {
        val civ = r.controlUdp?.civUdp ?: return true
        val address = civ.civAddress.toInt() and 0xFF
        if (!usableDetectedCivAddress(civ.civAddressKnown, address)) return true
        Ic705.applyDetectedCivAddress(address)
        Log.d(TAG, "detected radio CI-V=0x" + Integer.toHexString(address) +
            " model=" + Ic705.model.value.displayName + " gateway=" + t.gatewayMode)
        return true
    }

    private fun markLoggedIn(t: Target, r: IComWifiRig, message: String) {
        synchronized(pttLock) {
            if (closing || loggedIn || r !== rig || target !== t || connectionGeneration.get() != t.generation ||
                !civReady(r) || !audioReady(r)) return
            status.value = message
            loggedIn = true
            loginState.value = true
            authAcceptedGeneration.value = t.generation
            authenticatedGeneration.value = t.generation
        }
        if (!alignDetectedModel(t, r)) return
        if (!t.embedded) appContext?.let { IcomSessionRecovery.clear(it, t.ip, t.port, r.ip) }
        saveSessionCheckpoint(t, r)
        retries = 0; retryPaused = false; authRetryNotBeforeMs = 0L; civSeen = false; startedMs = System.currentTimeMillis(); lastCivMs = System.currentTimeMillis()
        backgroundTransportErrorMs = 0L
        if (closing || !loggedIn || r !== rig || target !== t || connectionGeneration.get() != t.generation) return
        val control = r.controlUdp
        val civ = control?.civUdp
        val port = VoicePort.direct(Ic705.model.value, Ic705.isMemoryRadio(civ?.civAddressKnown == true), t.gatewayMode)
        synchronized(pttLock) {
            if (closing || r !== rig || target !== t || connectionGeneration.get() != t.generation) return
            // Keep restores bound to the original transport and CI-V address, even during shutdown.
            val address = Ic705.civAddress.toByte()
            voiceInput = port?.let {
                NetworkVoiceInput(it) { body ->
                    if (civReady(r)) r.sendCivData(civFrame(*body).also { frame -> frame[2] = address })
                }
            }
            voiceStatus.value = voiceInput?.status
        }
        Ic705.netConnected(true, addressKnown = civ?.civAddressKnown == true)
        if (Ic705.isMemoryRadio(civ?.civAddressKnown == true)) {
            val source = memorySource(control?.rigMacAddress,
                "net:${t.ip.trim().lowercase()}:${t.port}:${t.civPort}:${t.gatewayMode}:${t.user}")
            appContext?.let { context ->
                Ic705.openMemories(context, source, linkReady = {
                    r === rig && target === t && loggedIn && !closing && !uk.hamdigital.audio.VoiceTx.active.value &&
                        memoryLinkReady(System.currentTimeMillis(), lastAudioMs(r), Ic705.controlSeenMs)
                }) { bytes ->
                    if (r === rig && target === t && loggedIn && !closing && civReady(r) &&
                        connectionGeneration.get() == t.generation) r.sendCivData(bytes)
                }
            }
        }
        if (powerOnAfterLogin) startPowerWake(t, r)
        if (Ic705.scopeStream.active) Thread({
            try {
                Thread.sleep(1200)
                if (r === rig && !closing && loggedIn && target === t) Ic705.requestScope()
            } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }, "icom-scope-on").start()
    }

    private fun touchSessionCheckpoint(t: Target, r: IComWifiRig) {
        if (t.embedded) return
        val control = r.controlUdp ?: return
        appContext?.let {
            IcomSessionRecovery.touch(
                it,
                t.ip,
                t.port,
                control.localId,
                control.remoteId,
                control.localToken,
                control.rigToken,
                control.trackedSeq,
                control.innerSeq,
                control.civUdp?.let { it.recoveryCheckpoint(it.civSeq) },
                control.audioUdp?.recoveryCheckpoint(),
            )
        }
    }

    private fun saveSessionCheckpoint(t: Target, r: IComWifiRig) {
        if (t.embedded) return
        val context = appContext ?: return
        val control = r.controlUdp ?: return
        IcomSessionRecovery.record(
            context,
            t.ip,
            t.port,
            control.localId,
            control.remoteId,
            control.localPort,
            control.localToken,
            control.rigToken,
            control.trackedSeq,
            control.innerSeq,
            control.civUdp?.let { it.recoveryCheckpoint(it.civSeq) },
            control.audioUdp?.recoveryCheckpoint(),
            r.ip,
        )
    }

    private fun close(why: String?, then: (() -> Unit)? = null, expectedGeneration: Long? = null, stop: Boolean = false) {
        var doomed: IComWifiRig? = null
        synchronized(pttLock) {
            if (expectedGeneration != null && target?.generation != expectedGeneration) {
                runCatching { then?.invoke() }
                return
            }
            if (stop) {
                target = null
                routeUse.value = RouteUse.RELEASING
            }
            closing = true
            pttRequested = false
            pttRequestedAtMs = 0L
            pttAuthorizedUntilMs = 0L
            doomed = rig
            Ic705.stopAtuForSafety()
            runCatching { doomed?.let { sendAtuOffDirect(it) } }
            runCatching { doomed?.quickUnkey() }
        }
        Thread({
            try {
                closeNow(why, then, doomed)
            } finally {
                if (stop && target == null) routeUse.compareAndSet(RouteUse.RELEASING, RouteUse.IDLE)
            }
        }, "icom-net-close").start()
    }

    private fun closeNow(why: String?, then: (() -> Unit)? = null, expected: IComWifiRig?) {
        expected?.let(::closeGatewayReceiver)
        val r = expected
        var closingInput: NetworkVoiceInput? = null
        val wasCurrent = synchronized(pttLock) {
            if (r == null) {
                if (rig != null) return
                false
            } else {
                val current = rig === r
                if (current) {
                    closing = true
                    pttRequested = false
                    pttRequestedAtMs = 0L
                    pttAuthorizedUntilMs = 0L
                    activeNetwork = null
                    activeAddress = null
                    activeRouteUsesWifi = false
                    activeLocal = false
                    Ic705.stopAtuForSafety()
                    powerWakeRun.incrementAndGet()
                    r.let(::closeGatewayReceiver)
                    closingInput = detachVoiceInput()
                    rig = null
                    loggedIn = false
                    loginState.value = false
                    authenticatedGeneration.value = 0L
                    authSucceeded = false
                    authSucceededMs = 0L
                }
                current
            }
        }
        if (r != null) {
            try {
                try { r.forceUnkey() } finally { closingInput?.close() }
                if (civReady(r)) {
                    val restoreSpeed = Ic705.scopeSpeedForRestore()
                    if (restoreSpeed != null) {
                        repeat(3) { r.sendCivData(civFrame(0x27, 0x1A, 0x00, restoreSpeed)) }
                        try { Thread.sleep(250) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
                    }
                    r.sendCivData(civFrame(0x27, 0x11, 0x00))
                }
            } catch (_: Exception) {
            } finally {
                runCatching { r.close() }
            }
        }
        runCatching { then?.invoke() }
        if (wasCurrent) {
            if (why != null) status.value = why
            Ic705.netConnected(false, why ?: "")
        }
    }

    /**
     * Keep sending the CI-V power-on command while the radio is still in network standby. The CI-V UDP port becomes
     * known from the 0x50 status packet before the full I_AM_READY handshake, so this must not wait for [loggedIn].
     */
    private fun startPowerWake(t: Target, r: IComWifiRig) {
        powerWakeDeadlineMs = System.currentTimeMillis() + 30_000L
        val runId = powerWakeRun.incrementAndGet()
        Thread({
            while (target?.generation == t.generation && rig === r && powerWakeRun.get() == runId &&
                System.currentTimeMillis() < powerWakeDeadlineMs) {
                val civPort = r.controlUdp?.civUdp?.rigPort ?: 0
                if (civPort > 0) {
                    repeat(2) {
                        runCatching { r.sendCivData(civFrame(0x18, 0x01)) }
                        try { Thread.sleep(25) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return@Thread }
                    }
                }
                if (loggedIn) {
                    runCatching { Ic705.askAll() }
                    runCatching { Ic705.requestScope() }
                }
                try { Thread.sleep(650) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return@Thread }
                if (loggedIn && Ic705.state.value.freqHz > 0L) {
                    powerOnAfterLogin = false
                    powerWakeDeadlineMs = 0L
                    status.value = "电台已开机，连接正常"
                    return@Thread
                }
            }
            if (target?.generation == t.generation && rig === r && powerWakeRun.get() == runId) {
                powerWakeDeadlineMs = 0L
                status.value = "软开机超时，请确认电台网络待机电源和远程开机设置已开启"
            }
        }, "icom-power-wake").start()
    }

    fun enterBackground() {
        appBackground = true
        rig?.setSurviveBackgroundTransportErrors(true)
    }

    fun enterForeground() {
        appBackground = false
        backgroundTransportErrorMs = 0L
        rig?.setSurviveBackgroundTransportErrors(false)
        Ic705.radioMemories.refreshIfStale()
        val active = target ?: return
        if (rig != null) {
            resumeProbeDeadlineMs = System.currentTimeMillis() + 5_000L
            if (loggedIn) {
                status.value = "正在恢复电台连接…"
                Ic705.askAll()
                Ic705.requestScope()
            } else {
                status.value = "正在恢复后台连接…"
            }
        } else if (!retryPaused) {
            reconnectNow()
        }
    }

    @Synchronized
    private fun scheduleRetry(fast: Boolean = false) {
        val now = System.currentTimeMillis()
        if (nextTryMs > now) return
        retries++
        val coldLocal = activeLocal && !loggedIn
        val delay = when {
            fast -> 250L
            // A just-powered radio can expose WiFi before its Icom UDP service is ready.
            // Keep probing quickly for local LAN instead of falling back to a 15-second backoff.
            coldLocal -> 250L
            retries <= 2 -> 500L
            retries <= 4 -> 1_000L
            else -> minOf(2_000L * (1L shl minOf(retries - 1, 3)), 15_000L)
        }
        nextTryMs = now + delay
    }

    private fun check() {                             // the watchdog (every 2 s)
        val t = target ?: return
        val generation = t.generation
        val now = System.currentTimeMillis()
        if (suppressBackgroundWatchdog(
                appBackground, rig != null, loggedIn, backgroundTransportErrorMs, now,
            )) return
        if (rig != null && now < resumeProbeDeadlineMs) return
        val current = rig
        val action = if (current != null && loggedIn && !closing && now > powerWakeDeadlineMs) {
            val state = Ic705.state.value
            receiveAction(now, lastAudioMs(current), pttRequested || state.tx || state.txRequested, probingAudio)
        } else ReceiveAction.NORMAL
        if (probingAudio && action == ReceiveAction.NORMAL && current === rig && loggedIn && !closing) {
            probingAudio = false
        }
        when {
            rig == null -> if (!retryPaused && now >= nextTryMs) open()
            !loggedIn && authSucceeded && now - authSucceededMs > (if (powerOnAfterLogin) 30_000L else if (activeLocal) 6_000L else 15_000L) -> {
                val r = rig
                val why = if (r != null && civReady(r)) {
                    "认证成功，但音频通道未建立。请确认 UDP 50003（或自定义音频端口）已转发到电台"
                } else {
                    "认证成功，但串口通道未建立。请确认 UDP 50002（或自定义串口端口）已转发到电台，并关闭其他占用远程会话的软件"
                }
                Log.d(TAG, "watchdog: $why")
                close(why, expectedGeneration = generation)
                scheduleRetry(fast = activeLocal)
            }
            !loggedIn && !authSucceeded && now - startedMs > (if (activeLocal) 5_000L else 20_000L) -> {
                val why = "电台网络服务尚未响应（可能仍在启动），正在快速重试"
                if (t.embedded) appContext?.let(Tailnet::refreshNetwork)
                Log.d(TAG, "watchdog: $why")
                close(why, expectedGeneration = generation)
                scheduleRetry(fast = activeLocal)
            }
            loggedIn && now > powerWakeDeadlineMs && civSeen && now - lastCivMs > 8_000 -> {
                Log.d(TAG, "watchdog: radio quiet")
                if (t.embedded && !probingAudio) appContext?.let(Tailnet::refreshNetwork)
                close("电台停止响应，正在重连", expectedGeneration = generation)
                scheduleRetry()
            }
            loggedIn && now > powerWakeDeadlineMs && !civSeen && now - lastCivMs > 60_000 -> {
                Log.d(TAG, "watchdog: no CI-V")
                close("未收到控制数据，正在重连", expectedGeneration = generation)
                scheduleRetry()
            }
            current != null && (action == ReceiveAction.PROBE || action == ReceiveAction.RECONNECT) -> {
                synchronized(pttLock) {
                    if (current !== rig || closing || target !== t || !loggedIn) return
                    val state = Ic705.state.value
                    val confirmed = receiveAction(now, lastAudioMs(current),
                        pttRequested || state.tx || state.txRequested, probingAudio)
                    if (confirmed == ReceiveAction.NORMAL || confirmed == ReceiveAction.WAIT) return
                    if (confirmed == ReceiveAction.PROBE) {
                        // Keep CI-V polling and UDP keepalives running on the original sockets.
                        probingAudio = true
                        if (t.embedded) appContext?.let(Tailnet::refreshNetwork)
                        return
                    }
                    forceUnkey()
                    close("音频数据中断，正在重连", expectedGeneration = generation)
                }
                scheduleRetry()
            }
            loggedIn && now > powerWakeDeadlineMs && now - startedMs > 8_000 && Ic705.controlSeenMs == 0L -> {
                Log.d(TAG, "watchdog: no normal CI-V")
                close("控制通道未返回数据，正在重连", expectedGeneration = generation)
                scheduleRetry()
            }
            loggedIn && now > powerWakeDeadlineMs && Ic705.controlSeenMs > 0L && now - Ic705.controlSeenMs > 12_000 -> {
                Log.d(TAG, "watchdog: normal CI-V stalled")
                close("控制数据中断，正在重连", expectedGeneration = generation)
                scheduleRetry()
            }
        }
    }

    private fun closeGatewayReceiver(r: IComWifiRig) {
        gatewayReceivers.remove(r)?.close()
    }

    private fun closeAllGatewayReceivers() {
        gatewayReceivers.values.forEach { runCatching { it.close() } }
        gatewayReceivers.clear()
    }

    /** The radio has told us its CI-V / audio ports: until then a send goes to port 0, fails (EINVAL), and FT8CN's code
     *  closes the whole connection - which is what broke the first logins (0.8.3). */
    private fun civReady(r: IComWifiRig) = (r.controlUdp?.civUdp?.rigPort ?: 0) != 0
    private fun audioReady(r: IComWifiRig) = (r.controlUdp?.audioUdp?.rigPort ?: 0) != 0
    private fun lastAudioMs(r: IComWifiRig) =
        (r.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp)?.lastAudioPacketMs ?: 0L

    private fun audioFresh(r: IComWifiRig): Boolean {
        val last = lastAudioMs(r)
        return last > 0L && System.currentTimeMillis() - last < 1_500L
    }
    /** ATU tuning needs a live CI-V link, but not receive audio. */
    fun atuReady(): Boolean {
        val r = rig ?: return false
        return !closing && target != null && loggedIn && civReady(r)
    }
    /** The control and audio transport is established; no recent RX packet is required for a later PTT. */
    fun transmitPathReady(): Boolean {
        val r = rig ?: return false
        return !closing && target != null && loggedIn && civReady(r) && audioReady(r) &&
            (!probingAudio || audioFresh(r))
    }

    /** Receive audio is both established and currently fresh. */
    fun txAudioReady(): Boolean {
        val r = rig ?: return false
        return transmitPathReady() && audioFresh(r)
    }
    /** Frequency, mode and the core level parameters must be read back before PTT can key. */
    fun radioStateReady(): Boolean {
        val s = Ic705.state.value
        val filterRequired = s.mode.isNotBlank() && s.mode != "FM" && s.mode != "DV" && !s.mode.startsWith("WFM")
        return s.freqHz > 0L && s.mode.isNotBlank() && s.rfGain >= 0 && s.sql >= 0 && s.power >= 0 &&
            (!filterRequired || s.filterIndex >= 0)
    }

    /** CI-V command bytes to the radio (dropped until the CI-V stream is open; the next poll repeats them). */
    fun civ(frame: ByteArray) {
        val r = rig ?: return
        if (!closing && target != null && loggedIn && civReady(r)) {
            if (frame.size > 4 && (frame[4].toInt() and 0xFF) == 0x03) civQueryNs = System.nanoTime()
            r.sendCivData(frame)
        }
    }

    /** Emergency path used by PTT/ATU safety cleanup; bypasses the closing gate. */
    fun emergencyAtuOff() {
        rig?.let { runCatching { sendAtuOffDirect(it) } }
    }

    /** Restore the pre-ATU power even while the normal CI-V send gate is closing. */
    fun emergencyPowerRestore(level: Int) {
        val r = rig ?: return
        if (!civReady(r)) return
        val bcd = Ic705Codec.levelBcd(level.coerceIn(0, 255))
        val frame = civFrame(0x14, 0x0A, bcd[0], bcd[1])
        repeat(3) { runCatching { r.sendCivData(frame) } }
    }

    private fun sendAtuOffDirect(r: IComWifiRig) {
        if (!Ic705.model.value.hasAtu || !civReady(r)) return
        val frame = civFrame(0x1C, 0x01, 0x00)
        repeat(3) { runCatching { r.sendCivData(frame) } }
    }

    private fun civFrame(vararg body: Int): ByteArray {
        val out = ByteArray(body.size + 5)
        out[0] = 0xFE.toByte(); out[1] = 0xFE.toByte(); out[2] = Ic705.civAddress.toByte(); out[3] = 0xE0.toByte()
        body.forEachIndexed { i, value -> out[4 + i] = value.toByte() }; out[out.lastIndex] = 0xFD.toByte()
        return out
    }

    private fun observeCivLatency(data: ByteArray) {
        val sent = civQueryNs
        if (sent == 0L) return
        var i = 0
        while (i + 5 < data.size) {
            if ((data[i].toInt() and 0xFF) == 0xFE && (data[i + 1].toInt() and 0xFF) == 0xFE) {
                var end = i + 2
                while (end < data.size && (data[end].toInt() and 0xFF) != 0xFD) end++
                if (end < data.size && (data[i + 4].toInt() and 0xFF) == 0x03) {
                    latencyMs.value = ((System.nanoTime() - sent) / 1_000_000L).coerceAtLeast(0L)
                    civQueryNs = 0L
                    return
                }
                i = end
            }
            i++
        }
    }

    /** PTT, with duplicated edge commands because Icom LAN UDP has no command acknowledgement. */
    fun ptt(on: Boolean, voiceToken: Long = 0L): Boolean {
        synchronized(pttLock) {
            val r = rig
            if (on && voiceToken != 0L && voiceInput?.ready(voiceToken, Ic705.state.value.data) != true) return false
            if (!on) {
                pttRequested = false
                pttRequestedAtMs = 0L
                pttAuthorizedUntilMs = 0L
            }
            if (on && (uk.hamdigital.core.TxSafety.inCommunicationMode() || !uk.hamdigital.core.TxControl.licensed ||
                    !Ic705.model.value.canTransmit(Ic705.state.value.freqHz, Ic705.state.value.mode) ||
                    r == null || !loggedIn || closing || target == null || (probingAudio && !audioFresh(r)))) {
                pttRequested = false
                pttRequestedAtMs = 0L
                pttAuthorizedUntilMs = 0L
                runCatching { r?.quickUnkey() }
                return false
            }
            if (on && !SatellitePttGuard.prepareForTx()) {
                pttRequested = false
                pttRequestedAtMs = 0L
                pttAuthorizedUntilMs = 0L
                runCatching { r?.quickUnkey() }
                status.value = "卫星上行频率预置失败，请先启动卫星跟踪并确认电台连接"
                return false
            }
            if (r == null || !civReady(r)) {
                pttRequested = false
                pttRequestedAtMs = 0L
                pttAuthorizedUntilMs = 0L
                if (on) runCatching { r?.quickUnkey() }
                return false
            }
            pttRequested = on
            pttRequestedAtMs = if (on) System.currentTimeMillis() else 0L
            pttAuthorizedUntilMs = if (on) pttRequestedAtMs + 30_000L else 0L
            var sent = false
            repeat(if (on) 3 else 4) {
                if (runCatching { r.setPttOn(on) }.isSuccess) sent = true
                try { Thread.sleep(25) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            }
            if (!on) {
                (r.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp)?.stopTxStream()
                releaseVoiceInput()
                SatellitePttGuard.restoreReceive()
            }
            return sent
        }
    }

    /** Soft power off over CI-V, then close the remote session so it cannot reconnect. */
    fun isGatewayConnection(): Boolean = target?.gatewayMode == true

    fun powerOff() {
        // This is reached only from the explicit radio power button and its
        // confirmation dialog. Disconnect/exit paths never call powerOff(), so
        // a gateway session cannot be shut down merely by leaving the app.
        uk.hamdigital.core.PttLock.lock()
        uk.hamdigital.core.TxControl.stopAll()
        forceUnkey()
        try {
            repeat(2) {
                runCatching { Ic705.setPowerState(false) }
                try { Thread.sleep(120) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
            }
            Thread.sleep(250)
        } finally {
            disconnect()
        }
    }

    /** Soft power on. The remote LAN session must already be authenticated. */
    fun powerOn() {
        val t = target
        val r = rig
        if (r == null || t == null || !authSucceeded) {
            status.value = "需要先登录电台网络待机会话"
            return
        }
        startPowerWake(t, r)
    }

    /** Emergency/local release used by lifecycle changes, disconnects and the safety watchdog. */
    fun forceUnkey() = forceUnkeyIfOwned(null)

    internal fun forceUnkeyIfOwned(token: Long?) {
        synchronized(pttLock) {
            if (token != null && !uk.hamdigital.audio.VoiceTx.owns(token)) return
            pttRequested = false
            pttRequestedAtMs = 0L
            pttAuthorizedUntilMs = 0L
            val r = rig
            if (r != null) {
                Ic705.stopAtuForSafety()
                repeat(4) { runCatching { r.quickUnkey() } }
                Ic705.pttReleaseSent()
            }
            releaseVoiceInput()
            SatellitePttGuard.restoreReceive()
        }
    }

    /** Safety watchdog path: re-check under the same lock so a new legal PTT cannot be cancelled. */
    private fun forceUnkeyIfIdle() {
        synchronized(pttLock) {
            val r = rig ?: return
            val tx = Ic705.state.value.tx
            if (!pttRequested && !tx) {
                voiceInput?.checkRestore()
                if (Ic705.state.value.atu == 2) Ic705.stopAtuForSafety()
                return
            }
            val now = System.currentTimeMillis()
            if (pttRequested && tx && now <= pttAuthorizedUntilMs) return
            if (pttRequested && now - pttRequestedAtMs < 3_000L) return
            pttRequested = false
            pttRequestedAtMs = 0L
            pttAuthorizedUntilMs = 0L
            Ic705.stopAtuForSafety()
            repeat(4) { runCatching { r.quickUnkey() } }
            Ic705.pttReleaseSent()
            releaseVoiceInput()
            SatellitePttGuard.restoreReceive()
        }
    }

    /** True when [generation] is the attempt that completed authentication. */
    fun isAuthenticated(generation: Long): Boolean = generation > 0L && authenticatedGeneration.value == generation && loggedIn

    /** Reconnect immediately after returning from a long background period. */
    fun reconnectNow() {
        val t = target ?: return
        if (loggedIn && rig != null) return
        if (retryPaused) return
        retries = 0
        nextTryMs = 0
        powerWakeRun.incrementAndGet()
        if (rig != null) close("从后台恢复，正在重新连接", expectedGeneration = t.generation)
        else Thread({ open() }, "icom-resume").start()
    }

    /** Transmit audio: 12 kHz floats, -1..1, sent in real time by the protocol code (20 ms packets). */
    fun sendAudio(samples: FloatArray): Boolean {
        val r = rig ?: return false
        if (!transmitPathReady()) return false
        return runCatching { r.sendWaveData(samples) }.isSuccess
    }
    fun oneShotActive(): Boolean = (rig?.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp)?.isOneShotActive ?: false
    fun oneShotPackets(): Long = (rig?.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp)?.oneShotPacketCount() ?: -1L

    fun streamAvailable(): Boolean = transmitPathReady()
    fun streamStart(): Boolean {
        if (!transmitPathReady()) return false
        val audio = rig?.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp ?: return false
        return audio.startTxStream() && audio.isTxStreaming
    }
    fun streamHealthy(): Boolean {
        if (closing || !loggedIn || target == null) return false
        val audio = rig?.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp ?: return false
        return audio.isTxStreaming
    }
    fun streamPackets(): Long = (rig?.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp)?.txStreamPackets() ?: -1L
    fun streamPush(s: ShortArray, n: Int) { val r = rig ?: return; if (!closing && target != null) (r.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp)?.pushTxAudio(s, n) }
    fun streamQueued(): Int = (rig?.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp)?.txQueued() ?: 0
    /** Receive audio packets: [received, filled with silence (lost), recovered (asked for again), too late] - null when not on WiFi. */
    fun rxAudioStats(): LongArray? = (rig?.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp)?.let { longArrayOf(it.rxPackets, it.rxLost, it.rxRecovered, it.rxLate) }
    /** ... and stop. */
    fun streamStop() { (rig?.controlUdp?.audioUdp as? uk.hamdigital.icom.IcomAudioUdp)?.stopTXAudio() }
}





