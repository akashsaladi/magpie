package com.akashsaladi.magpie.engine

import android.content.Context
import android.content.pm.PackageManager
import com.akashsaladi.magpie.data.Choice
import com.akashsaladi.magpie.data.DownloadTask
import com.akashsaladi.magpie.data.HistoryItem
import com.akashsaladi.magpie.data.LinkInfo
import com.akashsaladi.magpie.data.Mode
import com.akashsaladi.magpie.data.Quality
import com.akashsaladi.magpie.data.Settings
import com.akashsaladi.magpie.data.Speed
import com.akashsaladi.magpie.data.Status
import org.json.JSONObject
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
    private const val SAVER_RATE = 1024L * 1024 // bytes a second in data saver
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

    // ---- look before downloading ----

    private val SOCIAL = listOf("x.com", "twitter.com", "instagram.com", "reddit.com", "pinterest.", "tumblr.com",
        "facebook.com", "threads.net", "bsky.app", "tiktok.com", "imgur.com", "flickr.com", "deviantart.com")

    private fun host(url: String) = runCatching { URL(url).host.removePrefix("www.").removePrefix("m.") }.getOrDefault(url)

    private fun photosChoice() = Choice(Mode.PHOTOS, "Photos", "Every image in the post, full size", -1, false)

    private fun JSONObject.str(k: String): String? = if (isNull(k)) null else optString(k).takeIf { it.isNotEmpty() }
    private fun JSONObject.num(k: String): Double? = if (isNull(k)) null else optDouble(k).takeIf { !it.isNaN() }

    /**
     * Works out what a link offers and how big each option is, without downloading it.
     * Blocking; [processId] lets the share sheet stop it when closed.
     */
    fun inspect(context: Context, url: String, settings: Settings, processId: String): LinkInfo {
        val site = host(url)
        probe(url)?.let { conn ->
            val name = fileName(conn)
            val size = conn.contentLengthLong
            val type = (conn.contentType ?: "").substringBefore(';').trim()
            conn.disconnect()
            val ext = name.substringAfterLast('.', "").uppercase()
            return LinkInfo(url, name, site, choices = listOf(
                Choice(Mode.AUTO, "Original file", listOf(ext, type).filter { it.isNotEmpty() }.joinToString(" · "), size, false)))
        }
        ensureReady(context)
        val req = YoutubeDLRequest(url)
        req.addOption("--dump-single-json")
        req.addOption("--skip-download")
        req.addOption("--no-warnings")
        req.addOption(if (settings.playlist) "--flat-playlist" else "--no-playlist")
        val json = try {
            JSONObject(YoutubeDL.getInstance().execute(req, processId).out)
        } catch (e: YoutubeDL.CanceledException) {
            throw Canceled()
        } catch (e: YoutubeDLException) {
            // no video on the page: most likely a photo post
            return LinkInfo(url, site, site, choices = listOf(photosChoice()))
        }
        val title = json.str("title") ?: site
        val thumb = json.str("thumbnail")
        val extractor = json.str("extractor_key") ?: site
        val uploader = json.str("uploader") ?: json.str("channel")
        val siteLabel = listOfNotNull(uploader, extractor.takeIf { it != "Generic" } ?: site).joinToString(" · ")
        val social = SOCIAL.any { it in site }

        if (json.str("_type") == "playlist") {
            val n = json.optJSONArray("entries")?.length() ?: 0
            val note = "$n videos"
            val choices = listOf(Quality.BEST, Quality.P1080, Quality.P720, Quality.P480).map {
                Choice(Mode.VIDEO, if (it == Quality.BEST) "Best" else it.label, note, -1, false, quality = it)
            } + Choice(Mode.AUDIO, "MP3 audio", note, -1, false)
            return LinkInfo(url, "$title ($n)", siteLabel, thumb, choices = choices)
        }

        val duration = json.num("duration") ?: -1.0
        data class F(val id: String, val height: Int, val video: Boolean, val audio: Boolean, val vcodec: String,
                     val ext: String, val size: Long, val exact: Boolean, val tbr: Double, val abr: Double, val proto: String)
        val raw = json.optJSONArray("formats")
        val list = (0 until (raw?.length() ?: 0)).map { raw!!.getJSONObject(it) }.ifEmpty { listOf(json) }
        val formats = list.mapNotNull { o ->
            val id = o.str("format_id") ?: return@mapNotNull null
            val vcodec = o.str("vcodec") ?: ""
            val acodec = o.str("acodec") ?: ""
            val height = o.num("height")?.toInt() ?: 0
            if (o.str("ext") in listOf("mhtml", "jpg", "webp", "png")) return@mapNotNull null
            val video = vcodec != "none" && height > 0
            val audio = acodec != "none" && (acodec.isNotEmpty() || !video || vcodec.isEmpty())
            if (!video && !audio) return@mapNotNull null
            val tbr = o.num("tbr") ?: o.num("vbr")?.plus(o.num("abr") ?: 0.0) ?: 0.0
            val exact = o.num("filesize")
            val approx = o.num("filesize_approx")
            val size = exact ?: approx ?: if (tbr > 0 && duration > 0) tbr * 125 * duration else -1.0
            F(id, height, video, audio, vcodec, o.str("ext") ?: "", size.toLong(), exact != null,
                tbr, o.num("abr") ?: 0.0, o.str("protocol") ?: "")
        }
        val bestAudio = formats.filter { !it.video && it.audio }
            .maxWithOrNull(compareBy<F>({ it.ext == "m4a" }, { it.abr.takeIf { a -> a > 0 } ?: it.tbr }))
        val choices = mutableListOf<Choice>()
        formats.filter { it.video }.groupBy { it.height }.toSortedMap(reverseOrder()).forEach { (h, fs) ->
            // same preference as a normal download: H.264 MP4 plays everywhere, then bitrate
            val v = fs.maxWith(compareBy<F>({ it.vcodec.startsWith("avc") }, { it.ext == "mp4" },
                { !it.proto.startsWith("m3u8") }, { it.tbr }))
            val withAudio = v.audio || bestAudio == null
            val ids = if (withAudio) v.id else "${v.id}+${bestAudio!!.id}"
            val size = if (v.size < 0) -1 else v.size + if (withAudio || bestAudio!!.size < 0) 0 else bestAudio.size
            val exact = v.exact && (withAudio || bestAudio!!.exact)
            val codec = when {
                v.vcodec.startsWith("avc") -> "H.264"
                v.vcodec.startsWith("vp9") || v.vcodec.startsWith("vp09") -> "VP9"
                v.vcodec.startsWith("av01") -> "AV1"
                v.vcodec.startsWith("hev") || v.vcodec.startsWith("hvc") -> "HEVC"
                else -> null
            }
            val label = when {
                h >= 4320 -> "8K"; h >= 2160 -> "4K"; h >= 1440 -> "1440p (2K)"; else -> "${h}p"
            }
            choices += Choice(Mode.VIDEO, label, listOfNotNull("MP4", codec).joinToString(" · "), size, !exact,
                format = "$ids/bv*[height<=$h]+ba/b[height<=$h]/b")
        }
        if (formats.any { it.audio }) {
            val mp3 = if (duration > 0) (duration * 192_000 / 8).toLong() else -1
            choices += Choice(Mode.AUDIO, "MP3 audio", "192 kbps" + if (duration > 0) " · ${com.akashsaladi.magpie.data.durationText(duration.toLong())}" else "", mp3, true)
        }
        if (social || choices.isEmpty()) choices += photosChoice()
        return LinkInfo(url, title, siteLabel, thumb, duration.toLong(), choices)
    }

    fun stopInspect(processId: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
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
        update { copy(title = name, status = Status.DOWNLOADING, detail = "Downloading file", progress = if (total > 0) 0f else -1f) }
        val pending = MediaSaver.create(context, name, MediaSaver.mimeOf(name))
        try {
            conn.inputStream.use { input ->
                val buf = ByteArray(1 shl 16)
                val start = System.currentTimeMillis()
                var done = 0L
                var last = 0L
                var lastDone = 0L
                var rate = -1L
                while (true) {
                    checkCanceled(task.id)
                    val n = input.read(buf)
                    if (n < 0) break
                    pending.stream.write(buf, 0, n)
                    done += n
                    if (task.speed == Speed.SAVER) {
                        // stay under the cap: sleep until the average is back below it
                        val ahead = done * 1000 / SAVER_RATE - (System.currentTimeMillis() - start)
                        if (ahead > 0) Thread.sleep(ahead)
                    }
                    val now = System.currentTimeMillis()
                    if (now - last >= 500) {
                        if (last > 0) {
                            val inst = (done - lastDone) * 1000 / (now - last)
                            rate = if (rate < 0) inst else (rate * 6 + inst * 4) / 10
                        }
                        last = now
                        lastDone = done
                        val r = rate
                        update {
                            copy(progress = if (total > 0) done * 100f / total else -1f, done = done, total = total, rate = r,
                                eta = if (total > 0 && r > 0) (total - done) / r else -1, detail = "Downloading file")
                        }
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
            req.addOption("-f", task.format ?: "bv*+ba/b")
            req.addOption("-S", "$res,vcodec:h264,ext:mp4:m4a")
            req.addOption("--merge-output-format", "mp4")
            req.addOption("--embed-metadata")
            if (s.embedSubs) {
                req.addOption("--embed-subs")
                req.addOption("--sub-langs", "en.*,-live_chat")
            }
            if (s.sponsorBlock) req.addOption("--sponsorblock-remove", "sponsor")
        }
        when (task.speed) {
            // several pieces at once: big gain on HLS/DASH streams (X, Instagram, Twitch, most news sites)
            Speed.FAST -> { req.addOption("-N", "4"); req.addOption("--http-chunk-size", "10M") }
            Speed.NORMAL -> {}
            Speed.SAVER -> req.addOption("-r", "1M")
        }
        // one machine-readable line per update instead of yt-dlp's rounded MiB text
        req.addOption("--newline")
        req.addOption("--progress-template",
            "download:[mp] %(progress.downloaded_bytes)s %(progress.total_bytes)s %(progress.total_bytes_estimate)s %(progress.speed)s %(progress.eta)s")
        update { copy(status = Status.DOWNLOADING, detail = "Finding the video") }
        var last = 0L
        var finished = 0L      // bytes of parts already done (video, then audio)
        var partTotal = 0L
        var parts = 0
        YoutubeDL.getInstance().execute(req, task.id) { _, _, line ->
            val now = System.currentTimeMillis()
            val dest = Regex("""^\[download] Destination: (.+)$""").find(line)?.groupValues?.get(1)
            if (dest != null) {
                finished += partTotal
                partTotal = 0
                parts++
            }
            val title = dest?.let { File(it).nameWithoutExtension.replace(Regex("""\s\[[^\]]+]$"""), "").replace(Regex("""\.f\d+$"""), "") }
            val step = when {
                line.startsWith("[Merger]") -> "Joining video and audio"
                line.startsWith("[ExtractAudio]") -> "Converting to mp3"
                line.startsWith("[EmbedThumbnail]") -> "Adding cover art"
                line.startsWith("[SponsorBlock]") || line.startsWith("[ModifyChapters]") -> "Cutting sponsor segments"
                line.startsWith("[EmbedSubtitle]") -> "Adding subtitles"
                else -> null
            }
            if (step != null) {
                update { copy(status = Status.SAVING, progress = -1f, detail = step, rate = -1, eta = -1) }
                return@execute
            }
            if (title != null) update { copy(title = title) }
            if (!line.startsWith("[mp] ") || now - last < 400) return@execute
            last = now
            val f = line.removePrefix("[mp] ").trim().split(' ')
            fun num(i: Int) = f.getOrNull(i)?.toDoubleOrNull()?.toLong()
            val got = num(0) ?: return@execute
            partTotal = num(1) ?: num(2) ?: partTotal
            val rate = num(3) ?: -1
            val done = finished + got
            // the size picked in the share sheet covers video and audio together
            val whole = maxOf(task.expected, finished + partTotal)
            val eta = if (whole > 0 && rate > 0) (whole - done).coerceAtLeast(0) / rate else num(4) ?: -1
            val what = when {
                task.mode == Mode.AUDIO -> "Downloading audio"
                parts >= 2 -> "Downloading audio track"
                else -> "Downloading"
            }
            update {
                copy(status = Status.DOWNLOADING, done = done, total = if (whole > 0) whole else -1, rate = rate, eta = eta,
                    progress = if (whole > 0) (done * 100f / whole).coerceAtMost(99.5f) else -1f, detail = what)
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
        update { copy(status = Status.DOWNLOADING, detail = "Looking for photos", progress = -1f) }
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
        update { copy(status = Status.SAVING, detail = "Saving to your phone", progress = -1f) }
        return files.map { file ->
            // yt-dlp names plain files it can't identify ".unknown_video"; use the link's extension
            val fixed = if (file.extension == "unknown_video") {
                val ext = URL(task.url).path.substringAfterLast('.', "bin").take(8)
                File(file.parentFile, file.nameWithoutExtension + "." + ext).also { file.renameTo(it) }
            } else file
            MediaSaver.saveFile(context, fixed, task.url)
        }
    }

    fun sizeText(bytes: Long): String = com.akashsaladi.magpie.data.sizeText(bytes)
}
