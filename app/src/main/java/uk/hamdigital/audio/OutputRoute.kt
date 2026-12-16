package uk.hamdigital.audio

import android.media.AudioDeviceInfo

/** Only device type constants are used here. No device identifiers are retained. */
internal object OutputRoute {
    fun describe(type: Int?, sampleRate: Int?, nativeLabel: String? = null): String {
        val device = when (type) {
            null, AudioDeviceInfo.TYPE_UNKNOWN -> nativeLabel?.let { "$it · 系统选路" } ?: "输出路由未知"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "听筒"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "内置扬声器"
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "有线耳机"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "蓝牙媒体（A2DP）"
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "蓝牙通话（SCO）"
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_BLE_BROADCAST -> "低功耗蓝牙音频"
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB 音频"
            AudioDeviceInfo.TYPE_HDMI,
            AudioDeviceInfo.TYPE_HDMI_ARC,
            AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI 音频"
            else -> "其他音频设备"
        }
        val rate = if (sampleRate != null && sampleRate > 0) "音轨 $sampleRate Hz" else "音轨采样率未知"
        return "$device · $rate"
    }
}
