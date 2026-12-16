package uk.hamdigital.icom;
/**
 * Shared UDP transport for Icom control, CI-V, and audio streams.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.net.Network;
import android.util.Log;



import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.security.SecureRandom;
import java.util.Timer;
import java.util.TimerTask;


public class IcomUdpBase {
    public enum IcomUdpStyle {
        UdpBase,
        ControlUdp,
        CivUdp,
        AudioUdp
    }

    public static String getUdpStyle(IcomUdpStyle style) {
        switch (style) {
            case ControlUdp:
                return "control";
            case CivUdp:
                return "CI-V";
            case AudioUdp:
                return "audio";
            default:
                return "data";
        }
    }

    /**
     * Receives transport, authentication, and stream events.
     */
    public interface OnStreamEvents {
        void OnReceivedIAmHere(byte[] data);

        void OnReceivedCivData(byte[] data);

        void OnReceivedAudioData(int sequence, byte[] audioData);

        void OnUdpSendIOException(IcomUdpStyle style, IOException e);

        void OnLoginResponse(boolean authIsOK, int errorCode);
        default void OnTransportReady() {}
        default void OnTransportRejected(String reason) {}
    }

    public IcomUdpStyle udpStyle = IcomUdpStyle.UdpBase;

    private static final String TAG = "IcomUdpBase";
    public int rigPort;
    public String rigIp;
    public int localPort;
    public int preferredLocalPort = -1;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    public int localId = SECURE_RANDOM.nextInt();
    public int remoteId;
    public boolean authDone = false; // Authentication completed.
    public boolean rigReadyDone = false; // The control stream can log in and the CI-V stream can open.
    public short trackedSeq = 1; // Discovery uses sequence 0, and the ready handshake uses 1.
    public short pingSeq = 0; // Pings use an independent sequence starting at zero.
    public short innerSeq = 0x30;
    public synchronized short nextInnerSeq() { short value = innerSeq; innerSeq++; return value; }
    public int rigToken; // Token assigned by the radio.
    public short localToken = (short) SECURE_RANDOM.nextInt();
    public volatile boolean isPttOn = false;


    public IcomSeqBuffer txSeqBuffer = new IcomSeqBuffer(); // Retain outgoing packets for retransmission.
    public long lastReceivedTime = System.currentTimeMillis();
    public long lastSentTime = System.currentTimeMillis();


    public IcomUdpClient udpClient;
    protected Network preferredNetwork;
    protected IcomDatagram.Factory datagramFactory;


    // The receive thread must observe listener changes during reconnects.
    public volatile OnStreamEvents onStreamEvents;
    public Timer areYouThereTimer;
    private AreYouThereTimerTask areYouThereTask = null;
    public Timer pingTimer;
    public Timer idleTimer; // Keep the connection alive between commands.


    public void close() {
        onStreamEvents = null; // Suppress network errors during shutdown.
        sendUntrackedPacket(IComPacketTypes.ControlPacket.toBytes(IComPacketTypes.CMD_DISCONNECT
                , (short) 0, localId, remoteId));
        stopTimer(areYouThereTimer);
        areYouThereTimer = null;
        stopTimer(pingTimer);
        pingTimer = null;
        stopTimer(idleTimer);
        idleTimer = null;
        closeStream();
    }

    /**
     * Closes the current UDP client.
     */
    public synchronized void closeStream() {
        IcomUdpClient client = udpClient;
        udpClient = null;
        if (client != null) client.close();
    }

    /**
     * Selects the network for the next UDP connection.
     */
    public synchronized void setPreferredNetwork(Network network) { preferredNetwork = network; }

    /** Reopening the stream may assign a new local port. */
    public synchronized boolean openStream() {
        if (udpClient != null) closeStream();
        udpClient = new IcomUdpClient(preferredLocalPort, preferredNetwork, datagramFactory);
        udpClient.setOnUdpEvents(new IcomUdpClient.OnUdpEvents() {
            @Override
            public void OnReceiveData(DatagramSocket socket, DatagramPacket packet, byte[] data) {
                // Reject incomplete headers and packets addressed to other clients.
                if (data.length < IComPacketTypes.CONTROL_SIZE) return;
                if (IComPacketTypes.ControlPacket.getRcvdId(data) != localId)
                    return;

                onDataReceived(packet, data);
            }

            @Override
            public void OnUdpSendIOException(IOException e) {
                OnStreamEvents listener = onStreamEvents;
                if (listener != null) listener.OnUdpSendIOException(udpStyle, e);
            }
        });

        try {
            udpClient.setActivated(true);
            localPort = udpClient.getLocalPort();
            return true;
        } catch (SocketException e) {
            if (datagramFactory == null) Log.e(TAG, "IcomUdpBase: Open udp failed:" + e.getMessage());
            IcomUdpClient failed = udpClient;
            udpClient = null;
            if (failed != null) failed.close();
            return false;
        }
    }

    /**
     * Checks whether the UDP client is active.
     */
    public boolean streamOpened() {
        if (udpClient == null) {
            return false;
        } else {
            return udpClient.isActivated();
        }
    }

    /**
     * Handles packets shared by all streams. Subclasses handle stream-specific payloads.
     */
    public void onDataReceived(DatagramPacket packet, byte[] data) {

        switch (data.length) {
            case IComPacketTypes.CONTROL_SIZE: // Handshake or single-packet retransmission.
                onReceivedControlPacket(data);
                break;
            case IComPacketTypes.PING_SIZE:
                onReceivedPingPacket(data);
                break;
            case IComPacketTypes.RETRANSMIT_RANGE_SIZE: // The 0x18-byte range request is handled below.
                break;

        }

        // Multi-packet requests (type 0x01) list 16-bit sequence numbers after the 0x10-byte header.
        if (data.length != IComPacketTypes.CONTROL_SIZE
                && IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_RETRANSMIT) {
            retransmitMultiPacket(data);
        }
    }

    /**
     * Processes a 0x10-byte control packet.
     */
    public void onReceivedControlPacket(byte[] data) {
        switch (IComPacketTypes.ControlPacket.getType(data)) {
            case IComPacketTypes.CMD_I_AM_HERE:
                if (onStreamEvents != null) {
                    onStreamEvents.OnReceivedIAmHere(data);
                }
                remoteId = IComPacketTypes.ControlPacket.getSentId(data);
                stopTimer(areYouThereTimer);
                startPingTimer(); // All three streams use keepalive pings.
                sendUntrackedPacket(IComPacketTypes.ControlPacket.toBytes(
                        IComPacketTypes.CMD_ARE_YOU_READY, (short) 1, localId, remoteId
                ));
                break;
            case IComPacketTypes.CMD_I_AM_READY:
                // Stream handlers complete the handshake. Control logs in and CI-V opens its channel.
                break;
            case IComPacketTypes.CMD_RETRANSMIT:
                retransmitPacket(data);
                break;
        }

    }

    /**
     * Resends the packet requested by the radio.
     */
    public void retransmitPacket(byte[] data) {
        retransmitPacket(IComPacketTypes.ControlPacket.getSeq(data));
    }

    /**
     * Resends a cached packet or substitutes an idle packet with the same sequence number.
     */
    public void retransmitPacket(short retransmitSeq) {
        byte[] packet = txSeqBuffer.get(retransmitSeq);

        if (packet != null) {
            sendUntrackedPacket(packet);
        } else {
            sendUntrackedPacket(IComPacketTypes.ControlPacket.idlePacketData(retransmitSeq, localId, remoteId));
        }
    }

    /**
     * Resends each sequence number listed after the control header.
     */
    public void retransmitMultiPacket(byte[] data) {
        if (data.length <= IComPacketTypes.CONTROL_SIZE) return;
        if (IComPacketTypes.ControlPacket.getType(data) != IComPacketTypes.CMD_RETRANSMIT) return;
        for (int i = 0x10; i < data.length; i = i + 2) {
            if (i + 1 > data.length - 1) break; // Ignore a trailing byte without a matching high byte.
            retransmitPacket(IComPacketTypes.readShortBigEndianData(data, i));
        }
    }


    /**
     * Sends a 0x10-byte discovery packet (type 0x03) every 500 ms.
     */
    public void startAreYouThereTimer() {
        Log.e(TAG, "startAreYouThereTimer: stop timer:" + this.toString());
        stopTimer(areYouThereTimer);
        areYouThereTimer = null;
        areYouThereTimer = new Timer();

        areYouThereTimer.scheduleAtFixedRate(new AreYouThereTimerTask()
                , 0, IComPacketTypes.ARE_YOU_THERE_PERIOD_MS);
    }

    /**
     * Starts periodic keepalive pings.
     */
    public void startPingTimer() {
        stopTimer(pingTimer);
        pingTimer = null;
        Log.d(TAG, String.format("start PingTimer: local port:%d,remote port %d", localPort, rigPort));
        pingTimer = new Timer();
        pingTimer.scheduleAtFixedRate(new PingTimerTask(), 0, IComPacketTypes.PING_PERIOD_MS);
    }

    /**
     * Schedules idle packets between commands.
     */
    public void startIdleTimer() {
        stopTimer(idleTimer);
        idleTimer = null;
        Log.d(TAG, String.format("start Idle Timer: local port:%d,remote port %d", localPort, rigPort));
        idleTimer = new Timer();
        idleTimer.scheduleAtFixedRate(new IdleTimerTask(), IComPacketTypes.IDLE_PERIOD_MS
                , IComPacketTypes.IDLE_PERIOD_MS);
    }

    /**
     * Cancels a timer and clears its pending tasks.
     */
    public void stopTimer(Timer timer) {
        if (timer != null) {
            timer.cancel();
            timer.purge();
        }
    }


    public void onReceivedPingPacket(byte[] data) {
        // Only a matching reply advances the local ping sequence.
        if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_PING) {
            if (IComPacketTypes.PingPacket.getReply(data) == 0x00) {
                sendReplyPingPacket(data);
            } else {
                if (IComPacketTypes.ControlPacket.getSeq(data) == pingSeq) {
                    pingSeq++;
                }
            }
        }
    }

    /**
     * Sends a 0x40-byte token packet.
     * @param requestType 0x02 for confirmation or 0x05 for renewal
     */
    public void sendTokenPacket(byte requestType) {
        sendTrackedPacket(IComPacketTypes.TokenPacket.getTokenPacketData((short) 0
                , localId, remoteId, requestType, nextInnerSeq(), localToken, rigToken));
    }

    /**
     * Sends a ping using the independent ping sequence.
     */
    public void sendPingPacket() {
        byte[] data = IComPacketTypes.PingPacket.sendPingData(localId, remoteId, pingSeq);
        sendUntrackedPacket(data);
    }

    /**
     * Replies to a ping from the radio.
     */
    public void sendReplyPingPacket(byte[] data) {
        byte[] packet = IComPacketTypes.PingPacket.sendReplayPingData(data, localId, remoteId);
        sendUntrackedPacket(packet);
    }

    /**
     * Sends a datagram without assigning a new sequence number.
     */
    public synchronized void sendUntrackedPacket(byte[] data) {
        IcomUdpClient client = udpClient;
        if (client == null) return;
        try {
            client.sendData(data, rigIp, rigPort);
        } catch (UnknownHostException e) {
            e.printStackTrace();
        }
    }

    /**
     * Assigns a sequence number and caches the outgoing datagram for retransmission.
     */
    public synchronized void sendTrackedPacket(byte[] data) {
        IcomUdpClient client = udpClient;
        if (client == null) return;
        try {
            lastSentTime = System.currentTimeMillis();
            System.arraycopy(IComPacketTypes.shortToBigEndian(trackedSeq), 0
                    , data, 6, 2); // Sequence number at offsets 6 and 7.
            client.sendData(data, rigIp, rigPort);
            txSeqBuffer.add(trackedSeq, data);
            trackedSeq++;
        } catch (UnknownHostException e) {
            e.printStackTrace();
        }
    }

    public int getLocalPort() {
        return localPort;
    }

    /**
     * Sends a tracked idle packet between commands.
     */
    public void sendIdlePacket() {
        // sendTrackedPacket replaces the placeholder sequence number.
        sendTrackedPacket(IComPacketTypes.ControlPacket.idlePacketData((short) 0, localPort, remoteId));
    }


    public OnStreamEvents getOnStreamEvents() {
        return onStreamEvents;
    }

    public void setOnStreamEvents(OnStreamEvents onStreamEvents) {
        this.onStreamEvents = onStreamEvents;
    }

    /**
     * Sends the discovery request with sequence number zero.
     */
    public class AreYouThereTimerTask extends TimerTask {
        @Override
        public void run() {
            Log.d(TAG, String.format("Task,AreYouThereTimer: local port:%d,remote port %d", localPort, rigPort));
            sendUntrackedPacket(
                    IComPacketTypes.ControlPacket.toBytes(IComPacketTypes.CMD_ARE_YOU_THERE
                            , (short) 0, localId, 0));
        }
    }

    /**
     * Sends a keepalive ping.
     */
    public class PingTimerTask extends TimerTask {
        @Override
        public void run() {
            sendPingPacket();
        }
    }

    /**
     * Sends an idle command after 200 ms without a tracked packet.
     */
    public class IdleTimerTask extends TimerTask {

        @Override
        public void run() {
            if (txSeqBuffer.getTimeOut() > 200) {
                sendTrackedPacket(
                        IComPacketTypes.ControlPacket.toBytes(IComPacketTypes.CMD_NULL
                                , (short) 0, localId, remoteId));
            }
        }
    }

}

