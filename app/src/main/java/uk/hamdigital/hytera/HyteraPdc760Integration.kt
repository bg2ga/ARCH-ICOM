package uk.hamdigital.hytera

import android.content.Context
import android.os.Build
import android.util.Log
import uk.hamdigital.ExternalPtt
import java.util.Locale

object HyteraPdc760Integration {
    private val listener = object : HyteraPdc760Bridge.Listener {
        override fun onHyteraStatus(message: String) {
            Log.i("ARCH-HYTERA", message)
        }

        override fun onPtt(down: Boolean): Boolean {
            val accepted = ExternalPtt.handlePlatformPtt(down)
            if (!accepted && down) Log.i("ARCH-HYTERA", "PDC PTT 被安全门禁拒绝")
            return accepted
        }

        override fun onChannelKnob(next: Boolean) {
            Log.i("ARCH-HYTERA", if (next) "PDC 信道旋钮：下一项" else "PDC 信道旋钮：上一项")
        }
    }

    private fun supported(): Boolean {
        val model = Build.MODEL?.uppercase(Locale.US).orEmpty()
        return model in setOf("PDC760", "PTC760", "PDC680", "PTC680", "G2.0")
    }

    fun install(context: Context) {
        if (!supported()) return
        runCatching {
            HyteraPdc760Bridge.setListener(listener)
            HyteraPdc760Bridge.install(context.applicationContext)
        }.onFailure { Log.w("ARCH-HYTERA", "PDC760 桥接启动失败", it) }
    }

    fun noteNetworkReceive(context: Context, receiving: Boolean, speaker: String) {
        if (!supported()) return
        runCatching { HyteraPdc760Bridge.noteNetworkReceive(context.applicationContext, receiving, speaker) }
    }

    fun updateDisplay(context: Context, frequencyHz: Long, mode: String) {
        if (!supported() || frequencyHz <= 0L) return
        val text = String.format(
            Locale.US,
            "%d.%03d.%03d %s",
            frequencyHz / 1_000_000L,
            frequencyHz / 1_000L % 1_000L,
            frequencyHz % 1_000L,
            mode.ifBlank { "FM" },
        )
        runCatching { HyteraPdc760Bridge.setDisplay(context.applicationContext, text, "ARCH-ICOM", "") }
    }
}
