package com.github.tvbox.osc.mobile.ui.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import com.github.tvbox.osc.mobile.MainActivity
import com.github.tvbox.osc.mobile.ui.live.LivePlayer

internal class BackgroundServiceStateMachine {
    enum class StartDecision {
        START_FOREGROUND_SERVICE,
        REFRESH_RUNNING,
        WAIT_FOR_PENDING_START,
    }

    enum class DisableDecision {
        IGNORE,
        DEFER_UNTIL_STARTED,
        STOP_RUNNING,
    }

    var pendingForegroundStart: Boolean = false
        private set
    var inForeground: Boolean = false
        private set
    var hasServiceInstance: Boolean = false
        private set
    var hasActiveTarget: Boolean = false
        private set

    fun onEnable(): StartDecision {
        hasActiveTarget = true
        return when {
            pendingForegroundStart -> StartDecision.WAIT_FOR_PENDING_START
            hasServiceInstance && inForeground -> StartDecision.REFRESH_RUNNING
            else -> {
                pendingForegroundStart = true
                StartDecision.START_FOREGROUND_SERVICE
            }
        }
    }

    fun onStartForegroundServiceFailed() {
        pendingForegroundStart = false
        hasActiveTarget = false
    }

    fun onDisable(): DisableDecision {
        hasActiveTarget = false
        return when {
            pendingForegroundStart -> DisableDecision.DEFER_UNTIL_STARTED
            hasServiceInstance || inForeground -> DisableDecision.STOP_RUNNING
            else -> DisableDecision.IGNORE
        }
    }

    fun onServiceCreated() {
        hasServiceInstance = true
        inForeground = false
    }

    fun needsForegroundPromotion(action: String?, startAction: String, stopAction: String): Boolean =
        pendingForegroundStart ||
            (action == startAction && !inForeground) ||
            (action != stopAction && hasActiveTarget && !inForeground)

    fun onPromotedToForeground() {
        inForeground = true
        pendingForegroundStart = false
    }

    fun onPromoteFailed() {
        inForeground = false
        pendingForegroundStart = false
    }

    fun shouldStopAfterCommand(isStopAction: Boolean): Boolean =
        !pendingForegroundStart && (isStopAction || !hasActiveTarget)

    fun canStopNow(forceStop: Boolean): Boolean {
        if (pendingForegroundStart) return false
        if (!forceStop && hasActiveTarget) return false
        return true
    }

    fun onStoppedFromForeground(): Boolean {
        val wasForeground = inForeground
        inForeground = false
        return wasForeground
    }

    fun onServiceDestroyed() {
        hasServiceInstance = false
        inForeground = false
    }

    fun reset() {
        pendingForegroundStart = false
        inForeground = false
        hasServiceInstance = false
        hasActiveTarget = false
    }
}

internal class BackgroundPlaybackService : Service() {
    private lateinit var mediaSession: MediaSessionCompat
    private var wakeLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val refresh = Runnable { refreshNotification() }

    override fun onCreate() {
        super.onCreate()
        synchronized(stateLock) {
            service = this
            lifecycle.onServiceCreated()
        }
        createNotificationChannel()
        // 后台听视频此前没有唤醒锁：熄屏后 CPU 睡下、进程更容易被回收。
        // 播放中持锁（刷新循环续期），暂停/销毁释放。
        wakeLock = (getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Yingshiche:BackgroundPlayback")
            ?.apply { setReferenceCounted(false) }
        mediaSession = MediaSessionCompat(this, "KoreplayPlayback").apply {
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS,
            )
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = updatePlayback { activePlayer()?.play() }
                override fun onPause() = updatePlayback { activePlayer()?.pause() }
                override fun onSkipToNext() = updatePlayback { nextEpisode?.invoke() }
                override fun onSkipToPrevious() = updatePlayback { previousEpisode?.invoke() }
                override fun onSeekTo(pos: Long) = updatePlayback { activePlayer()?.seekTo(pos) }
                override fun onStop() = stopPlayback()
            })
            setSessionActivity(openAppIntent())
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val needsForeground = synchronized(stateLock) {
            lifecycle.needsForegroundPromotion(action, ACTION_START, ACTION_STOP)
        }
        if (needsForeground) {
            promoteToForeground()
        }
        when (action) {
            ACTION_TOGGLE -> activePlayer()?.togglePlay()
            ACTION_NEXT -> nextEpisode?.invoke()
            ACTION_PREVIOUS -> previousEpisode?.invoke()
            ACTION_STOP -> stopPlayback()
        }
        val shouldStop = synchronized(stateLock) {
            lifecycle.shouldStopAfterCommand(isStopAction = action == ACTION_STOP)
        }
        if (shouldStop) {
            stopServiceNow(startId = startId, forceStop = action == ACTION_STOP)
            return START_NOT_STICKY
        }
        refreshNotification()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 划掉最近任务：正在后台播放就重申前台不跟着死，没在播才停。 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (activePlayer()?.playing == true) {
            promoteToForeground()
            refreshNotification()
        } else {
            stopIfIdle()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        if (::mediaSession.isInitialized) {
            mediaSession.isActive = false
            mediaSession.release()
        }
        synchronized(stateLock) {
            if (service === this) {
                service = null
                lifecycle.onServiceDestroyed()
            }
        }
        super.onDestroy()
    }

    private fun promoteToForeground() {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            synchronized(stateLock) {
                lifecycle.onPromotedToForeground()
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Failed to promote background playback service to foreground", e)
            synchronized(stateLock) {
                lifecycle.onPromoteFailed()
            }
        }
    }

    private fun stopServiceNow(startId: Int? = null, forceStop: Boolean = false) {
        val wasForeground = synchronized(stateLock) {
            if (!lifecycle.canStopNow(forceStop = forceStop)) return
            lifecycle.onStoppedFromForeground()
        }
        mainHandler.removeCallbacks(refresh)
        if (wasForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        if (startId != null) {
            stopSelf(startId)
        } else {
            stopSelf()
        }
    }

    internal fun stopIfIdle() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            stopServiceNow(startId = null, forceStop = false)
        } else {
            mainHandler.post { stopServiceNow(startId = null, forceStop = false) }
        }
    }

    internal fun refreshFromOwner() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            refreshNotification()
        } else {
            mainHandler.post(refresh)
        }
    }

    private fun refreshNotification() {
        mainHandler.removeCallbacks(refresh)
        if (!::mediaSession.isInitialized) return
        val inFg = synchronized(stateLock) { lifecycle.inForeground }
        if (!inFg) return
        val player = activePlayer() ?: return
        if (player.playing) {
            runCatching { wakeLock?.acquire(15 * 60_000L) }
        } else {
            runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        }
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            (if (player.duration > 0) PlaybackStateCompat.ACTION_SEEK_TO else 0L) or
            PlaybackStateCompat.ACTION_STOP or
            (if (previousEpisode != null) PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS else 0L) or
            (if (nextEpisode != null) PlaybackStateCompat.ACTION_SKIP_TO_NEXT else 0L)
        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, player.title)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, player.duration)
                .build(),
        )
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(
                    if (player.playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    player.position,
                    if (player.playing) 1f else 0f,
                )
                .build(),
        )
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        // Activity 停止后 Compose 不再重组；系统媒体状态由服务自己同步。
        mainHandler.postDelayed(refresh, 1_000L)
    }

    private fun updatePlayback(action: () -> Unit) {
        action()
        refreshNotification()
    }

    private fun stopPlayback() {
        activePlayer()?.let {
            it.pause()
            it.disableBackground()
        }
        stopIfIdle()
    }

    private fun buildNotification(): Notification {
        val player = activePlayer()
        val playing = player?.playing == true
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(player?.title?.substringBefore(" · ").orEmpty().ifBlank { "正在播放" })
            .setContentText(player?.title?.substringAfter(" · ", "").orEmpty().ifBlank { "正在后台播放" })
            .setContentIntent(openAppIntent())
            .setDeleteIntent(actionIntent(ACTION_STOP, 4))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(playing)
            .addAction(android.R.drawable.ic_media_previous, if (player?.live == true) "上一台" else "上一集", actionIntent(ACTION_PREVIOUS, 1))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "暂停" else "播放",
                actionIntent(ACTION_TOGGLE, 2),
            )
            .addAction(android.R.drawable.ic_media_next, if (player?.live == true) "下一台" else "下一集", actionIntent(ACTION_NEXT, 3))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun actionIntent(action: String, requestCode: Int): PendingIntent = PendingIntent.getService(
        this,
        requestCode,
        Intent(this, BackgroundPlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, "媒体播放", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        private class Target(
            val owner: Any,
            val currentTitle: () -> String,
            val isPlaying: () -> Boolean,
            val currentDuration: () -> Long,
            val currentPosition: () -> Long,
            val play: () -> Unit,
            val pause: () -> Unit,
            val seekTo: (Long) -> Unit,
            val disableBackground: () -> Unit,
            val live: Boolean = false,
        ) {
            val title get() = currentTitle()
            val playing get() = isPlaying()
            val duration get() = currentDuration()
            val position get() = currentPosition()
            fun togglePlay() { if (playing) pause() else play() }
        }

        private const val TAG = "BackgroundPlaybackSvc"
        private const val CHANNEL_ID = "background_playback"
        private const val NOTIFICATION_ID = 2101
        private const val ACTION_START = "com.koreplay.mobile.playback.START"
        private const val ACTION_TOGGLE = "com.koreplay.mobile.playback.TOGGLE"
        private const val ACTION_NEXT = "com.koreplay.mobile.playback.NEXT"
        private const val ACTION_PREVIOUS = "com.koreplay.mobile.playback.PREVIOUS"
        private const val ACTION_STOP = "com.koreplay.mobile.playback.STOP"

        private val stateLock = Any()
        private val lifecycle = BackgroundServiceStateMachine()
        @Volatile private var service: BackgroundPlaybackService? = null
        @Volatile private var player: PlayerSession? = null
        @Volatile private var target: Target? = null
        @Volatile private var previousEpisode: (() -> Unit)? = null
        @Volatile private var nextEpisode: (() -> Unit)? = null

        fun enable(context: Context, session: PlayerSession, previous: () -> Unit, next: () -> Unit) {
            val nextTarget = Target(
                owner = session,
                currentTitle = { session.title },
                isPlaying = { session.playing },
                currentDuration = { session.duration },
                currentPosition = { session.position },
                play = session::play,
                pause = session::pause,
                seekTo = session::seekTo,
                disableBackground = { session.updateBackgroundPlayback(false) },
            )
            start(context, playerSession = session, nextTarget = nextTarget, previous = previous, next = next)
        }

        fun enable(context: Context, session: LivePlayer, title: () -> String, previous: () -> Unit, next: () -> Unit) {
            val appContext = context.applicationContext
            val nextTarget = Target(
                owner = session,
                currentTitle = title,
                isPlaying = { session.playing },
                currentDuration = { session.duration },
                currentPosition = { session.position },
                play = session::resume,
                pause = session::pause,
                seekTo = session::seekTo,
                disableBackground = {
                    PlaybackPrefs.backgroundPlay = false
                    disable(appContext, session)
                },
                live = true,
            )
            start(context, playerSession = null, nextTarget = nextTarget, previous = previous, next = next)
        }

        private fun start(
            context: Context,
            playerSession: PlayerSession?,
            nextTarget: Target,
            previous: () -> Unit,
            next: () -> Unit,
        ) {
            val appContext = context.applicationContext
            val running: BackgroundPlaybackService?
            val decision: BackgroundServiceStateMachine.StartDecision
            synchronized(stateLock) {
                player = playerSession
                target = nextTarget
                previousEpisode = previous
                nextEpisode = next
                decision = lifecycle.onEnable()
                running = service
            }
            when (decision) {
                BackgroundServiceStateMachine.StartDecision.REFRESH_RUNNING -> {
                    running?.refreshFromOwner()
                }
                BackgroundServiceStateMachine.StartDecision.WAIT_FOR_PENDING_START -> Unit
                BackgroundServiceStateMachine.StartDecision.START_FOREGROUND_SERVICE -> {
                    try {
                        ContextCompat.startForegroundService(
                            appContext,
                            Intent(appContext, BackgroundPlaybackService::class.java).setAction(ACTION_START),
                        )
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "Failed to start background playback foreground service", e)
                        synchronized(stateLock) {
                            if (target === nextTarget) {
                                player = null
                                target = null
                                previousEpisode = null
                                nextEpisode = null
                            }
                            lifecycle.onStartForegroundServiceFailed()
                        }
                    }
                }
            }
        }

        /** 短剧等没有 PlayerSession 的播放器共用同一后台服务与开关。 */
        fun enable(
            context: Context,
            owner: Any,
            title: () -> String,
            isPlaying: () -> Boolean,
            duration: () -> Long,
            position: () -> Long,
            play: () -> Unit,
            pause: () -> Unit,
            seekTo: (Long) -> Unit,
            previous: () -> Unit,
            next: () -> Unit,
        ) {
            val appContext = context.applicationContext
            val nextTarget = Target(
                owner = owner,
                currentTitle = title,
                isPlaying = isPlaying,
                currentDuration = duration,
                currentPosition = position,
                play = play,
                pause = pause,
                seekTo = seekTo,
                disableBackground = {
                    PlaybackPrefs.backgroundPlay = false
                    disable(appContext, owner)
                },
            )
            start(context, playerSession = null, nextTarget = nextTarget, previous = previous, next = next)
        }

        fun disable(context: Context, owner: Any) {
            disableOwner(context, owner)
        }

        fun disable(context: Context, session: PlayerSession) {
            disableOwner(context, session)
        }

        fun disable(context: Context, session: LivePlayer) {
            disableOwner(context, session)
        }

        private fun disableOwner(context: Context, owner: Any) {
            val running: BackgroundPlaybackService?
            val decision: BackgroundServiceStateMachine.DisableDecision
            synchronized(stateLock) {
                if (target?.owner !== owner) return
                player = null
                target = null
                previousEpisode = null
                nextEpisode = null
                decision = lifecycle.onDisable()
                running = service
            }
            if (decision == BackgroundServiceStateMachine.DisableDecision.STOP_RUNNING) {
                running?.stopIfIdle()
                    ?: context.applicationContext.stopService(
                        Intent(context.applicationContext, BackgroundPlaybackService::class.java),
                    )
            }
        }

        private fun activePlayer(): Target? = target
    }
}
