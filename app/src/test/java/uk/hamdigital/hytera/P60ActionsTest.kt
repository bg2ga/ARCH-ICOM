package uk.hamdigital.hytera

import org.junit.Assert.*
import org.junit.Test

class P60ActionsTest {
    @Test fun exactCommercialModelOnly() {
        assertTrue(isP60Model("HYT-P60"))
        assertTrue(isP60Model("hyt-p60 "))
        listOf("P60", "HUAWEI P60", "HYT-P600", "PDC690", null).forEach { assertFalse(isP60Model(it)) }
    }

    @Test fun platformActionsAreCaseSensitive() {
        assertEquals(true, P60Actions.pressed("android.intent.action.PTT.down"))
        assertEquals(false, P60Actions.pressed("android.intent.action.PTT.up"))
        assertNull(P60Actions.pressed("android.intent.action.PTT_DOWN"))
        assertNull(P60Actions.pressed(null))
    }

    @Test fun noLegacyDefaultBindingOnP60() {
        assertEquals(0, P60Actions.customKey(90, "海能达 PDC PTT"))
        assertEquals(90, P60Actions.customKey(90, "KEYCODE_MEDIA_FAST_FORWARD"))
        assertEquals(284, P60Actions.customKey(284, "custom"))
    }

    @Test fun onlyTheDedicatedMeigKeyIsAccepted() {
        val action = "com.meigsmart.meigkeyaccessibility.onkeyevent"
        assertEquals(true, P60Actions.pressed(action, 142, 0))
        assertEquals(false, P60Actions.pressed(action, 142, 1))
        listOf(138, 139, 140, 141, 143, 284, -1).forEach { assertNull(P60Actions.pressed(action, it, 0)) }
        assertNull(P60Actions.pressed(action, 142, 2))
        assertNull(P60Actions.pressed(action))
    }
}
