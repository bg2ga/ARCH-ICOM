package uk.hamdigital.hytera

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.hamdigital.core.RigModels
import uk.hamdigital.rig.RigState

class Pdc690KnobInputTest {
    @Test fun activityOnlyConsumesAndroidChannelKeys() {
        assertEquals(true, knobChannelUp(KeyEvent.KEYCODE_CHANNEL_UP))
        assertEquals(false, knobChannelUp(KeyEvent.KEYCODE_CHANNEL_DOWN))
        assertNull(knobChannelUp(KeyEvent.KEYCODE_9))
        assertNull(knobChannelUp(KeyEvent.KEYCODE_STAR))
        assertNull(knobChannelUp(KeyEvent.KEYCODE_VOLUME_UP))
        assertNull(knobChannelUp(KeyEvent.KEYCODE_DPAD_DOWN))
    }

    @Test fun onlyFreshThirdPartyTurnsSurviveRegistrationAndRouteChanges() {
        val up = Pdc690KnobStamp(120)
        val down = Pdc690KnobStamp(80)
        assertFalse(up.accept(120, 2))
        assertFalse(down.accept(79, 2))
        assertFalse(up.accept(121, 1))
        assertFalse(up.accept(121, 2))
        assertTrue(up.accept(122, 2))
        assertFalse(up.accept(122, 2))
        assertTrue(down.accept(122, 2))
        assertFalse(down.accept(123, 0))
        assertFalse(down.accept(123, 2))
        assertFalse(Pdc690KnobStamp(123).accept(123, 2))
    }

    @Test fun tuningFollowsControlScreenReadiness() {
        val rig = RigState(link = RigState.Link.CONNECTED, freqHz = 438_710_000L)
        assertTrue(knobCanTune(rig, true))
        assertFalse(knobCanTune(rig, false))
        assertFalse(knobCanTune(rig.copy(link = RigState.Link.NONE), true))
        assertFalse(knobCanTune(rig.copy(freqHz = 0L), true))
        assertFalse(knobCanTune(rig.copy(tx = true), true))
        assertFalse(knobCanTune(rig.copy(txRequested = true), true))
        assertFalse(knobCanTune(rig.copy(vfoSwitching = true), true))
    }

    @Test fun respectsConfiguredStepAndDisjoint9700Bands() {
        val model = RigModels.IC9700
        assertEquals(438_716_250L, knobTarget(model, 438_710_000L, 6_250))
        assertEquals(438_697_500L, knobTarget(model, 438_710_000L, -12_500))
        assertNull(knobTarget(model, 430_000_000L, -1))
        assertNull(knobTarget(model, 450_000_000L, 1))
        assertNull(knobTarget(model, model.minHz, -1))
        assertNull(knobTarget(model, model.maxHz, 1))
        assertEquals(model.minHz, knobTarget(model, model.minHz + 500L, -1_000))
    }
}
