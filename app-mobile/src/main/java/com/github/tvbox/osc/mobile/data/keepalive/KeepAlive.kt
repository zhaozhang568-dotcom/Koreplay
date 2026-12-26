package com.github.tvbox.osc.mobile.data.keepalive

import android.app.Activity
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.github.tvbox.osc.mobile.MainActivity
import com.github.tvbox.osc.mobile.ui.music.MusicPlaybackService

/**
 * 防杀进程保活：播放 / 音乐 / 下载进行时拉起前台服务（低重要级可见通知 + 唤醒锁 + WiFi 锁；
 * 音乐时保活通知挂 MusicPlaybackService 的 MediaSession，系统媒体控制只认一个 session），
 * 服务心跳周期性重申前台状态，划掉最近任务也重拉。暂停/出错/播完不立刻释放：
 * 视频与音乐留 10 分钟宽限（切后台被系统暂停、切歌切集、自动换源间隙都不误放，
 * 宽限期通知改「已暂停 · 保活中」且放开唤醒/WiFi 锁省电），明确停止/退出才立即释放。
 * 另监听本应用的音频输出（AudioManager 播放配置）：只要有声音在出就保活，停声后延迟释放。
 * 音频焦点：视频（AudioFocusHelper 现代 AudioFocusRequest）与音乐（ExoPlayer
 * handleAudioFocus）各自持有；只有音频输出、没有视频/音乐原因时（听书等其它
 * 出声路径）由这里补持 AUDIOFOCUS_GAIN，避免同应用双重请求把播放器焦点顶掉。
 * 厂商白名单无法自加：保活通知带「后台放行」按钮一键跳品牌后台管理/电池优化。
 * 服务已在跑时只刷新通知，不再反复 startForegroundService（后台重复启动会被系统限制/记账）。
 * 各品牌 ROM 的后台管理仍可能强杀，
 * 需配合设置页的通用引导：开通知权限（前台通知挂得住）、忽略电池优化、
 * 并在手机自带的后台/自启动管理里放行影视车、锁定最近任务。
 */
object KeepAlive {
    enum class Reason(val label: String, val pausedLabel: String) {
        VIDEO("视频播放中", "视频已暂停 · 保活中"),
        MUSIC("音乐播放中", "音乐已暂停 · 保活中"),
        AUDIO("音频输出中", "音频已暂停 · 保活中"),
        DOWNLOAD("下载中", "下载中"),
    }

    private val active = mutableSetOf<Reason>()

    // 待释放宽限：暂停/出错/播完先挂起，宽限内恢复播放自动取消；到期才真正释放。
    private val pendingReleases = mutableMapOf<Reason, Runnable>()

    // 上次发给服务的通知状态：没变化就不重复启动/刷新前台服务。
    private var lastState: State? = null

    /** 保活服务要展示/执行的状态：通知文案、FGS 类型、是否挂音乐 session、是否持锁。 */
    data class State(
        val label: String,
        val type: String,
        val music: Boolean,
        val holdLocks: Boolean,
    )

    @Synchronized
    fun currentState(): State? {
        if (active.isEmpty()) return null
        val label = active.joinToString(" · ") { reason ->
            if (reason in pendingReleases) reason.pausedLabel else reason.label
        }
        val type = if (active == setOf(Reason.DOWNLOAD)) "dataSync" else "mediaPlayback"
        val holdLocks = active.any { it !in pendingReleases }
        return State(label, type, Reason.MUSIC in active, holdLocks)
    }

    /** 服务被系统销毁（进程还在）时清掉已发状态，下次 acquire 重新启动服务。 */
    @Synchronized
    fun onServiceDestroyed() {
        lastState = null
    }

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
            acquire(context, Reason.AUDIO)
        } else {
            // 停声后走 release 的宽限（8 秒）：切歌/切集/缓冲的短暂无声不误放保活
            release(context, Reason.AUDIO)
        }
    }

    /** AudioPlaybackConfiguration.PLAYER_STATE_STARTED（隐藏常量，反射比较用）。 */
    private const val PLAYER_STATE_STARTED = 2

    // ---- 音频焦点补持：仅 AUDIO 原因时 ----
    private var focusRequest: AudioFocusRequest? = null
    private var focusHeld = false

    /**
     * 同步音频焦点持有状态。视频/音乐播放器自己持有焦点时这里绝不重复请求
     * （同应用第二个请求会把播放器的焦点顶成 LOSS、直接暂停）；
     * 只有「有声音在出」但没有视频/音乐原因时才补持，停声/宽限即放弃。
     */
    @Synchronized
    private fun syncAudioFocus(context: Context) {
        val shouldHold = Reason.AUDIO in active && Reason.AUDIO !in pendingReleases &&
            Reason.VIDEO !in active && Reason.MUSIC !in active
        if (shouldHold == focusHeld) return
        val am = context.applicationContext
            .getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        if (shouldHold) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAcceptsDelayedFocusGain(true)
                .setWillPauseWhenDucked(false)
                .setOnAudioFocusChangeListener({ /* 延迟获得/丢失不动作，出声监听管保活 */ }, mainHandler)
                .build()
            focusRequest = request
            focusHeld = runCatching { am.requestAudioFocus(request) }
                .getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED) !=
                AudioManager.AUDIOFOCUS_REQUEST_FAILED
            if (!focusHeld) focusRequest = null
        } else {
            focusRequest?.let { runCatching { am.abandonAudioFocusRequest(it) } }
            focusRequest = null
            focusHeld = false
        }
    }

    @Synchronized
    fun acquire(context: Context, reason: Reason) {
        // 宽限期内恢复播放：取消待释放
        pendingReleases.remove(reason)?.let { mainHandler.removeCallbacks(it) }
        active.add(reason)
        // 首次播放请求通知权限（下载不弹，避免没播放先被打扰）
        if (reason != Reason.DOWNLOAD) maybeRequestNotificationPermission(context)
        val ctx = context.applicationContext
        // 兜底：任何一次保活都顺带确保音频监听已注册（启动时已注册则直接返回）
        if (reason != Reason.AUDIO) startAudioWatch(ctx)
        // 音乐保活对接系统媒体控制：已在跑的音乐 MediaSession 刷新一遍状态，
        // 保活通知再挂同一 token，系统媒体面板/锁屏控制不断档、不出两个 session 打架。
        if (Reason.MUSIC in active) {
            runCatching { MusicPlaybackService.refreshIfRunning() }
        }
        syncAudioFocus(ctx)
        refreshService(ctx)
    }

    /**
     * 释放一个保活原因。默认走宽限（视频/音乐 10 分钟、音频 8 秒、下载立即）：
     * 切后台被系统暂停、缓冲/换源/切集间隙都不立刻放掉前台服务，进程不被杀、
     * 回前台能接着播；宽限内 acquire 同一原因自动取消。明确停止/退出传 immediate=true。
     */
    @Synchronized
    fun release(context: Context, reason: Reason, immediate: Boolean = false) {
        if (reason !in active) return
        val ctx = context.applicationContext
        if (!immediate && reason !in pendingReleases) {
            val graceMs = when (reason) {
                Reason.VIDEO, Reason.MUSIC -> PAUSED_GRACE_MS
                Reason.AUDIO -> AUDIO_GRACE_MS
                Reason.DOWNLOAD -> 0L
            }
            if (graceMs > 0) {
                val task = Runnable {
                    synchronized(this@KeepAlive) {
                        pendingReleases.remove(reason)
                        removeReason(ctx, reason)
                    }
                }
                pendingReleases[reason] = task
                mainHandler.postDelayed(task, graceMs)
                syncAudioFocus(ctx)
                // 通知改「已暂停 · 保活中」并放开唤醒/WiFi 锁
                refreshService(ctx)
                return
            }
            // 下载无宽限：立即释放
            removeReason(ctx, reason)
            return
        }
        if (immediate) {
            pendingReleases.remove(reason)?.let { mainHandler.removeCallbacks(it) }
            removeReason(ctx, reason)
        }
        // 非 immediate 且已在宽限中：保持原到期时间，不重复刷新
    }

    private const val PAUSED_GRACE_MS = 10 * 60_000L
    private const val AUDIO_GRACE_MS = 8_000L

    @Synchronized
    private fun removeReason(context: Context, reason: Reason) {
        active.remove(reason)
        syncAudioFocus(context)
        if (active.isEmpty()) {
            lastState = null
            if (!KeepAliveService.stopIfRunning()) {
                runCatching {
                    context.stopService(Intent(context, KeepAliveService::class.java))
                }
            }
        } else {
            refreshService(context)
        }
    }

    /**
     * 把当前状态同步给保活服务：状态没变且服务在跑就什么都不做；
     * 服务在跑只刷新通知（不反复 startForegroundService，后台重复启动
     * 会被 Android 12+ 限制拦截、也容易被各品牌后台管理记账强杀）；
     * 服务没跑才真正启动，启动失败清掉已发状态等下次 acquire 重试。
     */
    @Synchronized
    private fun refreshService(context: Context) {
        val state = currentState() ?: return
        if (state == lastState && KeepAliveService.isRunning()) return
        lastState = state
        if (KeepAliveService.refreshIfRunning()) return
        val started = runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, KeepAliveService::class.java),
            )
        }.onFailure {
            Log.w("KeepAlive", "startForegroundService failed", it)
        }.isSuccess
        if (!started) lastState = null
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
    private var wifiLock: WifiManager.WifiLock? = null
    private val handler = Handler(Looper.getMainLooper())

    // 心跳：周期性重申前台状态与锁。个别 ROM 会把久未刷新的前台服务降级/杀掉，
    // 重申 startForeground 能把优先级顶回去；状态已空（宽限到期等）则自己停。
    private val heartbeat = object : Runnable {
        override fun run() {
            if (KeepAlive.currentState() == null) {
                stopSelf()
                return
            }
            promote()
            handler.postDelayed(this, HEARTBEAT_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        KeepAlive.startAudioWatch(this)
        val nm = getSystemService(NotificationManager::class.java)
        // 旧渠道是 IMPORTANCE_MIN（通知被压到最底、部分 ROM 当无通知前台服务杀），
        // 渠道重要级建好后改不了，必须换新渠道并删旧的。
        nm?.deleteNotificationChannel(OLD_CHANNEL_ID)
        nm?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "影视车保活", NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) },
        )
        wakeLock = (getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Yingshiche:KeepAlive")
            ?.apply { setReferenceCounted(false) }
        wifiLock = (applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
            ?.createWifiLock(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL
                },
                "Yingshiche:KeepAlive",
            )
            ?.apply { setReferenceCounted(false) }
        handler.postDelayed(heartbeat, HEARTBEAT_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_BACKGROUND) {
            // 先电池优化授权（没授权时），已授权则跳品牌后台/自启动管理放行
            if (!KeepAlive.isIgnoringBatteryOptimizations(this)) {
                KeepAlive.requestIgnoreBatteryOptimizations(this)
            } else {
                KeepAlive.openBackgroundSettings(this)
            }
        }
        promote()
        return START_STICKY
    }

    /** 划掉最近任务：只要还有保活原因就重申前台并约一次闹钟重拉，不跟着任务一起死。 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (KeepAlive.currentState() != null) {
            promote()
            runCatching {
                val restart = PendingIntent.getService(
                    this, RESTART_REQUEST,
                    Intent(this, KeepAliveService::class.java).setAction(ACTION_RESTART),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                getSystemService(AlarmManager::class.java)?.setAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    System.currentTimeMillis() + RESTART_DELAY_MS,
                    restart,
                )
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        releaseLocks()
        if (instance === this) instance = null
        KeepAlive.onServiceDestroyed()
        super.onDestroy()
    }

    /** 按 KeepAlive 当前状态刷新前台通知与锁；状态已空则停自己。 */
    internal fun promote() {
        val state = KeepAlive.currentState()
        if (state == null) {
            stopSelf()
            return
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // 厂商白名单自加不了：通知带「后台放行」一键跳品牌后台管理，
        // 还没忽略电池优化时先跳电池优化授权（一步到位，见 onStartCommand）。
        val backgroundAction = PendingIntent.getService(
            this, BACKGROUND_REQUEST,
            Intent(this, KeepAliveService::class.java).setAction(ACTION_BACKGROUND),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .addAction(android.R.drawable.ic_menu_manage, "后台放行", backgroundAction)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("影视车")
            .setContentText(state.label)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(
                if (state.type == "mediaPlayback") NotificationCompat.CATEGORY_TRANSPORT
                else NotificationCompat.CATEGORY_SERVICE
            )
        // 音乐时挂音乐 MediaSession：系统把保活通知也认作媒体播放通知，
        // 媒体面板/锁屏的播放暂停切歌走同一 session，不被当普通后台服务杀。
        if (state.music) {
            MusicPlaybackService.sessionToken()?.let { token ->
                builder.setStyle(
                    androidx.media.app.NotificationCompat.MediaStyle()
                        .setMediaSession(token)
                )
            }
        }
        val notification = builder.build()
        // 类型对不上（个别 ROM/版本）时逐级降级重试，不因一次失败就 stopSelf 裸奔；
        // 全失败也留着服务等心跳重试，进程里还有播放本体要保。
        val promoted = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val fgsType = if (state.type == "dataSync") {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                }
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }.recoverCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            } else {
                throw it
            }
        }.recoverCatching {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification)
        }.onFailure {
            Log.w("KeepAlive", "startForeground failed, heartbeat will retry", it)
        }.isSuccess
        if (state.holdLocks) {
            // 唤醒锁带超时、心跳续期：服务异常残留也不会永久耗电
            runCatching { wakeLock?.acquire(LOCK_TIMEOUT_MS) }
            runCatching { if (wifiLock?.isHeld != true) wifiLock?.acquire() }
        } else {
            // 暂停宽限期：通知还在保进程，锁放开省电
            releaseLocks()
        }
        if (!promoted) {
            // 前台没挂上时至少把通知发出去占位，心跳会继续重试 startForeground
            runCatching {
                getSystemService(NotificationManager::class.java)
                    ?.notify(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
    }

    companion object {
        private const val OLD_CHANNEL_ID = "yingshiche_keepalive"
        private const val CHANNEL_ID = "yingshiche_keepalive_v2"
        private const val NOTIFICATION_ID = 19072
        private const val ACTION_RESTART = "keepalive.restart"
        private const val ACTION_BACKGROUND = "keepalive.background"
        private const val BACKGROUND_REQUEST = 19075
        private const val RESTART_REQUEST = 19074
        private const val RESTART_DELAY_MS = 3_000L
        private const val HEARTBEAT_MS = 30_000L
        private const val LOCK_TIMEOUT_MS = 15 * 60_000L

        @Volatile
        private var instance: KeepAliveService? = null

        fun isRunning(): Boolean = instance != null

        /** 服务在跑就直接刷新（主线程执行），返回 false 表示没在跑、需真正启动。 */
        fun refreshIfRunning(): Boolean {
            val running = instance ?: return false
            running.handler.post { running.promote() }
            return true
        }

        fun stopIfRunning(): Boolean {
            val running = instance ?: return false
            running.handler.post { running.stopSelf() }
            return true
        }
    }
}
