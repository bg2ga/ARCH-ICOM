package uk.hamdigital.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import uk.hamdigital.core.Settings
import uk.hamdigital.core.TxControl
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.IcomNet
import uk.hamdigital.rig.NetworkVoiceInput

object VoiceTx {
    val active = MutableStateFlow(false)
    val lastError = MutableStateFlow("")
    // Retain only the peak magnitudes of the most recent voice session.
    val inputPeak = MutableStateFlow(0)
    val outputPeak = MutableStateFlow(0)
    val hasSamples = MutableStateFlow(false)
    @Volatile internal var preparing = false
        private set

    private val lock = Any()
    private var recorder: TxMic.Capture? = null
    private var thread: Thread? = null
    @Volatile private var session = 0L
    private var networkInput: NetworkVoiceInput? = null

    fun start(ctx: Context, settings: Settings, onAccepted: (Long) -> Unit = {}): Boolean = synchronized(lock) {
        if (active.value) {
            lastError.value = "已有发射任务"
            return false
        }
        lastError.value = ""
        Transmitter.blocked(ctx, settings.callsign)?.let { why ->
            lastError.value = why
            return false
        }
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            lastError.value = "请先在 App 设置中授予麦克风权限"
            return false
        }
        if (settings.txLevel <= 0 || TxControl.txLevel <= 0f) {
            lastError.value = "发射音频电平为 0%，请在设置中调高发射音频电平"
            return false
        }
        val mySession = ++session
        val route = if (Ic705.net) IcomNet.voiceInput else null
        val generation = TxControl.snapshot()
        val dataMode = Ic705.state.value.data
        if (Transmitter.threadRunning) {
            lastError.value = "已有发射任务"
            return false
        }
        val capture = TxMic.open(ctx)
        val input = capture?.record
        if (capture == null || input == null) {
            lastError.value = TxMic.lastError.ifBlank { "麦克风初始化失败" }
            return false
        }
        val started = if (route != null) {
            Transmitter.reserveVoice(mySession) && route.begin(mySession, dataMode)
        } else
            Transmitter.startStream(ctx, settings.callsign, 12000, "VOICE", mySession) && Transmitter.streaming
        if (!started) {
            if (route != null) Transmitter.releaseVoice(mySession)
            capture.close()
            lastError.value = if (route != null) "网络语音输入不可用" else Transmitter.lastError.value.ifBlank { "PTT 启动失败" }
            return false
        }
        networkInput = route
        recorder = capture
        preparing = route != null
        hasSamples.value = false
        inputPeak.value = 0
        outputPeak.value = 0
        active.value = true
        onAccepted(mySession)
        thread = Thread({
            val captured = ShortArray(capture.frameSamples)
            val gain = TxMic.VoiceGain(if (route != null) settings.voiceBoostDb else 0)
            try {
                // Wait off the UI thread. A released key must never start a delayed stream.
                if (route != null) {
                    val error = route.prepare(mySession)
                    synchronized(lock) {
                        if (session != mySession || !active.value) return@Thread
                        check(error == null) { error.orEmpty() }
                        check(IcomNet.voiceInput === route && route.ready(mySession, Ic705.state.value.data)) {
                            "电台调制输入已变化"
                        }
                        check(Transmitter.startStream(ctx, settings.callsign, 12000, "VOICE", mySession, generation)) {
                            Transmitter.lastError.value.ifBlank { "PTT 启动失败" }
                        }
                        preparing = false
                    }
                }
                uk.hamdigital.ExternalPtt.notifyVoiceStarted(mySession)
                while (active.value && session == mySession) {
                    val n = input.read(captured, 0, captured.size)
                    if (n < 0) throw IllegalStateException("AudioRecord.read=$n")
                    if (n > 0 && active.value && session == mySession) {
                        val pcm = gain.frame(captured, n, capture.profile.rate, TxControl.txLevel)
                        val rawPeak = TxMic.peak(captured, n)
                        val pcmPeak = TxMic.peak(pcm)
                        synchronized(lock) {
                            if (session == mySession && active.value) {
                                inputPeak.value = maxOf(inputPeak.value, rawPeak)
                                outputPeak.value = maxOf(outputPeak.value, pcmPeak)
                                hasSamples.value = true
                            }
                        }
                        Transmitter.streamWrite(pcm, pcm.size, mySession)
                    }
                }
            } catch (e: Exception) {
                if (active.value && session == mySession) {
                    val reason = if (preparing) e.message ?: "网络语音输入不可用"
                        else "麦克风中断，已停止发射：" + (e.message ?: "未知错误")
                    synchronized(lock) {
                        if (session != mySession || !active.value) return@Thread
                        lastError.value = reason
                    }
                    uk.hamdigital.ExternalPtt.notifyVoiceFailure(mySession, reason)
                    stopSession(mySession, releaseTransmitter = true)
                }
            }
        }, "arch705-voice-tx").also { it.start() }
        true
    }

    fun stop() {
        val current = synchronized(lock) { session }
        stopSession(current, releaseTransmitter = true)
    }

    // The hardware timeout must be able to check ownership while startStream holds the lock.
    internal fun owns(expected: Long): Boolean = expected > 0L && active.value && session == expected

    internal fun stopOwned(expected: Long) {
        if (expected > 0L) stopSession(expected, releaseTransmitter = true)
    }

    internal fun cancelCapture(expected: Long = -1L) {
        if (expected <= 0L) return
        stopSession(expected, releaseTransmitter = false)
    }

    private fun stopSession(expected: Long, releaseTransmitter: Boolean) {
        val input: TxMic.Capture?
        val oldThread: Thread?
        val route: NetworkVoiceInput?
        var wasStreaming = false
        var stoppedSession = 0L
        synchronized(lock) {
            if (session != expected) return
            active.value = false
            preparing = false
            session++
            stoppedSession = session
            input = recorder
            route = networkInput
            networkInput = null
            recorder = null
            oldThread = thread
            thread = null
            oldThread?.interrupt()
            wasStreaming = Transmitter.streaming
        }
        input?.close()
        if (releaseTransmitter) {
            if (wasStreaming) Transmitter.stopStream("VOICE", expected)
            else if (route == null && synchronized(lock) { session == stoppedSession }) {
                if (Ic705.net) uk.hamdigital.rig.IcomNet.forceUnkey() else Ic705.ptt(false)
            }
        }
        if (route != null) {
            IcomNet.releaseVoiceInput(route, expected)
            Transmitter.releaseVoice(expected)
        }
        if (oldThread !== Thread.currentThread()) runCatching { oldThread?.join(300) }
    }
}
