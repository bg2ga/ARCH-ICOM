@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
// FT8 and FT4 page (one screen, two modes): the radio and its bands, a slot bar (time left in the slot, what the last
// decode found), the waterfall, and the messages heard - newest slot at the top - with UTC, signal (dB), time offset,
// audio frequency, the message, the sender's country and the distance to its locator. CQ calls are green, messages to you amber.
// Show: everything, CQs only, or to you only. Decoding by ft8_lib (MIT). Transmit (FtTxPanel): double-tap a line to answer
// that station, or Call CQ; the contact then runs itself (FtQso) and is logged; tap the waterfall for the TX offset.
package uk.hamdigital.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import uk.hamdigital.MainViewModel
import uk.hamdigital.audio.Spectrum
import uk.hamdigital.core.FtDecode
import uk.hamdigital.core.FtMode
import uk.hamdigital.core.FtQso
import uk.hamdigital.core.Mode
import uk.hamdigital.core.SlotDecoder
import kotlin.math.roundToInt

@Composable
fun Ft8Screen(vm: MainViewModel, m: Mode) {
    val s by vm.settings.collectAsStateWithLifecycle()  // station, audio choice
    val ft = FtMode.of(m)                             // FT8, FT4 or FT2
    val dec = SlotDecoder.of(ft)                      // the mode's decoder
    LaunchedEffect(s.callsign, s.locator) { dec.myCall = s.callsign; dec.myGrid = s.locator } // for "to me" and distances
    val spec = remember(m) { Spectrum(12000) }          // the waterfall
    val rx = rememberRx(12000, 600, s.audio) { b, n -> spec.feed(b, n); dec.feed(b, n) } // 50 ms blocks: waterfall + slots
    val list by dec.decodes.collectAsStateWithLifecycle() // heard
    val busy by dec.busy.collectAsStateWithLifecycle()
    val last by dec.lastCount.collectAsStateWithLifecycle()
    var show by rememberSaveable { mutableIntStateOf(0) } // 0 all, 1 CQ, 2 to me
    var topCollapsed by rememberSaveable { mutableStateOf(true) } // hide the band/TX controls to enlarge decode
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) } // for the slot bar
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(100) } }
    val configuration = LocalConfiguration.current
    val sideways = configuration.screenWidthDp > configuration.screenHeightDp && configuration.screenHeightDp < 480 // a phone on its side
    val compactHeight = configuration.screenHeightDp < 700
    val ctx = LocalContext.current
    val qso = FtQso.of(ft)                            // contacts (transmit)
    LaunchedEffect(s) { qso.attach(ctx); qso.myCall = s.callsign; qso.myGrid = s.locator; qso.level = s.txLevel / 100f } // you, the level
    val q by qso.state.collectAsStateWithLifecycle()    // (the TX offset marker)
    val gate = rememberTxGate(vm)                       // the licence notice before transmitting
    var logging by remember { mutableStateOf<uk.hamdigital.core.Qso?>(null) } // the log form, open
    val logAll by uk.hamdigital.core.Logbook.qsos.collectAsStateWithLifecycle() // the log (for "worked before")
    val rig by uk.hamdigital.rig.Ic705.state.collectAsStateWithLifecycle()   // (the band now)
    val bandNow = uk.hamdigital.core.Logbook.band(rig.freqHz)
    val lastFreq by rememberUpdatedState(rig.freqHz)
    DisposableEffect(m) { onDispose { uk.hamdigital.core.ModeMemory.rememberDial(ctx, m, lastFreq) } }
    val b4 = remember(logAll, bandNow, m) { logAll.filter { it.bandName == bandNow && it.mode == m.title }.map { it.call }.toSet() } // worked on this band and mode
    AutoTune(m) // keep the one-shot mode tuning outside the collapsible panel; hiding the panel must not tune the radio again
    ModeFrame(m.title, { vm.back() }, actions = {
        TextButton({ topCollapsed = !topCollapsed }) {
            uk.hamdigital.ui.Text(if (topCollapsed) "展开上栏" else "收起上栏", color = Pal.Text2)
        }
        TextButton({ logging = qso.draft() }) { uk.hamdigital.ui.Text("Log", color = Pal.Text2) } // the contact in progress (or a new one), to finish by hand
        TextButton({ dec.clear() }) { uk.hamdigital.ui.Text("Clear", color = Pal.Text2) }
    }) {
        // The band/TX panel is intentionally collapsible. While a QSO is transmitting it stays visible so the operator cannot lose the stop controls.
        if (!topCollapsed || q.enabled) {
            RxStatus(rx)                                      // audio, level
            RigBar(m, autoTune = false, afterPttLock = {
                SmallChip("中文", s.ft8Chinese) { vm.updateSettings { it.copy(ft8Chinese = !it.ft8Chinese) } }
            }) // the radio, bands and the persisted Chinese-country switch
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) { // which FT mode (one page for all three)
                FtMode.entries.forEach { f -> SmallChip(f.name, f == ft) { if (f != ft) vm.show(uk.hamdigital.Screen.ModePage(f.mode)) } } // switching stops the other mode's sending and tunes the radio to this one's frequency
                uk.hamdigital.ui.Text("${ft.seconds} s slots", color = Pal.Muted, fontSize = 12.sp)
            }
            val into = (now % dec.periodMs) / dec.periodMs.toFloat() // how far through the slot
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) { // slot bar
                uk.hamdigital.ui.Text("Slot %.1f s".format((now % dec.periodMs) / 1000f), color = Pal.Text2, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(78.dp))
                LinearProgressIndicator({ into }, Modifier.weight(1f).height(5.dp), color = Pal.Cyan, trackColor = Pal.Tert)
                uk.hamdigital.ui.Text(when { busy -> "  Decoding..."; last == -2 -> "  Your transmit slot (not decoded)"; last < 0 -> "  First decode at the slot's end"; else -> "  $last decoded" },
                    color = if (busy) Pal.Amber else Pal.Text2, fontSize = 12.sp)
            }
            FtTxPanel(qso, gate)                              // transmit
        } else {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                uk.hamdigital.ui.Text("${bandNow}  ${rig.freqText}  ${m.title}", color = Pal.Text2, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Spacer(Modifier.weight(1f))
                uk.hamdigital.ui.Text("${list.size} heard", color = Pal.Dim, fontSize = 11.sp)
            }
        }
        val marks = listOf(q.txHz.toFloat() to Pal.Red, q.txHz + ft.widthHz to Pal.Red) // the TX signal's width
        Row(Modifier.fillMaxWidth().weight(1f)) {
            if (sideways) Waterfall(spec, Modifier.weight(0.4f).fillMaxHeight().padding(end = 8.dp, top = 4.dp, bottom = 4.dp), marks = marks) { qso.setTxHz(it.toInt()) } // beside the list
            Column(Modifier.weight(1f)) {
                if (!sideways) Waterfall(spec, Modifier.fillMaxWidth().height(if (compactHeight) 78.dp else 100.dp).padding(vertical = 4.dp), marks = marks) { qso.setTxHz(it.toInt()) } // above the list; tap: TX offset
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { // what to show
                    SmallChip("All", show == 0) { show = 0 }; SmallChip("CQ", show == 1) { show = 1 }
                    SmallChip(if (s.callsign.isBlank()) "To me (set callsign)" else "To ${s.callsign}", show == 2) { show = 2 }
                    uk.hamdigital.ui.Text("${list.size} heard", color = Pal.Dim, fontSize = 12.sp)
                }
                val shown = when (show) { 1 -> list.filter { it.cq }; 2 -> list.filter { it.toMe }; else -> list } // filtered
                DecodeHeader()
                val state = rememberLazyListState()
                LaunchedEffect(list.firstOrNull()?.slotMs) { state.scrollToItem(0) } // a new slot: back to the top
                LazyColumn(Modifier.fillMaxSize(), state = state) {
                    items(shown) { d -> DecodeRow(d, shown.firstOrNull { it.slotMs == d.slotMs } === d, d.from in b4, s.ft8Chinese) { gate.ask { qso.pick(d) } } } // a line each (double-tap: call that station) (a gap above each slot)
                    if (shown.isEmpty()) item { uk.hamdigital.ui.Text(if (list.isEmpty()) "Messages heard appear here at the end of each ${ft.seconds} s slot. " +
                        "Tune the IC-705 to the ${m.title} frequency (a band chip above) in USB-D." else "Nothing to show with this filter.",
                        color = Pal.Dim, fontSize = 13.sp, modifier = Modifier.padding(8.dp)) }
                }
            }
        }
    }
    logging?.let { QsoEditor(it, true) { logging = null } } // the log form, over the page (decoding carries on)
}

private val DECODE_WEIGHTS = listOf(0.14f, 0.08f, 0.09f, 0.10f, 0.28f, 0.19f, 0.12f) // fractions keep the table intact on every phone width
private val DECODE_HEADERS = listOf("BJC", "dB", "DT", "Hz", "Message", "国家", "km")

@Composable
private fun DecodeHeader() = Row(
    Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    DECODE_HEADERS.forEachIndexed { i, text ->
        val end = i == DECODE_HEADERS.lastIndex
        Box(
            Modifier.weight(DECODE_WEIGHTS[i]).clipToBounds().padding(horizontal = 2.dp),
            contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            uk.hamdigital.ui.Text(
                text,
                Modifier.fillMaxWidth(),
                color = Pal.Muted,
                fontSize = 10.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                textAlign = if (end) TextAlign.End else TextAlign.Start,
            )
        }
    }
}

@Composable
private fun RowScope.DecodeValue(
    text: String,
    weight: Float,
    color: Color,
    fontFamily: FontFamily,
    align: TextAlign = TextAlign.Start,
) {
    val end = align == TextAlign.End
    Box(
        Modifier.weight(weight).clipToBounds().padding(horizontal = 2.dp),
        contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        uk.hamdigital.ui.Text(
            text,
            Modifier.fillMaxWidth(),
            color = color,
            fontSize = 12.sp,
            fontFamily = fontFamily,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            textAlign = align,
        )
    }
}

@Composable
private fun RowScope.MarqueeCell(text: String, weight: Float, color: Color, fontSize: androidx.compose.ui.unit.TextUnit) {
    BoxWithConstraints(
        Modifier.weight(weight).clipToBounds().padding(horizontal = 3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val style = remember(color, fontSize) {
            TextStyle(color = color, fontSize = fontSize, fontFamily = FontFamily.Monospace, lineHeight = 15.sp)
        }
        val layout = remember(text, style, density.fontScale) {
            measurer.measure(text, style, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
        }
        val viewportPx = with(density) { maxWidth.toPx() }.roundToInt()
        val overflows = layout.size.width > viewportPx
        val gapPx = with(density) { 24.dp.toPx() }
        val stepPx = layout.size.width.toFloat() + gapPx
        val height = with(density) { layout.size.height.toDp() }
        val offset = remember { Animatable(0f) }
        LaunchedEffect(text, overflows, viewportPx, layout.size.width, layout.size.height) {
            if (!overflows) {
                offset.snapTo(0f)
                return@LaunchedEffect
            }
            val speedPxPerSecond = with(density) { 30.dp.toPx() }
            val durationMs = ((stepPx / speedPxPerSecond) * 1000f).roundToInt().coerceIn(1_200, 12_000)
            while (true) {
                offset.snapTo(0f)
                offset.animateTo(-stepPx, tween(durationMs, easing = LinearEasing))
                offset.snapTo(0f)
                delay(5_000)
            }
        }
        Canvas(Modifier.fillMaxWidth().height(height)) {
            drawText(layout, topLeft = Offset(offset.value, 0f))
            if (overflows) drawText(layout, topLeft = Offset(offset.value + stepPx, 0f))
        }
    }
}

@Composable
private fun DecodeRow(d: FtDecode, firstOfSlot: Boolean, worked: Boolean, chineseCountry: Boolean, onPick: () -> Unit) { // worked: the sender is in the log on this band and mode
    val bg = when { d.toMe -> Color(0x40FFB432); d.cq -> Color(0x3000FF88); else -> Color.Transparent } // amber: to you; green: CQ
    if (firstOfSlot) Spacer(Modifier.fillMaxWidth().padding(top = 3.dp).height(1.dp).background(Pal.Tert)) // between slots
    Row(
        Modifier.fillMaxWidth().background(bg).combinedClickable(onClick = {}, onDoubleClick = onPick).padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val mono = FontFamily.Monospace
        DecodeValue(d.bjc, DECODE_WEIGHTS[0], Pal.Text2, mono)
        DecodeValue("%+d".format(d.snr), DECODE_WEIGHTS[1], if (d.snr >= -10) Pal.Green else Pal.Text, mono)
        DecodeValue("%.1f".format(d.dt), DECODE_WEIGHTS[2], Pal.Text2, mono)
        DecodeValue("${d.freq}", DECODE_WEIGHTS[3], Pal.Text2, mono)
        MarqueeCell((if (worked) "B4  " else "") + d.text, DECODE_WEIGHTS[4], Pal.Text, 13.sp)
        MarqueeCell(uk.hamdigital.core.DxccLocalization.display(uk.hamdigital.core.Cty.country(d.from), d.from, chineseCountry).ifBlank { "—" }, DECODE_WEIGHTS[5], Pal.Text2, 11.sp)
        DecodeValue(d.km?.let { "$it" } ?: "", DECODE_WEIGHTS[6], Pal.Muted, mono, TextAlign.End)
    }
}
