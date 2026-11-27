package uk.hamdigital.hytera

import kotlinx.coroutines.flow.MutableStateFlow

object HyteraKnobController {
    val channelMode = MutableStateFlow(false)
    @Volatile private var foreground = false
    @Volatile private var lastToggleAt = 0L

    fun setForeground(value: Boolean) {
        foreground = value
        if (!value) channelMode.value = false
    }

    fun onButton(down: Boolean) {
        if (!down || !foreground) return
        val now = System.currentTimeMillis()
        if (now - lastToggleAt < 250L) return
        lastToggleAt = now
        channelMode.value = !channelMode.value
    }
}
