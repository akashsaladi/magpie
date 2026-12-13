package com.akashsaladi.magpie.data

import java.util.UUID

enum class Mode(val label: String) {
    AUTO("Auto"), VIDEO("Video"), AUDIO("Audio"), PHOTOS("Photos")
}

enum class Quality(val label: String, val height: Int?) {
    BEST("Best", null), P2160("4K", 2160), P1080("1080p", 1080), P720("720p", 720), P480("480p", 480)
}

enum class Status { QUEUED, STARTING, DOWNLOADING, SAVING, DONE, FAILED, CANCELED;
    val active get() = this == QUEUED || this == STARTING || this == DOWNLOADING || this == SAVING
}

data class DownloadTask(
    val url: String,
    val mode: Mode,
    val quality: Quality,
    val id: String = UUID.randomUUID().toString(),
    val status: Status = Status.QUEUED,
    val progress: Float = -1f, // 0..100, or -1 when unknown
    val title: String? = null,
    val detail: String = "Waiting",
    val saved: List<HistoryItem> = emptyList(),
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
