package uk.hamdigital.hytera

import uk.hamdigital.core.KnobAutoTs
import uk.hamdigital.core.RigModel
import uk.hamdigital.rig.RigState

/** One per DREAM session. Input times are those of distinct, accepted physical detents. */
internal class Pdc690AutoTs {
    companion object {
        // PDC690 detents typically arrive 140–300 ms apart. A brief pause
        // to adjust the grip preserves the sequence without adding rotation time.
        const val CONTINUOUS_MS = 320L
        private const val REGRIP_MS = 550L
        private const val RESUME_MS = 220L
        private const val SUSTAINED_MS = 650L
        private const val QUICK_MS = 125L
        private const val FAST_MS = 70L
        private const val REPLY_MS = 300L
    }

    data class Move(val targetHz: Long, val multiplier: Int)
    private data class Dial(
        val model: String, val vfo: Int, val receiver: Int, val satellite: Int, val mode: String,
        val step: Int, val auto: KnobAutoTs,
    )

    private var lastDial: Dial? = null
    private var lastAt = 0L
    private var lastUp = false
    private var runTurns = 0
    private var gripTurns = 0
    private var movingMs = 0L
    private var fastGaps = 0
    private data class Position(val hz: Long, val at: Long)
    private val recent = ArrayDeque<Position>()

    fun reset() {
        lastDial = null
        runTurns = 0
        gripTurns = 0
        movingMs = 0
        fastGaps = 0
        recent.clear()
    }

    // The caller resets the run if the transport refuses this move.
    fun next(
        model: RigModel, rig: RigState, baseHz: Long, step: Int, auto: KnobAutoTs, up: Boolean, at: Long,
    ): Move? {
        val dial = Dial(model.id, rig.selectedVfo, rig.mainSub, rig.satelliteMode, rig.mode, step, auto)
        val gap = at - lastAt
        val high = auto == KnobAutoTs.HIGH
        val limit = when {
            !high -> QUICK_MS
            // After a regrip, two spaced single movements are fine adjustments.
            gripTurns == 1 && runTurns > 1 -> RESUME_MS
            else -> CONTINUOUS_MS
        }
        val regrip = high && up == lastUp && gripTurns >= 3 && gap in (CONTINUOUS_MS + 1)..REGRIP_MS
        // Keep stale CI-V compensation short even when the operator turns continuously for seconds.
        val latest = recent.lastOrNull()?.hz
        val known = baseHz == latest || recent.any { it.hz == baseHz && at - it.at in 0L..REPLY_MS }
        if (auto == KnobAutoTs.OFF || dial != lastDial || !known || (gap !in 1L..limit && !regrip)) reset()
        val base = recent.lastOrNull()?.hz ?: baseHz
        if (up != lastUp) reset()
        val resume = lastDial != null && regrip
        if (lastDial != null && !resume) movingMs += gap
        runTurns++
        gripTurns = if (resume) 1 else gripTurns + 1
        fastGaps = if (lastDial != null && gap <= FAST_MS) fastGaps + 1 else 0
        // The first movement after a pause is always fine. Resuming in the same
        // direction can recover the previous speed from the second detent onward.
        val requested = when {
            resume || runTurns < 3 -> 1
            high && runTurns >= 5 && movingMs >= SUSTAINED_MS -> 5
            high && step <= 1_000 && fastGaps >= 4 -> 5
            auto != KnobAutoTs.OFF -> 2
            else -> 1
        }
        val delta = if (up) step else -step
        val band = model.receivedRanges.firstOrNull { base in it }
        // Reduce the multiplier before the band edge, never jump across a receive gap.
        val multiplier = when {
            requested == 5 && band != null && base + 5L * delta in band -> 5
            requested >= 2 && band != null && base + 2L * delta in band -> 2
            else -> 1
        }
        val target = knobTarget(model, base, delta * multiplier)
        if (band == null || target == null || target !in band) {
            reset()
            return null
        }
        lastAt = at
        lastUp = up
        lastDial = dial
        if (recent.isEmpty()) recent.addLast(Position(base, at))
        recent.addLast(Position(target, at))
        if (recent.size > 6) recent.removeFirst()
        return Move(target, multiplier)
    }
}
