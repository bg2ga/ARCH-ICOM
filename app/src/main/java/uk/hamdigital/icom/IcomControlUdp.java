package uk.hamdigital.icom;
/**
 * Control stream for Icom network sessions.
 *
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.net.Network;
import android.util.Log;

import java.net.DatagramPacket;
import java.util.Timer;
import java.util.TimerTask;

public class IcomControlUdp extends ControlUdp {
    private static final String TAG = "IcomControlUdp";


    public IcomControlUdp(String userName, String password, String remoteIp, int remotePort,
                          int civRigPortOverride, int audioRigPortOverride, Network preferredNetwork, boolean gatewayMode) {
        this(userName, password, remoteIp, remotePort, civRigPortOverride, audioRigPortOverride,
                preferredNetwork, gatewayMode, null);
    }

    IcomControlUdp(String userName, String password, String remoteIp, int remotePort,
                   int civRigPortOverride, int audioRigPortOverride, Network preferredNetwork, boolean gatewayMode,
                   IcomDatagram.Factory factory) {
        super(userName,password,remoteIp,remotePort,gatewayMode);
        this.preferredNetwork = preferredNetwork;
        this.datagramFactory = factory;
        this.civRigPortOverride = civRigPortOverride;
        this.audioRigPortOverride = audioRigPortOverride;
        if (gatewayMode) {
            preferredLocalPort = remotePort > 0 ? remotePort : 50001;
        }

        civUdp = new IcomCivUdp();
        audioUdp = new IcomAudioUdp();
        civUdp.datagramFactory = factory;
        audioUdp.datagramFactory = factory;
        if (gatewayMode) {
            civUdp.preferredLocalPort = civRigPortOverride > 0 ? civRigPortOverride : 50002;
            audioUdp.preferredLocalPort = audioRigPortOverride > 0 ? audioRigPortOverride : 50003;
        }
        civUdp.setPreferredNetwork(preferredNetwork);
        audioUdp.setPreferredNetwork(preferredNetwork);

        civUdp.rigIp = remoteIp;
        audioUdp.rigIp = remoteIp;
        civUdp.openStream();
        audioUdp.openStream();
    }


    /**
     * Reads the radio name, MAC address, and busy flag from the 0x90-byte connection packet.
     * The radio sends the packet first with the busy flag clear and again with it set.
     */
    @Override
    public void onReceiveConnInfoPacket(byte[] data) {
        rigMacAddress = IComPacketTypes.ConnInfoPacket.getMacAddress(data);
        rigIsBusy = IComPacketTypes.ConnInfoPacket.getBusy(data);
        rigName = IComPacketTypes.ConnInfoPacket.getRigName(data);

        if (!rigIsBusy) { // Reply only to the initial connection packet.
            sendTrackedPacket(
                    IComPacketTypes.ConnInfoPacket.connInfoPacketData(data, (short) 0
                            , localId, remoteId
                            , (byte) 0x01, (byte) 0x03, nextInnerSeq(), localToken, rigToken
                            , rigName, userName
                            , IComPacketTypes.AUDIO_RX_SAMPLE_RATE // 48 kHz receive PCM on the IC-705 WLAN interface.
                            , IComPacketTypes.AUDIO_SAMPLE_RATE // 12 kHz transmit PCM.
                            , civUdp.localPort, audioUdp.localPort
                            , IComPacketTypes.XIEGU_TX_BUFFER_SIZE)); // Match the 0x96 buffer size used by wfview.
        }
    }

}
