package uk.hamdigital.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import uk.hamdigital.ExternalPttBroadcasts
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow

/** Robust phone/accessory microphone capture for ICOM WLAN transmit audio. */
internal object TxMic {
    data class Profile(val name: String, val source: Int, val rate: Int)
    class Capture(val record: AudioRecord, val profile: Profile, private val route: Pdc690MicRoute?) {
        val frameSamples: Int get() = maxOf(1, profile.rate / 50)

        fun close() {
            route?.close()
            runCatching { record.stop() }
            runCatching { record.release() }
        }
    }

    @Volatile var lastError: String = ""

    private val profiles = listOf(
        Profile("MIC_48K", MediaRecorder.AudioSource.MIC, 48_000),
        Profile("CAMCORDER_48K", MediaRecorder.AudioSource.CAMCORDER, 48_000),
        Profile("VOICE_REC_48K", MediaRecorder.AudioSource.VOICE_RECOGNITION, 48_000),
        Profile("VOICE_COMM_48K", MediaRecorder.AudioSource.VOICE_COMMUNICATION, 48_000),
        Profile("MIC_16K", MediaRecorder.AudioSource.MIC, 16_000),
        Profile("MIC_12K", MediaRecorder.AudioSource.MIC, 12_000),
    )

    @android.annotation.SuppressLint("MissingPermission")
    /** Open the best available 48 kHz profile, with 16/12 kHz fallbacks. */
    fun open(ctx: Context): Capture? {
        lastError = ""
        val audio = ctx.getSystemService(AudioManager::class.java)
        val mode = audio?.mode ?: AudioManager.MODE_NORMAL
        val order = if (mode == AudioManager.MODE_IN_COMMUNICATION) {
            listOf(profiles[3], profiles[0], profiles[1], profiles[2], profiles[4], profiles[5])
        } else profiles
        for (p in order) {
            var input: AudioRecord? = null
            var route: Pdc690MicRoute? = null
            try {
                val min = AudioRecord.getMinBufferSize(p.rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                if (min <= 0) continue
                val frameBytes = (p.rate / 50) * 2
                input = AudioRecord(
                    p.source,
                    p.rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(min, frameBytes * 4),
                )
                if (input.state != AudioRecord.STATE_INITIALIZED) {
                    input.release()
                    continue
                }
                if (audio != null && ExternalPttBroadcasts.isPdc690()) {
                    route = Pdc690MicRoute(audio, input)
                    route.start()
                }
                input.startRecording()
                if (input.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    route?.close()
                    input.release()
                    continue
                }
                return Capture(input, p, route)
            } catch (_: Throwable) {
                route?.close()
                runCatching { input?.release() }
            }
        }
        lastError = "无法启动麦克风，请检查录音权限和音频设备"
        return null
    }

    /** Include the magnitude of Short.MIN_VALUE without overflowing PCM16. */
    fun peak(samples: ShortArray, count: Int = samples.size): Int {
        var maximum = 0
        for (i in 0 until count) maximum = maxOf(maximum, abs(samples[i].toInt()))
        return maximum
    }

    /** One gain envelope per press. Never normalize quiet frames or carry attenuation into another call. */
    class VoiceGain(boostDb: Int) {
        private val boost = 10.0.pow(boostDb.coerceIn(0, 18) / 20.0)
        private var attenuation = 1.0

        fun frame(input: ShortArray, count: Int, rate: Int, level: Float): ShortArray {
            val pcm = downsampleTo12k(input, count, rate)
            if (pcm.isEmpty()) return pcm
            val gain = level.coerceIn(0f, 1f) * boost
            if (boost == 1.0) {
                if (gain < 1.0) for (i in pcm.indices) pcm[i] = (pcm[i] * gain).toInt().toShort()
                return pcm
            }
            // Limit the entire frame to -3 dBFS before converting to PCM16. Recover over 250 ms.
            val peak = peak(pcm) * gain
            val ceiling = if (peak > 23170.0) 23170.0 / peak else 1.0
            val start = min(attenuation, ceiling)
            attenuation = min(ceiling, 1.0 - (1.0 - start) * exp(-pcm.size / 3000.0))
            val step = (attenuation - start) / pcm.size
            for (i in pcm.indices) pcm[i] = (pcm[i] * gain * (start + i * step)).toInt().toShort()
            return pcm
        }
    }

    /** Convert a captured frame to the ICOM 12 kHz PCM16 stream. */
    fun downsampleTo12k(input: ShortArray, n: Int, rate: Int): ShortArray {
        if (n <= 0) return ShortArray(0)
        if (rate == 12_000) return input.copyOf(min(n, input.size))
        val step = rate.toDouble() / 12_000.0
        val outN = maxOf(1, (n / step).toInt())
        val out = ShortArray(outN)
        for (i in 0 until outN) {
            val start = (i * step).toInt().coerceIn(0, n - 1)
            val end = ((i + 1) * step).toInt().coerceIn(start + 1, n)
            var sum = 0
            for (j in start until end) sum += input[j]
            out[i] = (sum / (end - start)).toShort()
        }
        return out
    }
}
