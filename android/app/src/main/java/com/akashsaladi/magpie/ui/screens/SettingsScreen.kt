@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.akashsaladi.magpie.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Language
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akashsaladi.magpie.BuildConfig
import com.akashsaladi.magpie.data.DownloadStore
import com.akashsaladi.magpie.data.Mode
import com.akashsaladi.magpie.data.Quality
import com.akashsaladi.magpie.data.Settings
import com.akashsaladi.magpie.data.Speed
import com.akashsaladi.magpie.data.SettingsStore
import com.akashsaladi.magpie.data.ThemeMode
import com.akashsaladi.magpie.engine.Engine
import com.akashsaladi.magpie.ui.BottomBarSpace
import com.akashsaladi.magpie.ui.GlassCard
import com.akashsaladi.magpie.ui.ScreenTitle
import com.akashsaladi.magpie.ui.SectionLabel
import com.akashsaladi.magpie.ui.Segmented
import com.akashsaladi.magpie.ui.SettingSwitch
import com.akashsaladi.magpie.ui.glass.glassSupported
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun SettingsScreen(settings: Settings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tasks by DownloadStore.tasks.collectAsStateWithLifecycle()
    var ytVersion by remember { mutableStateOf<String?>(null) }
    var galleryVersion by remember { mutableStateOf<String?>(null) }
    var updating by remember { mutableStateOf(false) }
    var updateMsg by remember { mutableStateOf<String?>(null) }
    var tempSize by remember { mutableStateOf(0L) }
    val work = File(context.cacheDir, "work")

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            galleryVersion = Engine.galleryDlVersion(context)
            tempSize = work.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            ytVersion = Engine.ytDlpVersion(context) ?: "unavailable"
        }
    }

    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    fun set(change: Settings.() -> Settings) = SettingsStore.update { it.change() }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 12.dp, bottom = bottom + BottomBarSpace),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenTitle("Settings", null) }

        item {
            GlassCard {
                SectionLabel("Look")
                Segmented(ThemeMode.entries, settings.theme, { it.label }) { t -> set { copy(theme = t) } }
                SettingSwitch("Colours from wallpaper", "Material You. Android 12 and newer.",
                    settings.dynamicColor, enabled = Build.VERSION.SDK_INT >= 31) { v -> set { copy(dynamicColor = v) } }
                SettingSwitch(
                    "Liquid glass",
                    if (glassSupported()) "Blur and refraction behind cards. Turn off to save battery and memory."
                    else "Needs Android 12 or newer. Plain cards are used instead.",
                    settings.glass && glassSupported(), enabled = glassSupported(),
                ) { v -> set { copy(glass = v) } }
            }
        }

        item {
            GlassCard(refraction = false) {
                SectionLabel("Downloads")
                Text("Default mode", style = MaterialTheme.typography.bodyLarge)
                Segmented(Mode.entries, settings.defaultMode, { it.label }) { m -> set { copy(defaultMode = m) } }
                Text("Default video quality", style = MaterialTheme.typography.bodyLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(Quality.entries) { q ->
                        FilterChip(selected = settings.defaultQuality == q, onClick = { set { copy(defaultQuality = q) } }, label = { Text(q.label) })
                    }
                }
                Text("Downloads at the same time", style = MaterialTheme.typography.bodyLarge)
                Segmented(listOf(1, 2, 3), settings.parallel, { it.toString() }) { n -> set { copy(parallel = n) } }
                Text("Download speed", style = MaterialTheme.typography.bodyLarge)
                Segmented(Speed.entries, settings.speed, { it.label }) { v -> set { copy(speed = v) } }
                Text(settings.speed.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SettingSwitch("Skip the quality picker", "Shared links start straight away with the defaults above instead of showing sizes first.",
                    settings.skipPicker) { v -> set { copy(skipPicker = v) } }
                SettingSwitch("Whole playlists", "Off: only the one video from a playlist link.",
                    settings.playlist) { v -> set { copy(playlist = v) } }
            }
        }

        item {
            GlassCard(refraction = false) {
                SectionLabel("Video and audio")
                SettingSwitch("English subtitles", "Embedded in the video when the site has them.",
                    settings.embedSubs) { v -> set { copy(embedSubs = v) } }
                SettingSwitch("Skip sponsor segments", "YouTube only, using SponsorBlock.",
                    settings.sponsorBlock) { v -> set { copy(sponsorBlock = v) } }
                SettingSwitch("Cover art in MP3s", "Uses the video thumbnail.",
                    settings.coverArt) { v -> set { copy(coverArt = v) } }
            }
        }

        item {
            GlassCard(refraction = false) {
                SectionLabel("Engine")
                Text("yt-dlp ${ytVersion ?: "(starting…)"} · gallery-dl ${galleryVersion ?: "?"}",
                    style = MaterialTheme.typography.bodyMedium)
                Text("Sites change often. If downloads from a site start failing, update yt-dlp.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalButton(enabled = !updating, onClick = {
                        updating = true
                        updateMsg = null
                        scope.launch {
                            updateMsg = withContext(Dispatchers.IO) {
                                runCatching { Engine.updateYtDlp(context) }.getOrElse { "Update failed: ${it.message}" }
                            }
                            ytVersion = withContext(Dispatchers.IO) { Engine.ytDlpVersion(context) }
                            updating = false
                        }
                    }) {
                        if (updating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.SystemUpdate, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Update yt-dlp")
                    }
                }
                updateMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                OutlinedButton(
                    enabled = tasks.none { it.status.active } && tempSize > 0,
                    onClick = {
                        scope.launch {
                            withContext(Dispatchers.IO) { work.deleteRecursively() }
                            tempSize = 0
                        }
                    },
                ) {
                    Icon(Icons.Rounded.CleaningServices, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Clear leftover temp files (${Engine.sizeText(tempSize)})")
                }
            }
        }

        item {
            GlassCard(refraction = false) {
                SectionLabel("Where files go")
                Text("Videos: Movies/Magpie\nPhotos: Pictures/Magpie\nAudio: Music/Magpie\nOther files: Download/Magpie",
                    style = MaterialTheme.typography.bodyMedium)
            }
        }

        item {
            GlassCard(refraction = false) {
                SectionLabel("About")
                Text("Magpie ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge)
                Text("Built on yt-dlp, gallery-dl and FFmpeg. For personal use: respect each site's terms and creators' rights.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp))
                LinkRow(Icons.Rounded.Code, "GitHub", "@akashsaladi", "https://github.com/akashsaladi")
                LinkRow(Icons.Rounded.Language, "Website", "saladi.dev", "https://saladi.dev")
            }
        }

        item {
            Text(
                "An akashsaladi app",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun LinkRow(icon: ImageVector, label: String, value: String, url: String) {
    val context = LocalContext.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable {
                try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                catch (_: ActivityNotFoundException) { }
            }
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}
