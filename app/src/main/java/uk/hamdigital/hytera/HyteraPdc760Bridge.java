package uk.hamdigital.hytera;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.pm.ResolveInfo;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Connects the PDC760 and other Hytera dual-mode terminals to the narrowband service.
 *
 * The bridge resolves the following service interfaces at runtime.
 * com.dream.service.3RD_PARTY_CALL_MANAGER_SERVICE
 * -> IDrmCallManagerService
 * -> IDrmCallSrvApi / IPocCallSrvApiEx
 * -> IPocCallSrvListener
 *
 * AIDL transaction IDs
 * Manager.K() = 3, Manager.J() = 6
 * PocEx.register callback = 4, set client version = 6, get version = 7
 * CallSrv.notifyPocConnected = 49, setDefaultContactName = 51,
 * isPocAllowedInitiateCall = 54, start POC activity = 56,
 * clear POC activity = 44
 * Listener.onPTT = 4, channel button = 6
 */
public final class HyteraPdc760Bridge {
    private static volatile boolean hwTx;
    private static final String TAG = "ARCH-HYTERA";
    private static final String ACTION_ENGINE_HYTERA = "com.hytera.service.HYTERA_CALL_SERVICE";
    private static final String ACTION_ENGINE_DREAM = "com.dream.service.DREAM_CALL_SERVICE";
    private static final String ACTION_MANAGER = "com.dream.service.3RD_PARTY_CALL_MANAGER_SERVICE";
    private static final String ACTION_THIRD_PARTY_PING = "android.intent.action.THIRD_PARTY_PING";
    private static final String ACTION_THIRD_PARTY_PONG = "android.intent.action.THIRD_PARTY_PONG";
    private static final String ACTION_DREAM_COMMON_KEY = "com.dream.action.common_key_status";
    private static final String ACTION_DREAM_COMMON_PHYSIC_KEY = "com.dream.action.common_physic_key_status";
    private static final String ACTION_DREAM_SIDE_KEY = "com.dream.side.key.action";
    private static final String DESC_MANAGER = "com.dream.call.service.IDrmCallManagerService";
    private static final String DESC_CALL = "com.dream.callapi.IDrmCallSrvApi";
    private static final String DESC_POC_EX = "com.dream.callapi.IPocCallSrvApiEx";
    private static final String DESC_CALLBACK = "com.dream.callapi.IPocCallSrvListener";
    private static final int INTERFACE_TRANSACTION = 1598968902;

    private static volatile HyteraPdc760Bridge instance;
    private static volatile WeakReference<Listener> listenerRef = new WeakReference<>(null);

    private final Context app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final PocCallback callback = new PocCallback();
    private final StringBuilder lastStatus = new StringBuilder("未连接");
    private final BroadcastReceiver pingReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent != null && ACTION_THIRD_PARTY_PING.equals(intent.getAction())) {
                sendPong();
                refreshCallbackFromHeartbeat();
            }
        }
    };

    /** PDC680/PDC690/DREAM key broadcasts are a redundant PTT route. */
    private final BroadcastReceiver dreamKeyReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (!ACTION_DREAM_COMMON_KEY.equals(action) &&
                    !ACTION_DREAM_COMMON_PHYSIC_KEY.equals(action) &&
                    !ACTION_DREAM_SIDE_KEY.equals(action)) return;
            int code = keyExtra(intent, "key_value", keyExtra(intent, "keyCode", -1));
            if (code != 90 && code != 284) return;
            int operation = keyExtra(intent, "key_operation", keyExtra(intent, "Operator", -1));
            if (operation == 1) handlePtt(true);
            else if (operation == 0) handlePtt(false);
        }
    };

    private volatile boolean engineBound;
    private volatile boolean engineBinding;
    private volatile boolean managerBound;
    private volatile boolean binding;
    private volatile boolean connected;
    private volatile boolean pendingPttDown;
    private volatile String callPackageName = "com.dream.call";
    private volatile IBinder callSrv;
    private volatile IBinder pocEx;
    private volatile int sdkVersion = -1;
    private volatile String channelName = "ARCH 海能达";
    private volatile String callsign = "";
    private volatile String terminalId = "";
    private long lastEngineBindAt;
    private long lastBindAt;
    private long lastCallbackRefreshAt;
    private long lastDownAt;
    private volatile String lastPocDisplayName = "";
    private volatile int lastPocDisplayStatus = -1;
    private volatile int lastPocDisplayType = -1;
    private volatile boolean nativeDisplayWarned;
    private volatile boolean pocActive;
    private volatile boolean receiveActive;
    private volatile String receiveSpeaker = "";
    private volatile long lastReceiveAt;
    private static final int LED_IDLE = 0;
    private static final int LED_RECEIVE = 1;
    private static final int LED_TRANSMIT = 2;
    /** A lost onVoiceEnded must not leave the PDC receive LED latched on forever. */
    private final Runnable receiveTimeout = () -> {
        synchronized (HyteraPdc760Bridge.this) {
            if (!receiveActive) return;
            long idle = System.currentTimeMillis() - lastReceiveAt;
            if (idle < 1800L) {
                scheduleReceiveTimeout(1800L - idle);
                return;
            }
            receiveActive = false;
            receiveSpeaker = "";
            clearNetworkReceiveNative();
            log("网络接收状态超时清除（绿灯熄灭）");
        }
    };

    private final ServiceConnection engineConnection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            engineBound = true;
            engineBinding = false;
            status("海能达通话引擎已启动");
            log("DREAM_CALL_SERVICE 已连接: " + name);
            ui.postDelayed(HyteraPdc760Bridge.this::ensureBound, 300);
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            engineBound = false;
            engineBinding = false;
            connected = false;
            callSrv = null;
            pocEx = null;
            status("海能达通话引擎已断开");
            log("DREAM_CALL_SERVICE 断开: " + name);
            scheduleRetry(1000);
        }

        @Override public void onBindingDied(ComponentName name) {
            engineBound = false;
            engineBinding = false;
            connected = false;
            callSrv = null;
            pocEx = null;
            scheduleRetry(1000);
        }
    };

    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder service) {
            binding = false;
            managerBound = true;
            boolean registered = false;
            try {
                callSrv = binderCall(service, DESC_MANAGER, 3);
                pocEx = binderCall(service, DESC_MANAGER, 6);
                if (pocEx != null) {
                    setClientVersion();
                    registered = registerCallback();
                    if (registered) lastCallbackRefreshAt = System.currentTimeMillis();
                    sdkVersion = querySdkVersion();
                    log("POC 回调注册" + (registered ? "成功" : "返回失败") + "，终端 SDK=" + sdkVersion);
                } else {
                    log("系统未返回 IPocCallSrvApiEx");
                }
                // IDrmCallSrvApi txn 49 is setRegisterStatus(Z), not merely a
                // cosmetic notification. PDC690 requires it as the routing gate
                // for physical PTT, so send it even if the optional POCEx listener
                // registration is unavailable on a particular DREAM build.
                if (callSrv != null) notifyConnected(true);
                if (callSrv != null && pocEx != null && registered) {
                    applyIdleDisplay(true);
                    // Clear any stale green/red LED left by a previous process
                    // or by the slow native POC release path.
                    if (receiveActive) applyNetworkReceiveNative(receiveSpeaker);
                    sendPocIdentity();
                    connected = true;
                    sendPong();
                    status("已连接海能达终端调度服务");
                } else if (callSrv == null || pocEx == null) {
                    connected = false;
                    status("海能达引擎尚未就绪，正在重试");
                    rebindManagerLater(1200);
                } else {
                    connected = false;
                    status("海能达 POC 回调注册失败，正在重试");
                    rebindManagerLater(1800);
                }
            } catch (Throwable t) {
                connected = false;
                log("初始化海能达服务失败: " + t);
                status("初始化失败: " + shortError(t));
                scheduleRetry(3000);
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            connected = false;
            managerBound = false;
            callSrv = null;
            pocEx = null;
            status("海能达终端服务已断开");
            log("onServiceDisconnected: " + name);
            scheduleRetry(1500);
        }

        @Override public void onBindingDied(ComponentName name) {
            connected = false;
            managerBound = false;
            callSrv = null;
            pocEx = null;
            binding = false;
            status("海能达终端服务绑定失效");
            scheduleRetry(1500);
        }
    };

    @android.annotation.SuppressLint("UnspecifiedRegisterReceiverFlag")
    private HyteraPdc760Bridge(Context context) {
        app = context.getApplicationContext();
        try {
            IntentFilter pingFilter = new IntentFilter(ACTION_THIRD_PARTY_PING);
            if (Build.VERSION.SDK_INT >= 33)
                app.registerReceiver(pingReceiver, pingFilter, Context.RECEIVER_EXPORTED);
            else
                app.registerReceiver(pingReceiver, pingFilter);

            IntentFilter keyFilter = new IntentFilter();
            keyFilter.addAction(ACTION_DREAM_COMMON_KEY);
            keyFilter.addAction(ACTION_DREAM_COMMON_PHYSIC_KEY);
            keyFilter.addAction(ACTION_DREAM_SIDE_KEY);
            if (Build.VERSION.SDK_INT >= 33)
                app.registerReceiver(dreamKeyReceiver, keyFilter, Context.RECEIVER_EXPORTED);
            else
                app.registerReceiver(dreamKeyReceiver, keyFilter);
        } catch (Throwable t) {
            log("注册 THIRD_PARTY_PING 接收器失败: " + t);
        }
    }

    /** Re-register the callback from the vendor heartbeat. The service can drop
     *  the POC callback while THIRD_PARTY_PONG continues to work. */
    private void refreshCallbackFromHeartbeat() {
        if (!connected || pocEx == null) {
            connected = false;
            ensureBound();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastCallbackRefreshAt < 7000L) return;
        lastCallbackRefreshAt = now;
        try {
            boolean ok = registerCallback();
            if (ok) {
                log("POC 回调保活成功");
            } else {
                log("POC 回调保活返回失败，重建绑定");
                connected = false;
                rebindManagerLater(450L);
            }
        } catch (Throwable t) {
            log("POC 回调保活异常，重建绑定: " + t);
            connected = false;
            rebindManagerLater(450L);
        }
    }

    private void sendPong() {
        try {
            Intent pong = new Intent(ACTION_THIRD_PARTY_PONG);
            pong.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (callsign != null && !callsign.isEmpty()) pong.putExtra("PONG_USER_ID", callsign);
            app.sendBroadcast(pong);
            log("发送 THIRD_PARTY_PONG");
        } catch (Throwable t) {
            log("发送 THIRD_PARTY_PONG 失败: " + t);
        }
    }

    public static HyteraPdc760Bridge get(Context context) {
        HyteraPdc760Bridge local = instance;
        if (local == null) {
            synchronized (HyteraPdc760Bridge.class) {
                local = instance;
                if (local == null) {
                    local = new HyteraPdc760Bridge(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    private static boolean isPdcDevice() {
        // Pdc690Dream owns this model's service, callbacks and display.
        if (uk.hamdigital.ExternalPttBroadcasts.isPdc690()) return false;
        String model = Build.MODEL == null ? "" : Build.MODEL.trim().toUpperCase(Locale.US);
        String manufacturer = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim().toUpperCase(Locale.US);
        String[] exactFamilies = {"PDC760", "PTC760", "PDC680", "PTC680", "PDC690", "PTC690", "G2.0"};
        for (String family : exactFamilies) {
            if (model.equals(family) || model.startsWith(family + " ") ||
                    model.startsWith(family + "-") || model.startsWith(family + "_") ||
                    model.startsWith(family + ".")) return true;
        }
        return manufacturer.contains("HYTERA") &&
                (model.startsWith("PDC6") || model.startsWith("PTC6"));
    }

    /** PDC680/PDC690 use the newer DREAM call-type mapping (8 = speaking, 9 = idle). */
    private static boolean isDreamPocFamily() {
        String model = Build.MODEL == null ? "" : Build.MODEL.trim().toUpperCase(Locale.US);
        return model.equals("PDC680") || model.startsWith("PDC680 ") || model.startsWith("PDC680-") ||
                model.equals("PTC680") || model.startsWith("PTC680 ") || model.startsWith("PTC680-") ||
                model.equals("PDC690") || model.startsWith("PDC690 ") || model.startsWith("PDC690-") ||
                model.equals("PTC690") || model.startsWith("PTC690 ") || model.startsWith("PTC690-");
    }

    public static void install(Context context) {
        if (!true || !isPdcDevice()) return;
        if (false) return;
        get(context).ensureBound();
    }

    public static void setDisplay(Context context, String name, String cs, String id) {
        if (!true || !isPdcDevice()) return;
        if (false) return;
        HyteraPdc760Bridge b = get(context);
        String nextName = safe(name, "ARCH 海能达");
        boolean changed = !nextName.equals(b.channelName);
        b.channelName = nextName;
        b.callsign = safe(cs, "");
        b.terminalId = safe(id, "");
        b.ensureBound();
        // Heartbeats and UI refreshes both call updateModeLabel(). Update the native
        // POC state only when the channel changes to avoid clearing active calls.
        if (b.connected && !b.pocActive && !hwTx
                && (changed || !nextName.equals(b.lastPocDisplayName) || b.lastPocDisplayStatus != 0)) {
            b.applyIdleDisplay(true);
            b.sendPocIdentity();
        }
    }

    public static String statusText(Context context) {
        if (!true || !isPdcDevice()) return "";
        return get(context).lastStatus.toString();
    }

    public static boolean consumePendingPttDown(Context context) {
        if (!true || !isPdcDevice()) return false;
        HyteraPdc760Bridge b = get(context);
        boolean take = b.pendingPttDown && hwTx;
        b.pendingPttDown = false;
        return take;
    }

    public static void noteActivityPttDown(Context context) {
        if (!true || !isPdcDevice()) return;
        if (false) return;
        get(context).updatePocOnly(true);
    }

    public static void noteActivityPttUp(Context context) {
        if (!true || !isPdcDevice()) return;
        if (false) return;
        get(context).updatePocOnly(false);
    }

    /** Drive the PDC760 native green receive indicator through the vendor POC API. */
    public static void noteNetworkReceive(Context context, boolean receiving, String speaker) {
        if (!true || !isPdcDevice()) return;
        if (false) return;
        get(context).updateNetworkReceive(receiving, speaker);
    }

    public static void setListener(Listener listener) {
        listenerRef = new WeakReference<>(listener);
    }

    public interface Listener {
        void onHyteraStatus(String message);
        boolean onPtt(boolean down);
        void onChannelButton(boolean down);
    }

    public void ensureBound() {
        if (!true) return;
        if (false) return;
        if (!engineBound) ensureEngineBound();
        // Bind the manager and engine in parallel. Binding the manager also starts the system app.
        if (connected || binding) return;
        long now = System.currentTimeMillis();
        if (now - lastBindAt < 1200L) return;
        lastBindAt = now;
        binding = true;
        try {
            Intent intent = new Intent(ACTION_MANAGER);
            String pkg = resolveCallPackage(intent);
            if (pkg != null && !pkg.isEmpty()) callPackageName = pkg;
            intent.setPackage(callPackageName);
            boolean ok = app.bindService(intent, connection, Context.BIND_AUTO_CREATE);
            if (!ok) {
                binding = false;
                status("未找到海能达终端调度服务");
                scheduleRetry(4000);
            } else {
                log("正在绑定 " + intent.getPackage() + " / " + ACTION_MANAGER);
            }
        } catch (Throwable t) {
            binding = false;
            log("bindService 失败: " + t);
            status("绑定失败: " + shortError(t));
            scheduleRetry(4000);
        }
    }

    private void ensureEngineBound() {
        if (!true || engineBound || engineBinding) return;
        long now = System.currentTimeMillis();
        if (now - lastEngineBindAt < 1200L) return;
        lastEngineBindAt = now;
        engineBinding = true;
        String[] actions = {ACTION_ENGINE_HYTERA, ACTION_ENGINE_DREAM};
        for (String action : actions) {
            try {
                Intent intent = new Intent(action);
                String pkg = resolveCallPackage(intent);
                if (pkg == null || pkg.isEmpty()) {
                    if ("com.hytera.call".equals(callPackageName) && ACTION_ENGINE_HYTERA.equals(action)) pkg = "com.hytera.call";
                    else if ("com.dream.call".equals(callPackageName) && ACTION_ENGINE_DREAM.equals(action)) pkg = "com.dream.call";
                }
                if (pkg == null || pkg.isEmpty()) continue;
                intent.setPackage(pkg);
                boolean ok = app.bindService(intent, engineConnection, Context.BIND_AUTO_CREATE);
                if (ok) {
                    callPackageName = pkg;
                    log("正在绑定海能达通话引擎: " + pkg + " / " + action);
                    return;
                }
            } catch (Throwable t) {
                log("绑定海能达通话引擎异常: " + action + " / " + t);
            }
        }
        engineBinding = false;
        status("未找到海能达通话引擎，继续绑定 POC 管理器");
        scheduleRetry(3000);
    }

    private String resolveCallPackage(Intent intent) {
        try {
            List<ResolveInfo> list = app.getPackageManager().queryIntentServices(intent, 0);
            if (list == null) return null;
            String fallback = null;
            for (ResolveInfo r : list) {
                if (r == null || r.serviceInfo == null) continue;
                String p = r.serviceInfo.packageName;
                if ("com.dream.call".equals(p)) return p;
                if (fallback == null && p != null && p.matches("com\\.[a-zA-Z0-9]+\\.call")) fallback = p;
            }
            return fallback;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void rebindManagerLater(long delayMs) {
        ui.postDelayed(() -> {
            try { if (managerBound) app.unbindService(connection); } catch (Throwable ignored) {}
            managerBound = false;
            binding = false;
            connected = false;
            callSrv = null;
            pocEx = null;
            ensureBound();
        }, delayMs);
    }

    private void scheduleRetry(long delayMs) {
        ui.removeCallbacks(retry);
        ui.postDelayed(retry, delayMs);
    }

    private final Runnable retry = () -> {
        if (!connected) ensureBound();
    };

    private void handleIncomingCall() {
        status("海能达系统来电事件");
    }

    private void handleChannelButton(boolean down) {
        Listener l = listenerRef.get();
        if (l != null) {
            try { l.onChannelButton(down); } catch (Throwable ignored) {}
        }
    }

    private void handlePtt(boolean down) {
        Listener l = listenerRef.get();
        if (down) {
            synchronized (this) {
                if (hwTx) return;
            }

            boolean accepted = false;
            if (l != null) {
                try { accepted = l.onPtt(true); } catch (Throwable ignored) {}
            }
            if (!accepted) {
                synchronized (this) { hwTx = false; }
                updatePocOnly(false);
                log("PTT DOWN 被 APP 拒绝");
                status("PTT 按下但 APP 未开始发射");
                return;
            }

            synchronized (this) { hwTx = true; }
            updatePocOnly(true);
        } else {
            synchronized (this) { hwTx = false; }
            updatePocOnly(false);
            if (l != null) {
                try { l.onPtt(false); } catch (Throwable ignored) {}
            }
        }
        log("PTT " + (down ? "DOWN" : "UP") + " channel=" + channelName);
        status((down ? "PTT 按下 · " : "PTT 松开 · ") + channelName);
    }

    private void bringMainToFront() {
        pendingPttDown = false;
    }

    private void sendLocal(String action) {
        try {
            Intent i = new Intent(action).setPackage(app.getPackageName());
            app.sendBroadcast(i);
        } catch (Throwable t) {
            log("发送本地 PTT 事件失败: " + t);
        }
    }

    private synchronized void updatePocOnly(boolean active) {
        if (active) {
            if (receiveActive) {
                receiveActive = false;
                receiveSpeaker = "";
                clearNetworkReceiveNative();
            }
            setOfficialLed(LED_TRANSMIT);
            // Do not start or end a native POC voice call here. PDC760 uses
            // type 5 for its visual state; PDC680/PDC690/DREAM uses 8 for
            // "speaking" and 9 for idle. This is presentation only and does
            // not ask the terminal to start its own recorder.
            int txType = isDreamPocFamily() ? 8 : 5;
            setCallingContact(channelName, txType);
            setDefaultContactName(channelName);
            publishNativeDisplay(true, txType, true);
            pocActive = true;
        } else {
            // Visual-only idle state, without starting a native recorder.
            int idleType = isDreamPocFamily() ? 9 : 7;
            setCallingContact("", idleType);
            setDefaultContactName(channelName);
            publishNativeDisplay(false, idleType, true);
            pocActive = false;
            setOfficialLed(LED_IDLE);
        }
    }

    /** Reschedules the timeout that clears the receive indicator after network audio stops. */
    private void scheduleReceiveTimeout(long delayMs) {
        ui.removeCallbacks(receiveTimeout);
        ui.postDelayed(receiveTimeout, Math.max(1L, delayMs));
    }

    /** Updates the native POC receive state only after real network audio arrives. */
    private synchronized void updateNetworkReceive(boolean active, String speaker) {
        if (active) {
            if (hwTx) return;
            lastReceiveAt = System.currentTimeMillis();
            scheduleReceiveTimeout(1800L);
            String who = safe(speaker, "");
            if (receiveActive && who.equals(receiveSpeaker)) return;
            setOfficialLed(LED_RECEIVE);
            receiveActive = true;
            receiveSpeaker = who;
            setOfficialLed(LED_RECEIVE);
            log("网络接收状态：绿灯 mode=" + LED_RECEIVE);
        } else if (receiveActive) {
            ui.removeCallbacks(receiveTimeout);
            receiveActive = false;
            receiveSpeaker = "";
            clearNetworkReceiveNative();
        }
    }

    private synchronized void applyNetworkReceiveNative(String speaker) {
        IBinder call = callSrv;
        IBinder ex = pocEx;
        if (call == null || ex == null) {
            log("网络接收灯等待 POC 服务绑定");
            return;
        }
        String who = safe(speaker, channelName);
        try {
            // On the PDC760, Hytera 3.3.65 uses POCEx transaction 8 with priority 3 and call type 6.
            boolIntIntCall(ex, DESC_POC_EX, 8, true, 3, 6);
            setCallingContact(who, 6);
            setDefaultContactName(channelName);
            publishNativeDisplay(true, 6, true);
            pocActive = true;
            log("网络接收状态已写入终端: " + who + "（绿灯）");
        } catch (Throwable t) {
            log("网络接收灯设置失败: " + shortError(t));
        }
    }

    private synchronized void clearNetworkReceiveNative() {
        setOfficialLed(LED_IDLE);
        pocActive = false;
        log("网络接收状态已清除（绿灯熄灭）");
    }

    /** Clears the previous POC call before displaying the current channel on standby or group change. */
    private synchronized void applyIdleDisplay(boolean force) {
        if (callSrv == null || channelName == null || channelName.trim().isEmpty()) return;
        if (!pocActive && !hwTx) {
            try { boolBoolCall(callSrv, DESC_CALL, 44, false, false); } catch (Throwable ignored) {}
            setCallingContact("", isDreamPocFamily() ? 9 : 7);
            setDefaultContactName(channelName);
        }
        publishNativeDisplay(false, isDreamPocFamily() ? 9 : 7, force);
    }

    private void notifyPocActive(boolean active) {
        IBinder call = callSrv;
        IBinder ex = pocEx;
        if (call == null) return;
        try {
            if (active) {
                boolean allowed = boolIntCall(call, DESC_CALL, 54, 0);
                log("isPocAllowedInitiateCall=" + allowed);
                if (!allowed) {
                    // Continue activation because some PDC760 firmware briefly returns false after binding.
                    log("系统短暂拒绝 POC 优先级，继续尝试激活");
                }
                if (sdkVersion > 1 && ex != null) {
                    boolIntIntCall(ex, DESC_POC_EX, 8, true, 0, 5);
                } else {
                    // The PDC760 reports SDK version 0 and uses transaction 56 for narrowband calls.
                    boolIntPairCall(call, DESC_CALL, 56, true, 0);
                }
            } else {
                // Transaction 44 ends the native POC call. An additional POCEx update with false
                // can leave the call active on some firmware versions.
                boolBoolCall(call, DESC_CALL, 44, false, false);
            }
        } catch (Throwable t) {
            log("设置 POC 通话状态失败: " + t);
        }
    }

    /** PDC760 official status LED: sendControlLed(index=0, operation, color, cycle, on, off). */
    @android.annotation.SuppressLint("WrongConstant")
    private void setOfficialLed(int mode) {
        try {
            Object dsp = app.getSystemService("dsp_service");
            if (dsp == null) return;
            Object common = dsp.getClass().getMethod("getCommonManager").invoke(dsp);
            if (common == null) return;
            int operation = mode == LED_IDLE ? 0 : 1;
            int color = mode == LED_TRANSMIT ? 1 : (mode == LED_RECEIVE ? 2 : 0);
            boolean sent = invokeLed(common, "sendControlLed", 0, operation, color, 0,
                    mode == LED_IDLE ? 0 : 1000, 0);
            if (!sent) {
                sent = invokeLed(common, "HRCPP_Control_LED", 0, operation, color, 0,
                        mode == LED_IDLE ? 0 : 1000, 0, -1);
            }
            log("官方灯控: mode=" + mode + " operation=" + operation + " color=" + color + " sent=" + sent);
        } catch (Throwable t) {
            log("官方灯控失败: " + shortError(t));
        }
    }

    private static boolean invokeLed(Object target, String name, int... args) {
        if (target == null) return false;
        for (java.lang.reflect.Method method : target.getClass().getMethods()) {
            if (!method.getName().equals(name) || method.getParameterTypes().length != args.length) continue;
            try {
                Object[] boxed = new Object[args.length];
                for (int i = 0; i < args.length; i++) boxed[i] = args[i];
                method.invoke(target, boxed);
                return true;
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private void notifyConnected(boolean connectedState) {
        IBinder call = callSrv;
        if (call == null) return;
        try {
            boolCall(call, DESC_CALL, 49, connectedState);
        } catch (Throwable t) {
            log("notifyPocConnected 失败: " + t);
        }
    }

    private void setDefaultContactName(String name) {
        IBinder call = callSrv;
        if (call == null || name == null || name.isEmpty()) return;
        try {
            stringCall(call, DESC_CALL, 51, name);
            log("频道显示更新: " + name);
        } catch (Throwable t) {
            log("setDefaultContactName 失败: " + t);
        }
    }

    private synchronized void publishNativeDisplay(boolean callStatus, int callType) {
        publishNativeDisplay(callStatus, callType, false);
    }

    @android.annotation.SuppressLint("WrongConstant")
    private synchronized void publishNativeDisplay(boolean callStatus, int callType, boolean force) {
        String name = channelName == null ? "" : channelName.trim();
        if (name.isEmpty()) return;
        int status = callStatus ? 1 : 0;
        if (!force && name.equals(lastPocDisplayName) && status == lastPocDisplayStatus && callType == lastPocDisplayType) return;
        lastPocDisplayName = name;
        lastPocDisplayStatus = status;
        lastPocDisplayType = callType;
        try {
            Intent intent = new Intent("com.poc.key");
            intent.putExtra("isPocContact", 1);
            intent.putExtra("pocContactName", name);
            intent.putExtra("pocSpeakerName", callStatus ? name : "");
            intent.putExtra("pocCallStatus", status);
            intent.putExtra("pocCallType", callType);
            intent.putExtra("isEmergencyCall", 0);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            app.sendBroadcast(intent);
            log("POC 顶屏广播: " + name + " status=" + status + " type=" + callType);
            // HytCallManager also sends com.poc.key. Repeat the update after a delay
            // so the system widget displays the current ARCH channel.
            if (force) ui.postDelayed(() -> sendPocBroadcast(name, status, callType), 120L);
        } catch (Throwable t) {
            log("POC 顶屏广播失败: " + t);
        }
        try {
            Object dsp = app.getSystemService("dsp_service");
            if (dsp == null) return;
            Object wb = dsp.getClass().getMethod("getWBManager").invoke(dsp);
            if (wb == null) return;
            java.lang.reflect.Method m = wb.getClass().getMethod(
                    "HRCPP_WB_Broadcast_POCContactInfo", int.class, byte[].class, byte[].class);
            byte[] bytes = name.getBytes(StandardCharsets.UTF_16BE);
            m.invoke(wb, 1, bytes, null);
            log("窄带顶屏频道已写入: " + name);
        } catch (Throwable t) {
            if (!nativeDisplayWarned) {
                nativeDisplayWarned = true;
                log("窄带顶屏写入接口不可用: " + shortError(t));
            }
        }
    }

    private void sendPocBroadcast(String name, int status, int callType) {
        try {
            Intent intent = new Intent("com.poc.key");
            intent.putExtra("isPocContact", 1);
            intent.putExtra("pocContactName", name);
            intent.putExtra("pocSpeakerName", status == 1 ? name : "");
            intent.putExtra("pocCallStatus", status);
            intent.putExtra("pocCallType", callType);
            intent.putExtra("isEmergencyCall", 0);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            app.sendBroadcast(intent);
            log("POC 顶屏广播补发: " + name + " status=" + status + " type=" + callType);
        } catch (Throwable t) {
            log("POC 顶屏广播补发失败: " + t);
        }
    }

    private void setCallingContact(String talking, int type) {
        IBinder ex = pocEx;
        if (ex == null) return;
        try {
            stringStringIntCall(ex, DESC_POC_EX, 1, talking == null ? "" : talking,
                    channelName == null ? "" : channelName, type);
        } catch (Throwable t) {
            log("setCallingContactName 失败: " + t);
        }
    }

    private void sendPocIdentity() {
        try {
            Intent i = new Intent("com.poc.id");
            i.putExtra("pocPackageName", app.getPackageName());
            i.putExtra("pocId", terminalId == null ? "" : terminalId);
            i.putExtra("pocIdName", callsign == null ? "" : callsign);
            app.sendBroadcast(i);
        } catch (Throwable t) {
            log("发送 POC 身份失败: " + t);
        }
    }

    private void setClientVersion() throws RemoteException {
        IBinder ex = pocEx;
        if (ex == null) return;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_POC_EX);
            data.writeInt(13);
            data.writeString("20230608");
            ex.transact(6, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private int querySdkVersion() {
        IBinder ex = pocEx;
        if (ex == null) return -1;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_POC_EX);
            ex.transact(7, data, reply, 0);
            reply.readException();
            return reply.readInt();
        } catch (Throwable ignored) {
            return -1;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private boolean registerCallback() throws RemoteException {
        IBinder ex = pocEx;
        if (ex == null) return false;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESC_POC_EX);
            data.writeStrongBinder(callback);
            data.writeInt(1);
            data.writeString(app.getPackageName());
            ex.transact(4, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static IBinder binderCall(IBinder remote, String desc, int code) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(desc);
            remote.transact(code, data, reply, 0);
            reply.readException();
            return reply.readStrongBinder();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static boolean boolIntCall(IBinder remote, String desc, int code, int value) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(desc);
            data.writeInt(value);
            remote.transact(code, data, reply, 0);
            reply.readException();
            return reply.readInt() != 0;
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static void boolCall(IBinder remote, String desc, int code, boolean value) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(desc);
            data.writeInt(value ? 1 : 0);
            remote.transact(code, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static void boolBoolCall(IBinder remote, String desc, int code, boolean a, boolean b) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(desc);
            data.writeInt(a ? 1 : 0);
            data.writeInt(b ? 1 : 0);
            remote.transact(code, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static void boolIntPairCall(IBinder remote, String desc, int code, boolean a, int b) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(desc);
            data.writeInt(a ? 1 : 0);
            data.writeInt(b);
            remote.transact(code, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static void boolIntIntCall(IBinder remote, String desc, int code, boolean a, int b, int c) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(desc);
            data.writeInt(a ? 1 : 0);
            data.writeInt(b);
            data.writeInt(c);
            remote.transact(code, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static void stringCall(IBinder remote, String desc, int code, String value) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(desc);
            data.writeString(value);
            remote.transact(code, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private static void stringStringIntCall(IBinder remote, String desc, int code, String a, String b, int c) throws RemoteException {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(desc);
            data.writeString(a);
            data.writeString(b);
            data.writeInt(c);
            remote.transact(code, data, reply, 0);
            reply.readException();
        } finally {
            reply.recycle();
            data.recycle();
        }
    }

    private void status(String message) {
        lastStatus.setLength(0);
        lastStatus.append(message);
        Listener l = listenerRef.get();
        if (l != null) {
            try { l.onHyteraStatus(message); } catch (Throwable ignored) {}
        }
    }

    private void log(String message) {
        String line = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date()) + "  " + message;
        Log.i(TAG, message);
        try {
            File f = new File(app.getFilesDir(), "arch-hytera.log");
            if (f.exists() && f.length() > 512 * 1024) {
                File old = new File(app.getFilesDir(), "arch-hytera.log.old");
                if (old.exists()) old.delete();
                f.renameTo(old);
            }
            try (FileOutputStream out = new FileOutputStream(f, true)) {
                out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
            }
            File extDir = app.getExternalFilesDir(null);
            if (extDir != null) {
                if (!extDir.exists()) extDir.mkdirs();
                File ext = new File(extDir, "arch-hytera.log");
                try (FileOutputStream out = new FileOutputStream(ext, true)) {
                    out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (Throwable ignored) {}
    }

    private static String safe(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }

    private static int keyExtra(Intent intent, String key, int fallback) {
        if (intent == null || !intent.hasExtra(key)) return fallback;
        try {
            return intent.getIntExtra(key, fallback);
        } catch (Throwable ignored) {}
        try {
            String value = intent.getStringExtra(key);
            return value == null ? fallback : Integer.parseInt(value.trim());
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static String shortError(Throwable t) {
        if (t == null) return "unknown";
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.getClass().getSimpleName() : m;
    }

    private final class PocCallback extends Binder {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (code == INTERFACE_TRANSACTION) {
                reply.writeString(DESC_CALLBACK);
                return true;
            }
            switch (code) {
                case 2: // incoming platform call
                    data.enforceInterface(DESC_CALLBACK);
                    reply.writeNoException();
                    handleIncomingCall();
                    return true;
                case 3: // call end
                    data.enforceInterface(DESC_CALLBACK);
                    if (hwTx) handlePtt(false);
                    reply.writeNoException();
                    return true;
                case 4: { // PTT down/up
                    data.enforceInterface(DESC_CALLBACK);
                    int rawPtt = data.readInt();
                    // The PDC760 reports 1 for a press and 0 for a release.
                    boolean down = rawPtt != 0;
                    log("POC PTT raw=" + rawPtt + " mappedDown=" + down);
                    reply.writeNoException();
                    handlePtt(down);
                    return true;
                }
                case 5: // top button status
                    data.enforceInterface(DESC_CALLBACK);
                    data.readInt();
                    reply.writeNoException();
                    return true;
                case 6: // channel button: true=pressed, false=released
                    data.enforceInterface(DESC_CALLBACK);
                    boolean down = data.readInt() != 0;
                    reply.writeNoException();
                    handleChannelButton(down);
                    return true;
                case 7: // extra top button
                    data.enforceInterface(DESC_CALLBACK);
                    data.readInt();
                    data.readInt();
                    reply.writeNoException();
                    return true;
                default:
                    return super.onTransact(code, data, reply, flags);
            }
        }
    }
}

