package uk.hamdigital.hytera

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.widget.Toast
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import uk.hamdigital.audio.Pdc690AudioFocus

/** Main-thread lifetime of the foreground application, independent of CI-V reconnects. */
internal object Pdc690Hardware {
    val running = MutableStateFlow(false)
    val exclusive = MutableStateFlow(false)
    val keepOnline = MutableStateFlow(true)
    val holdDuringSilence = MutableStateFlow(false)
    val onlineReport = MutableStateFlow("等待读取 DSP 状态")
    fun online() = running.value && exclusive.value && keepOnline.value
    val pauseRoip = MutableStateFlow(false)
    val roipStatus = MutableStateFlow(RoipLease.Result.IDLE.label)
    val status = MutableStateFlow("尚未申请窄带控制")
    private var binding: Binding? = null
    private var app: Application? = null
    private var revision = 0
    private const val PREF = "pdc690_hardware"

    fun open(application: Application) {
        if (!Build.MODEL.equals("PDC690", true)) return
        if (running.value) {
            if (binding == null) applyMode(application)
            else if (exclusive.value && !keepOnline.value) Pdc690AudioFocus.acquire(application)
            return
        }
        app = application
        keepOnline.value = application.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getBoolean("keep_online", true)
        holdDuringSilence.value = application.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getBoolean("hold_during_silence", false)
        exclusive.value = application.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getBoolean("exclusive", true)
        pauseRoip.value = application.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getBoolean("pause_roip", true)
        running.value = true
        applyMode(application)
    }

    fun setExclusive(value: Boolean) {
        val application = app ?: return
        application.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit { putBoolean("exclusive", value) }
        exclusive.value = value
        applyMode(application)
    }

    fun setKeepOnline(value: Boolean) {
        val application = app ?: return
        application.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit { putBoolean("keep_online", value) }
        keepOnline.value = value
        applyMode(application)
    }

    fun setHoldDuringSilence(value: Boolean) {
        val application = app ?: return
        application.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit { putBoolean("hold_during_silence", value) }
        holdDuringSilence.value = value
    }

    fun setPauseRoip(value: Boolean) {
        val application = app ?: return
        application.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit { putBoolean("pause_roip", value) }
        pauseRoip.value = value
        applyMode(application)
    }

    private fun applyMode(application: Application) {
        revision++
        val fallback = exclusive.value && !keepOnline.value
        onlineReport.value = "等待读取 DSP 状态"
        roipStatus.value = if (fallback && pauseRoip.value) "正在检查 ROIP 状态" else "正在检查恢复状态"
        if (fallback) Pdc690AudioFocus.acquire(application) else Pdc690AudioFocus.release()
        status.value = if (fallback) "正在检查窄带状态" else "正在检查恢复状态"
        val previous = binding
        if (previous != null) {
            previous.update()
            return
        }
        val next = Binding()
        binding = next
        val intent = Intent(application, Pdc690NarrowbandService::class.java)
        if (!runCatching { application.bindService(intent, next, Context.BIND_AUTO_CREATE) }.getOrDefault(false)) {
            binding = null
            status.value = "窄带管理服务不可用"
            roipStatus.value = "ROIP 管理服务不可用"
        }
    }

    fun close() {
        val application = app ?: return
        running.value = false
        app = null
        Pdc690AudioFocus.release()
        revision++
        binding?.finish(application)
    }

    private class Binding : ServiceConnection {
        private val main = Handler(Looper.getMainLooper())
        private var server: Messenger? = null
        private var closing: Application? = null
        private val unbind = Runnable {
            val application = closing ?: return@Runnable
            if (binding === this) {
                binding = null
                runCatching { application.unbindService(this) }
            }
            closing = null
        }
        private val replies = Messenger(Handler(Looper.getMainLooper()) { msg ->
            if (msg.sendingUid == Process.myUid() && msg.arg2 == revision && (binding === this || binding == null)) {
                if (msg.what == 3) {
                    unbind.run()
                    return@Handler true
                }
                if (msg.what == 4) {
                    if (online()) onlineReport.value = msg.data.getString("online") ?: "DSP 状态未知"
                    return@Handler true
                }
                if (msg.what == 2) {
                    val state = RoipLease.Result.entries.getOrNull(msg.arg1) ?: return@Handler true
                    roipStatus.value = state.label
                    if (state == RoipLease.Result.HELD || state == RoipLease.Result.PENDING) {
                        app?.let { Toast.makeText(it, state.label, Toast.LENGTH_SHORT).show() }
                    }
                    return@Handler true
                }
                val result = NarrowbandLease.Result.entries.getOrNull(msg.arg1)
                if (result != null) {
                    val announce = status.value != result.label &&
                        (binding === this || result == NarrowbandLease.Result.PENDING)
                    status.value = result.label
                    if (announce) app?.let { Toast.makeText(it, result.label, Toast.LENGTH_SHORT).show() }
                }
            }
            true
        })

        fun finish(application: Application) {
            closing = application
            if (server == null) return unbind.run()
            // Keep the isolated worker bound through a busy call tail. A failed
            // restore also remains journaled in case the system kills both processes.
            main.postDelayed(unbind, 60_000)
            update()
        }

        fun update() {
            if (running.value) {
                main.removeCallbacks(unbind)
                closing = null
            }
            val service = server ?: return
            val flags = networkPolicy(running.value, exclusive.value, keepOnline.value, pauseRoip.value)
            val msg = Message.obtain(null, 1, flags, revision)
            msg.replyTo = replies
            runCatching { service.send(msg) }.onFailure { status.value = "窄带控制请求失败" }
        }

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (binding !== this) return
            server = Messenger(service)
            update()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            server = null
            if (binding === this) {
                status.value = "等待系统恢复窄带服务"
                roipStatus.value = "等待系统恢复 ROIP 服务"
            }
        }

        override fun onBindingDied(name: ComponentName) {
            val application = app ?: return unbind.run()
            if (binding !== this) return
            application.unbindService(this)
            binding = null
            applyMode(application)
        }
    }
}
