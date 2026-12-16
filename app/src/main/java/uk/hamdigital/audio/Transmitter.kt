// Transmitting: keys the IC-705 over CI-V (PTT), plays the audio to the radio's USB sound card, and unkeys it. One
// transmission at a time, on its own thread. Safety: nothing is sent unless the radio's CI-V is connected (so PTT can
// be released), the USB sound card is there (never the phone's speaker), and a callsign is set; a watchdog ends any
// transmission after 2 minutes 10 s (WSPR's 110.6 s is the longest); Halt stops at once. The link is checked again when
// keying (a transmission is often arranged seconds ahead) and all through: if the radio's CI-V or the WiFi link goes,
// the transmission stops there (0.10.4: a WSPR beacon "sent" 110 s with the link closed, then carried on when it was
// back). [owner] says which mode is sending, so opening another mode can stop it (TxControl).
package uk.hamdigital.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uk.hamdigital.core.PttLock
import uk.hamdigital.core.RigModel
import uk.hamdigital.core.TxControl
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.RigState
import java.util.Locale

internal fun radioRestriction(model: RigModel, state: RigState): String {
    if (!model.canTransmit(state.freqHz)) {
        val mhz = "%.6f".format(Locale.ROOT, state.freqHz / 1_000_000.0).trimEnd('0').trimEnd('.')
        return "$mhz MHz 超出 ${model.displayName} 的发射频段"
    }
    return "当前 ${state.mode} 模式不支持发射"
}

object Transmitter {
    private val _on = MutableStateFlow(false)         // transmitting now
    val on: StateFlow<Boolean> = _on
    val lastError = MutableStateFlow("")              // why the last transmission did not happen
    @Volatile private var stop = false                // Halt
    @Volatile private var thread: Thread? = null      // the transmission
    @Volatile var owner = ""; private set             // the mode sending (Mode.name: "FT8", "WSPR" ...)
    @Volatile private var pendingVoice = 0L
    val threadRunning: Boolean get() = thread != null || streamOn || pendingVoice != 0L
    private const val WATCHDOG_MS = 130_000L          // longest allowed transmission - or the transmission's own length and 10 s, if longer (SSTV's PD 290 is 289 s)

    /** The IC-705's (or any) USB sound card's output, if plugged in. */
    fun usbOutput(ctx: Context): AudioDeviceInfo? =
        ctx.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            ?.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }

    /** Why sending is not possible now, or null if it is. */
    fun blocked(ctx: Context, callsign: String): String? = when {
        uk.hamdigital.core.TxSafety.inCommunicationMode() -> "电话通话中禁止发射"
        uk.hamdigital.core.PttLock.locked.value -> "PTT 已锁定，请先解锁"
        callsign.isBlank() -> "请在“设置 → 我的台站”中填写呼号"
        !uk.hamdigital.core.TxControl.licensed -> "请在“设置 → 音频与发射”中确认发射许可"
        Ic705.state.value.link != RigState.Link.CONNECTED -> "${Ic705.model.value.displayName} 控制链路未连接，无法发射"
        !uk.hamdigital.rig.IcomNet.radioStateReady() -> "正在读取电台状态，请稍候"
        !Ic705.model.value.canTransmit(Ic705.state.value.freqHz, Ic705.state.value.mode) ->
            radioRestriction(Ic705.model.value, Ic705.state.value)
        Ic705.net -> if (uk.hamdigital.rig.IcomNet.transmitPathReady()) null else "${Ic705.model.value.displayName} 音频通道尚未就绪"
        usbOutput(ctx) == null -> "未发现 ${Ic705.model.value.displayName} USB 声卡"
        else -> null
    }

    /**
     * Send [audio] ([rate] Hz mono) starting at [startAtMs] (UTC epoch ms; 0 = now): PTT on, the audio, PTT off.
     * [tag] is the mode sending (Mode.name). [onDone] runs afterwards (true if it was all sent). Returns false (with
     * lastError set) if it cannot start.
     */
    fun send(ctx: Context, callsign: String, audio: ShortArray, rate: Int, startAtMs: Long = 0, tag: String = "", onDone: (Boolean) -> Unit = {}, expectedGeneration: Long = -1L): Boolean = synchronized(streamLock) {
        blocked(ctx, callsign)?.let { lastError.value = it; return false } // safety first
        if (threadRunning) { lastError.value = "已有发射任务"; return false }
        val txToken = TxControl.beginTxIfCurrent(expectedGeneration) ?: run {
            lastError.value = "发射已取消，未启动"
            return false
        }
        if (!acquireOneShotFocus(ctx, txToken)) {
            TxControl.cancelTx()
            lastError.value = "音频通道被其他应用占用，未发射"
            return false
        }
        owner = tag
        startOneShotWatchdog(txToken, maxOf(WATCHDOG_MS, audio.size * 1000L / rate + 10_000L))
        if (Ic705.net) return sendNet(audio, rate, startAtMs, onDone, txToken) // over WiFi
        val dev = usbOutput(ctx)!!                    // the radio's sound card
        stop = false; lastError.value = ""
        thread = Thread({
            var ok = false
            var track: AudioTrack? = null
            try {
                val wait = startAtMs - System.currentTimeMillis() - 60 // key 60 ms before the audio starts
                if (wait > 0) Thread.sleep(wait)
                if (stop || !TxControl.isCurrent(txToken)) return@Thread
                if (Ic705.state.value.link != RigState.Link.CONNECTED) { lastError.value = "发射前控制链路已断开，未发送"; return@Thread } // (checked again: arranged seconds ago)
                track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), rate / 5 * 2)) // 0.2 s
                    .build()
                val keyedNow = synchronized(streamLock) {
                    if (stop || PttLock.locked.value || !TxControl.isCurrent(txToken)) false
                    else {
                        track.setPreferredDevice(dev)         // the radio, never the speaker
                        if (!Ic705.ptt(true)) false else { keyed(true); true } // key the transmitter
                    }
                }
                if (!keyedNow) { lastError.value = "PTT 已锁定或发射已取消，未发射"; return@Thread }
                Thread.sleep(maxOf(0L, minOf(60L, startAtMs - System.currentTimeMillis()))) // (the rest of the keying lead)
                track.play()
                val t0 = System.currentTimeMillis()
                var i = 0
                val watchdog = maxOf(WATCHDOG_MS, audio.size * 1000L / rate + 10_000) // (the audio's own length, with time to spare)
                while (i < audio.size && !stop && System.currentTimeMillis() - t0 < watchdog) { // in 50 ms pieces, so Halt is quick
                    if (Ic705.state.value.link != RigState.Link.CONNECTED) { lastError.value = "发射期间控制链路断开，已停止"; break }
                    val n = minOf(rate / 20, audio.size - i)
                    val w = track.write(audio, i, n)   // blocks while the buffer is full
                    if (w <= 0) break
                    i += w
                }
                if (!stop) { val tail = 250L; Thread.sleep(tail) } // let the buffered audio play out
                ok = i >= audio.size && !stop
            } catch (e: Exception) {
                lastError.value = "发射失败：${e.message ?: "未知错误"}"
            } finally {
                forcePttOff()
                stopOneShotWatchdog()
                releaseOneShotFocus()
                try { track?.stop() } catch (e: Exception) { }; track?.release()
                keyed(false); thread = null
                onDone(ok)
            }
        }, "tx").apply { priority = Thread.MAX_PRIORITY; start() }
        return true
    }

    /** Over WiFi: PTT (which opens the transmit stream), the audio as 12 kHz floats to the protocol code, which sends it
     *  in real time, then PTT off when it has had time to go. */
    private fun sendNet(audio: ShortArray, rate: Int, startAtMs: Long, onDone: (Boolean) -> Unit, txToken: Long): Boolean {
        stop = false; lastError.value = ""
        val n = (audio.size.toLong() * 12000 / rate).toInt() // samples at 12 kHz
        val f = FloatArray(n) { i -> val p = i.toDouble() * rate / 12000; val k = p.toInt(); val a = audio[minOf(k, audio.size - 1)]; val b = audio[minOf(k + 1, audio.size - 1)]; ((a + (b - a) * (p - k)) / 32768.0).toFloat() } // resampled
        thread = Thread({
            var ok = false
            try {
                val wait = startAtMs - System.currentTimeMillis() - 60; if (wait > 0) Thread.sleep(wait) // key 60 ms before
                if (stop || !TxControl.isCurrent(txToken)) return@Thread
                val link = uk.hamdigital.rig.IcomNet.rig // the link it goes out on
                if (link == null || !uk.hamdigital.rig.IcomNet.radioStateReady() || !uk.hamdigital.rig.IcomNet.transmitPathReady()) { lastError.value = "${Ic705.model.value.displayName} 参数或音频/控制通道未就绪，未发送"; return@Thread } // (checked again: arranged seconds ago)
                val keyedNow = synchronized(streamLock) {
                    if (stop || PttLock.locked.value || !TxControl.isCurrent(txToken)) false
                    else if (!Ic705.ptt(true)) false else { keyed(true); true }
                }
                if (!keyedNow) { lastError.value = "PTT 已锁定、发射已取消或指令未发送"; return@Thread }
                Thread.sleep(60)
                if (!uk.hamdigital.rig.IcomNet.sendAudio(f)) { lastError.value = "${Ic705.model.value.displayName} 音频通道未就绪，已停止发射"; return@Thread }
                val end = System.currentTimeMillis() + n * 1000L / 12000 + 200
                var lastPackets = uk.hamdigital.rig.IcomNet.oneShotPackets()
                var lastProgressMs = System.currentTimeMillis()
                var dropped = false
                while (!stop && System.currentTimeMillis() < end) {
                    if (!TxControl.isCurrent(txToken) || uk.hamdigital.rig.IcomNet.rig !== link || !uk.hamdigital.rig.IcomNet.txAudioReady()) {
                        dropped = true; lastError.value = "${Ic705.model.value.displayName} 音频链路中断，已停止发射"; break
                    }
                    val now = System.currentTimeMillis()
                    val packets = uk.hamdigital.rig.IcomNet.oneShotPackets()
                    if (packets != lastPackets) { lastPackets = packets; lastProgressMs = now }
                    else if (now - lastProgressMs > 750L) { dropped = true; lastError.value = "${Ic705.model.value.displayName} TX 音频流停滞，已停止发射"; break }
                    if (!uk.hamdigital.rig.IcomNet.oneShotActive() && now < end - 500L) {
                        dropped = true; lastError.value = "${Ic705.model.value.displayName} TX 音频线程提前退出，已停止发射"; break
                    }
                    Thread.sleep(20)
                }
                ok = !stop && !dropped
            } catch (e: Exception) { lastError.value = "发射失败：${e.message ?: "未知错误"}" }
            finally {
                forcePttOff()
                stopOneShotWatchdog()
                releaseOneShotFocus()
                keyed(false); thread = null; onDone(ok)
            }
        }, "tx-net").apply { priority = Thread.MAX_PRIORITY; start() }
        return true
    }

    private val sent = ArrayDeque<LongArray>()        // the last few transmissions: [keyed, unkeyed] UTC ms (unkeyed MAX while on)

    private fun keyed(on: Boolean) {                  // PTT on / off: noted for sentDuring
        synchronized(sent) {
            if (on) { sent.addLast(longArrayOf(System.currentTimeMillis(), Long.MAX_VALUE)); while (sent.size > 8) sent.removeFirst() }
            else sent.lastOrNull()?.let { if (it[1] == Long.MAX_VALUE) it[1] = System.currentTimeMillis() }
        }
        _on.value = on
    }

    /** Whether the app transmitted at any time from [fromMs] to [toMs] (UTC ms). The radio passes its own transmit audio
     *  back while keyed, so a slot we sent in decodes as our own message at +40 dB (found on the air, 0.8.6): the
     *  decoders skip such slots, as WSJT-X does - the radio hears nobody else while it transmits. */
    fun sentDuring(fromMs: Long, toMs: Long): Boolean = synchronized(sent) { sent.any { it[0] < toMs && it[1] > fromMs } }

    // ---- A stream: audio made as it goes (FreeDV voice while the talk button is held) ----
    @Volatile private var streamOn = false            // streaming now
    private var streamTrack: AudioTrack? = null       // USB: the radio's sound card
    private var streamRate = 8000                     // the stream's sample rate
    private var rsT = 0.0; private var rsPrev: Short = 0 // WiFi: resampling to 12 kHz (position, last sample)
    private var streamWatch: java.util.Timer? = null  // the time-out and the link check
    private var streamFocusManager: AudioManager? = null
    private var borrowedStreamFocus: (() -> Unit)? = null
    private var borrowedOneShotFocus: (() -> Unit)? = null
    private var streamFocusRequest: Any? = null
    private var streamLegacyFocusListener: AudioManager.OnAudioFocusChangeListener? = null
    private var oneShotFocusManager: AudioManager? = null
    private var oneShotFocusRequest: Any? = null
    private var oneShotLegacyFocusListener: AudioManager.OnAudioFocusChangeListener? = null
    private var oneShotWatch: java.util.Timer? = null
    private const val STREAM_MAX_MS = 120_000L        // longest voice stream (2 minutes): a stuck PTT releases here
    private val streamLock = Any()

    // Reserve the transmitter while the radio confirms its modulation input.
    internal fun reserveVoice(token: Long): Boolean = synchronized(streamLock) {
        if (threadRunning || token <= 0L) return false
        pendingVoice = token
        true
    }

    internal fun releaseVoice(token: Long) = synchronized(streamLock) {
        if (pendingVoice == token) pendingVoice = 0L
    }
    @Volatile private var streamWriteCount = 0L
    @Volatile private var streamSourceToken = 0L

    /** Key the radio for a stream of [rate] Hz audio from mode [tag] (then streamWrite, stopStream). False (with
     *  lastError) if it cannot start - the same checks as send. */
    fun startStream(
        ctx: Context, callsign: String, rate: Int, tag: String, sourceToken: Long = 0L,
        expectedGeneration: Long = -1L,
    ): Boolean = synchronized(streamLock) {
        blocked(ctx, callsign)?.let { lastError.value = it; return false }
        val voiceToken = if (tag == "VOICE" && expectedGeneration >= 0L) sourceToken else 0L
        if (thread != null || streamOn || pendingVoice != voiceToken) { lastError.value = "已有发射任务"; return false }
        if (Ic705.net && !uk.hamdigital.rig.IcomNet.streamAvailable()) { lastError.value = "${Ic705.model.value.displayName} 音频/CI-V 通道未就绪"; return false }
        if (voiceToken != 0L && !Ic705.net) { lastError.value = "语音连接已断开"; return false }
        val txToken = TxControl.beginTxIfCurrent(expectedGeneration) ?: run {
            lastError.value = "语音请求已取消"
            return false
        }
        if (!acquireStreamFocus(ctx, txToken)) {
            TxControl.cancelTx()
            lastError.value = "音频通道被其他应用占用，未发射"
            return false
        }
        owner = tag
        stop = false; lastError.value = ""; streamRate = rate; rsT = 0.0; rsPrev = 0; streamFrames = 0; streamGeneration = txToken
        streamWriteCount = 0L; streamSourceToken = sourceToken
        val link = uk.hamdigital.rig.IcomNet.rig
        var track: AudioTrack? = null
        try {
            if (PttLock.locked.value || !TxControl.isCurrent(txToken)) throw IllegalStateException("PTT 已锁定")
            if (Ic705.net) {
                if (!uk.hamdigital.rig.IcomNet.streamStart()) throw IllegalStateException("TX 音频流启动失败")
                if (!Ic705.ptt(true, voiceToken)) throw IllegalStateException("PTT 指令未发送")
                if (!uk.hamdigital.rig.IcomNet.streamHealthy()) throw IllegalStateException("TX 音频流未进入运行状态")
            } else {
                if (voiceToken != 0L) throw IllegalStateException("语音连接已断开")
                track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), rate / 5 * 2))
                    .build()
                track.setPreferredDevice(usbOutput(ctx))
                track.play()
                if (!Ic705.ptt(true)) throw IllegalStateException("PTT 指令未发送")
            }
            streamOn = true
            pendingVoice = 0L
            keyed(true)
        } catch (e: Exception) {
            streamOn = false
            if (Ic705.net) { uk.hamdigital.rig.IcomNet.streamStop(); uk.hamdigital.rig.IcomNet.forceUnkey() }
            else { Ic705.ptt(false); Ic705.ptt(false) }
            runCatching { track?.stop() }; runCatching { track?.release() }
            keyed(false)
            releaseStreamFocus()
            lastError.value = "发射启动失败：" + (e.message ?: "未知错误")
            return false
        }
        streamTrack = track
        val startMs = System.currentTimeMillis()
        var lastTxPackets = -1L
        var lastTxProgressMs = startMs
        var lastWrites = -1L
        var lastWriteProgressMs = startMs
        streamWatch = java.util.Timer("tx-stream", true).apply {
            schedule(object : java.util.TimerTask() { override fun run() {
                val now = System.currentTimeMillis()
                if (Ic705.net) {
                    val packets = uk.hamdigital.rig.IcomNet.streamPackets()
                    if (packets != lastTxPackets) {
                        lastTxPackets = packets
                        lastTxProgressMs = now
                    }
                }
                val writes = streamWriteCount
                if (writes != lastWrites) {
                    lastWrites = writes
                    lastWriteProgressMs = now
                }
                val why = when {
                    now - startMs > STREAM_MAX_MS -> "发射超过 2 分钟，已自动停止"
                    !TxControl.isCurrent(streamGeneration) -> "发射已被后台安全机制停止"
                    Ic705.net && (uk.hamdigital.rig.IcomNet.rig !== link || !uk.hamdigital.rig.IcomNet.loggedIn || !uk.hamdigital.rig.IcomNet.streamHealthy()) -> "${Ic705.model.value.displayName} TX 音频链路中断，已停止发射"
                    Ic705.net && now - lastTxProgressMs > 750L -> "${Ic705.model.value.displayName} TX 音频流停滞，已停止发射"
                    now - lastWriteProgressMs > 750L -> "音频源中断，已停止发射"
                    !Ic705.net && Ic705.state.value.link != RigState.Link.CONNECTED -> "${Ic705.model.value.displayName} 控制链路断开，已停止发射"
                    else -> null
                }
                if (why != null) { lastError.value = why; stopStream(expectedGeneration = txToken) }
            } }, 200, 200)
        }
        true
    }

    /** The stream's next samples (at its rate). Blocks briefly over USB while the sound card's buffer is full. */
    fun streamWrite(s: ShortArray, n: Int = s.size, sourceToken: Long = 0L) {
        if (!streamOn || (sourceToken != 0L && sourceToken != streamSourceToken)) return
        streamWriteCount++
        if (Ic705.net) {                              // to 12 kHz (linear), into the network queue
            // A 12 kHz stream is already at the ICOM rate. Running it through
            // the fractional interpolator would emit an extra sample every
            // 20 ms and make the TX FIFO drift.
            if (streamRate == 12_000) {
                uk.hamdigital.rig.IcomNet.streamPush(s, n)
                return
            }
            val step = streamRate / 12000.0; val out = ShortArray((n / step).toInt() + 2); var m = 0
            for (i in 0 until n) { val cur = s[i]
                while (rsT <= 1.0 && m < out.size) { out[m++] = (rsPrev + (cur - rsPrev) * rsT).toInt().toShort(); rsT += step }
                rsT -= 1.0; rsPrev = cur }
            uk.hamdigital.rig.IcomNet.streamPush(out, m)
        } else streamTrack?.let { t -> try { val w = t.write(s, 0, n); if (w > 0) streamFrames += w } catch (e: Exception) { } }
    }
    private var streamFrames = 0L                     // USB: samples written to the sound card this stream
    @Volatile private var streamGeneration = 0L

    /** Wait (up to 3 s) until the audio written so far has gone out to the radio - before stopStream, so the end of
     *  an over (RADE: the end-of-over frame with the callsign) is not cut off. */
    fun drainStream() {
        val until = System.currentTimeMillis() + 3000
        while (streamOn && System.currentTimeMillis() < until) {
            val left = if (Ic705.net) uk.hamdigital.rig.IcomNet.streamQueued() // WiFi: samples still in the queue
                       else streamTrack?.let { t -> (streamFrames - (t.playbackHeadPosition.toLong() and 0xFFFFFFFFL)).toInt() } ?: 0 // USB: not yet played
            if (left <= 0) break
            Thread.sleep(20)
        }
        if (streamOn) Thread.sleep(60)               // (the last packet / buffer on its way)
    }

    /** End the stream: always force PTT off, even if the stream was already marked stopped. */
    fun stopStream(expectedOwner: String? = null, expectedSourceToken: Long? = null, expectedGeneration: Long? = null) {
        var stopped = false
        var sourceToken = 0L
        synchronized(streamLock) {
            // Focus and watchdog callbacks use the TX generation to identify the active stream.
            if (expectedGeneration != null && (!streamOn || streamGeneration != expectedGeneration)) return
            if (expectedOwner != null && owner != expectedOwner) return
            if (expectedSourceToken != null && streamSourceToken != expectedSourceToken) return
            sourceToken = streamSourceToken
            val wasOn = streamOn
            streamOn = false; streamWatch?.cancel(); streamWatch = null
            if (wasOn && Ic705.net) uk.hamdigital.rig.IcomNet.streamStop()
            streamTrack?.let { t -> try { t.stop() } catch (e: Exception) { }; t.release() }; streamTrack = null
            if (Ic705.net) uk.hamdigital.rig.IcomNet.forceUnkey()
            else repeat(2) { Ic705.ptt(false) }
            keyed(false)
            releaseStreamFocus()
            streamSourceToken = 0L
            stopped = true
        }
        if (stopped) VoiceTx.cancelCapture(sourceToken)
    }

    private fun acquireStreamFocus(ctx: Context, txToken: Long): Boolean {
        val onLoss = { stopStream(expectedGeneration = txToken) }
        if (Pdc690AudioFocus.borrow(onLoss)) {
            borrowedStreamFocus = onLoss
            return true
        }
        val manager = ctx.getSystemService(AudioManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT < 26) {
            val listener = AudioManager.OnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                    onLoss()
                }
            }
            if (manager.requestAudioFocus(listener, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
            streamFocusManager = manager
            streamLegacyFocusListener = listener
            return true
        }
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                    onLoss()
                }
            }
            .build()
        if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        streamFocusManager = manager
        streamFocusRequest = request
        return true
    }

    private fun releaseStreamFocus() {
        borrowedStreamFocus?.let { Pdc690AudioFocus.finish(it) }
        borrowedStreamFocus = null
        val request = streamFocusRequest
        val legacy = streamLegacyFocusListener
        val manager = streamFocusManager
        streamFocusRequest = null
        streamLegacyFocusListener = null
        streamFocusManager = null
        if (request != null && Build.VERSION.SDK_INT >= 26) runCatching {
            val requestClass = Class.forName("android.media.AudioFocusRequest")
            if (requestClass.isInstance(request)) {
                AudioManager::class.java.getMethod("abandonAudioFocusRequest", requestClass).invoke(manager, request)
            }
        }
        else if (legacy != null) runCatching { manager?.abandonAudioFocus(legacy) }
    }

    private fun acquireOneShotFocus(ctx: Context, txToken: Long): Boolean {
        val onLoss: () -> Unit = {
            synchronized(streamLock) {
                if (TxControl.isCurrent(txToken) && thread != null) {
                    TxControl.cancelTx()
                    stop = true
                    forcePttOff()
                }
            }
        }
        if (Pdc690AudioFocus.borrow(onLoss)) {
            borrowedOneShotFocus = onLoss
            return true
        }
        val manager = ctx.getSystemService(AudioManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT < 26) {
            val listener = AudioManager.OnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                    onLoss()
                }
            }
            if (manager.requestAudioFocus(listener, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
            oneShotFocusManager = manager
            oneShotLegacyFocusListener = listener
            return true
        }
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAcceptsDelayedFocusGain(false)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                    onLoss()
                }
            }
            .build()
        if (manager.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        oneShotFocusManager = manager
        oneShotFocusRequest = request
        return true
    }

    private fun releaseOneShotFocus() {
        borrowedOneShotFocus?.let { Pdc690AudioFocus.finish(it) }
        borrowedOneShotFocus = null
        val request = oneShotFocusRequest
        val legacy = oneShotLegacyFocusListener
        val manager = oneShotFocusManager
        oneShotFocusRequest = null
        oneShotLegacyFocusListener = null
        oneShotFocusManager = null
        if (request != null && Build.VERSION.SDK_INT >= 26) runCatching {
            val requestClass = Class.forName("android.media.AudioFocusRequest")
            if (requestClass.isInstance(request)) {
                AudioManager::class.java.getMethod("abandonAudioFocusRequest", requestClass).invoke(manager, request)
            }
        }
        else if (legacy != null) runCatching { manager?.abandonAudioFocus(legacy) }
    }

    private fun forcePttOff() {
        if (Ic705.net) uk.hamdigital.rig.IcomNet.forceUnkey()
        else repeat(2) { Ic705.ptt(false) }
    }
    private fun startOneShotWatchdog(txToken: Long, durationMs: Long) {
        stopOneShotWatchdog()
        oneShotWatch = java.util.Timer("tx-one-shot-watch", true).apply {
            schedule(object : java.util.TimerTask() {
                override fun run() {
                    if (!TxControl.isCurrent(txToken)) return
                    TxControl.cancelTx()
                    stop = true
                    forcePttOff()
                    keyed(false)
                    thread?.interrupt()
                }
            }, maxOf(1_000L, durationMs))
        }
    }

    private fun stopOneShotWatchdog() {
        oneShotWatch?.cancel()
        oneShotWatch = null
    }
    /** Streaming now. */
    val streaming get() = streamOn

    /** Stop transmitting now (and drop a transmission waiting to start, or end a stream). */
    fun halt() {
        var shouldStopStream = false
        synchronized(streamLock) {
            TxControl.cancelTx(); stop = true
            shouldStopStream = streamOn
            forcePttOff()
            releaseOneShotFocus()
            thread?.interrupt()
        }
        if (shouldStopStream) stopStream()
    }
}
