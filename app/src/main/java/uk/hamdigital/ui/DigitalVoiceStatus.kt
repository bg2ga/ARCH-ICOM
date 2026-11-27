package uk.hamdigital.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.hamdigital.rig.DigitalVoiceCallKind
import uk.hamdigital.rig.DigitalVoiceInfo
import uk.hamdigital.rig.DigitalVoicePhase
import uk.hamdigital.rig.DigitalVoiceProtocol
import uk.hamdigital.rig.DigitalVoiceTelemetry
import java.util.Locale

private fun voiceAccent(protocol: DigitalVoiceProtocol?): Color = when (protocol) {
    DigitalVoiceProtocol.DMR -> Color(0xFF65AFFF)
    DigitalVoiceProtocol.YSF -> Color(0xFF70D4B4)
    DigitalVoiceProtocol.P25 -> Color(0xFFFFC857)
    DigitalVoiceProtocol.NXDN -> Color(0xFFB49CFF)
    DigitalVoiceProtocol.M17 -> Color(0xFF72E0FF)
    DigitalVoiceProtocol.DPMR -> Color(0xFFFF9DC7)
    null -> Pal.Cyan
}
@Composable
fun DigitalVoiceMainPanel(
    mode: String,
    info: DigitalVoiceInfo?,
    telemetry: DigitalVoiceTelemetry,
    error: String?,
    connected: Boolean,
) {
    val now = System.currentTimeMillis()
    val fresh = info != null && now - info.receivedAtMs < 3500L
    val currentInfo = info.takeIf { fresh }
    val hasPcm = telemetry.pcmPackets > 0L && now - telemetry.updatedAtMs < 2500L
    val level = telemetry.inputLevelDbfs
    val levelGood = hasPcm && level > -55f
    val levelLow = hasPcm && level <= -55f
    val syncLocked = telemetry.syncProtocol != null && now - telemetry.updatedAtMs < 3500L
    val framed = currentInfo?.parsed == true
    val voiceActive = currentInfo?.phase == DigitalVoicePhase.RECEIVING && telemetry.audibleAgeMs in 0..900
    val accent = voiceAccent(info?.protocol ?: protocolForMode(telemetry.syncProtocol ?: mode))
    val stageError = error != null

    val events = remember { mutableStateListOf<Pair<String, String>>() }
    var detailOpen by remember { mutableStateOf(false) }
    LaunchedEffect(mode) { events.clear() }
    val eventKey = when {
        !connected -> "disconnected"
        error != null -> "error:$error"
        !hasPcm -> "no-audio"
        levelLow -> "low-level:${level.toInt() / 6}"
        currentInfo != null -> "call:${currentInfo.protocol}:${currentInfo.phase}:${currentInfo.callKind}:${currentInfo.targetId}:${currentInfo.sourceId}:${currentInfo.encrypted}"
        syncLocked -> "sync:${telemetry.syncProtocol}"
        levelGood -> "search"
        else -> "wait"
    }
    LaunchedEffect(eventKey) {
        val message = when {
            !connected -> "等待连接 IC-705"
            error != null -> "解码异常：$error"
            !hasPcm -> "尚未收到电台音频"
            levelLow -> "音频输入偏低 %.0f dBFS".format(Locale.ROOT, level)
            currentInfo != null -> describeCall(currentInfo)
            syncLocked -> "检测到 ${telemetry.syncProtocol} 同步，正在解析帧"
            levelGood -> "音频输入正常，正在搜索数字同步"
            else -> "等待音频数据"
        }
        if (events.firstOrNull()?.second != message) {
            events.add(0, DateFormat.format("HH:mm:ss", now).toString() to message)
            while (events.size > 200) events.removeAt(events.lastIndex)
        }
    }

    ArchCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(6.dp)) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth().height(50.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DecodeStage("音频输入", if (!hasPcm) "等待" else if (levelLow) "偏弱" else "%.0f dB".format(Locale.ROOT, level), if (stageError) Pal.Red else if (levelGood) Pal.Green else if (levelLow) Pal.Amber else Pal.Muted, Modifier.weight(1f))
                DecodeStage("数字同步", if (syncLocked) telemetry.syncProtocol.orEmpty() else if (levelGood) "搜索中" else "等待", if (stageError) Pal.Red else if (syncLocked) Pal.Green else if (levelGood) Pal.Amber else Pal.Muted, Modifier.weight(1f))
                DecodeStage("帧解析", if (framed) "已解析" else if (syncLocked) "解帧中" else "等待", if (stageError) Pal.Red else if (framed) Pal.Green else if (syncLocked) Pal.Cyan else Pal.Muted, Modifier.weight(1f))
                DecodeStage("语音输出", if (voiceActive) "输出中" else if (currentInfo?.phase == DigitalVoicePhase.RECEIVING) "等待语音帧" else "待机", if (stageError) Pal.Red else if (voiceActive) Pal.Green else if (fresh) Pal.Cyan else Pal.Muted, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(8.dp)).background(Pal.Surface2.copy(alpha = 0.92f)).border(1.dp, accent.copy(alpha = 0.48f), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(72.dp)) {
                    uk.hamdigital.ui.Text(info?.protocol?.label ?: telemetry.syncProtocol ?: displayMode(mode), color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    uk.hamdigital.ui.Text(currentInfo?.phase?.label ?: if (syncLocked) "同步" else "搜索", color = if (fresh || syncLocked) Pal.Text2 else Pal.Muted, fontSize = 9.sp, maxLines = 1)
                }
                Column(Modifier.weight(1f)) {
                    uk.hamdigital.ui.Text(resultTitle(info, fresh, syncLocked, hasPcm, levelLow), color = Pal.Text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    uk.hamdigital.ui.Text(resultDetail(info, fresh, syncLocked, hasPcm, levelLow), color = Pal.Text2, fontFamily = FontFamily.Monospace, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(8.dp)).background(Pal.Surface1.copy(alpha = 0.92f)).border(1.dp, Pal.Border, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    uk.hamdigital.ui.Text("解码记录", color = Pal.Muted, fontSize = 8.sp, maxLines = 1)
                    uk.hamdigital.ui.Text(events.take(2).joinToString("    ") { "${it.first} ${it.second}" }.ifBlank { "等待状态变化" }, color = if (stageError) Pal.Red else Pal.Text2, fontSize = 8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    uk.hamdigital.ui.Text("音频流", color = Pal.Muted, fontSize = 8.sp)
                    uk.hamdigital.ui.Text("${telemetry.pcmPackets} 包 · ${telemetry.pcmBytes / 1024L} KB", color = if (hasPcm) Pal.Text2 else Pal.Muted, fontFamily = FontFamily.Monospace, fontSize = 8.sp, maxLines = 1)
                }
                Spacer(Modifier.width(6.dp))
                ArchPressable(onClick = { detailOpen = true }, modifier = Modifier.width(44.dp).height(32.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(7.dp)).background(Pal.Surface3).border(1.dp, Pal.Border, RoundedCornerShape(7.dp)), contentAlignment = Alignment.Center) {
                        uk.hamdigital.ui.Text("详情", color = Pal.Cyan, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }


    if (detailOpen) {
        AlertDialog(
            onDismissRequest = { detailOpen = false },
            title = { uk.hamdigital.ui.Text("${displayMode(mode)} 解码详情") },
            text = {
                Column(Modifier.fillMaxWidth().height(380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val lines = buildList {
                        add("运行状态：${if (telemetry.running) "运行中" else "已停止"}")
                        add("同步制式：${telemetry.syncProtocol ?: "未检测到"}")
                        add("输入电平：${"%.1f".format(Locale.ROOT, telemetry.inputLevelDbfs)} dBFS")
                        add("音频流：${telemetry.pcmPackets} 包 / ${telemetry.pcmBytes / 1024L} KB")
                        add("帧状态：${if (framed) "已解析" else if (syncLocked) "同步已建立，解帧中" else "等待同步"}")
                        add("语音状态：${if (voiceActive) "正在输出" else "未输出语音"}")
                        currentInfo?.let { info ->
                            add("制式：${info.protocol.label}  ${info.phase.label}")
                            add("呼型：${info.callKind.label}")
                            info.colorCode?.let { add("接入码：$it") }
                            info.slot?.let { add("时隙：$it") }
                            info.targetId?.let { add("目标：$it") }
                            info.sourceId?.let { add("源：$it") }
                            info.callsign?.let { add("呼号：$it") }
                            if (info.encrypted) add("加密：是")
                            if (info.dataCall) add("数据呼叫：是")
                            if (info.row.isNotBlank()) add("原始信息：${info.row}")
                        }
                        error?.let { add("异常：$it") }
                    }
                    lines.forEach { line -> uk.hamdigital.ui.Text(line, color = Pal.Text2, fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 14.sp) }
                    Spacer(Modifier.height(3.dp))
                    uk.hamdigital.ui.Text("解码记录", color = Pal.Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    events.forEach { (time, message) ->
                        uk.hamdigital.ui.Text("$time  $message", color = Pal.Text2, fontSize = 9.sp, lineHeight = 13.sp)
                    }
                }
            },
            confirmButton = { TextButton({ detailOpen = false }) { uk.hamdigital.ui.Text("关闭") } },
        )
    }

}
@Composable
private fun DecodeStage(label: String, value: String, tone: Color, modifier: Modifier = Modifier) {
    Column(modifier.height(50.dp).clip(RoundedCornerShape(7.dp)).background(Pal.Surface2.copy(alpha = 0.82f)).border(1.dp, tone.copy(alpha = 0.55f), RoundedCornerShape(7.dp)).padding(horizontal = 5.dp, vertical = 4.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(3.dp).height(11.dp).clip(RoundedCornerShape(2.dp)).background(tone))
            Spacer(Modifier.width(4.dp))
            uk.hamdigital.ui.Text(label, color = Pal.Text2, fontSize = 8.sp, lineHeight = 9.sp, maxLines = 1)
        }
        uk.hamdigital.ui.Text(value, color = tone, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 8.sp, lineHeight = 10.sp, maxLines = 1)
    }
}

private fun displayMode(mode: String): String = mode.removeSuffix("*").replace("NXDN48", "NXDN")

private fun protocolForMode(mode: String): DigitalVoiceProtocol? = when (mode.uppercase()) {
    "DMR" -> DigitalVoiceProtocol.DMR
    "YSF" -> DigitalVoiceProtocol.YSF
    "P25" -> DigitalVoiceProtocol.P25
    "NXDN", "NXDN48" -> DigitalVoiceProtocol.NXDN
    "M17" -> DigitalVoiceProtocol.M17
    "DPMR" -> DigitalVoiceProtocol.DPMR
    else -> null
}

private fun resultTitle(info: DigitalVoiceInfo?, fresh: Boolean, sync: Boolean, hasPcm: Boolean, low: Boolean): String = when {
    fresh && info != null -> when {
        info.encrypted -> "加密通话"
        info.dataCall -> "数据呼叫"
        info.callKind == DigitalVoiceCallKind.UNKNOWN -> "已解析数字帧"
        else -> info.callKind.label
    }
    sync -> "已同步，等待通话帧"
    hasPcm && low -> "音频电平偏低"
    hasPcm -> "正在搜索数字信号"
    else -> "等待电台音频"
}

private fun resultDetail(info: DigitalVoiceInfo?, fresh: Boolean, sync: Boolean, hasPcm: Boolean, low: Boolean): String {
    if (!fresh || info == null) return when {
        sync -> "同步已建立 · 正在读取帧头与纠错状态"
        hasPcm && low -> "请检查音量、滤波器和 WLAN AF SQL"
        hasPcm -> "输入正常 · 请确认频率、制式和 DATA 关闭"
        else -> "连接后自动显示同步、帧与语音阶段"
    }
    val ids = buildList {
        if (info.colorCode != null) add(when (info.protocol) {
            DigitalVoiceProtocol.DMR -> "CC ${info.colorCode.toString().padStart(2, '0')}"
            DigitalVoiceProtocol.P25 -> "NAC ${info.colorCode.toString(16).uppercase().padStart(3, '0')}"
            DigitalVoiceProtocol.NXDN -> "RAN ${info.colorCode}"
            DigitalVoiceProtocol.M17 -> "CAN ${info.colorCode}"
            DigitalVoiceProtocol.YSF -> "DG-ID ${info.colorCode}"
            DigitalVoiceProtocol.DPMR -> "CC ${info.colorCode}"
        })
        if (info.slot != null) add("TS ${info.slot}")
        if (info.targetId != null && info.targetId > 0) add("TGT ${info.targetId}")
        if (info.sourceId != null && info.sourceId > 0) add("SRC ${info.sourceId}")
        if (!info.callsign.isNullOrBlank()) add(info.callsign)
        if (info.row.isNotBlank() && isEmpty()) add(info.row)
    }
    return ids.joinToString(" · ").ifBlank { info.row.ifBlank { "已锁定数字帧" } }
}

private fun describeCall(info: DigitalVoiceInfo): String {
    val who = when {
        info.encrypted -> "加密通话"
        info.dataCall -> "数据呼叫"
        info.callKind == DigitalVoiceCallKind.UNKNOWN -> "数字通话"
        else -> info.callKind.label
    }
    val target = info.targetId?.takeIf { it > 0 }?.let { " · 目标 $it" }.orEmpty()
    val source = info.sourceId?.takeIf { it > 0 }?.let { " · 源 $it" }.orEmpty()
    return "${info.protocol.label} $who$target$source"
}

@Composable
fun DigitalVoiceStatusPanel(info: DigitalVoiceInfo?, connected: Boolean, nativeDecoder: Boolean = false, modifier: Modifier = Modifier) {
    val voice = info
    val fresh = voice != null && System.currentTimeMillis() - voice.receivedAtMs < 3000L
    val accent = voiceAccent(voice?.protocol)
    Box(modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(12.dp)).background(Pal.Surface2.copy(alpha = 0.96f)).border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)).padding(10.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(4.dp).height(14.dp).clip(RoundedCornerShape(2.dp)).background(accent))
                Spacer(Modifier.width(6.dp))
                uk.hamdigital.ui.Text(if (voice != null) "${voice.protocol.label} · ${voice.phase.label}" else "数字语音", color = Pal.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                uk.hamdigital.ui.Text(when { !connected -> "未连接"; fresh -> "实时"; else -> "搜索中" }, color = when { !connected -> Pal.Amber; fresh -> Pal.Green; else -> Pal.Muted }, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            if (voice == null || !fresh) {
                uk.hamdigital.ui.Text(if (connected && nativeDecoder) "等待音频输入、数字同步和通话帧。收到信号后显示制式、时隙、色码、组呼与源 ID。" else if (connected) "请确认当前频率与信号制式一致。" else "连接电台后显示实时解码信息。", color = Pal.Muted, fontSize = 10.sp, lineHeight = 14.sp, modifier = Modifier.padding(top = 4.dp))
                return@Column
            }
            Row(Modifier.fillMaxWidth().padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                VoiceValue("呼型", voice.callKind.label, Modifier.weight(1f))
                when (voice.protocol) {
                    DigitalVoiceProtocol.DMR -> { VoiceValue("CC", voice.colorCode?.toString() ?: "—", Modifier.weight(0.8f)); VoiceValue("TS", voice.slot?.toString() ?: "—", Modifier.weight(0.8f)) }
                    DigitalVoiceProtocol.YSF -> VoiceValue("DG-ID", voice.colorCode?.toString()?.padStart(2, '0') ?: "—", Modifier.weight(1f))
                    DigitalVoiceProtocol.P25 -> VoiceValue("NAC", voice.colorCode?.toString(16)?.uppercase()?.padStart(3, '0') ?: "—", Modifier.weight(1f))
                    DigitalVoiceProtocol.NXDN -> VoiceValue("RAN", voice.colorCode?.toString() ?: "—", Modifier.weight(1f))
                    DigitalVoiceProtocol.M17 -> VoiceValue("CAN", voice.colorCode?.toString() ?: "—", Modifier.weight(1f))
                    DigitalVoiceProtocol.DPMR -> VoiceValue("CC", voice.colorCode?.toString() ?: "—", Modifier.weight(1f))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                VoiceValue("目标", voice.targetId?.toString() ?: "—", Modifier.weight(1f))
                VoiceValue("源", voice.sourceId?.toString() ?: voice.callsign ?: "—", Modifier.weight(1.4f))
            }
            uk.hamdigital.ui.Text(voice.row.ifBlank { "已解析数字帧" }, color = Pal.Text2, fontFamily = FontFamily.Monospace, fontSize = 10.sp, maxLines = 2, modifier = Modifier.padding(top = 5.dp).background(Pal.Bg.copy(alpha = 0.72f), RoundedCornerShape(8.dp)).padding(horizontal = 5.dp, vertical = 3.dp).fillMaxWidth())
        }
    }
}

@Composable
private fun VoiceValue(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.065f)).padding(horizontal = 7.dp, vertical = 5.dp)) {
        uk.hamdigital.ui.Text(label, color = Pal.Muted, fontSize = 9.sp, maxLines = 1)
        uk.hamdigital.ui.Text(value, color = Pal.Text, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
    }
}
