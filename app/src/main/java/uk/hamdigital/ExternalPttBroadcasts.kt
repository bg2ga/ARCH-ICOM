package uk.hamdigital

import android.content.Intent
import android.os.Build
import android.view.KeyEvent
import java.util.Locale

object ExternalPttBroadcasts {
    const val HYTERA_PTT_EVENT = "com.hytera.ptt.event"
    const val HYTERA_KEYEVENT_TO_KEYGUARD = "hytera.action.KEYEVENT_NOTIFY_TO_KEYGUARD"
    const val HYTERA_KEYEVENT = "hytera.action.KEYEVENT_NOTIFY"
    const val DREAM_COMMON_KEY = "com.dream.action.common_key_status"
    const val DREAM_COMMON_PHYSIC_KEY = "com.dream.action.common_physic_key_status"
    const val DREAM_SIDE_KEY = "com.dream.side.key.action"
    const val DREAM_ACTION_PTTKEY_DOWN = "android.intent.action.ACTION_PTTKEY_DOWN"
    const val DREAM_ACTION_PTTKEY_UP = "android.intent.action.ACTION_PTTKEY_UP"
    const val TDTECH_PTT_DOWN = "com.tdtech.action.KEYEVENT_PTT_DOWN"
    const val TDTECH_PTT_UP = "com.tdtech.action.KEYEVENT_PTT_UP"

    // PDC/DREAM devices expose the PTT both as the Android key code 284 and as
    // the vendor key value 90. Keep the older values for PDC760 compatibility.
    val HYTERA_KEY_CODES = setOf(90, 91, 92, 284)
    private val SYSTEM_KEY_ACTIONS = setOf(DREAM_COMMON_KEY, DREAM_COMMON_PHYSIC_KEY, DREAM_SIDE_KEY)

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
        "com.chivin.action.MEDIA_PTT_DOWN" to "com.chivin.action.MEDIA_PTT_UP",
        "com.android.ctyon.PTT.KEY_DOWN" to "com.android.ctyon.PTT.KEY_UP",
        "android.intent.action.PTT_DOWN" to "android.intent.action.PTT_UP",
        DREAM_ACTION_PTTKEY_DOWN to DREAM_ACTION_PTTKEY_UP,
        TDTECH_PTT_DOWN to TDTECH_PTT_UP,
    )
    private val singles = emptySet<String>()

    fun isHyteraPttKey(keyCode: Int): Boolean = keyCode in HYTERA_KEY_CODES

    /**
     * PDC680/PDC690 firmware may report a model suffix such as
     * "PDC680 A10" or "PDC690-V1"; matching only an exact Build.MODEL
     * caused the generic small-window scaling to shrink the whole UI.
     */
    fun isHyteraModel(model: String?, manufacturer: String? = Build.MANUFACTURER): Boolean {
        val normalizedModel = model?.trim()?.uppercase(Locale.US).orEmpty()
        val normalizedManufacturer = manufacturer?.trim()?.uppercase(Locale.US).orEmpty()
        val exactFamilies = listOf("PDC760", "PTC760", "PDC680", "PTC680", "PDC690", "PTC690", "G2.0")
        if (exactFamilies.any { family ->
                normalizedModel == family || normalizedModel.startsWith("$family ") ||
                    normalizedModel.startsWith("${family}-") || normalizedModel.startsWith("${family}_") ||
                    normalizedModel.startsWith("${family}.")
            }) return true
        return normalizedManufacturer.contains("HYTERA") &&
            (normalizedModel.startsWith("PDC6") || normalizedModel.startsWith("PTC6"))
    }

    fun isHyteraPlatform(): Boolean = isHyteraModel(Build.MODEL, Build.MANUFACTURER)

    @JvmStatic
    fun isPdc690(): Boolean = uk.hamdigital.hytera.isPdc690Model(Build.MODEL)

    // This commercial handset has neither the PDC DREAM bridge nor a second screen.
    fun isP60(): Boolean = uk.hamdigital.hytera.isP60Model(Build.MODEL)

    fun hasBuiltInPtt(model: String? = Build.MODEL, manufacturer: String? = Build.MANUFACTURER) =
        isHyteraModel(model, manufacturer) || uk.hamdigital.hytera.isP60Model(model)

    fun hyteraEvent(intent: Intent?): Int? {
        val action = intent?.action ?: return null
        if (action == HYTERA_PTT_EVENT) {
            return when (intent.getStringExtra("key_motion")?.trim()?.lowercase()) {
                "down", "pressed", "press", "0" -> KeyEvent.ACTION_DOWN
                "up", "released", "release", "1" -> KeyEvent.ACTION_UP
                else -> null
            }
        }
        if (action == HYTERA_KEYEVENT_TO_KEYGUARD || action == HYTERA_KEYEVENT ||
            action in SYSTEM_KEY_ACTIONS) {
            val code = intExtra(intent, "key_value", intExtra(intent, "KeyCode", intExtra(intent, "keyCode", -1)))
            if (code !in HYTERA_KEY_CODES) return null
            // DREAM/PDC firmware uses 1 for pressed and 0 for released on
            // these system broadcasts.
            return when (intExtra(intent, "key_operation", intExtra(intent, "Operator", -1))) {
                1 -> KeyEvent.ACTION_DOWN
                0 -> KeyEvent.ACTION_UP
                else -> null
            }
        }
        return null
    }

    private fun intExtra(intent: Intent, key: String, fallback: Int): Int {
        if (!intent.hasExtra(key)) return fallback
        return runCatching { intent.getIntExtra(key, fallback) }.getOrElse {
            runCatching { intent.getStringExtra(key)?.toIntOrNull() ?: fallback }.getOrDefault(fallback)
        }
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
        DREAM_COMMON_KEY, DREAM_COMMON_PHYSIC_KEY, DREAM_SIDE_KEY,
        DREAM_ACTION_PTTKEY_DOWN, DREAM_ACTION_PTTKEY_UP, TDTECH_PTT_DOWN, TDTECH_PTT_UP,
    )

    fun builtInCount(): Int = allActions().size
}
