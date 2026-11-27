package uk.hamdigital.hytera

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import android.util.Log
import uk.hamdigital.ExternalPtt
import java.util.Locale

object HyteraPdc760Integration {
    private lateinit var context: Context
    private val listener = object : HyteraPdc760Bridge.Listener {
        override fun onHyteraStatus(message: String) {
            Log.i("ARCH-HYTERA", message)
        }

        override fun onPtt(down: Boolean): Boolean {
            val accepted = ExternalPtt.handlePlatformPtt(down)
            if (!accepted && down) Log.i("ARCH-HYTERA", "PDC PTT 被安全门禁拒绝")
            return accepted
        }

        override fun onChannelButton(down: Boolean) {
            if (!down) return
            HyteraKnobController.onButton(true)
            val enabled = HyteraKnobController.channelMode.value
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context, if (enabled) "频道步进模式：开" else "频道步进模式：关", Toast.LENGTH_SHORT).show()
            }
            Log.i("ARCH-HYTERA", "PDC 旋钮按下，频道步进模式=" + enabled)
        }
    }

    private fun supported(): Boolean {
        val model = Build.MODEL?.uppercase(Locale.US).orEmpty()
        return model in setOf("PDC760", "PTC760", "PDC680", "PTC680", "G2.0")
    }

    fun install(context: Context) {
        if (!supported()) return
        this.context = context.applicationContext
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
