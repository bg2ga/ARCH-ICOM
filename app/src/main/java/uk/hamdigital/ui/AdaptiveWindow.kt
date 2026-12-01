package uk.hamdigital.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Android freeform/floating windows can be narrower and shorter than a phone.
 * Scale the whole Compose surface down only when the window is genuinely narrow;
 * split-screen keeps the normal scale and relies on each page's vertical scroll.
 */
@Composable
fun AppSurface(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val base = LocalDensity.current
        val scale = if (maxWidth < 360.dp) {
            min(maxWidth.value / 360f, maxHeight.value / 720f).coerceIn(0.65f, 1f)
        } else 1f
        CompositionLocalProvider(
            LocalDensity provides Density(base.density * scale, base.fontScale),
        ) {
            Surface(Modifier.fillMaxSize(), color = Pal.Bg) { content() }
        }
    }
}
