package uk.hamdigital.icom;
/**
 * Controls an Icom radio over Wi-Fi.
 * @author BGY70Z
 * @date 2023-03-20
 */

import android.media.AudioTrack;
import android.net.Network;

import uk.hamdigital.icom.IcomUdpBase.IcomUdpStyle;

import java.io.IOException;

public class IComWifiRig extends WifiRig{
    private final int civRigPortOverride;
    private final int audioRigPortOverride;
    private volatile boolean closed = false;
    private volatile boolean surviveBackgroundTransportErrors = false;

    public static final String TRANSIENT_BACKGROUND_NETWORK = "__ARCH_TRANSIENT_BACKGROUND_NETWORK__";

    public void setSurviveBackgroundTransportErrors(boolean value) {
        surviveBackgroundTransportErrors = value;
    }

    private static boolean transientNetworkFailure(IOException error) {
        if (error == null) return false;
        String message = error.getMessage();
        if (message == null) return false;
        String lower = message.toLowerCase(java.util.Locale.ROOT);
        return lower.contains("eperm") || lower.contains("operation not permitted")
                || lower.contains("enetunreach") || lower.contains("network is unreachable")
                || lower.contains("ehostunreach") || lower.contains("no route to host");
    }

    private final Network preferredNetwork;
    private final boolean gatewayMode;
    private final IcomDatagram.Factory datagramFactory;

    public IComWifiRig(String ip, int port, String userName, String password,
                       int civRigPortOverride, int audioRigPortOverride, Network preferredNetwork, boolean gatewayMode) {
        this(ip, port, userName, password, civRigPortOverride, audioRigPortOverride, preferredNetwork, gatewayMode, null);
    }

    public IComWifiRig(String ip, int port, String userName, String password,
                       int civRigPortOverride, int audioRigPortOverride, Network preferredNetwork, boolean gatewayMode,
                       IcomDatagram.Factory datagramFactory) {
        super(ip,port,userName,password);
        this.civRigPortOverride = civRigPortOverride;
        this.audioRigPortOverride = audioRigPortOverride;
        this.preferredNetwork = preferredNetwork;
        this.gatewayMode = gatewayMode;
        this.datagramFactory = datagramFactory;
    }

    @Override
    public void start(){
        if (closed) return;
        opened=true;
        controlUdp=new IcomControlUdp(userName,password,ip,port,civRigPortOverride,audioRigPortOverride,
                preferredNetwork,gatewayMode,datagramFactory);
        if (!opened) { controlUdp.closeAll(); return; }

        // Forward radio status and incoming CI-V and audio data to the session.
        controlUdp.setOnStreamEvents(new IcomUdpBase.OnStreamEvents() {
            @Override
            public void OnReceivedIAmHere(byte[] data) {

            }

            @Override
            public void OnReceivedCivData(byte[] data) {
                if (onDataEvents!=null){
                    onDataEvents.onReceivedCivData(data);
                }
            }

            @Override
            public void OnReceivedAudioData(int sequence, byte[] audioData) {
                if (isPttOn) return; // never feed the phone speaker back into the operator while TX is active
                if (onDataEvents!=null){
                    onDataEvents.onReceivedWaveData(sequence, audioData);
                }
                if (audioTrack!=null){
                    audioTrack.write(audioData, 0, audioData.length, AudioTrack.WRITE_NON_BLOCKING);
                }
            }

            @Override
            public void OnUdpSendIOException(IcomUdpStyle style,IOException e) {
                if (surviveBackgroundTransportErrors && transientNetworkFailure(e)) {
                    if (onStatus != null) onStatus.onStatus(TRANSIENT_BACKGROUND_NETWORK, false);
                    return;
                }
                if (onStatus != null) onStatus.onStatus("网络错误（" + IcomUdpBase.getUdpStyle(style) + "）：" + e.getMessage(), false);
                new Thread(() -> close(), "icom-close-from-io").start();
            }

            @Override
            public void OnTransportReady() {
                if (onStatus != null) onStatus.onStatus("电台传输通道已就绪", true);
            }

            @Override
            public void OnTransportRejected(String reason) {
                if (onStatus != null) onStatus.onStatus(reason, false);
                close();
            }

            @Override
            public void OnLoginResponse(boolean authIsOK, int errorCode) {
                if (authIsOK){
                    if (onStatus != null) onStatus.onStatus("认证成功，正在建立传输通道…", false);
                }else {
                    String detail = errorCode == -2
                            ? "用户名、密码或认证参数无效（错误码 -2）"
                            : "错误码 " + errorCode;
                    if (onStatus != null) onStatus.onStatus("认证未通过：" + detail, false);
                    close();
                }
            }

        });
        if (!opened) { controlUdp.closeAll(); return; }
        if (!controlUdp.openStream()
                || !controlUdp.civUdp.streamOpened()
                || !controlUdp.audioUdp.streamOpened()) {
            if (onStatus != null) onStatus.onStatus(datagramFactory == null
                    ? "网络绑定失败，正在切换线路" : "内置网络的 UDP 通道未就绪，请检查连接状态", false);
            close();
            return;
        }
        if (!opened) { controlUdp.closeAll(); return; }
        controlUdp.startAreYouThereTimer();
    }

    @Override
    public synchronized void setPttOn(boolean on){
        isPttOn=on;
        controlUdp.civUdp.sendPttAction(on);
        controlUdp.audioUdp.isPttOn=on;
    }

    @Override
    public void sendCivData(byte[] data){
        controlUdp.sendCivData(data);
    }

    @Override
    public void sendWaveData(float[] data){ // Send PCM samples to the radio.
        controlUdp.sendWaveData(data);
    }

    /** Fast, non-blocking PTT release used as soon as a disconnect starts. */
    public void quickUnkey() {
        try {
            if (controlUdp != null && controlUdp.civUdp != null) {
                if (controlUdp.audioUdp != null) controlUdp.audioUdp.stopTXAudio();
                controlUdp.civUdp.sendPttAction(false);
            }
        } catch (Exception ignored) {
        } finally {
            isPttOn = false;
        }
    }

    /**
     * Stops outgoing audio and repeats the PTT release request before closing the session.
     */
    public void forceUnkey() {
        try {
            if (controlUdp != null && controlUdp.civUdp != null) {
                if (controlUdp.audioUdp != null) controlUdp.audioUdp.stopTXAudio();
                controlUdp.civUdp.sendPttAction(false);
                Thread.sleep(80L);
                controlUdp.civUdp.sendPttAction(false);
                Thread.sleep(120L);
            }
        } catch (Exception ignored) {
        } finally {
            isPttOn = false;
        }
    }

    public synchronized void close(){
        forceUnkey();
        closed=true;
        opened=false;
        if (controlUdp != null) controlUdp.closeAll();
        closeAudio();
    }


}
