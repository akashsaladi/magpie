@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.akashsaladi.magpie.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akashsaladi.magpie.data.DownloadStore
import com.akashsaladi.magpie.data.DownloadTask
import com.akashsaladi.magpie.data.Mode
import com.akashsaladi.magpie.data.Quality
import com.akashsaladi.magpie.data.Settings
import com.akashsaladi.magpie.data.Status
import com.akashsaladi.magpie.data.findLink
import com.akashsaladi.magpie.service.DownloadService
import com.akashsaladi.magpie.ui.BottomBarSpace
import com.akashsaladi.magpie.ui.GlassCard
import com.akashsaladi.magpie.ui.GlassPrimaryButton
import com.akashsaladi.magpie.ui.ScreenTitle
import com.akashsaladi.magpie.ui.SectionLabel
import com.akashsaladi.magpie.ui.clipboardLink
import com.akashsaladi.magpie.ui.glass.glass
import com.akashsaladi.magpie.ui.hostOf
import com.akashsaladi.magpie.ui.openItem
import com.akashsaladi.magpie.ui.shareItem
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.flow.MutableStateFlow

private val modeIcons = mapOf(
    Mode.AUTO to Icons.Rounded.AutoAwesome,
    Mode.VIDEO to Icons.Rounded.Movie,
    Mode.AUDIO to Icons.Rounded.MusicNote,
    Mode.PHOTOS to Icons.Rounded.PhotoLibrary,
)

private val modeHints = mapOf(
    Mode.AUTO to "Gets the video, or the photos if the post has no video. Plain file links download as they are.",
    Mode.VIDEO to "Best video as MP4 that plays on any phone.",
    Mode.AUDIO to "Audio only, saved as MP3 with title and cover art.",
    Mode.PHOTOS to "Every photo and video in a post or gallery (X, Instagram, Reddit, Pinterest and more).",
)

@Composable
fun HomeScreen(settings: Settings, incoming: MutableStateFlow<String?>) {
    val context = LocalContext.current
    var link by rememberSaveable { mutableStateOf("") }
    var mode by rememberSaveable { mutableStateOf(settings.defaultMode) }
    var quality by rememberSaveable { mutableStateOf(settings.defaultQuality) }
    val tasks by DownloadStore.tasks.collectAsStateWithLifecycle()

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun start(url: String, m: Mode = mode, q: Quality = quality) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        DownloadService.enqueue(context, url, m, q)
    }

    // a link shared in from another app
    val shared by incoming.collectAsStateWithLifecycle()
    LaunchedEffect(shared) {
        val url = shared ?: return@LaunchedEffect
        incoming.value = null
        link = url
    }

    // offer the copied link whenever the app comes to the front
    val focused = LocalWindowInfo.current.isWindowFocused
    var copied by remember { mutableStateOf<String?>(null) }
    var used by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(focused) { if (focused) copied = clipboardLink(context) }

    val validLink = findLink(link)
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 12.dp, bottom = bottom + BottomBarSpace),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { ScreenTitle("Magpie", "Videos, photos and files from any link") }

        item {
            GlassCard {
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Paste a link") },
                    leadingIcon = { Icon(Icons.Rounded.Link, null) },
                    trailingIcon = {
                        if (link.isNotEmpty()) IconButton(onClick = { link = "" }) { Icon(Icons.Rounded.Close, "Clear") }
                        else IconButton(onClick = { clipboardLink(context)?.let { link = it } }) { Icon(Icons.Rounded.ContentPaste, "Paste") }
                    },
                    singleLine = true,
                    shape = RoundedRectangle(18.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { validLink?.let { start(it); used = it; link = "" } }),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = Color.Transparent,
                        focusedContainerColor = Color.Transparent,
                    ),
                )
                if (link.isNotBlank() && validLink == null) {
                    Text("That doesn't look like a link. It should start with http:// or https://",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                val suggestion = copied?.takeIf { it != used && it != validLink }
                AnimatedVisibility(suggestion != null) {
                    Row(
                        Modifier.fillMaxWidth().clip(Capsule()).clickable { link = suggestion ?: ""; used = suggestion }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.ContentPaste, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Use copied link: ${suggestion?.let(::hostOf) ?: ""}", style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }

        item {
            GlassCard {
                SectionLabel("What to save")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Mode.entries.forEachIndexed { i, m ->
                        SegmentedButton(
                            selected = mode == m,
                            onClick = { mode = m },
                            shape = SegmentedButtonDefaults.itemShape(i, Mode.entries.size),
                            icon = { Icon(modeIcons.getValue(m), null, Modifier.size(18.dp)) },
                        ) { Text(m.label, maxLines = 1) }
                    }
                }
                Text(modeHints.getValue(mode), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                AnimatedVisibility(mode == Mode.AUTO || mode == Mode.VIDEO) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionLabel("Video quality")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(Quality.entries) { q ->
                                FilterChip(selected = quality == q, onClick = { quality = q }, label = { Text(q.label) })
                            }
                        }
                    }
                }
            }
        }

        item {
            GlassPrimaryButton("Download", Icons.Rounded.Download, enabled = validLink != null) {
                validLink?.let { start(it); used = it; link = "" }
            }
        }

        if (tasks.isEmpty()) {
            item { TipsCard() }
        } else {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Downloads", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (tasks.any { !it.status.active }) TextButton(onClick = { DownloadStore.clearFinished() }) { Text("Clear finished") }
                }
            }
            items(tasks, key = { it.id }) { task ->
                TaskCard(task, onRetry = {
                    DownloadStore.removeTask(task.id)
                    start(task.url, task.mode, task.quality)
                })
            }
        }
    }
}

@Composable
private fun TaskCard(task: DownloadTask, onRetry: () -> Unit) {
    val context = LocalContext.current
    val s = MaterialTheme.colorScheme
    val (icon, tint) = when (task.status) {
        Status.QUEUED -> Icons.Rounded.Schedule to s.onSurfaceVariant
        Status.STARTING, Status.DOWNLOADING, Status.SAVING -> Icons.Rounded.Download to s.primary
        Status.DONE -> Icons.Rounded.CheckCircle to s.primary
        Status.FAILED -> Icons.Rounded.ErrorOutline to s.error
        Status.CANCELED -> Icons.Rounded.Block to s.onSurfaceVariant
    }
    Column(
        Modifier.fillMaxWidth().glass(RoundedRectangle(24.dp), refraction = false).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Icon(icon, null, tint = tint, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(task.title ?: hostOf(task.url), style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(task.choice, task.detail).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = if (task.status == Status.FAILED) s.error else s.onSurfaceVariant,
                    maxLines = 4, overflow = TextOverflow.Ellipsis,
                )
                task.stats()?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = s.primary, maxLines = 1)
                }
            }
            when {
                task.status.active -> IconButton(onClick = { DownloadService.cancel(context, task.id) }) { Icon(Icons.Rounded.Close, "Cancel") }
                task.status == Status.FAILED || task.status == Status.CANCELED ->
                    IconButton(onClick = onRetry) { Icon(Icons.Rounded.Refresh, "Try again") }
                else -> IconButton(onClick = { DownloadStore.removeTask(task.id) }) { Icon(Icons.Rounded.Close, "Remove") }
            }
        }
        if (task.status.active) {
            if (task.progress >= 0) LinearProgressIndicator(progress = { task.progress / 100f }, modifier = Modifier.fillMaxWidth())
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (task.status == Status.DONE && task.saved.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { openItem(context, task.saved.first()) }) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Open")
                }
                OutlinedButton(onClick = { shareItem(context, task.saved.first()) }) {
                    Icon(Icons.Rounded.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Share")
                }
            }
        }
    }
}

@Composable
private fun TipsCard() {
    GlassCard(refraction = false) {
        SectionLabel("Quick ways in")
        Tip(Icons.Rounded.Share, "Share a link to Magpie from any app. It starts downloading straight away.")
        Tip(Icons.Rounded.TextFields, "Select a link in any text and pick \"Download with Magpie\".")
        Tip(Icons.Rounded.ContentPaste, "Copy a link, open Magpie, and tap the suggestion that appears.")
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun Tip(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}
