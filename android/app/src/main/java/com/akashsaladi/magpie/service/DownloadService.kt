package com.akashsaladi.magpie.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.akashsaladi.magpie.MagpieApp
import com.akashsaladi.magpie.R
import com.akashsaladi.magpie.data.DownloadStore
import com.akashsaladi.magpie.data.DownloadTask
import com.akashsaladi.magpie.data.HistoryItem
import com.akashsaladi.magpie.data.Mode
import com.akashsaladi.magpie.data.Quality
import com.akashsaladi.magpie.data.SettingsStore
import com.akashsaladi.magpie.data.Speed
import com.akashsaladi.magpie.data.Status
import com.akashsaladi.magpie.engine.Canceled
import com.akashsaladi.magpie.engine.Engine
import com.akashsaladi.magpie.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

/** Runs downloads in the background with a progress notification; stops itself when idle. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gate = Semaphore(SettingsStore.state.value.parallel.coerceIn(1, 3))
    private val running = AtomicInteger(0)
    private var ticker: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        when (intent?.action) {
            ACTION_ENQUEUE -> {
                val url = intent.getStringExtra(EXTRA_URL) ?: return stopIfIdle()
                val task = DownloadTask(
                    url = url,
                    mode = Mode.valueOf(intent.getStringExtra(EXTRA_MODE) ?: Mode.AUTO.name),
                    quality = Quality.valueOf(intent.getStringExtra(EXTRA_QUALITY) ?: Quality.BEST.name),
                    id = intent.getStringExtra(EXTRA_ID) ?: java.util.UUID.randomUUID().toString(),
                    speed = Speed.valueOf(intent.getStringExtra(EXTRA_SPEED) ?: SettingsStore.state.value.speed.name),
                    format = intent.getStringExtra(EXTRA_FORMAT),
                    choice = intent.getStringExtra(EXTRA_CHOICE),
                    title = intent.getStringExtra(EXTRA_TITLE),
                    expected = intent.getLongExtra(EXTRA_EXPECTED, -1),
                )
                if (DownloadStore.task(task.id) != null) return START_NOT_STICKY
                DownloadStore.addTask(task)
                running.incrementAndGet()
                scope.launch {
                    try {
                        gate.withPermit { run(task.id) }
                    } finally {
                        if (running.decrementAndGet() == 0) stopIfIdle()
                    }
                }
            }
            ACTION_CANCEL -> intent.getStringExtra(EXTRA_ID)?.let { cancel(it) }
            ACTION_CANCEL_ALL -> DownloadStore.tasks.value.filter { it.status.active }.forEach { cancel(it.id) }
        }
        if (running.get() == 0) stopIfIdle()
        return START_NOT_STICKY
    }

    private fun cancel(id: String) {
        val task = DownloadStore.task(id) ?: return
        if (task.status == Status.QUEUED) DownloadStore.updateTask(id) { it.copy(status = Status.CANCELED, detail = "Canceled") }
        Engine.cancel(id)
    }

    private fun run(id: String) {
        val task = DownloadStore.task(id) ?: return
        if (task.status != Status.QUEUED) return // canceled while waiting
        DownloadStore.updateTask(id) { it.copy(status = Status.STARTING, detail = "Starting") }
        try {
            val saved = Engine.download(this, task, SettingsStore.state.value) { change ->
                DownloadStore.updateTask(id) { t -> if (t.status.active) t.change() else t }
            }
            DownloadStore.addHistory(saved)
            DownloadStore.updateTask(id) {
                it.copy(status = Status.DONE, progress = 100f, saved = saved,
                    title = it.title ?: saved.first().name,
                    detail = if (saved.size == 1) "Saved · ${Engine.sizeText(saved[0].size)}" else "Saved ${saved.size} files")
            }
            notifyDone(id, saved)
        } catch (e: Canceled) {
            DownloadStore.updateTask(id) { it.copy(status = Status.CANCELED, detail = "Canceled", progress = -1f) }
        } catch (e: com.yausername.youtubedl_android.YoutubeDL.CanceledException) {
            DownloadStore.updateTask(id) { it.copy(status = Status.CANCELED, detail = "Canceled", progress = -1f) }
        } catch (e: Throwable) {
            android.util.Log.e("Magpie", "download failed: ${task.url}", e)
            val msg = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            DownloadStore.updateTask(id) { it.copy(status = Status.FAILED, detail = msg, progress = -1f) }
            notifyFailed(id, msg)
        }
    }

    // ---- notifications ----

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun progressNotification(): Notification {
        val active = DownloadStore.tasks.value.filter { it.status.active }
        val first = active.firstOrNull()
        val cancelAll = PendingIntent.getService(this, 1,
            Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL_ALL), PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(this, MagpieApp.CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_magpie)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .addAction(0, "Cancel all", cancelAll)
        if (first == null) return b.setContentTitle("Magpie").setContentText("Getting ready").build()
        b.setContentTitle(if (active.size == 1) first.title ?: "Downloading" else "${active.size} downloads")
        b.setContentText(first.stats() ?: first.detail)
        if (active.size == 1) first.choice?.let { b.setSubText(it) }
        if (active.size == 1 && first.progress >= 0) b.setProgress(100, first.progress.toInt(), false)
        else b.setProgress(0, 0, true)
        return b.build()
    }

    private fun startInForeground() {
        ServiceCompat.startForeground(this, NOTIF_PROGRESS, progressNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (ticker == null) {
            ticker = scope.launch {
                while (isActive) {
                    delay(1000)
                    if (canNotify()) NotificationManagerCompat.from(this@DownloadService).notify(NOTIF_PROGRESS, progressNotification())
                }
            }
        }
    }

    private fun canNotify() = NotificationManagerCompat.from(this).areNotificationsEnabled()

    @Suppress("MissingPermission")
    private fun notifyDone(id: String, saved: List<HistoryItem>) {
        if (!canNotify() || saved.isEmpty()) return
        val item = saved.first()
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(item.uri), item.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(this, id.hashCode(), Intent.createChooser(view, null),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, MagpieApp.CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_magpie)
            .setContentTitle(if (saved.size == 1) "Downloaded" else "Downloaded ${saved.size} files")
            .setContentText(item.name)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(this).notify(id.hashCode(), n)
    }

    @Suppress("MissingPermission")
    private fun notifyFailed(id: String, msg: String) {
        if (!canNotify()) return
        val n = NotificationCompat.Builder(this, MagpieApp.CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_magpie)
            .setContentTitle("Download failed")
            .setContentText(msg.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(msg))
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(this).notify(id.hashCode(), n)
    }

    private fun stopIfIdle(): Int {
        if (running.get() == 0) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_PROGRESS = 1
        private const val ACTION_ENQUEUE = "enqueue"
        private const val ACTION_CANCEL = "cancel"
        private const val ACTION_CANCEL_ALL = "cancel_all"
        private const val EXTRA_URL = "url"
        private const val EXTRA_MODE = "mode"
        private const val EXTRA_QUALITY = "quality"
        private const val EXTRA_ID = "id"
        private const val EXTRA_SPEED = "speed"
        private const val EXTRA_FORMAT = "format"
        private const val EXTRA_CHOICE = "choice"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_EXPECTED = "expected"

        fun enqueue(context: Context, url: String, mode: Mode, quality: Quality) =
            enqueue(context, DownloadTask(url, mode, quality, speed = SettingsStore.state.value.speed))

        fun enqueue(context: Context, task: DownloadTask): String {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java)
                .setAction(ACTION_ENQUEUE).putExtra(EXTRA_URL, task.url).putExtra(EXTRA_ID, task.id)
                .putExtra(EXTRA_MODE, task.mode.name).putExtra(EXTRA_QUALITY, task.quality.name)
                .putExtra(EXTRA_SPEED, task.speed.name).putExtra(EXTRA_FORMAT, task.format)
                .putExtra(EXTRA_CHOICE, task.choice).putExtra(EXTRA_TITLE, task.title)
                .putExtra(EXTRA_EXPECTED, task.expected))
            return task.id
        }

        fun cancel(context: Context, id: String) {
            val task = DownloadStore.task(id) ?: return
            if (task.status == Status.QUEUED) DownloadStore.updateTask(id) { it.copy(status = Status.CANCELED, detail = "Canceled") }
            Engine.cancel(id)
        }
    }
}
