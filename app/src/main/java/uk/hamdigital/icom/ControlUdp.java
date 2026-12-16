package uk.hamdigital.icom;
/**
 * Base class for the radio control stream.
 *
 * @author BGY70Z
 * @date 2023-08-26
 */

import android.util.Log;

import java.net.DatagramPacket;
import java.util.Arrays;
import java.util.Timer;
import java.util.TimerTask;

public class ControlUdp extends IcomUdpBase {
    private static final String TAG = "ControlUdp";
    public final String APP_NAME = "ARCH-ICOM海能达";

    // At 12 kHz, a 20 ms packet contains 240 (0xF0) samples, or 480 bytes of 16-bit PCM.


    public Timer tokenTimer; // Schedules token renewal.
    private Timer connectionProbeTimer; // Some gateways wait for a request before reporting ports.
    private volatile long lastConnectionRequestMs = 0L;

    public String userName;
    public String password;
    public String rigName = "";
    public String audioName = "";
    public byte[] rigMacAddress = new byte[6]; // Provided in the 0xA8 and 0x90 packets.
    public String connectionMode = "";
    private byte[] transportReplyId;
    private final boolean gatewayMode;

    public boolean gotAuthOK = false; // The radio accepted the token.
    public boolean isAuthenticated = false; // Login succeeded.
    public boolean rigIsBusy = false;
    public int civRigPortOverride = 0;
    public int audioRigPortOverride = 0;

    public IcomCivUdp civUdp;
    public AudioUdp audioUdp;


    public ControlUdp(String userName, String password, String remoteIp, int remotePort, boolean gatewayMode) {
        this.gatewayMode = gatewayMode;
        udpStyle = IcomUdpStyle.ControlUdp;
        this.userName = userName;
        this.password = password;

        this.rigIp = remoteIp;
        this.rigPort = remotePort;

    }


    @Override
    public void onDataReceived(DatagramPacket packet, byte[] data) {
        // The base class handles 0x10-byte control packets (CMD_I_AM_HERE and CMD_RETRANSMIT),
        // 0x15-byte ping packets and variable-length retransmission requests.
        super.onDataReceived(packet, data);
        switch (data.length) {
            case IComPacketTypes.CONTROL_SIZE: // The base class handles commands 0x04 and 0x01.
                if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_I_AM_HERE) {
                    rigIp = packet.getAddress().getHostAddress();
                }
                // Wait for the radio to signal readiness before logging in.
                if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_I_AM_READY) {
                    sendLoginPacket(); // Send the 0x80-byte login request.
                    startIdleTimer(); // Start periodic keepalives.
                }
                break;
            case IComPacketTypes.TOKEN_SIZE: // Token confirmation and renewal.
                onReceiveTokenPacket(data);
                break;
            case IComPacketTypes.STATUS_SIZE: // The 0x50-byte reply includes the CI-V and audio ports.
                onReceiveStatusPacket(data);
                break;
            case IComPacketTypes.LOGIN_RESPONSE_SIZE: // The 0x60-byte login response.
                onReceiveLoginResponse(data);
                break;
            case IComPacketTypes.CONNINFO_SIZE: // The two 0x90-byte replies have different busy flags.
                onReceiveConnInfoPacket(data);
                break;
            case IComPacketTypes.CAP_CAPABILITIES_SIZE: // The 0xA8-byte packet includes the CI-V address.
                if (data.length >= 82) transportReplyId = Arrays.copyOfRange(data, 66, 82);
                byte[] audioCap = IComPacketTypes.CapCapabilitiesPacket.getRadioCapPacket(data, 0);
                if (audioCap != null) {
                    civUdp.supportTX = IComPacketTypes.RadioCapPacket.getSupportTX(audioCap);
                    civUdp.setCivAddress(IComPacketTypes.RadioCapPacket.getCivAddress(audioCap) & 0xFF);
                    audioName = IComPacketTypes.RadioCapPacket.getAudioName(audioCap);
                }
                break;
        }
    }


    /**
     * The radio sends connection information twice, first with busy=0 and then with busy=1.
     * IcomControlUdp and XieGuControlUdp extract the MAC address and radio name.
     *
     * @param data the 0x90-byte connection information packet
     */
    public void onReceiveConnInfoPacket(byte[] data) {
    }


    /**
     * Handles the login response from the radio.
     *
     * @param data the 0x60-byte login response
     */
    public void onReceiveLoginResponse(byte[] data) {
        if (IComPacketTypes.ControlPacket.getType(data) == 0x01) return;
        connectionMode = IComPacketTypes.LoginResponsePacket.getConnection(data);
        Log.d(TAG, "connection mode:" + connectionMode);
        if (IComPacketTypes.LoginResponsePacket.authIsOK(data)) { // Error code 0x00 indicates success.
            Log.d(TAG, "onReceiveLoginResponse: Login succeed!");
            if (!isAuthenticated) {
                rigToken = IComPacketTypes.LoginResponsePacket.getToken(data);
                Log.d(TAG, "onReceiveLoginResponse: send token confirm 0x02");
                sendTokenPacket(IComPacketTypes.TOKEN_TYPE_CONFIRM); // Confirm the token with a 0x40-byte packet.
                startTokenTimer(); // Start periodic token renewal.
                isAuthenticated = true;
                scheduleConnectionProbe();
            }
        }
        if (onStreamEvents != null) { // Report the authentication result.
            onStreamEvents.OnLoginResponse(
                    IComPacketTypes.LoginResponsePacket.authIsOK(data),
                    IComPacketTypes.LoginResponsePacket.errorNum(data));
        }
    }

    /**
     * Handles the transport parameters returned by the radio.
     *
     * @param data the 0x50-byte status packet
     */
    public void onReceiveStatusPacket(byte[] data) {
        // The X6100 may send repeated 0x50-byte status packets.
        stopTimer(connectionProbeTimer);
        connectionProbeTimer = null;
        lastConnectionRequestMs = 0L;
        if (IComPacketTypes.ControlPacket.getType(data) == 0x01) return;
        if (IComPacketTypes.StatusPacket.getAuthOK(data)
                && IComPacketTypes.StatusPacket.getIsConnected(data)) { // Require an authenticated connection.
            audioUdp.rigPort = audioRigPortOverride > 0 ? audioRigPortOverride : IComPacketTypes.StatusPacket.getRigAudioPort(data);
            audioUdp.rigIp = rigIp;
            civUdp.rigPort = civRigPortOverride > 0 ? civRigPortOverride : IComPacketTypes.StatusPacket.getRigCivPort(data);
            civUdp.rigIp = rigIp;
            Log.e(TAG, String.format("onReceiveStatusPacket: Status packet 0x50: civRigPort:%d,audioRigPort:%d"
                    , civUdp.rigPort, audioUdp.rigPort));
            // The X6100 and Icom radios report transport parameters differently.
            if (civUdp.rigPort <= 0 || audioUdp.rigPort <= 0) {
                if (onStreamEvents != null) onStreamEvents.OnTransportRejected("电台未返回有效的串口/音频端口");
                return;
            }
            civUdp.startAreYouThereTimer(); // Start the CI-V handshake.
            audioUdp.startAreYouThereTimer(); // Start the audio handshake.
        } else {
            if (onStreamEvents != null) onStreamEvents.OnTransportRejected("电台拒绝传输会话（0x50）");
        }
    }

    /**
     * Handles token confirmation and renewal.
     *
     * @param data the 0x40-byte token packet
     */
    public void onReceiveTokenPacket(byte[] data) {
        byte requestType = IComPacketTypes.TokenPacket.getRequestType(data);
        byte requestReply = IComPacketTypes.TokenPacket.getRequestReply(data);
        int response = IComPacketTypes.TokenPacket.getResponse(data);
        Log.d(TAG, String.format("token response: requestType=0x%02x reply=0x%02x response=0x%08x", requestType, requestReply, response));
        if ((requestType == IComPacketTypes.TOKEN_TYPE_RENEWAL || requestType == IComPacketTypes.TOKEN_TYPE_CONFIRM)
                && requestReply == 0x02
                && IComPacketTypes.ControlPacket.getType(data) != IComPacketTypes.CMD_RETRANSMIT) {
            if (response == 0x0000) { // The radio accepted the token.
                gotAuthOK = true;
            } else if (IComPacketTypes.TokenPacket.shouldOpenTransport(data)) {
                remoteId = IComPacketTypes.ControlPacket.getSentId(data);
                localToken = IComPacketTypes.TokenPacket.getTokRequest(data);
                rigToken = IComPacketTypes.TokenPacket.getToken(data);
                requestTransportConnection(); // wfserver responds with a 0x50-byte status packet.
            } else {
                Log.e(TAG, "Token renewal failed,unknow response");
            }
        }
    }

    private synchronized void requestTransportConnection() {
        long now = System.currentTimeMillis();
        if (now - lastConnectionRequestMs < 1000L) return;
        lastConnectionRequestMs = now;
        Log.d(TAG, "request transport connection");
        sendConnectionRequest();
    }

    private void scheduleConnectionProbe() {
        stopTimer(connectionProbeTimer);
        connectionProbeTimer = new Timer();
        connectionProbeTimer.scheduleAtFixedRate(new TimerTask() {
            private int attempts = 0;
            @Override public void run() {
                if (attempts++ >= 5) { cancel(); return; }
                if (isAuthenticated && civUdp.rigPort <= 0) {
                    Log.d(TAG, "connection probe: no 0x50, sending server-compatible connection info");
                    requestTransportConnection();
                }
            }
        }, 1200L, 1200L);
    }

    /**
     * Sends a CI-V command to the radio.
     *
     * @param data the command bytes
     */
    public void sendCivData(byte[] data) {
        civUdp.sendCivData(data);
    }

    /**
     * Sends audio to the radio.
     *
     * @param data the audio samples
     */
    public void sendWaveData(float[] data) {
        audioUdp.sendTxAudioData(data);
    }

    /**
     * Sends a 0x90-byte connection request to the radio.
     */
    public void sendConnectionRequest() {
        byte[] packet = IComPacketTypes.ConnInfoPacket.connectRequestPacket((short) 0
                , localId, remoteId, (byte) 0x01, (byte) 0x03, nextInnerSeq(), localToken, rigToken
                , rigMacAddress, rigName, userName, IComPacketTypes.AUDIO_SAMPLE_RATE
                , civUdp.getLocalPort(), audioUdp.getLocalPort()
                , IComPacketTypes.TX_BUFFER_SIZE);
        if (transportReplyId != null) System.arraycopy(transportReplyId, 0, packet, 0x20, 16);
        if (gatewayMode) {
            packet[0x72] = 0x10;
            packet[0x73] = 0x04;
            System.arraycopy(IComPacketTypes.intToByte(16000), 0, packet, 0x74, 4);
            System.arraycopy(IComPacketTypes.intToByte(8000), 0, packet, 0x78, 4);
            System.arraycopy(IComPacketTypes.intToByte(100), 0, packet, 0x84, 4);
        }
        sendTrackedPacket(packet);
    }

    /**
     * Sends the 0x80-byte login packet.
     */
    public void sendLoginPacket() {
        sendTrackedPacket(IComPacketTypes.LoginPacket.loginPacketData((short) 0
                , localId, remoteId, nextInnerSeq(), localToken, rigToken, userName, password, APP_NAME));
    }

    @Override
    public void setOnStreamEvents(OnStreamEvents onStreamEvents) {
        super.setOnStreamEvents(onStreamEvents);
        audioUdp.onStreamEvents = onStreamEvents;
        civUdp.onStreamEvents = onStreamEvents;
    }

    /**
     * Starts the token renewal timer.
     */
    public void startTokenTimer() {
        stopTimer(tokenTimer);
        Log.d(TAG, String.format("start Toke Timer: local port:%d,remote port %d", localPort, rigPort));
        tokenTimer = new Timer();
        tokenTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                sendTokenPacket(IComPacketTypes.TOKEN_TYPE_RENEWAL);
            }
        }, IComPacketTypes.TOKEN_RENEWAL_PERIOD_MS, IComPacketTypes.TOKEN_RENEWAL_PERIOD_MS);
    }

    public void closeAll() {
        stopTimer(tokenTimer);
        tokenTimer = null;
        stopTimer(connectionProbeTimer);
        connectionProbeTimer = null;
        lastConnectionRequestMs = 0L;
        // HF Digital Modes follows the wfview shutdown order. Close the CI-V and audio streams
        // before releasing the token and disconnecting the control stream. In FT8CN the socket
        // closed before the CI-V close packet could reach the radio.
        civUdp.close();
        audioUdp.stopTXAudio();
        audioUdp.close();
        sendTrackedPacket(IComPacketTypes.TokenPacket.getTokenPacketData((short) 0
                , localId, remoteId, IComPacketTypes.TOKEN_TYPE_DELETE, nextInnerSeq(), localToken, rigToken));
        this.close();
    }
}

