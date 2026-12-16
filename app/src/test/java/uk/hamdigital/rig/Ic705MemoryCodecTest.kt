package uk.hamdigital.rig

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class Ic705MemoryCodecTest {
    private val vhf = listOf(
        0x00, 0x00, 0x65, 0x45, 0x01, // 145.650 MHz
        0x05, 0x03, 0x00, 0x13, 0x00, // FM, FIL3, DUP-, DTCS
        0x00, 0x08, 0x85, 0x00, 0x12, 0x30, 0x11, 0x00, 0x23, 0x00,
        0x00, 0x60, 0x00,
    ) + "CQCQCQ".padEnd(24).map { it.code }

    private fun reply(
        rx: List<Int> = vhf,
        alternate: List<Int> = rx,
        flags: Int = 0x03,
        name: ByteArray = "VHF".toByteArray(),
    ): List<Int> {
        require(name.size <= 16)
        return listOf(0, 0, 0x23, 0, 0x99, flags) + rx + alternate +
            name.map { it.toInt() and 255 } + List(16 - name.size) { 0x20 }
    }

    @Test fun everyOrdinaryGroupAndChannelHasAnUnambiguousReadAddress() {
        for (group in 0..99) for (index in 0..99) {
            val address = intArrayOf(0x1A, 0, 0, group.toString().toInt(16), 0, index.toString().toInt(16))
            assertArrayEquals(address, Ic705MemoryCodec.request(group + 1, index + 1))
            assertEquals(Ic9700MemoryCodec.Entry(group + 1, index + 1, null),
                Ic705MemoryCodec.decode(address.drop(1) + 0xFF))
        }
        for ((group, slot) in listOf(0 to 1, 101 to 1, 1 to 0, 1 to 101)) {
            assertThrows(IllegalArgumentException::class.java) { Ic705MemoryCodec.request(group, slot) }
        }
    }

    @Test fun onlyExplicitEmptyRepliesFromOrdinarySlotsAreAccepted() {
        val address = listOf(0, 0, 0, 0, 0)
        assertNull(Ic705MemoryCodec.decode(address))
        assertNull(Ic705MemoryCodec.decode(address + 0))
        assertNull(Ic705MemoryCodec.decode(address + 0xFF + 0))
        assertNull(Ic705MemoryCodec.decode(listOf(0, 1, 0, 0, 0, 0xFF))) // Call group
        assertNull(Ic705MemoryCodec.decode(listOf(0, 0, 0, 1, 0, 0xFF)))
        assertNull(Ic705MemoryCodec.decode(listOf(0, 0, 0xA0, 0, 0, 0xFF)))
        assertNull(Ic705MemoryCodec.decode(listOf(0, 0, 0, 0, 0x1F, 0xFF)))
        assertNull(Ic705MemoryCodec.decode(listOf(0, 1, 0, 1, 0xFF))) // IC-9700
    }

    @Test fun restoresFilterTonePolarityAndOffsetFromTheReceiveBlock() {
        val channel = SavedChannel("VHF", 145_650_000L, 5, false, 3, 885, 1230, 23, 0x11, 600_000L)
        for (flags in 0..3) {
            assertEquals(Ic9700MemoryCodec.Entry(24, 100, channel, false, 3, 0x11),
                Ic705MemoryCodec.decode(reply(flags = flags)))
        }
    }

    @Test fun supportsHfDataWfmAndTheUhfBandInTheSameGroup() {
        fun block(hz: Long, mode: Int, data: Int = 0) =
            Ic705Codec.frequencyBcd(hz).toList() + listOf(mode, 1, data, 0) + vhf.drop(9)
        for ((hz, mode) in listOf(30_000L to 2, 14_074_000L to 1, 96_500_000L to 6, 199_999_999L to 2,
            400_000_000L to 5, 470_000_000L to 5)) {
            val entry = Ic705MemoryCodec.decode(reply(block(hz, mode, if (mode == 1) 1 else 0)))!!
            val channel = entry.channel!!
            assertEquals(hz, channel.hz)
            assertEquals(mode, channel.modeCode)
            assertEquals(mode == 1, channel.data)
            assertFalse(entry.receiveOnly)
        }
        for (hz in listOf(29_999L, 200_000_000L, 399_999_999L, 470_000_001L)) {
            assertNull(Ic705MemoryCodec.decode(reply(block(hz, 5))))
        }
    }

    @Test fun splitBitControlsRecallEvenWhenTheBlocksAreIdentical() {
        val other = Ic705Codec.frequencyBcd(435_000_000L).toList() + vhf.drop(5)
        for (flags in 0x10..0x13) {
            assertTrue(Ic705MemoryCodec.decode(reply(flags = flags))!!.receiveOnly)
            val entry = Ic705MemoryCodec.decode(reply(alternate = other, flags = flags))!!
            assertTrue(entry.receiveOnly)
            assertEquals(145_650_000L, entry.channel!!.hz)
        }
        assertFalse(Ic705MemoryCodec.decode(reply(alternate = other))!!.receiveOnly)
        assertFalse(Ic705MemoryCodec.decode(reply(alternate = List(47) { 0 }))!!.receiveOnly)
        assertNull(Ic705MemoryCodec.decode(reply(alternate = List(47) { 0 }, flags = 0x10)))
        val dv = vhf.toMutableList().apply { this[5] = 0x17; this[8] = 0; this[9] = 0x20 }
        assertTrue(Ic705MemoryCodec.decode(reply(dv))!!.receiveOnly)
        val noOffset = vhf.toMutableList().apply { this[21] = 0 }
        assertTrue(Ic705MemoryCodec.decode(reply(noOffset))!!.receiveOnly)
    }

    @Test fun preservesFullUtf8NamesAndLegacyCp932() {
        val utf8 = "世界频道📻"
        assertEquals(16, utf8.toByteArray().size)
        assertEquals(utf8, Ic705MemoryCodec.decode(reply(name = utf8.toByteArray()))!!.channel!!.name)
        val legacy = byteArrayOf(0x92.toByte(), 0x86.toByte(), 0x8C.toByte(), 0x70, 0)
        assertEquals("中継", Ic705MemoryCodec.decode(reply(name = legacy))!!.channel!!.name)
        assertEquals("", Ic705MemoryCodec.decode(reply(name = byteArrayOf()))!!.channel!!.name)
    }

    @Test fun crossToneMemoriesPreserveDuplexAndMapToOperatingToneCodes() {
        for (duplex in 1..2) for (tone in 4..7) {
            val block = vhf.toMutableList().apply { this[8] = (duplex shl 4) or tone }
            val entry = Ic705MemoryCodec.decode(reply(block))!!
            val channel = entry.channel!!
            assertEquals(0x10 + duplex, channel.split)
            assertEquals(tone + 2, channel.toneMode)
            assertEquals(1230, channel.tsqlTenths)
            assertFalse(entry.receiveOnly)
        }
    }

    @Test fun rejectsPartialRecordsInvalidBcdAndUnsupportedFields() {
        val frame = reply()
        assertEquals(116, frame.size)
        for (size in frame.indices) assertNull(Ic705MemoryCodec.decode(frame.take(size)))
        assertNull(Ic705MemoryCodec.decode(frame + 0))
        for ((index, value) in listOf(
            0 to 1, 1 to 1, 2 to 0xA1, 3 to 1, 4 to 0x0F, 5 to 0x04, 5 to 0x20, 5 to 0xFF,
            6 to 0xFA, 10 to 256, 11 to 0x22, 12 to 4, 13 to 2, 14 to 0x30, 14 to 0x18, 14 to 0x1F,
            15 to 1, 18 to 0xFA, 22 to 2, 24 to 0x89, 25 to 0x1A, 26 to 0xAF, 28 to 0x10,
            53 to 0x1A, 115 to 10,
        )) assertNull("index $index", Ic705MemoryCodec.decode(frame.toMutableList().apply { this[index] = value }))
    }
}
