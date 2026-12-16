package uk.hamdigital.rig

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import uk.hamdigital.core.RigModels

internal data class MemorySlot(
    val source: String,
    val band: Int,
    val number: Int,
    val filter: Int,
    val viewOnly: Boolean,
    val dtcsPolarity: Int = 0,
    val modelId: String = RigModels.IC9700.id,
) {
    val label get() = if (modelId == RigModels.IC705.id) {
        "G${(band - 1).toString().padStart(2, '0')} M${(number - 1).toString().padStart(2, '0')}"
    } else "${when (band) { 1 -> 144; 2 -> 430; else -> 1200 }} M${number.toString().padStart(2, '0')}"
}

internal data class SavedChannel(
    val name: String,
    val hz: Long,
    val modeCode: Int,
    val data: Boolean,
    val toneMode: Int = 0,
    val toneTenths: Int = 0,
    val tsqlTenths: Int = 0,
    val dtcsCode: Int = 0,
    val split: Int = 0,
    val offsetHz: Long = 0,
    val memory: MemorySlot? = null,
)

internal enum class MemoryOrder { NUMBER, NAME, FREQUENCY }

internal fun SavedChannel.memoryLabel(index: Int) = memory?.label ?: "CH${index + 1}"

/** Both the list and the dial use the same source, search and stable ordering. */
internal data class MemoryFilter(
    val band: Int = ALL,
    val query: String = "",
    val order: MemoryOrder = MemoryOrder.NUMBER,
) {
    companion object {
        const val LOCAL = -2
        const val ALL = -1
        const val RADIO = 0
    }

    fun apply(channels: List<SavedChannel>): List<SavedChannel> {
        val text = query.trim()
        val compact = text.replace(" ", "")
        val frequency = compact.replace(".", "").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
        // Local presets precede the radio's group/slot ordered snapshot. Number before
        // filtering so view-only rows and search results never renumber local channels.
        val matches = channels.filterIndexed { index, channel ->
            val inRange = when (band) {
                ALL -> true
                LOCAL -> channel.memory == null
                RADIO -> channel.memory != null
                else -> channel.memory?.band == band
            }
            inRange && (text.isEmpty() || channel.name.contains(text, ignoreCase = true) ||
                channel.memoryLabel(index).replace(" ", "").contains(compact, ignoreCase = true) ||
                (frequency != null && channel.hz.toString().contains(frequency)))
        }
        return when (order) {
            MemoryOrder.NUMBER -> matches
            MemoryOrder.NAME -> matches.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            MemoryOrder.FREQUENCY -> matches.sortedBy { it.hz }
        }
    }
}

/** Session-only cursor over MEM. Never infer selection from a CI-V frequency reply. */
internal class LocalChannelDial(private val recall: (SavedChannel) -> Boolean) {
    enum class Result { FREQUENCY, CHANNEL, NO_OTHER, UNAVAILABLE, STALE }

    private val cursor = MutableStateFlow<SavedChannel?>(null)
    val selected = cursor.asStateFlow()
    private var all = emptyList<SavedChannel>()
    private var choices = emptyList<SavedChannel>()
    private var unavailable = emptySet<SavedChannel>()
    private var activeFilter = MemoryFilter()
    private var listFilter = MemoryFilter()
    private var browsing = false
    @Volatile var generation = 0L
        private set

    // Opening even an empty list suspends frequency tuning. Only a successful recall
    // keeps the dial in CH after dismissal. Reordering preserves the complete preset.
    @Synchronized fun update(
        available: List<SavedChannel>,
        listOpen: Boolean,
        filter: MemoryFilter = MemoryFilter(),
        unavailable: Set<SavedChannel> = emptySet(),
    ) {
        if (!listOpen && !browsing && cursor.value == null) return
        // A cancelled search must not change the range that was actually recalled.
        val nextFilter = if (listOpen) filter else activeFilter
        if (listOpen == browsing && nextFilter == listFilter && available == all &&
            unavailable == this.unavailable) return
        val next = nextFilter.apply(available).filterNot { it in unavailable }.distinct()
        if (next != choices || nextFilter != listFilter || cursor.value == null) generation++
        browsing = listOpen
        listFilter = nextFilter
        val current = cursor.value
        if (current != null && (current !in available || current in unavailable)) {
            cursor.value = if (current.memory == null) null else available.find {
                it !in unavailable && it.memory == current.memory && it.copy(name = current.name) == current
            }
        }
        val keep = browsing || cursor.value != null
        all = if (keep) available else emptyList()
        this.unavailable = if (keep) unavailable else emptySet()
        choices = if (keep) next else emptyList()
    }

    @Synchronized fun closeList() = update(all, false, unavailable = unavailable)

    @Synchronized fun clear() {
        if (!browsing && cursor.value == null) return
        generation++
        cursor.value = null
        browsing = false
        all = emptyList()
        unavailable = emptySet()
        activeFilter = MemoryFilter()
        listFilter = MemoryFilter()
        choices = emptyList()
    }

    @Synchronized fun select(channel: SavedChannel): Boolean {
        if (channel !in choices) return false
        generation++
        if (!recall(channel)) return false
        activeFilter = listFilter
        cursor.value = channel
        return true
    }

    // A queued detent may outlive a tap or mode change. Consecutive detents within
    // one generation must instead follow the most recently *applied* preset.
    @Synchronized fun turn(ticket: Long, up: Boolean, tune: () -> Unit): Result {
        if (ticket != generation) return Result.STALE
        val current = cursor.value
        if (current == null && !browsing) {
            tune()
            return Result.FREQUENCY
        }
        if (choices.isEmpty()) return Result.UNAVAILABLE
        val index = if (current == null || current !in choices) {
            if (up) 0 else choices.lastIndex
        } else {
            if (choices.size == 1) return Result.NO_OTHER
            (choices.indexOf(current) + (if (up) 1 else -1) + choices.size) % choices.size
        }
        val next = choices[index]
        if (!recall(next)) return Result.UNAVAILABLE
        activeFilter = listFilter
        cursor.value = next
        return Result.CHANNEL
    }
}
