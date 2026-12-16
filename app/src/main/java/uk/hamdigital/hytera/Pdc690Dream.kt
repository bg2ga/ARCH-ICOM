package uk.hamdigital.hytera

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import uk.hamdigital.ExternalPtt
import uk.hamdigital.audio.AudioIn
import uk.hamdigital.audio.AudioOut
import uk.hamdigital.audio.Transmitter
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.RigState

/** The application owns the keys. A CI-V link owns only its display and RX/TX indication. */
internal object Pdc690Dream {
    private const val TAG = "ARCH-PDC690"
    private const val PACKAGE = "com.dream.call"
    private const val ACTION = "com.dream.service.3RD_PARTY_CALL_MANAGER_SERVICE"
    private const val MANAGER = "com.dream.call.service.IDrmCallManagerService"
    private const val CALL = "com.dream.callapi.IDrmCallSrvApi"
    private const val POC = "com.dream.callapi.IPocCallSrvApiEx"
    private const val LISTENER = "com.dream.callapi.IPocCallSrvListener"
    private const val KEYS = "com.dream.call.listener.IDrmKeyEvent"
    val status = MutableStateFlow("等待电台连接")
    val reception = MutableStateFlow("等待网络音频")
    @Volatile private var knobInput: Pdc690KnobInput? = null
    fun activity(event: KeyEvent): Boolean = knobInput?.activity(event) == true

    suspend fun followRadio(app: Application) = withContext(Dispatchers.IO) {
        val radio = Ic705.state.map { it.link == RigState.Link.CONNECTED }.distinctUntilChanged()
        combine(Pdc690Hardware.running, Pdc690Hardware.exclusive, radio) { open, exclusive, connected ->
            if (Build.MODEL.equals("PDC690", true)) open && (exclusive || connected) else connected
        }.distinctUntilChanged().collectLatest { active ->
            if (!active) {
                status.value = "等待电台连接"
                return@collectLatest
            }
            while (currentCoroutineContext().isActive) {
                val session = Session(app)
                try {
                    session.open()
                    // CI-V state can remain identical throughout an entire reception.
                    while (session.live && currentCoroutineContext().isActive) {
                        val rig = Ic705.state.value
                        session.syncKeys(ExternalPtt.physicalKeysEnabled())
                        session.updateDisplay(rig)
                        delay(100)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    Log.w(TAG, "DREAM 服务连接或状态更新失败", failure)
                } finally {
                    session.close()
                }
                status.value = "等待 DREAM 服务恢复"
                delay(3_000)
            }
        }
    }

    private class Session(private val app: Application) : ServiceConnection, DreamDisplay {
        private var display: Pdc690Display? = null
        private var receiver = Pdc690Listening()
        private val monitoring by lazy { runCatching { Pdc690OnlineDsp(app) }.getOrNull() }
        private var since = 0L
        private val knob = Pdc690KnobInput(app) {
            val dsp = monitoring
            if (dsp == null) KnobChannel.NotApplicable else dsp.conventionalChannel()
        }
        private val manager = CompletableDeferred<IBinder>()
        private lateinit var target: ComponentName
        @Volatile private var uid = -1
        @Volatile var live = false
            private set
        private var bound = false
        private var legacy: IBinder? = null
        private var extended: IBinder? = null
        @Volatile private var registered = false
        private var listening = false
        private var keys = false

        fun updateDisplay(rig: RigState) {
            if (rig.link != RigState.Link.CONNECTED) {
                display?.close()
                display = null
                if (receiver.active) receiver = Pdc690Listening()
                reception.value = "等待电台连接"
                return
            }
            val panel = display ?: Pdc690Display(this).also {
                display = it
                since = SystemClock.elapsedRealtime()
            }
            // Sample the clock last. A concurrently published frame must not appear to be in the future.
            val signal = AudioIn.lastNetworkSignalMs.takeIf { it >= since } ?: -1L
            val frame = AudioIn.lastNetworkFrameMs
            val output = AudioOut.lastWriteMs
            val now = SystemClock.elapsedRealtime()
            val tx = rig.tx || Transmitter.on.value
            val online = Pdc690Hardware.online()
            val hold = Pdc690Hardware.holdDuringSilence.value
            val active = receiver.update(now, since, tx, online && AudioIn.running && AudioIn.wifi,
                frame, output, signal, hold) {
                val source = monitoring
                when {
                    source == null -> { reception.value = "无法读取 DSP 状态，未申请接收会话"; false }
                    !listening || !source.idleForReception() -> { reception.value = "等待系统空闲"; false }
                    else -> true
                }
            }
            panel.update(rig.freqHz, tx, signal, now, if (online) active else null)
            if (online && !active) {
                if (tx || !AudioIn.running || !AudioIn.wifi || now - output >= 1_500 ||
                    now - frame >= 1_500) reception.value = "等待网络音频"
                else if (!hold && (signal < since || now - signal >= RX_HOLD_MS)) reception.value = "静噪 · 接收会话空闲"
            }
        }

        suspend fun open() {
            val intent = Intent(ACTION).setPackage(PACKAGE)
            val info = checkNotNull(app.packageManager.resolveService(intent, 0)?.serviceInfo)
            check(info.packageName == PACKAGE && info.exported && info.enabled)
            val systemFlags = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
            check(info.applicationInfo.flags and systemFlags != 0)
            uid = info.applicationInfo.uid
            target = ComponentName(PACKAGE, info.name)
            bound = app.bindService(intent.setComponent(target), this, Context.BIND_AUTO_CREATE)
            check(bound)
            val service = checkNotNull(withTimeoutOrNull(8_000L) { manager.await() })
            check(service.interfaceDescriptor == MANAGER)
            val call = service.child(3, CALL)
            legacy = call
            val poc = service.child(6, POC)
            extended = poc
            poc.request(POC, 6) { writeInt(13); writeString("20230608") }
            status.value = "DREAM 服务已连接"
        }

        fun syncKeys(enabled: Boolean) {
            val observe = Pdc690Hardware.online()
            if (registered == enabled && (enabled || listening == observe)) return
            if (!enabled) {
                if (registered || !observe) unregisterKeys(keepListener = observe)
                if (!observe || listening) return
            }
            val call = checkNotNull(legacy)
            val poc = checkNotNull(extended)
            var pocOk = listening
            if (!listening) listening = runCatching {
                poc.request(POC, 4, read = { pocOk = readInt() != 0 }) {
                    writeStrongBinder(callback); writeInt(1); writeString(app.packageName)
                }
            }.onFailure { Log.w(TAG, "PoC 监听注册失败", it) }.isSuccess
            if (!enabled) {
                check(listening)
                status.value = "DREAM 已连接 · 仅接收监听"
                return
            }
            keys = runCatching {
                // 5504 returns whether HashMap.put replaced an entry. A first insert returns false.
                call.request(CALL, 28) {
                    writeIntArray(intArrayOf(284, 16, 17)); writeStrongBinder(keyCallback)
                }
            }.onFailure { Log.w(TAG, "DREAM 按键监听注册失败", it) }.isSuccess
            check(live)
            call.request(CALL, 49) { writeInt(1) }
            registered = true
            knob.start()
            knobInput = knob
            status.value = "DREAM 已连接 · PoC ${if (pocOk) "已注册" else "未确认"} · 按键监听${if (keys) "已提交" else "失败"}"
        }

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            if (name == target && !manager.isCompleted) {
                live = true
                manager.complete(service)
            }
        }

        override fun onBindingDied(name: ComponentName) = onServiceDisconnected(name)
        override fun onNullBinding(name: ComponentName) = onServiceDisconnected(name)
        override fun onServiceDisconnected(name: ComponentName) {
            live = false
            manager.completeExceptionally(IllegalStateException("DREAM disconnected"))
        }

        private fun unregisterKeys(keepListener: Boolean = false) {
            val owned = registered
            registered = false
            if (knobInput === knob) knobInput = null
            knob.close()
            if (owned) runCatching { legacy?.request(CALL, 49) { writeInt(0) } }
            if (keys) runCatching { legacy?.request(CALL, 29) { writeStrongBinder(keyCallback) } }
            if (!keepListener && listening) runCatching { extended?.request(POC, 5) { writeStrongBinder(callback) } }
            status.value = "DREAM 实体键已释放"
            if (!keepListener) listening = false
            keys = false
        }

        fun close() {
            live = false
            manager.cancel()
            runCatching { display?.close() }
            reception.value = "接收会话已释放"
            unregisterKeys()
            if (bound) runCatching { app.unbindService(this) }
        }

        override fun channel(text: String) {
            checkNotNull(legacy).request(CALL, 51) { writeString(text) }
        }

        override fun call(active: Boolean, type: Int) {
            checkNotNull(extended).request(POC, 8) {
                writeInt(if (active) 1 else 0)
                writeInt(0)
                writeInt(type)
            }
            AudioOut.checkPlaybackRoute()
            reception.value = if (active && type == 6) "已向 DREAM 上报接收" else "未占用接收会话"
        }

        override fun contact(text: String, type: Int) {
            checkNotNull(extended).request(POC, 1) {
                writeString(text)
                writeString(text)
                writeInt(type)
            }
        }

        private val callback = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code == IBinder.INTERFACE_TRANSACTION) {
                    reply?.writeString(LISTENER)
                    return true
                }
                if (code !in 1..7) return super.onTransact(code, data, reply, flags)
                data.enforceInterface(LISTENER)
                if (Binder.getCallingUid() != uid) return false
                // 2 and 3 describe calls. Neither is a key or a Binder disconnect.
                if (live && registered && data.dataAvail() >= 4) when (code) {
                    4 -> Pdc690Keys.submit(data.readInt() != 0) { live && registered }
                    // #5 is the separate top key. The DSP switches the knob itself (113).
                    6 -> knob.turn(Pdc690Knob.Source.POC, data.readInt() != 0)
                }
                reply?.writeNoException()
                return true
            }
        }

        private val keyCallback = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code == IBinder.INTERFACE_TRANSACTION) {
                    reply?.writeString(KEYS)
                    return true
                }
                if (code != 1) return super.onTransact(code, data, reply, flags)
                data.enforceInterface(KEYS)
                if (Binder.getCallingUid() != uid) return false
                val key = if (data.readInt() != 0) KeyEvent.CREATOR.createFromParcel(data) else null
                if (live && registered && key != null && key.keyCode == 284) {
                    when (key.action) {
                        KeyEvent.ACTION_DOWN -> if (key.repeatCount == 0) Pdc690Keys.submit(true) { live && registered }
                        KeyEvent.ACTION_UP -> Pdc690Keys.submit(false)
                    }
                }
                // DrmCallSrvListenerWrapper passes the raw operation as KeyEvent.action.
                if (live && registered && key != null && key.repeatCount == 0) {
                    dspChannelUp(key.keyCode, key.action)?.let { knob.turn(Pdc690Knob.Source.KEY, it) }
                }
                reply?.writeNoException()
                reply?.writeInt(1)
                return true
            }
        }
    }

    private fun IBinder.child(code: Int, descriptor: String): IBinder {
        var result: IBinder? = null
        request(MANAGER, code, read = { result = readStrongBinder() })
        return checkNotNull(result).also { check(it.interfaceDescriptor == descriptor) }
    }

    private fun IBinder.request(
        descriptor: String, code: Int,
        read: Parcel.() -> Unit = {}, write: Parcel.() -> Unit = {},
    ) {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(descriptor)
            write(data)
            check(transact(code, data, reply, 0))
            reply.readException()
            read(reply)
        } finally {
            reply.recycle()
            data.recycle()
        }
    }
}
