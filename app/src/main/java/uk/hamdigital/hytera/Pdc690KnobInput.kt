package uk.hamdigital.hytera

import android.app.Application
import android.database.ContentObserver
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import uk.hamdigital.HamDigitalApp
import uk.hamdigital.core.RigModel
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.IcomNet
import uk.hamdigital.rig.LocalChannelDial
import uk.hamdigital.rig.RigState

/** DREAM persists the last turn in each direction, including across registrations. */
internal class Pdc690KnobStamp(private var last: Long) {
    fun accept(value: Long, route: Int): Boolean {
        if (value <= last) return false
        last = value // consume native turns too, so a route change cannot replay them
        return route == 2
    }
}

internal fun knobCanTune(rig: RigState, ready: Boolean) =
    ready && rig.link == RigState.Link.CONNECTED && rig.freqHz > 0L &&
        !rig.tx && !rig.txRequested && !rig.vfoSwitching

internal fun knobTarget(model: RigModel, hz: Long, deltaHz: Int): Long? =
    (hz + deltaHz).coerceIn(model.minHz, model.maxHz).takeIf { it != hz && model.canReceive(it) }

// DREAM's private 16/17 codes mean 9 and * in an Android Activity.
internal fun knobChannelUp(keyCode: Int): Boolean? = when (keyCode) {
    KeyEvent.KEYCODE_CHANNEL_UP -> true
    KeyEvent.KEYCODE_CHANNEL_DOWN -> false
    else -> null
}

internal class Pdc690KnobInput(
    private val app: Application,
    private val conventionalChannel: () -> KnobChannel?,
) {
    companion object {
        private const val UP = "channel_key_up"
        private const val DOWN = "channel_key_down"
        private const val ROUTE = "dream_call_register_key_channel"
        private const val CONFLICT = "检测到窄带频道变化，已暂停旋钮调谐。请检查系统频道。"
        private const val OFF = "旋钮未接管"
        val status = MutableStateFlow(OFF)
        val multiplier = MutableStateFlow(1)
    }

    @Volatile private var current: Session? = null

    @Synchronized fun start() {
        if (current != null) return
        val session = Session()
        current = session
        session.start()
    }

    @Synchronized fun close() {
        val session = current ?: return
        current = null
        session.close()
        status.value = OFF
        multiplier.value = 1
    }

    fun turn(source: Pdc690Knob.Source, up: Boolean) { current?.turn(source, up) }

    fun activity(event: KeyEvent): Boolean {
        val session = current ?: return false
        val up = knobChannelUp(event.keyCode) ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            session.turn(Pdc690Knob.Source.ACTIVITY, up)
        }
        return true
    }

    private inner class Session {
        private val knob = Pdc690Knob()
        private val autoTs = Pdc690AutoTs()
        private var connectionId = 0
        private var dialGeneration = -1L
        private var clearBoost: Job? = null
        private val assignment = Pdc690KnobRoute()
        private val generation = java.util.concurrent.atomic.AtomicLong()
        private val scope = CoroutineScope(Dispatchers.IO)
        private val events = Channel<suspend () -> Unit>(Channel.UNLIMITED)
        private val resolver = app.contentResolver
        private val stamps = mutableMapOf<String, Pdc690KnobStamp>()
        private val observer = object : ContentObserver(null) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                when (val name = uri?.lastPathSegment) {
                    UP, DOWN -> turn(Pdc690Knob.Source.SETTINGS, name == UP)
                    ROUTE -> {
                        generation.incrementAndGet()
                        enqueue { showMode() }
                    }
                }
            }
        }

        fun start() {
            scope.launch {
                try {
                    // An event alone does not prove that DREAM has taken over native channel selection.
                    runCatching {
                        for (name in listOf(UP, DOWN, ROUTE)) {
                            if (name != ROUTE) stamps[name] = Pdc690KnobStamp(stamp(name))
                            resolver.registerContentObserver(Settings.System.getUriFor(name), false, observer)
                        }
                        showMode()
                    }.onFailure {
                        Log.w("ARCH-PDC690", "旋钮设置监听不可用", it)
                        report("旋钮 · 无法核对系统分配")
                    }
                    for (event in events) {
                        if (current !== this@Session) break
                        try {
                            event()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            autoTs.reset()
                            Log.w("ARCH-PDC690", "旋钮调节失败", e)
                            report("旋钮调节失败")
                        }
                    }
                } finally {
                    runCatching { resolver.unregisterContentObserver(observer) }
                }
            }
        }

        fun close() {
            knob.close()
            scope.cancel()
            events.cancel()
        }

        // Timestamp before queueing. Slow Settings/USB calls must not change mirror matching.
        @Synchronized private fun enqueue(action: suspend (Long) -> Unit) {
            val at = SystemClock.elapsedRealtime()
            events.trySend { action(at) }
        }

        private fun stamp(name: String) = Settings.System.getLong(resolver, name, 0L)
        private fun route() = Settings.System.getInt(resolver, ROUTE, 0)
        private fun showMode() {
            autoTs.reset()
            val route = route()
            assignment.observe(route, if (route == 2) conventionalChannel() else null)
            report(when {
                route == 1 -> "旋钮 · 当前由系统控制，转动可能切换窄带频道"
                route != 2 -> "旋钮 · 等待系统分配"
                assignment.conflict -> CONFLICT
                else -> "旋钮 · 系统已分配频道键"
            })
        }

        fun turn(source: Pdc690Knob.Source, up: Boolean) {
            val epoch = generation.get()
            val ticket = Ic705.localChannels.generation
            val initial = Ic705.state.value
            val connection = IcomNet.rig
            val model = Ic705.model.value
            val allowed = knobCanTune(initial, IcomNet.radioStateReady())
            enqueue { at ->
                val routeAtRead = route()
                if (source == Pdc690Knob.Source.SETTINGS) {
                    val name = if (up) UP else DOWN
                    if (stamps[name]?.accept(stamp(name), routeAtRead) != true) return@enqueue
                }
                val assigned = routeAtRead == 2 && epoch == generation.get()
                if (!assigned || !allowed) autoTs.reset()
                when (knob.rotate(source, up, at, allowed && assigned)) {
                    Pdc690Knob.Action.IGNORE -> if (assigned && !allowed) report("旋钮 · 暂时无法调谐")
                    Pdc690Knob.Action.TUNE_UP, Pdc690Knob.Action.TUNE_DOWN -> {
                        val settings = (app as HamDigitalApp).settings.flow.first()
                        // Give the DSP cache time to reflect a concurrent native channel change.
                        // Use the original event time so rapid turns do not stack delays.
                        val wait = at + 80L - SystemClock.elapsedRealtime()
                        if (wait > 0) delay(wait)
                        if (epoch != generation.get() || current !== this) return@enqueue
                        if (!assignment.allow(route(), conventionalChannel())) {
                            autoTs.reset()
                            if (assignment.conflict) {
                                Log.w("ARCH-PDC690", "旋钮分配期间窄带频道发生变化")
                                report(CONFLICT)
                            } else report("旋钮 · 暂未确认系统分配")
                            return@enqueue
                        }
                        // Resolve the preceding detent here. A delayed CI-V read may have
                        // overwritten freqHz while Ic705 still has a newer request pending.
                        val rig = Ic705.state.value
                        if (current !== this || epoch != generation.get() || !knobCanTune(rig, IcomNet.radioStateReady()) ||
                            rig.selectedVfo != initial.selectedVfo || rig.mainSub != initial.mainSub ||
                            IcomNet.rig !== connection || model.id != Ic705.model.value.id
                        ) {
                            autoTs.reset()
                            return@enqueue
                        }
                        val id = System.identityHashCode(connection)
                        if (id != connectionId || dialGeneration != ticket) autoTs.reset()
                        connectionId = id
                        dialGeneration = ticket
                        val result = Ic705.localChannels.turn(ticket, up) {
                            val step = settings.frequencyStepHz
                            val move = autoTs.next(model, rig, Ic705.tuningBaseHz(rig), step, settings.knobAutoTs, up, at)
                            when {
                                move == null -> report("旋钮 · 已到频段边界")
                                Ic705.setFrequency(move.targetHz) -> report("旋钮 · 调频 $step Hz/格", move.multiplier)
                                else -> {
                                    autoTs.reset()
                                    report("旋钮 · 暂时无法调谐")
                                }
                            }
                        }
                        when (result) {
                            LocalChannelDial.Result.CHANNEL -> report("旋钮 · 按 MEM 列表顺序切换频道")
                            LocalChannelDial.Result.NO_OTHER -> report("旋钮 · 当前 MEM 列表只有一个可用频道")
                            LocalChannelDial.Result.UNAVAILABLE -> report("旋钮 · 当前 MEM 列表暂无可切换的频道")
                            else -> Unit
                        }
                    }
                }
            }
        }

        private fun report(text: String, factor: Int = 1) {
            synchronized(this@Pdc690KnobInput) {
                if (current !== this) return
                clearBoost?.cancel()
                multiplier.value = factor
                status.value = if (factor == 1) text else "$text ×$factor"
                if (factor > 1) clearBoost = scope.launch {
                    delay(Pdc690AutoTs.CONTINUOUS_MS + 40L)
                    synchronized(this@Pdc690KnobInput) {
                        if (current === this@Session && clearBoost === coroutineContext[Job]) {
                            multiplier.value = 1
                            status.value = text
                        }
                    }
                }
            }
        }
    }
}
