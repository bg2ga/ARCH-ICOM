package uk.hamdigital

import android.app.Application
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Toast

/** A refusal carries text only. Never defer a key action or wake the screen. */
internal class PttNotice {
    companion object {
        // Native calls can still deliver mirrored edges to an idle background service.
        fun relevant(foreground: Boolean, enabled: Boolean, hasSession: Boolean) =
            foreground || (enabled && hasSession)
    }

    private var last = ""
    private var lastAt = 0L
    private var pending = false

    fun reject(reason: String, now: Long, interactive: Boolean): String? {
        val repeat = last == reason && now - lastAt in 0L until 2_500L
        last = reason
        lastAt = now
        if (repeat && !pending && interactive) return null
        pending = !interactive
        return if (pending) null else "PTT 未发射 · $reason"
    }

    fun resume(now: Long): String? {
        if (!pending) return null
        pending = false
        return if (now - lastAt in 0L..60_000L) "上次 PTT 未发射 · $last" else null
    }

    fun clear() {
        pending = false
        last = ""
    }
}

/** Accessed only from ExternalPtt's main handler. */
internal class PttFeedback(private val app: Application) {
    private val notice = PttNotice()
    private var toast: Toast? = null

    fun reject(reason: String) {
        val awake = app.getSystemService(PowerManager::class.java)?.isInteractive != false
        notice.reject(reason, SystemClock.elapsedRealtime(), awake)?.let(::show)
    }

    fun resume() = notice.resume(SystemClock.elapsedRealtime())?.let(::show)

    fun clear() {
        notice.clear()
        toast?.cancel()
        toast = null
    }

    private fun show(text: String) {
        toast?.cancel()
        toast = Toast.makeText(app, text, Toast.LENGTH_LONG).also { it.show() }
    }
}
