package uk.hamdigital.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsDefaultsTest {
    @Test fun connectivityAndAudioDefaultsMatchAdvancedEdition() {
        val settings = Settings()
        assertFalse(settings.autoConnect)
        assertTrue(settings.backgroundKeepAlive)
        assertTrue(settings.backgroundAudio)
        assertFalse(settings.floatingPtt)
        assertFalse(settings.externalPttEnabled)
        assertFalse(settings.externalPttBackground)
        assertFalse(settings.externalPttBroadcastEnabled)
        assertTrue(settings.externalPttBroadcastPackage.isEmpty())
        assertTrue(settings.ft8Chinese)
        org.junit.Assert.assertEquals(7, settings.aprsSsid)
    }
}
