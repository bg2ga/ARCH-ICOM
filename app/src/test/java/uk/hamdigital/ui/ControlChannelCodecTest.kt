package uk.hamdigital.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.hamdigital.core.RigModels
import uk.hamdigital.rig.SavedChannel
import uk.hamdigital.rig.MemorySlot

class ControlChannelCodecTest {
    @Test fun localNamesKeepWholeUnicodeCodePointsAtTheLimit() {
        val name = "台".repeat(17) + "📻"
        assertEquals(name, limitChannelName(name))
        val preset = SavedChannel(limitChannelName(name + "A"), 145_500_000, 5, false)
        assertEquals(name, parseChannels(encodeChannels(listOf(preset))).single().name)
    }

    @Test fun manualAndMirroredCopiesCanShareANameAndFrequency() {
        val manual = SavedChannel("Local", 438_710_000L, 5, false)
        val slot = MemorySlot("radio", 2, 12, 1, false)
        val remote = manual.copy(memory = slot)
        val another = remote.copy(memory = slot.copy(number = 13))
        val all = listOf(manual, remote, another).distinct()
        assertEquals(3, all.size)
        assertEquals(listOf(manual), parseChannels(encodeChannels(all)))
        assertTrue(remote.availableOn(RigModels.IC9700))
        assertFalse(remote.availableOn(RigModels.IC705))
        assertFalse(remote.copy(memory = slot.copy(viewOnly = true)).availableOn(RigModels.IC9700))
    }

    @Test fun localChannelListSkipsIncompatibleFrequenciesAndModes() {
        val radio = RigModels.IC9700
        val ch = SavedChannel("U", 438_710_000, 5, false)
        assertTrue(ch.availableOn(radio))
        assertTrue(ch.copy(data = true).availableOn(radio))
        assertFalse(ch.copy(hz = 14_270_000).availableOn(radio))
        assertFalse(ch.copy(modeCode = 0x06).availableOn(radio))
        assertFalse(ch.copy(modeCode = 0x22).availableOn(radio))
        assertTrue(ch.copy(modeCode = 0x22, hz = 1_250_000_000).availableOn(radio))
        assertFalse(ch.copy(modeCode = 0x7f).availableOn(radio))
    }

    @Test
    fun parsesLegacyFourFieldChannel() {
        val channel = parseChannels("20m|14270000|1|false").single()
        assertEquals(14_270_000L, channel.hz)
        assertEquals(0, channel.toneMode)
        assertEquals(0L, channel.offsetHz)
    }

    @Test
    fun migratesLegacyNineFieldChannelWithoutShift() {
        val channel = parseChannels("UHF|439000000|5|false|3|885|23|1|5000000").single()
        assertEquals(3, channel.toneMode)
        assertEquals(885, channel.toneTenths)
        assertEquals(0, channel.tsqlTenths)
        assertEquals(23, channel.dtcsCode)
        assertEquals(1, channel.split)
        assertEquals(5_000_000L, channel.offsetHz)
    }

    @Test
    fun roundTripsCurrentTenFieldChannel() {
        val original = SavedChannel("Call", 145_500_000L, 5, false, 2, 1_000, 1_035, 754, 2, 600_000L)
        assertEquals(original, parseChannels(encodeChannels(listOf(original))).single())
    }
}
