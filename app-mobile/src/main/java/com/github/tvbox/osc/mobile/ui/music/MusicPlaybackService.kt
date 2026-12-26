package com.github.tvbox.osc.mobile.ui.music

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.github.tvbox.osc.mobile.MainActivity

/**
 * 音乐后台播放前台服务 + 系统媒体控制（MediaSession）：切后台/熄屏继续播，
 * 系统媒体通知/锁屏/耳机媒体键可播放暂停/上下首/拖进度/停止。
 * 活跃的 MediaSession + mediaPlayback 前台服务是系统认的「正在播放媒体」，
 * 配合 KeepAlive 保活，进程优先级最高一档，各品牌后台管理不易杀。
 * 播放本体仍是 Player（ExoPlayer），本服务只保活+出媒体通知+接媒体键。
 */
internal class MusicPlaybackService : Service() {
    private lateinit var mediaSession: MediaSessionCompat
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "音乐播放", NotificationManager.IMPORTANCE_LOW)
        )
        wakeLock = (getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Yingshiche:MusicPlayback")
            ?.apply { setReferenceCounted(false) }
        mediaSession = MediaSessionCompat(this, "YingshicheMusic").apply {
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { if (!Player.playing) onToggle?.invoke() }
                override fun onPause() { if (Player.playing) onToggle?.invoke() }
                override fun onSkipToNext() { onNext?.invoke() }
                override fun onSkipToPrevious() { onPrevious?.invoke() }
                override fun onSeekTo(pos: Long) { Player.seekTo(pos.toInt()) }
                override fun onStop() { onStopMusic?.invoke() }
            })
            setSessionActivity(openAppIntent())
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> onToggle?.invoke()
            ACTION_NEXT -> onNext?.invoke()
            ACTION_PREVIOUS -> onPrevious?.invoke()
            ACTION_STOP -> {
                onStopMusic?.invoke()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        promote()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 最近任务划掉不杀音乐：正在播/准备中就继续前台保活，暂停才允许停。 */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (Player.playing || Player.preparing) {
            promote()
        } else {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching {
            mediaSession.isActive = false
            mediaSession.release()
        }
        super.onDestroy()
    }

    private fun promote() {
        val song = Player.current
        val playing = Player.playing || Player.preparing
        Player.refreshPosition()
        val durationMs = Player.durationMs.takeIf { it > 0 }
            ?: ((song?.intervalSec ?: 0) * 1000)
        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, song?.name ?: "音乐")
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, song?.singer ?: "")
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, song?.albumName ?: "")
                .apply {
                    song?.img?.takeIf { it.isNotBlank() }?.let {
                        putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, it)
                        putString(MediaMetadataCompat.METADATA_KEY_ART_URI, it)
                    }
                }
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs.toLong())
                .build()
        )
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(
                    when {
                        Player.preparing -> PlaybackStateCompat.STATE_BUFFERING
                        playing -> PlaybackStateCompat.STATE_PLAYING
                        else -> PlaybackStateCompat.STATE_PAUSED
                    },
                    Player.positionMs.toLong(),
                    if (playing) 1f else 0f,
                    SystemClock.elapsedRealtime(),
                )
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_STOP
                )
                .build()
        )
        if (!mediaSession.isActive) mediaSession.isActive = true
        runCatching { if (playing && wakeLock?.isHeld != true) wakeLock?.acquire() }
        runCatching { if (!playing && wakeLock?.isHeld == true) wakeLock?.release() }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(song?.name ?: "音乐")
            .setContentText(song?.singer ?: "后台播放中")
            .setContentIntent(openAppIntent())
            .setDeleteIntent(actionIntent(ACTION_STOP, 4))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(playing)
            .addAction(android.R.drawable.ic_media_previous, "上一首", actionIntent(ACTION_PREVIOUS, 1))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "暂停" else "播放", actionIntent(ACTION_TOGGLE, 2),
            )
            .addAction(android.R.drawable.ic_media_next, "下一首", actionIntent(ACTION_NEXT, 3))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "停止", actionIntent(ACTION_STOP, 4))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun actionIntent(action: String, code: Int): PendingIntent = PendingIntent.getService(
        this, code,
        Intent(this, MusicPlaybackService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val CHANNEL_ID = "music_playback"
        private const val NOTIFICATION_ID = 19071
        private const val ACTION_TOGGLE = "music.toggle"
        private const val ACTION_NEXT = "music.next"
        private const val ACTION_PREVIOUS = "music.previous"
        private const val ACTION_STOP = "music.stop"

        private var instance: MusicPlaybackService? = null
        var onToggle: (() -> Unit)? = null
        var onNext: (() -> Unit)? = null
        var onPrevious: (() -> Unit)? = null
        var onStopMusic: (() -> Unit)? = null

        /** 当前音乐 MediaSession token（保活通知挂同一 session，系统只认一个媒体控制）。 */
        fun sessionToken(): MediaSessionCompat.Token? =
            instance?.let { runCatching { it.mediaSession.sessionToken }.getOrNull() }

        /** 开始/刷新后台播放通知（前台时调用，满足 FGS 启动限制）。 */
        fun startOrRefresh(context: Context) {
            val running = instance
            if (running != null) {
                running.promote()
                return
            }
            runCatching {
                ContextCompat.startForegroundService(
                    context.applicationContext,
                    Intent(context.applicationContext, MusicPlaybackService::class.java),
                )
            }
        }

        /** 保活 acquire 时刷新已在跑的 session 状态；没在跑不强行启动（尊重后台播放开关）。 */
        fun refreshIfRunning() {
            instance?.promote()
        }

        fun stop(context: Context) {
            instance?.let {
                runCatching { ServiceCompat.stopForeground(it, ServiceCompat.STOP_FOREGROUND_REMOVE) }
                it.stopSelf()
            }
            runCatching {
                context.applicationContext.stopService(
                    Intent(context.applicationContext, MusicPlaybackService::class.java)
                )
            }
        }
    }
}
