package uk.hamdigital.audio

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Test

class OutputRouteTest {
    @Test fun speakerAndEarpieceStayDistinctAcrossRouteChanges() {
        assertEquals("内置扬声器 · 音轨 48000 Hz", OutputRoute.describe(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, 48000))
        assertEquals("听筒 · 音轨 44100 Hz", OutputRoute.describe(AudioDeviceInfo.TYPE_BUILTIN_EARPIECE, 44100))
    }

    @Test fun bluetoothProfilesAndWiredDevicesAreDistinguishable() {
        assertEquals("蓝牙媒体（A2DP） · 音轨 48000 Hz", OutputRoute.describe(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 48000))
        assertEquals("蓝牙通话（SCO） · 音轨 12000 Hz", OutputRoute.describe(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, 12000))
        assertEquals("有线耳机 · 音轨 24000 Hz", OutputRoute.describe(AudioDeviceInfo.TYPE_WIRED_HEADSET, 24000))
        assertEquals("USB 音频 · 音轨 48000 Hz", OutputRoute.describe(AudioDeviceInfo.TYPE_USB_HEADSET, 48000))
    }

    @Test fun unknownRouteOrRateNeverFallsBackToASupposedSpeaker() {
        assertEquals("输出路由未知 · 音轨 48000 Hz", OutputRoute.describe(null, 48000))
        assertEquals("输出路由未知 · 音轨采样率未知", OutputRoute.describe(AudioDeviceInfo.TYPE_UNKNOWN, 0))
        assertEquals("其他音频设备 · 音轨采样率未知", OutputRoute.describe(-1, null))
    }
}
