package uk.hamdigital.rig

import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.hamdigital.rig.MemoryStatus.Phase

class Ic9700MemorySyncTest {
    private class Archive : MemoryArchive {
        val data = mutableMapOf<String, String>()
        var writes = 0
        var unavailable = false
        override suspend fun load(source: String) = data[source].orEmpty()
        override suspend fun save(source: String, records: String) {
            if (unavailable) throw IOException()
            writes++
            data[source] = records
        }
    }

    private val disk = Archive()

    @Test fun ordinaryMemoryReadsRequireConfirmedNormalAndIdleOperation() {
        val idle = RigState(link = RigState.Link.CONNECTED, mode = "FM", freqHz = 438_710_000L, satelliteMode = 0)
        assertTrue(idle.canReadMemories())
        for (blocked in listOf(
            idle.copy(link = RigState.Link.NONE), idle.copy(mode = ""), idle.copy(freqHz = 0L),
            idle.copy(tx = true), idle.copy(txRequested = true), idle.copy(vfoSwitching = true),
            idle.copy(satelliteMode = -1), idle.copy(satelliteMode = 1),
        )) assertFalse(blocked.canReadMemories())
    }

    private fun id(command: IntArray): Int {
        assertEquals(5, command.size)
        assertEquals(listOf(0x1A, 0, command[2], 0), command.take(4))
        val number = (command[4] shr 4) * 10 + (command[4] and 15)
        assertTrue(command[2] in 1..3 && number in 1..99)
        return command[2] * 100 + number
    }

    private fun reply(command: IntArray, name: String? = null): List<Int> {
        val header = command.drop(1)
        if (name == null) return header + 255
        val hz = listOf(0L, 145_500_000L, 438_710_000L, 1_295_000_000L)[command[2]]
        val block = Ic705Codec.frequencyBcd(hz).toList() + listOf(5, 2) + List(40) { 0 }
        val bytes = name.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 16)
        return header + 0 + block + block + bytes.copyOf(16).map { it.toInt() and 0xFF }
    }

    private fun CoroutineScope.reader(intervalMs: Long = 60_000) =
        RadioMemorySync(this, spacingMs = 0, timeoutMs = 10, intervalMs = intervalMs)

    private suspend fun RadioMemorySync.result() = withTimeout(4_000) {
        status.first { !it.busy && it.phase != Phase.DISCONNECTED }
    }

    @Test fun aReceiveGapPausesAnActiveBatchAndResumesWithoutRestartingIt() = runBlocking {
        val sync = reader()
        val sent = mutableListOf<Int>()
        var audio = 10_000L
        try {
            sync.open("radio", disk, { memoryLinkReady(10_000, audio, 10_000) }, network = true) { command ->
                sent.add(id(command))
                sync.accept(reply(command))
                if (sent.size == 7) audio = 8_000L
            }
            withTimeout(2_000) {
                sync.status.first { it.phase == Phase.WAITING && it.checked == 5 }
            }
            assertEquals(7, sent.size)
            assertEquals(0, disk.writes)
            audio = 10_000L
            assertEquals(Phase.COMPLETE, sync.result().phase)
            assertEquals(297, sent.size)
            assertEquals(297, sent.distinct().size)
        } finally {
            sync.close()
        }
    }

    @Test fun readsAllBandsOutOfOrderAndAppliesRemoteEditsWithoutDuplicatingPresets() = runBlocking {
        val sync = reader()
        val names = mutableMapOf(101 to "A", 201 to "A", 202 to "A", 399 to "B|C")
        val requests = mutableListOf<Int>()
        val group = mutableListOf<List<Int>>()
        try {
            sync.open("radio", disk, { true }) { command ->
                val id = id(command)
                requests.add(id)
                group.add(reply(command, names[id]))
                if (group.size == 5 || id == 399) {
                    group.reversed().forEach { sync.accept(it) }
                    sync.accept(reply(command)) // A duplicate must not overwrite the first reply.
                    group.clear()
                }
            }
            repeat(3) { sync.refresh() }
            assertEquals(Phase.COMPLETE, sync.result().phase)
            assertEquals(297, requests.size)
            assertEquals(297, requests.distinct().size)
            assertEquals(1, disk.writes)
            assertEquals(listOf("144 M01", "430 M01", "430 M02", "1200 M99"),
                sync.channels.value.map { it.memory!!.label })
            assertEquals(4, sync.channels.value.distinct().size)
            assertEquals(2, sync.channels.value.first().memory!!.filter)
            names.remove(201)
            names[101] = "Updated"
            names[102] = "Added"
            sync.refresh()
            assertEquals(Phase.COMPLETE, sync.result().phase)
            assertEquals(listOf("Updated", "Added", "A", "B|C"), sync.channels.value.map { it.name })
            assertEquals(2, disk.writes)
        } finally {
            sync.close()
        }
    }

    @Test fun cacheSurvivesReconnectLossMalformedRepliesAndAnExplicitDeletion() = runBlocking {
        val sync = reader()
        try {
            sync.open("A", disk, { true }) { sync.accept(reply(it, if (id(it) in 201..203) "频道📻" else null)) }
            val first = sync.result()
            sync.close()
            assertTrue(sync.channels.value.isEmpty())
            val calls = mutableListOf<Int>()
            sync.open("A", disk, { true }) { command ->
                calls.add(id(command))
                when (id(command)) {
                    201 -> sync.accept(reply(command, "Broken").dropLast(1))
                    202 -> sync.accept(reply(command))
                    203 -> sync.accept(reply(command, "New"))
                    else -> sync.accept(reply(command))
                }
            }
            val partial = sync.result()
            assertEquals(296, partial.confirmed)
            assertEquals(first.lastComplete, partial.lastComplete)
            assertEquals(Phase.PARTIAL, partial.phase)
            assertEquals(2, calls.count { it == 201 })
            assertEquals(298, calls.size)
            assertEquals(listOf("频道📻", "New"), sync.channels.value.map { it.name })
            sync.open("A", disk, { true }) { sync.accept(listOf(0, 2, 0, 1, 255)) }
            assertEquals(0, sync.result().confirmed)
            assertEquals(listOf("频道📻", "New"), sync.channels.value.map { it.name })
            assertEquals(2, disk.writes)
            sync.open("B", disk, { true }) { sync.accept(reply(it)) }
            assertEquals(Phase.COMPLETE, sync.result().phase)
            assertTrue(sync.channels.value.isEmpty())
            assertEquals(setOf("A", "B"), disk.data.keys)
        } finally {
            sync.close()
        }
    }

    @Test fun pausedOrCancelledSessionNeverWritesAndDoesNotPollAnotherRadio() = runBlocking {
        val sync = reader()
        var sent = 0
        try {
            sync.open("A", disk, { true }) {
                sent++
                sync.accept(reply(it, "Old"))
                if (sent == 3) sync.close()
            }
            withTimeout(2_000) { sync.status.first { it.phase == Phase.DISCONNECTED } }
            assertEquals(3, sent)
            assertEquals(0, disk.writes)
            sync.open("A", disk, { false }) { error("Paused") }
            kotlinx.coroutines.yield()
            assertEquals(Phase.WAITING, sync.status.value.phase)
            sync.open("B", disk, { true }) { sync.accept(reply(it, if (id(it) == 302) "Only B" else null)) }
            assertEquals(Phase.COMPLETE, sync.result().phase)
            assertEquals("Only B", sync.channels.value.single().name)
            assertEquals(setOf("B"), disk.data.keys)
        } finally {
            sync.close()
        }
    }

    @Test fun periodicRefreshAndStorageFailurePreserveTheLastSavedCopy() = runBlocking {
        val sync = reader(intervalMs = 40)
        var name = "Cached"
        try {
            sync.open("A", disk, { true }) { sync.accept(reply(it, if (id(it) == 201) name else null)) }
            assertEquals(Phase.COMPLETE, sync.result().phase)
            sync.refreshIfStale()
            assertFalse(sync.status.value.busy)
            name = "Updated"
            withTimeout(3_000) { sync.channels.first { it.singleOrNull()?.name == name } }
            disk.unavailable = true
            name = "Pending"
            sync.refresh()
            assertEquals(Phase.ERROR, sync.result().phase)
            assertEquals("Updated", sync.channels.value.single().name)
            disk.unavailable = false
            sync.refresh()
            assertEquals(Phase.COMPLETE, sync.result().phase)
            assertEquals(name, sync.channels.value.single().name)
        } finally {
            sync.close()
        }
    }

    @Test fun radioIdentityFollowsTheMacAndRejectsPlaceholderAddresses() {
        val a = byteArrayOf(12, 1, 2, 3, 4, 5)
        assertEquals(memorySource(a, "first"), memorySource(a, "second"))
        assertNotEquals(memorySource(a, "first"), memorySource(a.reversedArray(), "first"))
        for (invalid in listOf(null, ByteArray(6), ByteArray(6) { -1 }, ByteArray(1))) {
            assertEquals(memorySource(null, "radio"), memorySource(invalid, "radio"))
            assertNotEquals(memorySource(invalid, "radio"), memorySource(invalid, "other"))
        }
    }
}
