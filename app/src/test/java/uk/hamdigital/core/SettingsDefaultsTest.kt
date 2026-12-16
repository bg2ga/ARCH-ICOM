package uk.hamdigital.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsDefaultsTest {
    @Test fun voiceCompensationDefaultsToThePdc690MicrophoneOnly() {
        assertEquals(12, defaultVoiceBoostDb(true))
        assertEquals(0, defaultVoiceBoostDb(false))
    }

    @Test fun connectivityAndAudioDefaultsMatchHyteraEdition() {
        val settings = Settings()
        assertFalse(settings.autoConnect)
        assertTrue(settings.backgroundKeepAlive)
        assertTrue(settings.backgroundAudio)
        assertFalse(settings.floatingPtt)
        assertTrue(settings.externalPttEnabled)
        assertEquals(90, settings.externalPttKeyCode)
        assertTrue(settings.externalPttBackground)
        assertTrue(settings.externalPttBroadcastEnabled)
        assertTrue(settings.externalPttBroadcastPackage.isEmpty())
    }
}
