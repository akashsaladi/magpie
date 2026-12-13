package com.akashsaladi.magpie.ui.glass

import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.shapes.RoundedRectangle
import com.kyant.shapes.RoundedRectangularShape

/** The layer that glass cards blur and bend (the coloured background). */
val LocalBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** False when the user turned effects off, or the phone is too old for blur. */
val LocalGlassOn = staticCompositionLocalOf { true }

fun glassSupported() = Build.VERSION.SDK_INT >= 31

/**
 * Liquid glass: blurs and refracts whatever is behind, with a soft highlight on the edge.
 * Lens refraction needs Android 13+; Android 12 gets blur only; older phones and the
 * "effects off" setting get a plain translucent surface, which costs almost nothing.
 */
@Composable
fun Modifier.glass(
    shape: RoundedRectangularShape = RoundedRectangle(28.dp),
    tint: Color = Color.Unspecified,
    backdrop: Backdrop? = LocalBackdrop.current,
    refraction: Boolean = true,
): Modifier {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    val surface = if (tint.isSpecified) tint
        else if (dark) Color.White.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.42f)
    if (!LocalGlassOn.current || backdrop == null) {
        val plain = if (tint.isSpecified) tint else scheme.surfaceContainerHigh.copy(alpha = 0.92f)
        return this
            .clip(shape)
            .background(plain)
            .border(0.5.dp, scheme.outlineVariant.copy(alpha = 0.6f), shape)
    }
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(8.dp.toPx())
            if (refraction) lens(16.dp.toPx(), 32.dp.toPx())
        },
        onDrawSurface = { drawRect(surface) },
    )
}

/** Soft colour blobs from the theme, so the glass has something to bend. Drawn once, no animation. */
@Composable
fun GlassBackground(modifier: Modifier = Modifier, backdrop: LayerBackdrop?) {
    val s = MaterialTheme.colorScheme
    val dark = s.background.luminance() < 0.5f
    val a = if (dark) 0.45f else 0.55f
    Canvas(modifier.then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)) {
        drawRect(s.background)
        fun blob(color: Color, x: Float, y: Float, r: Float) {
            val c = Offset(size.width * x, size.height * y)
            val radius = size.minDimension * r
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = a), Color.Transparent), c, radius), radius, c)
        }
        blob(s.primary, 0.1f, 0.08f, 0.95f)
        blob(s.tertiary, 1.0f, 0.32f, 0.8f)
        blob(s.secondary, 0.15f, 0.68f, 0.85f)
        blob(s.primary, 0.95f, 0.98f, 0.8f)
    }
}

@Composable
fun rememberGlassBackdrop(enabled: Boolean): LayerBackdrop? {
    val backdrop = rememberLayerBackdrop()
    return if (enabled) backdrop else null
}
