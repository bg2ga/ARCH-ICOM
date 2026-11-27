package uk.hamdigital.ui

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import uk.hamdigital.audio.AudioOut
import uk.hamdigital.audio.Spectrum
import uk.hamdigital.audio.Transmitter
import uk.hamdigital.core.Mode
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.RigMode
import uk.hamdigital.rig.RigState

@Composable
fun DvScreen(vm: uk.hamdigital.MainViewModel, initialDigitalMode: String = "DV") {
    DvInternalScreen(vm)
}

@Composable
private fun DvInternalScreen(vm: uk.hamdigital.MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val rig by Ic705.state.collectAsStateWithLifecycle()
    val txOn by Transmitter.on.collectAsStateWithLifecycle()
    var txActive by remember { mutableStateOf(false) }
    var record by remember { mutableStateOf<AudioRecord?>(null) }
    var txThread by remember { mutableStateOf<Thread?>(null) }
    var txError by remember { mutableStateOf("") }
    val gate = rememberTxGate(vm)
    val spec = remember { Spectrum(12000, maxHz = 3000) }
    val audioError by AudioOut.error.collectAsStateWithLifecycle()
    val audioOwner = remember { Any() }
    val rx = rememberRx(12000, 240, s.audio, monitorWifi = false) { b, n ->
        spec.feed(b, n)
        AudioOut.write12k(b, n)
    }

    DisposableEffect(Unit) {
        AudioOut.open(audioOwner)
        onDispose {
            AudioOut.close(audioOwner)
            runCatching { record?.stop() }
            runCatching { record?.release() }
            if (Transmitter.streaming && Transmitter.owner == "DSTAR") Transmitter.stopStream("DSTAR")
        }
    }
    LaunchedEffect(rig.link) {
        if (rig.link == RigState.Link.CONNECTED && rig.mode != "DV") Ic705.setMode(RigMode.DV)
        if (rig.link == RigState.Link.CONNECTED && rig.sql == 0) Ic705.setSquelch(uk.hamdigital.core.BandPlan.VHF_UHF_SQUELCH)
    }

    fun stopTx() {
        if (!txActive) return
        txActive = false
        val old = txThread
        txThread = null
        old?.interrupt()
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null
        if (Transmitter.streaming && Transmitter.owner == "DSTAR") Transmitter.stopStream("DSTAR")
    }

    fun startTx() {
        txError = ""
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            txError = "请先允许麦克风权限"
            return
        }
        if (!Ic705.isIn(RigMode.DV, rig)) {
            txError = "请先切换到 DV / D-STAR 模式"
            return
        }
        val min = AudioRecord.getMinBufferSize(12000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val r = try {
            AudioRecord(MediaRecorder.AudioSource.MIC, 12000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 4800))
        } catch (e: Exception) {
            txError = "麦克风初始化失败：" + (e.message ?: "未知错误")
            return
        }
        if (r.state != AudioRecord.STATE_INITIALIZED) {
            r.release()
            txError = "麦克风初始化失败"
            return
        }
        try { r.startRecording() } catch (e: Exception) {
            r.release()
            txError = "无法启动麦克风：" + (e.message ?: "未知错误")
            Ic705.ptt(false)
            return
        }
        if (!Transmitter.startStream(ctx, s.callsign, 12000, "DSTAR")) {
            runCatching { r.stop() }
            r.release()
            txError = Transmitter.lastError.value
            return
        }
        record = r
        txActive = true
        txThread = Thread({
            val pcm = ShortArray(240)
            try {
                while (txActive) {
                    val n = r.read(pcm, 0, pcm.size)
                    if (n < 0) throw IllegalStateException("AudioRecord.read=$n")
                    if (n > 0) Transmitter.streamWrite(pcm, n)
                }
            } catch (e: Exception) {
                if (txActive) {
                    txError = "发射麦克风中断，已强制停止 PTT：" + (e.message ?: "未知错误")
                    stopTx()
                }
            }
        }, "arch705-dv-tx").also { it.start() }
    }

    LaunchedEffect(txOn) {
        if (txActive && !txOn) {
            stopTx()
            txError = "发射已由安全机制停止"
        }
    }

    ModeFrame("DV / D-STAR", { stopTx(); vm.back() }) {
        RigBar(Mode.DSTAR)
        RxStatus(rx, audioError ?: if (rig.mode != "DV") "需要 DV 模式" else "")
        Spacer(Modifier.height(10.dp))
        uk.hamdigital.ui.Text(
            if (rig.link == RigState.Link.CONNECTED) "电台：" + rig.freqText + "  " + rig.modeText else "电台未连接",
            color = if (rig.link == RigState.Link.CONNECTED) Pal.Green else Pal.Amber,
            fontSize = 13.sp,
            modifier = Modifier.padding(top = 8.dp),
        )
        if (txError.isNotEmpty()) uk.hamdigital.ui.Text(txError, color = Pal.Red, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        Waterfall(spec, Modifier.fillMaxWidth().weight(1f), rows = 180)
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(112.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(96.dp).background(if (txActive && txOn) Color(0xFFB00020) else Pal.Tert, CircleShape)
                    .pointerInput(gate) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            if (s.txOk) startTx() else gate.ask { txError = "已接受发射许可，请再次按住 PTT" }
                            waitForUpOrCancellation()
                            stopTx()
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                uk.hamdigital.ui.Text(if (txActive && txOn) "发射中" else "按住 PTT", color = if (txActive) Color.White else Pal.Red, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
