package uk.hamdigital.audio

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import uk.hamdigital.rig.Ic705

/** DREAM can redirect media both before a call ends and after the service returns. */
internal class Pdc690RoutePolicy {
    enum class Action { KEEP, SELECT, RESELECT, RELEASE }

    private var retryAt = 0L
    private var retries = 0
    private var lastTarget: Int? = null

    fun blocked(mode: Int, actual: Int?, native: Boolean = false, network: Boolean = false) =
        mode != AudioManager.MODE_NORMAL || Pdc690Accessories.radioUsb(actual, network) ||
        actual == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE || actual == AudioDeviceInfo.TYPE_TELEPHONY ||
        (!native && (actual == null || actual == AudioDeviceInfo.TYPE_UNKNOWN))

    fun decide(now: Long, mode: Int, actual: AudioPort?, target: AudioPort?, preferredId: Int?,
               receiving: Boolean = false): Action {
        val wanted = target.takeIf { mode == AudioManager.MODE_NORMAL }
        if (lastTarget != wanted?.id) {
            lastTarget = wanted?.id
            retryAt = 0
            retries = 0
        }
        if (wanted == null) return if (preferredId != null) Action.RELEASE else Action.KEEP
        val preferred = preferredId == wanted.id
        if (preferred && (actual == wanted || (wanted.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER &&
            actual?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE))) {
            retries = 0
            return Action.KEEP
        }
        // A track may have no route until it consumes its first frames. Repeated
        // preference changes invalidate the direct output on this firmware.
        if (now < retryAt || (preferred && actual == null && !receiving)) return Action.KEEP
        retryAt = now + when (retries) {
            0 -> 750L
            1 -> 3_000L
            else -> 30_000L
        }
        retries++
        return if (preferred) Action.RESELECT else Action.SELECT
    }
}

/** One guard per receive track. Keep device queries off the PCM writer. */
internal class Pdc690PlaybackRoute(private val audio: AudioManager, private val track: AudioTrack) :
    AudioDeviceCallback(), AudioRouting.OnRoutingChangedListener {
    private val policy = Pdc690RoutePolicy()
    private val thread = HandlerThread("Pdc690PlaybackRoute")
    private val handler by lazy { Handler(thread.looper) }
    private val checkRoute = Runnable { refresh() }
    private var closed = false
    private val volumeLock = Any()
    private var blocked = true
    @Volatile var nativePort: Pdc690Accessories.Native? = null
        private set

    // Serialize volume changes with the final mute decision, never with device discovery.
    fun muteForWrite(squelched: Boolean): Boolean = synchronized(volumeLock) {
        val muted = blocked || squelched
        runCatching { track.setVolume(if (muted) 0f else 1f) }
        muted
    }

    private fun setBlocked(value: Boolean) = synchronized(volumeLock) {
        blocked = value
        if (value) runCatching { track.setVolume(0f) }
    }

    @Synchronized
    fun invalidate() {
        setBlocked(true)
    }

    fun start() {
        thread.start()
        // Choose the initial output before play(), even if the default is the earpiece.
        refresh(opening = true)
        audio.registerAudioDeviceCallback(this, handler)
        track.addOnRoutingChangedListener(this, handler)
    }

    @Synchronized
    fun recheck() {
        if (closed) return
        handler.removeCallbacks(checkRoute)
        handler.post(checkRoute)
    }

    override fun onRoutingChanged(router: AudioRouting) = recheck()
    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = recheck()
    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = recheck()

    @Synchronized
    private fun refresh(opening: Boolean = false) {
        if (closed || (!opening && track.playState != AudioTrack.PLAYSTATE_PLAYING)) return
        try {
            val mode = audio.mode
            val actual = track.routedDevice?.let { AudioPort(it.id, it.type) }
            val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val native = Pdc690Accessories.nativePort(audio, outputs)
            nativePort = native
            val network = Ic705.net
            setBlocked(policy.blocked(mode, actual?.type, native != null, network))
            val target = Pdc690Accessories.output(outputs.map { AudioPort(it.id, it.type) }, actual, native,
                network, Pdc690Accessories.scoActive(audio, outputs))
            val now = SystemClock.elapsedRealtime()
            val last = AudioOut.lastWriteMs
            val action = policy.decide(now, mode, actual, target, track.preferredDevice?.id,
                receiving = last >= 0 && now - last in 0L..1_500L)
            when (action) {
                Pdc690RoutePolicy.Action.KEEP -> Unit
                Pdc690RoutePolicy.Action.RELEASE -> track.setPreferredDevice(null)
                Pdc690RoutePolicy.Action.SELECT, Pdc690RoutePolicy.Action.RESELECT -> {
                    val device = outputs.first { it.id == target?.id }
                    if (action == Pdc690RoutePolicy.Action.RESELECT) track.setPreferredDevice(null)
                    if (!track.setPreferredDevice(device)) {
                        track.setPreferredDevice(null)
                        Log.w("AudioOut", "系统未接受首选播放设备，已恢复系统选路")
                    }
                }
            }
        } catch (failure: RuntimeException) {
            setBlocked(true)
            Log.w("AudioOut", "无法确认接收音频路由", failure)
        }
        // Android 10 does not report all phone mode or delayed vendor policy changes.
        if (!opening) {
            handler.removeCallbacks(checkRoute)
            handler.postDelayed(checkRoute, 750L)
        }
    }

    @Synchronized
    fun close() {
        closed = true
        runCatching { audio.unregisterAudioDeviceCallback(this) }
        runCatching { track.removeOnRoutingChangedListener(this) }
        thread.quit()
    }
}
