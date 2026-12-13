package com.akashsaladi.magpie.engine

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.akashsaladi.magpie.data.HistoryItem
import java.io.File
import java.io.OutputStream
import java.util.UUID

/**
 * Puts finished files where the phone's apps can see them:
 * videos in Movies/Magpie, photos in Pictures/Magpie, audio in Music/Magpie,
 * anything else in Download/Magpie.
 */
object MediaSaver {

    fun mimeOf(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
            "mkv" -> "video/x-matroska"
            "opus" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            else -> "application/octet-stream"
        }
    }

    private fun target(mime: String): Pair<Uri, String> {
        val vol = MediaStore.VOLUME_EXTERNAL_PRIMARY
        return when {
            mime.startsWith("video/") -> MediaStore.Video.Media.getContentUri(vol) to Environment.DIRECTORY_MOVIES
            mime.startsWith("audio/") -> MediaStore.Audio.Media.getContentUri(vol) to Environment.DIRECTORY_MUSIC
            mime.startsWith("image/") -> MediaStore.Images.Media.getContentUri(vol) to Environment.DIRECTORY_PICTURES
            else -> MediaStore.Downloads.getContentUri(vol) to Environment.DIRECTORY_DOWNLOADS
        }
    }

    class Pending(val uri: Uri, val mime: String, val stream: OutputStream)

    /** Creates a hidden entry; call [finish] when the bytes are written, or [abort]. */
    fun create(context: Context, name: String, mime: String): Pending {
        val (collection, dir) = target(mime)
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/Magpie")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(collection, values) ?: error("Android refused to create $name")
        val stream = resolver.openOutputStream(uri) ?: run {
            resolver.delete(uri, null, null)
            error("Could not open $name for writing")
        }
        return Pending(uri, mime, stream)
    }

    fun finish(context: Context, pending: Pending, source: String): HistoryItem {
        pending.stream.close()
        val resolver = context.contentResolver
        resolver.update(pending.uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        var name = "download"
        var size = 0L
        resolver.query(pending.uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
            null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                size = it.getLong(1)
            }
        }
        return HistoryItem(UUID.randomUUID().toString(), name, pending.uri.toString(), pending.mime, size,
            System.currentTimeMillis(), source)
    }

    fun abort(context: Context, pending: Pending) {
        runCatching { pending.stream.close() }
        runCatching { context.contentResolver.delete(pending.uri, null, null) }
    }

    fun saveFile(context: Context, file: File, source: String): HistoryItem {
        val pending = create(context, file.name, mimeOf(file.name))
        try {
            file.inputStream().use { it.copyTo(pending.stream, 1 shl 16) }
        } catch (e: Exception) {
            abort(context, pending)
            throw e
        }
        return finish(context, pending, source)
    }
}
