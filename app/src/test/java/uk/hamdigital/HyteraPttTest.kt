package uk.hamdigital

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HyteraPttTest {
    @Test fun pdc760HardwarePttKeyCodesAreCovered() {
        assertEquals(setOf(90, 91, 92, 284), ExternalPttBroadcasts.HYTERA_KEY_CODES)
        assertTrue(ExternalPttBroadcasts.isHyteraPttKey(90))
        assertTrue(ExternalPttBroadcasts.isHyteraPttKey(91))
        assertTrue(ExternalPttBroadcasts.isHyteraPttKey(92))
        assertTrue(ExternalPttBroadcasts.isHyteraPttKey(284))
    }

    @Test fun hyteraSystemPttBroadcastIsRegistered() {
        assertTrue(ExternalPttBroadcasts.allActions().contains(ExternalPttBroadcasts.HYTERA_PTT_EVENT))
        assertEquals(ExternalPttBroadcasts.DOWN, ExternalPttBroadcasts.typeOf("android.intent.action.PTT_DOWN"))
        assertEquals(ExternalPttBroadcasts.UP, ExternalPttBroadcasts.typeOf("android.intent.action.PTT_UP"))
    }
}
