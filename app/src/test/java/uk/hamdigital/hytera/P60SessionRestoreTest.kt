package uk.hamdigital.hytera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uk.hamdigital.core.RadioProfile
import uk.hamdigital.core.Settings

class P60SessionRestoreTest {
    private val profile = RadioProfile(
        name = "Test", address = "radio.example", user = "operator", password = "mock", model = "ic9700",
    )
    private val key = p60TargetFingerprint("radio.example", "operator", "ic9700", 50001, -1, -1, false)

    @Test fun addressAccountModelAndPortsMustMatchTheLiveTransport() {
        assertTrue(p60MatchesProfile(key, profile))
        assertFalse(p60MatchesProfile(key, profile.copy(address = "other.example")))
        assertFalse(p60MatchesProfile(key, profile.copy(user = "other")))
        assertFalse(p60MatchesProfile(key, profile.copy(model = "ic705")))
        assertFalse(p60MatchesProfile(key, profile.copy(controlPort = 40001)))
        assertFalse(p60MatchesProfile(key, profile.copy(useDefaultPorts = false)))
    }

    @Test fun customDataPortsMustBothMatch() {
        val custom = profile.copy(useDefaultPorts = false, serialPort = 41002, audioPort = 41003)
        val customKey = p60TargetFingerprint("radio.example", "operator", "ic9700", 50001, 41002, 41003, false)
        assertTrue(p60MatchesProfile(customKey, custom))
        assertFalse(p60MatchesProfile(customKey, custom.copy(serialPort = 41001)))
        assertFalse(p60MatchesProfile(customKey, custom.copy(audioPort = 41004)))
    }

    @Test fun absentLegacyOrUnverifiableTargetsAreRejected() {
        assertFalse(p60MatchesProfile(null, profile))
        assertFalse(p60MatchesProfile("true", profile))
        assertFalse(p60MatchesProfile(key, profile.copy(model = "auto")))
        val gateway = p60TargetFingerprint("radio.example", "operator", "ic7100", 50001, 50002, 50003, true)
        assertFalse(p60MatchesProfile(gateway, profile.copy(model = "ic7100")))
    }

    @Test fun passwordAndDisplayLabelAreNeverPartOfTheStoredDigest() {
        assertTrue(key.matches(Regex("[0-9a-f]{64}")))
        assertTrue(p60MatchesProfile(key, profile.copy(name = "Renamed", password = "rotated")))
        assertNotEquals(
            p60TargetFingerprint("a:b", "c", "ic9700", 50001, -1, -1, false),
            p60TargetFingerprint("a", "b:c", "ic9700", 50001, -1, -1, false),
        )
    }

    @Test fun foregroundKeysAloneDoNotEnableBackgroundWork() {
        val foregroundOnly = Settings(
            backgroundKeepAlive = false, backgroundAudio = false,
            externalPttEnabled = true, externalPttBackground = false,
        )
        assertFalse(p60BackgroundEnabled(foregroundOnly))
        assertFalse(p60BackgroundEnabled(foregroundOnly.copy(externalPttEnabled = false, externalPttBackground = true)))
        assertTrue(p60BackgroundEnabled(foregroundOnly.copy(backgroundKeepAlive = true)))
        assertTrue(p60BackgroundEnabled(foregroundOnly.copy(backgroundAudio = true)))
        assertTrue(p60BackgroundEnabled(foregroundOnly.copy(externalPttBackground = true)))
    }
}
