package com.akashsaladi.magpie.data

import java.util.UUID

enum class Mode(val label: String) {
    AUTO("Auto"), VIDEO("Video"), AUDIO("Audio"), PHOTOS("Photos")
}

enum class Quality(val label: String, val height: Int?) {
    BEST("Best", null), P2160("4K", 2160), P1080("1080p", 1080), P720("720p", 720), P480("480p", 480)
}

enum class Speed(val label: String, val hint: String) {
    FAST("Fast", "Up to 4 connections at once. Biggest gain on X, Instagram and other streamed videos."),
    NORMAL("Normal", "One connection, like a browser."),
    SAVER("Data saver", "Capped at 1 MB/s so it doesn't hog your connection."),
}

enum class Status { QUEUED, STARTING, DOWNLOADING, SAVING, DONE, FAILED, CANCELED;
    val active get() = this == QUEUED || this == STARTING || this == DOWNLOADING || this == SAVING
}

data class DownloadTask(
    val url: String,
    val mode: Mode,
    val quality: Quality,
    val id: String = UUID.randomUUID().toString(),
    val speed: Speed = Speed.FAST,
    val format: String? = null,      // exact yt-dlp format picked in the share sheet
    val choice: String? = null,      // what was picked, e.g. "1080p MP4"
    val expected: Long = -1,         // size shown before the download started
    val status: Status = Status.QUEUED,
    val progress: Float = -1f,       // 0..100, or -1 when unknown
    val title: String? = null,
    val detail: String = "Waiting",
    val done: Long = -1,             // bytes so far
    val total: Long = -1,            // bytes in all
    val rate: Long = -1,             // bytes per second
    val eta: Long = -1,              // seconds left
    val saved: List<HistoryItem> = emptyList(),
) {
    /** "12.3 MB of 24.3 MB · 2.1 MB/s · 6s left", while bytes are moving. */
    fun stats(): String? {
        if (status != Status.DOWNLOADING || done < 0) return null
        val parts = mutableListOf(if (total > 0) "${sizeText(done)} of ${sizeText(total)}" else sizeText(done))
        if (rate > 0) parts += "${sizeText(rate)}/s"
        if (eta > 0) parts += timeLeft(eta)
        return parts.joinToString(" · ")
    }
}

fun sizeText(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1048576.0)
    else -> "%.2f GB".format(bytes / 1073741824.0)
}

fun timeLeft(seconds: Long): String = when {
    seconds < 60 -> "${seconds}s left"
    seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s left"
    else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m left"
}

fun durationText(seconds: Long): String =
    if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, (seconds % 3600) / 60, seconds % 60)
    else "%d:%02d".format(seconds / 60, seconds % 60)

/** One thing the share sheet offers: a video height, MP3, the photos, or a plain file. */
data class Choice(
    val mode: Mode,
    val label: String,        // "1080p"
    val note: String,         // "MP4 · H.264"
    val size: Long,           // bytes, -1 if unknown
    val estimate: Boolean,    // size is worked out from bitrate, not reported by the site
    val format: String? = null,
    val quality: Quality = Quality.BEST,
)

/** What a link turned out to be, before anything is downloaded. */
data class LinkInfo(
    val url: String,
    val title: String,
    val site: String,
    val thumbnail: String? = null,
    val duration: Long = -1,
    val choices: List<Choice>,
)

enum class Kind { VIDEO, AUDIO, IMAGE, FILE;
    companion object {
        fun of(mime: String) = when {
            mime.startsWith("video/") -> VIDEO
            mime.startsWith("audio/") -> AUDIO
            mime.startsWith("image/") -> IMAGE
            else -> FILE
        }
    }
}

data class HistoryItem(
    val id: String,
    val name: String,
    val uri: String,
    val mime: String,
    val size: Long,
    val time: Long,
    val source: String,
) {
    val kind get() = Kind.of(mime)
}

private val LINK = Regex("""https?://[^\s"'<>]+""")

/** First http(s) link in a piece of shared text, without trailing punctuation. */
fun findLink(text: String?): String? =
    text?.let { LINK.find(it)?.value?.trimEnd('.', ',', ')', ']', '!', '?', ';') }
