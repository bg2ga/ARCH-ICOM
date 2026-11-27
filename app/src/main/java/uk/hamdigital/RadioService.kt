// Keeps the radio link and the receive audio running while the app is in the background (another app on screen, or the
// screen off): a foreground service with an ongoing "connected to the IC-705" notification. Without it Android - and
// Samsung's background-app control in particular - cuts a background app off the network ("sendto failed: EPERM",
// found on the air 0.8.2) and stops its microphone / USB audio, so the WiFi link dropped as soon as another app was
// opened. Started with the app's screen; stopped when the app is closed.
package uk.hamdigital

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import android.net.wifi.WifiManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class RadioService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var externalPttReceiver: BroadcastReceiver? = null
    private var destroyed = false

    companion object {
        private const val CHANNEL = "radio"           // notification channel
        private const val ID = 1                      // notification id
        @Volatile private var instance: RadioService? = null
        @Volatile private var targetActive = false

        /** Start (or keep) the service - call while the app is on screen (Android allows starting it only then). */
        fun start(ctx: Context) {
            try { ContextCompat.startForegroundService(ctx, Intent(ctx, RadioService::class.java)) }
            catch (e: Exception) { android.util.Log.w("ARCH-ICOM海能达版", "RadioService start failed", e) }
        }

        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, RadioService::class.java)) }

        fun linkTargetChanged(active: Boolean) {
            targetActive = active
            val service = instance ?: return
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (instance !== service || service.destroyed) return@post
                service.updateKeepAliveLocks(active || uk.hamdigital.rig.IcomNet.hasActiveTarget())
            }
        }
    }

    private fun updateKeepAliveLocks(active: Boolean) {
        if (active) acquireKeepAliveLocks() else releaseKeepAliveLocks()
    }

    private fun acquireKeepAliveLocks() {
        if (wakeLock?.isHeld != true) {
            runCatching {
                wakeLock = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ARCH-ICOM海能达版:RadioLink")
                    .apply { setReferenceCounted(false); acquire() }
            }.onFailure { android.util.Log.w("ARCH-ICOM海能达版", "background wake lock failed", it) }
        }
        if (wifiLock?.isHeld != true) {
            runCatching {
                wifiLock = getSystemService(WifiManager::class.java)
                    .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ARCH-ICOM海能达版:RadioWifi")
                    .apply { setReferenceCounted(false); acquire() }
            }.onFailure { android.util.Log.w("ARCH-ICOM海能达版", "background Wi-Fi lock failed", it) }
        }
    }

    private fun releaseKeepAliveLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
    }

    override fun onCreate() {
        super.onCreate()
        if (ExternalPttBroadcasts.isHyteraPlatform()) {
            runCatching {
                val receiver = ExternalPttBroadcastReceiver()
                val filter = IntentFilter().apply { ExternalPttBroadcasts.allActions().forEach(::addAction) }
                ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
                externalPttReceiver = receiver
            }.onFailure { android.util.Log.w("ARCH-ICOM海能达版", "后台 PTT 广播接收器注册失败", it) }
        }
    }

    override fun onDestroy() {
        externalPttReceiver?.let { runCatching { unregisterReceiver(it) } }
        externalPttReceiver = null
        if (!destroyed) {
            uk.hamdigital.core.PttLock.lock()
            uk.hamdigital.audio.AudioIn.shutdown()
            uk.hamdigital.audio.AudioOut.close()
            uk.hamdigital.audio.VoiceTx.stop()
            uk.hamdigital.core.TxControl.stopAll()
            uk.hamdigital.rig.IcomNet.forceUnkey()
        }
        destroyed = true
        releaseKeepAliveLocks()
        if (instance === this) instance = null
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null // (started, not bound)

    /** The app swiped away from the recent apps: log out of the radio (while this service still keeps the network), then stop. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        uk.hamdigital.rig.IcomNet.suppressAutoLogin()
        ArchFloatingPttService.disableFromExit(this)
        uk.hamdigital.core.PttLock.lock()
        uk.hamdigital.audio.VoiceTx.stop()
        uk.hamdigital.core.TxControl.stopAll()           // nothing goes on sending (0.10.4)
        uk.hamdigital.rig.IcomNet.disconnect { stopSelf() }
        super.onTaskRemoved(rootIntent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        instance = this
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "电台连接", NotificationManager.IMPORTANCE_LOW).apply {
                description = "ARCH-ICOM海能达版 正在保持电台连接和接收音频"
            })
        }
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE) // tap: back to the app
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
                .setPriority(NotificationCompat.PRIORITY_LOW)
            .setSmallIcon(R.drawable.ic_launcher_fg).setContentTitle("ARCH-ICOM海能达版")
            .setContentText("正在保持电台连接和接收音频").setContentIntent(open).setOngoing(true).build()
        var type = 0                                  // what the service does in the background (Android 14 asks)
        if (Build.VERSION.SDK_INT >= 29) {
            type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (Build.VERSION.SDK_INT >= 30 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        try { if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, type) else startForeground(ID, n) }
        catch (e: Exception) { android.util.Log.w("ARCH-ICOM海能达版", "RadioService foreground start failed", e); stopSelf() }
        updateKeepAliveLocks(targetActive || uk.hamdigital.rig.IcomNet.hasActiveTarget())
        if (intent == null && !uk.hamdigital.rig.IcomNet.hasActiveTarget() && uk.hamdigital.rig.IcomNet.autoLoginAllowed()) {
            Thread({
                val auto = runBlocking { (application as HamDigitalApp).settings.flow.first().autoConnect }
                if (!auto) { stopSelf(); return@Thread }
                val profile = uk.hamdigital.core.RadioProfiles.active(this)
                if (profile == null || profile.address.isBlank() || profile.user.isBlank() || profile.password.isBlank()) stopSelf()
                else uk.hamdigital.rig.IcomNet.connect(
                    this, profile.address, profile.controlPort, profile.user, profile.password,
                    if (profile.useDefaultPorts) -1 else profile.serialPort,
                    if (profile.useDefaultPorts) -1 else profile.audioPort,
                    powerOn = true,
                    modelId = profile.model,
                )
            }, "radio-profile-resume").start()
        }
        return START_STICKY
    }
}
