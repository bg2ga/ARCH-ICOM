package uk.hamdigital.rig

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Ic705SquelchTest {
    @Test fun anOpenCarrierCannotPlayPendingOrIntermediateFrequencySamples() {
        val gate = Ic705Squelch()
        gate.reset(0)
        gate.update(0x01, true, 50)
        assertTrue(gate.muted(51, 0, -1))
        assertTrue(gate.muted(52, 0, 1))
        assertFalse(gate.muted(53, 0, 0))
        gate.update(0x01, false, 54)
        assertTrue(gate.muted(55, 0, 0))
    }

    @Test fun wlanOutputChangesRequireAnIdleConnectedReceiverAndConfirmedIf() {
        val rig = RigState(link = RigState.Link.CONNECTED, wlanOutput = 1, freqHz = 145_500_000, mode = "FM")
        assertTrue(rig.canSelectWlanAf())
        for (blocked in listOf(rig.copy(link = RigState.Link.NONE), rig.copy(wlanOutput = 0),
            rig.copy(wlanOutput = -1), rig.copy(freqHz = 0), rig.copy(mode = ""),
            rig.copy(tx = true), rig.copy(txRequested = true), rig.copy(vfoSwitching = true))) {
            assertFalse(blocked.canSelectWlanAf())
        }
    }

    private val gate = Ic705Squelch()

    @Test fun waitsForInitialStatusButDoesNotSilenceAnUnsupportedReceiver() {
        assertFalse(gate.muted(0, 0))
        gate.reset(100)
        gate.update(0x02, false, 110)
        assertTrue(gate.muted(100, 0))
        assertTrue(gate.muted(1599, 0))
        assertFalse(gate.muted(1600, 0))
    }

    @Test fun noiseAndMeterGateFollowTheRadioWithoutUsingAudioPeaks() {
        gate.reset(0)
        gate.update(0x01, true, 10)
        gate.update(0x05, false, 15)
        for (mode in listOf(0, 1, 6)) assertFalse(gate.muted(15, mode))
        gate.update(0x01, false, 20)
        gate.update(0x01, true, 19)
        assertTrue(gate.muted(21, 0))
        gate.update(0x01, true, 22)
        assertFalse(gate.muted(22, 0))
    }

    @Test fun receiveToneAndCrossToneModesWaitForTheToneDecision() {
        gate.reset(0)
        gate.update(0x01, true, 10)
        for (mode in listOf(2, 3, 7, 8, 9)) assertTrue(gate.muted(20, mode))
        gate.update(0x05, false, 25)
        for (mode in listOf(2, 3, 7, 8, 9)) assertTrue(gate.muted(30, mode))
        gate.update(0x05, true, 40)
        for (mode in listOf(2, 3, 7, 8, 9)) assertFalse(gate.muted(50, mode))
        gate.update(0x01, false, 60)
        assertTrue(gate.muted(65, 2))
    }

    @Test fun partialRepliesExpireIndependently() {
        gate.reset(0)
        gate.update(0x05, false, 30)
        assertTrue(gate.muted(1510, 0))
        gate.update(0x01, true, 1520)
        assertTrue(gate.muted(1525, 2))
        assertTrue(gate.muted(1530, 2))
        assertFalse(gate.muted(1530, 0))
        gate.update(0x01, false, 1600)
        assertTrue(gate.muted(3099, 0))
        assertTrue(gate.muted(3100, 0))
        assertTrue(gate.status(0x01, 3100) == -1)
        gate.update(0x01, true, 3150)
        assertFalse(gate.muted(3151, 0))
    }

    @Test fun reconnectsCannotReuseAFormerRadiosOpenGate() {
        gate.reset(100)
        gate.update(0x01, true, 110)
        assertFalse(gate.muted(120, 0))
        gate.reset()
        gate.update(0x01, false, 125)
        assertFalse(gate.muted(125, 0))
        gate.reset(130)
        gate.update(0x01, true, 129)
        assertTrue(gate.muted(135, 0))
        gate.update(0x05, true, 140)
        assertFalse(gate.muted(145, 2))
    }
}
