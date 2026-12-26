package com.github.tvbox.osc.mobile.data.keepalive

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import com.github.tvbox.osc.mobile.ui.music.MusicPlaybackService

/**
 * 防杀进程保活：播放 / 音乐 / 下载进行时拉起前台服务（低优先级通知 + 部分唤醒锁；
 * 音乐时保活通知挂 MusicPlaybackService 的 MediaSession，系统媒体控制只认一个 session），
 * 全部结束自动停。另监听本应用的音频输出（AudioManager 播放配置）：只要有声音在出
 * 就保活，停声后延迟释放（切歌/切集/缓冲间隙不误放）。各品牌 ROM 的后台管理仍可能强杀，
 * 需配合设置页的通用引导：开通知权限（前台通知挂得住）、忽略电池优化、
 * 并在手机自带的后台/自启动管理里放行影视车、锁定最近任务。
 */
object KeepAlive {
    enum class Reason(val label: String) {
        VIDEO("视频播放中"),
        MUSIC("音乐播放中"),
        AUDIO("音频输出中"),
        DOWNLOAD("下载中"),
    }

    private val active = mutableSetOf<Reason>()

    // 当前前台 Activity（MobileRoot 绑定）：首次播放时用它弹系统通知权限请求。
    // 保活的调用方拿的都是 applicationContext，弹不了权限框，故单独绑定。
    @Volatile
    private var activityRef: java.lang.ref.WeakReference<Activity>? = null

    fun bindActivity(activity: Activity?) {
        activityRef = activity?.let { java.lang.ref.WeakReference(it) }
    }

    fun unbindActivity(activity: Activity?) {
        if (activityRef?.get() === activity) activityRef = null
    }

    /**
     * 首次播放（视频/音乐/有音频输出）时请求通知权限：Android 13+ 没这个权限
     * 前台保活通知挂不住、更容易被杀。只弹一次（拒绝后不再反复弹，
     * 可去设置-防杀进程里手动开）；Activity 还没绑定时不记已问，等下次播放。
     */
    private fun maybeRequestNotificationPermission(context: Context) {
        if (Build.VERSION.SDK_INT < 33) return
        if (areNotificationsEnabled(context)) return
        val prefs = context.getSharedPreferences("keepalive", Context.MODE_PRIVATE)
        if (prefs.getBoolean("notification_permission_asked", false)) return
        val activity = activityRef?.get() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        prefs.edit().putBoolean("notification_permission_asked", true).apply()
        runCatching {
            activity.requestPermissions(
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                NOTIFICATION_PERMISSION_REQUEST,
            )
        }
    }

    private const val NOTIFICATION_PERMISSION_REQUEST = 19073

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
        // 首次播放请求通知权限（下载不弹，避免没播放先被打扰）
        if (reason != Reason.DOWNLOAD) maybeRequestNotificationPermission(context)
        val ctx = context.applicationContext
        // 兜底：任何一次保活都顺带确保音频监听已注册（启动时已注册则直接返回）
        if (reason != Reason.AUDIO) startAudioWatch(ctx)
        val label = active.joinToString(" · ") { it.label }
        val type = if (active == setOf(Reason.DOWNLOAD)) "dataSync" else "mediaPlayback"
        // 音乐保活对接系统媒体控制：已在跑的音乐 MediaSession 刷新一遍状态，
        // 保活通知再挂同一 token，系统媒体面板/锁屏控制不断档、不出两个 session 打架。
        if (Reason.MUSIC in active) {
            runCatching { MusicPlaybackService.refreshIfRunning() }
        }
        runCatching {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, KeepAliveService::class.java)
                    .putExtra(KeepAliveService.EXTRA_LABEL, label)
                    .putExtra(KeepAliveService.EXTRA_TYPE, type)
                    .putExtra(KeepAliveService.EXTRA_MUSIC, Reason.MUSIC in active),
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

    /** 通知权限是否已开：前台保活靠通知挂住，没开通知更容易被系统杀。 */
    fun areNotificationsEnabled(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        return nm?.areNotificationsEnabled() ?: true
    }

    /** 跳系统「应用通知」设置页开通知权限，打不开退到应用详情。 */
    fun openNotificationSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(intent) }.isSuccess) return
        openAppDetails(context)
    }

    /** 当前手机品牌（给通用引导文案用，不写死某一品牌）。 */
    fun brandLabel(): String {
        val raw = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
        return when {
            "xiaomi" in raw || "redmi" in raw || "poco" in raw -> "小米/红米"
            "huawei" in raw -> "华为"
            "honor" in raw -> "荣耀"
            "oppo" in raw || "oneplus" in raw || "realme" in raw || "oplus" in raw -> "OPPO/一加/真我"
            "vivo" in raw || "iqoo" in raw -> "vivo/iQOO"
            "samsung" in raw -> "三星"
            "meizu" in raw -> "魅族"
            else -> "你的手机"
        }
    }

    /** 按品牌给后台放行步骤（各家叫法不同，意思都是自启动+后台运行+不限制耗电）。 */
    fun backgroundGuideText(): String {
        val raw = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
        return when {
            "xiaomi" in raw || "redmi" in raw || "poco" in raw ->
                "小米/红米：设置-应用设置-授权管理-自启动管理里打开影视车；应用详情-省电策略选「无限制」；最近任务里下拉锁定影视车。"
            "huawei" in raw || "honor" in raw ->
                "华为/荣耀：设置-应用-应用启动管理里找到影视车，关掉「自动管理」，手动打开自启动、关联启动、后台活动；最近任务里锁定影视车。"
            "oppo" in raw || "oneplus" in raw || "realme" in raw || "oplus" in raw ->
                "OPPO/一加/真我：应用详情-耗电管理里开「允许完全后台行为」，自启动管理里打开影视车；最近任务里锁定影视车。"
            "vivo" in raw || "iqoo" in raw ->
                "vivo/iQOO：i管家-应用管理-权限管理-自启动里打开影视车；设置-电池-后台高耗电里允许影视车；最近任务里锁定影视车。"
            "samsung" in raw ->
                "三星：设置-电池和设备维护-电池-后台使用限制里，把影视车加进「从不自动休眠的应用程序」；最近任务里锁定影视车。"
            else ->
                "在手机设置的应用管理里找到影视车：开启自启动/后台运行，电池选「不受限制/无限制」，并在最近任务里锁定影视车。"
        }
    }

    /**
     * 跳手机自带的后台/自启动管理：按品牌依次尝试已知入口（小米/华为/荣耀/
     * OPPO系/vivo/三星/魅族），都打不开退到应用详情页，用户按引导文案手动放行。
     */
    fun openBackgroundSettings(context: Context) {
        val raw = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
        val byBrand = linkedMapOf(
            listOf("xiaomi", "redmi", "poco") to listOf(
                ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
            ),
            listOf("huawei", "honor") to listOf(
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ),
            listOf("oppo", "oneplus", "realme", "oplus") to listOf(
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
                ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
                ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
                ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.PermissionManagerActivity"),
                ComponentName("com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerConsumptionActivity"),
            ),
            listOf("vivo", "iqoo") to listOf(
                ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                ComponentName("com.vivo.abe", "com.vivo.applicationbehaviorengine.ui.ExcessivePowerManagerActivity"),
            ),
            listOf("samsung") to listOf(
                ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
                ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
            ),
            listOf("meizu") to listOf(
                ComponentName("com.meizu.safe", "com.meizu.safe.permission.SmartBGActivity"),
            ),
        )
        // 本品牌入口优先，其余品牌入口兜底（装了对应管家才打得开，打不开自动跳过）
        val ordered = byBrand.entries
            .sortedByDescending { (keys, _) -> keys.any { it in raw } }
            .flatMap { it.value }
        for (component in ordered) {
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
        val isMusic = intent?.getBooleanExtra(EXTRA_MUSIC, false) == true
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("影视车")
            .setContentText(label)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(
                if (type == "mediaPlayback") NotificationCompat.CATEGORY_TRANSPORT
                else NotificationCompat.CATEGORY_SERVICE
            )
        // 音乐时挂音乐 MediaSession：系统把保活通知也认作媒体播放通知，
        // 媒体面板/锁屏的播放暂停切歌走同一 session，不被当普通后台服务杀。
        if (isMusic) {
            MusicPlaybackService.sessionToken()?.let { token ->
                builder.setStyle(
                    androidx.media.app.NotificationCompat.MediaStyle()
                        .setMediaSession(token)
                )
            }
        }
        val notification = builder.build()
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
        const val EXTRA_MUSIC = "keepalive.music"
        private const val CHANNEL_ID = "yingshiche_keepalive"
        private const val NOTIFICATION_ID = 19072
    }
}
