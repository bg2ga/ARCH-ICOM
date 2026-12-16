package uk.hamdigital.rig

import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import uk.hamdigital.core.RigModel
import uk.hamdigital.core.RigModels

/** Keep the original validated records, including fields that a local preset cannot represent. */
internal interface MemoryArchive {
    suspend fun load(source: String): String
    suspend fun save(source: String, records: String)
}

internal fun RigState.canReadMemories(model: RigModel = RigModels.IC9700): Boolean =
    link == RigState.Link.CONNECTED && freqHz > 0 && mode.isNotBlank() &&
        !tx && !txRequested && !vfoSwitching &&
        (model == RigModels.IC705 || (model == RigModels.IC9700 && satelliteMode == 0))

internal enum class MemoryLayout(val model: RigModel, val groups: Int, val size: Int) {
    IC9700(RigModels.IC9700, 3, 99),
    IC705(RigModels.IC705, 100, 100);

    val total get() = groups * size
    fun request(id: Int): IntArray {
        val group = (id - 1) / 100
        val number = (id - 1) % 100 + 1
        return when (this) {
            IC9700 -> Ic9700MemoryCodec.request(group, number)
            IC705 -> Ic705MemoryCodec.request(group, number)
        }
    }

    fun decode(data: List<Int>) = when (this) {
        IC9700 -> Ic9700MemoryCodec.decode(data)
        IC705 -> Ic705MemoryCodec.decode(data)
    }

    fun groupSlots(group: Int) = (group * 100 + 1)..(group * 100 + size)

    fun readOrder(cached: Set<Int>) = linkedSetOf<Int>().apply {
        if (this@MemoryLayout == IC705) {
            // Check known channels first, then sample the start of every group.
            addAll(cached)
            addAll(groupSlots(1).take(10))
            for (group in 1..groups) addAll(groupSlots(group).take(2))
        }
        for (group in 1..groups) addAll(groupSlots(group))
    }
}

internal fun memorySource(mac: ByteArray?, fallback: String): String {
    val valid = mac?.takeIf { it.size == 6 && it.any { b -> b != 0.toByte() } && it.any { b -> b != (-1).toByte() } }
    val identity = valid?.let { "mac:" + it.toList().hex() } ?: fallback
    return MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).toList().hex()
}

private fun List<Number>.hex() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal enum class MemoryRange { KNOWN, GROUP, ALL }

internal data class MemoryStatus(
    val phase: Phase = Phase.DISCONNECTED,
    val total: Int = 0,
    val checked: Int = 0,
    val confirmed: Int = 0,
    val lastComplete: Long = 0L,
    // Unconfirmed IC-705 slots for which a matching but malformed reply arrived.
    val invalidReplies: Int = 0,
    val range: MemoryRange = MemoryRange.ALL,
    val group: Int = 0,
) {
    enum class Phase { DISCONNECTED, WAITING, READING, COMPLETE, PARTIAL, ERROR }
    val busy get() = phase == Phase.WAITING || phase == Phase.READING
}

/** One reader per CI-V session. Only responses to outstanding reads may modify the local copy. */
internal class RadioMemorySync(
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val spacingMs: Long = 50,
    private val timeoutMs: Long = 1_200,
    private val intervalMs: Long = 180_000,
) {
    private companion object {
        const val IC705_RETRY_LIMIT = 20
    }

    private data class Record(val entry: Ic9700MemoryCodec.Entry, val bytes: List<Int>) {
        val id get() = entry.band * 100 + entry.number
        fun preset(source: String, model: RigModel) = entry.channel?.copy(
            memory = MemorySlot(source, entry.band, entry.number, entry.filter, entry.receiveOnly, entry.dtcsPolarity, model.id)
        )
    }

    private class Pending(val request: IntArray) {
        val response = CompletableDeferred<Record>()
        @Volatile var invalid = false

        // The decoder receives the subcommand and address without the CI-V command byte.
        // An echoed read contains no payload and is not evidence of a malformed reply.
        fun matches(data: List<Int>) = data.size >= request.size &&
            (1 until request.size).all { data[it - 1] == request[it] }
    }

    private data class Request(val range: MemoryRange, val group: Int = 0)

    private class Session(val layout: MemoryLayout) {
        val pending = ConcurrentHashMap<Int, Pending>()
        val initial = Request(if (layout == MemoryLayout.IC705) MemoryRange.KNOWN else MemoryRange.ALL)
        val refresh = Channel<Request>(Channel.CONFLATED)
        val preferredGroup = AtomicInteger()
        var job: Job? = null
    }

    private val _channels = MutableStateFlow<List<SavedChannel>>(emptyList())
    val channels = _channels.asStateFlow()
    private val _status = MutableStateFlow(MemoryStatus())
    val status = _status.asStateFlow()
    @Volatile private var current: Session? = null

    @Synchronized fun close() {
        current?.job?.cancel()
        current = null
        _channels.value = emptyList()
        _status.value = MemoryStatus()
    }

    @Synchronized fun open(
        source: String, archive: MemoryArchive, ready: () -> Boolean, layout: MemoryLayout = MemoryLayout.IC9700,
        network: Boolean = false, send: (IntArray) -> Unit,
    ) {
        close()
        val session = Session(layout)
        current = session
        _status.value = MemoryStatus(MemoryStatus.Phase.WAITING, range = session.initial.range,
            total = if (layout == MemoryLayout.IC705) 0 else layout.total)
        session.job = scope.launch {
            var request = session.initial
            while (true) {
                try {
                    val key = if (layout == MemoryLayout.IC705) "ic705.$source" else source
                    scan(session, key, archive, ready, send, network, request)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    publish(session, status.value.copy(phase = MemoryStatus.Phase.ERROR))
                } finally {
                    session.pending.clear()
                }
                // The IC-705's sparse address space is explored only on demand.
                request = if (layout == MemoryLayout.IC705) session.refresh.receive()
                    else withTimeoutOrNull(intervalMs) { session.refresh.receive() } ?: session.initial
            }
        }
    }

    @Synchronized fun prioritizeGroup(group: Int) {
        val session = current ?: return
        if (session.layout != MemoryLayout.IC705 || group !in 1..session.layout.groups) return
        val state = status.value
        if (state.busy && state.range == MemoryRange.ALL) {
            session.preferredGroup.set(group)
        } else if (!state.busy || state.group != group) {
            enqueue(session, Request(MemoryRange.GROUP, group))
        }
    }

    @Synchronized fun refresh() {
        val session = current ?: return
        if (!status.value.busy) enqueue(session, session.initial)
    }

    @Synchronized fun refreshAll() {
        val session = current ?: return
        if (!status.value.busy) enqueue(session, Request(MemoryRange.ALL))
    }

    private fun enqueue(session: Session, request: Request) {
        if (!status.value.busy) {
            _status.value = status.value.copy(phase = MemoryStatus.Phase.WAITING,
                range = request.range, group = request.group)
        }
        session.refresh.trySend(request)
    }

    fun refreshIfStale() {
        if (current?.layout == MemoryLayout.IC705) return
        val state = status.value
        if (state.phase != MemoryStatus.Phase.COMPLETE ||
            System.currentTimeMillis() - state.lastComplete !in 0..30_000L) refresh()
    }

    fun accept(data: List<Int>) {
        val session = current ?: return
        val entry = session.layout.decode(data)
        if (entry == null) {
            if (session.layout == MemoryLayout.IC705) {
                session.pending.values.firstOrNull { it.matches(data) }?.invalid = true
            }
            return
        }
        val record = Record(entry, data.toList())
        session.pending[record.id]?.response?.complete(record)
    }

    @Synchronized private fun publish(session: Session, state: MemoryStatus, presets: List<SavedChannel>? = null) {
        if (current !== session) return
        if (presets != null) _channels.value = presets
        _status.value = state
    }

    private suspend fun scan(
        session: Session, source: String, archive: MemoryArchive, ready: () -> Boolean, send: (IntArray) -> Unit,
        network: Boolean, request: Request,
    ) {
        val layout = session.layout
        val stored = archive.load(source)
        val records = sortedMapOf<Int, Record>()
        val lines = stored.lineSequence().iterator()
        val last = lines.next().toLongOrNull() ?: 0L
        for (line in lines) {
            if (line.length !in 2..232 || line.length % 2 != 0) continue
            val data = line.chunked(2).mapNotNull { it.toIntOrNull(16) }
            if (data.size * 2 != line.length) continue
            val entry = layout.decode(data) ?: continue
            val record = Record(entry, data)
            if (entry.channel != null) records[record.id] = record
        }
        fun presets() = records.values.mapNotNull { it.preset(source, layout.model) }
        fun serialize(timestamp: Long) = buildString {
            append(timestamp)
            for (record in records.values) append('\n').append(record.bytes.hex())
        }
        val missing = when (request.range) {
            MemoryRange.KNOWN -> LinkedHashSet(records.keys)
            MemoryRange.GROUP -> layout.groupSlots(request.group).toCollection(linkedSetOf())
            MemoryRange.ALL -> layout.readOrder(records.keys)
        }
        val total = missing.size
        var state = MemoryStatus(MemoryStatus.Phase.WAITING, total = total, lastComplete = last,
            range = request.range, group = request.group)
        publish(session, state, presets())

        // The IC-705 has 10,000 possible addresses. Shorten the network interval
        // only while all requests in the previous window have received a reply.
        val fastInterval = if (network && layout == MemoryLayout.IC705) minOf(30L, spacingMs) else spacingMs
        var interval = spacingMs
        var silent = 0
        var dirty = false
        var lastSave = 0
        val invalid = mutableSetOf<Int>()
        // Both models get a batched retry. For a small remainder on the IC-705,
        // retry one address at a time with increasing gaps on the shared CI-V link.
        val passes = if (layout == MemoryLayout.IC705) 4 else 2
        passes@ for (pass in 1..passes) {
            val single = pass > 2
            if (missing.isEmpty() || (single && missing.size > IC705_RETRY_LIMIT)) break
            val window = if (single) 1 else 5
            val remaining = LinkedHashSet(missing)
            var priority = emptyList<Int>().iterator()
            while (remaining.isNotEmpty()) {
                val group = session.preferredGroup.getAndSet(0)
                if (group != 0) priority = layout.groupSlots(group).iterator()
                val batch = ArrayList<Int>(window)
                while (batch.size < window && priority.hasNext()) {
                    val id = priority.next()
                    if (remaining.remove(id)) batch.add(id)
                }
                val next = remaining.iterator()
                while (batch.size < window && next.hasNext()) {
                    batch.add(next.next())
                    next.remove()
                }
                for (id in batch) {
                    if (single) delay(spacingMs * 3 * (pass - 2))
                    currentCoroutineContext().ensureActive()
                    while (!ready()) {
                        state = state.copy(phase = MemoryStatus.Phase.WAITING)
                        publish(session, state)
                        delay(250)
                    }
                    val pending = Pending(layout.request(id))
                    session.pending[id] = pending
                    send(pending.request)
                    if (!single) delay(interval)
                }
                withTimeoutOrNull(timeoutMs) { batch.forEach { session.pending.getValue(it).response.await() } }
                var replies = 0
                var changed = false
                for (id in batch) {
                    val pending = session.pending.remove(id) ?: continue
                    if (!pending.response.isCompleted) {
                        if (pending.invalid) invalid.add(id)
                        continue
                    }
                    val record = pending.response.await()
                    invalid.remove(id)
                    val previous = records[id]
                    if (record.entry.channel == null) records.remove(id) else records[id] = record
                    if (previous != records[id]) changed = true
                    missing.remove(id)
                    replies++
                }
                state = state.copy(
                    phase = MemoryStatus.Phase.READING,
                    checked = if (pass == 1) state.checked + batch.size else total,
                    confirmed = total - missing.size,
                    invalidReplies = invalid.size,
                )
                // A full IC-705 sweep may span minutes. Publish confirmed channels
                // immediately and periodically save progress without marking the scan complete.
                val incremental = layout == MemoryLayout.IC705
                publish(session, state, if (incremental && changed) presets() else null)
                if (incremental && changed) dirty = true
                if (dirty && (lastSave == 0 || state.checked - lastSave >= 100)) {
                    currentCoroutineContext().ensureActive()
                    archive.save(source, serialize(last))
                    dirty = false
                    lastSave = state.checked
                }
                silent = if (replies == 0) silent + 1 else 0
                interval = when {
                    !network || layout == MemoryLayout.IC705 -> if (replies == batch.size) fastInterval else spacingMs
                    replies < batch.size -> spacingMs * 2
                    else -> maxOf(spacingMs, interval - spacingMs / 10)
                }
                if (silent >= 3) break@passes
            }
        }

        // Silence, bad frames and cancellation never stand for a blank slot.
        val complete = missing.isEmpty()
        val timestamp = if (complete && request.range == MemoryRange.ALL) System.currentTimeMillis() else last
        val serialized = serialize(timestamp)
        currentCoroutineContext().ensureActive()
        if (state.confirmed > 0 && stored != serialized) archive.save(source, serialized)
        publish(session, state.copy(
            phase = if (complete) MemoryStatus.Phase.COMPLETE else MemoryStatus.Phase.PARTIAL,
            lastComplete = timestamp,
        ), presets())
    }
}
