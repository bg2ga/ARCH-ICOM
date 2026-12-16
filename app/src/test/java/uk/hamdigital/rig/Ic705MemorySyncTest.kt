package uk.hamdigital.rig

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.hamdigital.core.RigModels
import uk.hamdigital.rig.MemoryStatus.Phase
import uk.hamdigital.ui.availableOn

class Ic705MemorySyncTest {
    private class Archive : MemoryArchive {
        val data = mutableMapOf<String, String>()
        override suspend fun load(source: String) = data[source].orEmpty()
        override suspend fun save(source: String, records: String) {
            data[source] = records
        }
    }

    private suspend fun RadioMemorySync.result() = withTimeout(5_000) {
        status.first { !it.busy && it.phase != Phase.DISCONNECTED }
    }

    private suspend fun RadioMemorySync.startFullScan() {
        val initial = result()
        assertEquals(MemoryRange.KNOWN, initial.range)
        assertEquals(Phase.COMPLETE, initial.phase)
        refreshAll()
    }

    // Use the zero-based group and channel numbers shown on the radio.
    private fun address(command: IntArray): Int {
        assertEquals(6, command.size)
        assertEquals(listOf(0x1A, 0, 0), command.take(3))
        assertEquals(0, command[4])
        fun decimal(byte: Int): Int {
            assertTrue(byte in 0..0x99 && (byte and 15) <= 9)
            return (byte shr 4) * 10 + (byte and 15)
        }
        return decimal(command[3]) * 100 + decimal(command[5])
    }

    private fun reply(command: IntArray, name: String? = null): List<Int> {
        val header = command.drop(1)
        if (name == null) return header + 0xFF
        val block = Ic705Codec.frequencyBcd(145_500_000L).toList() + listOf(5, 2) + List(40) { 0 }
        val bytes = name.toByteArray(Charsets.UTF_8)
        require(bytes.size <= 16)
        return header + 0 + block + block + bytes.copyOf(16).map { it.toInt() and 255 }
    }

    private fun cached(vararg channels: Pair<Int, String>) = Archive().apply {
        data["ic705.radio"] = buildString {
            append(123L)
            for ((id, name) in channels) {
                val request = Ic705MemoryCodec.request(id / 100 + 1, id % 100 + 1)
                append('\n').append(reply(request, name).joinToString("") { it.toString(16).padStart(2, '0') })
            }
        }
    }

    @Test fun onlyTheIc9700RequiresSatelliteModeConfirmation() {
        val idle = RigState(link = RigState.Link.CONNECTED, freqHz = 145_500_000L, mode = "FM")
        assertTrue(idle.canReadMemories(RigModels.IC705))
        assertFalse(idle.canReadMemories(RigModels.IC9700))
        assertFalse(idle.copy(satelliteMode = 0).canReadMemories(RigModels.IC7300))
        for (blocked in listOf(
            idle.copy(link = RigState.Link.NONE), idle.copy(freqHz = 0), idle.copy(mode = ""),
            idle.copy(tx = true), idle.copy(txRequested = true), idle.copy(vfoSwitching = true),
        )) assertFalse(blocked.canReadMemories(RigModels.IC705))
    }

    @Test fun emptyCacheCompletesWithoutAddressingAnySlots() = runBlocking {
        val sync = RadioMemorySync(this, spacingMs = 0, timeoutMs = 10)
        val reads = mutableListOf<Int>()
        try {
            sync.open("radio", Archive(), { true }, MemoryLayout.IC705) { reads.add(address(it)) }
            val initial = sync.result()
            assertEquals(Phase.COMPLETE, initial.phase)
            assertEquals(MemoryRange.KNOWN, initial.range)
            assertEquals(0, initial.total)
            assertEquals(0, initial.checked)
            assertEquals(0, initial.confirmed)
            assertEquals(0L, initial.lastComplete)
            sync.prioritizeGroup(0)
            sync.prioritizeGroup(101)
            sync.refresh()
            assertEquals(initial, sync.result())
            assertTrue(reads.isEmpty())
        } finally {
            sync.close()
        }
    }

    @Test fun reconnectAndRefreshOnlyRevisitKnownSlotsWithoutPeriodicScanning() = runBlocking {
        val sync = RadioMemorySync(this, spacingMs = 0, timeoutMs = 10, intervalMs = 15)
        val disk = cached(0 to "Old", 9_999 to "Last")
        val reads = mutableListOf<Int>()
        val names = mutableMapOf(0 to "Updated", 55 to "Unknown", 9_999 to "Last")
        fun open() {
            sync.open("radio", disk, { true }, MemoryLayout.IC705) { command ->
                val id = address(command)
                reads.add(id)
                sync.accept(reply(command, names[id]))
            }
        }
        try {
            open()
            val initial = sync.result()
            assertEquals(MemoryRange.KNOWN, initial.range)
            assertEquals(2, initial.total)
            assertEquals(2, initial.confirmed)
            assertEquals(123L, initial.lastComplete)
            assertEquals(listOf("Updated", "Last"), sync.channels.value.map { it.name })
            sync.refreshIfStale()
            delay(75)
            assertEquals(listOf(0, 9_999), reads)
            reads.clear()
            names.remove(0)
            sync.refresh()
            assertEquals(2, sync.result().confirmed)
            assertEquals(listOf(0, 9_999), reads)
            assertEquals("Last", sync.channels.value.single().name)
            reads.clear()
            sync.close()
            open()
            val reconnected = sync.result()
            assertEquals(123L, reconnected.lastComplete)
            assertEquals(1, reconnected.total)
            assertEquals(listOf(9_999), reads)
        } finally {
            sync.close()
        }
    }

    @Test fun groupReadDiscoversNewSlotsWithoutRemovingOtherGroups() = runBlocking {
        val sync = RadioMemorySync(this, spacingMs = 0, timeoutMs = 10)
        val disk = cached(3 to "Outside", 4_205 to "Removed")
        val reads = mutableListOf<Int>()
        val names = mutableMapOf(3 to "Outside", 4_205 to "Removed", 4_299 to "Added")
        try {
            sync.open("radio", disk, { true }, MemoryLayout.IC705) { command ->
                val id = address(command)
                reads.add(id)
                sync.accept(reply(command, names[id]))
            }
            assertEquals(2, sync.result().confirmed)
            reads.clear()
            names.remove(4_205)
            sync.prioritizeGroup(43)
            val result = sync.result()
            assertEquals(Phase.COMPLETE, result.phase)
            assertEquals(MemoryRange.GROUP, result.range)
            assertEquals(43, result.group)
            assertEquals(100, result.total)
            assertEquals(100, result.confirmed)
            assertEquals(123L, result.lastComplete)
            assertEquals((4_200..4_299).toList(), reads.sorted())
            assertEquals(listOf("Outside", "Added"), sync.channels.value.map { it.name })
            reads.clear()
            sync.refresh()
            assertEquals(MemoryRange.KNOWN, sync.result().range)
            assertEquals(listOf(3, 4_299), reads)
        } finally {
            sync.close()
        }
    }

    @Test fun selectingAGroupDuringKnownReadsQueuesTheRequestedGroup() = runBlocking {
        val sync = RadioMemorySync(this, spacingMs = 0, timeoutMs = 10)
        val reads = mutableListOf<Int>()
        try {
            sync.open("radio", cached(2 to "Known"), { true }, MemoryLayout.IC705) { command ->
                val id = address(command)
                reads.add(id)
                if (id == 2) sync.prioritizeGroup(100)
                sync.accept(reply(command, when (id) { 2 -> "Known"; 9_999 -> "New"; else -> null }))
            }
            val result = withTimeout(2_000) {
                sync.status.first { it.range == MemoryRange.GROUP && !it.busy }
            }
            assertEquals(Phase.COMPLETE, result.phase)
            assertEquals(100, result.group)
            assertEquals(100, result.confirmed)
            assertEquals(listOf(2) + (9_900..9_999), reads)
            assertEquals(listOf("Known", "New"), sync.channels.value.map { it.name })
        } finally {
            sync.close()
        }
    }

    @Test fun aPreferredGroupIsReadNextWithoutSkippingOrRepeatingSparseSlots() = runBlocking {
        val sync = RadioMemorySync(this, spacingMs = 0, timeoutMs = 20)
        val disk = Archive()
        val reads = mutableListOf<Int>()
        val names = mapOf(0 to "频道📻", 4_205 to "Middle", 9_999 to "Last")
        try {
            sync.open("radio", disk, { true }, MemoryLayout.IC705) { command ->
                val id = address(command)
                reads.add(id)
                if (reads.size == 1) sync.prioritizeGroup(100)
                if (reads.size == 6) {
                    assertEquals(Phase.READING, sync.status.value.phase)
                    assertEquals(5, sync.status.value.confirmed)
                    assertEquals("频道📻", sync.channels.value.single().name)
                    assertEquals("0", disk.data.values.single().lineSequence().first())
                }
                sync.accept(reply(command, names[id]))
            }
            sync.startFullScan()
            val result = sync.result()
            assertEquals(Phase.COMPLETE, result.phase)
            assertEquals(MemoryRange.ALL, result.range)
            assertTrue(result.lastComplete > 0L)
            assertEquals(10_000, result.total)
            assertEquals(result.total, result.confirmed)
            assertEquals((0..4).toList(), reads.take(5))
            assertEquals((9_900..9_999).toList(), reads.drop(5).take(100))
            assertEquals((0..9_999).toList(), reads.sorted())
            val channels = sync.channels.value
            assertEquals(listOf("G00 M00", "G42 M05", "G99 M99"), channels.map { it.memory!!.label })
            assertTrue(channels.all { it.memory!!.filter == 2 && it.availableOn(RigModels.IC705) })
            assertFalse(channels.any { it.availableOn(RigModels.IC9700) })

            val saved = disk.data.values.single()
            sync.open("radio", disk, { true }, MemoryLayout.IC9700) { sync.accept(reply(it)) }
            assertEquals(297, sync.result().confirmed)
            assertTrue(sync.channels.value.isEmpty())
            assertEquals(2, disk.data.size)
            assertTrue(saved in disk.data.values)
        } finally {
            sync.close()
        }
    }

    @Test fun interruptedScanKeepsUnconfirmedSlotsAndOnlyDeletesExplicitBlanks() = runBlocking {
        val sync = RadioMemorySync(this, spacingMs = 0, timeoutMs = 20)
        val disk = Archive()
        val interrupted = CompletableDeferred<Unit>()
        try {
            sync.open("radio", disk, { true }, MemoryLayout.IC705) { command ->
                val id = address(command)
                if (id == 5) {
                    sync.close()
                    interrupted.complete(Unit)
                } else {
                    sync.accept(reply(command, if (id in 1..3) "Saved $id" else null))
                }
            }
            sync.startFullScan()
            withTimeout(2_000) { interrupted.await() }
            assertEquals(Phase.DISCONNECTED, sync.status.value.phase)
            val reads = mutableListOf<Int>()
            sync.open("radio", disk, { true }, MemoryLayout.IC705) { command ->
                val id = address(command)
                reads.add(id)
                when (id) {
                    1 -> sync.accept(reply(command, "Malformed").dropLast(1))
                    2 -> sync.accept(reply(command))
                    3 -> sync.accept(reply(command, "Updated"))
                }
            }
            val result = sync.result()
            assertEquals(listOf(1, 2, 3), reads.take(3))
            assertEquals(Phase.PARTIAL, result.phase)
            assertEquals(MemoryRange.KNOWN, result.range)
            assertEquals(3, result.total)
            assertEquals(2, result.confirmed)
            assertEquals(0L, result.lastComplete)
            assertEquals(listOf("Saved 1", "Updated"), sync.channels.value.map { it.name })
            sync.open("radio", disk, { true }, MemoryLayout.IC705) {}
            assertEquals(0, sync.result().confirmed)
            assertEquals(listOf("G00 M01", "G00 M03"), sync.channels.value.map { it.memory!!.label })
        } finally {
            sync.close()
        }
    }

    @Test fun aSmallRemainderIsRetriedOneSlotAtATimeUntilConfirmed() = runBlocking {
        val sync = RadioMemorySync(this, spacingMs = 0, timeoutMs = 30)
        val reads = IntArray(10_000)
        val dropped = (0 until 17).map { it * 500 + 5 }
        var outstanding = false
        try {
            sync.open("radio", Archive(), { true }, MemoryLayout.IC705, network = true) { command ->
                val id = address(command)
                val attempt = ++reads[id]
                assertFalse(outstanding)
                when {
                    id !in dropped -> sync.accept(reply(command))
                    attempt == 1 -> if (id == 5) sync.accept(reply(command, "Invalid").dropLast(1))
                    attempt == 2 -> {
                        if (id == 5) assertEquals(9_983, sync.status.value.confirmed)
                        if (id !in dropped.take(4)) sync.accept(reply(command))
                    }
                    else -> {
                        if (id == 5 && attempt == 3) {
                            assertEquals(9_996, sync.status.value.confirmed)
                            assertEquals(1, sync.status.value.invalidReplies)
                        }
                        if (id != 505 || attempt == 4) {
                            outstanding = true
                            launch {
                                sync.accept(reply(command, "Restored $id"))
                                outstanding = false
                            }
                        }
                    }
                }
            }
            sync.startFullScan()
            val result = sync.result()
            assertEquals(Phase.COMPLETE, result.phase)
            assertEquals(10_000, result.checked)
            assertEquals(10_000, result.confirmed)
            assertEquals(0, result.invalidReplies)
            assertEquals(10_000 + 17 + 4 + 1, reads.sum())
            assertEquals(dropped.take(4).map { "Restored $it" }, sync.channels.value.map { it.name })
        } finally {
            sync.close()
        }
    }

    @Test fun invalidAndMissingRepliesRemainDistinctAndPreserveTheLastCompleteCache() = runBlocking {
        val sync = RadioMemorySync(this, spacingMs = 0, timeoutMs = 10)
        val disk = cached(0 to "Saved")
        val saved = disk.data.getValue("ic705.radio")
        try {
            for (malformed in listOf(false, true)) {
                var attempts = 0
                sync.open("radio", disk, { true }, MemoryLayout.IC705) { command ->
                    if (sync.status.value.range == MemoryRange.KNOWN) {
                        assertEquals(0, address(command))
                        sync.accept(reply(command, "Saved"))
                    } else if (address(command) == 0) {
                        attempts++
                        sync.accept(command.drop(1)) // Echo, no reply data.
                        sync.accept(reply(Ic705MemoryCodec.request(100, 100), "Other").dropLast(1))
                        if (malformed) sync.accept(reply(command, "Damaged").dropLast(1))
                    } else sync.accept(reply(command))
                }
                sync.startFullScan()
                val result = sync.result()
                assertEquals(4, attempts)
                assertEquals(Phase.PARTIAL, result.phase)
                assertEquals(9_999, result.confirmed)
                assertEquals(if (malformed) 1 else 0, result.invalidReplies)
                assertEquals(123L, result.lastComplete)
                assertEquals("Saved", sync.channels.value.single().name)
                assertEquals(saved, disk.data["ic705.radio"])
            }
        } finally {
            sync.close()
        }
    }

    @Test fun extensiveLossAndSilentLinksDoNotTriggerProlongedRecovery() = runBlocking {
        val sync = RadioMemorySync(this, spacingMs = 0, timeoutMs = 5)
        val reads = IntArray(10_000)
        try {
            sync.open("radio", Archive(), { true }, MemoryLayout.IC705) { command ->
                val id = address(command)
                val attempt = ++reads[id]
                if (id % 100 != 5 || id >= 3_000 || (attempt == 2 && id / 100 % 5 == 0)) {
                    sync.accept(reply(command))
                }
            }
            sync.startFullScan()
            assertEquals(9_976, sync.result().confirmed)
            assertEquals(10_030, reads.sum())
            var silent = 0
            sync.open("radio", Archive(), { true }, MemoryLayout.IC705) { silent++ }
            sync.startFullScan()
            assertEquals(Phase.PARTIAL, sync.result().phase)
            assertEquals(15, silent)
        } finally {
            sync.close()
        }
    }

    @Test fun disconnectDuringIndividualRetryStopsAllRemainingRequests() = runBlocking {
        val sync = RadioMemorySync(this, spacingMs = 0, timeoutMs = 5)
        val disk = Archive()
        val cancelled = CompletableDeferred<Unit>()
        var attempts = 0
        try {
            sync.open("radio", disk, { true }, MemoryLayout.IC705) { command ->
                if (address(command) != 0) sync.accept(reply(command))
                else if (++attempts == 3) {
                    sync.close()
                    sync.accept(reply(command, "Stale"))
                    cancelled.complete(Unit)
                }
            }
            sync.startFullScan()
            withTimeout(5_000) { cancelled.await() }
            assertEquals(3, attempts)
            assertEquals(Phase.DISCONNECTED, sync.status.value.phase)
            assertTrue(sync.channels.value.isEmpty())
            assertTrue(disk.data.isEmpty())
        } finally {
            sync.close()
        }
    }
}
