package uk.hamdigital.rig

import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import uk.hamdigital.core.RigModels

class NetworkVoiceInputTest {
    // Only the active source and its modulation level reply. Writes never act as acknowledgements.
    private class Radio(val port: VoicePort, val dataMode: Boolean = false, val original: Int = 1) {
        val read = listOf(0x1A, 5, 1, if (dataMode) port.data else port.normal)
        val readLevel = listOf(0x1A, 5, 1, port.level)
        val select = read + port.network
        val restore = read + original
        val sent = mutableListOf<List<Int>>()
        val writes get() = sent.filter { it.size != 4 }
        var source: Int? = original
        var level: List<Int>? = listOf(1, 0x28)
        var afterSelect: Int? = port.network
        var onSend: (List<Int>) -> Unit = {}
        val input = NetworkVoiceInput(port, ::send)

        private fun send(frame: IntArray) {
            val command = frame.toList()
            sent.add(command)
            when (command) {
                read -> source?.let { input.accept(read.drop(1) + it) }
                readLevel -> level?.let { input.accept(readLevel.drop(1) + it) }
                select -> source = afterSelect
                restore -> source = original
            }
            onSend(command)
        }

        fun prepare(token: Long = 1L): String? {
            assertTrue(input.begin(token, dataMode))
            return input.prepare(token, waitMs = 2)
        }
    }

    @Test fun routingRequiresAnIdentifiedDirectConnectionToASupportedRadio() {
        assertEquals(VoicePort.LAN, VoicePort.direct(RigModels.IC9700, true, false))
        assertEquals(VoicePort.WLAN, VoicePort.direct(RigModels.IC705, true, false))
        for (model in listOf(RigModels.IC705, RigModels.IC9700)) {
            assertNull(VoicePort.direct(model, identified = false, gateway = false))
            assertNull(VoicePort.direct(model, identified = true, gateway = true))
        }
        assertNull(VoicePort.direct(RigModels.IC7300, true, false))
        assertNull(VoicePort.direct(RigModels.IC7610, true, false))
        assertEquals("USB", VoicePort.LAN.sourceName(3))
        assertEquals("WLAN", VoicePort.WLAN.sourceName(3))
        assertEquals("LAN", VoicePort.LAN.sourceName(5))
    }

    @Test fun pollingReadsOnlyTheThreeModelSpecificRegisters() {
        for ((port, keys) in listOf(
            VoicePort.WLAN to listOf(0x18, 0x19, 0x17),
            VoicePort.LAN to listOf(0x15, 0x16, 0x14),
        )) {
            val frames = mutableListOf<List<Int>>()
            val input = NetworkVoiceInput(port) { frames.add(it.toList()) }
            input.poll()
            assertEquals(keys.map { listOf(0x1A, 0x05, 0x01, it) }, frames)
            input.accept(listOf(5, 1, keys[0], 0))
            input.accept(listOf(5, 1, keys[1], port.network))
            input.accept(listOf(5, 1, keys[2], 2, 0x55))
            assertEquals(VoiceInputStatus(port, normal = 0, data = port.network, level = 255), input.status)
            input.close()
            input.poll()
            assertEquals(3, frames.size)
        }
    }

    @Test fun malformedEchoedOrUnrelatedRepliesCannotReplaceValidState() {
        for (port in VoicePort.entries) {
            val input = NetworkVoiceInput(port) { error("Unexpected write") }
            input.accept(listOf(5, 1, port.normal, 1))
            for ((value, expected) in listOf(0x00 to 0, 0x09 to 9, 0x10 to 10, 0x99 to 99)) {
                input.accept(listOf(5, 1, port.level, 0, value))
                assertEquals(expected, input.status.level)
            }
            input.accept(listOf(5, 1, port.level, 1, 0x28))
            val before = VoiceInputStatus(port, normal = 1, level = 128)
            assertEquals(before, input.status)
            val other = if (port == VoicePort.LAN) VoicePort.WLAN else VoicePort.LAN
            for (reply in listOf(
                emptyList(), listOf(5), listOf(5, 1), listOf(5, 1, port.normal),
                listOf(0, 1, port.normal, 0), listOf(5, 0, port.normal, 0),
                listOf(5, 1, other.normal, 0), listOf(5, 1, other.level, 0, 0),
                listOf(5, 1, port.data, -1), listOf(5, 1, port.normal, port.network + 1),
                listOf(5, 1, port.normal, 0, 0), listOf(5, 1, port.level, 0),
                listOf(5, 1, port.level, 0, 0, 0), listOf(5, 1, port.level, 0, 0x1A),
                listOf(5, 1, port.level, 0, 0xA0), listOf(5, 1, port.level, 3, 0),
                listOf(5, 1, port.level, 2, 0x56),
            )) {
                input.accept(reply)
                assertEquals(reply.toString(), before, input.status)
            }
        }
    }

    @Test fun staleStatusAndTheOtherModeCannotAuthorizeAChange() {
        for (missingSource in listOf(false, true)) {
            val radio = Radio(VoicePort.WLAN)
            val input = radio.input
            input.poll()
            assertEquals(128, input.status.level)
            if (missingSource) radio.source = null else radio.level = null
            assertTrue(input.begin(1, dataMode = false))
            input.accept(listOf(5, 1, radio.port.data, radio.port.network))
            assertNotNull(input.prepare(1, waitMs = 2))
            assertFalse(input.ready(1, false))
            input.release()
            assertTrue(radio.writes.isEmpty())
        }
    }

    @Test fun repliesReceivedBeforeTheWorkerQueriesCannotAuthorizeAudio() {
        val radio = Radio(VoicePort.LAN)
        radio.source = null
        radio.level = null
        assertTrue(radio.input.begin(1, false))
        radio.input.accept(radio.read.drop(1) + radio.port.network)
        radio.input.accept(radio.readLevel.drop(1) + listOf(1, 0x28))
        assertNotNull(radio.input.prepare(1, waitMs = 2))
        assertFalse(radio.input.ready(1, false))
        assertTrue(radio.writes.isEmpty())
    }

    @Test fun restorationRetriesOnlyReadsAndRequiresTheOriginalValue() {
        val radio = Radio(VoicePort.LAN)
        assertNull(radio.prepare())
        radio.onSend = { if (it == radio.restore) radio.source = null }
        radio.input.release(1)
        assertEquals(radio.original, radio.input.status.restoreValue)
        val before = radio.sent.size
        radio.source = radio.port.network
        repeat(5) { radio.input.checkRestore() }
        assertEquals(List(3) { radio.read }, radio.sent.drop(before))
        assertEquals(radio.port.normal, radio.input.status.restoreKey)
        radio.input.accept(radio.read.drop(1) + radio.original)
        assertEquals(-1, radio.input.status.restoreKey)
    }

    @Test fun rapidSecondPressPreservesThePreviousSourceWhenRestorationWasLost() {
        val radio = Radio(VoicePort.WLAN, dataMode = true)
        assertNull(radio.prepare())
        radio.onSend = { if (it == radio.restore) radio.source = radio.port.network }
        radio.input.release(1)
        radio.onSend = {}
        assertNull(radio.prepare(2))
        assertTrue(radio.input.ready(2, true))
        radio.input.release(2)
        assertEquals(radio.original, radio.source)
        assertEquals(-1, radio.input.status.restoreValue)
    }

    @Test fun zeroModulationLevelDoesNotChangeTheSourceOrStartAudio() {
        for (port in VoicePort.entries) {
            val radio = Radio(port)
            radio.level = listOf(0, 0)
            assertNotNull(radio.prepare())
            assertFalse(radio.input.ready(1, false))
            radio.input.release()
            assertEquals(listOf(radio.read, radio.readLevel), radio.sent)
        }
    }

    @Test fun anExistingNetworkSelectionNeedsNoWriteOrRestore() {
        for (port in VoicePort.entries) {
            val radio = Radio(port, original = port.network)
            assertNull(radio.prepare())
            assertTrue(radio.input.ready(1, false))
            radio.input.accept(listOf(5, 1, port.level, 0, 0))
            assertFalse(radio.input.ready(1, false))
            radio.input.release()
            assertEquals(listOf(radio.read, radio.readLevel), radio.sent)
        }
    }

    @Test fun eachModeChangesOnlyItsOwnSourceAndRestoresTheExactPreviousSelection() {
        for (port in VoicePort.entries) for (dataMode in listOf(false, true)) {
            val radio = Radio(port, dataMode, original = port.network - 1)
            val input = radio.input
            assertNull(radio.prepare())
            assertTrue(input.ready(1, dataMode))
            assertFalse(input.ready(1, !dataMode))
            assertFalse(input.ready(2, dataMode))
            assertFalse(input.begin(2, !dataMode))
            input.poll()
            assertEquals(listOf(radio.read, radio.readLevel, radio.select, radio.read), radio.sent)
            input.release(1)
            input.release(1)
            assertFalse(input.ready(1, dataMode))
            assertEquals(listOf(radio.select, radio.restore, radio.restore), radio.writes)
            assertEquals(radio.read, radio.sent.last())
            assertEquals(radio.original, input.status.source(dataMode))
            assertEquals(-1, input.status.source(!dataMode))
        }
    }

    @Test fun missingConfirmationFailsAndRestoresEvenWhenTheWriteMayHaveSucceeded() {
        val radio = Radio(VoicePort.LAN, dataMode = true, original = 3)
        radio.afterSelect = null
        assertNotNull(radio.prepare())
        assertFalse(radio.input.ready(1, true))
        assertEquals(listOf(radio.select, radio.select), radio.writes)
        radio.input.release(1)
        assertEquals(listOf(radio.select, radio.select, radio.restore, radio.restore), radio.writes)
        assertEquals(3, radio.input.status.data)
    }

    @Test fun aDifferentSourceDuringConfirmationPreventsRetryAndRestoration() {
        val radio = Radio(VoicePort.WLAN)
        radio.afterSelect = 2
        assertNotNull(radio.prepare())
        assertFalse(radio.input.ready(1, false))
        radio.input.release(1)
        assertEquals(2, radio.input.status.normal)
        assertEquals(listOf(radio.select), radio.writes)
    }

    @Test fun anExternalSelectionAfterConfirmationIsPreservedOnRelease() {
        val radio = Radio(VoicePort.LAN)
        assertNull(radio.prepare())
        radio.input.accept(listOf(5, 1, radio.port.normal, 3))
        assertFalse(radio.input.ready(1, false))
        radio.input.release(1)
        assertEquals(3, radio.input.status.normal)
        assertEquals(listOf(radio.select), radio.writes)
    }

    @Test fun staleTokensCannotReleaseANewRequestAndClosingEndsTheConnection() {
        val radio = Radio(VoicePort.WLAN)
        val input = radio.input
        assertNull(radio.prepare(1))
        input.release(1)
        assertNull(radio.prepare(2))
        val before = radio.sent.toList()
        assertNotNull(input.prepare(1, waitMs = 2))
        input.release(1)
        assertEquals(before, radio.sent)
        assertTrue(input.ready(2, false))
        input.close()
        assertEquals(listOf(radio.restore, radio.restore, radio.read), radio.sent.drop(before.size))
        val last = input.status
        input.accept(listOf(5, 1, radio.port.normal, 0))
        input.poll()
        input.close()
        assertFalse(input.begin(3, false))
        assertFalse(input.ready(2, false))
        assertEquals(last, input.status)
        assertEquals(before.size + 3, radio.sent.size)
    }

    @Test fun cancellationWakesBothPendingReadsAndPendingConfirmation() {
        for (awaitingSelection in listOf(false, true)) {
            val radio = Radio(VoicePort.WLAN)
            val waiting = CountDownLatch(1)
            if (awaitingSelection) radio.afterSelect = null else radio.level = null
            val awaitedCommand = if (awaitingSelection) radio.select else radio.readLevel
            radio.onSend = { if (it == awaitedCommand) waiting.countDown() }
            val input = radio.input
            assertTrue(input.begin(1, false))
            val worker = FutureTask<String?> { input.prepare(1, waitMs = 2_000) }
            val thread = Thread(worker)
            thread.start()
            try {
                assertTrue(waiting.await(1, TimeUnit.SECONDS))
                input.release(1)
                assertNotNull(worker.get(1, TimeUnit.SECONDS))
                assertFalse(input.ready(1, false))
                val expected = if (awaitingSelection) listOf(radio.select, radio.restore, radio.restore) else emptyList()
                assertEquals(expected, radio.writes)
            } finally {
                input.close()
                thread.interrupt()
                thread.join(500)
            }
        }
    }
}
