package uk.hamdigital

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalPttBroadcastsTest {
    @Test fun usesExplicitDownUpPairsAndRejectsOpenAppActions() {
        assertEquals(ExternalPttBroadcasts.DOWN, ExternalPttBroadcasts.typeOf("com.zello.ptt.down"))
        assertEquals(ExternalPttBroadcasts.UP, ExternalPttBroadcasts.typeOf("com.zello.ptt.up"))
        assertNull(ExternalPttBroadcasts.typeOf("com.android.action.OPEN_PTT_APPLICATION"))
        assertNull(ExternalPttBroadcasts.typeOf("android.intent.action.GLOBAL_BUTTON"))
        assertTrue(ExternalPttBroadcasts.builtInCount() >= 60)
    }

    @Test fun recognizesPdc680AndPdc690ModelSuffixes() {
        assertTrue(ExternalPttBroadcasts.isHyteraModel("PDC680", "Hytera"))
        assertTrue(ExternalPttBroadcasts.isHyteraModel("PDC680 A10", "Hytera"))
        assertTrue(ExternalPttBroadcasts.isHyteraModel("PDC690-V1", "Hytera"))
        assertTrue(ExternalPttBroadcasts.isHyteraModel("PTC690", "Hytera"))
        assertTrue(ExternalPttBroadcasts.isHyteraModel("PDC690", "HYTERA COMMUNICATIONS"))
    }

    @Test fun acceptsAndroidAndVendorPttKeyCodes() {
        assertTrue(ExternalPttBroadcasts.isHyteraPttKey(284))
        assertTrue(ExternalPttBroadcasts.isHyteraPttKey(90))
    }
}
