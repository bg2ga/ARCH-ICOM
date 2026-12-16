package uk.hamdigital.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.view.KeyEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import uk.hamdigital.ArchFloatingPttService
import uk.hamdigital.ExternalPtt
import uk.hamdigital.ExternalPttBroadcasts
import uk.hamdigital.MainViewModel
import uk.hamdigital.audio.AudioOut
import uk.hamdigital.audio.Pdc690AudioFocus
import uk.hamdigital.hytera.Pdc690Hardware
import uk.hamdigital.hytera.Pdc690KnobInput
import uk.hamdigital.core.Settings
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.RigState

private enum class CaptureTarget { PTT, RELEASE }

@Composable
fun ExternalPttSettings(vm: MainViewModel, s: Settings) {
    val ctx = LocalContext.current
    val probe by ExternalPtt.lastProbe.collectAsStateWithLifecycle()
    val status by ExternalPtt.status.collectAsStateWithLifecycle()
    var capture by remember { mutableStateOf<CaptureTarget?>(null) }

    val p60 = ExternalPttBroadcasts.isP60()
    if (ExternalPttBroadcasts.isPdc690() || p60) HyteraTxSetup(vm, s, p60)
    GroupTitle("外部 PTT 自定义")
    PttToggle("启用实体键 PTT", "实体键、蓝牙 PTT 或厂商 PTT 广播可触发电台发射", s.externalPttEnabled) { enabled ->
        vm.updateSettings { it.copy(externalPttEnabled = enabled) }
    }
    if (s.externalPttEnabled) {
        if (p60) {
            Text("P60 侧键由系统直接识别，无需绑定按键或开启无障碍服务。", color = Pal.Text2, fontSize = 12.sp)
            PttToggle("P60 侧键", "按住发射，松开停止发射。", s.externalPttBroadcastEnabled) { enabled ->
                vm.updateSettings { it.copy(externalPttBroadcastEnabled = enabled) }
            }
            GroupTitle("其他外部按键")
        }
        val key = if (p60) uk.hamdigital.hytera.P60Actions.customKey(s.externalPttKeyCode, s.externalPttKeyName)
            else s.externalPttKeyCode
        val pttName = if (key <= 0) "未绑定" else s.externalPttKeyName.ifBlank { KeyEvent.keyCodeToString(key) }
        val releaseName = s.externalPttReleaseKeyName.ifBlank { if (s.externalPttReleaseKeyCode > 0) KeyEvent.keyCodeToString(s.externalPttReleaseKeyCode) else "未绑定" }
        uk.hamdigital.ui.Text("发射键：" + pttName, color = Pal.Text, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        uk.hamdigital.ui.Text("松开键：" + releaseName, color = Pal.Muted, fontSize = 11.sp)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton({ capture = CaptureTarget.PTT }, Modifier.weight(1f)) { uk.hamdigital.ui.Text("绑定 PTT 键", fontSize = 10.sp) }
            OutlinedButton({ capture = CaptureTarget.RELEASE }, Modifier.weight(1f)) { uk.hamdigital.ui.Text("绑定松开键", fontSize = 10.sp) }
            OutlinedButton({
                vm.updateSettings { it.copy(externalPttKeyCode = 0, externalPttKeyName = "", externalPttReleaseKeyCode = 0, externalPttReleaseKeyName = "") }
            }, Modifier.weight(0.7f)) { uk.hamdigital.ui.Text("清除", color = Pal.Amber, fontSize = 10.sp) }
        }
        val modeToggle = s.externalPttKeyMode == "toggle"
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ExtChoice("按住发射", !modeToggle, Modifier.weight(1f)) {
                vm.updateSettings { it.copy(externalPttKeyMode = "hold") }
            }
            ExtChoice("按一下切换", modeToggle, Modifier.weight(1f)) {
                vm.updateSettings { it.copy(externalPttKeyMode = "toggle") }
            }
        }
        PttToggle("后台实体键 PTT", if (p60) "在后台或息屏时继续响应 P60 侧键。" else "在后台或息屏时允许实体键发射。自定义按键需要无障碍服务和后台常驻。", s.externalPttBackground) { enabled ->
            vm.updateSettings { it.copy(externalPttBackground = enabled, backgroundKeepAlive = if (enabled) true else it.backgroundKeepAlive) }
        }
        PttToggle("无障碍按键兼容", "通过无障碍服务接收实体键；关闭后仅在 APP 前台响应", s.externalPttA11yFallback) { enabled ->
            vm.updateSettings { it.copy(externalPttA11yFallback = enabled) }
        }
        if (p60) {
            Text("无障碍兼容和按键绑定仅供其他外部按键使用。", color = Pal.Muted, fontSize = 11.sp)
        } else if (Build.VERSION.SDK_INT >= 37 || ExternalPttBroadcasts.isHyteraPlatform()) {
            PttToggle("厂商广播 PTT", if (ExternalPttBroadcasts.isHyteraPlatform()) "海能达 PDC 系统 PTT 广播；丢松开 15 秒停发" else "仅 APP 前台、发送包名完全匹配时接收；丢松开 15 秒停发", s.externalPttBroadcastEnabled) { enabled ->
                vm.updateSettings { it.copy(externalPttBroadcastEnabled = enabled) }
            }
            if (s.externalPttBroadcastEnabled) {
                OutlinedTextField(
                    value = s.externalPttBroadcastPackage,
                    onValueChange = { value -> vm.updateSettings { it.copy(externalPttBroadcastPackage = value.trim()) } },
                    label = { uk.hamdigital.ui.Text("厂商应用包名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            uk.hamdigital.ui.Text("当前 Android 版本仅支持无障碍实体键 PTT；厂商广播 PTT 需要 Android 17 及以上。", color = Pal.Muted, fontSize = 10.sp, lineHeight = 15.sp)
        }
        OutlinedButton({ ArchFloatingPttService.openSettings(ctx) }, Modifier.fillMaxWidth()) {
            uk.hamdigital.ui.Text("打开无障碍权限设置")
        }
        probe?.let { current ->
            uk.hamdigital.ui.Text("最近检测：" + current.name + "（" + current.keyCode + "，" + (if (current.action == KeyEvent.ACTION_DOWN) "按下" else "松开") + "，" + current.source + "）", color = Pal.Cyan, fontSize = 10.sp)
        }
        if (status.isNotBlank()) uk.hamdigital.ui.Text(status, color = Pal.Text2, fontSize = 10.sp)
        uk.hamdigital.ui.Text("已内置 " + ExternalPttBroadcasts.builtInCount() + " 个常见公网终端 PTT 广播动作。实体键 PTT 使用现有发射许可、PTT 锁和发射超时保护。", color = Pal.Muted, fontSize = 10.sp, lineHeight = 15.sp)
    }

    capture?.let { target ->
        KeyCaptureDialog(target, onDismiss = { capture = null }) { keyCode ->
            val name = KeyEvent.keyCodeToString(keyCode)
            vm.updateSettings {
                if (target == CaptureTarget.PTT) it.copy(externalPttEnabled = true, externalPttKeyCode = keyCode, externalPttKeyName = name)
                else it.copy(externalPttReleaseKeyCode = keyCode, externalPttReleaseKeyName = name)
            }
            capture = null
        }
    }
}

@Composable
private fun HyteraTxSetup(vm: MainViewModel, s: Settings, p60: Boolean) {
    val ctx = LocalContext.current
    val gate = rememberTxGate(vm)
    val rig by Ic705.state.collectAsStateWithLifecycle()
    fun hasMic() = ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    var mic by remember(ctx) { mutableStateOf(hasMic()) }
    var output by remember { mutableStateOf(AudioOut.routeSummary()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { mic = it }
    LaunchedEffect(ctx) {
        while (true) {
            mic = hasMic()
            output = AudioOut.routeSummary()
            delay(1000)
        }
    }
    if (Build.MODEL.equals("PDC690", true)) {
        val exclusive by Pdc690Hardware.exclusive.collectAsStateWithLifecycle()
        val narrowband by Pdc690Hardware.status.collectAsStateWithLifecycle()
        val focus by Pdc690AudioFocus.status.collectAsStateWithLifecycle()
        val knob by Pdc690KnobInput.status.collectAsStateWithLifecycle()
        GroupTitle("PDC690 硬件")
        val online by Pdc690Hardware.keepOnline.collectAsStateWithLifecycle()
        val report by Pdc690Hardware.onlineReport.collectAsStateWithLifecycle()
        PttToggle("接收音频管理", "打开应用后管理接收音频，后台连接期间保持生效。退出应用或关闭此项后恢复系统控制。", exclusive) {
            Pdc690Hardware.setExclusive(it)
        }
        val pauseRoip by Pdc690Hardware.pauseRoip.collectAsStateWithLifecycle()
        val roipStatus by Pdc690Hardware.roipStatus.collectAsStateWithLifecycle()
        val pausedNetworks = if (pauseRoip) "窄带和 ROIP" else "窄带"
        PttToggle("保持双网开启", "保持窄带和 ROIP 的原有状态。启用接收音频管理时，关闭此项将暂停${pausedNetworks}，可能漏接组呼和紧急通知。", online) {
            Pdc690Hardware.setKeepOnline(it)
        }
        if (online) {
            if (exclusive) {
                val rx by uk.hamdigital.hytera.Pdc690Dream.reception.collectAsStateWithLifecycle()
                val hold by Pdc690Hardware.holdDuringSilence.collectAsStateWithLifecycle()
                PttToggle("静噪时保持接收", "开启后，静噪期间保持接收，绿灯持续点亮。关闭后，信号消失约 2.2 秒即释放音频通道，系统可接听来呼。", hold) {
                    Pdc690Hardware.setHoldDuringSilence(it)
                }
                Text("$report\n$rx", color = Pal.Text2, fontSize = 12.sp)
            }
            Text("接收期间，系统可能拒接组呼。高优先级来呼仍可能中断收听。", color = Pal.Amber, fontSize = 11.sp)
        } else {
            PttToggle("同时暂停数字集群 ROIP", "适用于 DREAM 5504。系统空闲时暂停 ROIP，退出应用后恢复原设置。", pauseRoip) {
                Pdc690Hardware.setPauseRoip(it)
            }
            Text("接收音频管理会暂停窄带。若同时暂停 ROIP，系统还会注销语音和多媒体服务，可能漏接紧急通知。请使用应用内的“退出”功能恢复原设置。", color = Pal.Amber, fontSize = 11.sp)
        }
        if (!online || !exclusive || narrowband.contains("恢复待确认") || roipStatus.contains("恢复待确认")) {
            Text("$narrowband · $focus", color = Pal.Text2, fontSize = 12.sp)
            Text(roipStatus, color = Pal.Text2, fontSize = 12.sp)
        }
        Text("$knob\n旋钮默认调节音量。按下旋钮并切换至 ARCH 控制后，转动旋钮可调频。在 MEM 中选台后，旋钮与屏幕加减键按相同顺序切换频道。轻点首页频道编号可返回调频。", color = Pal.Muted, fontSize = 11.sp)
    }
    if (p60) {
        GroupTitle("P60 后台与息屏")
        Text("后台常驻${if (s.backgroundKeepAlive) "已开启" else "已关闭"} · 息屏收听${if (s.backgroundAudio) "已开启" else "已关闭"}",
            color = Pal.Text2, fontSize = 12.sp)
        OutlinedButton({
            runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                .onFailure { android.widget.Toast.makeText(ctx, "系统未提供电池优化设置", android.widget.Toast.LENGTH_SHORT).show() }
        }, Modifier.fillMaxWidth()) { Text("打开系统电池优化设置") }
        GroupTitle("P60 发射准备")
    } else {
        GroupTitle("PDC690 发射准备")
        val dream by uk.hamdigital.hytera.Pdc690Dream.status.collectAsStateWithLifecycle()
        Text(dream, color = Pal.Muted, fontSize = 11.sp)
    }
    if (s.callsign.isBlank()) {
        Text("尚未填写呼号。请返回设置，在“我的台站”中填写。", color = Pal.Amber, fontSize = 12.sp, lineHeight = 17.sp)
    }
    if (!s.txOk) {
        // The confirmation only saves the user's choice. No PTT request is pending.
        OutlinedButton({ gate.run { } }, Modifier.fillMaxWidth()) {
            Text("查看并确认发射许可")
        }
    }
    if (!mic) {
        OutlinedButton({ permission.launch(Manifest.permission.RECORD_AUDIO) }, Modifier.fillMaxWidth()) {
            Text("授权麦克风")
        }
        Text("若系统不再询问，请在应用信息 → 权限中允许麦克风。", color = Pal.Muted, fontSize = 11.sp, lineHeight = 16.sp)
    }
    if (s.callsign.isNotBlank() && s.txOk && mic) {
        Text("已填写呼号、确认发射许可并授权麦克风。", color = Pal.Text2, fontSize = 12.sp)
    }
    if (rig.link != RigState.Link.CONNECTED) {
        Text("电台未连接", color = Pal.Amber, fontSize = 11.sp)
    }
    Text("音频输出  $output", color = Pal.Muted, fontSize = 11.sp)
}

@Composable
private fun KeyCaptureDialog(target: CaptureTarget, onDismiss: () -> Unit, onCaptured: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(120); focus.requestFocus() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .background(Pal.Surface1, RoundedCornerShape(22.dp))
                .border(1.dp, Pal.Border, RoundedCornerShape(22.dp))
                .focusRequester(focus)
                .focusable()
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                    if (native.keyCode == KeyEvent.KEYCODE_BACK || native.repeatCount > 0) return@onPreviewKeyEvent false
                    onCaptured(native.keyCode)
                    true
                }
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            uk.hamdigital.ui.Text(if (target == CaptureTarget.PTT) "绑定 PTT 键" else "绑定松开键", color = Pal.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            uk.hamdigital.ui.Text("请按下要绑定的实体按键", color = Pal.Text2, fontSize = 13.sp)
            Spacer(Modifier.height(12.dp))
            uk.hamdigital.ui.Text("按键会被直接保存；返回键取消", color = Pal.Muted, fontSize = 10.sp)
        }
    }
}

@Composable
private fun PttToggle(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            uk.hamdigital.ui.Text(title, color = Pal.Text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            uk.hamdigital.ui.Text(subtitle, color = Pal.Muted, fontSize = 10.sp, lineHeight = 15.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Pal.Green, uncheckedThumbColor = Pal.Text2, uncheckedTrackColor = Pal.Surface3),
        )
    }
}

@Composable
private fun ExtChoice(text: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(38.dp).background(if (selected) Pal.Accent.copy(alpha = 0.25f) else Pal.Surface2, RoundedCornerShape(12.dp))
            .border(1.dp, if (selected) Pal.Cyan else Pal.Border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { uk.hamdigital.ui.Text(text, color = if (selected) Pal.Cyan else Pal.Text2, fontSize = 11.sp, fontWeight = FontWeight.Medium) }
}
