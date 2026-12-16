package uk.hamdigital.hytera

import android.app.Service
import android.content.Intent
import android.annotation.SuppressLint
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.util.Log

/**
 * A bound service in a second process so loss of the Activity process also drops
 * the binding. No radio, key callbacks, microphone or network in this process.
 */
class Pdc690NarrowbandService : Service() {
    companion object {
        private const val TAG = "ARCH-NB"
        // Serialize an old instance's final release with a rapid rebind.
        private val worker by lazy {
            Handler(HandlerThread("nb-switch").apply { start() }.looper)
        }
    }

    private var client: Messenger? = null
    private var revision = 0
    private var active = false
    private var observe = false
    private var reader: Pdc690OnlineDsp? = null
    private var lastReport: String? = null
    private var pauseRoip = false
    private var roip: RoipLease? = null
    private var lastRoip: RoipLease.Result? = null
    private var nextNbCheck = 0L
    @Volatile private var newest = 0
    @Volatile private var bound = false
    private var lease: NarrowbandLease? = null
    private val marker by lazy { getSharedPreferences("pdc690_nb_recovery", MODE_PRIVATE) }

    @SuppressLint("UseKtx") // Need the boolean commit result before touching the DSP switch.
    private fun createLease(): NarrowbandLease {
        check(Build.MODEL.equals("PDC690", true) && Build.VERSION.SDK_INT == 29)
        val dsp = checkNotNull(getSystemService("dsp_service"))
        val common = checkNotNull(dsp.javaClass.getMethod("getCommonManager").invoke(dsp))
        val query = common.javaClass.getMethod("getNBNetworkEnable")
        val update = common.javaClass.getMethod("setNBNetworkEnable", Integer.TYPE)
        check(query.returnType == Integer.TYPE)
        return NarrowbandLease(
            read = {
                runCatching { query.invoke(common) as Int }.getOrNull()?.takeIf { it == 0 || it == 1 }
            },
            set = { value ->
                check(value == 1 || (bound && revision == newest))
                check(Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 0)
                update.invoke(common, value)
            },
            remember = { marker.edit().putBoolean("restore", it).commit() },
            waitForAck = { SystemClock.sleep(150) },
            pending = marker.getBoolean("restore", false)
        )
    }

    private fun report(result: NarrowbandLease.Result) {
        runCatching { client?.send(Message.obtain(null, 1, result.ordinal, revision)) }
    }

    private var lastState: NarrowbandLease.Result? = null

    @SuppressLint("UseKtx")
    private fun switchRoip(enable: Boolean, polling: Boolean) {
        val pending = marker.getBoolean("restore_roip", false)
        val result = if (!enable && roip == null && !pending) RoipLease.Result.IDLE else runCatching {
            val control = roip ?: Pdc690RoipDsp(this).let { dsp ->
                RoipLease(dsp::read, { value -> (value == 1 || bound && revision == newest) && dsp.set(value) },
                    { marker.edit().putBoolean("restore_roip", it).commit() },
                    { SystemClock.sleep(150) }, pending).also { roip = it }
            }
            if (enable) control.acquire() else control.release()
        }.getOrElse {
            if (marker.getBoolean("restore_roip", false)) RoipLease.Result.PENDING else RoipLease.Result.UNKNOWN
        }
        if (!enable && roip?.owned == false) roip = null
        if (!polling || lastRoip != result) {
            runCatching { client?.send(Message.obtain(null, 2, result.ordinal, revision)) }
        }
        lastRoip = result
    }

    private fun observeNetworks() {
        val report = runCatching {
            val source = reader ?: Pdc690OnlineDsp(this).also { reader = it }
            val current = source.read()
            current.narrowbandLabel + " · " + current.roipLabel
        }.getOrElse {
            reader = null
            "无法读取 DSP 状态，网络设置未更改"
        }
        if (report != lastReport && revision == newest && bound) {
            val msg = Message.obtain(null, 4, 0, revision)
            msg.data.putString("online", report)
            runCatching { client?.send(msg) }.onSuccess { lastReport = report }
        }
    }

    private fun switch(enabled: Boolean, polling: Boolean = false) {
        active = enabled
        if (observe && bound && !enabled && lease?.owned != true && roip?.owned != true &&
            !marker.getBoolean("restore", false) && !marker.getBoolean("restore_roip", false)) {
            // Observe only after restoring networks paused by an earlier session.
            observeNetworks()
            worker.removeCallbacks(checkState)
            if (bound) worker.postDelayed(checkState, 5_000)
            return
        }
        if (enabled && pauseRoip) switchRoip(true, polling)
        if (enabled && (!bound || revision != newest)) return
        val waiting = enabled && pauseRoip && (lastRoip == RoipLease.Result.WAIT ||
            lastRoip == RoipLease.Result.PENDING || lastRoip == RoipLease.Result.UNKNOWN)
        if (waiting) {
            if (lastState != NarrowbandLease.Result.WAIT) report(NarrowbandLease.Result.WAIT)
            lastState = NarrowbandLease.Result.WAIT
        } else if (!polling || lastState == NarrowbandLease.Result.WAIT ||
            (!enabled && lastState == NarrowbandLease.Result.PENDING) ||
            (enabled && SystemClock.elapsedRealtime() >= nextNbCheck &&
            (lastState == NarrowbandLease.Result.HELD || lastState == NarrowbandLease.Result.OFF))) {
            switchNb(enabled, polling)
            nextNbCheck = SystemClock.elapsedRealtime() + 5_000
        }
        if (!enabled || !pauseRoip) switchRoip(false, polling)
        worker.removeCallbacks(checkState)
        if (observe && bound && !recoveryPending()) observeNetworks()
        if (bound && (enabled || observe || recoveryPending())) {
            worker.postDelayed(checkState, if (lastRoip == RoipLease.Result.WAIT) 1_000 else 5_000)
        } else if (!enabled) {
            runCatching { client?.send(Message.obtain(null, 3, 0, revision)) }
        }
    }

    private fun recoveryPending() = lastRoip == RoipLease.Result.PENDING ||
        lastState == NarrowbandLease.Result.PENDING

    private fun switchNb(enabled: Boolean, polling: Boolean) {
        val result = runCatching {
            val control = lease ?: createLease().also { lease = it }
            if (enabled) control.acquire() else control.release()
        }.getOrElse {
            Log.w(TAG, "DREAM 窄带服务不可用", it)
            if (marker.getBoolean("restore", false)) NarrowbandLease.Result.PENDING
            else NarrowbandLease.Result.UNKNOWN
        }
        if (!polling || result != lastState) report(result)
        lastState = result
    }

    // No reassertion on a refused request. A DSP restart can reset an accepted switch.
    private val checkState = Runnable {
        if (bound) switch(active, polling = true)
    }

    private val commands by lazy {
        Messenger(Handler(Looper.getMainLooper()) { msg ->
            if (bound && msg.what == 1 && msg.sendingUid == Process.myUid() && msg.replyTo != null) {
                val version = msg.arg2
                newest = version
                val flags = msg.arg1
                val reply = msg.replyTo
                worker.post {
                    if (bound && newest == version) {
                        client = reply
                        revision = version
                        observe = flags == OBSERVE_NETWORKS
                        lastReport = null
                        pauseRoip = flags and 2 != 0
                        switch(flags and 1 != 0)
                    }
                }
            }
            true
        })
    }

    override fun onBind(intent: Intent): IBinder {
        bound = true
        return commands.binder
    }

    override fun onUnbind(intent: Intent): Boolean {
        bound = false
        worker.post {
            observe = false
            reader = null
            switch(false)
            if (lease?.owned == true) switchNb(false, false)
            if (lastRoip == RoipLease.Result.PENDING) {
                SystemClock.sleep(500)
                switchRoip(false, false)
            }
            client = null
            lease = null
            roip = null
        }
        return false
    }
}
