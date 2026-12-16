package uk.hamdigital.tailnet

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.LinkProperties
import androidx.core.content.edit
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import uk.hamdigital.icom.IcomDatagram

internal data class TailnetStatus(
    val state: String, val ip: String = "", val loginUrl: String = "",
) {
    val description: String get() = when (state) {
        "Off" -> "只接管 ARCH 的电台连接，不占用系统 VPN"
        "Running" -> "已连接 · $ip"
        "NeedsLogin" -> if (loginUrl.isBlank()) "等待 Tailscale 授权链接…" else "请在浏览器中登录 Tailscale"
        "NeedsMachineAuth" -> "设备等待网络管理员批准"
        "StorageError" -> "无法保存 Tailscale 身份，请检查存储空间"
        "Unsupported" -> "当前设备无法加载内置 Tailscale 组件"
        "NoRoute" -> "未找到通往电台的 Tailscale 子网路由，请检查路由通告和审批"
        "InvalidAddress" -> "请输入电台 IPv4 地址或 Tailscale 设备名"
        "UnknownPeer", "Ambiguous" -> "找不到唯一的 Tailscale 设备，请填写 IPv4 或完整设备名"
        "LoginError" -> "无法获取授权链接，请检查网络后重试"
        "LogoutError" -> "注销失败，请检查网络后重试"
        "StatusError", "StartError", "RouteError" -> "无法建立 Tailscale 连接，请检查网络后重试"
        "SignedOut" -> "已退出 Tailscale，请重新授权"
        "Stopped" -> "Tailscale 已停止，请重新开启"
        else -> "正在连接 Tailscale…"
    }
}

/** A single opt-in route for all profiles, including the background reconnect path. */
internal object Tailnet {
    val status = MutableStateFlow(TailnetStatus("Off"))
    private val lock = Any()
    private var loaded = false
    private var callback: ConnectivityManager.NetworkCallback? = null
    private val events = Executors.newSingleThreadExecutor { r -> Thread(r, "arch-network").apply { isDaemon = true } }
    private val pending = AtomicBoolean(false)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("arch_tailnet", Context.MODE_PRIVATE)
    fun enabled(ctx: Context) = prefs(ctx).getBoolean("enabled", false)
    fun signedOut(ctx: Context) = prefs(ctx).getBoolean("signed_out", false)

    private fun snapshot(ctx: Context): String = buildString {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        append(cm?.activeNetwork?.let { cm.getLinkProperties(it)?.interfaceName }.orEmpty())
        append('\n')
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
            for (iface in interfaces) runCatching ifaceSnapshot@{
                if (!iface.isUp) return@ifaceSnapshot
                val addresses = iface.interfaceAddresses.mapNotNull { a ->
                    val addr = a.address?.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                    "$addr/${a.networkPrefixLength}"
                }
                if (addresses.isNotEmpty())
                    appendLine("${iface.name} ${iface.index} ${iface.mtu} ${addresses.joinToString(" ")}")
            }
        }
    }

    // A stalled radio may need fresh peer paths even if Android kept the same Wi-Fi network.
    fun refreshNetwork(ctx: Context) {
        if (!pending.compareAndSet(false, true)) return
        events.execute {
            pending.set(false)
            synchronized(lock) {
                if (callback != null && enabled(ctx) && !signedOut(ctx)) invoke(ctx, "network")
            }
        }
    }

    private fun watch(ctx: Context) {
        if (callback != null) return
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            private fun changed() = refreshNetwork(ctx)
            override fun onAvailable(network: Network) = changed()
            override fun onLost(network: Network) = changed()
            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = changed()
        }
        runCatching { cm.registerDefaultNetworkCallback(cb) }.onSuccess { callback = cb }
    }

    private fun release(ctx: Context) {
        callback?.let { cb -> runCatching { ctx.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        callback = null
    }

    private fun loadNative(): Boolean {
        if (loaded) return true
        return try {
            System.loadLibrary("archts")
            loaded = true
            true
        } catch (_: LinkageError) {
            false
        }
    }

    private fun invoke(ctx: Context, action: String, host: String = ""): TailnetStatus {
        if (!loadNative()) return TailnetStatus("Unsupported")
        return try {
            val net = if (action == "network" || callback == null) snapshot(ctx) else ""
            val result = JSONObject(ArchTsNative.command(ctx.noBackupFilesDir.resolve("tailnet").absolutePath, action, host, net))
            TailnetStatus(result.getString("State"), result.optString("Address"),
                result.optString("Login").takeIf(::trustedLoginUrl).orEmpty())
        } catch (_: LinkageError) {
            TailnetStatus("Unsupported")
        } catch (_: Exception) {
            TailnetStatus("StartError")
        }
    }

    // All functions that start the node or touch native state run off the UI thread.
    fun change(ctx: Context, on: Boolean): Boolean = synchronized(lock) {
        if (on && !loadNative()) {
            status.value = TailnetStatus("Unsupported")
            return false
        }
        // Persist the route before permitting a background radio connection to start.
        val change = prefs(ctx).edit().putBoolean("enabled", on).putBoolean("signed_out", false)
        if (!change.commit()) return false
        if (!on) {
            release(ctx)
            if (loaded) invoke(ctx, "stop")
        }
        status.value = TailnetStatus(if (on) "Starting" else "Off")
        true
    }

    fun poll(ctx: Context, action: String = "status", host: String = ""): TailnetStatus = synchronized(lock) {
        if (!enabled(ctx)) return TailnetStatus("Off")
        if (action == "login") prefs(ctx).edit { putBoolean("signed_out", false) }
        if (signedOut(ctx)) return TailnetStatus("SignedOut").also { status.value = it }
        var next = invoke(ctx, action, host)
        if (action == "logout" && next.state == "Off") {
            prefs(ctx).edit { putBoolean("signed_out", true) }
            release(ctx)
            next = TailnetStatus("SignedOut")
        } else if (next.state !in setOf("Off", "Unsupported", "StartError", "StorageError")) {
            watch(ctx.applicationContext)
        }
        if (action != "resolve" || next.state in setOf("NeedsLogin", "NeedsMachineAuth", "Unsupported"))
            status.value = next
        next
    }

    fun factory(endpoint: String): IcomDatagram.Factory {
        val peer = InetAddress.getByAddress(parseTailnetIp(endpoint))
        return IcomDatagram.Factory { port -> TailnetSocket(peer, port) }
    }
}

internal fun trustedLoginUrl(raw: String): Boolean = runCatching {
    val uri = java.net.URI(raw)
    uri.scheme == "https" && uri.rawUserInfo == null && uri.port == -1 &&
        uri.host in setOf("login.tailscale.com", "controlplane.tailscale.com") && uri.rawPath.startsWith("/")
}.getOrDefault(false)

internal fun parseTailnetIp(ip: String): ByteArray {
    val parts = ip.split('.')
    require(parts.size == 4)
    return ByteArray(4) { i ->
        val value = parts[i].toInt()
        require(value in 0..255 && value.toString() == parts[i])
        value.toByte()
    }
}
