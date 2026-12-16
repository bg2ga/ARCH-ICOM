package uk.hamdigital.rig

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkKeepAliveTest {
    @Test fun transientReceiveGapProbesOnceAndKeepsTheSameLogin() {
        val lastPacket = 10_000L
        assertEquals(ReceiveAction.NORMAL, receiveAction(13_000, lastPacket, false, false))
        assertEquals(ReceiveAction.PROBE, receiveAction(13_001, lastPacket, false, false))
        assertEquals(ReceiveAction.WAIT, receiveAction(15_001, lastPacket, false, true))
        assertEquals(ReceiveAction.NORMAL, receiveAction(17_001, 17_000, false, true))
        assertEquals(ReceiveAction.PROBE, receiveAction(20_001, 17_000, false, false))
    }

    @Test fun prolongedLossReconnectsAndAnActiveTransmissionNeverGetsExtraTime() {
        for (probing in listOf(false, true)) {
            assertEquals(ReceiveAction.RECONNECT, receiveAction(18_000, 10_000, false, probing))
            assertEquals(ReceiveAction.RECONNECT, receiveAction(13_001, 10_000, true, probing))
            assertEquals(ReceiveAction.NORMAL, receiveAction(13_000, 10_000, true, probing))
            assertEquals(ReceiveAction.NORMAL, receiveAction(30_000, 0, false, probing))
        }
    }

    @Test fun memoryTrafficYieldsToBothAudioAndControlWithoutRequiringAnAudioStreamAtStartup() {
        assertTrue(memoryLinkReady(10_000, 9_000, 8_500))
        assertTrue(memoryLinkReady(10_000, 0, 10_000))
        assertFalse(memoryLinkReady(10_000, 8_999, 10_000))
        assertFalse(memoryLinkReady(10_000, 10_000, 8_499))
        assertFalse(memoryLinkReady(10_000, 10_000, 0))
    }

    @Test fun onlyBackgroundTransientSendFailuresAreTolerated() {
        assertTrue(transientBackgroundNetworkError(true, "sendto failed: EPERM (Operation not permitted)"))
        assertTrue(transientBackgroundNetworkError(true, "Network is unreachable"))
        assertTrue(transientBackgroundNetworkError(true, "No route to host"))
        assertFalse(transientBackgroundNetworkError(false, "sendto failed: EPERM (Operation not permitted)"))
        assertFalse(transientBackgroundNetworkError(true, "认证未通过：用户名或密码错误"))
        assertFalse(transientBackgroundNetworkError(true, ""))
    }

    @Test fun backgroundWatchdogSuppressionIsBounded() {
        assertTrue(suppressBackgroundWatchdog(true, true, true, 10_000, 20_000))
        assertFalse(suppressBackgroundWatchdog(true, true, true, 10_000, 40_001))
        assertFalse(suppressBackgroundWatchdog(false, true, true, 10_000, 20_000))
        assertFalse(suppressBackgroundWatchdog(true, false, true, 10_000, 20_000))
        assertFalse(suppressBackgroundWatchdog(true, true, false, 10_000, 20_000))
        assertFalse(suppressBackgroundWatchdog(true, true, true, 0, 20_000))
    }
}
