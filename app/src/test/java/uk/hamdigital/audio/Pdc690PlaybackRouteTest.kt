package uk.hamdigital.audio

import android.media.AudioDeviceInfo.*
import android.media.AudioManager.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.hamdigital.audio.Pdc690RoutePolicy.Action.*

class Pdc690PlaybackRouteTest {
    private val policy = Pdc690RoutePolicy()
    private val loudspeaker = AudioPort(3, TYPE_BUILTIN_SPEAKER)

    private fun route(at: Long, actual: Int?, preferred: Boolean = true, mode: Int = MODE_NORMAL,
                      speaker: Boolean = true) =
        policy.decide(at, mode, actual?.let { if (it == TYPE_BUILTIN_SPEAKER) loudspeaker else AudioPort(2, it) },
            loudspeaker.takeIf { speaker }, loudspeaker.id.takeIf { preferred })

    @Test fun selectsSpeakerBeforePlaybackAndWaitsForConfirmedOutput() {
        assertEquals(SELECT, route(0, null, preferred = false))
        assertTrue(policy.blocked(MODE_NORMAL, null))
        assertEquals(KEEP, route(900, null))
        assertEquals(KEEP, route(950, TYPE_BUILTIN_SPEAKER))
        assertFalse(policy.blocked(MODE_NORMAL, TYPE_BUILTIN_SPEAKER))
    }

    @Test fun startsOnSpeakerEvenIfTheCurrentRouteIsTheEarpiece() {
        assertTrue(policy.blocked(MODE_NORMAL, TYPE_BUILTIN_EARPIECE))
        assertEquals(SELECT, route(0, TYPE_BUILTIN_EARPIECE, preferred = false))
        assertEquals(KEEP, route(10, TYPE_BUILTIN_EARPIECE))
        assertEquals(KEEP, route(50, TYPE_BUILTIN_SPEAKER))
    }

    @Test fun repeatedSessionChangesKeepTheExistingSpeaker() {
        assertEquals(SELECT, route(0, TYPE_BUILTIN_SPEAKER, preferred = false))
        for (time in listOf(100L, 400L, 900L, 2_500L, 20_000L)) {
            assertEquals(KEEP, route(time, TYPE_BUILTIN_SPEAKER))
        }
        assertEquals(KEEP, route(21_000, TYPE_BUILTIN_SPEAKER_SAFE))
    }

    @Test fun correctsDelayedRedirectionEvenWhenTheSpeakerIsAlreadyPreferred() {
        assertEquals(KEEP, route(0, TYPE_BUILTIN_SPEAKER))
        assertEquals(RESELECT, route(370, TYPE_BUILTIN_EARPIECE))
        assertEquals(KEEP, route(410, TYPE_BUILTIN_EARPIECE))
        assertEquals(KEEP, route(515, TYPE_BUILTIN_SPEAKER))
        assertEquals(RESELECT, route(2_000, TYPE_BUILTIN_EARPIECE))
    }

    @Test fun persistentFailureDoesNotContinuouslyInvalidateTheDirectOutput() {
        for (preferred in listOf(true, false)) {
            val actions = (0L..30_000L step 50).map {
                route(it, TYPE_BUILTIN_EARPIECE, preferred)
            }
            assertEquals(3, actions.count { it != KEEP })
            assertTrue(policy.blocked(MODE_NORMAL, TYPE_BUILTIN_EARPIECE))
            assertEquals(if (preferred) RESELECT else SELECT, route(34_000, TYPE_BUILTIN_EARPIECE, preferred))
            assertEquals(RELEASE, route(35_000, TYPE_BUILTIN_SPEAKER, mode = MODE_IN_CALL))
        }
    }

    @Test fun yieldsToPhoneAndPicksSpeakerAgainAfterHangup() {
        for (mode in listOf(MODE_IN_CALL, MODE_IN_COMMUNICATION, MODE_RINGTONE)) {
            assertTrue(policy.blocked(mode, TYPE_BUILTIN_SPEAKER))
            assertEquals(RELEASE, route(0, TYPE_BUILTIN_SPEAKER, mode = mode))
            assertEquals(KEEP, route(500, TYPE_BUILTIN_EARPIECE, preferred = false, mode = mode))
            assertEquals(SELECT, route(1_000, TYPE_BUILTIN_EARPIECE, preferred = false))
        }
    }

    @Test fun telephonyPortIsNeverAnAccessoryOrAnAllowedOutput() {
        val ports = listOf(AudioPort(8, TYPE_TELEPHONY), AudioPort(2, TYPE_BUILTIN_EARPIECE), loudspeaker)
        assertEquals(loudspeaker, Pdc690Accessories.output(ports, null, null, true))
        assertTrue(policy.blocked(MODE_NORMAL, TYPE_TELEPHONY))
        assertTrue(policy.blocked(MODE_NORMAL, TYPE_UNKNOWN))
        assertEquals(KEEP, route(0, TYPE_BUILTIN_EARPIECE, preferred = false, speaker = false))
    }

    @Test fun selectsTheAccessoryAndRestoresSpeakerAfterUnplug() {
        for (device in listOf(TYPE_WIRED_HEADSET, TYPE_WIRED_HEADPHONES, TYPE_BLUETOOTH_A2DP,
                TYPE_BLUETOOTH_SCO, TYPE_USB_HEADSET, TYPE_BLE_HEADSET, TYPE_BLE_SPEAKER, TYPE_HEARING_AID)) {
            val port = AudioPort(55, device)
            val target = Pdc690Accessories.output(listOf(loudspeaker, port), loudspeaker, null, true, scoActive = true)
            assertEquals(port, target)
            assertEquals(SELECT, policy.decide(0, MODE_NORMAL, loudspeaker, target, loudspeaker.id))
            assertEquals(KEEP, policy.decide(20, MODE_NORMAL, port, target, port.id))
            assertFalse(policy.blocked(MODE_NORMAL, device, network = true))
            val fallback = Pdc690Accessories.output(listOf(loudspeaker), port, null, true)
            assertEquals(loudspeaker, fallback)
            assertEquals(SELECT, policy.decide(40, MODE_NORMAL, port, fallback, port.id))
        }
    }

    @Test fun replacingOneBluetoothDeviceDoesNotWaitForThePreviousRetryTimer() {
        val first = AudioPort(80, TYPE_BLUETOOTH_A2DP)
        val second = AudioPort(81, TYPE_BLUETOOTH_A2DP)
        assertEquals(SELECT, policy.decide(0, MODE_NORMAL, null, first, null))
        assertEquals(SELECT, policy.decide(1, MODE_NORMAL, first, second, first.id))
        assertEquals(second, Pdc690Accessories.output(listOf(first, second), second, null, true))
        assertEquals(KEEP, policy.decide(100, MODE_NORMAL, loudspeaker, second, second.id))
        assertEquals(RESELECT, policy.decide(900, MODE_NORMAL, loudspeaker, second, second.id))
    }

    @Test fun wiredAudioTakesPriorityOverBluetoothAndMediaPrefersA2dp() {
        val wired = AudioPort(5, TYPE_WIRED_HEADSET)
        val bt = AudioPort(80, TYPE_BLUETOOTH_A2DP)
        val sco = AudioPort(13, TYPE_BLUETOOTH_SCO)
        val connected = listOf(loudspeaker, sco, bt)
        assertEquals(wired, Pdc690Accessories.output(connected + wired, bt, null, true))
        assertEquals(bt, Pdc690Accessories.output(connected, wired, null, true))
        assertEquals(wired, Pdc690Accessories.input(listOf(sco, wired), null, true))
        assertEquals(sco, Pdc690Accessories.input(listOf(sco, bt), null, true, scoActive = true))
        assertEquals(null, Pdc690Accessories.input(listOf(bt), null, true))
    }

    @Test fun aPairedHeadsetDoesNotImplyThatItsCallAudioIsActive() {
        val sco = AudioPort(15, TYPE_BLUETOOTH_SCO)
        val bt = AudioPort(80, TYPE_BLUETOOTH_A2DP)
        assertEquals(loudspeaker, Pdc690Accessories.output(listOf(loudspeaker, sco), null, null, true))
        assertEquals(bt, Pdc690Accessories.output(listOf(loudspeaker, sco, bt), null, null, true))
        assertEquals(null, Pdc690Accessories.input(listOf(sco, bt), null, true))
        assertEquals(null, Pdc690Accessories.input(listOf(sco), null, true, true, MODE_IN_CALL))
        assertEquals(null, Pdc690Accessories.input(listOf(sco), null, true, true, MODE_RINGTONE))
    }

    @Test fun retriesAnUnresolvedDeviceOnlyAfterTheTrackConsumesAudio() {
        val bt = AudioPort(80, TYPE_BLUETOOTH_A2DP)
        assertEquals(SELECT, policy.decide(0, MODE_NORMAL, null, bt, null))
        assertEquals(KEEP, policy.decide(1_000, MODE_NORMAL, null, bt, bt.id))
        assertEquals(RESELECT, policy.decide(1_100, MODE_NORMAL, null, bt, bt.id, receiving = true))
        assertEquals(KEEP, policy.decide(1_200, MODE_NORMAL, null, bt, bt.id, receiving = true))
        assertEquals(KEEP, policy.decide(1_500, MODE_NORMAL, bt, bt, bt.id, receiving = true))
    }

    @Test fun hiddenShoulderPortsYieldBothDirectionsWithoutAllowingTheEarpiece() {
        val wired = Pdc690Accessories.Native.WIRED
        assertEquals(wired, Pdc690Accessories.nativePort(true, false, false, false, false))
        assertEquals(wired, Pdc690Accessories.nativePort(false, false, false, true, false))
        assertEquals(null, Pdc690Accessories.nativePort(false, false, false, true, true))
        assertEquals(Pdc690Accessories.Native.BT_SHOULDER, Pdc690Accessories.nativePort(false, true, true, false, false))
        assertEquals(Pdc690Accessories.Native.BT, Pdc690Accessories.nativePort(false, false, true, false, false))
        for (native in Pdc690Accessories.Native.values()) {
            val target = Pdc690Accessories.output(listOf(loudspeaker), loudspeaker, native, true)
            assertEquals(null, target)
            assertEquals(null, Pdc690Accessories.input(listOf(AudioPort(22, TYPE_WIRED_HEADSET)), native, true))
            assertEquals(RELEASE, policy.decide(10, MODE_NORMAL, loudspeaker, target, loudspeaker.id))
            assertFalse(policy.blocked(MODE_NORMAL, null, native = true))
            assertTrue(policy.blocked(MODE_NORMAL, TYPE_BUILTIN_EARPIECE, native = true))
            assertTrue(policy.blocked(MODE_IN_CALL, null, native = true))
            assertEquals(SELECT, route(20, null, preferred = false))
        }
        assertTrue(OutputRoute.describe(null, 48000, wired.label).contains("有线手咪"))
    }

    @Test fun aRadioUsbInterfaceIsNotSelectedAsAHeadset() {
        val usb = AudioPort(10, TYPE_USB_DEVICE)
        val headset = AudioPort(11, TYPE_USB_HEADSET)
        val ports = listOf(loudspeaker, usb, headset)
        assertEquals(loudspeaker, Pdc690Accessories.output(ports, null, null, false))
        assertEquals(null, Pdc690Accessories.input(ports, null, false))
        assertEquals(headset, Pdc690Accessories.output(ports, null, null, true))
        assertEquals(headset, Pdc690Accessories.input(ports, null, true))
        assertEquals(null, Pdc690Accessories.input(listOf(usb), null, true))
        val mic = AudioPort(12, TYPE_BUILTIN_MIC)
        assertEquals(mic, Pdc690Accessories.input(ports + mic, null, false))
        assertEquals(null, Pdc690Accessories.input(listOf(mic), null, false))
        assertTrue(policy.blocked(MODE_NORMAL, TYPE_USB_DEVICE))
        assertTrue(policy.blocked(MODE_NORMAL, TYPE_USB_HEADSET))
        assertFalse(policy.blocked(MODE_NORMAL, TYPE_USB_HEADSET, network = true))
    }
}
