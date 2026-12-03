package uk.hamdigital.rig

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SatellitePttGuardTest {
    @After
    fun clearHooks() = SatellitePttGuard.clear()

    @Test
    fun noInstalledHookAllowsNormalPtt() {
        assertTrue(SatellitePttGuard.prepareForTx())
    }

    @Test
    fun installedHooksRunOncePerCall() {
        var prepare = 0
        var restore = 0
        SatellitePttGuard.install(
            prepare = { prepare++; true },
            restore = { restore++ },
        )
        assertTrue(SatellitePttGuard.prepareForTx())
        SatellitePttGuard.restoreReceive()
        assertEquals(1, prepare)
        assertEquals(1, restore)
    }

    @Test
    fun failedPreflightPreventsPtt() {
        SatellitePttGuard.install(prepare = { false }, restore = { })
        assertFalse(SatellitePttGuard.prepareForTx())
    }
}
