package uk.hamdigital.ui

import androidx.core.graphics.createBitmap
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uk.hamdigital.icom.IcomScopeAssembler
import uk.hamdigital.rig.IcomNet
import kotlin.math.roundToInt

// One column per radio sample. Compose scales the completed picture, including
// the grid, without submitting thousands of tiny line segments to RenderThread.
internal class ScopeRaster {
    companion object {
        const val WIDTH = IcomScopeAssembler.AMPLITUDE_COUNT
        const val WATERFALL_ROWS = 120
        const val TRACE_ROWS = 168 // Preserve the original 1.4 : 1 height ratio.
        const val HEIGHT = TRACE_ROWS + WATERFALL_ROWS
        private const val TRACE_SIZE = WIDTH * TRACE_ROWS
        private const val MAX_LEVEL = 160
        private val colors = IntArray(MAX_LEVEL + 1) { level ->
            val k = Math.pow(level.toDouble() / MAX_LEVEL, 0.58)
            when {
                k < 0.10 -> 0xFF00041C
                k < 0.24 -> 0xFF00124E
                k < 0.40 -> 0xFF003A9B
                k < 0.56 -> 0xFF008EDC
                k < 0.70 -> 0xFF0CE6EB
                k < 0.82 -> 0xFF60F5D2
                k < 0.91 -> 0xFFFFE037
                k < 0.97 -> 0xFFFF8412
                else -> 0xFFFF1E14
            }.toInt()
        }
        private val heights = IntArray(MAX_LEVEL + 1) { level ->
            TRACE_ROWS - 1 - (level * (TRACE_ROWS - 1) * 0.94f / MAX_LEVEL).roundToInt()
        }
        private val gridX = IntArray(11) { (it * (WIDTH - 1) / 10f).roundToInt() }
        private val background = IntArray(TRACE_SIZE) { 0xFF070A10.toInt() }.apply {
            for (x in gridX) for (i in x until size step WIDTH) this[i] = 0xFF1D252B.toInt()
            for (y in 0 until TRACE_ROWS step TRACE_ROWS / 4) {
                fill(0xFF1D252B.toInt(), y * WIDTH, (y + 1) * WIDTH)
            }
        }
        private val trailOpacity = intArrayOf(82, 56, 38, 26)
    }

    private val pixels = IntArray(WIDTH * HEIGHT)
    private val waterfall = IntArray(WIDTH * WATERFALL_ROWS) { colors[0] }
    private var firstRow = 0
    private val trails = arrayOfNulls<IntArray>(trailOpacity.size)

    // The returned storage is reused. Call setPixels before rendering the next frame.
    fun render(samples: IntArray?): IntArray {
        background.copyInto(pixels)
        if (samples == null) {
            trails.fill(null)
            waterfall.fill(colors[0])
            firstRow = 0
        } else {
            require(samples.size == WIDTH)
            firstRow = if (firstRow == 0) waterfall.size - WIDTH else firstRow - WIDTH
            for (age in trails.indices.reversed()) {
                trails[age]?.let { trace(it, trailOpacity[age]) }
                if (age > 0) trails[age] = trails[age - 1]
            }
            // The assembler publishes a new array for every complete frame.
            trails[0] = samples
            for (x in 0 until WIDTH) {
                val level = samples[x].coerceIn(0, MAX_LEVEL)
                val color = colors[level]
                waterfall[firstRow + x] = color
                if (level > 2) vertical(x, heights[level], TRACE_ROWS - 1, color, 77)
            }
            trace(samples, 256)
            vertical(WIDTH / 2, 0, TRACE_ROWS - 1, 0xFFFFFF, 102)
        }
        waterfall.copyInto(pixels, TRACE_SIZE, firstRow)
        waterfall.copyInto(pixels, pixels.size - firstRow, 0, firstRow)
        for (i in 1..9) vertical(gridX[i], TRACE_ROWS, HEIGHT - 1, 0x1E8BC0, 58)
        for (y in 1..5) {
            val start = TRACE_SIZE + y * WATERFALL_ROWS / 6 * WIDTH
            for (i in start until start + WIDTH) blend(i, 0x1E8BC0, 34)
        }
        vertical(WIDTH / 2, TRACE_ROWS, HEIGHT - 1, 0xE8F8FF, 170)
        return pixels
    }

    // Adjacent columns meet halfway vertically so even a single-bin peak
    // stays connected on both sides. Keep a soft edge on the live trace.
    private fun trace(samples: IntArray, alpha: Int) {
        var previous = samples[0].coerceIn(0, MAX_LEVEL)
        for (x in 0 until WIDTH) {
            val level = samples[x].coerceIn(0, MAX_LEVEL)
            val y = heights[level]
            val next = if (x == WIDTH - 1) level else samples[x + 1].coerceIn(0, MAX_LEVEL)
            val peak = maxOf(previous, level, next)
            val top = (heights[peak] + y) / 2
            val bottom = (heights[minOf(previous, level, next)] + y) / 2
            val color = colors[peak]
            if (alpha == 256) {
                if (top > 0) blend((top - 1) * WIDTH + x, color, 72)
                if (bottom + 1 < TRACE_ROWS) blend((bottom + 1) * WIDTH + x, color, 72)
            }
            vertical(x, top, bottom, color, alpha)
            previous = level
        }
    }

    private fun vertical(x: Int, top: Int, bottom: Int, color: Int, alpha: Int) {
        var index = top * WIDTH + x
        val last = bottom * WIDTH + x
        while (index <= last) {
            blend(index, color, alpha)
            index += WIDTH
        }
    }

    // Opaque RGB interpolation with opacity in 1/256 units.
    private fun blend(index: Int, color: Int, alpha: Int) {
        val base = pixels[index]
        val inverse = 256 - alpha
        val rb = (color and 0xFF00FF) * alpha + (base and 0xFF00FF) * inverse
        val g = (color and 0x00FF00) * alpha + (base and 0x00FF00) * inverse
        pixels[index] = 0xFF000000.toInt() or ((rb ushr 8) and 0xFF00FF) or ((g ushr 8) and 0x00FF00)
    }
}

private class ScopePicture(val frame: IcomScopeAssembler.Frame?, val image: ImageBitmap)

@Composable
private fun RowScope.ScopeTool(title: String, value: String, color: Color, onClick: (() -> Unit)?) {
    Box(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.10f))
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = Pal.Text2, fontSize = 10.sp, lineHeight = 13.sp, maxLines = 1)
            Text(value, color = if (onClick == null) Pal.Muted else color, fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, lineHeight = 15.sp, maxLines = 1)
        }
    }
}

@Composable
private fun ScopeChip(label: String, onClick: (() -> Unit)?) {
    Surface(
        shape = ArchPillShape,
        color = Color.White.copy(alpha = if (onClick != null) 0.07f else 0.035f),
        modifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier,
    ) { uk.hamdigital.ui.Text(label, color = if (onClick != null) Pal.Text2 else Pal.Dim, fontSize = 8.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 1, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) }
}

@Composable
fun IcomScopePanel(
    modifier: Modifier = Modifier,
    showLabels: Boolean = true,
    showHeader: Boolean = true,
    spanText: String = "±25 kHz",
    speedText: String = "",
    refreshFps: Int = 30,
    enabled: Boolean = true,
    tuneLocked: Boolean = false,
    lockText: String? = null,
    onLockClick: (() -> Unit)? = null,
    rfGainText: String? = null,
    powerText: String? = null,
    squelchText: String? = null,
    onRfGainClick: (() -> Unit)? = null,
    onPowerClick: (() -> Unit)? = null,
    onSquelchClick: (() -> Unit)? = null,
    onChannelClick: (() -> Unit)? = null,
    onBandClick: (() -> Unit)? = null,
    onSpanClick: (() -> Unit)? = null,
    onSpeedClick: (() -> Unit)? = null,
    onRefreshClick: (() -> Unit)? = null,
    onFrequencyPreview: ((Long) -> Unit)? = null,
    onFrequencyDragChange: ((Boolean) -> Unit)? = null,
    onFrequencyTap: ((Long) -> Unit)? = null,
    compactTools: Boolean = false,
) {
    var picture by remember { mutableStateOf<ScopePicture?>(null) }
    var fps by remember { mutableIntStateOf(0) }
    val intervalMs by rememberUpdatedState(1000L / refreshFps.coerceIn(1, 60))
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val raster = withContext(Dispatchers.Default) { ScopeRaster() }
            val buffers = withContext(Dispatchers.Default) {
                Array(2) {
                    createBitmap(ScopeRaster.WIDTH, ScopeRaster.HEIGHT)
                        .apply { setHasAlpha(false) }
                }
            }
            val images = buffers.map { it.asImageBitmap() }
            var slot = 0
            var frameCount = 0
            launch {
                while (true) {
                    delay(1000)
                    fps = frameCount
                    frameCount = 0
                }
            }
            IcomNet.scope.collect { frame ->
                val startMs = SystemClock.uptimeMillis()
                val target = buffers[slot]
                withContext(Dispatchers.Default) {
                    val pixels = raster.render(frame?.amplitudes)
                    target.setPixels(pixels, 0, ScopeRaster.WIDTH, 0, 0, ScopeRaster.WIDTH, ScopeRaster.HEIGHT)
                }
                // Publish the frequency range and the completed bitmap together.
                picture = ScopePicture(frame, images[slot])
                slot = 1 - slot
                if (frame != null) {
                    frameCount++
                    // StateFlow keeps just the newest sample during rendering and pacing.
                    delay(intervalMs - (SystemClock.uptimeMillis() - startMs))
                } else {
                    frameCount = 0
                    fps = 0
                }
            }
        }
    }
    val latestPreview by rememberUpdatedState(onFrequencyPreview)
    val latestTap by rememberUpdatedState(onFrequencyTap)
    val latestDragChange by rememberUpdatedState(onFrequencyDragChange)
    var cursorHz by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(enabled, tuneLocked) {
        if (!enabled || tuneLocked) {
            cursorHz = null
            latestDragChange?.invoke(false)
        }
    }
    fun frequencyAt(x: Float, width: Float): Long? {
        val scope = picture?.frame ?: return null
        if (width <= 0f || scope.endMhz <= scope.startMhz) return null
        val mhz = scope.startMhz + (scope.endMhz - scope.startMhz) * (x / width).coerceIn(0f, 1f)
        val hz = (mhz * 1_000_000.0).toLong()
        return hz.takeIf { it in 30_000L..1_300_000_000L }
    }
    fun markerX(width: Float): Float? {
        val hz = cursorHz ?: return null
        val scope = picture?.frame ?: return null
        if (width <= 0f || scope.endMhz <= scope.startMhz) return null
        val mhz = hz / 1_000_000.0
        if (mhz !in scope.startMhz..scope.endMhz) return null
        return ((mhz - scope.startMhz) / (scope.endMhz - scope.startMhz) * width).toFloat()
    }
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFF070A10))
            .border(1.dp, Pal.Separator, RoundedCornerShape(20.dp)),
    ) {
        if (showHeader && compactTools) {
            Row(
                Modifier.fillMaxWidth().height(40.dp).padding(horizontal = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ScopeTool("跨度", spanText, Pal.Cyan, onSpanClick)
                ScopeTool("扫描速度", speedText.ifBlank { "—" }, Pal.Text2, onSpeedClick)
                ScopeTool("调谐", if (tuneLocked) "已锁定" else "未锁定",
                    if (tuneLocked) Pal.Amber else Pal.Text2, onLockClick)
                ScopeTool("刷新率", "$fps FPS", Pal.Text2, onRefreshClick)
            }
        } else if (showHeader) Row(
            Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = ArchPillShape,
                color = Pal.Accent.copy(alpha = 0.16f),
                modifier = if (onSpanClick != null) Modifier.clickable { onSpanClick() } else Modifier,
            ) { uk.hamdigital.ui.Text(spanText, color = Pal.Cyan, fontSize = 8.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)) }
            if (speedText.isNotBlank()) Surface(
                shape = ArchPillShape,
                color = Color.White.copy(alpha = 0.07f),
                modifier = if (onSpeedClick != null) Modifier.clickable { onSpeedClick() } else Modifier,
            ) { uk.hamdigital.ui.Text(speedText, color = Pal.Text2, fontSize = 8.sp, modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)) }
            if (lockText != null) Surface(
                shape = ArchPillShape,
                color = if (tuneLocked) Pal.Amber.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.07f),
                modifier = if (onLockClick != null) Modifier.clickable { onLockClick() } else Modifier,
            ) { uk.hamdigital.ui.Text(lockText, color = if (tuneLocked) Pal.Amber else Pal.Text2, fontSize = 8.sp, modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)) }
            if (rfGainText != null || onRfGainClick != null) ScopeChip("RF", onRfGainClick)
            if (powerText != null || onPowerClick != null) ScopeChip("PWR", onPowerClick)
            if (squelchText != null || onSquelchClick != null) ScopeChip("SQL", onSquelchClick)
            if (onChannelClick != null) ScopeChip("CH", onChannelClick)
            if (onBandClick != null) ScopeChip("BAND", onBandClick)
            Spacer(Modifier.weight(1f))
            Surface(
                shape = ArchPillShape,
                color = Color.White.copy(alpha = 0.07f),
                modifier = if (onRefreshClick != null) Modifier.clickable { onRefreshClick() } else Modifier,
            ) { uk.hamdigital.ui.Text("${fps}FPS", color = Pal.Text2, fontSize = 8.sp, modifier = Modifier.padding(horizontal = 5.dp, vertical = 3.dp)) }
        }
        Box(
            Modifier.fillMaxWidth().weight(1f).then(
                if (enabled && !tuneLocked && latestTap != null) Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        var selectedHz: Long? = null
                        var completed = false
                        fun moveTo(x: Float) {
                            val clamped = x.coerceIn(0f, size.width.toFloat())
                            val hz = frequencyAt(clamped, size.width.toFloat()) ?: return
                            if (hz == selectedHz) return
                            selectedHz = hz
                            cursorHz = hz
                            latestPreview?.invoke(hz)
                        }
                        latestDragChange?.invoke(true)
                        moveTo(down.position.x)
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                moveTo(change.position.x)
                                change.consume()
                                if (!change.pressed) {
                                    completed = true
                                    break
                                }
                            }
                        } finally {
                            if (completed) selectedHz?.let { latestTap?.invoke(it) }
                            else cursorHz = null
                            latestDragChange?.invoke(false)
                        }
                    }
                } else Modifier,
            ),
        ) {
            Canvas(Modifier.fillMaxSize().graphicsLayer()) {
                // Read picture here, not during composition. Only this draw node
                // needs invalidating when the radio emits another frame.
                picture?.let {
                    drawImage(it.image, dstSize = IntSize(size.width.toInt(), size.height.toInt()))
                }
                markerX(size.width)?.let { x ->
                    drawLine(Color(0x3330D158), Offset(x, 0f), Offset(x, size.height), 7f)
                    drawLine(Color(0xFF30D158), Offset(x, 0f), Offset(x, size.height), 2f)
                    drawCircle(Color(0xFF30D158), 4.5f, Offset(x, 5f))
                }
            }
        }
        if (showLabels) {
            val range by remember {
                derivedStateOf { picture?.frame?.let { it.startMhz to it.endMhz } }
            }
            val labels = remember(range) {
                range?.let { (start, end) -> "%.6f".format(start) to "%.6f".format(end) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(labels?.first ?: "—", color = Pal.Muted, fontSize = 9.sp)
                Text(labels?.second ?: "—", color = Pal.Muted, fontSize = 9.sp)
            }
        }
    }
}
