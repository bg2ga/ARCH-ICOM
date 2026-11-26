package uk.hamdigital.icom

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IcomGatewayCompatibilityTest {
    private fun tokenResponse(requestType: Int, reply: Int, response: Int): ByteArray =
        ByteArray(0x40).also {
            it[0x14] = reply.toByte()
            it[0x15] = requestType.toByte()
            it[0x30] = response.toByte()
            it[0x31] = (response ushr 8).toByte()
            it[0x32] = (response ushr 16).toByte()
            it[0x33] = (response ushr 24).toByte()
        }

    @Test fun acceptsNativeAndGatewayTransportResponses() {
        assertTrue(IComPacketTypes.TokenPacket.shouldOpenTransport(tokenResponse(0x05, 0x02, -1)))
        assertTrue(IComPacketTypes.TokenPacket.shouldOpenTransport(tokenResponse(0x02, 0x02, -1)))
        assertFalse(IComPacketTypes.TokenPacket.shouldOpenTransport(tokenResponse(0x05, 0x02, 0)))
        assertFalse(IComPacketTypes.TokenPacket.shouldOpenTransport(tokenResponse(0x02, 0x01, -1)))
        assertFalse(IComPacketTypes.TokenPacket.shouldOpenTransport(ByteArray(8)))
    }
}
