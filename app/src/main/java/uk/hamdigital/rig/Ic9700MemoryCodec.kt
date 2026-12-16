package uk.hamdigital.rig

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import uk.hamdigital.core.RigModel
import uk.hamdigital.core.RigModels

/** CI-V 1A 00 for normal IC-9700 memories (CI-V Reference Guide, pp. 13–15, 20). */
internal object Ic9700MemoryCodec {
    data class Entry(
        val band: Int,
        val number: Int,
        val channel: SavedChannel?,
        val receiveOnly: Boolean = false,
        val filter: Int = 1,
        val dtcsPolarity: Int = 0,
    )

    private const val HEADER = 5
    private const val BLOCK = 47
    private const val NAME = 16
    private const val SINGLE = HEADER + BLOCK + NAME
    private const val DOUBLE = SINGLE + BLOCK
    private val modes = setOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05, 0x07, 0x08, 0x17, 0x22)
    private val digitalSquelch = setOf(0x00, 0x10, 0x20)
    private val polarities = setOf(0x00, 0x01, 0x10, 0x11)
    private val legacyNameCharset = sequenceOf("windows-31j", "Shift_JIS")
        .firstOrNull(Charset::isSupported)?.let(Charset::forName)

    fun request(band: Int, number: Int): IntArray {
        require(band in 1..3 && number in 1..99)
        return intArrayOf(0x1A, 0x00, band, 0x00, (number / 10 shl 4) or (number % 10))
    }

    /** Includes the subcommand. Only an explicit FF reply denotes a cleared slot. */
    fun decode(data: List<Int>): Entry? {
        if (data.size != HEADER && data.size != SINGLE && data.size != DOUBLE) return null
        if (data.any { it !in 0..255 } || data[0] != 0 || data[1] !in 1..3 || data[2] != 0) return null
        if (!isBcd(data[3]) || data[3] == 0) return null
        val band = data[1]
        val number = decimal(data[3])
        if (data.size == HEADER) return if (data[4] == 0xFF) Entry(band, number, null) else null
        if (data[4] !in 0..3) return null

        // The name follows either one block or two. The second block can be
        // present even with split off, so its presence is not a split flag.
        val name = memoryName(data.takeLast(NAME)) ?: return null
        val rx = data.subList(HEADER, HEADER + BLOCK)
        val channel = decodeBlock(rx, name, band) ?: return null
        var independentFrequency = false
        if (data.size == DOUBLE) {
            val alternate = data.subList(HEADER + BLOCK, DOUBLE - NAME)
            if (alternate != rx && alternate.any { it != 0 }) {
                val other = decodeBlock(alternate, name) ?: return null
                independentFrequency = other.hz != channel.hz
            }
        }

        // A local preset cannot restore digital routing or a separate VFO frequency.
        val receiveOnly = independentFrequency || channel.modeCode == 0x17 || channel.modeCode == 0x22 ||
            (channel.split != 0x10 && channel.offsetHz == 0L)
        return Entry(band, number, channel, receiveOnly, filter = rx[6].coerceAtLeast(1), dtcsPolarity = rx[16])
    }

    /** The two radios share the 47-byte CI-V memory payload, but support different modes. */
    internal fun decodeBlock(
        block: List<Int>, name: String, expectedBand: Int? = null, model: RigModel = RigModels.IC9700,
    ): SavedChannel? {
        if (block.size != BLOCK) return null
        if (!(0..4).all { isBcd(block[it]) } || !(20..22).all { isBcd(block[it]) }) return null
        val hz = Ic705Codec.frequencyValue(block)
        val band = model.receivedRanges.indexOfFirst { hz in it } + 1
        if (band == 0 || (expectedBand != null && band != expectedBand)) return null
        val mode = block[5]
        if (mode !in modes && !(mode == 0x06 && model.hasWfm)) return null
        if (mode == 0x22 && band != 3) return null
        if (block[6] !in 0..3 || block[7] !in 0..1) return null
        val duplex = block[8] shr 4
        val tone = block[8] and 0x0F
        // IC-705 memories also use cross-tone codes, including 0x17 and 0x27.
        if (duplex !in 0..3 || tone !in 0..7) return null
        if (duplex != 0 && (duplex == 3) != (mode == 0x22)) return null
        if (block[9] !in digitalSquelch || !isBcd(block[19])) return null
        if (!validTone(block, 10) || !validTone(block, 13)) return null
        if (block[16] !in polarities || block[17] > 7 || (block[18] and 0x88) != 0) return null
        if (band != 3 && block[22] >= 0x10) return null
        return SavedChannel(
            name = name, hz = hz, modeCode = mode, data = block[7] == 1,
            // Memory codes 4–7 correspond to the cross-tone modes 6–9 in 16 5D.
            toneMode = if (tone >= 4) tone + 2 else tone,
            toneTenths = value(block, 11), tsqlTenths = value(block, 14),
            dtcsCode = value(block, 17), split = 0x10 + duplex,
            offsetHz = Ic705Codec.offsetValue(block, 20),
        )
    }

    // CI-V does not specify an encoding flag. Prefer valid UTF-8 when both decoders
    // accept the same bytes. The archive preserves the original 16-byte field.
    internal fun memoryName(field: List<Int>): String? {
        val bytes = field.takeWhile { it != 0 }.dropLastWhile { it == 0x20 }
        if (bytes.any { it < 0x20 || it == 0x7F }) return null
        val raw = ByteArray(bytes.size) { bytes[it].toByte() }
        if (bytes.all { it < 0x80 }) return raw.toString(Charsets.US_ASCII)
        return decodeName(raw, Charsets.UTF_8)?.removePrefix("\uFEFF")
            ?: legacyNameCharset?.let { decodeName(raw, it) }.orEmpty()
    }

    private fun decodeName(raw: ByteArray, charset: Charset): String? = try {
        charset.newDecoder().decode(ByteBuffer.wrap(raw)).toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private fun isBcd(byte: Int) = byte <= 0x99 && (byte and 0x0F) <= 9
    private fun decimal(byte: Int) = (byte shr 4) * 10 + (byte and 0x0F)
    private fun value(block: List<Int>, at: Int) = decimal(block[at]) * 100 + decimal(block[at + 1])
    private fun validTone(block: List<Int>, at: Int) = block[at] == 0 && block[at + 1] < 0x30 &&
        isBcd(block[at + 1]) && isBcd(block[at + 2])
}
