package uk.hamdigital.hytera

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import uk.hamdigital.ExternalPtt

internal fun isP60Model(model: String?) = model?.trim().equals("HYT-P60", ignoreCase = true)

/** P60 system PTT broadcasts and Meig side-key events. */
internal object P60Actions {
    const val DOWN = "android.intent.action.PTT.down"
    const val UP = "android.intent.action.PTT.up"
    const val MEIG = "com.meigsmart.meigkeyaccessibility.onkeyevent"

    fun customKey(code: Int, name: String): Int =
        if (code == 90 && name == "海能达 PDC PTT") 0 else code

    fun pressed(action: String?, key: Int = -1, operation: Int = -1): Boolean? = when (action) {
        DOWN -> true
        UP -> false
        MEIG -> if (key == 142 && operation in 0..1) operation == 0 else null
        else -> null
    }
}

/** One receiver for the lifetime of the radio service, including screen off. */
internal class P60Keys : BroadcastReceiver() {
    companion object {
        private val worker by lazy { Handler(HandlerThread("P60-keys").apply { start() }.looper) }
    }
    @Volatile private var closed = false
    private var held = false

    fun register(context: Context) {
        val filter = IntentFilter().apply {
            addAction(P60Actions.DOWN)
            addAction(P60Actions.UP)
            addAction(P60Actions.MEIG)
        }
        // On API 31 AndroidX uses the app's signature permission. The system
        // server can deliver hardware events, arbitrary installed apps cannot.
        ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (closed || isInitialStickyBroadcast) return
        val down = if (intent.action == P60Actions.MEIG) runCatching {
            P60Actions.pressed(intent.action, intent.getIntExtra("keycode", -1), intent.getIntExtra("action", -1))
        }.getOrNull() else P60Actions.pressed(intent.action)
        if (down == null) return
        val pending = goAsync()
        worker.post {
            try {
                // A duplicated edge must not re-key after the release watchdog.
                // Require a fresh release before accepting another press.
                if (!closed && down != held) {
                    held = down
                    ExternalPtt.handleP60Key(down)
                }
            } finally {
                pending.finish()
            }
        }
    }

    fun close() {
        closed = true
        worker.post { ExternalPtt.handleP60Key(false) }
    }
}
