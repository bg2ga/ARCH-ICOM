package uk.hamdigital.icom;
/**
 * UDP client for Icom network streams.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.util.Log;

import android.net.Network;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

public class IcomUdpClient {
    private static final String TAG = "RadioUdpSocket";


    private final int MAX_BUFFER_SIZE = 1024 * 2;
    private final int preferredLocalPort;
    private final IcomDatagram.Factory datagramFactory;
    private volatile IcomDatagram transport;
    private volatile IcomDatagram failedReceiver;
    private volatile InetSocketAddress expectedPeer;
    private final Network preferredNetwork;
    private volatile OnUdpEvents onUdpEvents = null;
    private final ExecutorService doReceiveThreadPool = Executors.newCachedThreadPool(r -> {
        Thread thread = new Thread(r, "icom-udp-rx");
        thread.setDaemon(true);
        return thread;
    });
    // HF Digital Modes: one sender thread, so packets go out in order and close() can wait for them (see sendData).
    private final ExecutorService sendDataThreadPool = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "icom-udp-tx");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean closed = false;

    public IcomUdpClient() {
        this(-1, null);
    }

    public IcomUdpClient(int localPort) {
        this(localPort, null);
    }

    public IcomUdpClient(int localPort, Network preferredNetwork) {
        this(localPort, preferredNetwork, null);
    }

    IcomUdpClient(int localPort, Network preferredNetwork, IcomDatagram.Factory factory) {
        this.preferredLocalPort = localPort;
        this.preferredNetwork = preferredNetwork;
        this.datagramFactory = factory;
    }

    private static final class DirectSocket extends DatagramSocket implements IcomDatagram {
        DirectSocket() throws SocketException { super((SocketAddress) null); }
        @Override public int localPort() { return getLocalPort(); }
    }

    private IcomDatagram openTransport() throws IOException {
        if (datagramFactory != null) return datagramFactory.open(preferredLocalPort);
        DirectSocket socket = new DirectSocket();
        try {
            socket.setReuseAddress(true);
            if (preferredNetwork != null) preferredNetwork.bindSocket(socket);
            socket.bind(new InetSocketAddress(preferredLocalPort == -1 ? 0 : preferredLocalPort));
            return socket;
        } catch (IOException | RuntimeException error) {
            socket.close();
            throw error;
        }
    }

    // The embedded transport resolves its own destination. Never leak a hostname to system DNS.
    private static InetAddress numericAddress(String ip) throws UnknownHostException {
        String[] octets = ip.split("\\.", -1);
        if (octets.length != 4) throw new UnknownHostException("Expected IPv4 address");
        byte[] address = new byte[4];
        for (int i = 0; i < 4; i++) {
            String octet = octets[i];
            if (octet.isEmpty() || octet.length() > 3) throw new UnknownHostException("Invalid IPv4 address");
            int value = 0;
            for (int j = 0; j < octet.length(); j++) {
                int digit = octet.charAt(j) - '0';
                if (digit < 0 || digit > 9) throw new UnknownHostException("Invalid IPv4 address");
                value = value * 10 + digit;
            }
            if (value > 255) throw new UnknownHostException("Invalid IPv4 address");
            address[i] = (byte) value;
        }
        return InetAddress.getByAddress(address);
    }

    public void sendData(byte[] data, String ip, int port) throws UnknownHostException {
        IcomDatagram current = transport;
        if (current == null || closed || port <= 0 || port > 65535) return;
        InetSocketAddress peer = expectedPeer;
        if (peer == null || peer.getPort() != port || !peer.getAddress().getHostAddress().equals(ip)) {
            InetAddress address = datagramFactory == null ? InetAddress.getByName(ip) : numericAddress(ip);
            peer = new InetSocketAddress(address, port);
            expectedPeer = peer;
        }
        // Keep the original sender order and a private copy even if the caller reuses its buffer.
        DatagramPacket packet = new DatagramPacket(Arrays.copyOf(data, data.length), data.length, peer);
        try {
            sendDataThreadPool.execute(() -> {
                if (transport != current) return;
                try {
                    current.send(packet);
                } catch (IOException error) {
                    reportFailure(current, error);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // Already closed.
        }
    }

    private void reportFailure(IcomDatagram current, IOException error) {
        OnUdpEvents listener = onUdpEvents;
        if (!closed && current == transport && listener != null) listener.OnUdpSendIOException(error);
    }

    public boolean isActivated() {
        IcomDatagram current = transport;
        return current != null && current != failedReceiver;
    }

    public synchronized void setActivated(boolean activated) throws SocketException {
        if (activated && closed) throw new SocketException("IcomUdpClient is closed");
        if (activated == (transport != null)) return;
        if (activated) {
            IcomDatagram current = null;
            try {
                current = openTransport();
                int port = current == null ? 0 : current.localPort();
                if (port < 1 || port > 65535) throw new SocketException("UDP transport has no bound port");
                failedReceiver = null;
                expectedPeer = null;
                transport = current;
                IcomDatagram bound = current;
                doReceiveThreadPool.execute(() -> receiveData(bound));
            } catch (IOException | RuntimeException error) {
                transport = null;
                if (current != null) current.close();
                if (error instanceof SocketException) throw (SocketException) error;
                SocketException failure = new SocketException("UDP setup failed: " + error.getMessage());
                failure.initCause(error);
                throw failure;
            }
        } else {
            // Queue a barrier so the final logout packets can leave before closing this endpoint.
            try { sendDataThreadPool.submit(() -> { }).get(500, TimeUnit.MILLISECONDS); }
            catch (Exception e) { Log.e(TAG, "close: send queue not empty: " + e); }
            IcomDatagram current = transport;
            transport = null;
            current.close(); // Unblock receive before waiting for the worker threads.
        }
    }

    /** Idempotent shutdown: drain the final logout packets, close the socket and release both thread pools. */
    public synchronized void close() {
        if (closed) return;
        closed = true;
        try {
            setActivated(false);
        } catch (SocketException e) {
            Log.e(TAG, "close: " + e.getMessage());
        }
        doReceiveThreadPool.shutdown();
        sendDataThreadPool.shutdownNow();
        try {
            if (!doReceiveThreadPool.awaitTermination(300, TimeUnit.MILLISECONDS)) doReceiveThreadPool.shutdownNow();
            sendDataThreadPool.awaitTermination(300, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void receiveData(IcomDatagram current) {
        while (transport == current) {
            byte[] data = new byte[MAX_BUFFER_SIZE];
            DatagramPacket packet = new DatagramPacket(data, data.length);
            try {
                current.receive(packet);
            } catch (SocketTimeoutException ignored) {
                continue;
            } catch (IOException error) {
                if (transport != current || closed) return;
                if (datagramFactory != null) {
                    // CI-V and audio can start before the control stream installs its callbacks.
                    failedReceiver = current;
                    reportFailure(current, error);
                    return; // A closed tunnel must not spin or switch to a system socket.
                }
                Log.e(TAG, "receiveData: error:" + error.getMessage());
                continue;
            }
            InetSocketAddress expected = expectedPeer;
            if (transport != current || closed) return;
            if (expected == null) {
                if (datagramFactory != null) continue;
            } else if (packet.getPort() != expected.getPort() || !expected.getAddress().equals(packet.getAddress())) {
                continue;
            }
            OnUdpEvents listener = onUdpEvents;
            if (listener != null) {
                int start = packet.getOffset();
                byte[] payload = Arrays.copyOfRange(packet.getData(), start, start + packet.getLength());
                listener.OnReceiveData(getSendSocket(), packet, payload);
            }
        }
    }

    public void setOnUdpEvents(OnUdpEvents onUdpEvents) {
        this.onUdpEvents = onUdpEvents;
    }

    public interface OnUdpEvents {
        /** The platform socket is null for an embedded endpoint. The packet always carries its source. */
        void OnReceiveData(DatagramSocket socket, DatagramPacket packet, byte[] data);

        void OnUdpSendIOException(IOException e);
    }

    public int getLocalPort() {
        IcomDatagram current = transport;
        return current == null ? 0 : current.localPort();
    }

    public String getLocalIp() {
        DatagramSocket socket = getSendSocket();
        return socket == null ? "127.0.0.1" : socket.getLocalAddress().toString();
    }

    public DatagramSocket getSendSocket() {
        IcomDatagram current = transport;
        return current instanceof DirectSocket ? (DirectSocket) current : null;
    }

    public static String byteToStr(byte[] data) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < data.length; i++) {
            s.append(String.format("%02x ", data[i] & 0xff));
        }
        return s.toString();
    }
}
