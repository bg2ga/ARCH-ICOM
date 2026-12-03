package uk.hamdigital.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.hamdigital.MainViewModel
import uk.hamdigital.audio.VoiceTx
import uk.hamdigital.core.HamlibRotator
import uk.hamdigital.core.Locator
import uk.hamdigital.core.PhoneLocation
import uk.hamdigital.core.SatelliteCatalog
import uk.hamdigital.rig.Ic705
import uk.hamdigital.rig.SatellitePttGuard
import uk.hamdigital.rig.RigState
import uk.me.g4dpz.satellite.GroundStationPosition
import uk.me.g4dpz.satellite.PassPredictor
import uk.me.g4dpz.satellite.TLE
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Date
import kotlin.math.cos
import kotlin.math.sin

private data class SatLive(val az: Double, val el: Double, val range: Double, val rate: Double, val down: Long, val up: Long, val lat: Double, val lon: Double)
private data class SatPass(val start: Long, val end: Long, val maxEl: Double, val aos: Int, val los: Int)
private val SAT_T = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss").withZone(ZoneOffset.UTC)

@Composable
fun SatelliteScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val settings by vm.settings.collectAsStateWithLifecycle()
    val rig by Ic705.state.collectAsStateWithLifecycle()
    val model by Ic705.model.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val supportsUv = model.satelliteCapable
    val fullDuplex = model.satelliteFullDuplex
    var catalog by remember { mutableStateOf(SatelliteCatalog.load(ctx)) }
    var selectedId by rememberSaveable { mutableStateOf(catalog.first().catalogNumber) }
    val selected = catalog.firstOrNull { it.catalogNumber == selectedId } ?: catalog.first()
    var picker by remember { mutableStateOf(false) }
    var fix by remember { mutableStateOf(PhoneLocation.lastKnown(ctx)) }
    var locating by remember { mutableStateOf(false) }
    var locStatus by remember { mutableStateOf("等待定位") }
    var tleUpdated by remember { mutableStateOf(SatelliteCatalog.lastUpdated(ctx)) }
    var refreshing by remember { mutableStateOf(false) }
    var tracking by rememberSaveable { mutableStateOf(false) }
    var live by remember { mutableStateOf<SatLive?>(null) }
    val txActive by VoiceTx.active.collectAsStateWithLifecycle()
    val txActiveNow by rememberUpdatedState(txActive)
    var passes by remember { mutableStateOf(emptyList<SatPass>()) }
    var pass by remember { mutableStateOf<SatPass?>(null) }
    var showMap by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val rotPrefs = remember { ctx.getSharedPreferences("satellite_rotator", 0) }
    var rotHost by rememberSaveable { mutableStateOf(rotPrefs.getString("host", "127.0.0.1") ?: "127.0.0.1") }
    var rotPort by rememberSaveable { mutableStateOf((rotPrefs.getInt("port", 4533)).toString()) }
    var rotStatus by remember { mutableStateOf("云台：rotctld 未连接") }
    val trackingNow by rememberUpdatedState(tracking)
    val rigNow by rememberUpdatedState(rig)
    val selectedNow by rememberUpdatedState(selected)
    val supportsUvNow by rememberUpdatedState(supportsUv)
    val liveNow by rememberUpdatedState(live)
    val fullDuplexNow by rememberUpdatedState(fullDuplex)
    val locator = remember(settings.locator) { Locator.toLatLon(settings.locator) }
    val lat = fix?.latitude ?: locator?.first
    val lon = fix?.longitude ?: locator?.second
    val hasLoc = lat != null && lon != null

    fun refreshLocation() {
        if (!PhoneLocation.hasPermission(ctx)) { locStatus = "请允许定位权限，或在设置中填写有效网格"; return }
        locating = true; locStatus = "正在获取手机位置…"
        PhoneLocation.current(ctx) { f -> locating = false; if (f != null) { fix = f; locStatus = "手机定位 %.5f, %.5f".format(f.latitude, f.longitude) } else locStatus = "无法定位，继续使用设置网格" }
    }
    val locPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (PhoneLocation.hasPermission(ctx)) refreshLocation() }
    val tle = remember(selected.line1, selected.line2) { runCatching { TLE(arrayOf(selected.name, selected.line1, selected.line2)) }.getOrNull() }
    val predictor = remember(tle, lat, lon) { if (!hasLoc || tle == null) null else runCatching { PassPredictor(tle, GroundStationPosition(lat, lon, 0.0)) }.getOrNull() }

    LaunchedEffect(Unit) { if (PhoneLocation.hasPermission(ctx)) refreshLocation() else if (locator != null) locStatus = "使用设置网格 ${settings.locator}" }
    fun satelliteMode(): Int = if (selectedNow.linearTransponder) 0x01 else 0x05

    fun prepareSatelliteTx(): Boolean {
        if (!trackingNow || !supportsUvNow) return false
        val l = liveNow ?: return false
        repeat(2) {
            if (Ic705.setFrequencyForSatelliteAndAwait(fullDuplexNow, transmit = true, hz = l.up, mode = satelliteMode())) {
                if (selectedNow.uplinkToneTenths > 0) {
                    Ic705.setToneFrequency(selectedNow.uplinkToneTenths)
                    Ic705.setToneMode(1)
                }
                return true
            }
            try { Thread.sleep(100L) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return false }
        }
        return false
    }

    fun restoreSatelliteRx() {
        val l = liveNow ?: return
        Ic705.setFrequencyForSatelliteAndAwait(fullDuplexNow, transmit = false, hz = l.down, mode = satelliteMode())
        if (selectedNow.uplinkToneTenths > 0) Ic705.setToneMode(0)
    }

    LaunchedEffect(predictor, selected) {
        live = null; pass = null; passes = emptyList()
        if (predictor == null) return@LaunchedEffect
        passes = withContext(Dispatchers.IO) {
            buildList {
                var cursor = Date()
                repeat(4) {
                    val p = runCatching { predictor.nextSatPass(cursor) }.getOrNull() ?: return@repeat
                    add(SatPass(p.startTime.time, p.endTime.time, p.maxEl, p.aosAzimuth, p.losAzimuth))
                    cursor = Date(p.endTime.time + 60_000L)
                }
            }
        }
        pass = passes.firstOrNull()
        while (true) {
            val now = Date()
            live = withContext(Dispatchers.IO) { runCatching {
                val p = predictor.getPositions(now, 1, 0, 1).first()
                SatLive(Math.toDegrees(p.azimuth), Math.toDegrees(p.elevation), p.range, p.rangeRate,
                    predictor.getDownlinkFreq(selected.downlinkHz, now), predictor.getUplinkFreq(selected.uplinkHz, now),
                    Math.toDegrees(p.latitude), Math.toDegrees(p.longitude))
            }.getOrNull() }
            val l = live
            if (trackingNow && supportsUvNow && l != null && rigNow.link == RigState.Link.CONNECTED) {
                val mode = satelliteMode()
                if (txActiveNow) {
                    Ic705.setFrequencyForSatellite(fullDuplexNow, transmit = true, hz = l.up, mode = mode)
                } else if (!busyTransmitting()) {
                    Ic705.setFrequencyForSatellite(fullDuplexNow, transmit = false, hz = l.down, mode = mode)
                }
            }
            delay(if (txActiveNow) 250 else 1000)
        }
    }

    LaunchedEffect(tracking, predictor, model.hasSatelliteMode) {
        if (model.hasSatelliteMode) Ic705.setSatelliteMode(tracking && predictor != null)
    }
    DisposableEffect(supportsUv) {
        if (supportsUv) SatellitePttGuard.install(::prepareSatelliteTx, ::restoreSatelliteRx)
        onDispose {
            SatellitePttGuard.clear()
            if (model.hasSatelliteMode) Ic705.setSatelliteMode(false)
        }
    }

    fun updateTle() {
        if (refreshing) return
        refreshing = true; error = ""
        scope.launch {
            runCatching { SatelliteCatalog.refresh(ctx) }.onSuccess {
                catalog = SatelliteCatalog.load(ctx); tleUpdated = SatelliteCatalog.lastUpdated(ctx)
                if (catalog.none { s -> s.catalogNumber == selectedId }) selectedId = catalog.first().catalogNumber
            }.onFailure { error = "星历更新失败：${it.message ?: "网络不可用"}" }
            refreshing = false
        }
    }

    ModeFrame("业余卫星", { vm.back() }, actions = { ArchNavAction(if (refreshing) "更新中…" else "更新星历", ::updateTle) }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            ArchCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            uk.hamdigital.ui.Text(selected.name, color = Pal.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            uk.hamdigital.ui.Text("U/V 业余卫星 · SGP4/SDP4 · 只调谐，不自动发射", color = Pal.Muted, fontSize = 10.sp)
                        }
                        TextButton({ picker = true }) { uk.hamdigital.ui.Text("选择", color = Pal.Cyan) }
                    }
                    uk.hamdigital.ui.Text(if (tleUpdated > 0L) "星历 ${SAT_T.format(Instant.ofEpochMilli(tleUpdated))} UTC" else "内置星历，建议联网更新", color = Pal.Muted, fontSize = 10.sp)
                }
            }
            if (!supportsUv) {
                ArchCard(Modifier.fillMaxWidth()) { uk.hamdigital.ui.Text("当前机型 ${model.displayName} 不支持 2m/70cm 卫星收发。", color = Pal.Amber, fontSize = 12.sp) }
            } else {
                ArchCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                uk.hamdigital.ui.Text("链路状态 · ${model.displayName}", color = Pal.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                uk.hamdigital.ui.Text(if (fullDuplex) "双接收/双工策略：下行持续跟踪，上行仅在发射时跟踪" else "单工策略：接收跟踪下行，PTT 前切到上行，松手切回下行", color = Pal.Muted, fontSize = 10.sp, maxLines = 2)
                            }
                            SmallChip(if (txActive) "发射" else "接收", txActive) { }
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            uk.hamdigital.ui.Text(if (hasLoc) "位置 %.5f, %.5f".format(lat, lon) else "位置未设置", color = if (hasLoc) Pal.Text else Pal.Amber, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            TextButton({ if (PhoneLocation.hasPermission(ctx)) refreshLocation() else locPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }, enabled = !locating) { uk.hamdigital.ui.Text(if (locating) "定位中" else "定位", color = Pal.Cyan) }
                        }
                        uk.hamdigital.ui.Text(locStatus, color = Pal.Muted, fontSize = 10.sp, maxLines = 2)
                    }
                }
                ArchCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            uk.hamdigital.ui.Text("下一次过境", color = Pal.Text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            SmallChip(if (tracking) "跟踪中" else "未跟踪", tracking) { tracking = !tracking }
                        }
                        if (passes.isEmpty()) uk.hamdigital.ui.Text("正在计算过境…", color = Pal.Muted, fontSize = 11.sp)
                        else passes.take(4).forEachIndexed { index, p ->
                            val now = System.currentTimeMillis()
                            val state = when {
                                now in p.start..p.end -> "正在过境"
                                now < p.start -> "剩余 " + countdown(p.start - now)
                                else -> "已结束"
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                uk.hamdigital.ui.Text("${index + 1}. ${SAT_T.format(Instant.ofEpochMilli(p.start))} UTC", color = if (index == 0) Pal.Cyan else Pal.Text2, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
                                uk.hamdigital.ui.Text("最大 %.1f° · %s".format(p.maxEl, state), color = Pal.Muted, fontSize = 10.sp)
                            }
                            if (index == 0) uk.hamdigital.ui.Text("AOS ${SAT_T.format(Instant.ofEpochMilli(p.start))} · LOS ${SAT_T.format(Instant.ofEpochMilli(p.end))} UTC", color = Pal.Muted, fontSize = 9.sp)
                        }
                    }
                }
                ArchCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            uk.hamdigital.ui.Text("多普勒与过境", color = Pal.Text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            SmallChip(if (tracking) "停止跟踪" else "开始跟踪", tracking) { tracking = !tracking }
                        }
                        if (live == null) uk.hamdigital.ui.Text("等待轨道和位置计算…", color = Pal.Muted, fontSize = 11.sp)
                        else {
                            val l = live!!
                            uk.hamdigital.ui.Text("下行 ${formatHz(selected.downlinkHz)} → ${formatHz(l.down)}  ${signedHz(l.down - selected.downlinkHz)}", color = Pal.Green, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            uk.hamdigital.ui.Text("上行 ${formatHz(selected.uplinkHz)} → ${formatHz(l.up)}  ${signedHz(l.up - selected.uplinkHz)}", color = Pal.Cyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            uk.hamdigital.ui.Text("方位 %.1f° · 仰角 %.1f° · 距离 %.0f km · 径向速度 %.2f km/s".format(l.az, l.el, l.range, l.rate), color = Pal.Muted, fontSize = 10.sp)
                        }
                        TextButton({ tracking = !tracking }) { uk.hamdigital.ui.Text(if (tracking) "停止自动多普勒" else "应用并持续跟踪", color = if (tracking) Pal.Amber else Pal.Green) }
                    }
                }
                ArchCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SkyView(live?.az, live?.el)
                        GroundTrackView(live?.lat, live?.lon)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton({ showMap = true }, enabled = hasLoc) { uk.hamdigital.ui.Text("打开卫星世界地图", color = Pal.Cyan) }
                            TextButton({ tracking = !tracking }) { uk.hamdigital.ui.Text(if (tracking) "暂停跟踪" else "开始跟踪", color = if (tracking) Pal.Amber else Pal.Green) }
                        }
                    }
                }
                ArchCard(Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        uk.hamdigital.ui.Text("云台控制（Hamlib rotctld）", color = Pal.Text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        uk.hamdigital.ui.Text("支持网络 rotctld；蓝牙串口云台请先接入 rotctld/蓝牙转串口桥。", color = Pal.Muted, fontSize = 9.sp)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CompactField(rotHost, { rotHost = it }, "云台地址", Modifier.weight(1f))
                            CompactField(rotPort, { rotPort = it.filter(Char::isDigit).take(5) }, "端口", Modifier.width(90.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton({ if (live == null) rotStatus = "还没有卫星角度" else scope.launch {
                                rotPrefs.edit().putString("host", rotHost).putInt("port", rotPort.toIntOrNull() ?: 4533).apply()
                                rotStatus = HamlibRotator.point(rotHost, rotPort.toIntOrNull() ?: 4533, live!!.az, live!!.el).fold({ "云台指向已发送" }, { "云台失败：${it.message ?: "连接失败"}" })
                            } }) { uk.hamdigital.ui.Text("指向当前卫星", color = Pal.Cyan) }
                            TextButton({ scope.launch { rotStatus = HamlibRotator.stop(rotHost, rotPort.toIntOrNull() ?: 4533).fold({ "云台已停止" }, { "云台停止失败" }) } }) { uk.hamdigital.ui.Text("停止", color = Pal.Amber) }
                        }
                        uk.hamdigital.ui.Text(rotStatus, color = Pal.Muted, fontSize = 10.sp)
                    }
                }
                InlinePttButton(vm, height = 54.dp)
                uk.hamdigital.ui.Text("PTT 已接入卫星预置保护：单工机型先切上行再发射；双工机型使用 MAIN 下行、SUB 上行。软件不会自动发射，必须按住 PTT。", color = Pal.Muted, fontSize = 10.sp, lineHeight = 14.sp)
            }
            if (error.isNotBlank()) uk.hamdigital.ui.Text(error, color = Pal.Red, fontSize = 11.sp, maxLines = 3)
        }
    }
    if (showMap && lat != null && lon != null) {
        MapDialog(
            title = "卫星地面位置 · " + selected.name,
            points = listOf(MapPoint(live?.lat ?: lat, live?.lon ?: lon, selected.name, "卫星星下点", Pal.Cyan)),
            home = lat to lon,
            onClose = { showMap = false },
            note = "白点为你的位置；蓝点为卫星星下点。",
        )
    }
    if (picker) AlertDialog(onDismissRequest = { picker = false }, title = { uk.hamdigital.ui.Text("选择业余卫星") }, text = {
        Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            catalog.forEach { sat -> ArchPressable({ selectedId = sat.catalogNumber; picker = false }, Modifier.fillMaxWidth().height(44.dp), contentAlignment = Alignment.CenterStart) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (sat.catalogNumber == selectedId) Pal.IcomBlue.copy(alpha = 0.3f) else Pal.Surface2).border(1.dp, if (sat.catalogNumber == selectedId) Pal.IcomBlueBright else Pal.Border, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 7.dp)) { uk.hamdigital.ui.Text(sat.name, color = Pal.Text, fontSize = 13.sp, modifier = Modifier.weight(1f)); uk.hamdigital.ui.Text(if (sat.linearTransponder) "线性" else "FM", color = if (sat.linearTransponder) Pal.Cyan else Pal.Green, fontSize = 10.sp) }
            } }
        }
    }, confirmButton = { TextButton({ picker = false }) { uk.hamdigital.ui.Text("关闭") } })
}

@Composable
private fun SkyView(az: Double?, el: Double?) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            uk.hamdigital.ui.Text("天空视图", color = Pal.Text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (az != null && el != null) uk.hamdigital.ui.Text("AZ %.1f° / EL %.1f°".format(az, el), color = Pal.Cyan, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
        }
        Box(Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF0A111C)).border(1.dp, Pal.Separator, RoundedCornerShape(12.dp))) {
            Canvas(Modifier.fillMaxSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val r = minOf(size.width, size.height) * 0.40f
                drawCircle(Color.White.copy(alpha = 0.20f), r, c, style = Stroke(1.2f))
                drawCircle(Color.White.copy(alpha = 0.12f), r * 0.66f, c, style = Stroke(1f))
                drawCircle(Color.White.copy(alpha = 0.08f), r * 0.33f, c, style = Stroke(1f))
                drawLine(Color.White.copy(alpha = 0.12f), Offset(c.x - r, c.y), Offset(c.x + r, c.y), 1f)
                drawLine(Color.White.copy(alpha = 0.12f), Offset(c.x, c.y - r), Offset(c.x, c.y + r), 1f)
                if (az != null && el != null) {
                    val a = Math.toRadians(az)
                    val rr = r * (1.0 - el.coerceIn(0.0, 90.0) / 90.0).toFloat()
                    val p = Offset(c.x + sin(a).toFloat() * rr, c.y - cos(a).toFloat() * rr)
                    drawLine(Color(0xFF6EDBFF), c, p, 1.8f)
                    drawCircle(Color(0xFF6EDBFF), 7f, p)
                    drawCircle(Color.White.copy(alpha = 0.35f), 12f, p, style = Stroke(1f))
                }
            }
            uk.hamdigital.ui.Text("北", color = Pal.Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 5.dp))
            uk.hamdigital.ui.Text("南", color = Pal.Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp))
            uk.hamdigital.ui.Text("西", color = Pal.Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.CenterStart).padding(start = 7.dp))
            uk.hamdigital.ui.Text("东", color = Pal.Muted, fontSize = 9.sp, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 7.dp))
        }
    }
}

@Composable
private fun GroundTrackView(lat: Double?, lon: Double?) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        uk.hamdigital.ui.Text("卫星地面位置", color = Pal.Text2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Canvas(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFF0A111C)).border(1.dp, Pal.Separator, RoundedCornerShape(12.dp))) {
            val left = size.width * 0.04f; val top = size.height * 0.08f
            val right = size.width * 0.96f; val bottom = size.height * 0.92f
            val w = right - left; val h = bottom - top
            drawRect(Color.White.copy(alpha = 0.12f), Offset(left, top), androidx.compose.ui.geometry.Size(w, h), style = Stroke(1f))
            drawLine(Color.White.copy(alpha = 0.12f), Offset(left, top + h / 2), Offset(right, top + h / 2), 1f)
            drawLine(Color.White.copy(alpha = 0.12f), Offset(left + w / 4, top), Offset(left + w / 4, bottom), 1f)
            drawLine(Color.White.copy(alpha = 0.12f), Offset(left + w / 2, top), Offset(left + w / 2, bottom), 1f)
            drawLine(Color.White.copy(alpha = 0.12f), Offset(left + w * 3 / 4, top), Offset(left + w * 3 / 4, bottom), 1f)
            if (lat != null && lon != null) {
                val x = left + ((lon.coerceIn(-180.0, 180.0) + 180.0) / 360.0).toFloat() * w
                val y = top + ((90.0 - lat.coerceIn(-90.0, 90.0)) / 180.0).toFloat() * h
                drawCircle(Color(0xFF6EDBFF), 6f, Offset(x, y))
                drawLine(Color(0xFF6EDBFF).copy(alpha = 0.7f), Offset(x, top), Offset(x, bottom), 1f)
            }
        }
    }
}

private fun countdown(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    return "%02d:%02d:%02d".format(total / 3600L, total % 3600L / 60L, total % 60L)
}

private fun formatHz(hz: Long) = "%.6f MHz".format(hz / 1_000_000.0)
private fun signedHz(hz: Long) = (if (hz >= 0) "+" else "") + "%.2f kHz".format(hz / 1000.0)
