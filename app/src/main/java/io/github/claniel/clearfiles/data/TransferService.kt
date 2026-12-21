package io.github.claniel.clearfiles.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import io.github.claniel.clearfiles.MainActivity
import io.github.claniel.clearfiles.R
import io.github.claniel.clearfiles.app
import io.github.claniel.clearfiles.core.formatSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch

/**
 * Keeps the app running while a copy, move, delete, extract or compress job is going, even when
 * the user leaves the app or swipes it away. The work itself runs in [FileOperations]; this
 * service only holds the app in the foreground and mirrors the progress in a notification with
 * a Cancel button. It stops by itself when the job ends.
 */
class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watcher: Job? = null
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val operations = app.operations
        lastStartId = startId
        if (intent?.action == ACTION_CANCEL) {
            operations.cancel()
            return START_NOT_STICKY
        }
        // Android wants the notification right away, even when the job has just ended.
        val first = operations.progress.value
        try {
            startInForeground(notification(first, waiting = false))
        } catch (_: RuntimeException) {
            // Not allowed to run in the foreground right now; the job keeps going as long as
            // the app is alive anyway.
            stopSelf()
            return START_NOT_STICKY
        }
        if (watcher == null) {
            watcher = scope.launch {
                combine(operations.progress, operations.conflict) { p, c -> p to (c != null) }
                    .conflate()
                    .collect { (p, waiting) ->
                        if (p == null) {
                            finish()
                        } else {
                            if (canNotify()) manager().notify(NOTIFICATION_ID, notification(p, waiting))
                            // The system drops updates that come too fast anyway.
                            delay(UPDATE_INTERVAL_MS)
                        }
                    }
            }
        }
        return START_NOT_STICKY
    }

    private fun startInForeground(n: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    private fun finish() {
        watcher?.cancel()
        watcher = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        // Only stops when no newer job asked for the service in the meantime.
        stopSelf(lastStartId)
    }

    /** Android 15 limits how long a data sync service may run; give the notification back then. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        finish()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun manager() = getSystemService(NotificationManager::class.java)

    /** Updates need the notification permission on Android 13 and newer; the job runs either way. */
    private fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun notification(p: OperationProgress?, waiting: Boolean): Notification {
        ensureChannel(this)
        val res = resources
        val locale = res.configuration.locales[0]
        val title = if (p == null) {
            getString(R.string.notification_working)
        } else {
            res.getQuantityString(operationTitle(p.kind), p.itemCount, p.itemCount)
        }
        val text = when {
            p == null -> null
            waiting -> getString(R.string.notification_conflict)
            p.fraction == null -> getString(R.string.progress_counting)
            p.kind != OperationKind.DELETE && p.bytesTotal > 0 ->
                getString(R.string.progress_bytes, formatSize(p.bytesDone, locale), formatSize(p.bytesTotal, locale))
            else -> getString(R.string.progress_files, p.filesDone, p.filesTotal)
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancel = PendingIntent.getService(
            this, 1,
            Intent(this, TransferService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val fraction = p?.fraction
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_clearfiles)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setProgress(PROGRESS_MAX, ((fraction ?: 0f) * PROGRESS_MAX).toInt(), fraction == null && !waiting)
            .addAction(
                Notification.Action.Builder(null as Icon?, getString(R.string.action_cancel), cancel).build(),
            )
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()
    }

    companion object {
        const val CHANNEL_ID = "operations"
        const val NOTIFICATION_ID = 41
        const val ACTION_CANCEL = "io.github.claniel.clearfiles.action.CANCEL_OPERATION"
        private const val PROGRESS_MAX = 1000
        private const val UPDATE_INTERVAL_MS = 500L

        fun operationTitle(kind: OperationKind): Int = when (kind) {
            OperationKind.COPY -> R.plurals.copying_items
            OperationKind.MOVE -> R.plurals.moving_items
            OperationKind.DELETE -> R.plurals.deleting_items
            OperationKind.EXTRACT -> R.plurals.extracting_items
            OperationKind.COMPRESS -> R.plurals.compressing_items
        }

        fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = context.getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }

        /** Starts the service for the job that is running now. Safe to call more than once. */
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, TransferService::class.java))
            } catch (_: RuntimeException) {
                // Android may refuse while the app is in the background; the job runs anyway.
            }
        }
    }
}
