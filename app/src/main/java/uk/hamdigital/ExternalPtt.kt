package uk.hamdigital

import android.app.Application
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
import uk.hamdigital.audio.Transmitter
import uk.hamdigital.audio.VoiceTx
import uk.hamdigital.core.PttLock
import uk.hamdigital.core.Settings
import uk.hamdigital.hytera.P60Actions
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.IcomNet
import uk.hamdigital.rig.RigState

object ExternalPtt {
    private enum class Source { NONE, KEY, BROADCAST, P60 }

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
    private var feedback: PttFeedback? = null
    private var displayedSession = 0L
    @Volatile private var releaseTimeout: Runnable? = null
    private const val RELEASE_TIMEOUT_MS = 15_000L

    @Synchronized
    fun configure(ctx: Context, value: Settings) {
        appContext = ctx.applicationContext
        settings = value
        if (ownedSource == Source.P60 && (!acceptsVendorBroadcast() || !canUseBackground(value))) {
            stop("P60 实体键已关闭")
        } else if (!value.externalPttEnabled && isActive()) {
            stop("外部 PTT 已关闭，发射已停止")
        }
    }

    // Install before loading preferences, without making start() think the app is ready.
    internal fun installFeedback(app: Application) {
        feedback = PttFeedback(app)
    }

    fun setForeground(value: Boolean) {
        foreground = value
        if (value) mainHandler.post { feedback?.resume() }
    }

    private fun reject(reason: String): Boolean {
        status.value = reason
        val hasSession = IcomNet.hasActiveTarget() || Ic705.state.value.link == RigState.Link.CONNECTED
        if (PttNotice.relevant(foreground, settings.externalPttEnabled, hasSession)) {
            mainHandler.post { feedback?.reject(reason) }
        }
        return false
    }

    internal fun notifyDisabledKey() {
        if (foreground && !settings.externalPttEnabled) reject("实体键 PTT 已关闭，请查看设置 → 音频与发射")
    }

    internal fun notifyVoiceStarted(token: Long) {
        if (ownedSession != token) return
        // Keep vendor display calls off the audio worker and out of the key callback lock.
        mainHandler.post {
            synchronized(this) {
                if (ownedSession != token || !VoiceTx.owns(token) || !Transmitter.on.value) return@post
                status.value = "外部 PTT 正在发射"
            }
            displayedSession = token
            appContext?.let { runCatching { uk.hamdigital.hytera.HyteraPdc760Bridge.noteActivityPttDown(it) } }
        }
    }

    @Synchronized
    internal fun notifyVoiceFailure(token: Long, reason: String) {
        if (ownedSession != token || !VoiceTx.owns(token)) return
        // The capture worker stops this session after the callback returns.
        clearOwnership()
        reject(reason)
    }

    internal fun acceptsVendorBroadcast() = settings.externalPttEnabled && settings.externalPttBroadcastEnabled
    internal fun physicalKeysEnabled() = settings.externalPttEnabled

    fun isActive(): Boolean {
        val token = ownedSession
        return token > 0L && VoiceTx.owns(token)
    }

    fun canContinueInBackground(): Boolean =
        isActive() && (ownedSource == Source.KEY || ownedSource == Source.P60) && settings.externalPttEnabled &&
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
        if (source == "a11y" && !configured.externalPttA11yFallback) return false
        val hyteraKey = ExternalPttBroadcasts.isHyteraPlatform() && ExternalPttBroadcasts.isHyteraPttKey(code)
        val ptt = when {
            hyteraKey -> code
            ExternalPttBroadcasts.isP60() -> P60Actions.customKey(configured.externalPttKeyCode, configured.externalPttKeyName)
            else -> configured.externalPttKeyCode
        }
        val release = configured.externalPttReleaseKeyCode
        if (!hyteraKey && (ptt <= 0 || (code != ptt && code != release))) return false
        val initialDown = action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && code != release
        if (!configured.externalPttEnabled) {
            if (initialDown) notifyDisabledKey()
            return false
        }
        if (ownedSource == Source.P60 || ownedSource == Source.BROADCAST) return true
        if (!canUseBackground(configured)) {
            if (initialDown) reject("后台实体键 PTT 已关闭")
            return true
        }
        val now = System.currentTimeMillis()
        if (code == lastHandledCode && action == lastHandledAction && now - lastHandledAt < 80L) return true
        lastHandledCode = code
        lastHandledAction = action
        lastHandledAt = now
        if (action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) return true
        if (ExternalPttBroadcasts.isPdc690() && code == 284) {
            uk.hamdigital.hytera.Pdc690Keys.submit(action == KeyEvent.ACTION_DOWN)
            return true
        }
        if (code == release) {
            if (action == KeyEvent.ACTION_DOWN && ownedSource == Source.KEY) stop("松开键")
            return true
        }
        if (configured.externalPttKeyMode == "toggle") {
            if (action == KeyEvent.ACTION_DOWN) {
                if (isActive()) stop("切换键")
                else if (otherSourceActive()) reject("其他发射源正在工作")
                else start(configured, Source.KEY)
            }
        } else if (action == KeyEvent.ACTION_DOWN) {
            start(configured, Source.KEY)
        } else if (action == KeyEvent.ACTION_UP && release <= 0 && ownedSource == Source.KEY) {
            stop("按键松开")
        }
        return true
    }

    @Synchronized
    internal fun handleP60Key(down: Boolean) {
        if (down) {
            if (!acceptsVendorBroadcast()) {
                if (!settings.externalPttEnabled) notifyDisabledKey()
                else if (foreground) reject("P60 侧键已关闭，请查看设置 → 音频与发射")
                return
            }
            if (!canUseBackground(settings)) {
                reject("后台实体键 PTT 已关闭")
                return
            }
            if (isActive()) return
        } else if (ownedSource != Source.P60) return
        lastProbe.value = Probe(142, "P60 PTT", if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,
            "系统侧键", System.currentTimeMillis())
        if (down) handlePlatformPtt(true, p60 = true) else stop("P60 侧键已松开")
    }

    @Synchronized
    fun handlePlatformPtt(down: Boolean): Boolean = handlePlatformPtt(down, p60 = false)

    private fun handlePlatformPtt(down: Boolean, p60: Boolean): Boolean {
        val configured = settings
        if (!configured.externalPttEnabled) {
            Log.w("ExternalPtt", "PDC PTT 拒绝：外部 PTT 未启用")
            if (down) notifyDisabledKey()
            return false
        }
        if (down && !canUseBackground(configured)) {
            Log.w("ExternalPtt", "PDC PTT 拒绝：后台 PTT 未开启")
            return reject("后台实体键 PTT 已关闭")
        }
        if (down) {
            if (isActive()) {
                if (ownedSource == Source.KEY) armReleaseTimeout()
                return true
            }
            if (otherSourceActive()) {
                Log.w("ExternalPtt", "PDC PTT 拒绝：其他发射源正在工作")
                return reject("其他发射源正在工作")
            }

            if (ownedSession != 0L) clearOwnership()
            val wasLocked = PttLock.locked.value
            if (wasLocked) {
                hardwareUnlockedPtt = true
                PttLock.unlock()
            }
            val ok = start(configured, if (p60) Source.P60 else Source.KEY)
            Log.i(
                "ExternalPtt",
                "PDC PTT DOWN ok=$ok wasLocked=$wasLocked " +
                    "licensed=${uk.hamdigital.core.TxControl.licensed} " +
                    "hasCallsign=${configured.callsign.isNotBlank()} reason=${VoiceTx.lastError.value}",
            )
            if (ok) armReleaseTimeout() else restoreHardwareLock()
            return ok
        }

        if (ownedSource != Source.KEY) return true
        // Send OFF before any local audio cleanup that could block.
        if (isActive()) runCatching { IcomNet.forceUnkeyIfOwned(ownedSession) }
        stop("海能达 PTT 松开")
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
            if (hyteraEvent == KeyEvent.ACTION_DOWN) notifyDisabledKey()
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
        if (ownedSource != Source.NONE && ownedSource != Source.BROADCAST) return true
        return when {
            type == ExternalPttBroadcasts.TOGGLE && event == KeyEvent.ACTION_DOWN -> {
                if (otherSourceActive()) reject("其他发射源正在工作")
                else if (!isActive() && start(configured, Source.BROADCAST)) armReleaseTimeout()
                true
            }
            type == ExternalPttBroadcasts.TOGGLE && event == KeyEvent.ACTION_UP -> {
                if (ownedSource == Source.BROADCAST) stop("厂商广播松开")
                true
            }
            type == ExternalPttBroadcasts.TOGGLE -> {
                if (isActive()) stop("厂商广播切换")
                else if (otherSourceActive()) reject("其他发射源正在工作")
                else if (start(configured, Source.BROADCAST)) armReleaseTimeout()
                true
            }
            type == ExternalPttBroadcasts.DOWN -> {
                if (start(configured, Source.BROADCAST)) armReleaseTimeout()
                true
            }
            type == ExternalPttBroadcasts.UP -> {
                if (ownedSource == Source.BROADCAST) stop("厂商广播松开")
                true
            }
            else -> false
        }
    }

    @Synchronized
    fun stop(reason: String = "停止外部 PTT") {
        val token = ownedSession
        val p60 = ownedSource == Source.P60
        clearOwnership()
        // Match both owner and recording token. A delayed P60 release must
        // never unkey a different voice or data session after a reconnect.
        if (p60 && token > 0L) Transmitter.stopStream("VOICE", token)
        VoiceTx.stopOwned(token)
        status.value = reason
    }

    private fun restoreHardwareLock() {
        // Restore the previous UI lock without issuing a global stop against a different owner.
        if (hardwareUnlockedPtt) PttLock.locked.value = true
        hardwareUnlockedPtt = false
    }

    private fun clearOwnership() {
        val token = ownedSession
        ownedSession = 0L
        ownedSource = Source.NONE
        releaseTimeout?.let(mainHandler::removeCallbacks)
        releaseTimeout = null
        restoreHardwareLock()
        if (token > 0L) mainHandler.post {
            if (displayedSession != token) return@post
            displayedSession = 0L
            appContext?.let { runCatching { uk.hamdigital.hytera.HyteraPdc760Bridge.noteActivityPttUp(it) } }
        }
    }

    @Synchronized
    private fun start(configured: Settings, source: Source): Boolean {
        if (VoiceTx.active.value) {
            if (otherSourceActive()) reject("其他发射源正在工作")
            return false
        }
        if (ownedSession != 0L) clearOwnership()
        val ctx = appContext ?: return reject("正在读取设置，请稍后重新按键")
        val audioMode = ctx.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL
        if (audioMode == AudioManager.MODE_IN_CALL) {
            return reject("电话通话中禁止发射")
        }
        val ok = VoiceTx.start(ctx, configured) { token ->
            ownedSource = source
            ownedSession = token
        }
        if (!ok) return reject(VoiceTx.lastError.value.ifBlank { "外部 PTT 启动失败" })
        mainHandler.post { feedback?.clear() }
        status.value = "外部 PTT 已按下"
        return true
    }

    private fun armReleaseTimeout() {
        val token = ownedSession
        val source = ownedSource
        val reason = when (source) {
            Source.KEY -> "PDC PTT 松开事件丢失，已安全停止"
            Source.P60 -> "P60 未收到松开事件，已停止发射"
            Source.BROADCAST -> "厂商广播未收到松开事件，已自动停止发射"
            Source.NONE -> return
        }
        releaseTimeout?.let(mainHandler::removeCallbacks)
        val timeout = object : Runnable {
            private fun current() = releaseTimeout === this && ownedSession == token && ownedSource == source

            override fun run() {
                // A stuck platform callback must not delay the emergency release.
                if (source == Source.KEY && current() && VoiceTx.owns(token)) {
                    runCatching { IcomNet.forceUnkeyIfOwned(token) }
                }
                synchronized(this@ExternalPtt) {
                    if (current()) stop(reason)
                }
            }
        }
        releaseTimeout = timeout
        mainHandler.postDelayed(timeout, RELEASE_TIMEOUT_MS)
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
