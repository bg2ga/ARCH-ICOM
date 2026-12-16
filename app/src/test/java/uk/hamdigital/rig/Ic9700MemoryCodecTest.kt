package uk.hamdigital.rig

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Ic9700MemoryCodecTest {
    private val uhf = listOf(
        0x00, 0x00, 0x71, 0x38, 0x04, // 438.710 MHz
        0x05, 0x01, 0x00, 0x11, 0x00, // FM, FIL1, DUP-, TONE
        0x00, 0x08, 0x85, 0x00, 0x12, 0x30, 0x00, 0x00, 0x23, 0x00,
        0x00, 0x60, 0x07,
    ) + "CQCQCQ".padEnd(24).map { it.code }

    private fun reply(
        band: Int = 2,
        first: List<Int> = uhf,
        second: List<Int> = emptyList(),
        name: String = "UHF | Local",
    ): List<Int> {
        val bytes = name.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 16)
        return listOf(0x00, band, 0x00, 0x42, 0x03) + first + second +
            bytes.map { it.toInt() and 0xFF } + List(16 - bytes.size) { 0x20 }
    }

    @Test fun readOnlyRequestsAndEmptySlotsCoverAllNormalMemories() {
        for (band in 1..3) for (n in 1..99) {
            val bcd = n.toString().toInt(16)
            assertArrayEquals(intArrayOf(0x1A, 0, band, 0, bcd), Ic9700MemoryCodec.request(band, n))
            assertEquals(Ic9700MemoryCodec.Entry(band, n, null),
                Ic9700MemoryCodec.decode(listOf(0, band, 0, bcd, 0xFF)))
        }
        for ((band, n) in listOf(0 to 1, 4 to 1, 1 to 0, 1 to 100, 3 to 107)) {
            assertThrows(IllegalArgumentException::class.java) { Ic9700MemoryCodec.request(band, n) }
        }
    }

    @Test fun singleAndRepeatedBlocksKeepTheSameNameAndRepeaterParameters() {
        val expected = SavedChannel("UHF | Local", 438_710_000L, 5, false, 1, 885, 1230, 23, 0x11, 7_600_000L)
        for (second in listOf(emptyList(), uhf, List(47) { 0 }, uhf.toMutableList().apply { this[6] = 2 })) {
            assertEquals(Ic9700MemoryCodec.Entry(2, 42, expected), Ic9700MemoryCodec.decode(reply(second = second)))
        }
    }

    @Test fun sameFrequencyDoesNotImplyTheSamePreset() {
        val a = Ic9700MemoryCodec.decode(reply())!!
        val b = Ic9700MemoryCodec.decode(reply(first = uhf.toMutableList().apply { this[8] = 0x22 }))!!
        assertNotEquals(a.channel, b.channel)
        assertEquals(a.channel!!.copy(toneMode = 2, split = 0x12), b.channel)
    }

    @Test fun utf8TakesPrecedenceWhenTheSameBytesAreValidCp932() {
        val name = "频道"
        assertEquals(name, Ic9700MemoryCodec.decode(reply(name = name))!!.channel!!.name)
        assertEquals(name, Ic9700MemoryCodec.decode(reply(name = "\uFEFF$name"))!!.channel!!.name)
    }

    @Test fun utf8NamesMayOccupyAllSixteenBytesInEitherReplyFormat() {
        val name = "世界频道📻"
        assertEquals(16, name.toByteArray(Charsets.UTF_8).size)
        for (second in listOf(emptyList(), uhf)) {
            assertEquals(name, Ic9700MemoryCodec.decode(reply(second = second, name = name))!!.channel!!.name)
        }
    }

    @Test fun localizedOrUndecodableNamesPreserveTheChannel() {
        val full = reply().dropLast(16)
        fun framed(name: ByteArray) = full + name.copyOf(16).map { it.toInt() and 255 }
        val encoded = byteArrayOf(0x92.toByte(), 0x86.toByte(), 0x8C.toByte(), 0x70) + "VHF".toByteArray()
        val record = Ic9700MemoryCodec.decode(framed(encoded))!!
        assertEquals("中継VHF", record.channel!!.name)
        assertEquals(438_710_000L, record.channel.hz)
        val padded = encoded + byteArrayOf(0, 0x81.toByte())
        assertEquals(record, Ic9700MemoryCodec.decode(framed(padded)))
        val kana = byteArrayOf(0xB1.toByte(), 0xB2.toByte())
        assertEquals("ｱｲ", Ic9700MemoryCodec.decode(framed(kana))!!.channel!!.name)
        val invalid = Ic9700MemoryCodec.decode(framed(byteArrayOf(0x81.toByte())))!!
        assertEquals("", invalid.channel!!.name)
        assertEquals(438_710_000L, invalid.channel.hz)
    }

    @Test fun decodesVhfDataAndKeepsAnUnnamedChannel() {
        val vhf = listOf(0, 0, 0x50, 0x45, 1, 1, 3, 1, 0) + uhf.drop(9)
        val entry = Ic9700MemoryCodec.decode(reply(1, vhf, name = ""))!!
        assertFalse(entry.receiveOnly)
        assertEquals(3, entry.filter)
        assertEquals(SavedChannel("", 145_500_000L, 1, true, 0, 885, 1230, 23, 0x10, 7_600_000L), entry.channel)
    }

    @Test fun aDifferentSecondBlockCannotReplaceTheReceiveFrequencyOrEnableSplit() {
        val other = uhf.toMutableList().apply { this[2] = 0x81 }
        val vhf = listOf(0, 0, 0x50, 0x45, 1) + uhf.drop(5)
        val name = "0123456789ABCDEF"
        for (alternate in listOf(other, vhf)) {
            val entry = Ic9700MemoryCodec.decode(reply(second = alternate, name = name))!!
            assertEquals(Ic9700MemoryCodec.decode(reply(name = name))!!.channel, entry.channel)
            assertTrue(entry.receiveOnly)
        }
    }

    @Test fun retainsTheTenMegahertzOffsetDigitAndDdOnThe1200MhzBand() {
        val dd = listOf(0, 0, 0x00, 0x95, 0x12, 0x22, 1, 0, 0x30) + uhf.subList(9, 20) +
            listOf(0, 0, 0x20) + uhf.drop(23)
        val entry = Ic9700MemoryCodec.decode(reply(3, dd))!!
        assertEquals(SavedChannel("UHF | Local", 1_295_000_000L, 0x22, false, 0, 885, 1230, 23, 0x13, 20_000_000L),
            entry.channel)
        assertTrue(entry.receiveOnly)
        val fm = dd.toMutableList().apply { this[5] = 5; this[8] = 0x11 }
        val analog = Ic9700MemoryCodec.decode(reply(3, fm))!!
        assertEquals(20_000_000L, analog.channel!!.offsetHz)
        assertFalse(analog.receiveOnly)
    }

    @Test fun mapsCrossTonesToTheOperatingToneCodes() {
        for (memoryCode in 4..7) {
            val fm = uhf.toMutableList().apply { this[8] = 0x10 + memoryCode }
            val entry = Ic9700MemoryCodec.decode(reply(first = fm))!!
            assertEquals(memoryCode + 2, entry.channel!!.toneMode)
            assertFalse(entry.receiveOnly)
        }
    }

    @Test fun dtcsPolarityRetainsBothNibblesForNormalAndCrossTones() {
        for (mode in 3..6) for (polarity in listOf(0x00, 0x01, 0x10, 0x11)) {
            val fm = uhf.toMutableList().apply {
                this[8] = 0x10 + mode
                this[16] = polarity
            }
            val entry = Ic9700MemoryCodec.decode(reply(first = fm))!!
            assertEquals(polarity, entry.dtcsPolarity)
            assertEquals(23, entry.channel!!.dtcsCode)
            assertFalse(entry.receiveOnly)
        }
    }

    @Test fun digitalRoutingAndMissingDuplexOffsetsRemainViewable() {
        val dv = uhf.toMutableList().apply { this[5] = 0x17 }
        val noOffset = uhf.toMutableList().apply { this[21] = 0; this[22] = 0 }
        assertTrue(Ic9700MemoryCodec.decode(reply(first = dv))!!.receiveOnly)
        assertTrue(Ic9700MemoryCodec.decode(reply(first = noOffset))!!.receiveOnly)
    }

    @Test fun echoesWrongAddressesAndDamagedFramesAreNeverEmptySlots() {
        val frame = reply()
        for (size in frame.indices) assertNull(Ic9700MemoryCodec.decode(frame.take(size)))
        assertNull(Ic9700MemoryCodec.decode(frame + 0))
        assertNull(Ic9700MemoryCodec.decode(reply(second = uhf).dropLast(1)))
        assertNull(Ic9700MemoryCodec.decode(reply(second = uhf.toMutableList().apply { this[0] = 0x1A })))
        for ((index, value) in listOf(
            0 to 1, 1 to 0, 1 to 3, 2 to 1, 3 to 0, 3 to 0x1A, 4 to 0xFF, 5 to 0xA0, 9 to 256,
            10 to 0x22, 10 to 0xFF, 12 to 2, 13 to 0x41, 17 to 0x1B, 21 to 2, 23 to 0x89,
            25 to 0x1F, 27 to 0x10, 67 to 10,
        )) assertNull("index $index", Ic9700MemoryCodec.decode(frame.toMutableList().apply { this[index] = value }))
        assertNull(Ic9700MemoryCodec.decode(listOf(0, 1, 1, 0, 0xFF)))
        assertNull(Ic9700MemoryCodec.decode(listOf(0, 1, 0, 0x0A, 0xFF)))
    }
}
