package com.github.tvbox.osc.mobile.ui.player

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk

/**
 * 设置 → 播放设置 的全部开关。渲染方式、内核、比例沿用 core 的 HawkConfig 键（直播/点播共用），
 * 其余是移动端自己的键。播放器每次起播读取，改完下次起播生效。
 */
object PlaybackPrefs {

    private const val KEY_AUTO_PIP = "mobile_auto_pip"
    private const val KEY_PIP_ACTIONS = "mobile_pip_actions"
    private const val KEY_PIP_HIDE_DANMAKU = "mobile_pip_hide_danmaku"
    private const val KEY_BG_PLAY = "mobile_bg_play"
    private const val KEY_CROSS_AREA_MINI = "mobile_cross_area_mini"
    private const val KEY_AUDIO_FOCUS = "mobile_audio_focus"
    private const val KEY_NOISY_PAUSE = "mobile_noisy_pause"
    private const val KEY_AUTO_PLAY = "mobile_auto_play"
    private const val KEY_PLAYER_BG = "mobile_player_bg"
    private const val KEY_AUTO_NEXT = "mobile_auto_next"
    private const val KEY_AUTO_SWITCH_SOURCE = "mobile_auto_switch_source"
    private const val KEY_AUTO_SWITCH_ENGINE = "mobile_auto_switch_engine"
    private const val KEY_BLACK_SCREEN_DETECT = "mobile_black_screen_detect"
    private const val KEY_NEXT_PRELOAD = "mobile_next_preload"
    private const val KEY_NEXT_PRECACHE = "mobile_next_precache"
    private const val KEY_NEXT_PRECACHE_WIFI_ONLY = "mobile_next_precache_wifi_only"
    private const val KEY_NEXT_PRECACHE_LEVEL = "mobile_next_precache_level"
    private const val KEY_NEXT_SEAMLESS = "mobile_next_seamless"
    private const val KEY_RESUME_PROGRESS = "mobile_resume_progress"
    private const val KEY_REMEMBER_SPEED = "mobile_remember_speed"
    private const val KEY_AUTO_FULLSCREEN = "mobile_auto_fullscreen"
    private const val KEY_FULLSCREEN_ORIENTATION = "mobile_fullscreen_orientation"
    private const val KEY_CELLULAR_HINT = "mobile_cellular_hint"
    private const val KEY_DANMAKU_TOAST = "mobile_danmaku_toast"
    private const val KEY_PAN_LINK_CHECK = "mobile_pan_link_check"
    private const val KEY_DOUBLE_TAP = "mobile_double_tap"
    private const val KEY_SEEK_STEP = "mobile_seek_step"
    private const val KEY_LONG_PRESS_SPEED = "mobile_long_press_speed"
    private const val KEY_GESTURE_SEEK = "mobile_gesture_seek"
    private const val KEY_GESTURE_LEVEL = "mobile_gesture_level"
    private const val KEY_CONTROL_STYLE = "mobile_player_style"
    private const val KEY_BADGE_ENABLED = "mobile_badge_enabled"
    private const val KEY_BADGE_IN_PLAYER = "mobile_badge_in_player"
    private const val KEY_BADGE_FOLLOW_CONTROLS = "mobile_badge_follow_controls"
    private const val KEY_BADGE_SHOW_SPEC = "mobile_badge_show_spec"
    private const val KEY_BADGE_SHOW_PLATFORM = "mobile_badge_show_platform"
    private const val KEY_BADGE_PACK = "mobile_badge_pack"
    private const val KEY_BADGE_PACK_ID = "mobile_badge_pack_id"

    const val STYLE_CLASSIC = 0
    const val STYLE_CINEMA = 1

    /** 播放器控件样式：0 经典（默认），1 影院；包一层 Compose 状态，改了正在播放的控件立即换 */
    private val controlStyleState = mutableIntStateOf(Hawk.get(KEY_CONTROL_STYLE, STYLE_CLASSIC))

    var controlStyle: Int
        get() = controlStyleState.intValue
        set(value) {
            controlStyleState.intValue = value
            Hawk.put(KEY_CONTROL_STYLE, value)
        }

    val cinema: Boolean get() = controlStyle == STYLE_CINEMA

    /**
     * 弹层（面板、下拉菜单）走 iOS 版式：影院控件，或主题里选了「现代」界面风格。
     * 只影响弹层，屏幕上的控件布局和图标仍由 [controlStyle] 决定。
     */
    @androidx.compose.runtime.Composable
    fun iosPanels(): Boolean = cinema || com.github.tvbox.osc.mobile.ui.theme.isModernUi()

    /** 0 TextureView，1 SurfaceView（默认） */
    var render: Int
        get() = Hawk.get(HawkConfig.PLAY_RENDER, 1)
        set(value) { Hawk.put(HawkConfig.PLAY_RENDER, value) }

    /** 1 IJK，2 EXO */
    var engine: Int
        get() = Hawk.get(HawkConfig.PLAY_TYPE, 2)
        set(value) { Hawk.put(HawkConfig.PLAY_TYPE, value) }

    var ijkCodec: String
        get() = Hawk.get(HawkConfig.IJK_CODEC, "硬解码")
        set(value) { Hawk.put(HawkConfig.IJK_CODEC, value) }

    /** VideoView.SCREEN_SCALE_* */
    var scale: Int
        get() = Hawk.get(HawkConfig.PLAY_SCALE, 0)
        set(value) { Hawk.put(HawkConfig.PLAY_SCALE, value) }

    var ffmpegAudio: Boolean
        // 默认开：AC3/EAC3/DTS/TrueHD 等音轨系统解码器常没有或假报支持却不出声，
        // FFmpeg 音频软解优先（平台解码仍作回退），与 Yamby 等 Emby 客户端路线一致。
        get() = Hawk.get(HawkConfig.EXO_FFMPEG_AUDIO, true)
        set(value) {
            Hawk.put(HawkConfig.EXO_FFMPEG_AUDIO, value)
            audioDecode = if (value) 2 else 0
        }

    var videoDecode: Int
        get() = Hawk.get(com.github.tvbox.osc.player.ExoPlayer.VIDEO_DECODE_KEY, 0)
        set(value) { Hawk.put(com.github.tvbox.osc.player.ExoPlayer.VIDEO_DECODE_KEY, value.coerceIn(0, 2)) }

    var audioDecode: Int
        get() = Hawk.get(com.github.tvbox.osc.player.ExoPlayer.AUDIO_DECODE_KEY, if (ffmpegAudio) 2 else 0)
        set(value) {
            Hawk.put(com.github.tvbox.osc.player.ExoPlayer.AUDIO_DECODE_KEY, value.coerceIn(0, 2))
            Hawk.put(HawkConfig.EXO_FFMPEG_AUDIO, value == 2)
        }

    var dolbyVisionOutput: Int
        get() = Hawk.get(com.github.tvbox.osc.player.ExoPlayer.DV_OUTPUT_KEY, 0)
        set(value) { Hawk.put(com.github.tvbox.osc.player.ExoPlayer.DV_OUTPUT_KEY, value.coerceIn(0, 2)) }

    /** 0 标准，1 快速起播，2 流畅优先 */
    var bufferMode: Int
        get() = Hawk.get(HawkConfig.EXO_BUFFER_MODE, 0)
        set(value) { Hawk.put(HawkConfig.EXO_BUFFER_MODE, value) }

    var autoPip: Boolean
        get() = Hawk.get(KEY_AUTO_PIP, false)
        set(value) { Hawk.put(KEY_AUTO_PIP, value) }

    var pipActions: Boolean
        get() = Hawk.get(KEY_PIP_ACTIONS, true)
        set(value) { Hawk.put(KEY_PIP_ACTIONS, value) }

    var pipHideDanmaku: Boolean
        get() = Hawk.get(KEY_PIP_HIDE_DANMAKU, true)
        set(value) { Hawk.put(KEY_PIP_HIDE_DANMAKU, value) }

    /** 与播放器「更多设置 → 后台播放」是同一个开关 */
    private val backgroundPlayState = mutableStateOf(Hawk.get(KEY_BG_PLAY, false))
    var backgroundPlay: Boolean
        get() = backgroundPlayState.value
        set(value) {
            backgroundPlayState.value = value
            Hawk.put(KEY_BG_PLAY, value)
        }

    /** 站内跨页面小窗总开关；默认开启，关掉后按返回会结束当前播放。 */
    private val crossAreaMiniState = mutableStateOf(runCatching { Hawk.get(KEY_CROSS_AREA_MINI, true) }.getOrDefault(true))
    var crossAreaMini: Boolean
        get() = crossAreaMiniState.value
        set(value) {
            crossAreaMiniState.value = value
            Hawk.put(KEY_CROSS_AREA_MINI, value)
        }

    var audioFocus: Boolean
        get() = Hawk.get(KEY_AUDIO_FOCUS, true)
        set(value) { Hawk.put(KEY_AUDIO_FOCUS, value) }

    var noisyPause: Boolean
        get() = Hawk.get(KEY_NOISY_PAUSE, true)
        set(value) { Hawk.put(KEY_NOISY_PAUSE, value) }

    /** 进详情页自动起播第一集；关掉只铺封面，点播放键才播 */
    var autoPlay: Boolean
        get() = Hawk.get(KEY_AUTO_PLAY, true)
        set(value) { Hawk.put(KEY_AUTO_PLAY, value) }

    /** 起播准备期间用封面垫底；关掉是黑底加加载圈 */
    var playerBackground: Boolean
        get() = Hawk.get(KEY_PLAYER_BG, true)
        set(value) { Hawk.put(KEY_PLAYER_BG, value) }

    var autoNext: Boolean
        get() = Hawk.get(KEY_AUTO_NEXT, true)
        set(value) { Hawk.put(KEY_AUTO_NEXT, value) }

    /** 播放失败自动切换站源搜同名续播；默认开，关掉则只报错不换源 */
    var autoSwitchSource: Boolean
        get() = Hawk.get(KEY_AUTO_SWITCH_SOURCE, true)
        set(value) { Hawk.put(KEY_AUTO_SWITCH_SOURCE, value) }

    /** 播放失败自动换播放器内核（MPV/EXO/IJK 轮换，不改默认内核）；默认开 */
    var autoSwitchEngine: Boolean
        get() = Hawk.get(KEY_AUTO_SWITCH_ENGINE, true)
        set(value) { Hawk.put(KEY_AUTO_SWITCH_ENGINE, value) }

    /** 黑屏检测：有声音没画面判定失败，自动切软解/换内核；默认开 */
    var blackScreenDetect: Boolean
        get() = Hawk.get(KEY_BLACK_SCREEN_DETECT, true)
        set(value) { Hawk.put(KEY_BLACK_SCREEN_DETECT, value) }

    /** L1：本集快播完时提前静默解析下一集播放地址（EXO / IJK 通用） */
    var nextEpisodePreload: Boolean
        get() = Hawk.get(KEY_NEXT_PRELOAD, true)
        set(value) { Hawk.put(KEY_NEXT_PRELOAD, value) }

    /** L2：拿到下一集直链后提前缓存开头一段媒体到本地磁盘（仅 EXO / Media3） */
    var nextEpisodePrecache: Boolean
        get() = Hawk.get(KEY_NEXT_PRECACHE, true)
        set(value) { Hawk.put(KEY_NEXT_PRECACHE, value) }

    /** L2 网络限制：默认仅 Wi-Fi 预缓存，防止偷跑移动流量 */
    var nextEpisodePrecacheWifiOnly: Boolean
        get() = Hawk.get(KEY_NEXT_PRECACHE_WIFI_ONLY, true)
        set(value) { Hawk.put(KEY_NEXT_PRECACHE_WIFI_ONLY, value) }

    /** L2 预缓存档位：0 轻量(15s/16MB)，1 标准(30s/32MB，默认)，2 充裕(60s/64MB) */
    var nextEpisodePrecacheLevel: Int
        get() = Hawk.get(KEY_NEXT_PRECACHE_LEVEL, 1).coerceIn(0, 2)
        set(value) { Hawk.put(KEY_NEXT_PRECACHE_LEVEL, value.coerceIn(0, 2)) }

    /** L3：无缝衔播，依赖 L2 预缓存，利用 Media3 播放列表接力做到尾帧直连下集首帧 */
    var nextEpisodeSeamless: Boolean
        get() = Hawk.get(KEY_NEXT_SEAMLESS, true)
        set(value) { Hawk.put(KEY_NEXT_SEAMLESS, value) }

    data class PrecacheBudget(val durationMs: Long, val maxBytes: Long)

    fun precacheBudget(level: Int = nextEpisodePrecacheLevel): PrecacheBudget = when (level.coerceIn(0, 2)) {
        0 -> PrecacheBudget(15_000L, 16L * 1024 * 1024)
        2 -> PrecacheBudget(60_000L, 64L * 1024 * 1024)
        else -> PrecacheBudget(30_000L, 32L * 1024 * 1024)
    }

    var resumeProgress: Boolean
        get() = Hawk.get(KEY_RESUME_PROGRESS, true)
        set(value) { Hawk.put(KEY_RESUME_PROGRESS, value) }

    var rememberSpeed: Boolean
        get() = Hawk.get(KEY_REMEMBER_SPEED, true)
        set(value) { Hawk.put(KEY_REMEMBER_SPEED, value) }

    var autoFullscreen: Boolean
        get() = Hawk.get(KEY_AUTO_FULLSCREEN, false)
        set(value) { Hawk.put(KEY_AUTO_FULLSCREEN, value) }

    internal var fullscreenOrientation: FullscreenOrientation
        get() {
            val saved = Hawk.get<String?>(KEY_FULLSCREEN_ORIENTATION, null)
            return FullscreenOrientation.entries.firstOrNull { it.name == saved } ?: FullscreenOrientation.AUTO
        }
        set(value) { Hawk.put(KEY_FULLSCREEN_ORIENTATION, value.name) }

    var cellularHint: Boolean
        get() = Hawk.get(KEY_CELLULAR_HINT, true)
        set(value) { Hawk.put(KEY_CELLULAR_HINT, value) }

    /** 弹幕加载、搜索、连接等提示是否弹 toast */
    var danmakuToast: Boolean
        get() = Hawk.get(KEY_DANMAKU_TOAST, true)
        set(value) { Hawk.put(KEY_DANMAKU_TOAST, value) }

    /** 选集列表自动检测网盘分享链接有效性；包一层 Compose 状态，开关后立即生效 */
    private val panLinkCheckState = mutableStateOf(runCatching { Hawk.get(KEY_PAN_LINK_CHECK, true) }.getOrDefault(true))
    var panLinkCheck: Boolean
        get() = panLinkCheckState.value
        set(value) {
            panLinkCheckState.value = value
            Hawk.put(KEY_PAN_LINK_CHECK, value)
        }

    /** 0 播放/暂停，1 左右两侧快退快进、中间播放/暂停 */
    var doubleTap: Int
        get() = Hawk.get(KEY_DOUBLE_TAP, 0)
        set(value) { Hawk.put(KEY_DOUBLE_TAP, value) }

    /** 快进快退步长，秒 */
    var seekStep: Int
        get() = Hawk.get(KEY_SEEK_STEP, 10)
        set(value) { Hawk.put(KEY_SEEK_STEP, value) }

    var longPressSpeed: Float
        get() = Hawk.get(KEY_LONG_PRESS_SPEED, 3f)
        set(value) { Hawk.put(KEY_LONG_PRESS_SPEED, value) }

    var gestureSeek: Boolean
        get() = Hawk.get(KEY_GESTURE_SEEK, true)
        set(value) { Hawk.put(KEY_GESTURE_SEEK, value) }

    var gestureLevel: Boolean
        get() = Hawk.get(KEY_GESTURE_LEVEL, true)
        set(value) { Hawk.put(KEY_GESTURE_LEVEL, value) }

    // 媒体徽章（播放设置 → 徽章包）：包一层 Compose 状态，改完正在播放的画面立即生效。
    // 默认全开、彩色包；关掉总开关后全站不再绘制徽章。
    private val badgeEnabledState = mutableStateOf(runCatching { Hawk.get(KEY_BADGE_ENABLED, true) }.getOrDefault(true))
    var badgeEnabled: Boolean
        get() = badgeEnabledState.value
        set(value) { badgeEnabledState.value = value; Hawk.put(KEY_BADGE_ENABLED, value) }

    private val badgeInPlayerState = mutableStateOf(runCatching { Hawk.get(KEY_BADGE_IN_PLAYER, true) }.getOrDefault(true))
    var badgeInPlayer: Boolean
        get() = badgeInPlayerState.value
        set(value) { badgeInPlayerState.value = value; Hawk.put(KEY_BADGE_IN_PLAYER, value) }

    /** 规格徽章随播放控件显示或隐藏（只管规格徽章，平台 Logo 不受影响） */
    private val badgeFollowControlsState = mutableStateOf(runCatching { Hawk.get(KEY_BADGE_FOLLOW_CONTROLS, true) }.getOrDefault(true))
    var badgeFollowControls: Boolean
        get() = badgeFollowControlsState.value
        set(value) { badgeFollowControlsState.value = value; Hawk.put(KEY_BADGE_FOLLOW_CONTROLS, value) }

    private val badgeShowSpecState = mutableStateOf(runCatching { Hawk.get(KEY_BADGE_SHOW_SPEC, true) }.getOrDefault(true))
    var badgeShowSpec: Boolean
        get() = badgeShowSpecState.value
        set(value) { badgeShowSpecState.value = value; Hawk.put(KEY_BADGE_SHOW_SPEC, value) }

    private val badgeShowPlatformState = mutableStateOf(runCatching { Hawk.get(KEY_BADGE_SHOW_PLATFORM, true) }.getOrDefault(true))
    var badgeShowPlatform: Boolean
        get() = badgeShowPlatformState.value
        set(value) { badgeShowPlatformState.value = value; Hawk.put(KEY_BADGE_SHOW_PLATFORM, value) }

    /** 自定义徽章包 id（BadgePacks 导入的包）；空 = 用内置彩色/白色包 */
    private val badgePackIdState = mutableStateOf(runCatching { Hawk.get(KEY_BADGE_PACK_ID, "") }.getOrDefault(""))
    var badgePackId: String
        get() = badgePackIdState.value
        set(value) { badgePackIdState.value = value; Hawk.put(KEY_BADGE_PACK_ID, value) }

    /** 内置徽章包：0 彩色（透明描边彩字），1 白色（透明描边白字） */
    private val badgePackState = mutableIntStateOf(runCatching { Hawk.get(KEY_BADGE_PACK, 0) }.getOrDefault(0))
    var badgePack: Int
        get() = badgePackState.intValue
        set(value) { badgePackState.intValue = value.coerceIn(0, 1); Hawk.put(KEY_BADGE_PACK, badgePackState.intValue) }

    fun reset() {
        Hawk.delete(com.github.tvbox.osc.player.ExoPlayer.VIDEO_DECODE_KEY)
        Hawk.delete(com.github.tvbox.osc.player.ExoPlayer.AUDIO_DECODE_KEY)
        Hawk.delete(com.github.tvbox.osc.player.ExoPlayer.DV_OUTPUT_KEY)
        listOf(
            HawkConfig.PLAY_SCALE, HawkConfig.EXO_FFMPEG_AUDIO, HawkConfig.EXO_BUFFER_MODE,
            KEY_AUTO_PIP, KEY_PIP_ACTIONS, KEY_PIP_HIDE_DANMAKU, KEY_BG_PLAY, KEY_AUDIO_FOCUS,
            KEY_CROSS_AREA_MINI,
            KEY_NOISY_PAUSE, KEY_AUTO_PLAY, KEY_PLAYER_BG, KEY_AUTO_NEXT, KEY_AUTO_SWITCH_SOURCE, KEY_AUTO_SWITCH_ENGINE, KEY_BLACK_SCREEN_DETECT,
            KEY_NEXT_PRELOAD, KEY_NEXT_PRECACHE, KEY_NEXT_PRECACHE_WIFI_ONLY,
            KEY_NEXT_PRECACHE_LEVEL, KEY_NEXT_SEAMLESS,
            KEY_RESUME_PROGRESS, KEY_REMEMBER_SPEED,
            KEY_AUTO_FULLSCREEN, KEY_FULLSCREEN_ORIENTATION, KEY_CELLULAR_HINT, KEY_DANMAKU_TOAST, KEY_PAN_LINK_CHECK, KEY_DOUBLE_TAP, KEY_SEEK_STEP,
            KEY_LONG_PRESS_SPEED, KEY_GESTURE_SEEK, KEY_GESTURE_LEVEL,
            KEY_BADGE_ENABLED, KEY_BADGE_IN_PLAYER, KEY_BADGE_FOLLOW_CONTROLS,
            KEY_BADGE_SHOW_SPEC, KEY_BADGE_SHOW_PLATFORM, KEY_BADGE_PACK, KEY_BADGE_PACK_ID,
        ).forEach { Hawk.delete(it) }
        backgroundPlayState.value = false
        crossAreaMiniState.value = true
        panLinkCheckState.value = true
        badgeEnabledState.value = true
        badgeInPlayerState.value = true
        badgeFollowControlsState.value = true
        badgeShowSpecState.value = true
        badgeShowPlatformState.value = true
        badgePackState.intValue = 0
        badgePackIdState.value = ""
        controlStyle = STYLE_CLASSIC
        render = 1
        engine = 2
        ijkCodec = "硬解码"
    }
}
