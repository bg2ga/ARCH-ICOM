package uk.hamdigital.core

import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsDefaultsTest {
    @Test fun launchAutoConnectIsEnabledByDefault() {
        assertTrue(Settings().autoConnect)
    }
}
