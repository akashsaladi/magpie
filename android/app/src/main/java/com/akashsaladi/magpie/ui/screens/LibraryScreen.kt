@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.akashsaladi.magpie.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.akashsaladi.magpie.data.DownloadStore
import com.akashsaladi.magpie.data.HistoryItem
import com.akashsaladi.magpie.data.Kind
import com.akashsaladi.magpie.engine.Engine
import com.akashsaladi.magpie.ui.BottomBarSpace
import com.akashsaladi.magpie.ui.GlassCard
import com.akashsaladi.magpie.ui.ScreenTitle
import com.akashsaladi.magpie.ui.ago
import com.akashsaladi.magpie.ui.copyText
import com.akashsaladi.magpie.ui.deleteItem
import com.akashsaladi.magpie.ui.glass.glass
import com.akashsaladi.magpie.ui.hostOf
import com.akashsaladi.magpie.ui.kindIcon
import com.akashsaladi.magpie.ui.openItem
import com.akashsaladi.magpie.ui.shareItem
import com.akashsaladi.magpie.ui.toast
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// small, shared thumbnail cache (about 8 MB) so scrolling doesn't reload images
private val thumbs = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

private val filters = listOf(null to "All", Kind.VIDEO to "Videos", Kind.AUDIO to "Audio", Kind.IMAGE to "Photos", Kind.FILE to "Files")

@Composable
fun LibraryScreen() {
    val history by DownloadStore.history.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf<Kind?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val shown = remember(history, filter, query) {
        history.filter { (filter == null || it.kind == filter) && (query.isBlank() || it.name.contains(query, ignoreCase = true)) }
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 12.dp, bottom = bottom + BottomBarSpace),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    ScreenTitle("Library", "${history.size} files · ${Engine.sizeText(history.sumOf { it.size })}")
                }
                if (history.isNotEmpty()) IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.DeleteSweep, "Clear list") }
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().glass(Capsule(), refraction = false),
                placeholder = { Text("Search downloads") },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
                singleLine = true,
                shape = Capsule(),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                ),
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filters) { (kind, label) ->
                    FilterChip(selected = filter == kind, onClick = { filter = kind }, label = { Text(label) })
                }
            }
        }
        if (shown.isEmpty()) {
            item {
                GlassCard(refraction = false) {
                    Text(if (history.isEmpty()) "Nothing downloaded yet" else "No matches",
                        style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (history.isEmpty()) "Videos go to Movies/Magpie, photos to Pictures/Magpie, audio to Music/Magpie and other files to Download/Magpie."
                        else "Try another filter or search.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(shown, key = { it.id }) { LibraryRow(it) }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the list?") },
            text = { Text("Your files stay on the phone. Only this list is cleared.") },
            confirmButton = { TextButton(onClick = { DownloadStore.clearHistory(); confirmClear = false }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LibraryRow(item: HistoryItem) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedRectangle(22.dp)
    Row(
        Modifier.fillMaxWidth().glass(shape, refraction = false).clip(shape).clickable { openItem(context, item) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Thumb(item)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${Engine.sizeText(item.size)} · ${ago(item.time)} · ${hostOf(item.source)}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Open") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                    onClick = { menu = false; openItem(context, item) })
                DropdownMenuItem(text = { Text("Share") }, leadingIcon = { Icon(Icons.Rounded.Share, null) },
                    onClick = { menu = false; shareItem(context, item) })
                DropdownMenuItem(text = { Text("Copy source link") }, leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                    onClick = { menu = false; copyText(context, item.source); toast(context, "Link copied") })
                DropdownMenuItem(text = { Text("Delete file") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                    onClick = { menu = false; deleteItem(context, item) })
            }
        }
    }
}

@Composable
private fun Thumb(item: HistoryItem) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(thumbs.get(item.uri), item.uri) {
        if (value == null && item.kind != Kind.FILE) {
            value = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.loadThumbnail(Uri.parse(item.uri), Size(160, 160), null) }
                    .getOrNull()?.also { thumbs.put(item.uri, it) }
            }
        }
    }
    Box(
        Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(kindIcon(item.kind), null, tint = MaterialTheme.colorScheme.primary)
    }
}
