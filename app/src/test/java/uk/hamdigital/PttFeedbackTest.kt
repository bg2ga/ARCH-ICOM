package uk.hamdigital

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.*
import org.junit.Test
import uk.hamdigital.audio.radioRestriction
import uk.hamdigital.core.InlinePttVisibility
import uk.hamdigital.core.RigModels
import uk.hamdigital.rig.RigState

class PttFeedbackTest {
    private val oldKey = booleanPreferencesKey("show_inline_ptt")

    @Test fun onlyHandsetsWithSupportedBuiltInPttDefaultToHidden() {
        val empty = mutablePreferencesOf()
        for (model in listOf("PDC690", "PTC690", "PDC680 A10", "PDC760", "PTC760", "G2.0", "HYT-P60")) {
            val builtIn = ExternalPttBroadcasts.hasBuiltInPtt(model, "Hytera")
            assertTrue(model, builtIn)
            assertFalse(model, InlinePttVisibility.read(empty, builtIn))
        }
        for (model in listOf("P60", "HUAWEI P60", "HYT-P60 Pro", "Pixel", null)) {
            val builtIn = ExternalPttBroadcasts.hasBuiltInPtt(model, "Other")
            assertFalse(model, builtIn)
            assertTrue(model, InlinePttVisibility.read(empty, builtIn))
        }
    }

    @Test fun savingUnrelatedLegacySettingsDoesNotOverridePttVisibility() {
        for (legacy in listOf(null, true, false)) {
            val prefs = mutablePreferencesOf()
            if (legacy != null) prefs[oldKey] = legacy
            for (builtIn in listOf(true, false)) {
                val effective = InlinePttVisibility.read(prefs, builtIn)
                assertEquals(!builtIn && legacy != false, effective)
                InlinePttVisibility.write(prefs, effective, builtIn)
                assertEquals(if (legacy == null) 0 else 1, prefs.asMap().size)
                assertEquals(legacy, prefs[oldKey])
            }
        }
    }

    @Test fun userChoiceSurvivesReloadAndUnrelatedWrites() {
        val prefs = mutablePreferencesOf(oldKey to true)
        for (visible in listOf(true, false, true)) {
            InlinePttVisibility.write(prefs, visible, builtIn = true)
            val next = prefs.toPreferences()
            assertEquals(visible, InlinePttVisibility.read(next, builtIn = true))
            assertEquals(visible, InlinePttVisibility.read(next, builtIn = false))
            InlinePttVisibility.write(prefs, visible, builtIn = true)
            assertEquals(next, prefs.toPreferences())
        }
    }

    @Test fun notificationIsSilentForBackgroundNativeUsage() {
        assertFalse(PttNotice.relevant(foreground = false, enabled = true, hasSession = false))
        assertFalse(PttNotice.relevant(foreground = false, enabled = false, hasSession = true))
        assertTrue(PttNotice.relevant(foreground = true, enabled = false, hasSession = false))
        assertTrue(PttNotice.relevant(foreground = false, enabled = true, hasSession = true))
    }

    @Test fun oneMessageForMirroredCallbacksAndRepeatsUntilQuiet() {
        val notices = PttNotice()
        val why = "未填写呼号"
        assertEquals("PTT 未发射 · 未填写呼号", notices.reject(why, 0, true))
        for (ms in listOf(3L, 65L, 360L, 1540L, 3000L)) assertNull(notices.reject(why, ms, true))
        assertNotNull(notices.reject(why, 5600L, true))
        assertNotNull(notices.reject("PTT 已锁定", 5700L, true))
        assertNull(notices.resume(5800L))
    }

    @Test fun screenOffRetainsOnlyTheLatestReasonAndExpiresIt() {
        val notices = PttNotice()
        assertNull(notices.reject("控制链路未连接", 5L, false))
        assertNull(notices.reject("音频通道尚未就绪", 500L, false))
        assertEquals("上次 PTT 未发射 · 音频通道尚未就绪", notices.resume(1_500L))
        assertNull(notices.resume(2_000L))
        assertNull(notices.reject("后台实体键 PTT 已关闭", 3_000L, false))
        assertNull(notices.resume(63_001L))
        assertNull(notices.reject("麦克风初始化失败", 64_000L, false))
        notices.clear()
        assertNull(notices.resume(64_500L))
    }

    @Test fun distinguishOutOfBandAndModeRestrictions() {
        val model = RigModels.IC9700
        val outside = RigState(freqHz = 451_500_000L, mode = "FM")
        val wrongMode = RigState(freqHz = 438_710_000L, mode = "WFM")
        assertTrue(radioRestriction(model, outside).contains("451.5 MHz 超出"))
        assertTrue(radioRestriction(model, wrongMode).contains("WFM 模式"))
    }
}
