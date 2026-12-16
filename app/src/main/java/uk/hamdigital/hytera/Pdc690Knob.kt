package uk.hamdigital.hytera

/** One instance per DREAM session. All sources must use the same monotonic clock. */
internal class Pdc690Knob {
    enum class Source { POC, KEY, ACTIVITY, SETTINGS }
    enum class Action { IGNORE, TUNE_UP, TUNE_DOWN }

    private companion object {
        const val MIRROR_MS = 80L
    }

    private class Turn(val at: Long, val up: Boolean, val seen: MutableMap<Source, Long>)
    private val recent = ArrayDeque<Turn>()
    private var closed = false

    @Synchronized fun rotate(source: Source, up: Boolean, atMs: Long, canTune: Boolean): Action {
        if (closed || atMs < 0) return Action.IGNORE
        while (recent.isNotEmpty() && atMs - recent.first().at > MIRROR_MS) recent.removeFirst()
        if (recent.any { it.up == up && it.seen[source] == atMs }) return Action.IGNORE

        // Match one copy per source and detent. A rapid burst can have several
        // outstanding echoes, even across a direction reversal.
        val echo = recent.lastOrNull { it.up == up && it.at <= atMs && source !in it.seen }
        if (echo != null) {
            echo.seen[source] = atMs
            return Action.IGNORE
        }
        if (atMs < (recent.lastOrNull()?.at ?: -1L)) return Action.IGNORE
        // A denied turn must not be replayed once tuning becomes available.
        recent.addLast(Turn(atMs, up, mutableMapOf(source to atMs)))
        return when {
            !canTune -> Action.IGNORE
            up -> Action.TUNE_UP
            else -> Action.TUNE_DOWN
        }
    }

    @Synchronized fun close() {
        closed = true
        recent.clear()
    }
}

// This is a private DSP operation, not Android's KeyEvent action numbering.
internal fun dspChannelUp(code: Int, operation: Int): Boolean? = when {
    operation != 1 -> null
    code == 16 -> true
    code == 17 -> false
    else -> null
}

internal sealed interface KnobChannel {
    data object NotApplicable : KnobChannel
    data class Conventional(val zone: Int, val channel: Int) : KnobChannel
}

/** One handoff from DREAM. A changed conventional channel invalidates this assignment. */
internal class Pdc690KnobRoute {
    private var assigned = false
    private var baseline: KnobChannel? = null
    var conflict = false
        private set

    fun observe(route: Int, channel: KnobChannel?) {
        if (!assigned || route != 2) {
            assigned = route == 2
            baseline = if (assigned) channel else null
            conflict = false
        }
    }

    fun allow(route: Int, channel: KnobChannel?): Boolean {
        if (!assigned || route != 2 || conflict || channel == null) return false
        val before = baseline
        baseline = channel
        // Narrowband suspension may complete after DREAM assigns the knob.
        if (channel == KnobChannel.NotApplicable) return true
        if (before !is KnobChannel.Conventional) return false // re-establish the baseline first
        conflict = channel != before
        return !conflict
    }
}
