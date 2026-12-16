package uk.hamdigital.ui

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.hamdigital.ArchFloatingPttService
import uk.hamdigital.ArchOverlayService
import uk.hamdigital.BuildConfigInfo
import uk.hamdigital.MainViewModel
import uk.hamdigital.Screen
import uk.hamdigital.Updater
import uk.hamdigital.RadioService
import uk.hamdigital.core.AudioChoice
import uk.hamdigital.core.Logbook
import uk.hamdigital.core.RadioProfile
import uk.hamdigital.core.RadioProfiles
import uk.hamdigital.core.RigModels
import uk.hamdigital.core.applyTo
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.IcomNet
import uk.hamdigital.rig.RigState
import uk.hamdigital.audio.VoiceTx

private val LOCATOR = Regex("^[A-Ra-r]{2}[0-9]{2}([A-Xa-x]{2})?$")
private const val CONNECTION = "connection"
private const val STATION = "station"
private const val AUDIO = "audio"
private const val DISPLAY = "display"
private const val FIRMWARE = "firmware"
private const val UPDATE = "update"
private const val ABOUT = "about"

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var active by remember { mutableStateOf<RadioProfile?>(null) }
    val rig by Ic705.state.collectAsStateWithLifecycle()
    val net by IcomNet.status.collectAsStateWithLifecycle()
    val loggedIn by IcomNet.loginState.collectAsStateWithLifecycle()
    val authAcceptedGeneration by IcomNet.authAcceptedGeneration.collectAsStateWithLifecycle()
    val authenticatedGeneration by IcomNet.authenticatedGeneration.collectAsStateWithLifecycle()
    var section by rememberSaveable { mutableStateOf<String?>(null) }
    var call by rememberSaveable { mutableStateOf(s.callsign) }
    var loc by rememberSaveable { mutableStateOf(s.locator) }
    var profiles by remember { mutableStateOf(emptyList<RadioProfile>()) }
    var saveName by rememberSaveable { mutableStateOf(false) }
    var profileName by rememberSaveable { mutableStateOf("") }
    var renameProfile by remember { mutableStateOf<RadioProfile?>(null) }
    var renameProfileName by rememberSaveable { mutableStateOf("") }
    var address by rememberSaveable { mutableStateOf(s.wifiIp.ifBlank { active?.address.orEmpty() }) }
    var user by rememberSaveable { mutableStateOf(s.wifiUser.ifBlank { active?.user.orEmpty() }) }
    var password by remember { mutableStateOf(active?.password.orEmpty()) }
    var defaults by rememberSaveable { mutableStateOf(s.useDefaultPorts) }
    var control by rememberSaveable { mutableStateOf(s.wifiPort.toString()) }
    var serial by rememberSaveable { mutableStateOf(s.wifiCivPort.toString()) }
    var audio by rememberSaveable { mutableStateOf(s.wifiAudioPort.toString()) }
    var gatewayCom by rememberSaveable { mutableStateOf(s.gatewayComPort.toString()) }
    var updateStatus by rememberSaveable { mutableStateOf("") }
    var profileError by rememberSaveable { mutableStateOf("") }
    var exitAsk by rememberSaveable { mutableStateOf(false) }
    var pendingProfile by remember { mutableStateOf<RadioProfile?>(null) }
    var pendingGeneration by remember { mutableStateOf(0L) }
    val updater = remember { (ctx as? Activity)?.let { Updater(it) } }
    val logs by Logbook.qsos.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) {
        updater?.resumePendingInstall()
        val (snapshot, activeId) = withContext(Dispatchers.IO) {
            RadioProfiles.loadSnapshot(ctx) to RadioProfiles.activeId(ctx)
        }
        if (snapshot.loadFailed) {
            profileError = "保存的电台档案读取失败。为避免覆盖数据，已禁止保存、删除和清除密码。"
            return@LaunchedEffect
        }
        val loadedActive = snapshot.profiles.firstOrNull { it.id == activeId }
        profiles = snapshot.profiles
        active = loadedActive
        if (loadedActive != null) {
            address = loadedActive.address
            user = loadedActive.user
            password = loadedActive.password
            defaults = loadedActive.useDefaultPorts
            control = loadedActive.controlPort.toString()
            serial = loadedActive.serialPort.toString()
            audio = loadedActive.audioPort.toString()
            gatewayCom = loadedActive.gatewayComPort.toString()
        }
        if (activeId.isNotBlank() && activeId in snapshot.unreadableIds) {
            password = ""
            profileError = "当前电台的保存密码无法从系统密钥库解密，请重新输入密码后保存。"
        }
    }
    BackHandler(enabled = section != null) { section = null }
    LaunchedEffect(authAcceptedGeneration, authenticatedGeneration, pendingProfile, pendingGeneration) {
        if (pendingProfile != null && pendingGeneration > 0L && (authAcceptedGeneration == pendingGeneration || authenticatedGeneration == pendingGeneration)) {
            val saved = withContext(Dispatchers.IO) {
                val ok = pendingProfile?.let { RadioProfiles.save(ctx, it) } == true
                ok to (RadioProfiles.load(ctx) to RadioProfiles.active(ctx))
            }
            profiles = saved.second.first
            active = saved.second.second
            if (!saved.first) profileError = "系统密钥库无法安全保存密码，请检查设备安全设置后重试。"
            pendingProfile = null
            pendingGeneration = 0L
        }
    }

    if (saveName) AlertDialog(
        onDismissRequest = { saveName = false },
        title = { uk.hamdigital.ui.Text("保存电台档案") },
        text = { OutlinedTextField(profileName, { profileName = it }, label = { uk.hamdigital.ui.Text("电台名称") }, singleLine = true) },
        confirmButton = {
            TextButton({
                val cp = if (defaults) 50001 else control.toIntOrNull() ?: 50001
                val sp = if (defaults) 50002 else serial.toIntOrNull() ?: 50002
                val ap = if (defaults) 50003 else audio.toIntOrNull() ?: 50003
                val old = profiles.firstOrNull { it.address == address.trim() && it.user == user.trim() }
                val profile = RadioProfile(
                    id = old?.id ?: java.util.UUID.randomUUID().toString(),
                    name = profileName.ifBlank { address.ifBlank { "电台" } },
                    address = address.trim(), user = user.trim(), password = password, model = s.rigModel,
                    controlPort = cp, serialPort = sp, audioPort = ap,
                    gatewayComPort = gatewayCom.toIntOrNull()?.coerceIn(1, 255) ?: 3,
                    useDefaultPorts = defaults,
                )
                scope.launch {
                    val (ok, loaded) = withContext(Dispatchers.IO) {
                        val saved = RadioProfiles.save(ctx, profile)
                        saved to (RadioProfiles.load(ctx) to RadioProfiles.active(ctx))
                    }
                    profiles = loaded.first
                    active = loaded.second
                    if (!ok) profileError = "系统密钥库无法安全保存密码，请检查设备安全设置后重试。"
                    saveName = false
                }
            }) { uk.hamdigital.ui.Text("保存") }
        },
        dismissButton = { TextButton({ saveName = false }) { uk.hamdigital.ui.Text("取消") } },
    )

    renameProfile?.let { profile ->
        AlertDialog(
            onDismissRequest = { renameProfile = null },
            title = { uk.hamdigital.ui.Text("编辑电台名称") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(renameProfileName, { renameProfileName = it }, label = { uk.hamdigital.ui.Text("电台名称") }, singleLine = true)
                    uk.hamdigital.ui.Text(profile.address, color = Pal.Muted, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton({
                    val value = renameProfileName.trim()
                    if (value.isBlank()) return@TextButton
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { RadioProfiles.rename(ctx, profile.id, value) }
                        if (!ok) {
                            profileError = "电台名称保存失败，请检查应用存储后重试。"
                            return@launch
                        }
                        val loaded = withContext(Dispatchers.IO) { RadioProfiles.load(ctx) to RadioProfiles.active(ctx) }
                        profiles = loaded.first
                        active = loaded.second
                        renameProfile = null
                    }
                }) { uk.hamdigital.ui.Text("保存") }
            },
            dismissButton = { TextButton({ renameProfile = null }) { uk.hamdigital.ui.Text("取消") } },
        )
    }

    if (profileError.isNotBlank()) AlertDialog(
        onDismissRequest = { profileError = "" },
        title = { uk.hamdigital.ui.Text("保存密码失败") },
        text = { uk.hamdigital.ui.Text(profileError) },
        confirmButton = { TextButton({ profileError = "" }) { uk.hamdigital.ui.Text("确定") } },
    )

    if (exitAsk) AlertDialog(
        onDismissRequest = { exitAsk = false },
        title = { uk.hamdigital.ui.Text("退出登录") },
        text = { uk.hamdigital.ui.Text("退出后将清除保存的电台密码。软关机和后台运行不会清除密码。") },
        confirmButton = {
            TextButton({
                uk.hamdigital.core.PttLock.lock()
                exitAsk = false
                IcomNet.suppressAutoLogin()
                IcomNet.disconnect {
                    scope.launch {
                        val cleared = withContext(Dispatchers.IO) { RadioProfiles.clearPasswords(ctx) }
                        RadioService.stop(ctx)
                        ArchOverlayService.stop(ctx)
                        if (!cleared) {
                            profileError = "无法安全清除保存的密码。为避免误以为已退出，已停止后台连接；请检查应用存储后重试。"
                            return@launch
                        }
                        vm.updateSettings { it.copy(wifiUser = "", audio = AudioChoice.WIFI) }
                        vm.show(Screen.Connect)
                    }
                }
            }) { uk.hamdigital.ui.Text("退出并清除密码", color = Pal.Red) }
        },
        dismissButton = { TextButton({ exitAsk = false }) { uk.hamdigital.ui.Text("取消") } },
    )

    val title = when (section) {
        CONNECTION -> "电台连接"
        STATION -> "我的台站"
        AUDIO -> "音频与发射"
        DISPLAY -> "显示与频谱"
        FIRMWARE -> "固件兼容"
        UPDATE -> "检查更新"
        ABOUT -> "关于与免责声明"
        else -> "设置"
    }
    ModeFrame(title, { if (section == null) vm.back() else section = null }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(key(section) { rememberScrollState() }).padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (section == null) {
                SettingsHome(
                    version = BuildConfigInfo.VERSION,
                    connected = rig.link == RigState.Link.CONNECTED,
                    callsign = s.callsign,
                    address = address,
                    modelName = RigModels.displayName(s.rigModel),
                    floatingPtt = s.floatingPtt,
                    refreshFps = s.scopeRefreshFps.takeIf { s.scopeEnabled },
                    showInlinePtt = s.showInlinePtt,
                    logCount = logs.size,
                    onSection = { section = it },
                    onLog = { vm.show(Screen.Log) },
                    onExit = { exitAsk = true },
                )
            } else when (section) {
                CONNECTION -> ConnectionSection(
                    s = s, profiles = profiles, active = active, address = address, user = user,
                    modelId = s.rigModel,
                    password = password, defaults = defaults, control = control, serial = serial, audio = audio,
                    gatewayCom = gatewayCom,
                    net = net, connected = rig.link == RigState.Link.CONNECTED,
                    onModel = { id ->
                        if (rig.link != RigState.Link.CONNECTED) {
                            vm.updateSettings { old -> old.copy(rigModel = id) }
                            Ic705.configureModel(id, s.civAddr)
                        }
                    },
                    onAddress = { address = it }, onUser = { user = it }, onPassword = { password = it },
                    onDefaults = { defaults = it }, onControl = { control = it }, onSerial = { serial = it }, onAudio = { audio = it },
                    onGatewayCom = { gatewayCom = it },
                    onAutoConnect = { enabled -> vm.updateSettings { it.copy(autoConnect = enabled) } },
                    onRenameProfile = { p ->
                        renameProfile = p
                        renameProfileName = p.displayName()
                    },
                    onUseProfile = { p ->
                        active = p
                        vm.updateSettings { p.applyTo(it) }
                        Ic705.configureModel(p.model, s.civAddr)
                        address = p.address; user = p.user; password = p.password
                        defaults = p.useDefaultPorts; control = p.controlPort.toString(); serial = p.serialPort.toString(); audio = p.audioPort.toString()
                        gatewayCom = p.gatewayComPort.toString()
                        scope.launch {
                            val loaded = withContext(Dispatchers.IO) {
                                RadioProfiles.markActive(ctx, p.id)
                                RadioProfiles.load(ctx) to RadioProfiles.active(ctx)
                            }
                            profiles = loaded.first
                            active = loaded.second
                        }
                    },
                    onDeleteProfile = { p ->
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) { RadioProfiles.delete(ctx, p.id) }
                            if (!deleted) {
                                profileError = "电台档案删除失败。为避免数据损坏，现有档案未被修改。"
                                return@launch
                            }
                            val loaded = withContext(Dispatchers.IO) {
                                RadioProfiles.load(ctx) to RadioProfiles.active(ctx)
                            }
                            profiles = loaded.first
                            active = loaded.second
                        }
                    },
                    onSaveProfile = { profileName = address.ifBlank { "电台" }; saveName = true },
                    onConnect = {
                        if (pendingGeneration > 0L || IcomNet.routeUse.value != IcomNet.RouteUse.IDLE) {
                            profileError = "已有电台连接任务正在进行，请等待完成或先断开。"
                            return@ConnectionSection
                        }
                        val gatewayModel = uk.hamdigital.core.RigModels.requiresGateway(s.rigModel)
                        val cp = if (gatewayModel || defaults) 50001 else control.toIntOrNull() ?: 0
                        val sp = if (gatewayModel || defaults) 50002 else serial.toIntOrNull() ?: 0
                        val ap = if (gatewayModel || defaults) 50003 else audio.toIntOrNull() ?: 0
                        val gatewayComValue = gatewayCom.toIntOrNull() ?: 0
                        val gatewayValid = !gatewayModel || gatewayComValue in 1..255
                        if (address.isNotBlank() && user.isNotBlank() && password.isNotBlank() && cp in 1..65535 && sp in 1..65535 && ap in 1..65535 && cp != sp && cp != ap && sp != ap && gatewayValid) {
                            vm.updateSettings { it.copy(rigModel = s.rigModel, wifiIp = address.trim(), wifiPort = cp, wifiCivPort = sp, wifiAudioPort = ap, gatewayComPort = if (gatewayValid) gatewayComValue else 3, useDefaultPorts = if (gatewayModel) true else defaults, wifiUser = user.trim(), audio = AudioChoice.WIFI) }
                            val old = profiles.firstOrNull { it.address == address.trim() && it.user == user.trim() }
                            val profile = (old ?: RadioProfile(name = address.trim(), address = address.trim(), user = user.trim(), password = password)).copy(
                                address = address.trim(), user = user.trim(), password = password, model = s.rigModel,
                                controlPort = cp, serialPort = sp, audioPort = ap,
                                gatewayComPort = gatewayCom.toIntOrNull()?.coerceIn(1, 255) ?: 3,
                                useDefaultPorts = if (gatewayModel) true else defaults,
                            )
                            pendingProfile = profile
                            val generation = IcomNet.connect(ctx, address.trim(), cp, user.trim(), password, if (defaults) -1 else sp, if (defaults) -1 else ap, powerOn = true, modelId = s.rigModel)
                            pendingGeneration = generation
                            if (generation <= 0L) {
                                pendingProfile = null
                                profileError = IcomNet.status.value.ifBlank { "无法启动连接任务" }
                            }
                        }
                    },
                    onDisconnect = {
                        pendingProfile = null
                        pendingGeneration = 0L
                        IcomNet.suppressAutoLogin()
                        // Changing the route must not clear saved credentials or background preferences.
                        IcomNet.disconnect()
                    },
                )
                STATION -> StationSection(call, loc, onCall = {
                    call = it.uppercase().filter { c -> c.isLetterOrDigit() || c == '/' }.take(12)
                    vm.updateSettings { old -> old.copy(callsign = call) }
                }, onLoc = {
                    loc = it.filter(Char::isLetterOrDigit).take(6)
                    if (loc.isBlank() || LOCATOR.matches(loc)) vm.updateSettings { old -> old.copy(locator = loc) }
                })
                AUDIO -> AudioSection(vm, s)
                DISPLAY -> DisplaySection(vm, s)
                FIRMWARE -> FirmwareSection()
                UPDATE -> UpdateSection(updater) { updateStatus = it }
                ABOUT -> AboutSection()
            }
            if (section == UPDATE && updateStatus.isNotBlank()) uk.hamdigital.ui.Text(updateStatus, color = Pal.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun SettingsHome(
    version: String,
    connected: Boolean,
    callsign: String,
    address: String,
    modelName: String,
    floatingPtt: Boolean,
    refreshFps: Int?,
    showInlinePtt: Boolean,
    logCount: Int,
    onSection: (String) -> Unit,
    onLog: () -> Unit,
    onExit: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp)) {
        uk.hamdigital.ui.Text("ARCH-ICOM海能达  " + version, color = Pal.Cyan, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        uk.hamdigital.ui.Text(if (connected) "电台已连接 · " + address else "电台未连接 · " + address.ifBlank { "尚未保存地址" }, color = if (connected) Pal.Green else Pal.Muted, fontSize = 12.sp)
    }
    GroupTitle("电台与操作")
    SettingsRow(Icons.Filled.Wifi, "电台连接", "内置 Tailscale · 电台档案与端口", Pal.Cyan) { onSection(CONNECTION) }
    SettingsRow(Icons.Filled.Person, "我的台站", callsign.ifBlank { "呼号与网格" }, Pal.Amber) { onSection(STATION) }
    SettingsRow(Icons.AutoMirrored.Filled.VolumeUp, "音频与发射", "音频输出 · 悬浮 PTT " + if (floatingPtt) "开" else "关", Color(0xFF70D4B4)) { onSection(AUDIO) }
    val scopeLabel = refreshFps?.let { "频谱 $it FPS" } ?: "频谱关"
    SettingsRow(Icons.Filled.Palette, "显示与频谱", "$scopeLabel · 屏幕 PTT " + if (showInlinePtt) "开" else "关", Color(0xFF65AFFF)) { onSection(DISPLAY) }
    SettingsRow(Icons.Filled.Memory, "机型与固件", modelName + " · 自动识别/手动选择", Pal.Cyan) { onSection(FIRMWARE) }
    GroupTitle("记录与帮助")
    SettingsRow(Icons.AutoMirrored.Filled.ListAlt, "通联日志记录", "$logCount 条通联", Pal.Green, onLog)
    SettingsRow(Icons.Filled.SystemUpdate, "检查更新", "在线检查并安装新版本", Pal.Cyan) { onSection(UPDATE) }
    SettingsRow(Icons.Filled.Info, "关于作者与免责声明", "版本、作者、许可证和安全说明", Pal.Muted) { onSection(ABOUT) }
    GroupTitle("账户")
    SettingsRow(Icons.AutoMirrored.Filled.Logout, "退出登录并清除密码", "软关机、后台运行不会清除保存的密码", Pal.Red, onExit)
}

@Composable
private fun ConnectionSection(
    s: uk.hamdigital.core.Settings, profiles: List<RadioProfile>, active: RadioProfile?, address: String, user: String,
    modelId: String,
    password: String, defaults: Boolean, control: String, serial: String, audio: String, gatewayCom: String,
    net: String, connected: Boolean,
    onModel: (String) -> Unit,
    onAddress: (String) -> Unit, onUser: (String) -> Unit, onPassword: (String) -> Unit, onDefaults: (Boolean) -> Unit,
    onControl: (String) -> Unit, onSerial: (String) -> Unit, onAudio: (String) -> Unit, onGatewayCom: (String) -> Unit,
    onAutoConnect: (Boolean) -> Unit,
    onUseProfile: (RadioProfile) -> Unit, onRenameProfile: (RadioProfile) -> Unit, onDeleteProfile: (RadioProfile) -> Unit, onSaveProfile: () -> Unit,
    onConnect: () -> Unit, onDisconnect: () -> Unit,
) {
    var changing by remember { mutableStateOf(false) }
    val route by IcomNet.routeUse.collectAsStateWithLifecycle()
    GroupTitle("连接方式")
    ArchCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TailnetSection(false, changing, { changing = it }, onDisconnect)
        }
    }
    GroupTitle("已保存的电台")
    ToggleRow("开机自动连接", "启动 APP 后自动连接上次使用的电台；关闭后仍保留地址、账户和密码", s.autoConnect, onAutoConnect)
    if (profiles.isEmpty()) uk.hamdigital.ui.Text("还没有保存电台。填写下方资料后点“保存为档案”。", color = Pal.Muted, fontSize = 12.sp)
    else uk.hamdigital.ui.Text("长按任意电台可编辑名称；名称会显示在登录页的设备选择中。", color = Pal.Muted, fontSize = 10.sp)
    profiles.forEach { p ->
        val current = active?.id == p.id
        Surface(color = if (current) Pal.Accent.copy(alpha = 0.22f) else Pal.Tert, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(horizontal = 9.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).pointerInput(p.id) { detectTapGestures(onLongPress = { onRenameProfile(p) }) }) {
                    uk.hamdigital.ui.Text(p.displayName(), color = if (current) Pal.Cyan else Pal.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    uk.hamdigital.ui.Text(uk.hamdigital.core.RigModels.displayName(p.model) + " · " + p.address + "   控制 " + p.controlPort + " / 串口 " + p.serialPort + " / 音频 " + p.audioPort + if (uk.hamdigital.core.RigModels.requiresGateway(p.model)) " / COM " + p.gatewayComPort else "", color = Pal.Muted, fontSize = 10.sp)
                }
                TextButton({ onUseProfile(p) }, enabled = !connected) { uk.hamdigital.ui.Text("使用", color = if (connected) Pal.Dim else Pal.Cyan, fontSize = 11.sp) }
                TextButton({ onDeleteProfile(p) }) { uk.hamdigital.ui.Text("删除", color = Pal.Red, fontSize = 11.sp) }
            }
        }
    }
    OutlinedButton(onSaveProfile, Modifier.fillMaxWidth().height(38.dp)) { uk.hamdigital.ui.Text("保存当前资料为电台档案") }
    GroupTitle("电台型号")
    ChoiceRow("自动识别（推荐）", modelId == uk.hamdigital.core.RigModels.AUTO, enabled = !connected) { onModel(uk.hamdigital.core.RigModels.AUTO) }
    uk.hamdigital.core.RigModels.selectableNetwork.forEach { model ->
        ChoiceRow(model.displayName, modelId == model.id, enabled = !connected) { onModel(model.id) }
    }
    if (modelId == uk.hamdigital.core.RigModels.AUTO) uk.hamdigital.ui.Text(
        "使用 RS-BA1 Server 网关时，必须选择与实际电台一致的型号并填写 Server 端虚拟 COM 口。",
        color = Pal.Amber,
        fontSize = 10.sp,
        lineHeight = 15.sp,
    )
    if (uk.hamdigital.core.RigModels.requiresGateway(modelId)) {
        GroupTitle("RS-BA1 网关")
        CompactField(gatewayCom, { onGatewayCom(it.filter(Char::isDigit).take(3)) }, "Server 端虚拟 COM 口（树莓派网关可保持 3）", Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
        uk.hamdigital.ui.Text("该号码必须与 Server PC 上使用的虚拟串口编号一致。ARCH-ICOM海能达 通过 UDP 建立 CI-V 通道，不需要手机上再安装虚拟串口驱动。", color = Pal.Muted, fontSize = 10.sp, lineHeight = 15.sp)
    }
    if (connected) uk.hamdigital.ui.Text("连接期间不能更改电台型号；请先断开连接。", color = Pal.Muted, fontSize = 10.sp)
    GroupTitle("网络地址")
    CompactField(address, onAddress, "地址（IP 或域名）", Modifier.fillMaxWidth())
    val gatewayModel = uk.hamdigital.core.RigModels.requiresGateway(modelId)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(if (gatewayModel) true else defaults, { if (!gatewayModel) onDefaults(it) })
        uk.hamdigital.ui.Text(if (gatewayModel) "网关固定端口 50001 / 50002 / 50003" else "使用默认端口 50001 / 50002 / 50003", color = Pal.Text, fontSize = 12.sp)
    }
    if (!gatewayModel && !defaults) Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        CompactField(control, onControl, "控制", Modifier.weight(1f))
        CompactField(serial, onSerial, "串口", Modifier.weight(1f))
        CompactField(audio, onAudio, "音频", Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        CompactField(user, onUser, "用户名", Modifier.weight(1f))
        CompactField(password, onPassword, "密码", Modifier.weight(1f), password = true)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Button(onConnect, Modifier.weight(1f).height(42.dp), enabled = !changing && route == IcomNet.RouteUse.IDLE) { uk.hamdigital.ui.Text("登录并开机") }
        OutlinedButton(onDisconnect, Modifier.weight(1f).height(42.dp), enabled = !changing && route == IcomNet.RouteUse.ACTIVE) { uk.hamdigital.ui.Text("断开") }
    }
    uk.hamdigital.ui.Text(net.ifBlank { if (connected) "已连接" else "未连接" }, color = if (connected) Pal.Green else Pal.Muted, fontSize = 11.sp)
    uk.hamdigital.ui.Text("外网使用请通过 WireGuard 或 Tailscale，不要直接暴露 UDP 50001–50003。", color = Pal.Amber, fontSize = 10.sp, lineHeight = 15.sp)
}

@Composable
private fun StationSection(call: String, loc: String, onCall: (String) -> Unit, onLoc: (String) -> Unit) {
    GroupTitle("本台资料")
    CompactField(call, onCall, "呼号", Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
    CompactField(loc, onLoc, "Maidenhead 网格", Modifier.fillMaxWidth(), isError = loc.isNotBlank() && !LOCATOR.matches(loc), keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
}

@Composable
private fun AudioSection(vm: MainViewModel, s: uk.hamdigital.core.Settings) {
    val ctx = LocalContext.current
    GroupTitle("后台")
    ToggleRow("后台常驻", "息屏或切到其他应用时保持电台连接；会持有低功耗锁，耗电略增", s.backgroundKeepAlive) { enabled ->
        vm.updateSettings {
            if (enabled) it.copy(backgroundKeepAlive = true)
            else it.copy(backgroundKeepAlive = false, backgroundAudio = false, floatingPtt = false,
                externalPttBackground = it.externalPttBackground && !uk.hamdigital.ExternalPttBroadcasts.isP60())
        }
        if (enabled) RadioService.start(ctx) else {
            if (!uk.hamdigital.ExternalPttBroadcasts.isP60()) RadioService.stop(ctx)
            ArchOverlayService.stop(ctx)
            ArchFloatingPttService.refresh(ctx)
        }
    }
    ToggleRow("后台音频", "APP 在后台时继续播放电台接收音频；默认开启，会略增耗电和流量", s.backgroundAudio) { enabled ->
        vm.updateSettings { it.copy(backgroundAudio = enabled, backgroundKeepAlive = if (enabled) true else it.backgroundKeepAlive) }
        if (enabled) RadioService.start(ctx)
    }
    GroupTitle("发射")
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val accessibilityEnabled = ArchFloatingPttService.isEnabled(ctx)
    val overlayPermission = ArchOverlayService.canDraw(ctx)
    ToggleRow("系统悬浮 PTT", "优先使用无障碍；小米等受限系统可改用悬浮窗权限。圆形 PTT 可拖到任意位置，切到桌面后仍可按住发射；松手、断线、锁定或退出时停发", s.floatingPtt) { enabled ->
        vm.updateSettings { it.copy(floatingPtt = enabled, backgroundKeepAlive = if (enabled) true else it.backgroundKeepAlive) }
        if (enabled) {
            RadioService.start(ctx)
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                micPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
            if (accessibilityEnabled) {
                ArchOverlayService.stop(ctx)
                ArchFloatingPttService.refresh(ctx)
            } else if (overlayPermission) {
                ArchFloatingPttService.refresh(ctx)
                ArchOverlayService.start(ctx)
            } else {
                ArchOverlayService.openPermissionSettings(ctx)
            }
        } else {
            ArchFloatingPttService.refresh(ctx)
            ArchOverlayService.stop(ctx)
        }
    }
    uk.hamdigital.ui.Text(
        when {
            accessibilityEnabled -> "无障碍悬浮窗已授权；切到桌面后悬浮 PTT 仍可使用。"
            overlayPermission -> "无障碍不可用或未授权，将使用系统悬浮窗权限；切到桌面后仍可使用。"
            else -> "无障碍和悬浮窗权限都未授权；请选择下方任一权限设置。"
        },
        color = if (accessibilityEnabled || overlayPermission) Pal.Green else Pal.Amber,
        fontSize = 11.sp,
        lineHeight = 16.sp,
    )
    OutlinedButton({ ArchFloatingPttService.openSettings(ctx) }, Modifier.fillMaxWidth()) {
        uk.hamdigital.ui.Text("打开无障碍权限设置")
    }
    OutlinedButton({ ArchOverlayService.openPermissionSettings(ctx) }, Modifier.fillMaxWidth()) {
        uk.hamdigital.ui.Text("打开系统悬浮窗权限设置")
    }
    ExternalPttSettings(vm, s)
    GroupTitle("发射音频")
    var txLevel by remember(s.txLevel) { mutableFloatStateOf(s.txLevel.toFloat()) }
    uk.hamdigital.ui.Text("发射音频电平 " + txLevel.toInt() + "%", color = Pal.Text, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
    Slider(txLevel, { txLevel = it }, valueRange = 0f..100f, onValueChangeFinished = { vm.updateSettings { it.copy(txLevel = txLevel.toInt()) } })
    VoiceInputSummary(vm, s)
    OutlinedButton({ vm.updateSettings { it.copy(txOk = false) }; uk.hamdigital.core.TxControl.licensed = false }, Modifier.fillMaxWidth()) { uk.hamdigital.ui.Text("重新显示发射许可提示") }
}

@Composable
private fun VoiceInputSummary(vm: MainViewModel, s: uk.hamdigital.core.Settings) {
    val status by IcomNet.voiceStatus.collectAsStateWithLifecycle()
    val info = status ?: return
    val rig by Ic705.state.collectAsStateWithLifecycle()
    val input by VoiceTx.inputPeak.collectAsStateWithLifecycle()
    val output by VoiceTx.outputPeak.collectAsStateWithLifecycle()
    val sampled by VoiceTx.hasSamples.collectAsStateWithLifecycle()
    val active by VoiceTx.active.collectAsStateWithLifecycle()
    var boost by remember(s.voiceBoostDb) { mutableFloatStateOf(s.voiceBoostDb.toFloat()) }
    Text("网络语音增益  +${kotlin.math.round(boost).toInt()} dB", color = Pal.Text, fontSize = 12.sp)
    Slider(boost, { boost = it }, valueRange = 0f..18f, steps = 5, enabled = !active,
        onValueChangeFinished = { vm.updateSettings { it.copy(voiceBoostDb = kotlin.math.round(boost).toInt()) } })
    Text("仅用于直连语音。0 dB 关闭增益，调高时自动限制峰值。", color = Pal.Text2, fontSize = 12.sp)
    val port = info.port
    val mode = if (rig.data) "DATA MOD" else "DATA OFF MOD"
    val source = info.source(rig.data)
    val level = if (info.level < 0) "—" else "${(info.level * 100 + 127) / 255}%"
    Text("电台输入 · $mode  ${port.sourceName(source)}", color = Pal.Text, fontSize = 13.sp)
    Text("${port.label} MOD Level  $level", color = if (info.level == 0) Pal.Amber else Pal.Text2, fontSize = 13.sp)
    val hint = when {
        info.restoreKey >= 0 && !active -> {
            val previous = if (info.restoreKey == port.data) "DATA MOD" else "DATA OFF MOD"
            "尚未确认 $previous 已恢复到 ${port.sourceName(info.restoreValue)}，请核对电台输入。"
        }
        info.level == 0 -> "电台的网络调制电平为零，请在电台的 MOD Input 中调高。"
        source < 0 -> "正在读取电台的调制输入。"
        source == port.network -> "电台已选择网络语音输入。"
        else -> "使用语音 PTT 时临时切换到 ${port.label}，松开后恢复原输入。"
    }
    Text(hint, color = Pal.Text2, fontSize = 12.sp)
    if (sampled) {
        fun peak(value: Int) = if (value == 0) "无信号" else "${(20 * kotlin.math.log10(value / 32768.0)).toInt()} dBFS"
        val label = if (active) "当前峰值" else "上次峰值"
        Text("$label · 麦克风 ${peak(input)} · 输出 ${peak(output)}", color = Pal.Text2, fontSize = 12.sp)
    }
}

@Composable
private fun DisplaySection(vm: MainViewModel, s: uk.hamdigital.core.Settings) {
    GroupTitle("首页布局")
    ToggleRow("显示频谱和瀑布图", "关闭后停止请求频谱数据，保留接收音频和仪表。", s.scopeEnabled) { enabled ->
        vm.updateSettings { it.copy(scopeEnabled = enabled) }
    }
    val pttDefault = if (uk.hamdigital.ExternalPttBroadcasts.hasBuiltInPtt()) "本机有实体键，默认关闭。" else ""
    ToggleRow("显示屏幕 PTT", pttDefault + "关闭后发射锁移至顶栏，实体键和悬浮 PTT 不受影响。", s.showInlinePtt) { enabled ->
        vm.updateSettings { it.copy(showInlinePtt = enabled) }
    }
    if (!s.scopeEnabled) return
    GroupTitle("频谱刷新")
    uk.hamdigital.ui.Text("选择每秒最多绘制的帧数。降低帧率可减少绘制负担。", color = Pal.Muted, fontSize = 12.sp)
    Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(30, 20, 15, 10, 5).forEach { fps ->
            FilterChip(s.scopeRefreshFps == fps, { vm.updateSettings { it.copy(scopeRefreshFps = fps) } }, { uk.hamdigital.ui.Text("$fps", fontSize = 14.sp) }, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun FirmwareSection() {
    GroupTitle("兼容范围")
    uk.hamdigital.ui.Text("ARCH-ICOM海能达 当前支持 16 个 ICOM 机型连接档案。型号可从 CI-V 地址自动识别，也可在“电台连接”中手动指定。", color = Pal.Text2, fontSize = 12.sp, lineHeight = 17.sp)
    uk.hamdigital.ui.Text("无内置 LAN/WiFi 的 USB 机型（包括 IC-7300、IC-7100 等）；ARCH-ICOM海能达 通过用户自己的 RS-BA1 Server PC 网关连接，并要求填写网关虚拟 COM 口编号。本应用不会把 USB 网关机型伪装成内置 LAN 机型。", color = Pal.Amber, fontSize = 12.sp, lineHeight = 17.sp)
    uk.hamdigital.ui.Text("远程发射必须开启电台本机 TX Time-out Timer，并确认假负载或天线、功率与 SWR。", color = Pal.Muted, fontSize = 11.sp, lineHeight = 16.sp)
}

@Composable
private fun UpdateSection(updater: Updater?, onStatus: (String) -> Unit) {
    GroupTitle("在线更新")
    Button({ updater?.check(false, onStatus) }, Modifier.fillMaxWidth().height(44.dp)) { uk.hamdigital.ui.Text("检查更新") }
    uk.hamdigital.ui.Text("更新会保留登录地址、用户名、密码、频道和波段记忆。", color = Pal.Muted, fontSize = 11.sp)
}

@Composable
private fun AboutSection() {
    GroupTitle("关于作者")
    uk.hamdigital.ui.Text("ARCH-ICOM海能达  " + BuildConfigInfo.VERSION, color = Pal.Cyan, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    uk.hamdigital.ui.Text("作者：BG2GA", color = Pal.Text, fontSize = 13.sp)
    uk.hamdigital.ui.Text("邮箱：bg2ga@by2aa.org.cn", color = Pal.Text2, fontSize = 12.sp)
    uk.hamdigital.ui.Text("项目主页：https://arch.hljrsa.cn", color = Pal.Text2, fontSize = 12.sp)
    GroupTitle("许可证")
    uk.hamdigital.ui.Text("GNU GPL v3.0。软件包含 GPL-3.0、MIT、BSD、LGPL 等开源代码，完整许可证与来源随源码包提供。", color = Pal.Muted, fontSize = 11.sp, lineHeight = 16.sp)
    GroupTitle("免责声明与使用风险")
    uk.hamdigital.ui.Text(
        "本软件为业余无线电远程控制和研究工具，按“现状”和“现有可用”状态提供，不附带任何明示或默示担保，包括但不限于适销性、特定用途适用性、无错误、持续可用、兼容性、安全性或不侵权担保。作者、贡献者、分发者和项目维护者不保证软件、固件、网络连接、音频、频谱、控制命令或更新在任何设备、网络、系统版本或使用环境下能够正常工作。\n\n" +
        "使用者必须自行确认并遵守所在国家或地区的全部适用法律、法规、无线电管理条例、频率划分、发射功率限制、执照等级、呼号使用规则、电磁兼容要求和射频暴露限制。使用者对以下事项承担全部责任：实际发射频率、功率、模式、天线、驻波比、内容、通联对象、日志、隐私、数据以及由此产生的任何干扰、投诉、处罚或其他法律后果。\n\n" +
        "远程控制具有固有风险，包括网络延迟、丢包、断网、服务器或设备故障、操作系统终止应用、音频异常、PTT 卡住、命令丢失或重复、频率或模式误设、设备过热、意外发射、干扰、数据损坏和人身或财产损害。使用者在每次发射前必须确认天线或假负载、功率和 SWR，开启电台自身的 TX Time-out Timer，并保持有人值守。作者无法保证断网、断电、系统终止应用或链路完全失效时 PTT OFF 能送达电台。\n\n" +
        "在法律允许的最大范围内，作者、贡献者、分发者和项目维护者不对因使用或无法使用本软件而产生的任何直接、间接、偶然、特殊、惩罚性、示范性或后果性损失承担责任，包括但不限于人身伤害、死亡、财产损失、设备损坏、数据丢失、通信中断、业务损失、利润损失、法律费用、行政处罚、第三方索赔或无线电干扰。即使已被告知发生此类损害的可能性，本责任限制仍然适用。\n\n" +
        "使用者一经安装、连接、发射或继续使用本软件，即表示已阅读、理解并自愿承担全部相关风险。若不同意上述条款，应立即停止使用并卸载本软件。",
        color = Pal.Text2,
        fontSize = 11.sp,
        lineHeight = 16.sp,
    )
    GroupTitle("第三方与商标")
    uk.hamdigital.ui.Text(
        "ARCH-ICOM海能达 与 Icom Inc.、Yaesu Musen、D-STAR 相关组织及其他设备厂商无隶属、赞助、认证或授权关系。IC-705、Icom、D-STAR 等名称和商标归其各自权利人所有。软件包含的第三方开源组件分别适用其原始许可证；开源许可证中的免责和责任限制条款同样适用于相应组件。\n\n" +
        "本软件不用于生命救援、医疗、航空、航海、公共安全、军事或其他要求高可靠性的关键通信场景。不得将本软件作为紧急通信或人身安全的唯一手段。",
        color = Pal.Muted,
        fontSize = 11.sp,
        lineHeight = 16.sp,
    )
}

@Composable
internal fun GroupTitle(text: String) {
    uk.hamdigital.ui.Text(text, color = Pal.Muted, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, letterSpacing = 0.4.sp, modifier = Modifier.padding(top = 14.dp, bottom = 5.dp, start = 4.dp))
}

@Composable
private fun SettingsRow(icon: ImageVector, title: String, subtitle: String, accent: Color, action: () -> Unit) {
    ArchPressable(action, Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(ArchPanelShape)
                .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.075f), Color.White.copy(alpha = 0.035f))))
                .border(1.dp, Pal.Separator, ArchPanelShape)
                .heightIn(min = 62.dp)
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, null, tint = accent, modifier = Modifier.size(20.dp)) }
            Column(Modifier.weight(1f).padding(start = 11.dp)) {
                uk.hamdigital.ui.Text(title, color = Pal.Text, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                uk.hamdigital.ui.Text(subtitle, color = Pal.Muted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Pal.Dim, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick, enabled = enabled)
        uk.hamdigital.ui.Text(label, color = if (enabled) Pal.Text else Pal.Dim, fontSize = 13.sp)
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            uk.hamdigital.ui.Text(title, color = Pal.Text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            uk.hamdigital.ui.Text(subtitle, color = Pal.Muted, fontSize = 10.sp, lineHeight = 14.sp)
        }
        Switch(checked, onChecked)
    }
}

