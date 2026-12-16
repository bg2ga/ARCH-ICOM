package uk.hamdigital.hytera

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import uk.hamdigital.HamDigitalApp
import uk.hamdigital.audio.AudioIn
import uk.hamdigital.audio.AudioOut
import uk.hamdigital.core.AudioChoice
import uk.hamdigital.core.RadioProfile
import uk.hamdigital.core.RigModels
import uk.hamdigital.core.Settings
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.IcomNet
import uk.hamdigital.rig.effectiveIcomPorts
import java.security.MessageDigest

internal fun p60BackgroundEnabled(settings: Settings): Boolean =
    settings.backgroundKeepAlive || settings.backgroundAudio ||
        (settings.externalPttEnabled && settings.externalPttBackground)

/** Keep only a digest. A different saved radio must not inherit a previous login. */
internal fun p60TargetFingerprint(
    address: String, user: String, model: String, control: Int, serial: Int, audio: Int, gateway: Boolean,
): String {
    val text = listOf(address.trim(), user, model, control.toString(), serial.toString(), audio.toString(), gateway.toString())
        .joinToString("") { "${it.length}:$it" }
    return MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
}

internal fun p60MatchesProfile(saved: String?, profile: RadioProfile): Boolean {
    if (saved.isNullOrEmpty() || RigModels.byId(profile.model) == null) return false
    val gateway = RigModels.requiresGateway(profile.model)
    // The live network target does not identify a gateway's serial device.
    if (gateway) return false
    val ports = effectiveIcomPorts(
        profile.model, profile.controlPort,
        if (profile.useDefaultPorts) -1 else profile.serialPort,
        if (profile.useDefaultPorts) -1 else profile.audioPort,
    )
    return saved == p60TargetFingerprint(profile.address, profile.user, profile.model,
        ports.control, ports.serial, ports.audio, gateway)
}

/**
 * A sticky service can be recreated without the control page that normally owns
 * network PCM. Keep the existing page's decoder when it is still running.
 */
internal class P60Session(
    private val app: HamDigitalApp,
    background: StateFlow<Boolean>,
    private val keepAlive: (Boolean) -> Unit,
) {
    private val prefs = app.getSharedPreferences("p60_session", Context.MODE_PRIVATE)
    private val target = MutableStateFlow(false)
    private val owner = Any()
    private val playback = P60SessionPlayback(::attach) {
        AudioIn.stop(owner)
        AudioOut.close(owner)
    }
    private val login = combine(IcomNet.loginState, IcomNet.authenticatedGeneration, Ic705.model) { loggedIn, generation, _ ->
        loggedIn && IcomNet.isAuthenticated(generation)
    }
    // Queue ownership changes until AudioIn.start has finished swapping the old
    // owner for the new one. An inline collector could start a second receiver.
    private val job = CoroutineScope(Dispatchers.Main).launch {
        combine(target, login, background, app.settings.flow, AudioIn.ownership) { active, ready, hidden, settings, _ ->
            val keep = p60BackgroundEnabled(settings)
            keepAlive(active && target.value && keep)
            val connected = active && target.value && ready && IcomNet.loggedIn && IcomNet.hasActiveTarget()
            if (!keep) remember(null)
            else if (connected) remember(currentTarget(authenticated = true))
            val current = AudioIn.owner
            playback.update(
                connected = connected,
                background = hidden && background.value,
                enabled = settings.backgroundAudio,
                occupied = current !== owner && (current != null || AudioIn.running),
                retained = current === owner,
            )
        }.collect()
    }

    private fun currentTarget(authenticated: Boolean): String? =
        IcomNet.readTarget { generation, host, user, control, serial, audio, gateway ->
            if (authenticated && !IcomNet.isAuthenticated(generation)) null
            else p60TargetFingerprint(host, user, Ic705.model.value.id, control, serial, audio, gateway)
        }

    private val saved: String? get() = prefs.getString("target_sha256", null)
    val wasConnected: Boolean get() = saved != null
    fun matches(profile: RadioProfile): Boolean = p60MatchesProfile(saved, profile)

    private fun remember(key: String?) {
        if (saved != key || prefs.contains("connected")) {
            prefs.edit {
                remove("connected")
                putString("target_sha256", key)
            }
        }
    }

    fun setTarget(active: Boolean) {
        if (!active || saved != currentTarget(authenticated = false)) remember(null)
        target.value = active
        if (!active) {
            keepAlive(false)
            playback.release()
        }
    }

    private fun attach(): Boolean {
        // All page-owned AudioIn.start calls are on the main thread too.
        val error = AudioOut.open(owner)
            ?: AudioIn.start(app, owner, AudioChoice.WIFI, 12_000, 240, AudioOut::write12k)
        if (error == null) return true
        AudioIn.stop(owner)
        AudioOut.close(owner)
        Log.w("ARCH-P60", "后台接收音频未恢复：$error")
        return false
    }

    fun returnToUi() = playback.release()

    fun close() {
        job.cancel()
        setTarget(false)
    }
}

/** On the service's main thread. Closing a fallback never releases a new page's audio. */
internal class P60SessionPlayback(private val attach: () -> Boolean, private val detach: () -> Unit) {
    private var attached = false

    fun update(connected: Boolean, background: Boolean, enabled: Boolean, occupied: Boolean, retained: Boolean) {
        if (attached && !retained) release()
        if (!connected || !background || !enabled || occupied) release()
        else if (!attached) attached = attach()
    }

    fun release() {
        if (attached) {
            attached = false
            detach()
        }
    }
}
