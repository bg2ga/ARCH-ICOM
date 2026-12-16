package uk.hamdigital.rig

import org.junit.Assert.*
import org.junit.Test
import uk.hamdigital.core.RigModels
import uk.hamdigital.hytera.Pdc690Knob
import uk.hamdigital.rig.LocalChannelDial.Result.*

class LocalChannelDialTest {
    private val a = SavedChannel("A", 438_710_000, 5, false, 1, 885)
    private val b = a.copy(name = "B", toneTenths = 1000, split = 0x12, offsetHz = 5_000_000)
    private val c = SavedChannel("C", 145_500_000, 5, false)
    private val channels = listOf(a, b, c)
    private val calls = mutableListOf<SavedChannel>()
    private var hzSteps = 0
    private var ready = true
    private val dial = LocalChannelDial { ready && calls.add(it) }

    private fun step(up: Boolean = true, ticket: Long = dial.generation) =
        dial.turn(ticket, up) { hzSteps++ }

    private fun SavedChannel.slot(group: Int, number: Int, viewOnly: Boolean = false) =
        copy(memory = MemorySlot("radio", group + 1, number + 1, 1, viewOnly, modelId = RigModels.IC705.id))

    @Test fun openingNeverRetunesAndClosingWithoutSelectionRestoresHz() {
        dial.update(channels, true)
        assertTrue(calls.isEmpty())
        assertNull(dial.selected.value)
        dial.closeList()
        assertEquals(FREQUENCY, step())
        assertEquals(1, hzSteps)
    }

    @Test fun cancellingAMemoryFilterPreservesTheActiveRangeAndCursor() {
        val u1 = a.copy(memory = MemorySlot("radio", 2, 1, 1, false))
        val u2 = b.copy(memory = MemorySlot("radio", 2, 2, 1, false))
        val v = c.copy(memory = MemorySlot("radio", 1, 1, 1, false))
        val all = channels + listOf(v, u1, u2)
        dial.update(all, true)
        assertTrue(dial.select(a))
        dial.closeList()
        dial.update(all, true, MemoryFilter(0))
        dial.closeList()
        assertEquals(CHANNEL, step())
        assertEquals(b, dial.selected.value)
        dial.update(all, true, MemoryFilter(2))
        assertEquals(CHANNEL, step(false))
        assertEquals(u2, dial.selected.value)
        dial.update(all, true, MemoryFilter(1))
        dial.closeList()
        assertEquals(CHANNEL, step())
        assertEquals(u1, dial.selected.value)
        val renamed = u1.copy(name = "New name")
        dial.update(all.map { if (it == u1) renamed else it }, false)
        assertEquals(renamed, dial.selected.value)
        assertEquals(listOf(a, b, u2, u1), calls)
        assertEquals(0, hzSteps)
    }

    @Test fun searchesManualNumbersRadioLabelsAndNamesWithinEachSource() {
        val local = a.copy(name = "Beacon")
        val first = local.copy(name = "Beacon 北").slot(0, 0)
        val last = c.copy(name = "West").slot(99, 99)
        val all = listOf(local, b, first, last)
        assertEquals(all, MemoryFilter().apply(all))
        assertEquals(listOf(local, b), MemoryFilter(-2).apply(all))
        assertEquals(listOf(first, last), MemoryFilter(0).apply(all))
        assertEquals(listOf(local), MemoryFilter(query = "CH1").apply(all))
        assertEquals(listOf(first), MemoryFilter(query = "G00 M00").apply(all))
        assertEquals(listOf(last), MemoryFilter(100, "G99 M99").apply(all))
        assertEquals(listOf(local, first), MemoryFilter(query = "bEaCoN").apply(all))
        assertEquals(listOf(first), MemoryFilter(0, "北").apply(all))
        assertTrue(MemoryFilter(1, "West").apply(all).isEmpty())
    }

    @Test fun sortsWithoutReorderingEqualFrequenciesOrChangingChannelNumbers() {
        val all = listOf(b, a, c)
        assertEquals(channels, MemoryFilter(order = MemoryOrder.NAME).apply(all))
        assertEquals(listOf(c, b, a), MemoryFilter(order = MemoryOrder.FREQUENCY).apply(all))
        for (query in listOf("438.710.000", "438710000")) {
            assertEquals(listOf(b, a), MemoryFilter(query = query).apply(all))
        }
        assertEquals(listOf(b), MemoryFilter(query = "CH1", order = MemoryOrder.NAME).apply(all))
        assertEquals(listOf(b, a, c), MemoryFilter(order = MemoryOrder.NUMBER).apply(all))
    }

    @Test fun selectedSearchAndOrderSurviveDismissalAndCancellingAnEmptySearch() {
        val all = listOf(b, c, a)
        dial.update(all, true, MemoryFilter(query = "438710000", order = MemoryOrder.NAME))
        assertFalse(dial.select(c))
        assertEquals(CHANNEL, step())
        assertEquals(a, dial.selected.value)
        dial.closeList()
        dial.update(all, false)
        assertEquals(CHANNEL, step())
        assertEquals(b, dial.selected.value)
        val ticket = dial.generation
        dial.update(all, true, MemoryFilter(query = "missing"))
        assertEquals(STALE, step(ticket = ticket))
        assertEquals(UNAVAILABLE, step())
        assertEquals(b, dial.selected.value)
        dial.closeList()
        assertEquals(CHANNEL, step())
        assertEquals(listOf(a, b, a), calls)
        assertEquals(0, hzSteps)
    }

    @Test fun unavailablePresetsKeepTheirNumbersButCannotBeRecalled() {
        val unavailable = setOf(a)
        dial.update(channels, true, MemoryFilter(-2, "CH1"), unavailable)
        assertFalse(dial.select(a))
        assertEquals(UNAVAILABLE, step())
        dial.update(channels, true, MemoryFilter(-2, "CH2"), unavailable)
        assertEquals(CHANNEL, step())
        assertEquals(b, dial.selected.value)
        dial.closeList()
        assertEquals(NO_OTHER, step())
        assertEquals(listOf(b), calls)
        assertEquals(0, hzSteps)
    }

    @Test fun viewOnlyMemoriesRemainVisibleAndAreSkippedAfterClosingTheList() {
        val first = a.slot(0, 0)
        val readOnly = b.slot(0, 1, viewOnly = true)
        val last = c.slot(0, 2)
        val all = channels + listOf(first, readOnly, last)
        val filter = MemoryFilter(1)
        assertEquals(listOf(first, readOnly, last), filter.apply(all))
        dial.update(all, true, filter, setOf(readOnly))
        assertFalse(dial.select(readOnly))
        assertTrue(dial.select(first))
        dial.closeList()
        assertEquals(CHANNEL, step())
        assertEquals(CHANNEL, step(false))
        assertEquals(listOf(first, last, first), calls)
        assertEquals(0, hzSteps)
    }

    @Test fun emptyAndSingleEntryNeverFallThroughToFrequency() {
        dial.update(emptyList(), true)
        assertEquals(UNAVAILABLE, step())
        dial.update(listOf(c), true)
        assertEquals(CHANNEL, step(false))
        dial.closeList()
        assertEquals(NO_OTHER, step())
        assertEquals(listOf(c), calls)
        assertEquals(0, hzSteps)
    }

    @Test fun reverseStartsAtLastAndSelectionSurvivesDismissal() {
        dial.update(channels, true)
        step(false)
        dial.closeList()
        step()
        step()
        step(false)
        step(false)
        assertEquals(listOf(c, a, b, a, c), calls)
        assertEquals(0, hzSteps)
    }

    @Test fun tappedAndQueuedSelectionsPreserveSameFrequencyAndAllToneFields() {
        dial.update(channels, true)
        assertTrue(dial.select(a))
        dial.closeList()
        val batch = dial.generation
        repeat(9) { assertEquals(CHANNEL, step(ticket = batch)) }
        assertEquals(listOf(a) + List(3) { listOf(b, c, a) }.flatten(), calls)
        assertEquals(a, dial.selected.value)
    }

    @Test fun invalidOrBlockedRecallDoesNotMoveTheCursorOrTuneHz() {
        dial.update(channels, true)
        assertTrue(dial.select(a))
        assertFalse(dial.select(c.copy(name = "deleted")))
        ready = false
        assertFalse(dial.select(c))
        assertEquals(UNAVAILABLE, step())
        assertEquals(a, dial.selected.value)
        ready = true
        step()
        assertEquals(listOf(a, b), calls)
        assertEquals(0, hzSteps)
    }

    @Test fun listChangesRetainThePresetAndDeletingItWhileBrowsingBlocksHz() {
        dial.update(channels, true)
        dial.select(b)
        dial.update(listOf(c, a, b), true)
        step()
        assertEquals(c, dial.selected.value)
        dial.update(emptyList(), true)
        assertNull(dial.selected.value)
        assertEquals(UNAVAILABLE, step())
        dial.closeList()
        assertEquals(FREQUENCY, step())
        assertEquals(1, hzSteps)
    }

    @Test fun queuedTurnsCannotCrossEntryTapOrExitButSurviveClosingAnActiveList() {
        var pending = dial.generation
        dial.update(channels, true)
        assertEquals(STALE, step(ticket = pending))
        pending = dial.generation
        dial.select(b)
        assertEquals(STALE, step(ticket = pending))
        pending = dial.generation
        dial.closeList()
        assertEquals(CHANNEL, step(ticket = pending))
        pending = dial.generation
        dial.clear()
        assertEquals(STALE, step(ticket = pending))
        assertEquals(0, hzSteps)
        assertEquals(listOf(b, c), calls)
        assertNull(dial.selected.value)
        assertEquals(FREQUENCY, step())
    }

    @Test fun fourInputMirrorsAndFastSpinsRecallOncePerDetentWithoutBoost() {
        val knob = Pdc690Knob()
        dial.update(channels, true)
        val ticket = dial.generation
        repeat(24) { n ->
            Pdc690Knob.Source.entries.forEachIndexed { i, source ->
                val action = knob.rotate(source, true, 60L * n + i, true)
                if (action == Pdc690Knob.Action.TUNE_UP) step(ticket = ticket)
            }
        }
        assertEquals(List(8) { channels }.flatten(), calls)
        assertEquals(0, hzSteps)
    }
}
