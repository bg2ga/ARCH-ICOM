package uk.hamdigital.hytera

import org.junit.Assert.*
import org.junit.Test
import uk.hamdigital.core.KnobAutoTs
import uk.hamdigital.core.RigModels
import uk.hamdigital.rig.RigState

class Pdc690AutoTsTest {
    private val dial = Pdc690AutoTs()
    private val model = RigModels.IC9700
    private val start = 438_710_000L
    private var hz = start
    private var now = 0L
    private val rig = RigState(freqHz = start, mainSub = 0, mode = "FM")

    private fun turn(
        gap: Long = 50, up: Boolean = true, step: Int = 1000, auto: KnobAutoTs = KnobAutoTs.HIGH,
        base: Long = hz, state: RigState = rig,
    ): Int? {
        now += gap
        val move = dial.next(model, state, base, step, auto, up, now) ?: return null
        hz = move.targetHz
        return move.multiplier
    }

    @Test fun speedAndDistanceMustBothQualify() {
        assertEquals(listOf(1, 1, 2, 2, 5, 5), List(6) { turn() })
        assertEquals(start + 16_000, hz)
        assertEquals(2, turn(90))
        assertEquals(2, turn(126))
        assertEquals(1, turn(321))
        assertEquals(1, turn(265))
        assertEquals(1, turn(671))
        assertEquals(1, turn(32))
        assertEquals(1, turn(450))
    }

    @Test fun reversalIsPreciseEvenDuringAFastRun() {
        repeat(8) { turn(35) }
        val peak = hz
        assertEquals(1, turn(35, up = false))
        assertEquals(peak - 1000, hz)
        assertEquals(1, turn(30))
        assertEquals(peak, hz)
        assertEquals(1, turn(20))
        assertEquals(2, turn(20))
        assertEquals(1, turn(0))
    }

    @Test fun shortFlicksRetainTheOriginalSpeedRatios() {
        for (step in listOf(1, 10, 100, 1000, 5000, 6250, 12500, 25000)) {
            dial.reset()
            val origin = hz
            val cap = if (step <= 1000) 5 else 2
            assertEquals(listOf(1, 1, 2, 2, cap, cap), List(6) { turn(70, step = step) })
            assertEquals(origin + (6 + 2 * cap) * step, hz)
        }
    }

    @Test fun stiffDialReachesFiveOnAllBaseStepsWithoutNeedingFastDetents() {
        for (step in listOf(1, 10, 100, 1000, 6250, 12500, 25000)) {
            dial.reset()
            val origin = hz
            assertEquals(listOf(1, 1, 2, 2, 5, 5), List(6) { turn(180, step = step) })
            assertEquals(origin + 16L * step, hz)
            assertEquals(1, turn(140, up = false, step = step))
            assertEquals(origin + 15L * step, hz)
        }
    }

    @Test fun elapsedTimeAndDistanceMustBothQualify() {
        assertEquals(listOf(1, 1, 2, 2, 2, 5), listOf(1L, 150, 150, 150, 199, 1).map { turn(it, step = 6250) })
        dial.reset()
        assertEquals(listOf(1, 1, 2, 2, 5), List(5) { turn(320, step = 12500) })
        assertEquals(1, turn(551, step = 12500))
        assertTrue(List(8) { turn(360, step = 12500) }.all { it == 1 })
    }

    @Test fun regripIsFineOnFirstDetentAndDoesNotCountIdleTime() {
        repeat(5) { turn(90, step = 6250) }
        assertEquals(1, turn(470, step = 6250))
        assertEquals(2, turn(140, step = 6250))
        assertEquals(5, turn(150, step = 6250))
        assertEquals(1, turn(550, step = 6250))
        assertEquals(5, turn(180, step = 6250))
        assertEquals(1, turn(400, step = 6250))
        assertEquals(1, turn(110, step = 6250))
    }

    @Test fun veryShortBurstsAndDirectionChangesCannotCarryBoostAcrossPauses() {
        repeat(6) { turn(170) }
        assertEquals(1, turn(410, up = false))
        assertEquals(1, turn(140, up = false))
        assertEquals(1, turn(400, up = false))
        assertEquals(1, turn(90, up = false))
        assertEquals(2, turn(120, up = false))
        assertEquals(1, turn(900, up = false))
        assertEquals(1, turn(90, up = false))
    }

    @Test fun slowCorrectionsAfterRegrippingDoNotResumeThePreviousSpeed() {
        for (gap in listOf(220L, 221L, 265L, 310L)) {
            dial.reset()
            repeat(5) { turn(180, step = 12500) }
            assertEquals(1, turn(440, step = 12500))
            assertEquals(if (gap <= 220) 5 else 1, turn(gap, step = 12500))
        }
    }

    @Test fun oldPositionAfterSlowMovementIsAnExternalTune() {
        repeat(5) { turn(180) }
        assertEquals(1, turn(180, base = start + 1000L))
        assertEquals(start + 2000L, hz)
    }

    @Test fun sustainedModeStillReducesAtTheLastValidDetents() {
        hz = 450_000_000L - 9L * 6250
        assertEquals(listOf(1, 1, 2, 2, 2, 1), List(6) { turn(180, step = 6250) })
        assertEquals(450_000_000L, hz)
        assertNull(turn(180, step = 6250))
        assertEquals(1, turn(150, up = false, step = 6250))
    }

    @Test fun lowKeepsItsSpeedGateAndOffRemainsOneToOne() {
        assertTrue(List(12) { turn(180, auto = KnobAutoTs.LOW) }.all { it == 1 })
        assertEquals(1, turn(90, auto = KnobAutoTs.LOW))
        assertTrue(List(12) { turn(90, auto = KnobAutoTs.LOW) }.all { it == 2 })
        assertTrue(List(12) { turn(150, auto = KnobAutoTs.OFF) }.all { it == 1 })
    }

    @Test fun observedVariableCadenceIncludesARegripAndAFullStop() {
        val gaps = listOf(0L, 530, 168, 141, 109, 90, 160, 81, 303, 104, 117, 359, 110, 99, 302, 116, 329, 145, 115)
        assertEquals(listOf(1, 1, 1, 2, 2, 2, 5, 5, 5, 5, 5, 1, 5, 5, 5, 5, 1, 5, 5),
            gaps.map { turn(it, step = 6250) })
        assertEquals(1, turn(739, step = 6250))
        assertEquals(1, turn(179, step = 6250))
    }

    @Test fun lowOffAndDefaultSettings() {
        assertEquals(KnobAutoTs.HIGH, KnobAutoTs.stored(null))
        assertEquals(KnobAutoTs.HIGH, KnobAutoTs.stored("invalid"))
        for (option in KnobAutoTs.entries) assertEquals(option, KnobAutoTs.stored(option.name))
        assertEquals(listOf(1, 1, 2, 2, 2, 2), List(6) { turn(10, auto = KnobAutoTs.LOW) })
        assertTrue(List(12) { turn(10, auto = KnobAutoTs.OFF) }.all { it == 1 })
        assertEquals(1, turn())
    }

    @Test fun oneToOneMatchingBeforeApplyingAcceleration() {
        val key = Pdc690Knob()
        val moved = mutableListOf<Int?>()
        repeat(6) { i ->
            for (source in Pdc690Knob.Source.entries) {
                val time = 500L + 35 * i + source.ordinal * 4
                if (key.rotate(source, true, time, true) == Pdc690Knob.Action.TUNE_UP)
                    moved += turn(time - now)
            }
        }
        assertEquals(listOf(1, 1, 2, 2, 5, 5), moved)
        assertEquals(start + 16_000, hz)
    }

    @Test fun staleRepliesAreLimitedToRecentKnownPositions() {
        repeat(5) { turn(40, base = start) }
        assertEquals(start + 11_000, hz)
        assertEquals(1, turn(40, up = false, base = start + 2000))
        assertEquals(start + 10_000, hz)
        assertEquals(1, turn(40, base = 439_000_000L))
        assertEquals(439_001_000L, hz)
        assertEquals(1, turn(200, base = start))
        assertEquals(start + 1000, hz)
    }

    @Test fun stepVfoReceiverAndModeChangesStartFresh() {
        for (other in listOf(rig.copy(selectedVfo = 1), rig.copy(mainSub = 1),
            rig.copy(mode = "USB"), rig.copy(satelliteMode = 1))) {
            repeat(5) { turn() }
            assertEquals(1, turn(state = other))
        }
        repeat(5) { turn() }
        assertEquals(1, turn(step = 6250))
        repeat(5) { turn() }
        dial.reset()
        assertEquals(1, turn())
    }

    @Test fun slowAtBandEdgeWithoutLosingTheLastValidDetent() {
        hz = 449_990_000L
        assertEquals(listOf(1, 1, 2, 2, 2, 2), List(6) { turn() })
        assertEquals(450_000_000L, hz)
        assertNull(turn())
        assertEquals(1, turn(up = false))
        hz = 430_007_000L
        assertEquals(listOf(1, 1, 2, 2, 1), List(5) { turn(up = false) })
        assertEquals(430_000_000L, hz)
        assertNull(turn(up = false))
        assertNull(turn(base = 429_999_000L))
        assertEquals(1, turn(base = model.minHz + 500, up = false))
        assertEquals(model.minHz, hz)
    }
}
