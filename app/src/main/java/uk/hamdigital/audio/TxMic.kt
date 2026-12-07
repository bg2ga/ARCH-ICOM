package uk.hamdigital.audio

import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.min

/** Robust phone/accessory microphone capture for ICOM WLAN transmit audio. */
internal object TxMic {
    data class Profile(val name: String, val source: Int, val rate: Int)
    data class Capture(val record: AudioRecord, val profile: Profile) {
        val frameSamples: Int get() = maxOf(1, profile.rate / 50)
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
        val mode = ctx.getSystemService(AudioManager::class.java)?.mode ?: AudioManager.MODE_NORMAL
        val order = if (mode == AudioManager.MODE_IN_COMMUNICATION) {
            listOf(profiles[3], profiles[0], profiles[1], profiles[2], profiles[4], profiles[5])
        } else profiles
        for (p in order) {
            var input: AudioRecord? = null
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
                input.startRecording()
                return Capture(input, p)
            } catch (_: Throwable) {
                runCatching { input?.release() }
            }
        }
        lastError = "麦克风初始化失败（已尝试 48k/16k/12k）"
        return null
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
