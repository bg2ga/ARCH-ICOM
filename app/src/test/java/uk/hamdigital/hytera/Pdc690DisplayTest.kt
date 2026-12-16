package uk.hamdigital.hytera

import org.junit.Assert.*
import org.junit.Test

class Pdc690DisplayTest {
    private class Widget : DreamDisplay {
        val events = mutableListOf<String>()
        override fun channel(text: String) { events += "channel $text" }
        override fun call(active: Boolean, type: Int) { events += "call $active $type" }
        override fun contact(text: String, type: Int) { events += "label $text $type" }
    }

    private val widget = Widget()
    private val panel = Pdc690Display(widget)
    private fun sample(hz: Long, now: Long, lastAudio: Long = -1) = panel.update(hz, false, lastAudio, now)

    @Test fun waitingForFirstReadDoesNotClearWidget() {
        sample(0, 100)
        sample(-1, 200)
        assertTrue(widget.events.isEmpty())
    }

    @Test fun memoryToUnsavedVfoKeepsFrequencyAndSkipsTransientZero() {
        sample(438710000, 0)
        sample(0, 100)
        sample(438711025, 200)
        sample(438711025, 400)
        assertEquals(listOf("call false -1", "channel 438.710.000", "label 438.710.000 9",
            "channel 438.711.025", "label 438.711.025 9"), widget.events)
    }

    @Test fun noSavedChannelOrModeRequiredAcrossBands() {
        sample(144005010, 0)
        sample(1296000000, 200)
        assertEquals("channel 144.005.010", widget.events[1])
        assertEquals("label 1296.000.000 9", widget.events.last())
    }

    @Test fun freshAudioWithConstantCivStartsGreenAndHoldsThroughSilence() {
        sample(438710000, 0)
        widget.events.clear()
        sample(438710000, 100, 95)
        sample(438710000, 400, 390)
        sample(438710000, 2589, 390)
        assertEquals(listOf("call true 6", "channel 438.710.000", "label 438.710.000 6"), widget.events)
        sample(438710000, 2590, 390)
        assertEquals(listOf("call false -1", "channel 438.710.000", "label 438.710.000 9"), widget.events.takeLast(3))
        assertFalse(widget.events.any { it.endsWith(" 7") })
    }

    @Test fun retuningDuringReceiveDoesNotRestartOrDropTheCall() {
        sample(438710000, 100, 99)
        sample(0, 200, 110)
        sample(438712500, 300, 280)
        sample(0, 2600, 280)
        assertEquals(listOf("call true 6", "call false -1"), widget.events.filter { it.startsWith("call ") })
        assertEquals(listOf("label 438.710.000 6", "label 438.712.500 6", "label 438.712.500 9"),
            widget.events.filter { it.startsWith("label ") })
        assertTrue(widget.events.none { it.contains(" 0.000.000") })
    }

    @Test fun staleOrFutureAudioNeverStartsReceive() {
        sample(438710000, 3000, 50)
        sample(438710000, 3100, 3200)
        assertTrue(widget.events.none { it.startsWith("call true") })
    }

    @Test fun widgetRefreshReassertsTheFrequencyWithoutContinuousWrites() {
        repeat(50) { sample(438710000, it * 100L) }
        assertEquals(3, widget.events.size)
        sample(438710000, 5000)
        assertEquals(widget.events.drop(1).take(2), widget.events.drop(3))
    }

    @Test fun disconnectReleasesOnlyActiveCallsAndReconnectRefreshesSameFrequency() {
        sample(438710000, 300, 280)
        panel.close()
        panel.close()
        assertEquals(1, widget.events.count { it == "call false -1" })
        widget.events.clear()
        Pdc690Display(widget).update(438710000, false, -1L, 10000)
        assertEquals(listOf("call false -1", "channel 438.710.000", "label 438.710.000 9"), widget.events)
    }

    @Test fun speakerLabelIsNeverBlankAndConsecutiveRetunesKeepTheLastFrequency() {
        repeat(50) { sample(438710000L + it * 1000, it * 100L, it * 100L) }
        assertEquals(1, widget.events.count { it == "call true 6" })
        assertEquals("label 438.759.000 6", widget.events.last())
        assertEquals(50, widget.events.count { it.startsWith("channel 438.") })
    }

    @Test fun modelMatchIsBounded() {
        listOf("PDC690", "pdc690-5504", " PDC690 A10 ", "PTC690").forEach { assertTrue(isPdc690Model(it)) }
        listOf("PDC760", "PDC6900", "X-PDC690", "PDC680", null).forEach { assertFalse(isPdc690Model(it)) }
    }

    @Test fun duplicateEdgeFilterDoesNotSwallowTheOppositeEdgeOrFastSecondGesture() {
        val edges = Pdc690Edges()
        assertTrue(edges.accept(true, 1000))
        assertFalse(edges.accept(true, 1004))
        assertTrue(edges.accept(false, 1010))
        assertFalse(edges.accept(false, 1011))
        assertTrue(edges.accept(true, 1020))
        assertTrue(edges.accept(false, 1060))
    }
}
