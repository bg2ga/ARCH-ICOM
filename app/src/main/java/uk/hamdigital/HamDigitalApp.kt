// The application: creates the long-lived parts once (settings, the logbook, the callsign -> country list) for every screen to share.
package uk.hamdigital

import android.app.Application
import android.media.AudioManager
import java.util.ArrayDeque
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
        if (android.os.Build.VERSION.SDK_INT >= 28 &&
            Application.getProcessName().endsWith(":pdc690_nb")) return
        settings = SettingsStore(this)
        ExternalPtt.installFeedback(this)
        uk.hamdigital.core.TxSafety.configure(this) {
            ExternalPtt.stop("通话或通信音频模式，已停止发射")
            uk.hamdigital.audio.VoiceTx.stop()
            uk.hamdigital.core.TxControl.stopAll()
            uk.hamdigital.rig.IcomNet.forceUnkey()
            uk.hamdigital.rig.Ic705.ptt(false)
        }
        appScope.launch {
            settings.flow.collect {
                uk.hamdigital.rig.Ic705.setScopeEnabled(it.scopeEnabled)
                ExternalPtt.configure(this@HamDigitalApp, it)
                // MainViewModel may not exist while the PDC760 Activity is in
                // the background; keep the hardware PTT safety/audio values current.
                uk.hamdigital.core.TxControl.licensed = it.txOk
                uk.hamdigital.core.TxControl.txLevel = it.txLevel / 100f
            }
        }
        uk.hamdigital.core.Logbook.init(this)         // the log (log.adi), read once
        val p60 = ExternalPttBroadcasts.isP60() // RadioService owns P60 keys and audio.
        val pdc690 = ExternalPttBroadcasts.isPdc690()
        if (pdc690) {
            uk.hamdigital.audio.AudioOut.configurePdc690(getSystemService(AudioManager::class.java))
            appScope.launch { uk.hamdigital.hytera.Pdc690Dream.followRadio(this@HamDigitalApp) }
        } else if (!p60) uk.hamdigital.hytera.HyteraPdc760Integration.install(this)
        // Keep the PDC760 top screen tied to the radio state even if MainActivity
        // is destroyed/recreated in the background. Do not redraw on every S-meter update.
        if (!pdc690 && !p60) appScope.launch {
            var lastHz = -1L
            var lastMode = ""
            var lastReceive = false
            var lastAudibleAt = 0L
            var lastReceiveLedAt = 0L
            val recentLevels = ArrayDeque<Float>()
            uk.hamdigital.rig.Ic705.state.collect { s ->
                if (s.link == uk.hamdigital.rig.RigState.Link.CONNECTED && s.freqHz > 0L &&
                    (s.freqHz != lastHz || s.modeText != lastMode)) {
                    lastHz = s.freqHz
                    lastMode = s.modeText
                    uk.hamdigital.hytera.HyteraPdc760Integration.updateDisplay(this@HamDigitalApp, s.freqHz, s.modeText)
                }
                if (s.link == uk.hamdigital.rig.RigState.Link.CONNECTED && s.freqHz > 0L) {
                    val now = System.currentTimeMillis()
                    val level = uk.hamdigital.audio.AudioIn.level.coerceIn(0f, 1f)
                    recentLevels.addLast(level)
                    while (recentLevels.size > 50) recentLevels.removeFirst()
                    val noiseFloor = recentLevels.toList().sorted().getOrElse((recentLevels.size / 5).coerceAtLeast(0)) { 0f }
                    val threshold = maxOf(0.018f, noiseFloor * 2.2f).coerceAtMost(0.12f)
                    if (uk.hamdigital.audio.AudioIn.running && level >= threshold) lastAudibleAt = now
                    val volumeAudible = getSystemService(AudioManager::class.java)
                        ?.getStreamVolume(AudioManager.STREAM_MUSIC)?.let { it > 0 } ?: true
                    val receiving = !(s.tx || s.txRequested) && volumeAudible && now - lastAudibleAt < 650L
                    if (receiving != lastReceive || (receiving && now - lastReceiveLedAt > 1000L)) {
                        lastReceive = receiving
                        lastReceiveLedAt = now
                        uk.hamdigital.hytera.HyteraPdc760Integration.noteNetworkReceive(
                            this@HamDigitalApp, receiving, if (receiving) uk.hamdigital.rig.Ic705.model.value.displayName else "",
                        )
                    }
                } else if (lastReceive) {
                    lastReceive = false
                    lastAudibleAt = 0L
                    recentLevels.clear()
                    uk.hamdigital.hytera.HyteraPdc760Integration.noteNetworkReceive(this@HamDigitalApp, false, "")
                }
            }
        }
        Thread({ uk.hamdigital.core.Cty.prepare(this) }, "cty").start() // callsign -> country (cty.dat; downloaded monthly) - off the main thread
    }
}
