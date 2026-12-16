package uk.hamdigital.hytera

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import uk.hamdigital.ExternalPtt
import java.util.Locale

internal fun isPdc690Model(model: String?): Boolean {
    val name = model?.trim()?.uppercase(Locale.ROOT) ?: return false
    return listOf("PDC690", "PTC690").any { name == it ||
        (name.startsWith(it) && name.getOrNull(it.length) in listOf(' ', '-', '_', '.')) }
}

/** DREAM may mirror one physical edge to the Activity, two listeners and a receiver. */
internal class Pdc690Edges {
    private var last: Boolean? = null
    private var at = 0L

    fun accept(down: Boolean, now: Long): Boolean {
        if (last == down && now - at in 0L until 80L) return false
        at = now
        last = down
        return true
    }
}

/** Serialize callbacks without holding a Binder thread while Android opens the microphone. */
internal object Pdc690Keys {
    private val input by lazy { Handler(HandlerThread("PDC690-input").apply { start() }.looper) }
    private val edges = Pdc690Edges()

    fun submit(down: Boolean, broadcast: Boolean = false, current: () -> Boolean = { true }) {
        val now = SystemClock.elapsedRealtime()
        input.post {
            if (down && !current()) return@post
            if (broadcast && !ExternalPtt.acceptsVendorBroadcast()) {
                // With only broadcasts off, DREAM callbacks may still handle this same press.
                if (down) ExternalPtt.notifyDisabledKey()
                return@post
            }
            if (edges.accept(down, now)) ExternalPtt.handlePlatformPtt(down)
        }
    }
}
