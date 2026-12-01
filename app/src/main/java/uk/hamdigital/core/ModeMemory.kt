package uk.hamdigital.core

import android.content.Context

/** The last dial used on a mode page. Kept outside DataStore so AutoTune can read it synchronously. */
object ModeMemory {
    private const val PREFS = "arch705_mode_memory"

    fun savedDialHz(ctx: Context, mode: Mode): Long =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("dial_${mode.name}", 0L).takeIf { it > 0L } ?: 0L

    fun rememberDial(ctx: Context, mode: Mode, hz: Long) {
        if (hz <= 0L) return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("dial_${mode.name}", hz).apply()
    }
}