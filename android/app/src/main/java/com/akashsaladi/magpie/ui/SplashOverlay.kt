package com.akashsaladi.magpie.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.widget.ImageView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.viewinterop.AndroidView
import com.akashsaladi.magpie.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The opening animation from the Magpie kit: plays once on black, then fades into the app,
 * which has been loading underneath. Tap to skip. With animations turned off in system
 * settings it shows the finished logo briefly instead.
 *
 * The animated WebP goes through Android's own decoder, which keeps one frame in memory
 * at a time, so this costs a few MB for 1.6 seconds and nothing afterwards.
 */
@Composable
fun SplashOverlay(onDone: () -> Unit) {
    val context = LocalContext.current
    val reducedMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val drawable: Drawable? = remember {
        val res = if (reducedMotion) R.raw.splash_still else R.raw.splash_magpie
        runCatching { ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.resources, res)) }.getOrNull()
    }

    var leaving by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        targetValue = if (leaving) 0f else 1f,
        animationSpec = tween(280),
        finishedListener = { if (leaving) onDone() },
        label = "splash",
    )

    LaunchedEffect(drawable) {
        when (drawable) {
            null -> {}
            is AnimatedImageDrawable -> {
                val ended = CompletableDeferred<Unit>()
                drawable.repeatCount = 0
                drawable.registerAnimationCallback(object : Animatable2.AnimationCallback() {
                    override fun onAnimationEnd(d: Drawable?) { ended.complete(Unit) }
                })
                drawable.start()
                withTimeoutOrNull(2600) { ended.await() }   // never hold the app back if a frame stalls
                delay(220)                                   // let the final glint land
            }
            else -> delay(700)
        }
        leaving = true
    }
    DisposableEffect(drawable) {
        onDispose { (drawable as? AnimatedImageDrawable)?.let { it.stop(); it.clearAnimationCallbacks() } }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { leaving = true } },
        contentAlignment = Alignment.Center,
    ) {
        // the kit's artwork carries its own margins: match the shorter side, cap on tablets
        val side = min(min(maxWidth, maxHeight), 650.dp)
        if (drawable != null) {
            AndroidView(
                factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setImageDrawable(drawable) } },
                modifier = Modifier.size(side),
            )
        }
    }
}
