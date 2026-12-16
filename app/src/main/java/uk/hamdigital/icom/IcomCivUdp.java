package uk.hamdigital.icom;
/**
 * Handles the Icom CI-V stream over UDP.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.util.Log;


import java.net.DatagramPacket;
import java.util.Timer;
import java.util.TimerTask;

public class IcomCivUdp extends IcomUdpBase{
    private static final String TAG="IcomCivUdp";
    public byte civAddress=(byte)0xA4;
    /** True only after a capabilities/status packet supplied the real CI-V address. */
    public volatile boolean civAddressKnown=false;
    public boolean supportTX=true;
    public short civSeq=0;

    public synchronized void setCivAddress(int address) {
        civAddress=(byte)(address & 0xff);
        civAddressKnown=(address & 0xff) != 0;
    }


    private Timer openCivDataTimer;


    public IcomCivUdp() {
        udpStyle=IcomUdpStyle.CivUdp;
    }

    @Override
    public void onDataReceived(DatagramPacket packet,byte[] data) {
        super.onDataReceived(packet,data);

        if (data.length == IComPacketTypes.CONTROL_SIZE) {
            if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_I_AM_READY) {
                Log.d(TAG, "onDataReceived: civ I am ready!!");
                sendOpenClose(true); // Open the CI-V stream.
                startIdleTimer(); // Start periodic keepalives.
                startCivDataTimer(); // Monitor the CI-V stream for stalls.

                if (onStreamEvents != null) onStreamEvents.OnTransportReady();

            }
        } else {
            if (IComPacketTypes.ControlPacket.getType(data) != IComPacketTypes.CMD_PING) {
                checkCivData(data);
            }
            if (IComPacketTypes.ControlPacket.getType(data) == IComPacketTypes.CMD_RETRANSMIT) {
                // Retransmission requests are expected on lossy links.
            }

        }
    }

    public void checkCivData(byte[] data){
       if (IComPacketTypes.CivPacket.checkIsCiv(data)){
           lastReceivedTime=System.currentTimeMillis();
           if (getOnStreamEvents()!=null){
               getOnStreamEvents().OnReceivedCivData(IComPacketTypes.CivPacket.getCivData(data));
           }
       }
    }

    public synchronized void sendOpenClose(boolean open){
        if (open) {
            sendTrackedPacket(IComPacketTypes.OpenClosePacket.toBytes((short) 0
                    , localId, remoteId, civSeq,(byte) 0x04)); // Open the stream.
        }else {
            sendTrackedPacket(IComPacketTypes.OpenClosePacket.toBytes((short) 0
                    , localId, remoteId, civSeq,(byte) 0x00)); // Close the stream.
        }
        civSeq++;
    }
    public void startCivDataTimer(){
        stopTimer(openCivDataTimer);
        Log.d(TAG, String.format("openCivDataTimer: local port:%d,remote port %d", localPort, rigPort));
        openCivDataTimer = new Timer();
        openCivDataTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                if (System.currentTimeMillis()-lastReceivedTime>2000) {
                    sendOpenClose(true);
                }
            }
        }, 100, IComPacketTypes.OPEN_CLOSE_PERIOD_MS);
    }


    public void sendPttAction(boolean pttOn){
        if (pttOn) {
            sendCivData(new byte[]{(byte) 0xfe, (byte) 0xfe, civAddress, (byte) 0xe0, 0x1c, 0x00, 0x01, (byte) 0xfd});
        }else {
            sendCivData(new byte[]{(byte) 0xfe, (byte) 0xfe, civAddress, (byte) 0xe0, 0x1c, 0x00, 0x00, (byte) 0xfd});
        }
    }

    public synchronized void sendCivData(byte[] data){
        sendTrackedPacket(IComPacketTypes.CivPacket.setCivData((short) 0,localId,remoteId,civSeq,data));
        civSeq++;
    }

    @Override
    public void close() {
        sendOpenClose(false); // HF Digital Modes closes CI-V before socket shutdown to avoid the packet loss seen in FT8CN.
        super.close();
        stopTimer(openCivDataTimer);
        stopTimer(idleTimer);

    }
}

