package uk.hamdigital.hytera

import org.junit.Assert.*
import org.junit.Test

class Pdc690OnlineTest {
    private val receiver = Pdc690Listening()
    private fun state(reg: Int?) = OnlineDspState(1, 1, reg, 1, true, 0, 1)

    @Test fun neverRequestsNetworkControlWhileOnline() {
        for (open in listOf(false, true)) for (enabled in listOf(false, true))
            for (pause in listOf(false, true)) {
                val flags = networkPolicy(open, enabled, true, pause)
                assertEquals(0, flags and 3)
                assertEquals(if (open && enabled) OBSERVE_NETWORKS else 0, flags)
            }
    }

    @Test fun fallbackSupportsPausingNarrowbandWithOrWithoutRoip() {
        assertEquals(1, networkPolicy(true, true, false, false))
        assertEquals(3, networkPolicy(true, true, false, true))
        assertEquals(0, networkPolicy(false, true, false, true))
        assertEquals(0, networkPolicy(true, false, false, true))
    }

    @Test fun networkSwitchIsNotRegistration() {
        assertEquals("窄带注册中", state(0).narrowbandLabel)
        assertEquals("窄带已注册", state(1).narrowbandLabel)
        assertEquals("窄带注册失败", state(2).narrowbandLabel)
        assertEquals("窄带已开启，无网络", state(3).narrowbandLabel)
        assertEquals("窄带注册状态未知", state(null).narrowbandLabel)
        assertEquals("窄带已关闭", state(1).copy(nb=0).narrowbandLabel)
        assertEquals("常规窄带已开启", state(1).copy(mode=0).narrowbandLabel)
    }

    @Test fun currentModeAndSlotOverrideStaleOnlineFlag() {
        assertEquals("ROIP 系统报告在线", state(3).roipLabel)
        assertEquals("当前未使用数字集群", state(3).copy(mode=0).roipLabel)
        assertEquals("ROIP 已关闭", state(3).copy(slot=0).roipLabel)
        assertEquals("ROIP 未报告在线", state(3).copy(roip=false).roipLabel)
        assertEquals("ROIP 状态未知", state(3).copy(roip=null).roipLabel)
    }

    @Test fun requiresFreshFramesAndSuccessfulPlaybackInThisSession() {
        fun noAdmission(): Boolean = error("unexpected request")
        assertFalse(receiver.update(500, 100, false, true, 99, 500, 500, canEnter = ::noAdmission))
        assertFalse(receiver.update(500, 100, false, true, 500, 99, 500, canEnter = ::noAdmission))
        assertFalse(receiver.update(500, 100, false, false, 500, 500, 500, canEnter = ::noAdmission))
        assertFalse(receiver.update(500, 100, false, true, 501, 500, 500, canEnter = ::noAdmission))
    }

    @Test fun releasesOnStaleOutputOrStaleInput() {
        assertTrue(receiver.update(500, 100, false, true, 500, 500, 500) { true })
        assertTrue(receiver.update(1999, 100, false, true, 500, 500, 1999) { false })
        assertFalse(receiver.update(2000, 100, false, true, 2000, 500, 2000) { true })
        assertTrue(receiver.update(2100, 100, false, true, 2100, 2100, 2100) { true })
        assertFalse(receiver.update(3600, 100, false, true, 2100, 3600, 3600) { true })
    }

    @Test fun neverReusesOldSamplesAfterTransmit() {
        assertFalse(receiver.update(500, 100, true, true, 500, 500, 500) { true })
        assertFalse(receiver.update(501, 100, false, true, 500, 501, 501) { true })
        assertTrue(receiver.update(502, 100, false, true, 502, 502, 502) { true })
    }

    @Test fun waitsForIdleAndDoesNotCompeteWithItsOwnSession() {
        var reads = 0
        repeat(20) { n ->
            val now = n * 100L
            val active = receiver.update(now, 0, false, true, now, now, now) { ++reads >= 2 }
            assertEquals(n >= 10, active)
        }
        assertEquals(2, reads)
    }

    @Test fun silentTransportNeverClaimsGreenAndReleasesAtTailEvenWithNewFrames() {
        repeat(300) {
            val t = it * 100L
            assertFalse(receiver.update(t, 0, false, true, t, t, -1) { error("silent") })
        }
        fun active(t: Long) = receiver.update(t, 0, false, true, t, t, 30_000) { true }
        assertTrue(active(30_000))
        assertTrue(active(32_199))
        assertFalse(active(32_200))
        assertFalse(active(35_000))
    }

    @Test fun expiredSignalsAndOldTransmitterAudioCannotRelight() {
        assertFalse(receiver.update(100, 50, false, true, 100, 100, 49) { true })
        assertFalse(receiver.update(100, 50, false, true, 100, 100, 101) { true })
        assertFalse(receiver.update(110, 50, true, true, 110, 110, 110) { true })
        assertFalse(receiver.update(120, 50, false, true, 120, 120, 110) { true })
        assertTrue(receiver.update(130, 50, false, true, 130, 130, 120) { true })
    }

    @Test fun continuousProtectionRequiresOptInAndStillReleasesOnOutputLoss() {
        assertTrue(receiver.update(100, 0, false, true, 100, 100, -1, true) { true })
        assertFalse(receiver.update(110, 0, false, true, 110, 110, -1, false) { true })
        assertTrue(receiver.update(200, 0, false, true, 200, 200, -1, true) { true })
        assertFalse(receiver.update(1700, 0, false, true, 1700, 200, -1, true) { true })
    }

    @Test fun heldSessionDoesNotResendTheSameContact() {
        val events = mutableListOf<String>()
        val panel = Pdc690Display(object : DreamDisplay {
            override fun channel(text: String) = Unit
            override fun contact(text: String, type: Int) { events += "label $type" }
            override fun call(active: Boolean, type: Int) { events += "call $type" }
        })
        panel.update(438710000,false,-1,0,false)
        assertTrue(events.isEmpty())
        repeat(12) { panel.update(438710000,false,-1,100L+it*1000,true) }
        panel.update(438711000,false,-1,12200,true)
        panel.update(438711000,false,-1,14000,false)
        panel.close()
        assertEquals(listOf("call 6","label 6","label 6","call -1","label 9"), events)
    }
}
