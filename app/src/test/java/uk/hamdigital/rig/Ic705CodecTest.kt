package uk.hamdigital.rig

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import uk.hamdigital.core.RigModels

class Ic705CodecTest {
    @Test fun dtcsPolarityUsesTheHighNibbleForTransmit() {
        assertEquals(0x00, Ic705Codec.dtcsPolarity(false, false))
        assertEquals(0x10, Ic705Codec.dtcsPolarity(true, false))
        assertEquals(0x01, Ic705Codec.dtcsPolarity(false, true))
        assertEquals(0x11, Ic705Codec.dtcsPolarity(true, true))
    }

    @Test fun levelEncodingMatchesIcomTwoByteBcd() {
        assertArrayEquals(intArrayOf(0x01, 0x00), Ic705Codec.levelBcd(100))
        assertArrayEquals(intArrayOf(0x01, 0x28), Ic705Codec.levelBcd(128))
        assertArrayEquals(intArrayOf(0x02, 0x55), Ic705Codec.levelBcd(255))
    }

    @Test fun levelDecodingHandlesOneAndTwoByteReplies() {
        assertEquals(100, Ic705Codec.levelValue(listOf(0x01, 0x00)))
        assertEquals(128, Ic705Codec.levelValue(listOf(0x01, 0x28)))
        assertEquals(0, Ic705Codec.levelValue(listOf(0x00)))
    }

    @Test fun filterWidthTableAndLimits() {
        assertEquals(50, Ic705Codec.filterWidth("USB", 0))
        assertEquals(550, Ic705Codec.filterWidth("USB", 10))
        assertEquals(700, Ic705Codec.filterWidth("CW", 11))
        assertEquals(3600, Ic705Codec.filterWidth("USB", 99))
        assertEquals(200, Ic705Codec.filterWidth("AM", 0))
        assertEquals(10000, Ic705Codec.filterWidth("AM", 99))
        assertEquals(31, Ic705Codec.filterLimit("RTTY"))
    }

    @Test fun repeaterOffsetReplyUsesHundredHertzBcdAndRestoresMegahertz() {
        assertEquals(600_000L, Ic705Codec.offsetValue(listOf(0x00, 0x60, 0x00)))
        assertEquals(7_600_000L, Ic705Codec.offsetValue(listOf(0x00, 0x60, 0x07)))
        assertEquals(5_000_000L, Ic705Codec.offsetValue(listOf(0x00, 0x00, 0x05)))
    }

    @Test fun repeaterOffsetPayloadUsesTheMiddleThreeFrequencyBytes() {
        assertArrayEquals(intArrayOf(0x00, 0x60, 0x00), Ic705Codec.repeaterOffsetBcd(600_000L))
        assertArrayEquals(intArrayOf(0x00, 0x60, 0x07), Ic705Codec.repeaterOffsetBcd(7_600_000L))
        assertArrayEquals(intArrayOf(0x00, 0x00, 0x05), Ic705Codec.repeaterOffsetBcd(5_000_000L))
        assertEquals(600_000L, Ic705Codec.normalizedOffsetHz(600_049L))
        assertEquals(9_999_900L, Ic705Codec.normalizedOffsetHz(20_000_000L))
    }

    @Test fun ic9700PreservesSixDigitOffsetsOnTheTarget23cmBand() {
        val model = RigModels.IC9700
        val target = 1_295_000_000L
        val bytes = Ic705Codec.repeaterOffsetBcd(20_000_000L, model, target)
        assertArrayEquals(intArrayOf(0x00, 0x00, 0x20), bytes)
        val readback = Ic705Codec.offsetValue(bytes.toList())
        assertEquals(20_000_000L, Ic705Codec.normalizedOffsetHz(readback, model, target))
        assertEquals(20_000_100L, Ic705Codec.normalizedOffsetHz(20_000_050L, model, target))
        assertEquals(99_999_900L, Ic705Codec.normalizedOffsetHz(100_000_000L, model, target))
    }

    @Test fun extendedOffsetsRequireBothIc9700And23cm() {
        for (target in listOf(0L, 145_000_000L, 438_710_000L)) {
            assertEquals(9_999_900L, Ic705Codec.normalizedOffsetHz(20_000_000L, RigModels.IC9700, target))
        }
        assertArrayEquals(intArrayOf(0x99, 0x99, 0x09),
            Ic705Codec.repeaterOffsetBcd(20_000_000L, RigModels.IC905, 1_295_000_000L))
    }

    @Test fun duplexOffUsesSimplexModeNotSplitOff() {
        assertEquals(0x10, Ic705Codec.duplexMode(0))
        assertEquals(0x10, Ic705Codec.duplexMode(0x10))
        assertEquals(0x11, Ic705Codec.duplexMode(0x11))
        assertEquals(0x12, Ic705Codec.duplexMode(0x12))
        assertEquals(0x10, Ic705Codec.duplexState(0x00))
        assertEquals(0x12, Ic705Codec.duplexState(0x12))
    }

    @Test fun frequencyBcdRoundTripsEveryScopeSpan() {
        listOf(2_500L, 5_000L, 10_000L, 25_000L, 50_000L, 100_000L, 250_000L, 500_000L,
            14_074_000L, 14_200_000L, 145_500_000L, 438_500_000L).forEach { hz ->
            assertEquals(hz, Ic705Codec.frequencyValue(Ic705Codec.frequencyBcd(hz).toList()))
        }
    }

    @Test fun percentAndNrScalesAreBounded() {
        assertEquals(0, Ic705Codec.levelPercent(0))
        assertEquals(100, Ic705Codec.levelPercent(255))
        assertEquals(0, Ic705Codec.rawFromPercent(0))
        assertEquals(255, Ic705Codec.rawFromPercent(100))
        assertEquals(0, Ic705Codec.nrDisplay(0))
        assertEquals(9, Ic705Codec.nrDisplay(255))
        assertEquals(0, Ic705Codec.nrRaw(0))
        assertEquals(255, Ic705Codec.nrRaw(9))
    }

    @Test fun levelPercentRoundTripsEveryDisplayedPercent() {
        for (percent in 0..100) {
            assertEquals(percent, Ic705Codec.levelPercent(Ic705Codec.rawFromPercent(percent)))
        }
    }

    @Test fun atuUsesIcomControlCommand() {
        assertArrayEquals(intArrayOf(0x1C, 0x01, 0x00), Ic705Codec.atuCommand(0))
        assertArrayEquals(intArrayOf(0x1C, 0x01, 0x01), Ic705Codec.atuCommand(1))
        assertArrayEquals(intArrayOf(0x1C, 0x01, 0x02), Ic705Codec.atuCommand(2))
    }

    @Test fun dualReceiverQueriesMatchIcomCiV() {
        assertArrayEquals(intArrayOf(0x26, 0x00), Ic705Codec.modeQuery(true))
        assertArrayEquals(intArrayOf(0x26, 0x01), Ic705Codec.modeQuery(false))
        assertArrayEquals(intArrayOf(0x16, 0x59, 0x01), Ic705Codec.dualWatchCommand(true))
        assertArrayEquals(intArrayOf(0x16, 0x59, 0x00), Ic705Codec.dualWatchCommand(false))
        assertArrayEquals(intArrayOf(0x16, 0x5A, 0x01), Ic705Codec.satelliteModeCommand(true))
        assertArrayEquals(intArrayOf(0x16, 0x5A, 0x00), Ic705Codec.satelliteModeCommand(false))
    }

    @Test fun supplyMetersUseIc705VoltageAndCurrentCalibration() {
        assertEquals(13.809f, Ic705Codec.supplyVoltage(208), 0.001f)
        assertEquals(16f, Ic705Codec.supplyVoltage(241), 0.001f)
        assertEquals(4f, Ic705Codec.supplyCurrent(241), 0.001f)
        assertEquals(0f, Ic705Codec.supplyCurrent(0), 0.001f)
    }

    @Test fun dualVfoQueriesMapSelectedAndUnselectedUsingRequestTimeContext() {
        val tracker = Ic705Codec.VfoQueryTracker()
        val context = Ic705Codec.VfoQueryContext(epoch = 7, selectedVfo = 1, issuedAtMs = 1_000)
        tracker.enqueue(0x25, 0x00, context)
        tracker.enqueue(0x25, 0x01, context)
        tracker.enqueue(0x26, 0x00, context)
        tracker.enqueue(0x26, 0x01, context)

        assertEquals(1, tracker.consumeTarget(0x25, 0x00, 1_050, 7))
        assertEquals(0, tracker.consumeTarget(0x25, 0x01, 1_050, 7))
        assertEquals(1, tracker.consumeTarget(0x26, 0x00, 1_050, 7))
        assertEquals(0, tracker.consumeTarget(0x26, 0x01, 1_050, 7))
    }

    @Test fun dualVfoQueryIsDiscardedWhenVfoEpochChangesOrReplyExpires() {
        val tracker = Ic705Codec.VfoQueryTracker()
        tracker.enqueue(0x25, 0x00, Ic705Codec.VfoQueryContext(epoch = 3, selectedVfo = 0, issuedAtMs = 2_000))
        assertEquals(null, tracker.consumeTarget(0x25, 0x00, 2_050, 4))

        tracker.enqueue(0x26, 0x00, Ic705Codec.VfoQueryContext(epoch = 4, selectedVfo = 1, issuedAtMs = 2_000))
        assertEquals(null, tracker.consumeTarget(0x26, 0x00, 6_001, 4))
    }

    @Test fun dualVfoResponsesDoNotOverwriteTheOtherVfoSlot() {
        val selectedA = Ic705Codec.withDualFrequency(RigState(selectedVfo = 0), 1, 439_525_000)
        assertEquals(0L, selectedA.freqAHz)
        assertEquals(439_525_000L, selectedA.freqBHz)

        val selectedB = Ic705Codec.withDualMode(
            RigState(selectedVfo = 1, mode = "FM", modeB = "FM", filter = 1),
            0,
            "USB",
            dataOn = true,
            filter = 2,
        )
        assertEquals("USB", selectedB.modeA)
        assertEquals("FM", selectedB.modeB)
        assertEquals("FM", selectedB.mode)
        assertEquals(1, selectedB.filter)
        assertEquals(true, selectedB.dataA)
    }

    @Test fun vfoModeReplyUsesModeDataAndFilterFieldsInIcomOrder() {
        val reply = Ic705Codec.vfoModeReply(listOf(0x00, 0x01, 0x01, 0x03))
        assertEquals(0x01, reply?.modeByte)
        assertEquals(true, reply?.dataOn)
        assertEquals(3, reply?.filter)
        assertEquals(null, Ic705Codec.vfoModeReply(listOf(0x00, 0x01, 0x01)))
    }

    @Test fun dualModeReplyNeverTreatsDataByteAsFilter() {
        val state = Ic705Codec.withDualMode(
            RigState(selectedVfo = 0, mode = "USB", modeA = "USB", filter = 2),
            0,
            "USB",
            dataOn = false,
            filter = 3,
        )
        assertEquals(false, state.data)
        assertEquals(3, state.filter)
    }
}
