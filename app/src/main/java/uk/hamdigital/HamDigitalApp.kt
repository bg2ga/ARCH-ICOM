// The application: creates the long-lived parts once (settings, the logbook, the callsign -> country list) for every screen to share.
package uk.hamdigital

import android.app.Application
import uk.hamdigital.core.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

class HamDigitalApp : Application() {
    lateinit var settings: SettingsStore              // user settings
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()                              // Android's part
        settings = SettingsStore(this)
        uk.hamdigital.core.TxSafety.configure(this) {
            ExternalPtt.stop("通话或通信音频模式，已停止发射")
            uk.hamdigital.audio.VoiceTx.stop()
            uk.hamdigital.core.TxControl.stopAll()
            uk.hamdigital.rig.IcomNet.forceUnkey()
            uk.hamdigital.rig.Ic705.ptt(false)
        }
        appScope.launch {
            settings.flow.collect {
                ExternalPtt.configure(this@HamDigitalApp, it)
                // MainViewModel may not exist while the PDC760 Activity is in
                // the background; keep the hardware PTT safety/audio values current.
                uk.hamdigital.core.TxControl.licensed = it.txOk
                uk.hamdigital.core.TxControl.txLevel = it.txLevel / 100f
            }
        }
        uk.hamdigital.core.Logbook.init(this)         // the log (log.adi), read once
        uk.hamdigital.hytera.HyteraPdc760Integration.install(this)
        // Keep the PDC760 top screen tied to the radio state even if MainActivity
        // is destroyed/recreated in the background. Do not redraw on every S-meter update.
        appScope.launch {
            var lastHz = -1L
            var lastMode = ""
            var lastReceive = false
            var lastSignalAt = 0L
            var lastReceiveLedAt = 0L
            uk.hamdigital.rig.Ic705.state.collect { s ->
                if (s.link == uk.hamdigital.rig.RigState.Link.CONNECTED && s.freqHz > 0L &&
                    (s.freqHz != lastHz || s.modeText != lastMode)) {
                    lastHz = s.freqHz
                    lastMode = s.modeText
                    uk.hamdigital.hytera.HyteraPdc760Integration.updateDisplay(this@HamDigitalApp, s.freqHz, s.modeText)
                }
                if (s.link == uk.hamdigital.rig.RigState.Link.CONNECTED && s.freqHz > 0L) {
                    val now = System.currentTimeMillis()
                    // WiFi audio is the primary squelch-open indication.  A
                    // clearly elevated S-meter is a fallback for weak/fading
                    // signals whose audio level is below the fixed threshold.
                    if (uk.hamdigital.audio.AudioIn.level > 0.010f || s.sMeter >= 12) lastSignalAt = now
                    val hfAlwaysReceiving = s.freqHz < 30_000_000L
                    val receiving = !(s.tx || s.txRequested) && (hfAlwaysReceiving || now - lastSignalAt < 650L)
                    if (receiving != lastReceive || (receiving && now - lastReceiveLedAt > 800L)) {
                        lastReceive = receiving
                        lastReceiveLedAt = now
                        uk.hamdigital.hytera.HyteraPdc760Integration.noteNetworkReceive(
                            this@HamDigitalApp, receiving, if (receiving) "IC-705" else "",
                        )
                    }
                } else if (lastReceive) {
                    lastReceive = false
                    uk.hamdigital.hytera.HyteraPdc760Integration.noteNetworkReceive(this@HamDigitalApp, false, "")
                }
            }
        }
        Thread({ uk.hamdigital.core.Cty.prepare(this) }, "cty").start() // callsign -> country (cty.dat; downloaded monthly) - off the main thread
    }
}
