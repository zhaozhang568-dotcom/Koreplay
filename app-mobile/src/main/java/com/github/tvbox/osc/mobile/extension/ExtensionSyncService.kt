package com.github.tvbox.osc.mobile.extension

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import com.github.tvbox.osc.mobile.MainActivity
import kotlinx.coroutines.*

/** Manifest components must exist even on hosts with no optional plugins installed. */
class ExtensionSyncService : Service() {
    interface Task {
        suspend fun run(report: (String, String, Float?) -> Unit)
        fun stopped(reason: String)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lastStart = 0
    private var worker: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        val task = pending
        if (task == null) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (worker?.isActive == true) return START_NOT_STICKY
        val manager = getSystemService(NotificationManager::class.java)!!
        try {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "后台传输", NotificationManager.IMPORTANCE_LOW))
            startForeground(ID, notification("后台传输", "准备中", null))
        } catch (_: Exception) {
            pending = null
            task.stopped("无法启动前台服务，请检查后台运行权限")
            stopSelf(startId)
            return START_NOT_STICKY
        }
        worker = scope.launch {
            try {
                task.run { title, subtitle, progress ->
                    runCatching { manager.notify(ID, notification(title, subtitle, progress)) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                task.stopped("传输中断，请重试")
            } finally {
                if (pending === task) pending = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(lastStart)
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        pending?.stopped("已达系统后台传输时限，请回到应用后继续")
        scope.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        if (worker?.isActive == true) pending?.stopped("后台服务已停止，请重试")
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(title: String, subtitle: String, fraction: Float?): Notification =
        Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title).setContentText(subtitle).setOnlyAlertOnce(true).setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setProgress(100, ((fraction ?: 0f) * 100).toInt(), fraction == null).build()

    companion object {
        private const val CHANNEL = "extension_sync"
        private const val ID = 7105
        private var pending: Task? = null

        /** Main thread only. Multiple enqueues join the running drain. */
        fun start(context: Context, task: Task) {
            if (pending === task) return
            check(pending == null)
            pending = task
            try {
                checkNotNull(context.startForegroundService(Intent(context, ExtensionSyncService::class.java)))
            } catch (error: Exception) {
                pending = null
                throw error
            }
        }
    }
}
