package com.akashsaladi.magpie.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akashsaladi.magpie.data.Settings
import com.akashsaladi.magpie.ui.glass.GlassBackground
import com.akashsaladi.magpie.ui.glass.LocalBackdrop
import com.akashsaladi.magpie.ui.glass.LocalGlassOn
import com.akashsaladi.magpie.ui.glass.glass
import com.akashsaladi.magpie.ui.glass.glassSupported
import com.akashsaladi.magpie.ui.glass.rememberGlassBackdrop
import com.akashsaladi.magpie.ui.screens.HomeScreen
import com.akashsaladi.magpie.ui.screens.LibraryScreen
import com.akashsaladi.magpie.ui.screens.SettingsScreen
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.shapes.Capsule
import kotlinx.coroutines.flow.MutableStateFlow

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    LIBRARY("Library", Icons.Rounded.VideoLibrary),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

/** Room left at the bottom of each screen for the floating tab bar. */
val BottomBarSpace = 112.dp

@Composable
fun MagpieRoot(settings: Settings, incoming: MutableStateFlow<String?>) {
    val glassOn = settings.glass && glassSupported()
    // background only: what cards on the page bend
    val background = rememberGlassBackdrop(glassOn)
    // background + page: what the floating tab bar bends
    val page = rememberGlassBackdrop(glassOn)
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    BackHandler(tab != Tab.HOME) { tab = Tab.HOME }

    val shared by incoming.collectAsStateWithLifecycle()
    LaunchedEffect(shared) { if (shared != null) tab = Tab.HOME }

    CompositionLocalProvider(LocalGlassOn provides glassOn, LocalBackdrop provides background) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().then(if (page != null) Modifier.layerBackdrop(page) else Modifier)) {
                GlassBackground(Modifier.fillMaxSize(), background)
                Crossfade(targetState = tab, label = "tab") { current ->
                    when (current) {
                        Tab.HOME -> HomeScreen(settings, incoming)
                        Tab.LIBRARY -> LibraryScreen()
                        Tab.SETTINGS -> SettingsScreen(settings)
                    }
                }
            }
            TabBar(tab, { tab = it }, page, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun TabBar(selected: Tab, onSelect: (Tab) -> Unit, backdrop: Backdrop?, modifier: Modifier) {
    val s = MaterialTheme.colorScheme
    Row(
        modifier
            .navigationBarsPadding()
            .padding(bottom = 14.dp)
            .glass(Capsule(), backdrop = backdrop ?: LocalBackdrop.current, blur = true)
            .height(64.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Tab.entries.forEach { t ->
            val on = t == selected
            val bg by animateColorAsState(if (on) s.primary.copy(alpha = 0.16f) else Color.Transparent, label = "tabBg")
            val fg by animateColorAsState(if (on) s.primary else s.onSurfaceVariant, label = "tabFg")
            Row(
                Modifier
                    .height(52.dp)
                    .clip(Capsule())
                    .background(bg)
                    .clickable { onSelect(t) }
                    .padding(horizontal = 18.dp)
                    .animateContentSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(t.icon, contentDescription = t.label, tint = fg)
                if (on) {
                    Spacer(Modifier.width(8.dp))
                    Text(t.label, style = MaterialTheme.typography.labelLarge, color = fg)
                }
            }
        }
    }
}
