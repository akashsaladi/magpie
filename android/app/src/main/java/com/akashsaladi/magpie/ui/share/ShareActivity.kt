package com.akashsaladi.magpie.ui.share

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akashsaladi.magpie.data.Choice
import com.akashsaladi.magpie.data.DownloadStore
import com.akashsaladi.magpie.data.DownloadTask
import com.akashsaladi.magpie.data.LinkInfo
import com.akashsaladi.magpie.data.Mode
import com.akashsaladi.magpie.data.Quality
import com.akashsaladi.magpie.data.SettingsStore
import com.akashsaladi.magpie.data.Speed
import com.akashsaladi.magpie.data.Status
import com.akashsaladi.magpie.data.durationText
import com.akashsaladi.magpie.data.findLink
import com.akashsaladi.magpie.data.sizeText
import com.akashsaladi.magpie.engine.Engine
import com.akashsaladi.magpie.service.DownloadService
import com.akashsaladi.magpie.ui.Segmented
import com.akashsaladi.magpie.ui.hostOf
import com.akashsaladi.magpie.ui.openItem
import com.akashsaladi.magpie.ui.theme.MagpieTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Opens over the app a link was shared from: shows each quality with its size, then the
 * download's live progress. Closing it never stops the download; the notification carries on.
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val text = when (intent?.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT) ?: intent.getStringExtra(Intent.EXTRA_SUBJECT)
            Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            else -> intent?.dataString
        }
        val url = findLink(text)
        if (url == null) {
            Toast.makeText(this, "No link in what was shared", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        // picked one of Magpie's direct-share shortcuts in the share sheet: skip the picker
        val shortcut = intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID)
        shortcut?.let { ShortcutManagerCompat.reportShortcutUsed(this, it) }
        val preset = ShareShortcuts.modeFor(shortcut)
        setContent {
            val settings by SettingsStore.state.collectAsStateWithLifecycle()
            MagpieTheme(settings) {
                ShareSheet(url, preset ?: if (settings.skipPicker) settings.defaultMode else null, onClose = ::finish)
            }
        }
    }

    override fun finish() {
        super.finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, android.R.anim.fade_out)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(url: String, preset: Mode?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var taskId by rememberSaveable { mutableStateOf<String?>(null) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun close() {
        scope.launch { sheet.hide() }.invokeOnCompletion { onClose() }
    }

    fun start(task: DownloadTask) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        taskId = DownloadService.enqueue(context, task)
    }

    // shortcut or "skip the picker": start at once with the defaults
    LaunchedEffect(Unit) {
        if (preset != null && taskId == null) {
            val s = SettingsStore.state.value
            start(DownloadTask(url, preset, s.defaultQuality, speed = s.speed,
                choice = if (preset == Mode.AUDIO) "MP3 audio" else "Best quality"))
        }
    }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AnimatedContent(taskId, label = "share") { id ->
                if (id == null) Picker(url, onStart = ::start, onClose = ::close)
                else Progress(id, onClose = ::close, onRetry = { t -> start(t.copy(id = UUID.randomUUID().toString(), status = Status.QUEUED,
                    progress = -1f, done = -1, total = -1, rate = -1, eta = -1, detail = "Waiting")) })
            }
        }
    }
}

// ---------------- picking a quality ----------------

@Composable
private fun Picker(url: String, onStart: (DownloadTask) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val settings = SettingsStore.state.value
    val processId = remember { "inspect-" + UUID.randomUUID() }
    val info by produceState<Result<LinkInfo>?>(null, url) {
        value = withContext(Dispatchers.IO) { runCatching { Engine.inspect(context, url, settings, processId) } }
    }
    DisposableEffect(Unit) { onDispose { if (info == null) Engine.stopInspect(processId) } }
    var picked by rememberSaveable { mutableIntStateOf(0) }
    var speed by rememberSaveable { mutableStateOf(settings.speed) }
    val link = info?.getOrNull()

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Header(link, url)

        when {
            info == null -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Finding qualities and sizes…", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                // no need to wait if best is all you want
                FilledTonalButton(onClick = {
                    onStart(DownloadTask(url, Mode.AUTO, Quality.BEST, speed = speed, choice = "Best quality"))
                }, modifier = Modifier.fillMaxWidth()) { Text("Just download the best") }
            }
            link == null -> {
                Text(info?.exceptionOrNull()?.message ?: "Couldn't read this link", color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { onStart(DownloadTask(url, Mode.AUTO, Quality.BEST, speed = speed, choice = "Best quality")) },
                    modifier = Modifier.fillMaxWidth()) { Text("Try downloading anyway") }
            }
            else -> {
                val choices = link.choices
                Column(
                    Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    choices.forEachIndexed { i, c -> ChoiceRow(c, best = i == 0 && c.mode == Mode.VIDEO, selected = picked == i) { picked = i } }
                }
                Text("Speed", style = MaterialTheme.typography.titleSmall)
                Segmented(Speed.entries, speed, { it.label }) { speed = it; SettingsStore.update { s -> s.copy(speed = it) } }
                Text(speed.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val c = choices[picked.coerceIn(0, choices.lastIndex)]
                Button(
                    onClick = {
                        onStart(DownloadTask(url, c.mode, c.quality, speed = speed, format = c.format,
                            choice = c.label, title = link.title.takeIf { c.mode != Mode.PHOTOS }, expected = c.size))
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(Icons.Rounded.Download, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Download" + if (c.size > 0) " · ${sizeLabel(c)}" else "", style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
    }
}

private fun sizeLabel(c: Choice) = (if (c.estimate) "~" else "") + sizeText(c.size)

@Composable
private fun Header(link: LinkInfo?, url: String) {
    val thumb by produceState<ImageBitmap?>(null, link?.thumbnail) { value = link?.thumbnail?.let { loadThumb(it) } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(width = 112.dp, height = 63.dp).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            val t = thumb
            if (t != null) Image(t, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            else Icon(Icons.Rounded.Link, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            if (link != null && link.duration > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.7f), shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp),
                ) {
                    Text(durationText(link.duration), style = MaterialTheme.typography.labelSmall,
                        color = androidx.compose.ui.graphics.Color.White, modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp))
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(link?.title ?: hostOf(url), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(link?.site ?: url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ChoiceRow(c: Choice, best: Boolean, selected: Boolean, onClick: () -> Unit) {
    val s = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (selected) s.primaryContainer else s.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.label, style = MaterialTheme.typography.titleSmall,
                    color = if (selected) s.onPrimaryContainer else s.onSurface)
                if (best) {
                    Spacer(Modifier.width(8.dp))
                    Surface(color = s.primary, shape = RoundedCornerShape(50)) {
                        Text("BEST", style = MaterialTheme.typography.labelSmall, color = s.onPrimary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp))
                    }
                }
            }
            if (c.note.isNotEmpty()) Text(c.note, style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
        }
        Text(if (c.size > 0) sizeLabel(c) else "", style = MaterialTheme.typography.labelLarge,
            color = if (selected) s.onPrimaryContainer else s.onSurfaceVariant, modifier = Modifier.padding(end = 10.dp))
    }
}

// ---------------- live progress ----------------

@Composable
private fun Progress(id: String, onClose: () -> Unit, onRetry: (DownloadTask) -> Unit) {
    val context = LocalContext.current
    val tasks by DownloadStore.tasks.collectAsStateWithLifecycle()
    val task = tasks.firstOrNull { it.id == id }
    val s = MaterialTheme.colorScheme

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (icon, tint) = when (task?.status) {
                Status.DONE -> Icons.Rounded.TaskAlt to s.primary
                Status.FAILED, Status.CANCELED -> Icons.Rounded.ErrorOutline to s.error
                else -> Icons.Rounded.Download to s.primary
            }
            Icon(icon, null, tint = tint, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(task?.title ?: hostOf(task?.url ?: ""), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(task?.choice, task?.speed?.label?.let { "$it speed" }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = s.onSurfaceVariant)
            }
        }

        when (task?.status) {
            null, Status.QUEUED, Status.STARTING, Status.DOWNLOADING, Status.SAVING -> {
                val p = task?.progress ?: -1f
                if (p >= 0) LinearProgressIndicator(progress = { p / 100f }, modifier = Modifier.fillMaxWidth().height(8.dp))
                else LinearProgressIndicator(Modifier.fillMaxWidth().height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(task?.detail ?: "Starting", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (p >= 0) Text("${p.toInt()}%", style = MaterialTheme.typography.titleMedium, color = s.primary)
                }
                task?.let { t -> StatsRow(t) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { DownloadService.cancel(context, id) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Close, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Stop")
                    }
                    Button(onClick = onClose, modifier = Modifier.weight(1f)) { Text("Keep in background") }
                }
            }
            Status.DONE -> {
                val first = task.saved.firstOrNull()
                Text(task.detail, style = MaterialTheme.typography.bodyMedium, color = s.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text("Done") }
                    if (first != null) Button(onClick = { openItem(context, first); onClose() }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Open")
                    }
                }
            }
            Status.FAILED, Status.CANCELED -> {
                Text(task.detail, style = MaterialTheme.typography.bodyMedium,
                    color = if (task.status == Status.FAILED) s.error else s.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onClose, modifier = Modifier.weight(1f)) { Text("Close") }
                    Button(onClick = { onRetry(task) }, modifier = Modifier.weight(1f)) { Text("Try again") }
                }
            }
        }
    }
}

/** Three figures side by side: how much, how fast, how long. */
@Composable
private fun StatsRow(t: DownloadTask) {
    val done = when {
        t.done < 0 -> "—"
        t.total > 0 -> "${sizeText(t.done)} / ${sizeText(t.total)}"
        else -> sizeText(t.done)
    }
    val rate = if (t.rate > 0 && t.status == Status.DOWNLOADING) "${sizeText(t.rate)}/s" else "—"
    val left = if (t.eta > 0 && t.status == Status.DOWNLOADING) com.akashsaladi.magpie.data.timeLeft(t.eta).removeSuffix(" left") else "—"
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(vertical = 10.dp),
    ) {
        Stat("Downloaded", done, Modifier.weight(1.4f))
        Stat("Speed", rate, Modifier.weight(1f))
        Stat("Time left", left, Modifier.weight(1f))
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Small thumbnail, decoded at a reduced size so a 1280px image doesn't cost 4 MB of RAM. */
private suspend fun loadThumb(url: String): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000
        val bytes = conn.inputStream.use { it.readBytes() }
        conn.disconnect()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 320) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull()
}
