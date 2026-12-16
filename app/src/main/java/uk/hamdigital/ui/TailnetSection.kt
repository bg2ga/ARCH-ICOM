package uk.hamdigital.ui

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.hamdigital.rig.IcomNet
import uk.hamdigital.tailnet.Tailnet

@Composable
internal fun TailnetSection(
    busy: Boolean, changing: Boolean, onChanging: (Boolean) -> Unit, onDisconnect: () -> Unit,
) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    val owner = LocalLifecycleOwner.current
    var on by remember { mutableStateOf(Tailnet.enabled(app)) }
    var showLink by remember { mutableStateOf(false) }
    var confirmLogout by remember { mutableStateOf(false) }
    var storageError by remember { mutableStateOf(false) }
    val report by Tailnet.status.collectAsStateWithLifecycle()
    val route by IcomNet.routeUse.collectAsStateWithLifecycle()
    val loggedIn by IcomNet.loginState.collectAsStateWithLifecycle()
    LaunchedEffect(on, owner) {
        if (!on) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val state = withContext(Dispatchers.IO) { Tailnet.poll(app).state }
                delay(if (state in setOf("Running", "Unsupported", "SignedOut")) 10000 else 2000)
            }
        }
    }
    fun change(action: String) {
        if (changing || (action != "login" && (busy || IcomNet.routeUse.value != IcomNet.RouteUse.IDLE))) return
        onChanging(true)
        scope.launch {
            try {
                storageError = false
                withContext(Dispatchers.IO) {
                    when (action) {
                        "on", "off" -> check(Tailnet.change(app, action == "on"))
                        else -> Tailnet.poll(app, action)
                    }
                }
            } catch (_: IllegalStateException) {
                storageError = true
            } finally {
                on = Tailnet.enabled(app)
                showLink = false
                onChanging(false)
            }
        }
    }
    val edit = !busy && !changing && route == IcomNet.RouteUse.IDLE
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("内置 Tailscale", color = Pal.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(when {
                changing -> "正在切换…"
                report.state == "Unsupported" -> report.description
                storageError -> "无法保存连接方式，请检查可用空间"
                !on -> "已关闭 · 开启后仅用于 ARCH，不占用系统 VPN"
                else -> report.description
            }, color = if (on && report.state == "Running") Pal.Green else Pal.Text2,
                fontSize = 11.sp, lineHeight = 15.sp)
        }
        Switch(checked = on, enabled = edit, onCheckedChange = { change(if (it) "on" else "off") })
    }
    if (route == IcomNet.RouteUse.RELEASING) {
        Text("正在断开电台，请稍候…", color = Pal.Amber, fontSize = 12.sp)
    } else if (route == IcomNet.RouteUse.ACTIVE || busy) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("请先断开连接。电台档案和密码会保留。", color = Pal.Text2, fontSize = 11.sp,
                lineHeight = 15.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onDisconnect, enabled = !changing) {
                Text(if (loggedIn) "断开电台" else "取消连接", color = Pal.Amber)
            }
        }
    }
    if (!on) return
    if (report.state == "Unsupported") {
        Text("已保留原来的连接方式。如需改用系统网络，请关闭开关。", color = Pal.Amber, fontSize = 12.sp)
        return
    }
    Text("所有电台档案共用此节点。可使用 Tailscale 设备名、IPv4 地址或已授权的子网地址。连接失败时不会自动改用直连。",
        color = Pal.Muted, fontSize = 11.sp, lineHeight = 16.sp)
    val url = report.loginUrl
    if (report.state == "Running") {
        TextButton(onClick = { confirmLogout = true }, enabled = edit) { Text("退出 Tailscale 账号") }
    } else if (report.state != "NeedsMachineAuth" && report.state != "Unsupported") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            if (url.isNotEmpty()) {
                TextButton(onClick = {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)) }
                        .onFailure { showLink = true }
                }) { Text("浏览器授权") }
                TextButton(onClick = { showLink = true }) { Text("查看链接") }
            }
            TextButton(onClick = { change("login") }, enabled = !changing) {
                Text(if (url.isNotEmpty()) "刷新" else "登录 Tailscale")
            }
        }
    }
    if (showLink && url.isNotEmpty()) AlertDialog(
        onDismissRequest = { showLink = false },
        title = { Text("在其他设备上授权") },
        text = { Column {
            Text("请在受信任的设备上打开以下链接，为本机的 ARCH 节点授权。请勿分享授权链接。")
            SelectionContainer { Text(url, color = Pal.Cyan, modifier = Modifier.padding(top = 12.dp)) }
        } },
        confirmButton = { TextButton(onClick = { showLink = false }) { Text("关闭") } },
    )
    if (confirmLogout) AlertDialog(
        onDismissRequest = { confirmLogout = false },
        title = { Text("退出 Tailscale 账号？") },
        text = { Text("退出会注销本机的 ARCH 节点，下次使用时需要重新授权。应用不会自动改用直连。") },
        confirmButton = { TextButton(onClick = { confirmLogout = false; change("logout") }) { Text("退出账号") } },
        dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("取消") } },
    )
}
