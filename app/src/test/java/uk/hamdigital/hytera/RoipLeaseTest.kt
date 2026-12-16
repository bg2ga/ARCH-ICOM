package uk.hamdigital.hytera

import org.junit.Assert.*
import org.junit.Test
import uk.hamdigital.hytera.RoipLease.Result

class RoipLeaseTest {
    private var state = RoipLease.State(1, 1, 1, 1, 0, true)
    private var pending = false
    private var unreadable = false
    private var canSave = true
    private val writes = mutableListOf<Int>()
    private var effect: (Int) -> Unit = { state = state.copy(enabled = it, mirror = it) }
    private var tick = {}
    private fun lease() = RoipLease(
        { if (unreadable) null else state },
        { writes.add(it); if (!pending) writes.add(-1); effect(it); true },
        { if (canSave) pending = it; canSave }, { tick() }, pending
    )

    @Test fun pauseAndRestoreExactlyOnce() {
        val owner = lease()
        repeat(3) { assertEquals(Result.HELD, owner.acquire()) }
        assertTrue(pending)
        assertEquals(Result.RESTORED, owner.release())
        assertEquals(Result.IDLE, owner.release())
        assertFalse(pending)
        assertEquals(listOf(0, 1), writes)
    }

    @Test fun originallyDisabledAndAutoModeAreUntouched() {
        val owner = lease()
        state = state.copy(enabled = 0, mirror = 0)
        assertEquals(Result.OFF, owner.acquire())
        assertEquals(Result.IDLE, owner.release())
        state = state.copy(enabled = 1, mirror = 1, auto = 1)
        assertEquals(Result.BLOCKED, owner.acquire())
        state = state.copy(feature = 0, auto = 0)
        assertEquals(Result.OFF, owner.acquire())
        assertTrue(writes.isEmpty())
    }

    @Test fun conventionalMirrorDoesNotOwnTheTrunkingSlot() {
        val owner = lease()
        state = state.copy(mode = 0, mirror = 0)
        assertEquals(Result.NOT_TRUNKING, owner.acquire())
        state = state.copy(mode = 1)
        assertEquals(Result.UNKNOWN, owner.acquire())
        state = state.copy(mirror = 1, idle = false)
        assertEquals(Result.WAIT, owner.acquire())
        assertTrue(writes.isEmpty())
        state = state.copy(idle = true)
        assertEquals(Result.HELD, owner.acquire())
        state = state.copy(mode = 0)
        effect = { state = state.copy(enabled = it) }
        assertEquals(Result.RESTORED, owner.acquire())
        assertEquals(listOf(0, 1), writes)
    }

    @Test fun waitsForBothDspAndMirror() {
        var ticks = 0
        effect = { state = state.copy(enabled = it) }
        tick = { if (++ticks == 4) state = state.copy(mirror = 0) }
        assertEquals(Result.HELD, lease().acquire())
        assertEquals(5, ticks)
    }

    @Test fun unconfirmedPauseRollsBackAndDoesNotLoop() {
        effect = { state = state.copy(enabled = it) }
        val owner = lease()
        repeat(2) { assertEquals(Result.FAILED, owner.acquire()) }
        assertEquals(listOf(0, 1), writes)
        assertFalse(pending)
    }

    @Test fun restartRetriesPendingRestoreOnlyWhenIdle() {
        assertEquals(Result.HELD, lease().acquire())
        state = state.copy(idle = false)
        val restarted = lease()
        assertEquals(Result.PENDING, restarted.release())
        assertTrue(pending)
        unreadable = true
        assertEquals(Result.PENDING, restarted.release())
        unreadable = false
        state = state.copy(idle = true)
        assertEquals(Result.RESTORED, restarted.release())
        assertFalse(pending)
        assertEquals(listOf(0, 1), writes)
    }

    @Test fun manualReenableIsNotOverwritten() {
        val owner = lease()
        assertEquals(Result.HELD, owner.acquire())
        state = state.copy(enabled = 1, mirror = 1)
        repeat(2) { assertEquals(Result.CHANGED, owner.acquire()) }
        assertEquals(Result.IDLE, owner.release())
        assertEquals(listOf(0), writes)
    }

    @Test fun aLateDisableIsStillRestored() {
        effect = {}
        val owner = lease()
        assertEquals(Result.PENDING, owner.acquire())
        assertTrue(pending)
        state = state.copy(enabled = 0, mirror = 0)
        effect = { state = state.copy(enabled = it, mirror = it) }
        assertEquals(Result.RESTORED, owner.release())
        assertEquals(listOf(0, 1), writes)
    }

    @Test fun preflightRefusalDoesNotClaimExternalChange() {
        val owner = RoipLease({ state }, { state = state.copy(enabled = 0, mirror = 0); false },
            { pending = it; true }, {}, false)
        assertEquals(Result.WAIT, owner.acquire())
        assertFalse(pending)
        assertEquals(Result.IDLE, owner.release())
    }

    @Test fun refusesUnknownAndUnsavedState() {
        val owner = lease()
        unreadable = true
        assertEquals(Result.UNKNOWN, owner.acquire())
        unreadable = false
        canSave = false
        assertEquals(Result.FAILED, owner.acquire())
        state = state.copy(enabled = -1)
        assertEquals(Result.UNKNOWN, owner.acquire())
        assertTrue(writes.isEmpty())
    }
}
