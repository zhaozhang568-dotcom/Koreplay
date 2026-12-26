package com.github.tvbox.osc.mobile.data.keepalive

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.github.tvbox.osc.mobile.MainActivity

/**
 * 防杀进程保活：播放 / 音乐 / 下载进行时拉起前台服务（低优先级通知 + 部分唤醒锁），
 * 全部结束自动停。OPPO 等国产 ROM 仍可能强杀，需配合设置页的忽略电池优化与
 * 后台设置引导（允许完全后台行为 / 自启动 / 最近任务锁定）。
 */
object KeepAlive {
    enum class Reason(val label: String) {
        VIDEO("视频播放中"),
        MUSIC("音乐播放中"),
        DOWNLOAD("下载中"),
    }

    private val active = mutableSetOf<Reason>()

    @Synchronized
    fun acquire(context: Context, reason: Reason) {
        active.add(reason)
        val ctx = context.applicationContext
        val label = active.joinToString(" · ") { it.label }
        val type = if (active == setOf(Reason.DOWNLOAD)) "dataSync" else "mediaPlayback"
        runCatching {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, KeepAliveService::class.java)
                    .putExtra(KeepAliveService.EXTRA_LABEL, label)
                    .putExtra(KeepAliveService.EXTRA_TYPE, type),
            )
        }
    }

    @Synchronized
    fun release(context: Context, reason: Reason) {
        active.remove(reason)
        val ctx = context.applicationContext
        if (active.isEmpty()) {
            runCatching { ctx.stopService(Intent(ctx, KeepAliveService::class.java)) }
        } else {
            acquire(ctx, active.first())
        }
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    /** 跳系统「忽略电池优化」授权弹窗；不支持时退到优化列表/应用详情。 */
    fun requestIgnoreBatteryOptimizations(context: Context) {
        if (isIgnoringBatteryOptimizations(context)) return
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(direct) }.isSuccess) return
        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(list) }.isSuccess) return
        openAppDetails(context)
    }

    /**
     * 跳 OPPO/ColorOS 后台管理（自启动/后台运行）：依次尝试已知入口，
     * 都打不开退到应用详情页，用户在「耗电管理/自启动」里开允许完全后台行为。
     */
    fun openOppoBackgroundSettings(context: Context) {
        val candidates = listOf(
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            ),
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.startupapp.StartupAppListActivity",
            ),
            ComponentName(
                "com.oppo.safe",
                "com.oppo.safe.permission.startup.StartupAppListActivity",
            ),
            ComponentName(
                "com.coloros.safecenter",
                "com.coloros.safecenter.permission.PermissionManagerActivity",
            ),
            ComponentName(
                "com.coloros.oppoguardelf",
                "com.coloros.powermanager.fuelgaue.PowerConsumptionActivity",
            ),
        )
        for (component in candidates) {
            val intent = Intent().setComponent(component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
        openAppDetails(context)
    }

    private fun openAppDetails(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

class KeepAliveService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "影视车保活", NotificationManager.IMPORTANCE_MIN)
                .apply { setShowBadge(false) },
        )
        wakeLock = (getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Yingshiche:KeepAlive")
            ?.apply { setReferenceCounted(false) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val label = intent?.getStringExtra(EXTRA_LABEL) ?: "运行中"
        val type = intent?.getStringExtra(EXTRA_TYPE) ?: "mediaPlayback"
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("影视车")
            .setContentText(label)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val fgsType = if (type == "dataSync") {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                }
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.onFailure { stopSelf(); return START_NOT_STICKY }
        runCatching { if (wakeLock?.isHeld != true) wakeLock?.acquire() }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_LABEL = "keepalive.label"
        const val EXTRA_TYPE = "keepalive.type"
        private const val CHANNEL_ID = "yingshiche_keepalive"
        private const val NOTIFICATION_ID = 19072
    }
}
