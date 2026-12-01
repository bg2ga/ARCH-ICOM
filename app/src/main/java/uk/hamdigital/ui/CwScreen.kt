// CW page: Morse from the IC-705's USB audio (or the microphone) through the decoder shared with HF Propagation and the
// Tab5 (HamPropCore cw_decoder.cpp) - HF Propagation's CW decoder tool, as a full page: Pause / Listen, auto tune,
// reset speed, clear; sensitivity, start speed, follow tone; a waterfall of the 14 tone bins (350-1000 Hz; tap a column
// to lock on it); speed, tone and signal; the decoded text (copy / share); and sending with the IC-705's keyer (CI-V).
package uk.hamdigital.ui

import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import uk.hamdigital.MainViewModel
import uk.hamdigital.core.Mode
import uk.hamdigital.engine.CwNative
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.IcomNet
import uk.hamdigital.rig.RigState
import androidx.compose.runtime.saveable.rememberSaveable
import java.util.concurrent.atomic.AtomicBoolean

private val CW_TX_WPM = listOf(15, 20, 25, 30)         // keyer speeds offered

@Composable
fun CwScreen(vm: MainViewModel) {
    val ctx = LocalContext.current; val clip = LocalClipboardManager.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val rig by Ic705.state.collectAsStateWithLifecycle()
    val paused = remember { AtomicBoolean(false) }    // audio ignored while paused
    var listening by remember { mutableStateOf(true) } // (the button)
    val rx = rememberRx(16000, 256, s.audio) { b, n -> if (!paused.get()) CwNative.process(b, n) } // 16 kHz, 16 ms blocks, as the Tab5
    LaunchedEffect(Unit) {
        while (true) {
            if (Ic705.state.value.link == RigState.Link.CONNECTED &&
                (IcomNet.scope.value == null || !IcomNet.scopeFresh())) Ic705.requestScope()
            delay(1000)
        }
    }
    var st by remember { mutableStateOf(CwNative.state()) }
    var text by remember { mutableStateOf(CwNative.text()) }
    LaunchedEffect(Unit) {
        while (true) {
            st = CwNative.state()
            text = CwNative.text()
            delay(80)
        }
    }
    val follow = st[8] > 0.5f
    val conf = LocalConfiguration.current
    val sideways = conf.screenWidthDp > conf.screenHeightDp && conf.screenHeightDp < 480
    val gate = rememberTxGate(vm)                       // the licence notice before transmitting
    var txWpm by rememberSaveable { mutableIntStateOf(20) } // keyer speed
    var txMsg by remember { mutableStateOf("") }       // why sending did not start
    LaunchedEffect(Unit) { while (true) { Ic705.askBreakIn(); delay(5000) } } // the radio's break-in setting, kept up to date while the page is open
    var logging by remember { mutableStateOf<uk.hamdigital.core.Qso?>(null) } // the log form, open
    val log = { logging = newQso("CW", s) }            // Log: a new contact, filled in from the radio
    // Send [t] with the IC-705's own keyer (CI-V): the radio keys itself in CW with break-in on.
    fun sendCw(t: String) = gate.ask {
        txMsg = when {
            s.callsign.isBlank() -> "请先在设置中填写呼号"
            Ic705.state.value.link != RigState.Link.CONNECTED -> "${Ic705.model.value.displayName} 控制链路未连接"
            uk.hamdigital.core.PttLock.locked.value -> "PTT 已锁定，请先解锁"
            else -> if (Ic705.sendCwMessage(t, txWpm)) {
                CwNative.control(0, 0f)
                "CW 发送已启动：电台将自动进入 CW 和半插入模式"
            } else "CW 发送未启动，请检查 PTT 锁或电台状态"
        }
    }
    ModeFrame("CW", { vm.back() }, actions = {
        TextButton({ clip.setText(AnnotatedString(text)) }) { uk.hamdigital.ui.Text("Copy", color = Pal.Text2) } // the transcript
        TextButton({ ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Share the decoded text")) }) { uk.hamdigital.ui.Text("Share", color = Pal.Text2) }
        if (sideways) TextButton(log) { uk.hamdigital.ui.Text("Log", color = Pal.Text2) } // (on its side the send box, with its Log chip, is not shown)
    }) {
        RxStatus(rx)                                  // audio, level
        RigBar(Mode.CW) // radio frequency/mode, bands, and direct frequency entry
        val controls: @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { // the main controls
                Button({ listening = !listening; paused.set(!listening) }, colors = ButtonDefaults.buttonColors(containerColor = if (listening) Pal.Red else Color(0xFF1F8A4C))) { uk.hamdigital.ui.Text(if (listening) "Pause" else "Listen") }
                OutlinedButton({ CwNative.control(1, 0f) }, contentPadding = PaddingValues(horizontal = 10.dp)) { uk.hamdigital.ui.Text("Auto tune", fontSize = 13.sp) }
                OutlinedButton({ CwNative.control(2, 0f) }, contentPadding = PaddingValues(horizontal = 10.dp)) { uk.hamdigital.ui.Text("Reset speed", fontSize = 13.sp) }
                OutlinedButton({ CwNative.control(0, 0f); text = "" }, contentPadding = PaddingValues(horizontal = 10.dp)) { uk.hamdigital.ui.Text("Clear", fontSize = 13.sp) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) { // sensitivity, follow tone
                uk.hamdigital.ui.Text("Sensitivity", color = Pal.Muted, fontSize = 13.sp)
                Slider(st[6], { CwNative.control(4, it); st = CwNative.state() }, Modifier.weight(1f).padding(horizontal = 8.dp).then(if (sideways) Modifier.height(32.dp) else Modifier))
                SmallChip(if (follow) "Follow tone: on" else "Follow tone: off", follow) { CwNative.control(6, if (follow) 0f else 1f); st = CwNative.state() }
            }

        }
        val rfScope: @Composable (Modifier) -> Unit = { m ->
            IcomScopePanel(
                modifier = m.then(if (sideways) Modifier.fillMaxHeight() else Modifier.height(190.dp)),
                showHeader = true,
                showLabels = false,
                spanText = "带宽 " + scopeSpanLabel(rig.scopeSpan),
                speedText = "谱速${when (rig.scopeSpeed) { 0 -> "快"; 1 -> "中"; 2 -> "慢"; else -> "—" }}",
                refreshFps = s.scopeRefreshFps,
                enabled = rig.link == RigState.Link.CONNECTED && !rig.tx,
                onSpanClick = if (rig.link == RigState.Link.CONNECTED && !rig.tx && !busyTransmitting()) ({ Ic705.setScopeSpan(nextScopeSpan(rig.scopeSpan)) }) else null,
                onSpeedClick = if (rig.link == RigState.Link.CONNECTED && !rig.tx && !busyTransmitting()) ({ Ic705.setScopeSpeed(when (rig.scopeSpeed) { 0 -> 1; 1 -> 2; else -> 0 }) }) else null,
                onRefreshClick = {
                    val values = listOf(30, 20, 15, 10, 5)
                    val next = values[(values.indexOf(s.scopeRefreshFps).takeIf { it >= 0 }?.plus(1) ?: 0) % values.size]
                    vm.updateSettings { it.copy(scopeRefreshFps = next) }
                },
                onFrequencyTap = { hz ->
                    if (rig.link == RigState.Link.CONNECTED && !rig.tx && !busyTransmitting()) Ic705.setFrequency(hz)
                },
            )
        }
        val textBox: @Composable (Modifier) -> Unit = { m -> // the decoded text
            Surface(color = Color(0xFF111820), shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp), modifier = m) {
                val sc = rememberScrollState(); LaunchedEffect(text.length) { sc.animateScrollTo(sc.maxValue) } // keep the newest in view
                SelectionContainer { uk.hamdigital.ui.Text(text,
                    Modifier.verticalScroll(sc).padding(10.dp), color = Pal.Text, fontSize = 20.sp, lineHeight = 26.sp) }
            }
        }
        if (sideways) Row(Modifier.fillMaxSize().padding(bottom = 6.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight()) { controls(); rfScope(Modifier.weight(1f).padding(top = 4.dp)) }
            Spacer(Modifier.width(12.dp))
            textBox(Modifier.weight(1f).fillMaxHeight())
        } else {
            controls()
            rfScope(Modifier.padding(vertical = 6.dp))
            textBox(Modifier.fillMaxWidth().weight(1f).padding(vertical = 6.dp))
            SendBox(s.callsign, "CW", ::sendCw, onLog = log) { // typing and sending (the IC-705's keyer); Log
                CW_TX_WPM.forEach { w -> SmallChip("$w WPM", w == txWpm) { txWpm = w; Ic705.setCwSpeed(w) } }
                SmallChip("Stop", false) { Ic705.stopCw() }
            }
            if (txMsg.isNotEmpty()) uk.hamdigital.ui.Text(txMsg, color = Pal.Red, fontSize = 12.sp) // why it did not send
        }
    }
    logging?.let { QsoEditor(it, true) { logging = null } } // the log form, over the page (decoding carries on)
}
