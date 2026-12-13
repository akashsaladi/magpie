package com.akashsaladi.magpie.engine

import android.content.Context
import android.content.pm.PackageManager
import com.akashsaladi.magpie.data.DownloadTask
import com.akashsaladi.magpie.data.HistoryItem
import com.akashsaladi.magpie.data.Mode
import com.akashsaladi.magpie.data.Settings
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLException
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream

class MagpieError(message: String) : Exception(message)
class Canceled : Exception("Canceled")

/**
 * Same decisions as the desktop magpie.py:
 * plain file -> direct download, page -> yt-dlp, no video -> gallery-dl photos.
 */
object Engine {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0 Mobile Safari/537.36"
    private val PAGE_TYPES = setOf("text/html", "application/xhtml+xml")
    private val SKIP = listOf(".part", ".ytdl", ".temp", ".tmp", ".json")

    private val galleryProcesses = ConcurrentHashMap<String, Process>()
    private val canceled = ConcurrentHashMap.newKeySet<String>()

    @Volatile private var ready = false

    /** Unpacks python and ffmpeg on first use (a few seconds, once per install). */
    fun ensureReady(context: Context) {
        if (ready) return
        synchronized(this) {
            if (ready) return
            YoutubeDL.getInstance().init(context.applicationContext)
            FFmpeg.getInstance().init(context.applicationContext)
            ready = true
        }
    }

    fun ytDlpVersion(context: Context): String? = runCatching {
        ensureReady(context)
        YoutubeDL.getInstance().version(context.applicationContext)
    }.getOrNull()

    fun updateYtDlp(context: Context): String {
        ensureReady(context)
        val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE)
        val version = YoutubeDL.getInstance().version(context.applicationContext)
        return if (status == YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE) "Already up to date ($version)" else "Updated to $version"
    }

    /** Read straight from the bundled zip, so it works before the first photo download. */
    fun galleryDlVersion(context: Context): String? = runCatching {
        ZipInputStream(context.assets.open("gallerydl.zip")).use { zip ->
            generateSequence { zip.nextEntry }.firstOrNull { it.name == "GALLERYDL_VERSION" }
                ?.let { zip.readBytes().toString(Charsets.UTF_8).trim() }
        }
    }.getOrNull()

    fun cancel(id: String) {
        canceled += id
        runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        galleryProcesses.remove(id)?.destroy()
    }

    private fun checkCanceled(id: String) {
        if (id in canceled) throw Canceled()
    }

    /** Runs one task to the end and returns what was saved. Blocking: call on a background thread. */
    fun download(context: Context, task: DownloadTask, settings: Settings, update: (DownloadTask.() -> DownloadTask) -> Unit): List<HistoryItem> {
        val work = File(context.cacheDir, "work/${task.id}").apply { deleteRecursively(); mkdirs() }
        try {
            if (task.mode == Mode.AUTO || task.mode == Mode.VIDEO) {
                update { copy(detail = "Checking link") }
                val direct = probe(task.url)
                if (direct != null) return listOf(directDownload(context, task, direct, update))
            }
            checkCanceled(task.id)
            update { copy(detail = "Starting engine") }
            ensureReady(context)
            if (task.mode == Mode.PHOTOS) {
                galleryDl(context, task, work, update)
            } else {
                try {
                    ytDlp(context, task, settings, work, update)
                } catch (e: YoutubeDL.CanceledException) {
                    throw Canceled()
                } catch (e: YoutubeDLException) {
                    checkCanceled(task.id)
                    val reason = ytError(e)
                    if (task.mode != Mode.AUTO) throw MagpieError(reason)
                    update { copy(detail = "No video here, looking for photos", progress = -1f) }
                    work.listFiles()?.forEach { it.deleteRecursively() }
                    try {
                        galleryDl(context, task, work, update)
                    } catch (g: MagpieError) {
                        throw MagpieError("$reason\nNo photos found either.")
                    }
                }
            }
            checkCanceled(task.id)
            return publish(context, task, work, update)
        } finally {
            canceled -= task.id
            work.deleteRecursively()
        }
    }

    // ---- plain files ----

    private fun probe(url: String): HttpURLConnection? {
        // some sites block a browser user agent coming from an app, so try without one too
        for (ua in listOf(UA, null)) {
            val conn = try {
                (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    if (ua != null) setRequestProperty("User-Agent", ua)
                }
            } catch (e: Exception) {
                return null
            }
            val code = try { conn.responseCode } catch (e: IOException) { conn.disconnect(); return null }
            if (code in listOf(401, 403, 406, 429)) { conn.disconnect(); continue }
            if (code >= 300) { conn.disconnect(); return null } // let yt-dlp follow redirects and report errors
            val type = (conn.contentType ?: "").substringBefore(';').trim().lowercase()
            if (type in PAGE_TYPES || "mpegurl" in type || "dash+xml" in type) { conn.disconnect(); return null }
            return conn
        }
        return null
    }

    private fun fileName(conn: HttpURLConnection): String {
        val cd = conn.getHeaderField("Content-Disposition") ?: ""
        val star = Regex("""filename\*\s*=\s*[^']*'[^']*'([^;]+)""", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)
        val plain = Regex("""filename\s*=\s*"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(cd)?.groupValues?.get(1)
        var name = star?.let { URLDecoder.decode(it, "UTF-8") } ?: plain
            ?: URLDecoder.decode(conn.url.path.substringAfterLast('/'), "UTF-8")
        name = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").trim(' ', '.')
        if (name.isEmpty()) name = "download"
        if (!name.contains('.')) {
            val type = (conn.contentType ?: "").substringBefore(';').trim()
            android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.let { name += ".$it" }
        }
        return name.take(150)
    }

    private fun directDownload(context: Context, task: DownloadTask, conn: HttpURLConnection,
                               update: (DownloadTask.() -> DownloadTask) -> Unit): HistoryItem {
        val name = fileName(conn)
        val total = conn.contentLengthLong
        update { copy(title = name, status = com.akashsaladi.magpie.data.Status.DOWNLOADING, detail = "Downloading file", progress = if (total > 0) 0f else -1f) }
        val pending = MediaSaver.create(context, name, MediaSaver.mimeOf(name))
        try {
            conn.inputStream.use { input ->
                val buf = ByteArray(1 shl 16)
                var done = 0L
                var last = 0L
                while (true) {
                    checkCanceled(task.id)
                    val n = input.read(buf)
                    if (n < 0) break
                    pending.stream.write(buf, 0, n)
                    done += n
                    val now = System.currentTimeMillis()
                    if (now - last > 300) {
                        last = now
                        update { copy(progress = if (total > 0) done * 100f / total else -1f, detail = sizeText(done) + if (total > 0) " of ${sizeText(total)}" else "") }
                    }
                }
                if (total > 0 && done < total) throw MagpieError("Connection dropped at ${sizeText(done)} of ${sizeText(total)}")
            }
        } catch (e: Exception) {
            MediaSaver.abort(context, pending)
            throw e
        } finally {
            conn.disconnect()
        }
        return MediaSaver.finish(context, pending, task.url)
    }

    // ---- yt-dlp ----

    private fun ytDlp(context: Context, task: DownloadTask, s: Settings, dir: File,
                      update: (DownloadTask.() -> DownloadTask) -> Unit) {
        val req = YoutubeDLRequest(task.url)
        req.addOption("-o", File(dir, "%(title).80B [%(id)s].%(ext)s").absolutePath)
        req.addOption("--no-mtime")
        req.addOption(if (s.playlist) "--yes-playlist" else "--no-playlist")
        if (task.mode == Mode.AUDIO) {
            req.addOption("-f", "ba/b")
            req.addOption("-x")
            req.addOption("--audio-format", "mp3")
            req.addOption("--audio-quality", "192K")
            req.addOption("--embed-metadata")
            if (s.coverArt) {
                req.addOption("--embed-thumbnail")
                req.addOption("--convert-thumbnails", "jpg")
            }
        } else {
            // best resolution; at equal resolution prefer h264 mp4 so it plays everywhere
            val res = task.quality.height?.let { "res:$it" } ?: "res"
            req.addOption("-f", "bv*+ba/b")
            req.addOption("-S", "$res,vcodec:h264,ext:mp4:m4a")
            req.addOption("--merge-output-format", "mp4")
            req.addOption("--embed-metadata")
            if (s.embedSubs) {
                req.addOption("--embed-subs")
                req.addOption("--sub-langs", "en.*,-live_chat")
            }
            if (s.sponsorBlock) req.addOption("--sponsorblock-remove", "sponsor")
        }
        update { copy(status = com.akashsaladi.magpie.data.Status.DOWNLOADING, detail = "Finding the video") }
        var last = 0L
        YoutubeDL.getInstance().execute(req, task.id) { progress, eta, line ->
            val now = System.currentTimeMillis()
            val title = Regex("""Destination: (.+)$""").find(line)?.groupValues?.get(1)
                ?.let { File(it).nameWithoutExtension.replace(Regex("""\s\[[^\]]+]$"""), "").replace(Regex("""\.f\d+$"""), "") }
            val step = when {
                line.startsWith("[Merger]") -> "Joining video and audio"
                line.startsWith("[ExtractAudio]") -> "Converting to mp3"
                line.startsWith("[EmbedThumbnail]") -> "Adding cover art"
                line.startsWith("[SponsorBlock]") || line.startsWith("[ModifyChapters]") -> "Cutting sponsor segments"
                line.startsWith("[EmbedSubtitle]") -> "Adding subtitles"
                else -> null
            }
            if (title != null || step != null || now - last > 300) {
                last = now
                update {
                    copy(
                        title = title ?: this.title,
                        progress = if (step != null) -1f else progress,
                        detail = step ?: if (progress >= 0) "${progress.toInt()}%" + (if (eta > 0) " · ${eta}s left" else "") else detail,
                    )
                }
            }
        }
    }

    private fun ytError(e: YoutubeDLException): String {
        val msg = e.message ?: return "yt-dlp failed"
        return msg.lines().lastOrNull { it.contains("ERROR:") }?.substringAfter("ERROR:")?.trim()
            ?: msg.lines().lastOrNull { it.isNotBlank() }?.trim() ?: "yt-dlp failed"
    }

    // ---- gallery-dl ----

    private fun galleryDir(context: Context) = File(context.filesDir, "gallerydl")

    /** Unpacks the bundled gallery-dl once per app install or update. */
    private fun ensureGalleryDl(context: Context): File {
        val dir = galleryDir(context)
        val info = if (android.os.Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION") context.packageManager.getPackageInfo(context.packageName, 0)
        }
        val stamp = info.lastUpdateTime.toString()
        val marker = File(dir, ".installed")
        if (marker.exists() && marker.readText() == stamp) return dir
        dir.deleteRecursively()
        dir.mkdirs()
        val root = dir.canonicalPath + File.separator
        ZipInputStream(context.assets.open("gallerydl.zip").buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val out = File(dir, entry.name)
                if (!out.canonicalPath.startsWith(root)) continue
                if (entry.isDirectory) { out.mkdirs(); continue }
                out.parentFile?.mkdirs()
                out.outputStream().use { zip.copyTo(it) }
            }
        }
        marker.writeText(stamp)
        return dir
    }

    private fun galleryDl(context: Context, task: DownloadTask, dir: File,
                          update: (DownloadTask.() -> DownloadTask) -> Unit) {
        val bundle = ensureGalleryDl(context)
        val lib = context.applicationInfo.nativeLibraryDir
        // same environment youtubedl-android gives its python
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val python = File(packages, "python")
        val home = File(context.filesDir, "gallerydl-home").apply { mkdirs() }
        val cmd = listOf("$lib/libpython.so", "-m", "gallery_dl", "--no-mtime", "-D", dir.absolutePath, task.url)
        val pb = ProcessBuilder(cmd)
        pb.environment().apply {
            put("LD_LIBRARY_PATH", "${python.absolutePath}/usr/lib:${packages.absolutePath}/ffmpeg/usr/lib")
            put("SSL_CERT_FILE", "${python.absolutePath}/usr/etc/tls/cert.pem")
            put("REQUESTS_CA_BUNDLE", "${python.absolutePath}/usr/etc/tls/cert.pem")
            put("PYTHONHOME", "${python.absolutePath}/usr")
            put("PYTHONPATH", bundle.absolutePath)
            put("PYTHONIOENCODING", "utf-8")
            put("HOME", home.absolutePath)
            put("TMPDIR", context.cacheDir.absolutePath)
            put("PATH", (System.getenv("PATH") ?: "/system/bin") + ":" + lib)
        }
        update { copy(status = com.akashsaladi.magpie.data.Status.DOWNLOADING, detail = "Looking for photos", progress = -1f) }
        val process = pb.start()
        galleryProcesses[task.id] = process
        val errors = StringBuilder()
        val errThread = Thread {
            process.errorStream.bufferedReader().forEachLine { if (errors.length < 8000) errors.appendLine(it) }
        }.apply { start() }
        var count = 0
        process.inputStream.bufferedReader().forEachLine { line ->
            if (line.isNotBlank()) {
                count++
                val name = File(line.removePrefix("# ").trim()).name
                update { copy(title = title ?: name, detail = "Got $count file" + if (count == 1) "" else "s") }
            }
        }
        process.waitFor()
        errThread.join(2000)
        galleryProcesses.remove(task.id)
        checkCanceled(task.id)
        if (count == 0) {
            val reason = errors.lines().lastOrNull { "error" in it.lowercase() }?.substringAfter("]")?.trim()
            throw MagpieError(reason?.takeIf { it.isNotEmpty() } ?: "No photos found")
        }
    }

    // ---- results ----

    private fun publish(context: Context, task: DownloadTask, dir: File,
                        update: (DownloadTask.() -> DownloadTask) -> Unit): List<HistoryItem> {
        val files = dir.walkTopDown().filter { f -> f.isFile && SKIP.none { f.name.endsWith(it) } }.toList()
        if (files.isEmpty()) throw MagpieError("Nothing was downloaded")
        update { copy(status = com.akashsaladi.magpie.data.Status.SAVING, detail = "Saving to your phone", progress = -1f) }
        return files.map { file ->
            // yt-dlp names plain files it can't identify ".unknown_video"; use the link's extension
            val fixed = if (file.extension == "unknown_video") {
                val ext = URL(task.url).path.substringAfterLast('.', "bin").take(8)
                File(file.parentFile, file.nameWithoutExtension + "." + ext).also { file.renameTo(it) }
            } else file
            MediaSaver.saveFile(context, fixed, task.url)
        }
    }

    fun sizeText(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1048576.0)
        else -> "%.2f GB".format(bytes / 1073741824.0)
    }
}
