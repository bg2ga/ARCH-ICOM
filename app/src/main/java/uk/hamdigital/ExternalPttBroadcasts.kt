package uk.hamdigital

import android.content.Intent
import android.os.Build
import android.view.KeyEvent

object ExternalPttBroadcasts {
    const val HYTERA_PTT_EVENT = "com.hytera.ptt.event"
    const val HYTERA_KEYEVENT_TO_KEYGUARD = "hytera.action.KEYEVENT_NOTIFY_TO_KEYGUARD"
    const val HYTERA_KEYEVENT = "hytera.action.KEYEVENT_NOTIFY"
    val HYTERA_KEY_CODES = setOf(90, 91, 92)

    const val DOWN = "D"
    const val UP = "U"
    const val TOGGLE = "T"

    private val pairs = listOf(
        "com.dream.sk1_down" to "com.dream.sk1_up",
        "com.zello.ptt.down" to "com.zello.ptt.up",
        "com.runbo.ptt.key.down" to "com.runbo.ptt.key.up",
        "com.runbo.poc.key.down" to "com.runbo.poc.key.up",
        "com.android.action.tdcptt.down" to "com.android.action.tdcptt.up",
        "com.agold.hy.ptt.down" to "com.agold.hy.ptt.up",
        "com.sdream.ls.PTT.down" to "com.sdream.ls.PTT.up",
        "unipro.hotkey.ptt.down" to "unipro.hotkey.ptt.up",
        "unipro.hotkey.p2.down" to "unipro.hotkey.p2.up",
        "unipro.hotkey.p3.down" to "unipro.hotkey.p3.up",
        "com.sonim.intent.action.PTT_KEY_DOWN" to "com.sonim.intent.action.PTT_KEY_UP",
        "android.intent.action.side_key.keydown.PTT" to "android.intent.action.side_key.keyup.PTT",
        "android.intent.action.PTT_KEYDOWN" to "android.intent.action.PTT_KEYUP",
        "android.intent.action.PTT.down" to "android.intent.action.PTT.up",
        "com.android.intent.ptt.down" to "com.android.intent.ptt.up",
        "com.ptt1.action.PTT.down" to "com.ptt1.action.PTT.up",
        "com.ptt2.action.PTT.down" to "com.ptt2.action.PTT.up",
        "com.dfl.a9.camdown" to "com.dfl.a9.camup",
        "android.intent.action.DOWN_PTT_KEY" to "android.intent.action.UP_PTT_KEY",
        "tangwei.intent.action.ACTION_ONEKEY_HANDPHONE_DOWN" to "tangwei.intent.action.ACTION_ONEKEY_HANDPHONE_UP",
        "ACTION_ONEKEY_HANDPHONE_DOWN" to "ACTION_ONEKEY_HANDPHONE_UP",
        "android.intent.action.PPT.down" to "android.intent.action.PPT.up",
        "com.yl.ptt.keydown" to "com.yl.ptt.keyup",
        "com.android.cusKey.f3.down" to "com.android.cusKey.f3.up",
        "com.corget.ptt.down" to "com.corget.ptt.up",
        "com.ntdj.ptt_down" to "com.ntdj.ptt_up",
        "lte.trunk.action.KEYEVENT_PTT_DOWN" to "lte.trunk.action.KEYEVENT_PTT_UP",
        "android.intent.action.side_key.keydown.CAMERA" to "android.intent.action.side_key.keyup.CAMERA",
        "android.intent.action.PTT_DOWN" to "android.intent.action.PTT_UP",
        "com.chivin.action.MEDIA_PTT_DOWN" to "com.chivin.action.MEDIA_PTT_UP",
        "com.android.ctyon.PTT.KEY_DOWN" to "com.android.ctyon.PTT.KEY_UP",
    )
    private val singles = emptySet<String>()

    fun isHyteraPttKey(keyCode: Int): Boolean = keyCode in HYTERA_KEY_CODES

    fun isHyteraPlatform(): Boolean {
        val model = Build.MODEL.uppercase()
        return model in setOf("PDC760", "PTC760", "PDC680", "PTC680", "G2.0")
    }

    fun hyteraEvent(intent: Intent?): Int? {
        val action = intent?.action ?: return null
        if (action == HYTERA_PTT_EVENT) {
            return when (intent.getStringExtra("key_motion")?.trim()?.lowercase()) {
                "down", "pressed", "press", "0" -> KeyEvent.ACTION_DOWN
                "up", "released", "release", "1" -> KeyEvent.ACTION_UP
                else -> null
            }
        }
        if (action == HYTERA_KEYEVENT_TO_KEYGUARD || action == HYTERA_KEYEVENT) {
            val code = intent.getIntExtra("key_value", -1)
            if (code !in HYTERA_KEY_CODES) return null
            // PDC760 keyguard broadcasts use the opposite value from the POC
            // callback: 1 is pressed, 0 is released.
            return when (intent.getIntExtra("key_operation", -1)) {
                1 -> KeyEvent.ACTION_DOWN
                0 -> KeyEvent.ACTION_UP
                else -> null
            }
        }
        return null
    }

    fun typeOf(action: String?): String? {
        if (action == null) return null
        for ((down, up) in pairs) {
            if (action == down) return DOWN
            if (action == up) return UP
        }
        return if (action in singles) TOGGLE else null
    }

    fun inferType(action: String?): String? {
        val value = action?.lowercase() ?: return null
        if (value.endsWith(".down") || value.endsWith("_down") || value.endsWith(".keydown") || value.endsWith(".key_down")) return DOWN
        if (value.endsWith(".up") || value.endsWith("_up") || value.endsWith(".keyup") || value.endsWith(".key_up")) return UP
        return null
    }

    fun allActions(): Set<String> = pairs.flatMap { listOf(it.first, it.second) }.toSet() + singles + setOf(
        HYTERA_PTT_EVENT, HYTERA_KEYEVENT_TO_KEYGUARD, HYTERA_KEYEVENT,
    )

    fun builtInCount(): Int = allActions().size
}
