package uk.hamdigital.rig

import uk.hamdigital.core.RigModels
import uk.hamdigital.rig.Ic9700MemoryCodec.Entry

/** CI-V 1A 00 for ordinary IC-705 memories (CI-V Reference Guide, "Memory content"). */
internal object Ic705MemoryCodec {
    private const val HEADER = 6
    private const val BLOCK = 47
    private const val NAME = 16
    private const val FULL = HEADER + 2 * BLOCK + NAME

    // The shared slot model is one-based. The radio numbers both groups and channels 00–99.
    fun request(band: Int, number: Int): IntArray {
        require(band in 1..100 && number in 1..100)
        return intArrayOf(0x1A, 0x00, 0, bcd(band - 1), 0, bcd(number - 1))
    }

    /** Includes the subcommand. An echoed request ends at the address. A blank reply adds FF. */
    fun decode(data: List<Int>): Entry? {
        if (data.size != HEADER && data.size != FULL) return null
        if (data.any { it !in 0..255 } || data[0] != 0 || data[1] != 0 || data[3] != 0) return null
        val group = slot(data[2]) ?: return null
        val number = slot(data[4]) ?: return null
        val flags = data[5]
        if (data.size == HEADER) return if (flags == 0xFF) Entry(group, number, null) else null
        if ((flags shr 4) > 1 || (flags and 0x0F) > 3) return null

        val name = Ic9700MemoryCodec.memoryName(data.takeLast(NAME)) ?: return null
        val rx = data.subList(HEADER, HEADER + BLOCK)
        val channel = Ic9700MemoryCodec.decodeBlock(rx, name, model = RigModels.IC705) ?: return null
        val alternate = data.subList(HEADER + BLOCK, FULL - NAME)
        val split = (flags and 0x10) != 0
        // The second block is present even with split off. Only the split bit activates it.
        if (alternate != rx && (split || alternate.any { it != 0 }) &&
            Ic9700MemoryCodec.decodeBlock(alternate, name, model = RigModels.IC705) == null) return null

        val viewOnly = split || channel.modeCode == 0x17 || (channel.split != 0x10 && channel.offsetHz == 0L)
        return Entry(group, number, channel, viewOnly, filter = rx[6].coerceAtLeast(1), dtcsPolarity = rx[16])
    }

    private fun bcd(value: Int) = (value / 10 shl 4) or (value % 10)

    private fun slot(byte: Int): Int? {
        if (byte > 0x99 || (byte and 0x0F) > 9) return null
        return (byte shr 4) * 10 + (byte and 0x0F) + 1
    }
}
