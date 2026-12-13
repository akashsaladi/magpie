package com.akashsaladi.magpie.ui.share

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.akashsaladi.magpie.R
import com.akashsaladi.magpie.data.Mode

/**
 * One-tap targets in the system share sheet's top row. Picking one starts the download
 * straight away; picking plain "Magpie" opens the quality picker instead.
 */
object ShareShortcuts {
    private const val CATEGORY = "com.akashsaladi.magpie.LINK_TARGET"
    private const val BEST = "share_best"
    private const val AUDIO = "share_audio"

    fun modeFor(id: String?): Mode? = when (id) {
        BEST -> Mode.AUTO
        AUDIO -> Mode.AUDIO
        else -> null
    }

    fun publish(context: Context) {
        runCatching {
            val icon = IconCompat.createWithResource(context, R.mipmap.ic_launcher)
            fun make(id: String, short: String, long: String, rank: Int) =
                ShortcutInfoCompat.Builder(context, id)
                    .setShortLabel(short)
                    .setLongLabel(long)
                    .setIcon(icon)
                    .setRank(rank)
                    .setLongLived(true)
                    .setCategories(setOf(CATEGORY))
                    // only for the share sheet, not the long-press menu on the home screen
                    .setExcludedFromSurfaces(ShortcutInfoCompat.SURFACE_LAUNCHER)
                    .setIntent(Intent(Intent.ACTION_SEND).setClass(context, ShareActivity::class.java).setType("text/plain"))
                    .build()
            ShortcutManagerCompat.setDynamicShortcuts(context, listOf(
                make(BEST, "Best video", "Download best quality", 0),
                make(AUDIO, "MP3 audio", "Download as MP3", 1),
            ))
        }
    }
}
