package uk.hamdigital.icom;

import java.io.IOException;
import java.net.DatagramPacket;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class IcomReceiveLockTest {
    @Test public void audioCallbackDoesNotHoldTheMonitorNeededForDisconnect() {
        IcomAudioUdp udp = new IcomAudioUdp();
        AtomicInteger received = new AtomicInteger();
        udp.setOnStreamEvents(new IcomUdpBase.OnStreamEvents() {
            @Override public void OnReceivedAudioData(int sequence, byte[] samples) {
                assertFalse(Thread.holdsLock(udp));
                received.incrementAndGet();
            }
            @Override public void OnReceivedIAmHere(byte[] data) {}
            @Override public void OnReceivedCivData(byte[] data) {}
            @Override public void OnUdpSendIOException(IcomUdpBase.IcomUdpStyle style, IOException e) {}
            @Override public void OnLoginResponse(boolean ok, int error) {}
        });
        byte[] packet = new byte[IComPacketTypes.AUDIO_HEAD_SIZE + 257];
        packet[0x16] = packet[0x17] = 1;
        udp.onDataReceived(new DatagramPacket(packet, packet.length), packet);
        assertEquals(1, received.get());
    }
}
