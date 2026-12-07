package uk.hamdigital

import android.content.Context
import android.content.Intent
import android.os.Build
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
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
    @Volatile private var captureActive = false
    private var lastHandledCode = -1
    private var lastHandledAction = -1
    private var lastHandledAt = 0L
    private var lastBroadcastAction = ""
    private var lastBroadcastType = ""
    private var lastBroadcastEvent = Int.MIN_VALUE
    private var lastBroadcastAt = 0L
    @Volatile private var ownedSession = 0L
    @Volatile private var ownedSource = Source.NONE
    private val mainHandler = Handler(Looper.getMainLooper())
    private val broadcastReleaseTimeout = Runnable {
        stop("厂商广播未收到松开事件，已自动停止发射")
    }
    private val keyReleaseTimeout = Runnable {
        stop("实体键未收到松开事件，已自动停止发射")
    }
    private const val BROADCAST_RELEASE_TIMEOUT_MS = 15_000L
    private const val KEY_RELEASE_TIMEOUT_MS = 60_000L

    @Synchronized
    fun configure(ctx: Context, value: Settings) {
        appContext = ctx.applicationContext
        settings = value
        if (!value.externalPttEnabled && isActive()) {
            stop("外部 PTT 已关闭，发射已停止")
        } else if (ownedSource == Source.BROADCAST && !value.externalPttBroadcastEnabled) {
            stop("厂商广播 PTT 已关闭，发射已停止")
        } else if (ownedSource == Source.BROADCAST && !foreground && !value.externalPttBackground) {
            stop("后台广播 PTT 已关闭，发射已停止")
        }
    }

    fun setForeground(value: Boolean) { foreground = value }

    fun beginCapture() { captureActive = true }
    fun endCapture() { captureActive = false }

    fun isActive(): Boolean {
        val token = ownedSession
        return token > 0L && VoiceTx.owns(token)
    }

    fun canContinueInBackground(): Boolean =
        isActive() && (ownedSource == Source.KEY || ownedSource == Source.BROADCAST) && settings.externalPttEnabled && settings.externalPttBackground

    private fun otherSourceActive(): Boolean = VoiceTx.active.value && !isActive()

    @Synchronized
    fun handleKeyEvent(event: KeyEvent?, source: String): Boolean {
        if (event == null) return false
        val code = event.keyCode
        val action = event.action
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false
        lastProbe.value = Probe(code, KeyEvent.keyCodeToString(code), action, source, System.currentTimeMillis())
        if (captureActive) return false
        val configured = settings
        if (!configured.externalPttEnabled) return false
        if (source == "a11y" && !configured.externalPttA11yFallback) return false
        val ptt = configured.externalPttKeyCode
        val release = configured.externalPttReleaseKeyCode.takeIf { it != ptt } ?: 0
        if (ptt <= 0 || (code != ptt && code != release)) return false
        if (!canUseBackground(configured)) return isActive() && code == ptt
        val now = System.currentTimeMillis()
        if (code == lastHandledCode && action == lastHandledAction && now - lastHandledAt < 180L) return true
        lastHandledCode = code
        lastHandledAction = action
        lastHandledAt = now
        if (action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) {
            if (configured.externalPttKeyMode != "toggle") armKeyReleaseTimeout()
            return true
        }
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
            if (start(configured, Source.KEY)) armKeyReleaseTimeout()
        } else if (action == KeyEvent.ACTION_UP && release <= 0) {
            stop("按键松开")
        }
        return true
    }

    @Synchronized
    fun handleBroadcast(ctx: Context, intent: Intent?, senderPackage: String?): Boolean {
        if (intent == null) return false
        val action = intent.action ?: return false
        val type = ExternalPttBroadcasts.typeOf(action) ?: ExternalPttBroadcasts.inferType(action) ?: return false
        val configured = settings
        if ((!foreground && !configured.externalPttBackground) || !configured.externalPttEnabled || !configured.externalPttBroadcastEnabled) return false
        val approved = configured.externalPttBroadcastPackage.trim()
        if (approved.isNotBlank() && senderPackage != null && senderPackage != approved) return false
        if (approved.isNotBlank() && senderPackage == null && Build.VERSION.SDK_INT >= 34) return false
        val event = extraEvent(intent)
        val now = System.currentTimeMillis()
        if (action == lastBroadcastAction && type == lastBroadcastType && event == lastBroadcastEvent && now - lastBroadcastAt < 150L) return true
        lastBroadcastAction = action
        lastBroadcastType = type
        lastBroadcastEvent = event
        lastBroadcastAt = now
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
        ownedSession = 0L
        ownedSource = Source.NONE
        mainHandler.removeCallbacks(broadcastReleaseTimeout)
        mainHandler.removeCallbacks(keyReleaseTimeout)
        VoiceTx.stopOwned(token)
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
        if (audioMode == AudioManager.MODE_IN_CALL) {
            status.value = "电话通话中禁止发射"
            return false
        }
        val ok = VoiceTx.start(ctx, configured)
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

    private fun armKeyReleaseTimeout() {
        mainHandler.removeCallbacks(keyReleaseTimeout)
        mainHandler.postDelayed(keyReleaseTimeout, KEY_RELEASE_TIMEOUT_MS)
    }

    private fun canUseBackground(configured: Settings): Boolean =
        foreground || configured.externalPttBackground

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
