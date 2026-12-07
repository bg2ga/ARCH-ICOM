package uk.hamdigital.ui

import android.view.KeyEvent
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import uk.hamdigital.ArchFloatingPttService
import uk.hamdigital.ExternalPtt
import uk.hamdigital.ExternalPttBroadcasts
import uk.hamdigital.MainViewModel
import uk.hamdigital.core.Settings

private enum class CaptureTarget { PTT, RELEASE }

@Composable
fun ExternalPttSettings(vm: MainViewModel, s: Settings) {
    val ctx = LocalContext.current
    val probe by ExternalPtt.lastProbe.collectAsStateWithLifecycle()
    val status by ExternalPtt.status.collectAsStateWithLifecycle()
    var capture by remember { mutableStateOf<CaptureTarget?>(null) }
    var pttCodeText by remember(s.externalPttKeyCode) { mutableStateOf(if (s.externalPttKeyCode > 0) s.externalPttKeyCode.toString() else "") }
    var releaseCodeText by remember(s.externalPttReleaseKeyCode) { mutableStateOf(if (s.externalPttReleaseKeyCode > 0) s.externalPttReleaseKeyCode.toString() else "") }

    GroupTitle("外部 PTT 自定义")
    PttToggle("启用实体键 PTT", "实体键、蓝牙 PTT 或厂商 PTT 广播可触发电台发射", s.externalPttEnabled) { enabled ->
        vm.updateSettings { it.copy(externalPttEnabled = enabled) }
    }
    if (s.externalPttEnabled) {
        val pttName = s.externalPttKeyName.ifBlank { if (s.externalPttKeyCode > 0) KeyEvent.keyCodeToString(s.externalPttKeyCode) else "未绑定" }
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
        Text("无法捕获时可直接输入 Android 键码，例如 Sonim XP8800 的 PTT 键码为 228。", color = Pal.Muted, fontSize = 10.sp, lineHeight = 15.sp)
        Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = pttCodeText,
                onValueChange = { raw ->
                    val value = raw.filter { it.isDigit() }.take(5)
                    pttCodeText = value
                    val code = value.toIntOrNull()?.takeIf { it in 1..65535 } ?: 0
                    vm.updateSettings { it.copy(externalPttKeyCode = code, externalPttKeyName = if (code > 0) KeyEvent.keyCodeToString(code) else "", externalPttReleaseKeyCode = if (code > 0 && it.externalPttReleaseKeyCode == code) 0 else it.externalPttReleaseKeyCode) }
                },
                label = { uk.hamdigital.ui.Text("PTT 键码") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = releaseCodeText,
                onValueChange = { raw ->
                    val value = raw.filter { it.isDigit() }.take(5)
                    releaseCodeText = value
                    val code = value.toIntOrNull()?.takeIf { it in 1..65535 } ?: 0
                    vm.updateSettings { it.copy(externalPttReleaseKeyCode = if (code > 0 && code == it.externalPttKeyCode) 0 else code, externalPttReleaseKeyName = if (code > 0 && code != it.externalPttKeyCode) KeyEvent.keyCodeToString(code) else "") }
                },
                label = { uk.hamdigital.ui.Text("松开键码（可选）") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(1.25f),
            )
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
        PttToggle("后台实体键 PTT", "APP 在后台或息屏时仍允许实体键发射；需要无障碍服务和后台常驻", s.externalPttBackground) { enabled ->
            vm.updateSettings { it.copy(externalPttBackground = enabled, backgroundKeepAlive = if (enabled) true else it.backgroundKeepAlive) }
        }
        PttToggle("无障碍按键兼容", "通过无障碍服务接收实体键；关闭后仅在 APP 前台响应", s.externalPttA11yFallback) { enabled ->
            vm.updateSettings { it.copy(externalPttA11yFallback = enabled) }
        }
        PttToggle("厂商广播 PTT", "包名留空时仅接收系统级厂商广播；第三方应用广播请填写包名（Android 14+ 可校验）", s.externalPttBroadcastEnabled) { enabled ->
            vm.updateSettings { it.copy(externalPttBroadcastEnabled = enabled) }
        }
        if (s.externalPttBroadcastEnabled) {
            OutlinedTextField(
                value = s.externalPttBroadcastPackage,
                onValueChange = { value -> vm.updateSettings { it.copy(externalPttBroadcastPackage = value.trim()) } },
                label = { uk.hamdigital.ui.Text("厂商应用包名（可留空）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        uk.hamdigital.ui.Text("Sonim XP8800 的 PTT 键码为 228；如果系统以广播发送 PTT，内置 com.sonim.intent.action.PTT_KEY_DOWN/UP 可直接使用。", color = Pal.Muted, fontSize = 10.sp, lineHeight = 15.sp)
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
        KeyCaptureDialog(target, detectedKeyCode = probe?.keyCode, onDismiss = { capture = null }) { keyCode ->
            val name = KeyEvent.keyCodeToString(keyCode)
            vm.updateSettings {
                if (target == CaptureTarget.PTT) it.copy(externalPttEnabled = true, externalPttKeyCode = keyCode, externalPttKeyName = name, externalPttReleaseKeyCode = if (it.externalPttReleaseKeyCode == keyCode) 0 else it.externalPttReleaseKeyCode)
                else it.copy(externalPttReleaseKeyCode = if (keyCode == it.externalPttKeyCode) 0 else keyCode, externalPttReleaseKeyName = if (keyCode != it.externalPttKeyCode) name else "")
            }
            capture = null
        }
    }
}

@Composable
private fun KeyCaptureDialog(target: CaptureTarget, detectedKeyCode: Int?, onDismiss: () -> Unit, onCaptured: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    DisposableEffect(target) {
        ExternalPtt.beginCapture()
        onDispose { ExternalPtt.endCapture() }
    }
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
            if (detectedKeyCode != null && detectedKeyCode > 0) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton({ onCaptured(detectedKeyCode) }, Modifier.fillMaxWidth()) {
                    uk.hamdigital.ui.Text("使用最近检测键码 ${detectedKeyCode}（${KeyEvent.keyCodeToString(detectedKeyCode)}）", fontSize = 11.sp)
                }
            }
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
