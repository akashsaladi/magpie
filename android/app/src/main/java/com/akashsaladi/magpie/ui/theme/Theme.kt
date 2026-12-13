package com.akashsaladi.magpie.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.akashsaladi.magpie.data.Settings
import com.akashsaladi.magpie.data.ThemeMode

// a magpie's wing: near-black with a blue-green shine
private val Light = lightColorScheme(
    primary = Color(0xFF0B6A7A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB4ECF5),
    onPrimaryContainer = Color(0xFF001F25),
    secondary = Color(0xFF3B5BDB),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE3FF),
    tertiary = Color(0xFF7C4DFF),
    tertiaryContainer = Color(0xFFE9DDFF),
    background = Color(0xFFF4F6FA),
    surface = Color(0xFFF8F9FC),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF6FD6E6),
    onPrimary = Color(0xFF00363F),
    primaryContainer = Color(0xFF004E5A),
    onPrimaryContainer = Color(0xFFB4ECF5),
    secondary = Color(0xFFB8C4FF),
    secondaryContainer = Color(0xFF26386E),
    tertiary = Color(0xFFCFBCFF),
    tertiaryContainer = Color(0xFF4F378B),
    background = Color(0xFF0B0F16),
    surface = Color(0xFF10141B),
)

@Composable
fun isDark(settings: Settings) = when (settings.theme) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun MagpieTheme(settings: Settings, content: @Composable () -> Unit) {
    val dark = isDark(settings)
    val context = LocalContext.current
    val scheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= 31 ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colorScheme = scheme) {
        // no Surface at the root (the glass background sits there), so set the default text/icon colour here
        CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
    }
}
