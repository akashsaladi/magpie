package com.akashsaladi.magpie

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.akashsaladi.magpie.data.DownloadStore
import com.akashsaladi.magpie.data.SettingsStore
import com.akashsaladi.magpie.ui.share.ShareShortcuts

class MagpieApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SettingsStore.init(this)
        DownloadStore.init(this)
        ShareShortcuts.publish(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PROGRESS, getString(R.string.channel_progress), NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, getString(R.string.channel_done), NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    companion object {
        const val CHANNEL_PROGRESS = "progress"
        const val CHANNEL_DONE = "done"
    }
}
