package uk.hamdigital.icom;

import org.junit.Test;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public final class IcomDatagramTest {
    private static final String HOST = "192.0.2.59";

    private static final class Fake implements IcomDatagram {
        final int port;
        final BlockingQueue<DatagramPacket> sent = new LinkedBlockingQueue<>();
        final BlockingQueue<DatagramPacket> replies = new LinkedBlockingQueue<>();
        final CountDownLatch waiting = new CountDownLatch(4);
        final CountDownLatch unblocked = new CountDownLatch(1);
        final AtomicInteger closes = new AtomicInteger();
        final DatagramPacket end = new DatagramPacket(new byte[0], 0);

        Fake(int port) { this.port = port; }
        @Override public int localPort() { return port; }
        @Override public void send(DatagramPacket packet) { sent.add(packet); }
        @Override public void receive(DatagramPacket packet) throws IOException {
            waiting.countDown();
            try {
                DatagramPacket response = replies.take();
                if (response == end) {
                    unblocked.countDown();
                    throw new SocketException("closed");
                }
                packet.setData(response.getData(), response.getOffset(), response.getLength());
                packet.setAddress(response.getAddress());
                packet.setPort(response.getPort());
            } catch (InterruptedException interrupted) {
                throw new IOException(interrupted);
            }
        }
        @Override public void close() {
            closes.incrementAndGet();
            replies.add(end);
        }

        void reply(int lastByte, int remotePort, int value) throws IOException {
            InetAddress ip = InetAddress.getByAddress(new byte[]{(byte) 192, 0, 2, (byte) lastByte});
            replies.add(new DatagramPacket(new byte[]{0, (byte) value, 0}, 1, 1, ip, remotePort));
        }
    }

    @Test public void controlAdvertisesBothBoundTransportPortsOnBothHandshakePaths() throws Exception {
        List<Fake> opened = new ArrayList<>();
        IcomControlUdp control = new IcomControlUdp("", "", HOST, 50001, -1, -1, null, false, preferred -> {
            assertEquals(-1, preferred);
            Fake endpoint = new Fake(38000 + opened.size());
            opened.add(endpoint);
            return endpoint;
        });
        try {
            assertTrue(control.openStream());
            assertEquals(3, opened.size());
            assertEquals(38002, control.localPort);
            assertNull(control.civUdp.udpClient.getSendSocket());
            assertNull(control.audioUdp.udpClient.getSendSocket());
            assertNull(control.udpClient.getSendSocket());
            control.onReceiveConnInfoPacket(new byte[IComPacketTypes.CONNINFO_SIZE]);
            control.sendConnectionRequest();
            for (int i = 0; i < 2; i++) {
                DatagramPacket out = opened.get(2).sent.poll(2, TimeUnit.SECONDS);
                assertNotNull(out);
                assertEquals(HOST, out.getAddress().getHostAddress());
                assertEquals(50001, out.getPort());
                ByteBuffer payload = ByteBuffer.wrap(out.getData());
                assertEquals(38000, payload.getInt(0x7c));
                assertEquals(38001, payload.getInt(0x80));
            }
        } finally {
            control.civUdp.closeStream();
            control.audioUdp.closeStream();
            control.closeStream();
        }
        for (Fake datagram : opened) assertEquals(1, datagram.closes.get());
    }

    @Test public void gatewayPreservesConfiguredLocalPorts() {
        List<Integer> ports = new ArrayList<>();
        IcomControlUdp control = new IcomControlUdp("", "", HOST, 50001, 50002, 50003, null, true, preferred -> {
            ports.add(preferred);
            return new Fake(preferred);
        });
        try {
            assertTrue(control.openStream());
            assertEquals(java.util.Arrays.asList(50002, 50003, 50001), ports);
        } finally {
            control.civUdp.closeStream();
            control.audioUdp.closeStream();
            control.closeStream();
        }
    }

    @Test public void filtersPeersRespectsPayloadBoundsAndDrainsBeforeUnblockingClose() throws Exception {
        Fake fake = new Fake(39002);
        IcomUdpClient client = new IcomUdpClient(-1, null, ignored -> fake);
        BlockingQueue<Byte> received = new LinkedBlockingQueue<>();
        BlockingQueue<IOException> errors = new LinkedBlockingQueue<>();
        client.setOnUdpEvents(new IcomUdpClient.OnUdpEvents() {
            @Override public void OnReceiveData(DatagramSocket socket, DatagramPacket packet, byte[] data) {
                assertNull(socket);
                assertEquals(1, data.length);
                received.add(data[0]);
            }
            @Override public void OnUdpSendIOException(IOException error) { errors.add(error); }
        });
        try {
            client.setActivated(true);
            assertThrows(UnknownHostException.class, () -> client.sendData(new byte[1], "localhost", 50002));
            byte[] data = {1};
            client.sendData(data, HOST, 50002);
            data[0] = 2;
            client.sendData(data, HOST, 50002);
            fake.reply(60, 50002, 1);
            fake.reply(59, 50003, 2);
            fake.reply(59, 50002, 3);
            assertEquals(Byte.valueOf((byte) 3), received.poll(2, TimeUnit.SECONDS));
            assertTrue(fake.waiting.await(2, TimeUnit.SECONDS));
            client.sendData(new byte[]{4}, HOST, 50002);
        } finally {
            client.close();
            client.close();
        }
        assertTrue(fake.unblocked.await(2, TimeUnit.SECONDS));
        assertTrue(errors.isEmpty());
        assertEquals(1, fake.closes.get());
        for (byte value : new byte[]{1, 2, 4}) assertArrayEquals(new byte[]{value}, fake.sent.remove().getData());
        assertFalse(client.isActivated());
        assertEquals(0, client.getLocalPort());
        assertThrows(SocketException.class, () -> client.setActivated(true));
    }

    @Test public void failedOrUnboundFactoryNeverFallsBackToPlatformSocket() {
        Fake invalid = new Fake(0);
        for (IcomDatagram.Factory factory : new IcomDatagram.Factory[]{
                p -> { throw new IOException("offline"); }, p -> null, p -> invalid}) {
            IcomUdpClient client = new IcomUdpClient(-1, null, factory);
            try {
                assertThrows(SocketException.class, () -> client.setActivated(true));
                assertFalse(client.isActivated());
                assertNull(client.getSendSocket());
            } finally {
                client.close();
            }
        }
        assertEquals(1, invalid.closes.get());
    }

    @Test public void brokenReceiverNotifiesTheExistingReconnectPathOnce() throws Exception {
        Fake fake = new Fake(39000);
        IcomUdpClient client = new IcomUdpClient(-1, null, ignored -> fake);
        BlockingQueue<IOException> failures = new LinkedBlockingQueue<>();
        client.setOnUdpEvents(new IcomUdpClient.OnUdpEvents() {
            @Override public void OnReceiveData(DatagramSocket socket, DatagramPacket packet, byte[] data) {
                fail("Unexpected packet");
            }
            @Override public void OnUdpSendIOException(IOException error) { failures.add(error); }
        });
        try {
            client.setActivated(true);
            fake.replies.add(fake.end);
            assertTrue(failures.poll(2, TimeUnit.SECONDS) instanceof SocketException);
            assertFalse(client.isActivated());
        } finally {
            client.close();
        }
        assertEquals(1, fake.closes.get());
        assertTrue(failures.isEmpty());
    }
}
