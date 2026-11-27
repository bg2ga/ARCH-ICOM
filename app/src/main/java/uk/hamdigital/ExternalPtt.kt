package uk.hamdigital

import android.content.Context
import android.content.Intent
import android.os.Build
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.util.Log
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow
import uk.hamdigital.audio.VoiceTx
import uk.hamdigital.core.Settings

object ExternalPtt {
    private enum class Source { NONE, KEY, BROADCAST }

    data class Probe(val keyCode: Int, val name: String, val action: Int, val source: String, val atMs: Long)

    val lastProbe = MutableStateFlow<Probe?>(null)
    val status = MutableStateFlow("")

    @Volatile private var appContext: Context? = null
    @Volatile private var settings = Settings()
    @Volatile private var foreground = false
    private var lastHandledCode = -1
    private var lastHandledAction = -1
    private var lastHandledAt = 0L
    @Volatile private var ownedSession = 0L
    @Volatile private var ownedSource = Source.NONE
    @Volatile private var hardwareUnlockedPtt = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val broadcastReleaseTimeout = Runnable {
        stop("厂商广播未收到松开事件，已自动停止发射")
    }
    private val platformReleaseTimeout = Runnable {
        Log.w("ExternalPtt", "PDC PTT 松开事件丢失，执行安全停止")
        // Force the radio OFF first: this must not wait for a stuck callback lock.
        appContext?.let { runCatching { uk.hamdigital.rig.IcomNet.forceUnkey() } }
        stop("PDC PTT 松开事件丢失，已安全停止")
    }
    private const val BROADCAST_RELEASE_TIMEOUT_MS = 15_000L
    private const val PLATFORM_RELEASE_TIMEOUT_MS = 15_000L

    @Synchronized
    fun configure(ctx: Context, value: Settings) {
        appContext = ctx.applicationContext
        settings = value
        if (!value.externalPttEnabled && isActive()) {
            stop("外部 PTT 已关闭，发射已停止")
        }
    }

    fun setForeground(value: Boolean) { foreground = value }

    fun isActive(): Boolean {
        val token = ownedSession
        return token > 0L && VoiceTx.owns(token)
    }

    fun canContinueInBackground(): Boolean =
        isActive() && ownedSource == Source.KEY && settings.externalPttEnabled &&
            (settings.externalPttBackground || ExternalPttBroadcasts.isHyteraPlatform())

    private fun otherSourceActive(): Boolean = VoiceTx.active.value && !isActive()

    @Synchronized
    fun handleKeyEvent(event: KeyEvent?, source: String): Boolean {
        if (event == null) return false
        val code = event.keyCode
        val action = event.action
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false
        lastProbe.value = Probe(code, KeyEvent.keyCodeToString(code), action, source, System.currentTimeMillis())
        val configured = settings
        if (!configured.externalPttEnabled) return false
        if (source == "a11y" && !configured.externalPttA11yFallback) return false
        val hyteraKey = ExternalPttBroadcasts.isHyteraPlatform() && ExternalPttBroadcasts.isHyteraPttKey(code)
        val ptt = if (hyteraKey) code else configured.externalPttKeyCode
        val release = configured.externalPttReleaseKeyCode
        if (!hyteraKey && (ptt <= 0 || (code != ptt && code != release))) return false
        if (!canUseBackground(configured)) return true
        val now = System.currentTimeMillis()
        if (code == lastHandledCode && action == lastHandledAction && now - lastHandledAt < 80L) return true
        lastHandledCode = code
        lastHandledAction = action
        lastHandledAt = now
        if (action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) return true
        if (code == release) {
            if (action == KeyEvent.ACTION_DOWN) stop("松开键")
            return true
        }
        if (configured.externalPttKeyMode == "toggle") {
            if (action == KeyEvent.ACTION_DOWN) {
                if (isActive()) stop("切换键")
                else if (otherSourceActive()) status.value = "其他发射源正在工作"
                else start(configured, Source.KEY)
            }
        } else if (action == KeyEvent.ACTION_DOWN) {
            start(configured, Source.KEY)
        } else if (action == KeyEvent.ACTION_UP && release <= 0) {
            stop("按键松开")
        }
        return true
    }

    @Synchronized
    fun handlePlatformPtt(down: Boolean): Boolean {
        val configured = settings
        if (!configured.externalPttEnabled) {
            Log.w("ExternalPtt", "PDC PTT 拒绝：外部 PTT 未启用")
            return false
        }
        if (!canUseBackground(configured)) {
            Log.w("ExternalPtt", "PDC PTT 拒绝：后台 PTT 未开启")
            return false
        }
        if (down) {
            if (isActive()) {
                armPlatformReleaseTimeout()
                return true
            }
            if (otherSourceActive()) {
                Log.w("ExternalPtt", "PDC PTT 拒绝：其他发射源正在工作")
                status.value = "其他发射源正在工作"
                return false
            }

            val wasLocked = uk.hamdigital.core.PttLock.locked.value
            if (wasLocked) {
                hardwareUnlockedPtt = true
                uk.hamdigital.core.PttLock.unlock()
            }
            val ok = start(configured, Source.KEY)
            Log.i(
                "ExternalPtt",
                "PDC PTT DOWN ok=$ok wasLocked=$wasLocked " +
                    "licensed=${uk.hamdigital.core.TxControl.licensed} " +
                    "callsign=${configured.callsign} reason=${VoiceTx.lastError.value}",
            )
            if (ok) armPlatformReleaseTimeout()
            if (!ok && hardwareUnlockedPtt) {
                uk.hamdigital.core.PttLock.lock()
                hardwareUnlockedPtt = false
            }
            return ok
        }

        mainHandler.removeCallbacks(platformReleaseTimeout)
        val wasActive = isActive()
        // Send OFF before any local audio cleanup that could block.
        if (wasActive || hardwareUnlockedPtt) {
            appContext?.let { runCatching { uk.hamdigital.rig.IcomNet.forceUnkey() } }
        }
        if (wasActive) stop("海能达 PTT 松开")
        if (hardwareUnlockedPtt) {
            uk.hamdigital.core.PttLock.lock()
            hardwareUnlockedPtt = false
        }
        return true
    }

    @Synchronized
    fun handleBroadcast(ctx: Context, intent: Intent?, senderPackage: String?): Boolean {
        if (intent == null) return false
        val action = intent.action ?: return false
        val hyteraEvent = ExternalPttBroadcasts.hyteraEvent(intent)
        val hyteraFallback = ExternalPttBroadcasts.isHyteraPlatform() &&
            (action == "android.intent.action.PTT_DOWN" || action == "android.intent.action.PTT_UP")
        val type = when {
            hyteraEvent != null -> if (hyteraEvent == KeyEvent.ACTION_DOWN) ExternalPttBroadcasts.DOWN else ExternalPttBroadcasts.UP
            else -> ExternalPttBroadcasts.typeOf(action) ?: ExternalPttBroadcasts.inferType(action) ?: return false
        }
        val configured = settings
        if (!configured.externalPttEnabled || !configured.externalPttBroadcastEnabled) {
            Log.w("ExternalPtt", "广播 PTT 拒绝：外部 PTT 或厂商广播未启用")
            return false
        }
        val hyteraPlatform = hyteraEvent != null || hyteraFallback
        if (hyteraPlatform) {
            if (!canUseBackground(configured)) return false
        } else {
            if (!foreground) return false
            val approved = configured.externalPttBroadcastPackage.trim()
            if (approved.isBlank() || senderPackage != approved) return false
        }
        val event = hyteraEvent ?: extraEvent(intent)
        // Hytera's own key path must use the same temporary-unlock path as the
        // POC callback.  Calling the generic broadcast start() here would be
        // rejected whenever the on-screen PTT lock is enabled.
        if (hyteraPlatform) {
            if (type == ExternalPttBroadcasts.DOWN) return handlePlatformPtt(true)
            if (type == ExternalPttBroadcasts.UP) {
                handlePlatformPtt(false)
                return true
            }
        }
        return when {
            type == ExternalPttBroadcasts.TOGGLE && event == KeyEvent.ACTION_DOWN -> {
                if (otherSourceActive()) status.value = "其他发射源正在工作"
                else if (!isActive() && start(configured, Source.BROADCAST)) armBroadcastReleaseTimeout()
                true
            }
            type == ExternalPttBroadcasts.TOGGLE && event == KeyEvent.ACTION_UP -> {
                stop("厂商广播松开")
                true
            }
            type == ExternalPttBroadcasts.TOGGLE -> {
                if (isActive()) stop("厂商广播切换")
                else if (otherSourceActive()) status.value = "其他发射源正在工作"
                else if (start(configured, Source.BROADCAST)) armBroadcastReleaseTimeout()
                true
            }
            type == ExternalPttBroadcasts.DOWN -> {
                if (start(configured, Source.BROADCAST)) armBroadcastReleaseTimeout()
                true
            }
            type == ExternalPttBroadcasts.UP -> {
                stop("厂商广播松开")
                true
            }
            else -> false
        }
    }

    @Synchronized
    fun stop(reason: String = "停止外部 PTT") {
        val token = ownedSession
        val hadHardwareUnlock = hardwareUnlockedPtt
        ownedSession = 0L
        ownedSource = Source.NONE
        mainHandler.removeCallbacks(broadcastReleaseTimeout)
        mainHandler.removeCallbacks(platformReleaseTimeout)
        VoiceTx.stopOwned(token)
        appContext?.let { runCatching { uk.hamdigital.hytera.HyteraPdc760Bridge.noteActivityPttUp(it) } }
        if (hadHardwareUnlock) {
            uk.hamdigital.core.PttLock.lock()
            hardwareUnlockedPtt = false
        }
        status.value = reason
    }

    @Synchronized
    private fun start(configured: Settings, source: Source): Boolean {
        if (VoiceTx.active.value) {
            if (otherSourceActive()) status.value = "其他发射源正在工作"
            return false
        }
        val ctx = appContext ?: return false
        val audioMode = ctx.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL
        if (audioMode != AudioManager.MODE_NORMAL) {
            status.value = "通话或通信音频模式中禁止发射"
            return false
        }
        val ok = VoiceTx.start(ctx, configured)
        if (ok) runCatching { uk.hamdigital.hytera.HyteraPdc760Bridge.noteActivityPttDown(ctx) }
        ownedSession = if (ok) VoiceTx.currentSession() else 0L
        ownedSource = if (ok) source else Source.NONE
        status.value = if (ok) "外部 PTT 正在发射" else VoiceTx.lastError.value.ifBlank { "外部 PTT 启动失败" }
        return ok
    }

    @Synchronized
    private fun armBroadcastReleaseTimeout() {
        mainHandler.removeCallbacks(broadcastReleaseTimeout)
        mainHandler.postDelayed(broadcastReleaseTimeout, BROADCAST_RELEASE_TIMEOUT_MS)
    }

    @Synchronized
    private fun armPlatformReleaseTimeout() {
        mainHandler.removeCallbacks(platformReleaseTimeout)
        mainHandler.postDelayed(platformReleaseTimeout, PLATFORM_RELEASE_TIMEOUT_MS)
    }

    private fun canUseBackground(configured: Settings): Boolean =
        foreground || configured.externalPttBackground || ExternalPttBroadcasts.isHyteraPlatform()

    private fun extraEvent(intent: Intent): Int {
        try {
            val extra: Parcelable? = if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            if (extra is KeyEvent) return extra.action
        } catch (_: Throwable) {}
        try {
            val bundle: Bundle? = intent.extras
            if (bundle != null) {
                for (key in bundle.keySet()) {
                    val value = bundle.get(key)
                    if (value is KeyEvent) return value.action
                }
            }
        } catch (_: Throwable) {}
        for (key in listOf("action", "keyAction", "key_action", "event", "keyEvent", "state", "android.intent.extra.KEY_ACTION")) {
            val value = runCatching { intent.getStringExtra(key) }.getOrNull()?.trim()?.lowercase() ?: continue
            if (value in setOf("down", "keydown", "key_down", "pressed", "0")) return KeyEvent.ACTION_DOWN
            if (value in setOf("up", "keyup", "key_up", "released", "1")) return KeyEvent.ACTION_UP
        }
        return -1
    }
}
