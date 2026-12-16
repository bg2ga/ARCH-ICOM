package uk.hamdigital.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Pdc690AudioFocusTest {
    @Test fun transientLossDoesNotCancelOrGrantAnotherLoan() {
        val focus = Pdc690FocusState()
        val first = { error("unexpected stop") }
        assertTrue(focus.borrow(first))
        assertNull(focus.lose(permanent = false, phone = false))
        assertFalse(focus.held)
        assertTrue(focus.borrowed)
        assertTrue(focus.finish(first))
        assertFalse(focus.borrow {})
        focus.gain()
        assertTrue(focus.borrow {})
    }

    @Test fun gainDoesNotRestartOrReplaceAPreviousBorrower() {
        val focus = Pdc690FocusState()
        var stopped = 0
        val first: () -> Unit = { stopped++ }
        assertTrue(focus.borrow(first))
        focus.lose(permanent = false, phone = false)
        focus.gain()
        assertFalse(focus.borrow {})
        assertTrue(focus.finish(first))
        assertEquals(0, stopped)
        assertFalse(focus.borrowed)
    }

    @Test fun phoneCallAfterTransientLossCancelsExactlyOnce() {
        val focus = Pdc690FocusState()
        var stopped = 0
        assertTrue(focus.borrow { stopped++ })
        assertNull(focus.lose(permanent = false, phone = false))
        focus.lose(permanent = false, phone = true)?.invoke()
        assertFalse(focus.borrowed)
        assertNull(focus.lose(permanent = false, phone = true))
        assertEquals(1, stopped)
        focus.gain()
        assertTrue(focus.held)
        assertFalse(focus.borrowed)
    }

    @Test fun permanentLossOrReleaseIgnoresLateGain() {
        val focus = Pdc690FocusState()
        var stopped = 0
        assertTrue(focus.borrow { stopped++ })
        focus.lose(permanent = true, phone = false)?.invoke()
        assertNull(focus.lose(permanent = true, phone = false))
        focus.gain()
        assertFalse(focus.held)
        assertFalse(focus.borrow {})
        assertEquals(1, stopped)
    }

    @Test fun staleFinishCannotClearTheNewLoan() {
        val focus = Pdc690FocusState()
        val old = { Unit }
        var stopped = 0
        assertTrue(focus.borrow(old))
        assertTrue(focus.finish(old))
        assertTrue(focus.borrow { stopped++ })
        assertFalse(focus.finish(old))
        focus.lose(permanent = true, phone = false)?.invoke()
        assertEquals(1, stopped)
    }
}
