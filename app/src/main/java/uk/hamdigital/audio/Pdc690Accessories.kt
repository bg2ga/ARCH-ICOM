package uk.hamdigital.audio

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioDeviceInfo.*
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Build
import android.os.Handler
import android.os.Looper
import uk.hamdigital.hytera.dreamProperty
import uk.hamdigital.rig.Ic705

internal data class AudioPort(val id: Int, val type: Int)

/** DREAM exposes its shoulder microphones through audio policy but may omit them
 * from AudioManager.getDevices(). Leave both directions to the vendor in that case. */
internal object Pdc690Accessories {
    enum class Native(val label: String) {
        WIRED("有线手咪"), BT_SHOULDER("蓝牙手咪"), BT("原厂蓝牙")
    }

    private fun property(key: String) = runCatching { dreamProperty(key) }.getOrNull()

    private val dream by lazy {
        Build.MODEL == "PDC690" && Build.VERSION.SDK_INT == 29 &&
            property("ro.build.dream.version") == "V4.6.13.011.01.5504"
    }

    fun nativePort(wired: Boolean, btShoulder: Boolean, bt: Boolean, wiredDetected: Boolean,
                   visibleHeadset: Boolean): Native? = when {
        wired || (wiredDetected && !visibleHeadset) -> Native.WIRED
        btShoulder -> Native.BT_SHOULDER
        bt -> Native.BT
        else -> null
    }

    @Suppress("DEPRECATION")
    fun nativePort(audio: AudioManager, outputs: Array<AudioDeviceInfo>): Native? {
        if (!dream) return null
        // This firmware includes the private wired shoulder port in the headset query.
        return nativePort(
            property("sys.drm.wired_shoulder") == "1",
            property("sys.drm.cpld.bt_shoulder") == "1",
            property("sys.drm.cpld.bt") == "1",
            runCatching { audio.isWiredHeadsetOn }.getOrDefault(false),
            outputs.any {
                when (it.type) {
                    TYPE_WIRED_HEADSET, TYPE_WIRED_HEADPHONES, TYPE_USB_HEADSET -> true
                    else -> false
                }
            }
        )
    }

    // Pairing can publish SCO ports before a voice link exists.
    @Suppress("DEPRECATION")
    fun scoActive(audio: AudioManager, ports: Array<AudioDeviceInfo>) =
        ports.any { it.type == TYPE_BLUETOOTH_SCO } && runCatching { audio.isBluetoothScoOn }.getOrDefault(false)

    fun radioUsb(type: Int?, network: Boolean) = when (type) {
        TYPE_USB_DEVICE -> true
        TYPE_USB_HEADSET -> !network
        else -> false
    }

    private inline fun choose(ports: List<AudioPort>, active: AudioPort?, rank: (Int) -> Int?): AudioPort? {
        var best: AudioPort? = null
        var priority = Int.MAX_VALUE
        for (port in ports) {
            val candidate = rank(port.type) ?: continue
            if (candidate < priority || (candidate == priority && port == active)) {
                best = port
                priority = candidate
            }
        }
        return best
    }

    fun output(ports: List<AudioPort>, actual: AudioPort?, native: Native?, network: Boolean,
               scoActive: Boolean = false): AudioPort? {
        if (native != null) return null
        return choose(ports, actual) { type ->
            when (type) {
                TYPE_WIRED_HEADSET, TYPE_WIRED_HEADPHONES -> 0
                TYPE_USB_HEADSET -> if (network) 1 else null
                TYPE_BLUETOOTH_A2DP, TYPE_BLE_HEADSET, TYPE_BLE_SPEAKER, TYPE_HEARING_AID -> 2
                TYPE_BLUETOOTH_SCO -> if (scoActive || actual?.type == type) 3 else null
                TYPE_USB_ACCESSORY, TYPE_HDMI, TYPE_HDMI_ARC, TYPE_LINE_ANALOG -> if (actual?.type == type) 4 else null
                TYPE_BUILTIN_SPEAKER -> 5
                else -> null
            }
        }
    }

    fun input(ports: List<AudioPort>, native: Native?, network: Boolean, scoActive: Boolean = false,
              mode: Int = AudioManager.MODE_NORMAL): AudioPort? {
        if (native != null || mode != AudioManager.MODE_NORMAL) return null
        val reserveUsb = ports.any { radioUsb(it.type, network) }
        return choose(ports, null) { type ->
            when (type) {
                TYPE_WIRED_HEADSET -> 0
                TYPE_USB_HEADSET -> if (network) 1 else null
                TYPE_BLE_HEADSET -> 2
                TYPE_BLUETOOTH_SCO -> if (scoActive) 3 else null
                TYPE_BUILTIN_MIC -> if (reserveUsb) 4 else null
                else -> null
            }
        }
    }
}

/** Follow accessory input changes only while a voice capture owns the recorder. */
internal class Pdc690MicRoute(private val audio: AudioManager, private val record: AudioRecord) :
    AudioDeviceCallback() {
    private val handler = Handler(Looper.getMainLooper())
    private val update = Runnable { refresh() }
    private var closed = false

    fun start() {
        refresh()
        runCatching { audio.registerAudioDeviceCallback(this, handler) }
    }

    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()

    @Synchronized
    private fun refresh() {
        if (closed) return
        runCatching {
            val outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val native = Pdc690Accessories.nativePort(audio, outputs)
            val inputs = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
            val target = Pdc690Accessories.input(inputs.map { AudioPort(it.id, it.type) }, native, Ic705.net,
                Pdc690Accessories.scoActive(audio, inputs), audio.mode)
            val device = inputs.firstOrNull { it.id == target?.id }
            if (record.preferredDevice?.id != device?.id && !record.setPreferredDevice(device)) {
                record.setPreferredDevice(null)
            }
        }
        // A native shoulder microphone may not generate a public device callback.
        handler.removeCallbacks(update)
        handler.postDelayed(update, 750L)
    }

    @Synchronized
    fun close() {
        closed = true
        handler.removeCallbacks(update)
        runCatching { audio.unregisterAudioDeviceCallback(this) }
    }
}
