package uk.hamdigital.ui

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

internal fun appSurfaceScale(widthDp: Float, heightDp: Float): Float = when {
    widthDp < 360f -> min(widthDp / 360f, heightDp / 640f).coerceIn(0.68f, 1f)
    heightDp < 520f -> (heightDp / 520f).coerceIn(0.78f, 1f)
    else -> 1f
}

/**
 * Compose surface sizing for ordinary phones, tablets, split-screen and freeform windows.
 *
 * The app owns its typography scale: Android's system font-size multiplier must not enlarge
 * critical controls such as VFO frequencies or the spectrum header beyond their fixed layout.
 * The density scale is reduced only when the available window is genuinely short or narrow.
 */
@Composable
fun AppSurface(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val base = LocalDensity.current
        val scale = appSurfaceScale(maxWidth.value, maxHeight.value)
        CompositionLocalProvider(
            LocalDensity provides Density(base.density * scale, fontScale = 1f),
        ) {
            Surface(Modifier.fillMaxSize(), color = Pal.Bg) { content() }
        }
    }
}
