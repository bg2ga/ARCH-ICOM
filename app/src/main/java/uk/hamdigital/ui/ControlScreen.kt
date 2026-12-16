package uk.hamdigital.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.material3.Text as MaterialText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import uk.hamdigital.MainViewModel
import uk.hamdigital.RadioService
import uk.hamdigital.audio.AudioOut
import uk.hamdigital.Screen
import uk.hamdigital.core.AudioChoice
import uk.hamdigital.core.BandPlan
import uk.hamdigital.core.KnobAutoTs
import uk.hamdigital.core.RigModel
import uk.hamdigital.core.RigModels
import uk.hamdigital.core.TxControl
import uk.hamdigital.hytera.Pdc690KnobInput
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.Ic705Codec
import uk.hamdigital.rig.IcomNet
import uk.hamdigital.rig.MemoryLayout
import uk.hamdigital.rig.canSelectWlanAf
import uk.hamdigital.rig.MemoryFilter
import uk.hamdigital.rig.memoryLabel
import uk.hamdigital.rig.RigMode
import uk.hamdigital.rig.SavedChannel
import uk.hamdigital.rig.RigState
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

internal fun SavedChannel.availableOn(model: RigModel): Boolean =
    (memory == null || (model.id == memory.modelId && !memory.viewOnly)) &&
    model.canReceive(hz) && MAIN_MODES.any {
        it.code == modeCode && it.data == data && model.modeAvailable(it.label) &&
            (it.label != "DD" || (model.id == RigModels.IC9700.id && hz in 1_240_000_000L..1_300_000_000L))
    }

private data class BandMemoryEntry(val hz: Long, val modeCode: Int, val data: Boolean)
internal data class MainModeChoice(val label: String, val code: Int, val data: Boolean)
private enum class LevelControl(val title: String, val description: String) {
    RF_GAIN("RF 增益", "接收前端增益，0% 最小，100% 最大"),
    POWER("功率设定", "百分比控制电台的功率档位。PO 表单独读取电台的输出指示。"),
    SQUELCH("静噪", "静噪门限，0% 最灵敏，100% 最强"),
}

internal val MAIN_MODES = listOf(
    MainModeChoice("USB", 0x01, false), MainModeChoice("LSB", 0x00, false),
    MainModeChoice("AM", 0x02, false), MainModeChoice("FM", 0x05, false),
    MainModeChoice("CW", 0x03, false), MainModeChoice("CW-R", 0x07, false),
    MainModeChoice("RTTY", 0x04, false), MainModeChoice("RTTY-R", 0x08, false),
    MainModeChoice("WFM", 0x06, false), MainModeChoice("USB-D", 0x01, true),
    MainModeChoice("LSB-D", 0x00, true), MainModeChoice("AM-D", 0x02, true),
    MainModeChoice("FM-D", 0x05, true), MainModeChoice("DV", 0x17, false),
    MainModeChoice("DD", 0x22, false),
)
private val STEP_OPTIONS = listOf(1 to "1 Hz", 10 to "10 Hz", 100 to "100 Hz", 1000 to "1000 Hz", 6250 to "6.25 KHz", 12500 to "12.5 KHz", 25000 to "25 KHz")
private val CTCSS_TENTHS = listOf(670, 693, 719, 744, 770, 797, 825, 854, 885, 915, 948, 974, 1000, 1035, 1072, 1109, 1148, 1188, 1230, 1273, 1318, 1365, 1413, 1462, 1514, 1567, 1598, 1622, 1655, 1679, 1713, 1738, 1773, 1799, 1835, 1862, 1928, 1966, 1995, 2035, 2065, 2107, 2181, 2257, 2291, 2336, 2418, 2503, 2541)
private val DTCS_CODES = listOf(23, 25, 26, 31, 32, 36, 43, 47, 51, 53, 54, 65, 71, 72, 73, 74, 114, 115, 116, 122, 125, 131, 132, 134, 143, 145, 152, 155, 156, 162, 165, 172, 174, 205, 212, 223, 225, 226, 243, 244, 245, 246, 251, 252, 255, 261, 263, 265, 266, 271, 274, 306, 311, 315, 325, 331, 332, 343, 346, 351, 356, 364, 365, 371, 411, 412, 413, 423, 431, 432, 445, 446, 452, 454, 455, 462, 464, 465, 466, 503, 506, 516, 523, 526, 532, 546, 565, 606, 612, 624, 627, 631, 632, 654, 662, 664, 703, 712, 723, 731, 732, 734, 746, 754)
private const val TONE_MEMORY_PREFS = "arch_tone_memory"
private const val TONE_MEMORY_MODE = "last_mode"
private const val TONE_MEMORY_LAST_ACTIVE_MODE = "last_active_mode"
private const val TONE_MEMORY_TONE = "tone_tenths"
private const val TONE_MEMORY_TSQL = "tsql_tenths"
private const val TONE_MEMORY_DTCS = "dtcs_code"
private fun toneMemoryKey(mode: Int): String? = when (mode) {
    1 -> TONE_MEMORY_TONE
    2 -> TONE_MEMORY_TSQL
    3 -> TONE_MEMORY_DTCS
    else -> null
}
// A successful network login can precede both valid CI-V data and the first audio packet.
internal fun receiveWarning(connected: Boolean, hz: Long, mode: String, audioFresh: Boolean): String? = when {
    !connected -> "等待连接"
    hz <= 0L || mode.isBlank() -> "已登录 · 等待频率和模式"
    !audioFresh -> "已读频 · 暂无接收音频"
    else -> null
}

@Composable
fun ControlScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val settingsReady by vm.settingsReady.collectAsStateWithLifecycle()
    // A restored session can reach Control before DataStore has supplied the user's layout.
    if (!settingsReady) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("正在读取设置…", color = Pal.Text2, fontSize = 14.sp)
        }
        return
    }
    val rig by remember {
        Ic705.state.map { it.withoutMeterUpdates() }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember { Ic705.state.value.withoutMeterUpdates() })
    val model by Ic705.model.collectAsStateWithLifecycle()
    val bandPresets = remember(model) { BandPlan.presetsFor(model) }
    val wifiLogin by IcomNet.loginState.collectAsStateWithLifecycle()
    rememberRx(12000, 240, monitorWifi = false, keepInBackground = settings.backgroundAudio) { b, n -> AudioOut.write12k(b, n) }
    val audioOwner = remember { Any() }
    DisposableEffect(settings.backgroundAudio) {
        AudioOut.open(audioOwner)
        onDispose { if (!settings.backgroundAudio) AudioOut.close(audioOwner) }
    }
    LaunchedEffect(rig.link, wifiLogin, settings.scopeEnabled) {
        while (settings.scopeEnabled && rig.link == RigState.Link.CONNECTED) {
            if (IcomNet.scope.value == null || !IcomNet.scopeFresh()) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Ic705.requestScope() }
            }
            delay(1000)
        }
    }
    var chooseMeter by rememberSaveable { mutableStateOf(false) }
    var more by rememberSaveable { mutableStateOf(false) }
    var spectrumPreviewHz by remember { mutableStateOf<Long?>(null) }
    var spectrumLocked by rememberSaveable { mutableStateOf(false) }
    var levelDialog by remember { mutableStateOf<LevelControl?>(null) }
    var stableFilter by rememberSaveable { mutableIntStateOf(0) }
    var frequencyEntryVfo by rememberSaveable { mutableStateOf<Int?>(null) }
    var frequencyEntryText by rememberSaveable { mutableStateOf("") }
    var frequencyEntryMode by remember { mutableStateOf<MainModeChoice?>(null) }
    var frequencyEntryError by rememberSaveable { mutableStateOf("") }
    val modeA = rig.modeA.ifBlank { if (rig.selectedVfo == 0) rig.mode else "" }.let { if (it.isNotBlank() && rig.dataA) "$it-D" else it }
    val modeB = rig.modeB.ifBlank { if (rig.selectedVfo == 1) rig.mode else "" }.let { if (it.isNotBlank() && rig.dataB) "$it-D" else it }
    var modeMenuVfo by rememberSaveable { mutableStateOf<Int?>(null) }
    var stepDialog by rememberSaveable { mutableStateOf(false) }
    var exitAsk by rememberSaveable { mutableStateOf(false) }
    var toneDialog by rememberSaveable { mutableStateOf(false) }
    var duplexDialog by rememberSaveable { mutableStateOf(false) }
    var atuDialog by rememberSaveable { mutableStateOf(false) }
    var saveChannelDialog by rememberSaveable { mutableStateOf(false) }
    var channelDialog by rememberSaveable { mutableStateOf(false) }
    var bandDialog by rememberSaveable { mutableStateOf(false) }
    var fpsDialog by rememberSaveable { mutableStateOf(false) }
    var powerOffAsk by rememberSaveable { mutableStateOf(false) }
    val gatewayConnection = IcomNet.isGatewayConnection()
    val controlScroll = rememberScrollState()
    var channelName by rememberSaveable { mutableStateOf("") }
    var meterMode by rememberSaveable { mutableIntStateOf(0) }
    val memories by Ic705.radioMemories.channels.collectAsStateWithLifecycle()
    val memoryLayout = MemoryLayout.entries.find { it.model.id == model.id }
    val memorySatelliteMode = if (model.hasSatelliteMode) rig.satelliteMode else 0
    // The local list includes manual presets and this radio's on-device copies.
    val channels = remember(settings.savedChannels, memories, model.id) {
        parseChannels(settings.savedChannels).distinct() + memories.filter { it.memory?.modelId == model.id }
    }
    var memoryFilter by rememberSaveable(model.id, stateSaver = MemoryFilterSaver) { mutableStateOf(MemoryFilter()) }
    val connected = rig.link == RigState.Link.CONNECTED
    val dial = Ic705.localChannels
    val selectedChannel by dial.selected.collectAsStateWithLifecycle()
    val channelLabel = selectedChannel?.let { channel ->
        channels.indexOf(channel).takeIf { it >= 0 }?.let { channel.memoryLabel(it) }
    }
    val unavailable = remember(channels, model.id, memorySatelliteMode) {
        channels.filterTo(mutableSetOf()) {
            !it.availableOn(model) || (it.memory != null && memorySatelliteMode != 0)
        }
    }
    fun showChannelList(show: Boolean) {
        if (show) {
            dial.update(channels, true, memoryFilter, unavailable)
            if (memoryLayout == MemoryLayout.IC705 && memoryFilter.band > 0) {
                Ic705.radioMemories.prioritizeGroup(memoryFilter.band)
            }
        } else dial.closeList()
        channelDialog = show
    }
    if (connected) {
        LaunchedEffect(channels, channelDialog, memoryFilter, unavailable) {
            dial.update(channels, channelDialog, memoryFilter, unavailable)
        }
        DisposableEffect(dial) { onDispose { dial.closeList() } }
    }
    val transmitting = rig.tx || rig.txRequested
    val pttLocked by uk.hamdigital.core.PttLock.locked.collectAsStateWithLifecycle()
    val atuTxGate = rememberTxGate(vm)
    val atuAvailable = model.atuAvailable(rig.freqHz, rig.mode)
    val controlsEnabled = connected && IcomNet.radioStateReady() && !transmitting && !rig.vfoSwitching
    val aHz = rig.freqAHz.takeIf { it > 0 } ?: if (rig.selectedVfo == 0) rig.freqHz else 0L
    val bHz = rig.freqBHz.takeIf { it > 0 } ?: if (rig.selectedVfo == 1) rig.freqHz else 0L
    val displayAHz = if (rig.selectedVfo == 0) spectrumPreviewHz ?: aHz else aHz
    val displayBHz = if (rig.selectedVfo == 1) spectrumPreviewHz ?: bHz else bHz
    val displayedMeterMode = if (transmitting && meterMode == 0) 1 else meterMode
    val ic9700Limit = rig.ic9700LimitWatts(model)
    val ctx = LocalContext.current
    LaunchedEffect(rig.link) { if (rig.link != RigState.Link.CONNECTED) stableFilter = 0 }
    LaunchedEffect(rig.filter) { if (rig.filter in 1..3) stableFilter = rig.filter }

    fun finishRemoteApp() {
        uk.hamdigital.hytera.Pdc690Hardware.close()
        IcomNet.suppressAutoLogin()
        uk.hamdigital.ArchFloatingPttService.disableFromExit(ctx)
        uk.hamdigital.core.PttLock.lock()
        uk.hamdigital.audio.VoiceTx.stop()
        TxControl.stopAll()
        IcomNet.forceUnkey()
        IcomNet.disconnect {
            val app = ctx.applicationContext
            val activity = ctx as? Activity
            activity?.runOnUiThread {
                RadioService.stop(app)
                activity.finishAffinity()
            }
        }
    }

    fun stepFrequency(direction: Int) {
        if (!controlsEnabled || rig.freqHz <= 0) return
        if (channelLabel != null) {
            dial.turn(dial.generation, direction > 0) { /* Never fall back to Hz for a CH button. */ }
            return
        }
        val next = (Ic705.tuningBaseHz(rig) + direction.toLong() * settings.frequencyStepHz).coerceIn(model.minHz, model.maxHz)
        if (!model.canReceive(next)) return
        Ic705.setFrequency(next)
    }
    LaunchedEffect(transmitting) { if (transmitting) modeMenuVfo = null }
    LaunchedEffect(rig.selectedVfo, rig.link, spectrumLocked, settings.scopeEnabled) { spectrumPreviewHz = null }

    fun selectVfo(vfo: Int) { if (controlsEnabled && rig.selectedVfo != vfo) if (vfo == 0) Ic705.selectVfoA() else Ic705.selectVfoB() }
    fun modesForVfo(vfo: Int): List<MainModeChoice> {
        val hz = if (vfo == 0) rig.freqAHz.takeIf { it > 0 } ?: rig.freqHz else rig.freqBHz.takeIf { it > 0 } ?: rig.freqHz
        return MAIN_MODES.filter {
            it.label in model.modeLabels &&
                (it.label != "DD" || (model.id == RigModels.IC9700.id && hz in 1_240_000_000L..1_300_000_000L))
        }
    }
    fun applyMainMode(vfo: Int, choice: MainModeChoice) {
        if (!controlsEnabled) return
        Ic705.setChannelModeForVfo(vfo, choice.code, choice.data)
        modeMenuVfo = null
    }

    fun openFrequencyEntry(vfo: Int) {
        if (transmitting) return
        if (rig.selectedVfo != vfo) {
            selectVfo(vfo)
            return
        }
        modeMenuVfo = null
        frequencyEntryText = ""
        frequencyEntryError = ""
        frequencyEntryMode = modesForVfo(vfo).firstOrNull { it.label == if (vfo == 0) modeA else modeB }
        frequencyEntryVfo = vfo
    }

    fun openModeMenu(vfo: Int) {
        if (transmitting || !connected || rig.vfoSwitching) return
        frequencyEntryVfo = null
        modeMenuVfo = vfo
    }

    fun editFrequencyEntry(key: String) {
        frequencyEntryError = ""
        frequencyEntryText = when (key) {
            "⌫" -> frequencyEntryText.dropLast(1)
            "清空" -> ""
            "." -> if (frequencyEntryText.contains('.') || frequencyEntryText.length >= 10) frequencyEntryText else if (frequencyEntryText.isEmpty()) "0." else frequencyEntryText + "."
            else -> if (key.length == 1 && key[0].isDigit() && frequencyEntryText.length < 10) frequencyEntryText + key else frequencyEntryText
        }
    }

    fun submitFrequencyEntry() {
        val vfo = frequencyEntryVfo ?: return
        val hz = frequencyEntryText.toDoubleOrNull()?.times(1_000_000.0)?.toLong()
        if (hz == null || !model.canReceive(hz)) {
            frequencyEntryError = "请输入有效频率，例如 14.270"
            return
        }
        val choice = frequencyEntryMode
        if (!Ic705.setFrequencyForVfo(vfo, hz, choice?.code, choice?.data ?: false)) {
            frequencyEntryError = "正在切换 VFO，请稍候再试"
            return
        }
        spectrumPreviewHz = null
        frequencyEntryVfo = null
    }

    fun chooseBand(preset: uk.hamdigital.core.BandPreset) {
        if (!controlsEnabled) return
        val memories = parseBandMemory(settings.bandMemory).toMutableMap()
        if (rig.freqHz > 0 && rig.mode.isNotBlank()) {
            memories[BandPlan.labelFor(rig.freqHz)] = BandMemoryEntry(rig.freqHz, currentModeCode(rig), rig.data)
        }
        val saved = memories[preset.label]
        vm.updateSettings { it.copy(bandMemory = encodeBandMemory(memories)) }
        if (saved != null) {
            Ic705.setFrequency(saved.hz)
            Ic705.setChannelMode(saved.modeCode, saved.data)
        } else {
            Ic705.setFrequency(preset.hz)
            Ic705.setPreamp(preset.preampRaw)
            Ic705.setBasicMode(preset.modeCode)
            Ic705.setSquelch(preset.squelchRaw)
        }
    }

    fun saveCurrentChannel() {
        if (rig.freqHz <= 0) return
        val fallback = "${bandLabel(rig.freqHz)} ${rig.modeText.ifBlank { "频道" }}".trim()
        val name = channelName.trim().ifBlank { fallback }
        val modeCode = currentModeCode(rig)
        val current = SavedChannel(limitChannelName(name), rig.freqHz, modeCode, rig.data,
            rig.toneMode.coerceAtLeast(0), rig.toneTenths, rig.tsqlTenths, rig.dtcsCode, rig.split, rig.offsetHz)
        vm.updateSettings { latest ->
            val old = parseChannels(latest.savedChannels).filterNot { it.copy(name = current.name) == current }
            latest.copy(savedChannels = encodeChannels(listOf(current) + old))
        }
        saveChannelDialog = false
    }

    LaunchedEffect(rig.freqHz, rig.mode, rig.data) {
        if (rig.freqHz <= 0 || rig.mode.isBlank()) return@LaunchedEffect
        delay(350)
        val key = BandPlan.labelFor(rig.freqHz)
        val entry = BandMemoryEntry(rig.freqHz, currentModeCode(rig), rig.data)
        val old = parseBandMemory(settings.bandMemory)[key]
        if (old != entry) vm.updateSettings {
            it.copy(bandMemory = encodeBandMemory(parseBandMemory(it.bandMemory) + (key to entry)))
        }
    }

    if (saveChannelDialog) AlertDialog(
        onDismissRequest = { saveChannelDialog = false },
        title = { uk.hamdigital.ui.Text("保存到本机") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uk.hamdigital.ui.Text(formatHz(rig.freqHz) + "  " + rig.modeText, color = Pal.Text2, fontSize = 13.sp)
                OutlinedTextField(channelName, { channelName = limitChannelName(it) }, label = { uk.hamdigital.ui.Text("频道名称") }, singleLine = true)
            }
        },
        confirmButton = { TextButton({ saveCurrentChannel() }) { uk.hamdigital.ui.Text("保存") } },
        dismissButton = { TextButton({ saveChannelDialog = false }) { uk.hamdigital.ui.Text("取消") } },
    )

    if (channelDialog) MemoryDialog(
        channels = channels,
        unavailable = unavailable,
        filter = memoryFilter,
        onFilter = { next ->
            memoryFilter = next
            dial.update(channels, true, next, unavailable)
        },
        satelliteMode = memorySatelliteMode,
        layout = memoryLayout,
        selected = selectedChannel,
        enabled = controlsEnabled,
        onSelect = { channel ->
            if (dial.select(channel)) showChannelList(false)
        },
        onSaveCurrent = {
            showChannelList(false)
            channelName = ""
            saveChannelDialog = true
        },
        onDelete = { channel ->
            if (channel.memory == null) {
                dial.update(channels - channel, true, memoryFilter, unavailable)
                vm.updateSettings { it.copy(savedChannels = encodeChannels(parseChannels(it.savedChannels) - channel)) }
            }
        },
        onDismiss = { showChannelList(false) },
    )

    if (bandDialog) BandPickerDialog(
        presets = bandPresets,
        currentLabel = BandPlan.labelFor(rig.freqHz),
        enabled = controlsEnabled,
        onSelect = { preset ->
            chooseBand(preset)
            bandDialog = false
        },
        onDismiss = { bandDialog = false },
    )

    if (fpsDialog && settings.scopeEnabled) FpsPickerDialog(
        current = settings.scopeRefreshFps,
        onChoose = { value -> vm.updateSettings { it.copy(scopeRefreshFps = value) }; fpsDialog = false },
        onDismiss = { fpsDialog = false },
    )

    levelDialog?.let { control ->
        val initial = when (control) {
            LevelControl.RF_GAIN -> if (rig.rfGain >= 0) percentValue(rig.rfGain) else 0
            LevelControl.POWER -> if (rig.power >= 0) percentValue(rig.power) else 0
            LevelControl.SQUELCH -> if (rig.sql >= 0) percentValue(rig.sql) else 0
        }
        val sqlInfo = if (control == LevelControl.SQUELCH && Ic705.wlan705) {
            rig.networkSquelchInfo()
        } else null
        LevelSliderDialog(control, initial, ic9700Limit, sqlInfo, canSelectAf = sqlInfo != null &&
            rig.canSelectWlanAf() && controlsEnabled, onDismiss = { levelDialog = null }) { percent ->
            when (control) {
                LevelControl.RF_GAIN -> Ic705.setRfGain(rawFromPercent(percent))
                LevelControl.POWER -> Ic705.setPower(rawFromPercent(percent))
                LevelControl.SQUELCH -> Ic705.setSquelch(rawFromPercent(percent))
            }
            levelDialog = null
        }
    }

    if (powerOffAsk) AlertDialog(
        onDismissRequest = { powerOffAsk = false },
        title = { uk.hamdigital.ui.Text(if (gatewayConnection) "网关电台软关机" else "软关机") },
        text = { uk.hamdigital.ui.Text(if (gatewayConnection) "确定要让网关对应的电台软关机吗？关机后远程会话会断开，下次使用前需要重新打开电台电源。" else "确定要让当前电台软关机吗？关机后远程会话会断开。") },
        confirmButton = { TextButton({ powerOffAsk = false; Thread({ IcomNet.powerOff() }, "arch-power-off").start() }) { uk.hamdigital.ui.Text("关机", color = Pal.Red) } },
        dismissButton = { TextButton({ powerOffAsk = false }) { uk.hamdigital.ui.Text("取消") } },
    )


    BackHandler { exitAsk = true }

    if (stepDialog) StepPickerDialog(
        current = settings.frequencyStepHz,
        autoTs = settings.knobAutoTs.takeIf { uk.hamdigital.ExternalPttBroadcasts.isPdc690() },
        onAutoTs = { mode -> vm.updateSettings { it.copy(knobAutoTs = mode) } },
        onChoose = { value -> vm.updateSettings { it.copy(frequencyStepHz = value) }; stepDialog = false },
        onDismiss = { stepDialog = false },
    )

    if (toneDialog) ToneControlDialog(
        rig = rig,
        enabled = controlsEnabled,
        onMode = { mode -> Ic705.setToneMode(mode) },
        onTone = { toneMode, tenths -> if (toneMode == 2) Ic705.setTsqlFrequency(tenths) else Ic705.setToneFrequency(tenths) },
        onDtcs = { code -> Ic705.setDtcsCode(code) },
        onDismiss = { toneDialog = false },
    )

    if (duplexDialog) DuplexControlDialog(
        rig = rig,
        maxHz = Ic705Codec.offsetLimitHz(model, rig.freqHz),
        enabled = controlsEnabled,
        onApply = { mode, offset -> Ic705.setDuplex(mode, offset) },
        onDismiss = { duplexDialog = false },
    )
    if (atuDialog) AtuControlDialog(
        rig = rig,
        enabled = controlsEnabled && atuAvailable && !pttLocked,
        onTune = { atuTxGate.run { Ic705.tuneAtu() } },
        onDismiss = { atuDialog = false },
    )

    if (exitAsk) AlertDialog(
        onDismissRequest = { exitAsk = false },
        title = { uk.hamdigital.ui.Text("退出 ARCH-ICOM海能达") },
        text = { uk.hamdigital.ui.Text(if (gatewayConnection) "退出后会停止后台助手并释放网关远程会话，但不会向 IC-7300 发送软关机或电台退出指令，也不会清除已保存的地址和密码。确定退出吗？" else "退出后会停止后台助手并通知当前电台结束远程会话，但不会清除已保存的地址和密码。确定退出吗？") },
        confirmButton = { TextButton({ exitAsk = false; finishRemoteApp() }) { uk.hamdigital.ui.Text("退出", color = Pal.Red) } },
        dismissButton = { TextButton({ exitAsk = false }) { uk.hamdigital.ui.Text("取消") } },
    )

    modeMenuVfo?.let { vfo ->
        AlertDialog(
            onDismissRequest = { modeMenuVfo = null },
            title = { uk.hamdigital.ui.Text(if (vfo == 0) "VFO A 模式" else "VFO B 模式") },
            text = {
                ChoiceGrid(modesForVfo(vfo).map { choice ->
                    ControlChoice(choice.label, if (vfo == 0) modeA == choice.label else modeB == choice.label) {
                        applyMainMode(vfo, choice)
                    }
                }, columns = 3)
            },
            confirmButton = { TextButton({ modeMenuVfo = null }) { uk.hamdigital.ui.Text("取消") } },
        )
    }

    frequencyEntryVfo?.let { vfo ->
        FrequencyEntryDialog(
            vfo = vfo,
            currentHz = if (vfo == 0) displayAHz else displayBHz,
            currentMode = if (vfo == 0) modeA else modeB,
            model = model,
            modes = modesForVfo(frequencyEntryVfo ?: rig.selectedVfo),
            value = frequencyEntryText,
            selectedMode = frequencyEntryMode,
            error = frequencyEntryError,
            enabled = controlsEnabled,
            onKey = ::editFrequencyEntry,
            onMode = { frequencyEntryMode = it },
            onConfirm = ::submitFrequencyEntry,
            onDismiss = { frequencyEntryVfo = null },
        )
    }

    if (chooseMeter) AlertDialog(
        onDismissRequest = { chooseMeter = false },
        title = { Text("选择仪表") },
        text = {
            ChoiceGrid((0..6).map { index ->
                ControlChoice(meterName(index), meterMode == index) {
                    meterMode = index
                    chooseMeter = false
                }
            }, columns = 2)
        },
        confirmButton = { TextButton({ chooseMeter = false }) { Text("关闭") } },
    )

    if (more) AlertDialog(
        onDismissRequest = { more = false },
        title = { Text("电台功能") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("接收与切换", fontSize = 13.sp, color = Pal.Cyan)
                QuickFunctionRow(rig, controlsEnabled, model)
                Text("模式与其他功能", fontSize = 13.sp, color = Pal.Cyan)
                AdvancedFunctionRow(rig, controlsEnabled, model, settings.scopeEnabled,
                    onTone = { more = false; toneDialog = true }, onDuplex = { more = false; duplexDialog = true },
                    onAtu = { more = false; atuDialog = true })
                if (supportsDup(rig, model)) Text("长按 DUP 设置频差", fontSize = 12.sp, color = Pal.Muted)
            }
        },
        confirmButton = { TextButton({ more = false }) { Text("完成") } },
    )

    ModeFrame("ARCH-ICOM", { vm.back() }, showBack = false, titleBadge = "海能达", actions = {
        if (!settings.showInlinePtt) {
            // Keep the shared transmit lock reachable even when the touch target is absent.
            IconButton(onClick = {
                if (uk.hamdigital.audio.VoiceTx.active.value) uk.hamdigital.audio.VoiceTx.stop()
                uk.hamdigital.core.PttLock.toggle()
            }, modifier = Modifier.size(42.dp)) {
                Icon(if (pttLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                    if (pttLocked) "发射已锁定，点击解锁" else "点击锁定发射",
                    tint = if (pttLocked) Pal.Amber else Pal.Text2)
            }
        }
        IconButton(onClick = { if (connected) powerOffAsk = true else vm.show(Screen.Connect) }, modifier = Modifier.size(42.dp)) {
            Icon(Icons.Filled.PowerSettingsNew, if (connected) "软关机" else "软开机", tint = if (connected) Pal.Green else Pal.Red)
        }
        IconButton(onClick = { vm.show(Screen.SettingsPage) }, modifier = Modifier.size(42.dp)) {
            Icon(Icons.Filled.Settings, "设置", tint = Pal.Text2)
        }
        IconButton(onClick = { exitAsk = true }, modifier = Modifier.size(42.dp)) {
            Icon(Icons.AutoMirrored.Filled.ExitToApp, "退出软件", tint = Pal.Red)
        }
    }) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 4.dp)) {
            val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val layout = consoleLayout(maxWidth.value, maxHeight.value, scale, settings.scopeEnabled, settings.showInlinePtt)
            val compact = layout.narrow
            val body = if (layout.scroll) Modifier.verticalScroll(controlScroll) else Modifier
            Column(Modifier.fillMaxSize().then(body), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RadioStatus(rig, wifiLogin, compact)
                val vfo = rig.selectedVfo
                val primaryA = vfo == 0
                val other = if (primaryA) 1 else 0
                Column(
                    Modifier.fillMaxWidth().cachePanel().clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF111D28)).border(1.dp, Color(0xFF254358), RoundedCornerShape(14.dp))
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.weight(1f).height(52.dp).clickable(enabled = !transmitting, onClickLabel = "输入频率") {
                            openFrequencyEntry(vfo)
                        }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (primaryA) "A" else "B", fontSize = 15.sp, color = Pal.Cyan, fontWeight = FontWeight.Bold,
                                modifier = Modifier.background(Color(0xFF183C54), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 3.dp))
                            val freq = if (primaryA) displayAHz else displayBHz
                            Text(remember(freq) { if (freq > 0) formatHz(freq) else "---.---.---" },
                                fontSize = (if (compact) 22 else if (freq >= 1_000_000_000L) 28 else 31).sp,
                                fontWeight = FontWeight.Bold, color = Pal.Text, fontFamily = FontFamily.Monospace,
                                letterSpacing = (-0.8).sp, maxLines = 1, softWrap = false)
                        }
                        DeckKey((if (primaryA) modeA else modeB).ifBlank { "模式" }, Modifier.width(if (compact) 61.dp else 75.dp),
                            enabled = controlsEnabled, accent = true) { openModeMenu(vfo) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val otherHz = if (primaryA) displayBHz else displayAHz
                        val otherMode = if (primaryA) modeB else modeA
                        Row(Modifier.weight(1f).height(46.dp).clip(RoundedCornerShape(9.dp)).background(Pal.Bg.copy(alpha = 0.65f))
                            .clickable(enabled = controlsEnabled, onClickLabel = "切换 VFO") { selectVfo(other) }
                            .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(if (primaryA) "B" else "A", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Pal.Cyan)
                            Column(Modifier.weight(1f)) {
                                Text(remember(otherHz) { formatHz(otherHz) }, fontSize = (if (compact) 11 else 14).sp,
                                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, color = Pal.Text2, maxLines = 1)
                                Text("切换 VFO  " + otherMode, color = Pal.Muted, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 1)
                            }
                        }
                        FrequencyStepControl(stepHz = settings.frequencyStepHz, enabled = controlsEnabled,
                            channelLabel = channelLabel, onStep = ::stepFrequency,
                            onChoose = { if (channelLabel != null) dial.clear() else stepDialog = true }, compact = compact)
                    }
                }
                MeterPanel(displayedMeterMode, model, rig.freqHz, ic9700Limit, onSelect = { chooseMeter = true })
                if (settings.scopeEnabled) {
                    IcomScopePanel(
                        Modifier.fillMaxWidth().then(if (layout.scroll) Modifier.height(180.dp) else Modifier.weight(1f)),
                        compactTools = true,
                        showLabels = false,
                        showHeader = true,
                        spanText = scopeSpanLabel(rig.scopeSpan),
                        speedText = when (rig.scopeSpeed) { 0 -> "快"; 1 -> "中"; 2 -> "慢"; else -> "—" },
                        refreshFps = settings.scopeRefreshFps,
                        enabled = controlsEnabled,
                        tuneLocked = spectrumLocked,
                        lockText = if (spectrumLocked) "已锁定" else "锁定",
                        onLockClick = { spectrumLocked = !spectrumLocked },
                        onSpanClick = if (controlsEnabled) ({ Ic705.setScopeSpan(nextScopeSpan(rig.scopeSpan)) }) else null,
                        onSpeedClick = if (controlsEnabled) ({ Ic705.setScopeSpeed(when (rig.scopeSpeed) { 0 -> 1; 1 -> 2; else -> 0 }) }) else null,
                        onRefreshClick = { fpsDialog = true },
                        onFrequencyPreview = { hz -> if (!spectrumLocked) spectrumPreviewHz = hz },
                        onFrequencyDragChange = { dragging -> if (!dragging) spectrumPreviewHz = null },
                        onFrequencyTap = { hz ->
                            if (controlsEnabled && !spectrumLocked) {
                                spectrumPreviewHz = null
                                Ic705.setFrequency(hz)
                            }
                        },
                    )
                } else if (layout.showShortcuts) {
                    Column(Modifier.fillMaxWidth().weight(1f).cachePanel(), verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
                        Text("接收与切换", color = Pal.Cyan, fontSize = 13.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
                        QuickFunctionRow(rig, controlsEnabled, model,
                            onSave = { channelName = ""; saveChannelDialog = true },
                            onTone = { toneDialog = true }, onDuplex = { duplexDialog = true })
                    }
                }
                Row(Modifier.fillMaxWidth().cachePanel(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DeckKey("RF 增益", Modifier.weight(1f), controlsEnabled, levelText(rig.rfGain)) { levelDialog = LevelControl.RF_GAIN }
                    val sqlTitle = if (!Ic705.wlan705) "静噪" else when {
                        rig.wlanOutput == 1 -> "静噪 · IF"
                        rig.carrierSql == 0 || rig.carrierSql == 1 -> if (Ic705.muteNetworkPlayback()) "静噪 · 静音" else "静噪 · 接收"
                        else -> "静噪"
                    }
                    DeckKey(sqlTitle, Modifier.weight(1f), controlsEnabled, levelText(rig.sql)) { levelDialog = LevelControl.SQUELCH }
                    DeckKey(if (compact) "功率" else powerKeyTitle(rig.power, ic9700Limit),
                        Modifier.weight(1f), controlsEnabled, levelText(rig.power)) { levelDialog = LevelControl.POWER }
                    val filter = supportsFilter(rig)
                    DeckKey("滤波器", Modifier.weight(1f), controlsEnabled && filter,
                        if (filter && stableFilter in 1..3) "FIL $stableFilter" else "—") {
                        Ic705.setFilter(if (rig.filter in 1..2) rig.filter + 1 else 1)
                    }
                }
                Row(Modifier.fillMaxWidth().cachePanel(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DeckKey("MEM", Modifier.weight(1.6f), connected,
                        value = if (channelLabel == null) "${channels.size} 个" else
                            listOf(channelLabel, selectedChannel?.name.orEmpty()).filter { it.isNotBlank() }.joinToString("  "),
                        accent = channelLabel != null) { showChannelList(true) }
                    DeckKey("波段", Modifier.weight(1f), connected) { bandDialog = true }
                    if (model.hasDualWatch || model.receivers > 1) {
                        DeckKey(if (rig.mainSub == 1) "SUB" else "MAIN", Modifier.weight(1f), controlsEnabled,
                            accent = rig.mainSub == 1) { Ic705.selectMainReceiver(rig.mainSub != 1) }
                    }
                    DeckKey("更多", Modifier.weight(1f), accent = true) { more = true }
                }
                if (settings.showInlinePtt) InlinePttButton(vm, height = 58.dp)
            }
        }
    }
}


// Keep static text and rounded controls in separate layers during live meter and scope updates.
private fun Modifier.cachePanel() = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }

/** Meter polling must not invalidate the entire control surface. */
internal fun RigState.withoutMeterUpdates() = copy(
    sMeter = -1, powerMeter = -1, swrMeter = -1, alcMeter = -1, compMeter = -1, vdMeter = -1, idMeter = -1,
    pttOffConfirmations = 0,
)

internal data class ConsoleLayout(val narrow: Boolean, val scroll: Boolean, val showShortcuts: Boolean)

internal fun consoleLayout(width: Float, height: Float, scale: Float, scope: Boolean, ptt: Boolean): ConsoleLayout {
    val narrow = width < 334f || scale > 1.1f
    // Status, tuning, meter, two control rows, gaps and optional inline PTT.
    val fixed = 21f + 112f + 48f + 96f + 30f + (if (ptt) 64f else 0f) + (if (scale > 1.1f) 20f else 0f)
    val room = height - fixed
    return ConsoleLayout(narrow, room < (if (scope) 140f else 0f), !scope && room >= 170f)
}

private fun levelText(raw: Int) = if (raw < 0) "—" else "${percentValue(raw)}%"

// Use the reported transmit band, never a scope drag preview or the model's generic 120 W scale.
// In satellite/SUB operation the selected frequency alone cannot identify the uplink.
internal fun RigState.ic9700LimitWatts(model: RigModel): Float? {
    if (model.id != RigModels.IC9700.id || vfoSwitching || satelliteMode == 1 || mainSub == 1) return null
    val splitTx = split == 0x01
    val hz = when (split) {
        0x01 -> if (selectedVfo == 0) freqBHz else freqAHz
        0x11 -> freqHz - offsetHz
        0x12 -> freqHz + offsetHz
        else -> freqHz
    }
    val txMode = if (!splitTx) mode else if (selectedVfo == 0) modeB else modeA
    if (txMode !in model.modeLabels) return null
    val rated = model.powerLimits.firstOrNull { hz in it.minHz..it.maxHz }?.maxW ?: return null
    return if (txMode.startsWith("AM")) rated / 4f else rated
}

private fun Float.wattText() = ((this * 100f).roundToInt() / 100f).toString().removeSuffix(".0")

// CI-V 14 0A is the RF power control, not the PO meter. Zero selects the minimum output.
internal fun powerEstimate(percent: Int, limit: Float): String =
    if (percent == 0) "最低档" else "≈${(percent * limit / 100f).wattText()} W"

internal fun powerKeyTitle(raw: Int, limit: Float?): String =
    if (limit == null || raw !in 0..255) "功率"
    else "功率" + powerEstimate(percentValue(raw), limit).replace(" ", "")

@Composable
private fun RadioStatus(rig: RigState, login: Boolean, compact: Boolean) {
    val latency by IcomNet.latencyMs.collectAsStateWithLifecycle()
    var loss by remember(login, rig.link) { mutableStateOf<String?>(null) }
    val clock = remember { DateTimeFormatter.ofPattern("HH:mm") }
    var utc by remember { mutableStateOf("") }
    var local by remember { mutableStateOf("") }
    LaunchedEffect(login, rig.link) {
        while (true) {
            utc = LocalTime.now(ZoneOffset.UTC).format(clock)
            local = LocalTime.now(ZoneId.of("Asia/Shanghai")).format(clock)
            val stats = IcomNet.rxAudioStats()
            val received = stats?.getOrNull(0) ?: 0L
            val lost = stats?.getOrNull(1) ?: 0L
            loss = if (received > 0 && IcomNet.txAudioReady()) "%.1f%%".format(lost * 100f / (received + lost)) else null
            delay(1_000)
        }
    }
    val warning = receiveWarning(rig.link == RigState.Link.CONNECTED, rig.freqHz, rig.mode, loss != null)
    val tx = rig.tx || rig.txRequested
    val color = if (tx) Pal.Red else if (warning == null) Pal.Green else Pal.Amber
    Row(Modifier.fillMaxWidth().heightIn(min = 21.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Text(when {
            rig.tx -> "电台报告发射中"
            rig.txRequested -> "等待电台确认"
            warning != null -> warning
            else -> "已连接   ${if (latency >= 0) "$latency ms" else "—"}   丢包 $loss"
        }, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        Text("UTC $utc", color = Pal.Text2, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
        if (!compact) Text("北京 $local", color = Pal.Muted, fontSize = 10.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
    }
}

@Composable
private fun DeckKey(
    label: String, modifier: Modifier, enabled: Boolean = true, value: String? = null,
    accent: Boolean = false, onClick: () -> Unit,
) {
    ArchPressable(onClick = onClick, enabled = enabled, modifier = modifier.height(48.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxSize().background(if (accent) Color(0xFF155277) else Color(0xFF1B242E), RoundedCornerShape(10.dp)),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = if (value == null) Pal.Text else Pal.Text2, maxLines = 1, fontSize = if (value == null) 14.sp else 11.sp,
                lineHeight = if (value == null) 18.sp else 14.sp, fontWeight = FontWeight.Medium)
            // Values can include channel names and must bypass UI translation.
            if (value != null) MaterialText(value, color = Pal.Cyan, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                fontSize = (if (value.length > 5) 11 else 14).sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}


@Composable
private fun BandPickerDialog(
    presets: List<uk.hamdigital.core.BandPreset>,
    currentLabel: String,
    enabled: Boolean,
    onSelect: (uk.hamdigital.core.BandPreset) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { uk.hamdigital.ui.Text("快速波段 BAND") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                ChoiceGrid(presets.map { preset ->
                    ControlChoice(preset.label, currentLabel == preset.label, enabled) { onSelect(preset) }
                }, columns = 3, enabled = enabled)
            }
        },
        confirmButton = { TextButton(onDismiss) { uk.hamdigital.ui.Text("关闭") } },
    )
}

@Composable
private fun FpsPickerDialog(current: Int, onChoose: (Int) -> Unit, onDismiss: () -> Unit) {
    val values = listOf(5, 10, 15, 20, 30)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { uk.hamdigital.ui.Text("频谱刷新率") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                uk.hamdigital.ui.Text("设置频谱每秒最多绘制的帧数。", color = Pal.Muted, fontSize = 11.sp)
                values.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        row.forEach { value ->
                            ArchPressable(
                                onClick = { onChoose(value) },
                                modifier = Modifier.weight(1f).height(44.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                                        .background(if (current == value) Pal.IcomBlue else Pal.Surface2)
                                        .border(1.dp, if (current == value) Color.White.copy(alpha = 0.38f) else Pal.Border, RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center,
                                ) { uk.hamdigital.ui.Text("$value FPS", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { uk.hamdigital.ui.Text("关闭") } },
    )
}

@Composable
private fun FrequencyStepControl(
    stepHz: Int,
    enabled: Boolean,
    channelLabel: String?,
    onStep: (Int) -> Unit,
    onChoose: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val multiplier by Pdc690KnobInput.multiplier.collectAsStateWithLifecycle()
    val boosting = enabled && multiplier > 1
    val gap = if (compact) 2.dp else 4.dp
    val corner = if (compact) 9.dp else 12.dp
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(gap, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton("−", if (channelLabel != null) "上一频道" else "降低频率", enabled, compact) { onStep(-1) }
        ArchPressable(
            onClick = onChoose,
            enabled = enabled,
            modifier = Modifier.width(if (compact) 64.dp else 78.dp).height(46.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.fillMaxSize().clip(RoundedCornerShape(corner)).background(Pal.IcomBlue.copy(alpha = 0.75f))
                    .border(1.dp, Color.White.copy(alpha = 0.24f), RoundedCornerShape(corner)),
                contentAlignment = Alignment.Center,
            ) {
                if (channelLabel != null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        MaterialText(channelLabel, color = Pal.Cyan, fontSize = if (channelLabel.length > 5) 11.sp else 14.sp,
                            lineHeight = 17.sp, maxLines = 1, fontWeight = FontWeight.Bold)
                        Text("返回调频", color = Color.White, fontSize = 10.sp, lineHeight = 13.sp)
                    }
                } else if (boosting) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("旋钮 ×$multiplier", color = Pal.Amber, fontSize = 10.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold)
                        Text(stepLabel(stepHz * multiplier), color = Color.White, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                } else {
                    Text(stepLabel(stepHz), color = Color.White, fontSize = if (compact) 11.sp else 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
        StepButton("+", if (channelLabel != null) "下一频道" else "提高频率", enabled, compact) { onStep(1) }
    }
}

@Composable
private fun StepButton(symbol: String, description: String, enabled: Boolean, compact: Boolean, onStep: () -> Unit) {
    val latest by rememberUpdatedState(onStep)
    val scope = rememberCoroutineScope()
    val buttonSize = if (compact) 41.dp else 46.dp
    val corner = if (compact) 9.dp else 12.dp
    Box(
        Modifier.size(buttonSize).semantics { contentDescription = description }.clip(RoundedCornerShape(corner)).background(Color.White.copy(alpha = 0.075f))
            .border(1.dp, Pal.Border, RoundedCornerShape(corner))
            .pointerInput(enabled, description) {
                if (!enabled) return@pointerInput
                detectTapGestures(onPress = {
                    var repeated = false
                    val repeatJob = scope.launch {
                        delay(450)
                        repeated = true
                        while (isActive) {
                            latest()
                            delay(90)
                        }
                    }
                    val released = try {
                        tryAwaitRelease()
                    } finally {
                        repeatJob.cancelAndJoin()
                    }
                    if (released && !repeated) latest()
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        uk.hamdigital.ui.Text(symbol, color = if (enabled) Pal.Text else Pal.Dim, fontSize = if (compact) 16.sp else 22.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun StepPickerDialog(
    current: Int, autoTs: KnobAutoTs?, onAutoTs: (KnobAutoTs) -> Unit,
    onChoose: (Int) -> Unit, onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { uk.hamdigital.ui.Text("频率步进") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (autoTs != null) {
                    Text("旋钮自动步进 · Auto TS", color = Pal.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        KnobAutoTs.entries.forEach { choice ->
                            val selected = choice == autoTs
                            ArchPressable(onClick = { onAutoTs(choice) },
                                modifier = Modifier.weight(1f).height(42.dp).clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) Pal.IcomBlue else Pal.Surface2),
                                contentAlignment = Alignment.Center) {
                                Text(choice.label, fontSize = 13.sp, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Text(when (autoTs) {
                        KnobAutoTs.OFF -> "每格使用基础步进。"
                        KnobAutoTs.LOW -> "同向快速转动时最高为 2 倍步进。慢转或反转时恢复基础步进。"
                        KnobAutoTs.HIGH -> "同向连续转动时先升至 2 倍步进，转动至少 5 格且累计约 0.65 秒后可达 5 倍。暂停或反转后的第一格使用基础步进。"
                    }, color = Pal.Text2, fontSize = 11.sp, lineHeight = 16.sp)
                    Text("基础步进", color = Pal.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                }
                STEP_OPTIONS.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        pair.forEach { (value, label) ->
                            ArchPressable(onClick = { onChoose(value) }, modifier = Modifier.weight(1f).height(42.dp), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                                        .background(if (current == value) Pal.IcomBlue else Pal.Surface2)
                                        .border(1.dp, if (current == value) Color.White.copy(alpha = 0.38f) else Pal.Border, RoundedCornerShape(10.dp)),
                                    contentAlignment = Alignment.Center,
                                ) { uk.hamdigital.ui.Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { uk.hamdigital.ui.Text(if (autoTs != null) "完成" else "取消") } },
    )
}

internal fun stepLabel(hz: Int): String = when {
    hz > 1000 && hz % 1000 == 0 -> "${hz / 1000} kHz"
    hz > 1000 && hz % 250 == 0 -> "${hz / 1000.0} kHz"
    else -> STEP_OPTIONS.firstOrNull { it.first == hz }?.second ?: "$hz Hz"
}

@Composable
internal fun FrequencyEntryDialog(
    vfo: Int,
    currentHz: Long,
    currentMode: String,
    model: RigModel,
    modes: List<MainModeChoice>,
    value: String,
    selectedMode: MainModeChoice?,
    error: String,
    enabled: Boolean,
    showModes: Boolean = true,
    onKey: (String) -> Unit,
    onMode: (MainModeChoice) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val visibleModes = modes
    val enteredHz = value.toDoubleOrNull()?.times(1_000_000.0)?.toLong()
    val valid = enteredHz != null && model.canReceive(enteredHz)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                uk.hamdigital.ui.Text(if (!showModes) (if (vfo == 0) "VFO A 频率" else "VFO B 频率") else (if (vfo == 0) "VFO A 频率与模式" else "VFO B 频率与模式"), modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, "关闭", tint = Pal.Text2) }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(8.dp))
                        .background(Pal.Surface2).border(1.dp, if (valid) Pal.Cyan else Pal.Border, RoundedCornerShape(8.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    uk.hamdigital.ui.Text(
                        if (value.isBlank()) formatHz(currentHz) else value,
                        color = if (value.isBlank()) Pal.Muted else Color.White,
                        fontSize = 24.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    )
                    uk.hamdigital.ui.Text("MHz", color = Pal.Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(7.dp))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Column(Modifier.weight(if (showModes) 1.12f else 1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf(".", "0", "⌫")).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                row.forEach { key ->
                                    ArchPressable(
                                        onClick = { onKey(key) },
                                        modifier = Modifier.weight(1f).height(44.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            Modifier.fillMaxSize().clip(RoundedCornerShape(7.dp))
                                                .background(Pal.Surface2)
                                                .border(1.dp, Pal.Border, RoundedCornerShape(7.dp)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            uk.hamdigital.ui.Text(key, color = Color.White, fontSize = if (key == "⌫") 17.sp else 20.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }
                        ArchPressable(onClick = { onKey("清空") }, modifier = Modifier.fillMaxWidth().height(38.dp), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.fillMaxSize().clip(RoundedCornerShape(7.dp))
                                    .background(Pal.Surface2)
                                    .border(1.dp, Pal.Border, RoundedCornerShape(7.dp)),
                                contentAlignment = Alignment.Center,
                            ) { uk.hamdigital.ui.Text("清空", color = Pal.Amber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                    if (showModes) Column(Modifier.weight(0.88f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        visibleModes.chunked(3).forEach { pair ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                pair.forEach { choice ->
                                    val selected = selectedMode?.label == choice.label || (selectedMode == null && currentMode == choice.label)
                                    ArchPressable(onClick = { onMode(choice) }, modifier = Modifier.weight(1f).height(44.dp), contentAlignment = Alignment.Center) {
                                        Box(
                                            Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp))
                                                .background(if (selected) Pal.IcomBlue else Pal.Surface2)
                                                .border(1.dp, if (selected) Color.White.copy(alpha = 0.35f) else Pal.Border, RoundedCornerShape(4.dp)),
                                            contentAlignment = Alignment.Center,
                                        ) { uk.hamdigital.ui.Text(choice.label, color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                if (error.isNotBlank()) uk.hamdigital.ui.Text(error, color = Pal.Red, fontSize = 10.sp)
            }
        },
        confirmButton = {
            ArchPressable(onClick = onConfirm, enabled = enabled && valid, modifier = Modifier.fillMaxWidth().height(50.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp))
                        .background(if (enabled && valid) Pal.IcomBlue else Pal.Surface3),
                    contentAlignment = Alignment.Center,
                ) { uk.hamdigital.ui.Text("调谐", color = if (enabled && valid) Color.White else Pal.Muted, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            }
        },
    )
}

private data class ControlChoice(val label: String, val selected: Boolean = false, val enabled: Boolean = true, val onClick: () -> Unit)

@Composable
private fun ChoiceGrid(items: List<ControlChoice>, columns: Int = 4, enabled: Boolean = true, modifier: Modifier = Modifier) {
    val shown = if (enabled) items else items.map { it.copy(enabled = false) }
    Column(modifier.fillMaxWidth()) {
        shown.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(top = 1.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEach { item -> ControlChoiceCell(item, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ControlChoiceCell(item: ControlChoice, modifier: Modifier = Modifier) {
    val accent = when {
        item.label.contains("DV") || item.label.contains("D-STAR") -> Pal.Purple
        item.label.contains("CW") -> Pal.Amber
        item.label.contains("RTTY") || item.label.contains("PSK") -> Pal.Green
        item.label.contains("FM") || item.label.contains("AM") -> Color(0xFF70D4B4)
        item.label.contains("USB") || item.label.contains("LSB") -> Pal.Sky
        else -> Pal.Accent
    }
    ArchPressable(onClick = item.onClick, enabled = item.enabled, modifier = modifier.height(40.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(13.dp))
                .background(if (item.selected) accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.055f))
                .border(1.dp, if (item.selected) accent.copy(alpha = 0.82f) else Pal.Border, RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (item.selected) Box(Modifier.size(4.dp).clip(CircleShape).background(accent))
                uk.hamdigital.ui.Text(item.label, color = if (item.selected) Pal.Text else Pal.Text2, fontSize = 11.sp, fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

internal data class MeterReadings(val selected: Int, val swr: Int, val liveMode: Int, val live: Int)

internal fun RigState.meterReadings(mode: Int): MeterReadings {
    val liveMode = if (tx || txRequested) 1 else 0
    if (link != RigState.Link.CONNECTED) return MeterReadings(-1, -1, liveMode, -1)
    return MeterReadings(meterRaw(this, mode), swrMeter, liveMode, meterRaw(this, liveMode))
}

private fun swrColor(raw: Int) = when {
    raw >= 80 -> Pal.Red     // 2.0
    raw >= 48 -> Pal.Amber   // 1.5
    else -> Pal.Text2
}

@Composable
private fun MeterPanel(mode: Int, model: RigModel, hz: Long, ic9700Limit: Float?, onSelect: () -> Unit) {
    val readings by remember(mode) {
        Ic705.state.map { it.meterReadings(mode) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(mode) { Ic705.state.value.meterReadings(mode) })
    val title = meterName(mode)
    val scale = remember(mode, model, hz, ic9700Limit) {
        if (mode == 0) listOf("S0" to 0f, "S3" to .17f, "S5" to .28f, "S7" to .39f,
            "S9" to .49f, "+20" to .64f, "+40" to .80f, "+60" to 1f)
        else meterScale(mode, model, hz, ic9700Limit).split(Regex(" {2,}")).mapIndexed { i, label -> label to i.toFloat() }
    }
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    // Read live values only when drawing. Preserve the accessible value and click action.
    Canvas(Modifier.fillMaxWidth().height(48.dp).clickable(onClickLabel = "选择仪表", onClick = onSelect)
        .semantics { contentDescription = "$title ${meterText(readings.selected, mode, model, hz, ic9700Limit)}" }
        .padding(horizontal = 3.dp).graphicsLayer()) {
        val snapshot = readings
        val value = snapshot.selected
        val level = meterFraction(value, mode, model, hz)
        val canvas = drawContext.canvas.nativeCanvas
        paint.textSize = 12.sp.toPx()
        paint.isFakeBoldText = true
        paint.color = Pal.Text2.toArgb()
        paint.textAlign = android.graphics.Paint.Align.LEFT
        canvas.drawText("$title  ▾", 0f, 14.dp.toPx(), paint)
        paint.textAlign = android.graphics.Paint.Align.CENTER
        val extra = snapshot.liveMode != mode && size.width >= 288.dp.toPx()
        if (mode != 2) {
            paint.color = swrColor(snapshot.swr).toArgb()
            canvas.drawText("SWR " + meterText(snapshot.swr, 2, model, hz, ic9700Limit),
                size.width * (if (extra) .42f else .5f), 14.dp.toPx(), paint)
        }
        if (extra) {
            paint.color = (if (meterOverRange(snapshot.live, snapshot.liveMode, model)) Pal.Red else Pal.Text2).toArgb()
            canvas.drawText(meterText(snapshot.live, snapshot.liveMode, model, hz, ic9700Limit),
                size.width * (if (mode == 2) .5f else .67f), 14.dp.toPx(), paint)
        }
        paint.color = when {
            mode == 2 -> swrColor(value)
            meterOverRange(value, mode, model) -> Pal.Red
            else -> Pal.Cyan
        }.toArgb()
        paint.textAlign = android.graphics.Paint.Align.RIGHT
        canvas.drawText(meterText(value, mode, model, hz, ic9700Limit), size.width, 14.dp.toPx(), paint)
        val gap = 1.dp.toPx()
        val stride = (size.width + gap) / 30
        val bar = androidx.compose.ui.geometry.Size(stride - gap, 8.dp.toPx())
        for (i in 0 until 30) {
            val color = when {
                i + .5f > level * 30 -> Pal.IcomBlueDeep
                (mode == 0 && i >= 15) || i >= 24 -> Pal.Red
                mode == 0 -> Pal.IcomBlueBright
                i >= 17 -> Pal.Amber
                else -> Pal.Cyan
            }
            drawRect(color, Offset(i * stride, 20.dp.toPx()), bar)
        }
        paint.isFakeBoldText = false
        paint.textSize = 10.sp.toPx()
        for ((label, fraction) in scale) {
            paint.textAlign = when (fraction) {
                0f -> android.graphics.Paint.Align.LEFT
                1f -> android.graphics.Paint.Align.RIGHT
                else -> android.graphics.Paint.Align.CENTER
            }
            paint.color = (if (label.startsWith("+")) Pal.Red else Pal.Text2).toArgb()
            canvas.drawText(label, size.width * fraction, 43.dp.toPx(), paint)
        }
    }
}


@Composable
private fun AdvancedFunctionRow(rig: RigState, enabled: Boolean, model: RigModel, scopeEnabled: Boolean, onTone: () -> Unit, onDuplex: () -> Unit, onAtu: () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp), maxItemsInEachRow = 3) {
        val notchLabel = when { rig.manualNotch == 1 -> "MN"; rig.autoNotch == 1 -> "AN"; else -> "NOTCH" }
        QuickCell(notchLabel, rig.autoNotch == 1 || rig.manualNotch == 1, enabled && supportsNotch(rig, model), Modifier.weight(1f)) {
            when {
                rig.manualNotch == 1 -> Ic705.setManualNotch(false)
                rig.autoNotch == 1 -> {
                    Ic705.setAutoNotch(false)
                    if (supportsManualNotch(rig)) Ic705.setManualNotch(true)
                }
                else -> Ic705.setAutoNotch(true)
            }
        }
        QuickCell(if (rig.split == 0x01) "SPLIT ON" else "SPLIT", rig.split == 0x01, enabled && supportsSplit(rig, model), Modifier.weight(1f)) {
            Ic705.setSplit(if (rig.split == 0x01) 0 else 0x01)
        }
        QuickCell(toneLabel(rig), rig.toneMode > 0, enabled && supportsTone(rig, model), Modifier.weight(1f), onClick = onTone)
        QuickCell(if (supportsTbw(rig, model) && rig.tbw >= 0) "TBW${rig.tbw}" else "TBW", supportsTbw(rig, model) && rig.tbw >= 0, enabled && supportsTbw(rig, model), Modifier.weight(1f)) {
            Ic705.setTbw(if (rig.tbw in 0..1) rig.tbw + 1 else 0)
        }
        QuickCell(duplexLabel(rig), rig.split == 0x11 || rig.split == 0x12, enabled && supportsDup(rig, model), Modifier.weight(1f), onClick = {
            val next = when (rig.split) { 0x11 -> 0x12; 0x12 -> 0x10; else -> 0x11 }
            val offset = rig.offsetHz.takeIf { it > 0L } ?: defaultOffset(rig.freqHz)
            Ic705.setDuplex(next, offset)
        }, onLongClick = onDuplex)
        QuickCell(if (rig.compressor == 1) "COMP ON" else "COMP", rig.compressor == 1, enabled && supportsComp(rig, model), Modifier.weight(1f)) {
            Ic705.setCompressor(rig.compressor != 1)
        }
        QuickCell(if (rig.monitor == 1) "MONI ON" else "MONI", rig.monitor == 1, enabled && supportsMoni(rig, model), Modifier.weight(1f)) {
            Ic705.setMonitor(rig.monitor != 1)
        }
        if (model.atuAvailable(rig.freqHz, rig.mode)) {
            val prefix = if (model.id == RigModels.IC705.id) "AH-705" else "ATU"
            val label = when (rig.atu) { 2 -> "$prefix 调谐"; 1 -> "$prefix ON"; else -> prefix }
            QuickCell(label, rig.atu > 0, enabled, Modifier.weight(1f), onClick = onAtu)
        }
        if (model.hasSatelliteMode) {
            QuickCell(if (rig.satelliteMode == 1) "SAT ON" else "SAT", rig.satelliteMode == 1, enabled, Modifier.weight(1f)) {
                Ic705.setSatelliteMode(rig.satelliteMode != 1)
            }
            if (scopeEnabled) QuickCell(if (rig.scopeReceiver == 1) "频谱SUB" else "频谱MAIN", rig.scopeReceiver == 1, enabled, Modifier.weight(1f)) {
                Ic705.setScopeReceiver(rig.scopeReceiver != 1)
            }
            if (model.hasIpPlus) QuickCell(if (rig.ipPlus == 1) "IP+ ON" else "IP+", rig.ipPlus == 1, enabled, Modifier.weight(1f)) {
                Ic705.setIpPlus(rig.ipPlus != 1)
            }
        }
    }
}

@Composable
private fun AtuControlDialog(rig: RigState, enabled: Boolean, onTune: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { uk.hamdigital.ui.Text("天调 ATU") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                uk.hamdigital.ui.Text(
                    when (rig.atu) {
                        1 -> "当前：天调已开启"
                        2 -> "当前：正在调谐"
                        else -> "当前：天调关闭"
                    },
                    color = if (rig.atu > 0) Pal.Green else Pal.Text2,
                    fontSize = 12.sp,
                )
                OutlinedButton({ Ic705.setAtu(false); onDismiss() }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                    uk.hamdigital.ui.Text("关闭天调")
                }
                OutlinedButton({ Ic705.setAtu(true); onDismiss() }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                    uk.hamdigital.ui.Text("开启天调")
                }
                Button(
                    onClick = { onTune(); onDismiss() },
                    enabled = enabled && rig.atu != 2,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Pal.Amber),
                ) {
                    uk.hamdigital.ui.Text("开始调谐", color = Color.White, fontWeight = FontWeight.Bold)
                }
                uk.hamdigital.ui.Text("调谐前请连接天线或假负载。调谐会短暂发射，请确认频率和功率设置。", color = Pal.Amber, fontSize = 10.sp, lineHeight = 15.sp)
            }
        },
        confirmButton = { TextButton(onDismiss) { uk.hamdigital.ui.Text("关闭") } },
    )
}

private fun toneLabel(rig: RigState): String = when (rig.toneMode) { 1 -> "TONE"; 2 -> "TSQL"; 3 -> "DTCS"; else -> "TONE" }
private fun duplexLabel(rig: RigState): String = when (rig.split) { 0x11 -> "DUP-"; 0x12 -> "DUP+"; else -> "DUP" }
private fun defaultOffset(hz: Long): Long = if (hz in 118_000_000L..174_000_000L || hz in 400_000_000L..470_000_000L) 600_000L else 5_000_000L
private fun supportsNotch(rig: RigState, model: RigModel) = model.hasNotch && supportsAutoNotch(rig)
private fun supportsAutoNotch(rig: RigState) = rig.mode in setOf("USB", "LSB", "AM", "FM")
private fun supportsManualNotch(rig: RigState) = rig.mode in setOf("USB", "LSB", "AM", "CW", "CW-R", "RTTY", "RTTY-R")
private fun supportsSplit(rig: RigState, model: RigModel) = model.hasVfoB && rig.mode.isNotBlank() && rig.mode !in setOf("WFM", "DV", "DD")
private fun supportsTone(rig: RigState, model: RigModel) = model.hasTone && rig.mode == "FM"
private fun supportsTbw(rig: RigState, model: RigModel) = model.hasTbw && !rig.data && (rig.mode == "USB" || rig.mode == "LSB")
private fun supportsNb(rig: RigState) = rig.mode.isNotBlank() && !rig.mode.startsWith("FM") && rig.mode != "WFM" && rig.mode != "DV"
private fun supportsDup(rig: RigState, model: RigModel) = model.hasDuplex && rig.mode == "FM"
private fun supportsComp(rig: RigState, model: RigModel) = model.hasCompressor && !rig.data && (rig.mode == "USB" || rig.mode == "LSB")
private fun supportsMoni(rig: RigState, model: RigModel) = model.hasMonitor && !rig.data && rig.mode in setOf("USB", "LSB", "AM", "CW", "CW-R", "RTTY", "RTTY-R", "FM")
private fun supportsFilter(rig: RigState) = rig.mode.isNotBlank() && rig.mode != "DV" && rig.mode != "DD" && rig.mode != "WFM"
private fun supportsPreamp(rig: RigState, model: RigModel) = model.id != RigModels.IC9700.id || rig.mode != "DD"
private fun supportsAtt(rig: RigState, model: RigModel) = model.id != RigModels.IC705.id || rig.freqHz <= 54_000_000L
private fun supportsAgc(rig: RigState) = rig.mode in setOf("USB", "LSB", "AM", "CW", "CW-R", "RTTY", "RTTY-R")
private fun supportsNr(rig: RigState, model: RigModel) = model.hasNoiseReduction && rig.mode !in setOf("WFM", "DV", "DD")

@Composable
private fun ToneControlDialog(
    rig: RigState,
    enabled: Boolean,
    onMode: (Int) -> Unit,
    onTone: (Int, Int) -> Unit,
    onDtcs: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences(TONE_MEMORY_PREFS, 0) }
    fun rememberedValue(valueMode: Int): Int {
        val key = toneMemoryKey(valueMode) ?: return 0
        val saved = prefs.getInt(key, 0)
        if (saved > 0) return saved
        return when (valueMode) {
            2 -> rig.tsqlTenths
            3 -> rig.dtcsCode
            else -> rig.toneTenths
        }
    }
    fun rememberValue(valueMode: Int, value: Int) {
        if (valueMode == 0 || value <= 0) return
        toneMemoryKey(valueMode)?.let { key -> prefs.edit().putInt(key, value).apply() }
        prefs.edit().putInt(TONE_MEMORY_LAST_ACTIVE_MODE, valueMode).apply()
    }

    val initialMode = prefs.getInt(TONE_MEMORY_MODE, rig.toneMode).coerceIn(0, 3)
    var mode by remember { mutableIntStateOf(initialMode) }
    val values = if (mode == 3) DTCS_CODES else CTCSS_TENTHS
    var selected by remember { mutableIntStateOf(rememberedValue(initialMode)) }

    fun chooseMode(value: Int) {
        mode = value
        selected = rememberedValue(value)
        prefs.edit().putInt(TONE_MEMORY_MODE, value).apply()
        if (value != 0 && selected > 0) rememberValue(value, selected)
        onMode(value)
    }

    fun chooseValue(value: Int) {
        selected = value
        rememberValue(mode, value)
        prefs.edit().putInt(TONE_MEMORY_MODE, mode).apply()
        if (mode == 3) onDtcs(value) else onTone(mode, value)
    }

    fun valueLabel(valueMode: Int, value: Int): String = when (valueMode) {
        3 -> "DTCS ${"%03d".format(value)}"
        2 -> "TSQL ${toneChoiceLabel(value)} Hz"
        else -> "TONE ${toneChoiceLabel(value)} Hz"
    }

    val lastActiveMode = prefs.getInt(TONE_MEMORY_LAST_ACTIVE_MODE, rig.toneMode.coerceIn(1, 3)).coerceIn(1, 3)
    val lastActiveValue = rememberedValue(lastActiveMode)
    val selectionText = when {
        mode != 0 && selected > 0 -> "当前选择：" + valueLabel(mode, selected)
        mode == 0 && lastActiveValue > 0 -> "哑音频已关闭 · 上次 " + valueLabel(lastActiveMode, lastActiveValue)
        mode == 0 -> "哑音频已关闭"
        else -> "当前为 " + valueLabel(mode, 0).substringBefore(' ') + "，尚未选择哑音值"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { uk.hamdigital.ui.Text("TONE / 哑音频") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0 to "关", 1 to "TONE", 2 to "TSQL", 3 to "DTCS").forEach { (value, label) ->
                        ArchPressable(onClick = { chooseMode(value) }, enabled = enabled, modifier = Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp))
                                    .background(if (mode == value) Pal.IcomBlue else Pal.Surface2)
                                    .border(1.dp, if (mode == value) Color.White.copy(alpha = 0.35f) else Pal.Border, RoundedCornerShape(9.dp)),
                                contentAlignment = Alignment.Center,
                            ) { uk.hamdigital.ui.Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(Pal.IcomBlue.copy(alpha = 0.18f))
                        .border(1.dp, Pal.IcomBlue.copy(alpha = 0.9f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    uk.hamdigital.ui.Text(selectionText, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                if (mode == 0) {
                    uk.hamdigital.ui.Text("关闭模拟和数字哑音频。上次选择会保留，重新开启时可继续使用。", color = Pal.Muted, fontSize = 11.sp)
                } else {
                    uk.hamdigital.ui.Text(if (mode == 3) "DTCS 数字哑音" else "CTCSS 模拟哑音", color = Pal.Muted, fontSize = 11.sp)
                    values.chunked(if (mode == 3) 5 else 4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            row.forEach { value ->
                                val isSelected = selected == value
                                ArchPressable(
                                    onClick = { chooseValue(value) },
                                    enabled = enabled,
                                    modifier = Modifier.weight(1f).height(42.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        Modifier.fillMaxSize().clip(RoundedCornerShape(7.dp))
                                            .background(if (isSelected) Pal.IcomBlue else Pal.Surface2)
                                            .border(if (isSelected) 2.dp else 1.dp, if (isSelected) Color.White else Pal.Border, RoundedCornerShape(7.dp)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        uk.hamdigital.ui.Text(
                                            if (mode == 3) "%03d".format(value) else toneChoiceLabel(value),
                                            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.82f),
                                            fontSize = 9.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                            repeat((if (mode == 3) 5 else 4) - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { uk.hamdigital.ui.Text("完成") } },
    )
}

private fun toneChoiceLabel(tenths: Int): String = "%.1f".format(tenths / 10.0)

@Composable
private fun DuplexControlDialog(rig: RigState, maxHz: Long, enabled: Boolean, onApply: (Int, Long) -> Unit, onDismiss: () -> Unit) {
    val initialOffset = if (rig.offsetHz > 0) rig.offsetHz else defaultOffset(rig.freqHz)
    var mode by remember(rig.split) { mutableIntStateOf(rig.split) }
    var offset by remember(rig.offsetHz, rig.freqHz) { mutableLongStateOf(initialOffset) }
    var offsetText by remember(rig.offsetHz, rig.freqHz) { mutableStateOf(formatOffsetMHz(initialOffset)) }
    val manualOffset = parseOffsetMHz(offsetText, maxHz)
    val shownMode = Ic705Codec.duplexMode(mode)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { uk.hamdigital.ui.Text("DUP / 频差") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                uk.hamdigital.ui.Text(
                    "当前频差：" + if (shownMode == 0x10) "关闭" else formatHz(manualOffset ?: offset),
                    color = Pal.Muted,
                    fontSize = 11.sp,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(0x10 to "OFF", 0x11 to "DUP-", 0x12 to "DUP+").forEach { (value, label) ->
                        ArchPressable(onClick = { mode = value }, enabled = enabled, modifier = Modifier.weight(1f).height(38.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(9.dp)).background(if (shownMode == value) Pal.IcomBlue else Pal.Surface2).border(1.dp, if (shownMode == value) Color.White.copy(alpha = 0.35f) else Pal.Border, RoundedCornerShape(9.dp)), contentAlignment = Alignment.Center) {
                                uk.hamdigital.ui.Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                uk.hamdigital.ui.Text("快捷频差", color = Pal.Text2, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                listOf(600_000L, 1_600_000L, 5_000_000L, 7_600_000L).chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { value ->
                            ArchPressable(onClick = {
                                offset = value
                                offsetText = formatOffsetMHz(value)
                            }, enabled = enabled, modifier = Modifier.weight(1f).height(35.dp), contentAlignment = Alignment.Center) {
                                Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(if (offset == value && manualOffset == value) Pal.IcomBlue else Pal.Surface2).border(1.dp, Pal.Border, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                                    uk.hamdigital.ui.Text(stepLabelLong(value), color = Color.White, fontSize = 9.sp)
                                }
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                OutlinedTextField(
                    value = offsetText,
                    onValueChange = {
                        offsetText = it
                        parseOffsetMHz(it, maxHz)?.let { value -> offset = value }
                    },
                    enabled = enabled,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { uk.hamdigital.ui.Text("手动频差（MHz）") },
                    supportingText = {
                        uk.hamdigital.ui.Text(
                            if (offsetText.isNotBlank() && manualOffset == null) "请输入 0.0001 至 ${formatOffsetMHz(maxHz)} MHz 的频差"
                            else "输入后可直接应用，预设值也可以继续修改",
                            color = if (offsetText.isNotBlank() && manualOffset == null) Pal.Red else Pal.Muted,
                            fontSize = 9.sp,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val duplex = Ic705Codec.duplexMode(mode)
                    onApply(duplex, manualOffset ?: offset)
                    onDismiss()
                },
                enabled = enabled && (Ic705Codec.duplexMode(mode) == 0x10 || manualOffset != null),
            ) { uk.hamdigital.ui.Text("应用") }
        },
        dismissButton = { TextButton(onDismiss) { uk.hamdigital.ui.Text("取消") } },
    )
}

internal fun parseOffsetMHz(text: String, maxHz: Long = 9_999_900L): Long? {
    val value = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
    if (!value.isFinite() || value <= 0.0 || value > maxHz / 1_000_000.0) return null
    val hz = (value * 1_000_000.0).roundToLong()
    val quantized = ((hz + 50L) / 100L) * 100L
    return quantized.takeIf { it in 100L..maxHz }
}

internal fun formatOffsetMHz(hz: Long): String {
    if (hz % 1_000_000L == 0L) return (hz / 1_000_000L).toString()
    return String.format(java.util.Locale.ROOT, "%.6f", hz / 1_000_000.0).trimEnd('0').trimEnd('.')
}

private fun stepLabelLong(hz: Long): String = if (hz % 1_000_000L == 0L) "${hz / 1_000_000} MHz" else "${hz / 1000} KHz"

@Composable
private fun QuickFunctionRow(
    rig: RigState, enabled: Boolean, model: RigModel, onSave: (() -> Unit)? = null,
    onTone: (() -> Unit)? = null, onDuplex: (() -> Unit)? = null,
) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp), maxItemsInEachRow = 3) {
        QuickCell("前置 ${when (rig.preamp) { 0 -> "关"; 1 -> "1"; 2 -> "2"; else -> "—" }}", rig.preamp > 0, enabled && supportsPreamp(rig, model), Modifier.weight(1f)) {
            val levels = if (model == RigModels.IC705 && rig.freqHz >= 108_000_000L) 2 else 3
            Ic705.setPreamp(if (rig.preamp in 1..2) (rig.preamp + 1) % levels else 1)
        }
        QuickCell(if (rig.att == 20) "衰减 20 dB" else "衰减 ATT", rig.att == 20, enabled && supportsAtt(rig, model), Modifier.weight(1f)) {
            Ic705.setAttenuator(if (rig.att == 20) 0 else 20)
        }
        QuickCell("AGC${when (rig.agc) { 1 -> "快"; 2 -> "中"; 3 -> "慢"; else -> "—" }}", rig.agc > 0, enabled && supportsAgc(rig), Modifier.weight(1f)) {
            Ic705.setAgc(if (rig.agc in 1..2) rig.agc + 1 else 1)
        }
        QuickCell("消噪 NB", rig.nb == 1, enabled && supportsNb(rig), Modifier.weight(1f)) { Ic705.setNoiseBlanker(rig.nb != 1) }
        val nrCurrent = if (rig.nr > 0 && rig.nrLevel > 0) nrValue(rig.nrLevel) else 0
        QuickCell("降噪 NR$nrCurrent", rig.nr == 1, enabled && supportsNr(rig, model), Modifier.weight(1f), onClick = {
            Ic705.setNrLevel(rawFromNr((nrCurrent + 1) % 10))
        }, onLongClick = { Ic705.setNrLevel(0) })
        if (onSave != null) QuickCell("存入本机", false, enabled, Modifier.weight(1f), onClick = onSave)
        else QuickCell("VFO A/B", false, enabled, Modifier.weight(1f)) { Ic705.toggleVfo() }
        if (model.hasDualWatch || model.receivers > 1) {
            QuickCell(if (rig.dualWatch == 1) "双频开" else "双频关", rig.dualWatch == 1, enabled, Modifier.weight(1f)) {
                Ic705.setDualWatch(rig.dualWatch != 1)
            }
            if (onSave == null) QuickCell(if (rig.mainSub == 1) "SUB" else "MAIN", rig.mainSub == 1, enabled, Modifier.weight(1f)) {
                Ic705.selectMainReceiver(rig.mainSub != 1)
            }
        }
        if (onTone != null && onDuplex != null) {
            QuickCell("亚音", rig.toneMode > 0, enabled && supportsTone(rig, model), Modifier.weight(1f), onClick = onTone)
            QuickCell("频差", rig.split in 0x11..0x12, enabled && supportsDup(rig, model), Modifier.weight(1f), onClick = onDuplex)
        } else if (supportsFilter(rig)) {
            QuickCell(if (rig.filter > 0) "FIL${rig.filter}" else "FIL", rig.filter > 0, enabled, Modifier.weight(1f)) {
                Ic705.setFilter(if (rig.filter in 1..2) rig.filter + 1 else 1)
            }
        }
    }
}

@Composable
internal fun QuickCell(label: String, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    ArchPressable(onClick = onClick, enabled = enabled, modifier = modifier.height(45.dp), contentAlignment = Alignment.Center, onLongClick = onLongClick) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp))
                .background(if (selected) Pal.Accent.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.055f))
                .border(1.dp, if (selected) Pal.Accent.copy(alpha = 0.72f) else Pal.Border, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            uk.hamdigital.ui.Text(label, color = if (!enabled) Pal.Muted else if (selected) Pal.Text else Pal.Text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

private fun meterRaw(r: RigState, mode: Int): Int = when (mode) {
    0 -> r.sMeter
    1 -> r.powerMeter
    2 -> r.swrMeter
    3 -> r.alcMeter
    4 -> r.compMeter
    5 -> r.vdMeter
    6 -> r.idMeter
    else -> -1
}

private fun meterName(mode: Int): String = when (mode) {
    0 -> "S 信号"
    1 -> "PO 功率"
    2 -> "SWR 驻波"
    3 -> "ALC"
    4 -> "COMP 压缩"
    5 -> "Vd 电压"
    6 -> "Id 电流"
    else -> "S 信号"
}

private fun meterScale(mode: Int, model: RigModel, hz: Long, ic9700Limit: Float?): String = when (mode) {
    0 -> "S0    S3    S5    S9    +60"
    1 -> when {
        model.id == RigModels.IC705.id -> "0%            100%"
        model.id != RigModels.IC9700.id -> "0 W            ${model.maxPowerW(hz).toInt()} W"
        ic9700Limit == null -> "0%            100%"
        else -> "0 W            ${ic9700Limit.wattText()} W"
    }
    2 -> "1.0            6.0"
    3 -> "0.0            2.0"
    4 -> "0 dB           ${model.compMeterMaxDb.toString().removeSuffix(".0")} dB"
    5 -> "0 V            16 V"
    6 -> "0 A             ${model.currentMeterMaxA.toInt()} A"
    else -> "S1    S5    S9    +64"
}

private val swrPoints = listOf(0 to 1f, 48 to 1.5f, 80 to 2f, 120 to 3f, 240 to 6f)
private val alcPoints = listOf(0 to 0f, 120 to 1f, 255 to 2f)

// IC-9700 CI-V Reference Guide p. 5: 15 11 reports a nonlinear percentage,
// with 143 = 50% and 213 = 100%. The existing intermediate points also match
// Hamlib IC9700_RFPOWER_METER_CAL. 183 is 75% of full scale, not 75 watts.
private val poPoints = listOf(0 to 0f, 21 to 5f, 43 to 10f, 65 to 15f, 83 to 20f,
    95 to 25f, 105 to 30f, 114 to 35f, 124 to 40f, 143 to 50f, 183 to 75f, 213 to 100f, 255 to 120f)

private fun meterValue(raw: Int, mode: Int, model: RigModel, hz: Long): Float {
    return when (mode) {
        1 -> {
            val level = interpolate(raw, poPoints)
            when (model.id) {
                RigModels.IC9700.id, RigModels.IC705.id -> level
                else -> level.coerceAtMost(model.maxPowerW(hz))
            }
        }
        2 -> interpolate(raw, swrPoints)
        3 -> interpolate(raw, alcPoints)
        4 -> interpolate(raw, listOf(0 to 0f, 130 to 15f, 241 to model.compMeterMaxDb))
        5 -> Ic705Codec.supplyVoltage(raw)
        6 -> Ic705Codec.supplyCurrent(raw, model.currentMeterMaxA)
        else -> raw.toFloat()
    }
}

internal fun meterFraction(raw: Int, mode: Int, model: RigModel, hz: Long): Float {
    if (raw < 0) return 0f
    val value = meterValue(raw, mode, model, hz)
    return when (mode) {
        0 -> if (raw <= 120) raw / 240f else .5f + (raw - 120) / 242f
        1 -> value / if (model == RigModels.IC9700 || model == RigModels.IC705) 100f else model.maxPowerW(hz)
        2 -> (value - 1f) / 5f
        3 -> value / 2f
        4 -> value / model.compMeterMaxDb
        5 -> value / 16f
        6 -> value / model.currentMeterMaxA
        else -> 0f
    }.coerceIn(0f, 1f)
}

private fun meterOverRange(raw: Int, mode: Int, model: RigModel) =
    (mode == 0 && raw > 120) || (mode == 1 && (model == RigModels.IC9700 || model == RigModels.IC705) && raw > 213)

internal fun meterText(raw: Int, mode: Int, model: RigModel, hz: Long, ic9700Limit: Float?): String {
    if (raw < 0) return "—"
    val value = meterValue(raw, mode, model, hz)
    return when (mode) {
        0 -> when {
            raw <= 0 -> "S0"
            raw < 120 -> "S${(raw * 9 / 119).coerceIn(1, 9)}"
            raw == 120 -> "S9"
            else -> "S9+${((raw - 120) * 64 / 121).coerceAtLeast(1)}"
        }
        1 -> when {
            model.id != RigModels.IC9700.id && model.id != RigModels.IC705.id -> "%.1f W".format(value)
            raw > 255 -> "异常"
            meterOverRange(raw, mode, model) -> ">100%"
            model.id == RigModels.IC705.id || ic9700Limit == null -> "%.1f%%".format(value)
            else -> "≈%.1f W".format(value * ic9700Limit / 100f)
        }
        2, 3 -> "%.1f".format(value)
        4 -> "%.1f dB".format(value)
        5 -> "%.1f V".format(value)
        6 -> "%.2f A".format(value)
        else -> "—"
    }
}

private fun interpolate(raw: Int, points: List<Pair<Int, Float>>): Float {
    val x = raw.coerceIn(points.first().first, points.last().first)
    for (i in 0 until points.size - 1) {
        val a = points[i]; val b = points[i + 1]
        if (x <= b.first) {
            val f = (x - a.first).toFloat() / (b.first - a.first).coerceAtLeast(1)
            return a.second + (b.second - a.second) * f
        }
    }
    return points.last().second
}

internal fun RigState.networkSquelchInfo(): String {
    fun status(value: Int) = when (value) { 0 -> "关闭"; 1 -> "开放"; else -> "未知" }
    val route = when (wlanAfSql) { 0 -> "常开"; 1 -> "跟随静噪"; else -> "未知" }
    val output = when (wlanOutput) {
        1 -> "WLAN 输出为 IF（中频），已暂停播放。改为 AF 后，其他 WLAN 客户端也将收到语音。"
        0 -> "WLAN 输出为 AF（语音）"
        else -> "WLAN 输出类型未知"
    }
    return "$output\n载波静噪 ${status(carrierSql)} · 综合静噪 ${status(toneSql)}\nWLAN AF SQL $route"
}

@Composable
private fun LevelSliderDialog(
    control: LevelControl, initialPercent: Int, ic9700Limit: Float?, sqlInfo: String?, canSelectAf: Boolean,
    onDismiss: () -> Unit, onApply: (Int) -> Unit,
) {
    var value by remember(control, initialPercent) { mutableFloatStateOf(initialPercent.coerceIn(0, 100).toFloat()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { uk.hamdigital.ui.Text(control.title + "  " + value.toInt() + "%", color = Pal.Text, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                uk.hamdigital.ui.Text(control.description, color = Pal.Muted, fontSize = 11.sp, lineHeight = 16.sp)
                if (sqlInfo != null) Text(sqlInfo, color = Pal.Cyan, fontSize = 12.sp, lineHeight = 17.sp)
                if (canSelectAf) {
                    TextButton(onClick = { Ic705.selectWlanAf() }) { Text("将电台 WLAN 输出改为 AF") }
                }
                if (control == LevelControl.POWER && ic9700Limit != null) {
                    val estimate = powerEstimate(value.toInt(), ic9700Limit)
                    Text("设定参考 $estimate · 额定上限 ${ic9700Limit.wattText()} W", color = Pal.Cyan, fontSize = 13.sp)
                }
                Spacer(Modifier.height(10.dp))
                Slider(value, { value = it }, valueRange = 0f..100f, steps = 99)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    uk.hamdigital.ui.Text("0%", color = Pal.Muted, fontSize = 10.sp)
                    uk.hamdigital.ui.Text("100%", color = Pal.Muted, fontSize = 10.sp)
                }
            }
        },
        confirmButton = { TextButton({ onApply(value.toInt()) }) { uk.hamdigital.ui.Text("应用", color = Pal.Cyan) } },
        dismissButton = { TextButton(onDismiss) { uk.hamdigital.ui.Text("取消") } },
    )
}


internal fun scopeSpanLabel(index: Int): String = listOf("±2.5k", "±5k", "±10k", "±25k", "±50k", "±100k", "±250k", "±500k").getOrNull(index) ?: "—"

internal fun nextScopeSpan(index: Int): Int = (index.coerceAtLeast(0) + 1) % 8
private fun percentValue(raw: Int): Int = Ic705Codec.levelPercent(raw)
private fun rawFromPercent(value: Int): Int = Ic705Codec.rawFromPercent(value)
private fun nrValue(raw: Int): Int = Ic705Codec.nrDisplay(raw)
private fun rawFromNr(value: Int): Int = Ic705Codec.nrRaw(value)

internal fun formatHz(hz: Long): String = if (hz <= 0) "—" else "%d.%03d.%03d".format(hz / 1_000_000, hz / 1000 % 1000, hz % 1000)

private fun bandLabel(hz: Long): String = BandPlan.labelFor(hz)

private fun currentModeCode(s: RigState): Int = when (s.mode) {
    "LSB" -> 0x00; "USB" -> 0x01; "AM" -> 0x02; "CW" -> 0x03; "RTTY" -> 0x04
    "FM" -> 0x05; "WFM" -> 0x06; "CW-R" -> 0x07; "RTTY-R" -> 0x08; "DV" -> 0x17
    "DD" -> 0x22; else -> 0x01
}

internal fun limitChannelName(name: String): String =
    if (name.codePointCount(0, name.length) <= 18) name else name.substring(0, name.offsetByCodePoints(0, 18))

internal fun parseChannels(raw: String): List<SavedChannel> = raw.lineSequence().mapNotNull { line ->
    val parts = line.split('|')
    if (parts.size < 3) return@mapNotNull null
    val hz = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
    val code = if (parts.size >= 4) parts[2].toIntOrNull() ?: 1 else (RigMode.entries.firstOrNull { it.name == parts[2] }?.ordinal?.let { listOf(1, 0, 3, 5, 23)[it] } ?: 1)
    val data = parts.size >= 4 && parts[3].toBoolean()
    val toneMode = parts.getOrNull(4)?.toIntOrNull() ?: 0
    val toneTenths = parts.getOrNull(5)?.toIntOrNull() ?: 0
    val legacyNineFields = parts.size == 9
    val tsqlTenths = if (legacyNineFields) 0 else parts.getOrNull(6)?.toIntOrNull() ?: 0
    val dtcsCode = if (legacyNineFields) parts[6].toIntOrNull() ?: 0 else parts.getOrNull(7)?.toIntOrNull() ?: 0
    val split = if (legacyNineFields) parts[7].toIntOrNull() ?: 0 else parts.getOrNull(8)?.toIntOrNull() ?: 0
    val offsetHz = if (legacyNineFields) parts[8].toLongOrNull() ?: 0L else parts.getOrNull(9)?.toLongOrNull() ?: 0L
    SavedChannel(parts[0].ifBlank { formatHz(hz) }, hz, code, data,
        toneMode, toneTenths, tsqlTenths, dtcsCode, split, offsetHz)
}.toList()

internal fun encodeChannels(channels: List<SavedChannel>): String =
    channels.filter { it.memory == null }.joinToString("\n") {
        "${it.name.replace('|', '/')}|${it.hz}|${it.modeCode}|${it.data}|${it.toneMode}|${it.toneTenths}|${it.tsqlTenths}|${it.dtcsCode}|${it.split}|${it.offsetHz}"
    }

private fun parseBandMemory(raw: String): Map<String, BandMemoryEntry> = raw.lineSequence().mapNotNull { line ->
    val parts = line.split('|')
    if (parts.size != 4) return@mapNotNull null
    val hz = parts[1].toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
    val mode = parts[2].toIntOrNull() ?: return@mapNotNull null
    parts[0] to BandMemoryEntry(hz, mode, parts[3].toBoolean())
}.toMap()

private fun encodeBandMemory(memory: Map<String, BandMemoryEntry>): String =
    memory.entries.joinToString("\n") { "${it.key.replace('|', '/')}|${it.value.hz}|${it.value.modeCode}|${it.value.data}" }

private fun filterText(hz: Int): String = when {
    hz <= 0 -> "—"
    hz < 1000 -> "$hz Hz"
    else -> "%.1f k".format(hz / 1000.0)
}

