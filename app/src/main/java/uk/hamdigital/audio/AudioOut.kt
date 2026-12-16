package uk.hamdigital.audio

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import uk.hamdigital.rig.Ic705

/** Plays received PCM without changing the system media route. */
object AudioOut {
    private const val TAG = "AudioOut"
    val error = MutableStateFlow<String?>(null)
    @Volatile private var track: AudioTrack? = null
    @Volatile private var outputRate = 0
    @Volatile private var inputRate = 0
    @Volatile private var paused = false
    /** Only accepted output samples count. Opening or resuming an empty track does not. */
    @Volatile internal var lastWriteMs = -1L
        private set
    private val owners = mutableSetOf<Any>()
    private var resamplePos = 0.0
    private var previous = 0
    private var silence = ShortArray(0)
    private var pdc690Audio: AudioManager? = null
    @Volatile private var playbackRoute: Pdc690PlaybackRoute? = null

    @Synchronized
    internal fun configurePdc690(audio: AudioManager?) {
        pdc690Audio = audio
    }

    internal fun checkPlaybackRoute() {
        playbackRoute?.recheck()
    }

    /** Snapshot the track's actual route, without selecting a device or reading its name. */
    @Synchronized
    fun routeSummary(): String {
        val current = track ?: return "未播放"
        // MainActivity can open the track before the first received audio frame.
        if (paused || inputRate == 0) return "未播放"
        val state = runCatching { current.playState }.getOrNull() ?: return "播放状态未知"
        if (state != AudioTrack.PLAYSTATE_PLAYING) return "未播放"
        val type = runCatching { current.routedDevice?.type }.getOrNull()
        val rate = runCatching { current.sampleRate }.getOrNull()
        return OutputRoute.describe(type, rate, playbackRoute?.nativePort?.label)
    }

    private fun AudioTrack.ensurePlaying() {
        check(state == AudioTrack.STATE_INITIALIZED) { "播放器初始化失败" }
        if (playState != AudioTrack.PLAYSTATE_PLAYING) {
            playbackRoute?.invalidate()
            play()
        }
        check(playState == AudioTrack.PLAYSTATE_PLAYING) { "播放器未进入播放状态" }
    }

    @Synchronized
    fun open(owner: Any? = null): String? {
        val current = track
        if (current != null) {
            if (runCatching { current.ensurePlaying() }.isSuccess) {
                checkPlaybackRoute()
                if (owner != null) owners.add(owner)
                paused = false
                error.value = null
                return null
            }
            // A stale platform track may fail to restart after a route change.
            releaseTrack()
        }
        var last = "手机不支持可用的音频输出格式"
        for (rate in listOf(48000, 44100, 24000, 12000)) {
            try {
                val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (min <= 0) continue
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build())
                    .setAudioFormat(AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(maxOf(min, rate / 5 * 2))
                    .build()
                val route = pdc690Audio?.let { Pdc690PlaybackRoute(it, t) }
                try {
                    route?.start()
                    t.ensurePlaying()
                    playbackRoute = route
                    track = t
                    checkPlaybackRoute()
                } finally {
                    if (track !== t) {
                        route?.close()
                        runCatching { t.release() }
                    }
                }
                if (owner != null) owners.add(owner)
                outputRate = rate
                inputRate = 0
                paused = false
                resamplePos = 0.0
                previous = 0
                error.value = null
                Log.i(TAG, "音频输出已打开：${rate} Hz")
                return null
            } catch (e: Exception) {
                last = e.message ?: last
            }
        }
        error.value = "音频输出打开失败：$last"
        Log.w(TAG, error.value!!)
        return error.value
    }

    @Synchronized
    fun close(owner: Any? = null) {
        if (owner != null) {
            owners.remove(owner)
            if (owners.isNotEmpty()) return
        } else owners.clear()
        releaseTrack()
        error.value = null
    }

    private fun releaseTrack() {
        lastWriteMs = -1L
        val t = track
        playbackRoute?.close()
        playbackRoute = null
        track = null
        outputRate = 0
        inputRate = 0
        paused = false
        resamplePos = 0.0
        previous = 0
        if (t != null) {
            runCatching { t.pause() }
            runCatching { t.flush() }
            runCatching { t.stop() }
            runCatching { t.release() }
        }
    }

    /** Pause phone-side playback while the app is in the background. */
    @Synchronized
    fun pause() {
        lastWriteMs = -1L
        paused = true
        runCatching { track?.pause() }
        playbackRoute?.let {
            it.invalidate()
            runCatching { track?.flush() }
        }
    }

    /** Resume phone-side playback when the app returns to the foreground. */
    @Synchronized
    fun resume() {
        open()
    }

    /** Accepts protocol receive PCM at its native rate and converts it to the device's working rate. */
    @Synchronized
    fun writePcm(samples: ShortArray, count: Int, sampleRate: Int) {
        if (paused) return
        val out = track ?: return
        if (count <= 0 || outputRate <= 0 || sampleRate <= 0) return
        if (inputRate != sampleRate) {
            inputRate = sampleRate
            resamplePos = 0.0
            previous = 0
        }
        val muted = AudioIn.wifi && Ic705.muteNetworkPlayback()
        try {
            if (outputRate == sampleRate) {
                writeAvailable(out, samples, count, muted)
                return
            }
            val step = sampleRate.toDouble() / outputRate
            val target = (count / step).toInt() + 1
            val converted = ShortArray(target)
            var at = 0
            var generated = 0
            while (at < count && generated < converted.size) {
                val i = at.coerceAtMost(count - 1)
                val fraction = (resamplePos - at).coerceIn(0.0, 1.0)
                val a = if (at == 0) previous else samples[at - 1].toInt()
                val b = samples[i].toInt()
                converted[generated++] = (a + (b - a) * fraction).toInt().toShort()
                resamplePos += step
                at = resamplePos.toInt()
            }
            resamplePos -= count
            previous = if (muted) 0 else samples[count - 1].toInt()
            writeAvailable(out, converted, generated, muted)
        } catch (e: Exception) {
            error.value = "音频输出异常：${e.message ?: "未知错误"}"
            Log.w(TAG, error.value!!)
            releaseTrack()
        }
    }

    fun write12k(samples: ShortArray, count: Int) = writePcm(samples, count, 12000)

    private fun writeAvailable(out: AudioTrack, samples: ShortArray, count: Int, squelched: Boolean) {
        if (out.playState != AudioTrack.PLAYSTATE_PLAYING) {
            val result = runCatching { out.ensurePlaying() }
            if (result.isFailure || out.playState != AudioTrack.PLAYSTATE_PLAYING) {
                fail("播放器未能启动：" + (result.exceptionOrNull()?.message ?: "未知错误"))
                return
            }
            checkPlaybackRoute()
        }
        // Silence queued audio immediately and keep the track clock running. The decoder
        // shares the incoming PCM, so only substitute silence at the playback boundary.
        val route = playbackRoute
        val muted = route?.muteForWrite(squelched) ?: squelched
        if (route == null) runCatching { out.setVolume(if (muted) 0f else 1f) }
        if (muted && silence.size < count) silence = ShortArray(count)
        val data = if (muted) silence else samples
        var offset = 0
        var retries = 0
        while (offset < count) {
            val written = out.write(data, offset, count - offset, AudioTrack.WRITE_NON_BLOCKING)
            if (written == AudioTrack.ERROR_DEAD_OBJECT) {
                Log.w(TAG, "音频输出对象失效，正在重建")
                releaseTrack()
                open()
                return
            }
            if (written < 0) { fail("音频写入失败（$written）"); return }
            if (written == 0) {
                if (++retries > 2) return
                Thread.sleep(2)
                continue
            }
            retries = 0
            offset += written
            lastWriteMs = android.os.SystemClock.elapsedRealtime()
        }
    }

    private fun fail(message: String) {
        releaseTrack()
        error.value = message
        Log.w(TAG, message)
    }
}
