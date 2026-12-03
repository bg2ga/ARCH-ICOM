package uk.hamdigital.core

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.store by preferencesDataStore("settings")

enum class AudioChoice(val label: String) {
    AUTO("自动：电台 USB 优先"),
    USB("仅电台 USB"),
    MIC("手机麦克风"),
    WIFI("电台网络直连"),
}

data class Settings(
    val callsign: String = "",
    val locator: String = "",
    val audio: AudioChoice = AudioChoice.WIFI,
    val rigModel: String = RigModels.AUTO,
    val civAddr: Int = 0xA4,
    val txLevel: Int = 30,
    val txOk: Boolean = false,
    val pttMode: String = "hold",
    val wifiIp: String = "",
    val wifiPort: Int = 50001,
    val wifiCivPort: Int = 50002,
    val wifiAudioPort: Int = 50003,
    val gatewayComPort: Int = 3,
    val useDefaultPorts: Boolean = true,
    val autoConnect: Boolean = false,
    val wifiUser: String = "",
    val wifiPass: String = "",
    val wsprUpload: Boolean = false,
    val wsprDbm: Int = 37,
    val scopeRefreshFps: Int = 30,
    val ft8Chinese: Boolean = true,
    val aprsSsid: Int = 7,
    val savedChannels: String = "",
    val floatingPtt: Boolean = false,
    val bandMemory: String = "",
    val frequencyStepHz: Int = 1000,
    val backgroundKeepAlive: Boolean = true,
    val backgroundAudio: Boolean = true,
    val externalPttEnabled: Boolean = false,
    val externalPttKeyCode: Int = 0,
    val externalPttKeyName: String = "",
    val externalPttReleaseKeyCode: Int = 0,
    val externalPttReleaseKeyName: String = "",
    val externalPttKeyMode: String = "hold",
    val externalPttBackground: Boolean = false,
    val externalPttA11yFallback: Boolean = true,
    val externalPttBroadcastEnabled: Boolean = false,
    val externalPttBroadcastPackage: String = "",
)

class SettingsStore(private val ctx: Context) {
    private val kCall = stringPreferencesKey("callsign")
    private val kLoc = stringPreferencesKey("locator")
    private val kAudio = stringPreferencesKey("audio")
    private val kModel = stringPreferencesKey("rig_model")
    private val kCiv = intPreferencesKey("civ_address")
    private val kTxLevel = intPreferencesKey("tx_level")
    private val kTxOk = booleanPreferencesKey("tx_ok")
    private val kPttMode = stringPreferencesKey("ptt_mode")
    private val kWIp = stringPreferencesKey("wifi_ip")
    private val kWPort = intPreferencesKey("wifi_port")
    private val kWCiv = intPreferencesKey("wifi_civ_port")
    private val kWAud = intPreferencesKey("wifi_audio_port")
    private val kGatewayCom = intPreferencesKey("gateway_com_port")
    private val kWDefault = booleanPreferencesKey("wifi_default_ports")
    private val kAutoConnect = booleanPreferencesKey("auto_connect")
    private val kWUser = stringPreferencesKey("wifi_user")
    private val kWPass = stringPreferencesKey("wifi_pass")
    private val kWsprUp = booleanPreferencesKey("wspr_upload")
    private val kWsprDbm = intPreferencesKey("wspr_dbm")
    private val kScopeFps = intPreferencesKey("scope_refresh_fps")
    private val kFt8Chinese = booleanPreferencesKey("ft8_chinese")
    private val kAprsSsid = intPreferencesKey("aprs_ssid")
    private val kChannels = stringPreferencesKey("saved_channels")
    private val kFloatingPtt = booleanPreferencesKey("floating_ptt")
    private val kBandMemory = stringPreferencesKey("band_memory")
    private val kFrequencyStep = intPreferencesKey("frequency_step_hz")
    private val kBackgroundKeepAlive = booleanPreferencesKey("background_keep_alive")
    private val kBackgroundAudio = booleanPreferencesKey("background_audio")
    private val kExternalPttEnabled = booleanPreferencesKey("external_ptt_enabled")
    private val kExternalPttKeyCode = intPreferencesKey("external_ptt_key_code")
    private val kExternalPttKeyName = stringPreferencesKey("external_ptt_key_name")
    private val kExternalPttReleaseKeyCode = intPreferencesKey("external_ptt_release_key_code")
    private val kExternalPttReleaseKeyName = stringPreferencesKey("external_ptt_release_key_name")
    private val kExternalPttKeyMode = stringPreferencesKey("external_ptt_key_mode")
    private val kExternalPttBackground = booleanPreferencesKey("external_ptt_background")
    private val kExternalPttA11yFallback = booleanPreferencesKey("external_ptt_a11y_fallback")
    private val kExternalPttBroadcastEnabled = booleanPreferencesKey("external_ptt_broadcast_enabled")
    private val kExternalPttBroadcastPackage = stringPreferencesKey("external_ptt_broadcast_package")

    val flow: Flow<Settings> = ctx.store.data.map { it.toSettings() }

    private fun Preferences.toSettings(): Settings = Settings(
        callsign = this[kCall] ?: "",
        locator = this[kLoc] ?: "",
        audio = AudioChoice.WIFI,
        rigModel = this[kModel] ?: RigModels.AUTO,
        civAddr = this[kCiv] ?: 0xA4,
        txLevel = this[kTxLevel] ?: 30,
        txOk = this[kTxOk] ?: false,
        pttMode = if ((this[kPttMode] ?: "hold") == "toggle") "toggle" else "hold",
        wifiIp = this[kWIp] ?: "",
        wifiPort = this[kWPort] ?: 50001,
        wifiCivPort = this[kWCiv] ?: 50002,
        wifiAudioPort = this[kWAud] ?: 50003,
        gatewayComPort = (this[kGatewayCom] ?: 3).coerceIn(1, 255),
        useDefaultPorts = this[kWDefault] ?: true,
        autoConnect = this[kAutoConnect] ?: false,
        wifiUser = this[kWUser] ?: "",
        wifiPass = "",
        wsprUpload = this[kWsprUp] ?: false,
        wsprDbm = this[kWsprDbm] ?: 37,
        scopeRefreshFps = (this[kScopeFps] ?: 30).coerceIn(5, 30),
        ft8Chinese = this[kFt8Chinese] ?: true,
        aprsSsid = (this[kAprsSsid] ?: 7).coerceIn(1, 15),
        savedChannels = this[kChannels] ?: "",
        floatingPtt = this[kFloatingPtt] ?: false,
        bandMemory = this[kBandMemory] ?: "",
        frequencyStepHz = (this[kFrequencyStep] ?: 1000).coerceIn(1, 25_000),
        backgroundKeepAlive = this[kBackgroundKeepAlive] ?: true,
        backgroundAudio = this[kBackgroundAudio] ?: true,
        externalPttEnabled = this[kExternalPttEnabled] ?: false,
        externalPttKeyCode = this[kExternalPttKeyCode] ?: 0,
        externalPttKeyName = this[kExternalPttKeyName] ?: "",
        externalPttReleaseKeyCode = this[kExternalPttReleaseKeyCode] ?: 0,
        externalPttReleaseKeyName = this[kExternalPttReleaseKeyName] ?: "",
        externalPttKeyMode = this[kExternalPttKeyMode] ?: "hold",
        externalPttBackground = this[kExternalPttBackground] ?: false,
        externalPttA11yFallback = this[kExternalPttA11yFallback] ?: true,
        externalPttBroadcastEnabled = this[kExternalPttBroadcastEnabled] ?: false,
        externalPttBroadcastPackage = this[kExternalPttBroadcastPackage] ?: "",
    )

    private fun MutablePreferences.write(s: Settings) {
        this[kCall] = s.callsign.trim().uppercase()
        this[kLoc] = s.locator.trim().let {
            if (it.length >= 4) it.take(2).uppercase() + it.drop(2).take(2) + it.drop(4).lowercase() else it.uppercase()
        }
        this[kAudio] = AudioChoice.WIFI.name
        this[kModel] = s.rigModel
        this[kCiv] = s.civAddr
        this[kTxLevel] = s.txLevel
        this[kTxOk] = s.txOk
        this[kPttMode] = if (s.pttMode == "toggle") "toggle" else "hold"
        this[kWIp] = s.wifiIp.trim()
        this[kWPort] = s.wifiPort
        this[kWCiv] = s.wifiCivPort
        this[kWAud] = s.wifiAudioPort
        this[kGatewayCom] = s.gatewayComPort.coerceIn(1, 255)
        this[kWDefault] = s.useDefaultPorts
        this[kAutoConnect] = s.autoConnect
        this[kWUser] = s.wifiUser
        this.remove(kWPass)
        this[kWsprUp] = s.wsprUpload
        this[kWsprDbm] = s.wsprDbm
        this[kScopeFps] = s.scopeRefreshFps.coerceIn(5, 30)
        this[kFt8Chinese] = s.ft8Chinese
        this[kAprsSsid] = s.aprsSsid.coerceIn(1, 15)
        this[kChannels] = s.savedChannels
        this[kFloatingPtt] = s.floatingPtt
        this[kBandMemory] = s.bandMemory
        this[kFrequencyStep] = s.frequencyStepHz.coerceIn(1, 25_000)
        this[kBackgroundKeepAlive] = s.backgroundKeepAlive
        this[kBackgroundAudio] = s.backgroundAudio
        this[kExternalPttEnabled] = s.externalPttEnabled
        this[kExternalPttKeyCode] = s.externalPttKeyCode
        this[kExternalPttKeyName] = s.externalPttKeyName
        this[kExternalPttReleaseKeyCode] = s.externalPttReleaseKeyCode
        this[kExternalPttReleaseKeyName] = s.externalPttReleaseKeyName
        this[kExternalPttKeyMode] = if (s.externalPttKeyMode == "toggle") "toggle" else "hold"
        this[kExternalPttBackground] = s.externalPttBackground
        this[kExternalPttA11yFallback] = s.externalPttA11yFallback
        this[kExternalPttBroadcastEnabled] = s.externalPttBroadcastEnabled
        this[kExternalPttBroadcastPackage] = s.externalPttBroadcastPackage.trim()
    }

    /** One-time bridge for builds that stored the WiFi password in DataStore before RadioProfiles existed. */
    suspend fun legacySettingsWithPassword(): Settings? {
        val prefs = ctx.store.data.first()
        val password = prefs[kWPass] ?: return null
        if (password.isBlank()) return null
        return prefs.toSettings().takeIf { it.wifiIp.isNotBlank() && it.wifiUser.isNotBlank() }
            ?.copy(wifiPass = password)
    }

    suspend fun scrubLegacyPassword() { ctx.store.edit { it.remove(kWPass) } }

    suspend fun save(s: Settings) {
        ctx.store.edit { it.write(s) }
    }

    suspend fun update(transform: (Settings) -> Settings) {
        ctx.store.edit { it.write(transform(it.toSettings())) }
    }
}
