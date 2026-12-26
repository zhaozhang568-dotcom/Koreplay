package com.github.tvbox.osc.mobile.data.keepalive

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.github.tvbox.osc.mobile.MainActivity

/**
 * 防杀进程保活：播放 / 音乐 / 下载进行时拉起前台服务（低优先级通知 + 部分唤醒锁），
 * 全部结束自动停。另监听本应用的音频输出（AudioManager 播放配置）：只要有声音在出
 * 就保活，停声后延迟释放（切歌/切集/缓冲间隙不误放）。OPPO 等国产 ROM 仍可能强杀，
 * 需配合设置页的忽略电池优化与后台设置引导（允许完全后台行为 / 自启动 / 最近任务锁定）。
 */
object KeepAlive {
    enum class Reason(val label: String) {
        VIDEO("视频播放中"),
        MUSIC("音乐播放中"),
        AUDIO("音频输出中"),
        DOWNLOAD("下载中"),
    }

    private val active = mutableSetOf<Reason>()

    // ---- 音频输出监听：有声保活、无声释放 ----
    private val mainHandler = Handler(Looper.getMainLooper())
    private var audioWatchStarted = false
    private var pendingAudioRelease: Runnable? = null

    /**
     * 注册音频播放监听（幂等，应用启动时调一次）。只认本应用 UID 且状态为
     * STARTED 的播放配置——别的 App 出声不算，暂停/停止不算；
     * 音频焦点本身不代表在出声，故以实际播放配置为准。
     */
    @Synchronized
    fun startAudioWatch(context: Context) {
        if (audioWatchStarted) return
        val ctx = context.applicationContext
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val callback = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
                onAudioConfigs(ctx, configs)
            }
        }
        val registered = runCatching {
            audioManager.registerAudioPlaybackCallback(callback, mainHandler)
        }.isSuccess
        if (!registered) return
        audioWatchStarted = true
        // 注册时若已经在出声，立即保活，不等下一次变化
        runCatching { onAudioConfigs(ctx, audioManager.activePlaybackConfigurations) }
    }

    private fun onAudioConfigs(context: Context, configs: List<AudioPlaybackConfiguration>) {
        val myUid = Process.myUid()
        // clientUid/playerState 是隐藏 API（公开 SDK 无此成员，run56 编译失败），
        // 改反射读取：getClientUid()/getPlayerState()，PLAYER_STATE_STARTED=2。
        // 反射读不到时退回公开 API isMusicActive 判断是否有声。
        var ownConfigUnreadable = false
        val sounding = configs.any { config ->
            val uid = runCatching {
                config.javaClass.getMethod("getClientUid").invoke(config) as? Int
            }.getOrNull()
            val state = runCatching {
                config.javaClass.getMethod("getPlayerState").invoke(config) as? Int
            }.getOrNull()
            if (uid == myUid && state == null) ownConfigUnreadable = true
            uid == myUid && state == PLAYER_STATE_STARTED
        } || (ownConfigUnreadable && runCatching {
            (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.isMusicActive == true
        }.getOrDefault(false))
        if (sounding) {
            pendingAudioRelease?.let { mainHandler.removeCallbacks(it) }
            pendingAudioRelease = null
            acquire(context, Reason.AUDIO)
        } else if (Reason.AUDIO in active && pendingAudioRelease == null) {
            // 停声后延迟 8 秒再释放：切歌/切集/缓冲的短暂无声不误放保活
            val release = Runnable {
                pendingAudioRelease = null
                release(context, Reason.AUDIO)
            }
            pendingAudioRelease = release
            mainHandler.postDelayed(release, AUDIO_RELEASE_DELAY_MS)
        }
    }

    private const val AUDIO_RELEASE_DELAY_MS = 8_000L

    /** AudioPlaybackConfiguration.PLAYER_STATE_STARTED（隐藏常量，反射比较用）。 */
    private const val PLAYER_STATE_STARTED = 2

    @Synchronized
    fun acquire(context: Context, reason: Reason) {
        active.add(reason)
        val ctx = context.applicationContext
        // 兜底：任何一次保活都顺带确保音频监听已注册（启动时已注册则直接返回）
        if (reason != Reason.AUDIO) startAudioWatch(ctx)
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
        KeepAlive.startAudioWatch(this)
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
