package uk.hamdigital.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import kotlin.math.min
import java.util.Locale

/**
 * Android freeform/floating windows can be narrower and shorter than a phone.
 * Scale the whole Compose surface down only when the window is genuinely narrow;
 * split-screen keeps the normal scale and relies on each page's vertical scroll.
 */
@Composable
fun AppSurface(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val base = LocalDensity.current
        val activity = LocalContext.current.findActivity()
        val hytera = uk.hamdigital.ExternalPttBroadcasts.isHyteraPlatform()
        val multiWindow = activity?.isInMultiWindowMode == true
        val physicalShortSide = min(maxWidth.value, maxHeight.value) * base.density
        val recognizedPhone = isRecognizedPhone(Build.MODEL, Build.MANUFACTURER)
        val scale = appSurfaceScale(
            hytera = hytera,
            multiWindow = multiWindow,
            recognizedPhone = recognizedPhone,
            highResolution = physicalShortSide >= 900f,
            widthDp = maxWidth.value,
            heightDp = maxHeight.value,
        )
        CompositionLocalProvider(
            // Small floating windows keep whole-surface scaling. Normal phones,
            // 1.5K/2K screens and Hytera hardware stay 1:1 and use page scrolling.
            LocalDensity provides Density(base.density * scale, 1f),
        ) {
            Surface(Modifier.fillMaxSize(), color = Pal.Bg) { content() }
        }
    }
}

/**
 * Preserve whole-surface scaling for small non-phone screens and true floating
 * windows. Recognized phones and >=900 px short-side screens are always 1:1.
 */
internal fun appSurfaceScale(
    hytera: Boolean,
    multiWindow: Boolean,
    recognizedPhone: Boolean,
    highResolution: Boolean,
    widthDp: Float,
    heightDp: Float,
): Float {
    if (hytera) return 1f
    val small = widthDp < 360f && heightDp < 600f
    if (!small) return 1f
    if (multiWindow) return min(widthDp / 360f, heightDp / 720f).coerceIn(0.65f, 1f)
    if (recognizedPhone || highResolution) return 1f
    return min(widthDp / 360f, heightDp / 720f).coerceIn(0.65f, 1f)
}

internal fun isRecognizedPhone(model: String?, manufacturer: String?): Boolean {
    val m = model?.trim()?.uppercase(Locale.US).orEmpty()
    val maker = manufacturer?.trim()?.uppercase(Locale.US).orEmpty()
    val makers = setOf(
        "SAMSUNG", "XIAOMI", "REDMI", "POCO", "GOOGLE", "HUAWEI", "HONOR", "OPPO",
        "ONEPLUS", "VIVO", "REALME", "SONY", "MOTOROLA", "NOKIA", "HMD", "LG", "LGE",
        "HTC", "ASUS", "ZTE", "NUBIA", "MEIZU", "LENOVO", "TCL", "SHARP", "SONIM",
    )
    if (makers.any { maker.contains(it) }) return true
    return m.startsWith("SM-") || m.startsWith("PIXEL ") || m == "PIXEL" ||
        m.startsWith("M200") || m.startsWith("CPH") || m.startsWith("V2")
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
