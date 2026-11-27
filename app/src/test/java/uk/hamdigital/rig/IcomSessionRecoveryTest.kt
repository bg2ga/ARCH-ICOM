package uk.hamdigital.rig

import org.junit.Assert.assertEquals
import org.junit.Test
import uk.hamdigital.icom.IComPacketTypes

class IcomSessionRecoveryTest {
    @Test fun staleSessionDisconnectCarriesOriginalIcomSessionIds() {
        val localId = 0x11223344
        val remoteId = 0x55667788
        val packet = IcomSessionRecovery.disconnectPacket(localId, remoteId)
        assertEquals(IComPacketTypes.CONTROL_SIZE, packet.size)
        assertEquals(IComPacketTypes.CMD_DISCONNECT, IComPacketTypes.ControlPacket.getType(packet))
        assertEquals(localId, IComPacketTypes.ControlPacket.getSentId(packet))
        assertEquals(remoteId, IComPacketTypes.ControlPacket.getRcvdId(packet))
    }

    @Test fun checkpointExpiryUsesMostRecentHealthyContact() {
        val now = 10_000_000L
        assertEquals(true, IcomSessionRecovery.checkpointFresh(now - 14 * 60_000L, now))
        assertEquals(false, IcomSessionRecovery.checkpointFresh(now - 16 * 60_000L, now))
        assertEquals(true, IcomSessionRecovery.checkpointFresh(now - 50 * 60_000L, now, maxAgeMs = 60 * 60_000L))
    }

    @Test fun staleSessionTokenDeleteUsesIcomDeleteRequest() {
        val packet = IcomSessionRecovery.tokenDeletePacket(
            localId = 0x11223344,
            remoteId = 0x55667788,
            localToken = 0x1234,
            rigToken = 0x10203040,
            trackedSeq = 0x2345,
            innerSeq = 0x3456,
        )
        assertEquals(IComPacketTypes.TOKEN_TYPE_DELETE, IComPacketTypes.TokenPacket.getRequestType(packet))
        assertEquals(0x2345, IComPacketTypes.ControlPacket.getSeq(packet).toInt())
        assertEquals(0x3456, ((packet[0x16].toInt() and 0xFF) shl 8 or (packet[0x17].toInt() and 0xFF)))
    }
    @Test fun staleCivStreamCloseCarriesOriginalStreamIdsAndSeq() {
        val stream = IcomStreamCheckpoint(
            localId = 0x11223344,
            remoteId = 0x55667788,
            localPort = 50002,
            remotePort = 50002,
            trackedSeq = 0x2345,
            innerSeq = 0x3456,
        )
        val packet = IcomSessionRecovery.civClosePacket(stream)
        assertEquals(0x11223344, IComPacketTypes.ControlPacket.getSentId(packet))
        assertEquals(0x55667788, IComPacketTypes.ControlPacket.getRcvdId(packet))
        assertEquals(0x2345, IComPacketTypes.ControlPacket.getSeq(packet).toInt())
        assertEquals(0x3456, ((packet[0x13].toInt() and 0xFF) shl 8 or (packet[0x14].toInt() and 0xFF)))
        assertEquals(0x00, packet[0x15].toInt())
    }
    @Test fun staleCivPttOffPacketContainsIcomUnkeyFrame() {
        val stream = IcomStreamCheckpoint(
            localId = 0x11223344,
            remoteId = 0x55667788,
            localPort = 50002,
            remotePort = 50002,
            trackedSeq = 0x2345,
            innerSeq = 0x3456,
            civAddress = 0xA4,
        )
        val packet = IcomSessionRecovery.civPttOffPacket(stream)
        assertEquals(0x11223344, IComPacketTypes.ControlPacket.getSentId(packet))
        assertEquals(0x55667788, IComPacketTypes.ControlPacket.getRcvdId(packet))
        assertEquals(0x2345, IComPacketTypes.ControlPacket.getSeq(packet).toInt())
        val civ = packet.copyOfRange(0x15, packet.size)
        assertEquals(listOf(0xFE, 0xFE, 0xA4, 0xE0, 0x1C, 0x00, 0x00, 0xFD), civ.map { it.toInt() and 0xFF })
    }
}
