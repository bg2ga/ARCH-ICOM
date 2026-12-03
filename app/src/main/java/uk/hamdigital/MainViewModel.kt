package uk.hamdigital

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.hamdigital.core.Mode
import uk.hamdigital.core.RadioProfile
import uk.hamdigital.core.RadioProfiles
import uk.hamdigital.core.Settings

sealed interface Screen {
    data object Connect : Screen
    data object Control : Screen
    data object Functions : Screen
    data class ModePage(val mode: Mode) : Screen
    data object SettingsPage : Screen
    data object Guide : Screen
    data object Log : Screen
    data object Satellite : Screen
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val store = (app as HamDigitalApp).settings
    val settings: StateFlow<Settings> = store.flow.stateIn(viewModelScope, SharingStarted.Eagerly, Settings())
    val settingsReady = MutableStateFlow(false)
    val screen = MutableStateFlow<Screen>(
        if (uk.hamdigital.rig.IcomNet.loginState.value) Screen.Control else Screen.Connect,
    )

    init {
        viewModelScope.launch {
            while (true) {
                val authenticated = uk.hamdigital.rig.IcomNet.loginState.value
                if (screen.value == Screen.Connect && authenticated) {
                    screen.value = Screen.Control
                } else if (screen.value == Screen.Control && !authenticated &&
                    !uk.hamdigital.rig.IcomNet.hasActiveTarget()) {
                    screen.value = Screen.Connect
                }
                kotlinx.coroutines.delay(500)
            }
        }
        viewModelScope.launch {
            var legacyMigrated = true
            try {
                withContext(Dispatchers.IO) {
                    store.legacySettingsWithPassword()?.let { old ->
                        val profiles = RadioProfiles.load(app)
                        val existing = profiles.firstOrNull { it.address == old.wifiIp && it.user == old.wifiUser }
                        val migratedProfile = if (existing == null) {
                            RadioProfile(
                                name = old.wifiIp,
                                address = old.wifiIp,
                                user = old.wifiUser,
                                password = old.wifiPass,
                                model = old.rigModel,
                                controlPort = old.wifiPort,
                                serialPort = old.wifiCivPort,
                                audioPort = old.wifiAudioPort,
                                gatewayComPort = old.gatewayComPort,
                                useDefaultPorts = old.useDefaultPorts,
                            )
                        } else {
                            existing.copy(
                                password = existing.password.ifBlank { old.wifiPass },
                                model = if (existing.model == uk.hamdigital.core.RigModels.AUTO && old.rigModel != uk.hamdigital.core.RigModels.AUTO) old.rigModel else existing.model,
                                gatewayComPort = if (existing.gatewayComPort == 3) old.gatewayComPort else existing.gatewayComPort,
                            )
                        }
                        legacyMigrated = RadioProfiles.save(app, migratedProfile)
                    }
                }
            } finally {
                if (legacyMigrated) runCatching { store.scrubLegacyPassword() }
                settingsReady.value = true
            }
        }
        var appliedRigModel: String? = null
        var appliedCivAddress = Int.MIN_VALUE
        viewModelScope.launch { settings.collect {
            if (it.rigModel != appliedRigModel || it.civAddr != appliedCivAddress) {
                uk.hamdigital.rig.Ic705.configureModel(it.rigModel, it.civAddr)
                appliedRigModel = it.rigModel
                appliedCivAddress = it.civAddr
            }
            uk.hamdigital.core.TxControl.licensed = it.txOk
            uk.hamdigital.core.TxControl.txLevel = it.txLevel / 100f
        } }
    }

    fun show(s: Screen) { screen.value = s }
    fun back(): Boolean {
        when (screen.value) {
            Screen.Connect, Screen.Control -> return false
            Screen.Functions -> screen.value = Screen.Control
            is Screen.ModePage -> screen.value = Screen.Functions
            Screen.SettingsPage -> screen.value = if (uk.hamdigital.rig.Ic705.net) Screen.Control else Screen.Connect
            Screen.Guide, Screen.Log -> screen.value = Screen.SettingsPage
            Screen.Satellite -> screen.value = Screen.Functions
        }
        return true
    }
    fun updateSettings(f: (Settings) -> Settings) { viewModelScope.launch { store.update(f) } }
}
