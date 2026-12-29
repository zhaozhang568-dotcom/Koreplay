package com.github.tvbox.osc.mobile.ui.player

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.composed
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.util.PlayerHelper
import kotlin.math.abs

/*
 * 「影院」控件样式（播放设置 → 播放器界面 → 影院），照 iOS 17 系统播放器的版式：
 *
 * - 顶栏：左 返回 + 输出组（画中画、投屏），右 状态 + 选项组（弹幕、内核、⋯）；按钮收进半透明胶囊。
 * - 中央：实心 播放/暂停、上下集；无上下集时是带秒数的圆弧快退快进（跟随步长设置）。
 * - 底部：左 片名（TMDB logo 或大标题）+ 集名画质，右 一排线性图标；下面一条全宽进度条，左已播、右剩余。
 * - 低频功能（设片头片尾、弹幕时延、剧情、播放设置）收进 ⋯ 弹出的 iOS 上下文菜单。
 * - 图标全部来自 CinemaIcons（统一线宽、圆头圆角），不混用 Material 图标。
 *
 * 外观层：除 onMenuOpen（菜单打开时让宿主暂停自动隐藏）外，参数与经典样式一一对应。
 */

private val White72 = Color(0xB8FFFFFF)
private val White55 = Color(0x8CFFFFFF)
private val White50 = Color(0x80FFFFFF)
private val Lit = Color(0xFF64B5FF)

/** TV 下控件聚焦描边，手机无涟漪不变 */
@Composable
private fun tvFocusIndication(): androidx.compose.foundation.Indication? =
    if (com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) {
        com.github.tvbox.osc.mobile.ui.tv.TvFocusIndication(Color(0xFF4FA7FF))
    } else null
private val GlassFill = Color(0x75161618)
private val GlassEdge = Color(0x29FFFFFF)
private val MenuFill = Color(0xF0242426)
private val MenuLine = Color(0x1FFFFFFF)
private val PopupFill = Color(0xC71C1C1E)
private val TextShade = Shadow(Color(0x73000000), Offset(0f, 1f), 8f)
private val Mono = TextStyle(fontFeatureSettings = "tnum")

/** ⋯ 菜单里的一项 */
private class MenuEntry(
    val label: String,
    val icon: ImageVector,
    val value: String? = null,
    val checked: Boolean = false,
    val onClick: () -> Unit,
)

// ================================================================ 非全屏

@Composable
internal fun CinemaInlineChrome(
    segmentAction: (@Composable () -> Unit)?,
    session: PlayerSession,
    dragging: Float,
    onDrag: (Float) -> Unit,
    onSeekCommit: (Long) -> Unit,
    title: String,
    meta: String,
    onBack: () -> Unit,
    showBack: Boolean = true,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    hasPrev: Boolean,
    hasNext: Boolean,
    onToggleFullscreen: () -> Unit,
    onPip: () -> Unit,
    onOpen: (PlayerSheet) -> Unit,
    /** 详情页底部页签已经有弹幕开关，非全屏这一栏不再重复放 */
    showDanmaku: Boolean = true,
    onMenuOpen: (Boolean) -> Unit = {},
) {
    val shown = if (dragging >= 0f) dragging.toLong() else session.position
    var menu by remember { mutableStateOf(false) }
    MenuHold(menu, onMenuOpen)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        Shade()

        Row(
            Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(start = 4.dp, end = 10.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBack) {
                Glyph(CinemaIcons.Back, "返回", box = 36.dp, icon = 17.dp, onClick = onBack)
            } else {
                Spacer(Modifier.width(10.dp))
            }
            Column(
                Modifier.weight(1f).padding(start = 2.dp, end = 10.dp),
            ) {
                Text(
                    title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(shadow = TextShade),
                )
                val inlineSubline = resolutionLabel(session.videoSizeText)
                if (inlineSubline.isNotEmpty()) {
                    Text(
                        inlineSubline,
                        color = White72,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = Mono.merge(TextStyle(shadow = TextShade)),
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
            GlassCapsule(height = 34.dp) {
                if (!com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) {
                    Glyph(CinemaIcons.Cast, "投屏", box = 34.dp, icon = 18.dp) { onOpen(PlayerSheet.Cast) }
                    Glyph(CinemaIcons.Pip, "画中画", box = 34.dp, icon = 18.dp, onClick = onPip)
                }
                Glyph(CinemaIcons.More, "更多", box = 34.dp, icon = 19.dp) { menu = !menu }
            }
        }

        CenterTransport(
            session = session,
            hasPrev = hasPrev,
            hasNext = hasNext,
            onPrev = onPrev,
            onNext = onNext,
            large = false,
            gap = 40.dp,
            modifier = Modifier.align(Alignment.Center),
        )

        if (segmentAction != null) {
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 38.dp)) {
                segmentAction()
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(start = 12.dp, end = 4.dp, bottom = 2.dp)
                .height(34.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TimeText(formatTime(shown), Color.White, 11.sp, Modifier.widthIn(min = 36.dp))
            Scrubber(
                segments = session.visibleSegments,
                position = shown,
                duration = session.duration,
                buffered = session.buffered,
                idleTrack = 4.dp,
                activeTrack = 8.dp,
                onDrag = onDrag,
                onCommit = onSeekCommit,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            TimeText(remainingLabel(shown, session.duration), White72, 11.sp, Modifier.widthIn(min = 44.dp), TextAlign.End)
            Spacer(Modifier.width(4.dp))
            if (showDanmaku) DanmakuGlyph(session, box = 34.dp, icon = 19.dp)
            Glyph(CinemaIcons.Fullscreen, "进入全屏", box = 34.dp, icon = 20.dp, onClick = onToggleFullscreen)
        }

        val entries = buildList {
            if (session.canReparse) add(MenuEntry("解析线路", CinemaIcons.Parse) { onOpen(PlayerSheet.Parse) })
            add(MenuEntry("弹幕设置", CinemaIcons.Sliders) { onOpen(PlayerSheet.DanmakuSettings) })
            if (session.hasDanmaku) add(delayEntry(session, onOpen))
            add(MenuEntry("播放设置", CinemaIcons.Gear) { onOpen(PlayerSheet.Settings) })
        }
        ChromeMenu(
            visible = menu,
            onDismiss = { menu = false },
            entries = entries,
            maxHeight = maxHeight - 52.dp,
            modifier = Modifier.padding(top = 52.dp, end = 8.dp),
        )
    }
}

// ================================================================ 全屏

@Composable
internal fun CinemaFullscreenChrome(
    tvPlayFocus: FocusRequester? = null,
    segmentAction: (@Composable () -> Unit)?,
    session: PlayerSession,
    statusTop: Dp,
    navBottom: Dp,
    dragging: Float,
    onDrag: (Float) -> Unit,
    onSeekCommit: (Long) -> Unit,
    title: String,
    meta: String,
    episodeName: String,
    tmdbLogoUrl: String = "",
    tmdbTitle: String = "",
    tmdbCast: List<com.github.tvbox.osc.mobile.data.DetailTmdbCast> = emptyList(),
    onOpenTmdbPerson: (Int, String?) -> Unit = { _, _ -> },
    tmdbId: Int = 0,
    onOpenTmdbPlot: () -> Unit = {},
    onBack: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    hasPrev: Boolean,
    hasNext: Boolean,
    onToggleFullscreen: () -> Unit,
    onLock: () -> Unit,
    onPip: () -> Unit,
    onOpen: (PlayerSheet) -> Unit,
    onMenuOpen: (Boolean) -> Unit = {},
) {
    val shown = if (dragging >= 0f) dragging.toLong() else session.position
    val config = LocalConfiguration.current
    val portrait = config.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    val side = sideInset(portrait)
    val hasTmdb = tmdbLogoUrl.isNotEmpty() || tmdbCast.isNotEmpty()
    val speedOn = abs(session.speed - 1f) > 0.001f
    // 竖屏全屏宽度不够，状态单独占顶上一行
    val barTop = statusTop + if (portrait) 34.dp else 12.dp
    var menu by remember { mutableStateOf(false) }
    MenuHold(menu, onMenuOpen)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        Shade()

        // ---------------- 顶栏
        if (portrait) {
            StatusLine(session, Modifier.align(Alignment.TopEnd).padding(top = statusTop + 10.dp, end = side))
        }
        Row(
            Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(start = side - 6.dp, end = side - 6.dp, top = barTop),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassCircle(CinemaIcons.Back, "退出全屏", icon = 18.dp, onClick = onBack)
            Spacer(Modifier.width(10.dp))
            if (!com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) GlassCapsule(height = 40.dp) {
                Glyph(CinemaIcons.Pip, "画中画", box = 40.dp, icon = 21.dp, onClick = onPip)
                Glyph(CinemaIcons.Cast, "投屏", box = 40.dp, icon = 21.dp) { onOpen(PlayerSheet.Cast) }
            }
            Spacer(Modifier.weight(1f))
            if (!portrait) {
                StatusLine(session)
                Spacer(Modifier.width(12.dp))
            }
            GlassCapsule(height = 40.dp) {
                DanmakuGlyph(session, box = 40.dp, icon = 21.dp)
                Glyph(CinemaIcons.Engine, "切换播放器", box = 40.dp, icon = 21.dp) { onOpen(PlayerSheet.Engine) }
                Glyph(CinemaIcons.More, "更多", box = 40.dp, icon = 21.dp) { menu = !menu }
            }
        }

        CenterTransport(
            tvPlayFocus = tvPlayFocus,
            session = session,
            hasPrev = hasPrev,
            hasNext = hasNext,
            onPrev = onPrev,
            onNext = onNext,
            large = true,
            gap = if (portrait) 40.dp else 64.dp,
            modifier = Modifier.align(Alignment.Center),
        )

        // ---------------- 底部
        Column(
            Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(start = side, end = side, bottom = if (navBottom > 0.dp) navBottom + 4.dp else 12.dp),
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    if (hasTmdb) {
                        val maxWidth = (config.screenWidthDp * (if (portrait) 0.66f else 0.4f)).coerceIn(160f, 440f).dp
                        // TmdbSnapshotRow 自带 6dp 起始留白，往回挪一点与下面的文字对齐
                        Box(Modifier.offset(x = (-6).dp)) {
                            TmdbSnapshotRow(
                                logoUrl = tmdbLogoUrl,
                                title = tmdbTitle,
                                cast = tmdbCast,
                                compact = true,
                                maxWidth = maxWidth,
                                onOpenPerson = onOpenTmdbPerson,
                            )
                        }
                    } else {
                        Text(
                            title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(shadow = TextShade),
                        )
                    }
                    val subline = listOfNotNull(
                        episodeName.ifBlank { null },
                        resolutionLabel(session.videoSizeText),
                        if (hasTmdb) null else meta.ifBlank { null },
                    ).joinToString("  ·  ")
                    if (subline.isNotEmpty()) {
                        Text(
                            subline,
                            color = White72,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = Mono.merge(TextStyle(shadow = TextShade)),
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                // 右侧操作：图标外缘与进度条右端对齐
                Row(Modifier.offset(x = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (session.engine == 2 && (session.discChapters.isNotEmpty() || session.discEditions.isNotEmpty())) {
                        Glyph(CinemaIcons.Chapters, "章节", box = 40.dp, icon = 22.dp) { onOpen(PlayerSheet.Disc) }
                    }
                    Glyph(CinemaIcons.Episodes, "选集", box = 40.dp, icon = 22.dp) { onOpen(PlayerSheet.Episodes) }
                    if (session.canReparse) {
                        Glyph(CinemaIcons.Parse, "解析线路", box = 40.dp, icon = 22.dp) { onOpen(PlayerSheet.Parse) }
                    }
                    if (speedOn) {
                        SpeedText(session.speed) { onOpen(PlayerSheet.Speed) }
                    } else {
                        Glyph(CinemaIcons.Speed, "倍速", box = 40.dp, icon = 22.dp) { onOpen(PlayerSheet.Speed) }
                    }
                    Glyph(
                        CinemaIcons.Aspect,
                        "画面 ${PlayerHelper.getScaleName(session.scale)}",
                        box = 40.dp,
                        icon = 22.dp,
                        tint = if (session.scale != 0) Lit else Color.White,
                    ) { onOpen(PlayerSheet.Scale) }
                    Glyph(CinemaIcons.Sliders, "弹幕设置", box = 40.dp, icon = 22.dp) { onOpen(PlayerSheet.DanmakuSettings) }
                    Glyph(CinemaIcons.ExitFullscreen, "退出全屏", box = 40.dp, icon = 22.dp, onClick = onToggleFullscreen)
                }
            }
            Spacer(Modifier.height(6.dp))
            Scrubber(
                segments = session.visibleSegments,
                position = shown,
                duration = session.duration,
                buffered = session.buffered,
                idleTrack = 6.dp,
                activeTrack = 12.dp,
                introSec = session.skipIntro,
                outroSec = session.skipOutro,
                onDrag = onDrag,
                onCommit = onSeekCommit,
            )
            Row(Modifier.fillMaxWidth().padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                TimeText(formatTime(shown), Color.White, 12.sp)
                Spacer(Modifier.weight(1f))
                segmentAction?.invoke()
                Spacer(Modifier.weight(1f))
                TimeText(remainingLabel(shown, session.duration), White72, 12.sp)
            }
        }

        val entries = buildList {
            if (session.canReparse) add(MenuEntry("解析线路", CinemaIcons.Parse) { onOpen(PlayerSheet.Parse) })
            add(
                if (session.skipIntro > 0) {
                    MenuEntry("片头 ${session.skipIntro} 秒", CinemaIcons.Intro, "点按清除", checked = true) {
                        session.setSkip(0, session.skipOutro)
                    }
                } else {
                    MenuEntry("设为片头", CinemaIcons.Intro, formatTime(session.position)) {
                        session.setSkip((session.position / 1000L).toInt(), session.skipOutro)
                    }
                },
            )
            add(
                if (session.skipOutro > 0) {
                    MenuEntry("片尾 ${session.skipOutro} 秒", CinemaIcons.Outro, "点按清除", checked = true) {
                        session.setSkip(session.skipIntro, 0)
                    }
                } else {
                    MenuEntry("设为片尾", CinemaIcons.Outro, remainingLabel(session.position, session.duration)) {
                        val remain = ((session.duration - session.position) / 1000L).toInt()
                        session.setSkip(session.skipIntro, remain)
                    }
                },
            )
            if (session.hasDanmaku) add(delayEntry(session, onOpen))
            if (tmdbId != 0) add(MenuEntry("剧情", CinemaIcons.Info) { onOpenTmdbPlot() })
            add(MenuEntry("播放设置", CinemaIcons.Gear) { onOpen(PlayerSheet.Settings) })
        }
        ChromeMenu(
            visible = menu,
            onDismiss = { menu = false },
            entries = entries,
            maxHeight = maxHeight - barTop - 60.dp,
            modifier = Modifier.padding(top = barTop + 48.dp, end = side - 4.dp),
        )
    }
}

// ================================================================ 侧栏 / 锁定 / 提示

/** 两侧玻璃圆键：左 锁定 · 弹幕搜索，右 截图 · 旋转；锁定后只剩锁 */
@Composable
internal fun CinemaSideRails(
    visible: Boolean,
    locked: Boolean,
    onToggleLock: () -> Unit,
    onDanmakuSearch: () -> Unit,
    onScreenshot: () -> Unit,
    onRotate: () -> Unit,
) {
    val portrait = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    val side = sideInset(portrait)
    // 竖屏全屏中央三键占满宽度，侧键挪到下半屏，避免叠在一起
    val drop = if (portrait) 110.dp else 0.dp
    AnimatedVisibility(visible = visible, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.align(Alignment.CenterStart).offset(y = drop).padding(start = side - 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (!com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) GlassCircle(
                    if (locked) CinemaIcons.Lock else CinemaIcons.Unlock,
                    if (locked) "解锁控件" else "锁定控件",
                    tint = if (locked) Lit else Color.White,
                    onClick = onToggleLock,
                )
                if (!locked) GlassCircle(CinemaIcons.Search, "弹幕搜索", onClick = onDanmakuSearch)
            }
            if (!locked) {
                Column(
                    Modifier.align(Alignment.CenterEnd).offset(y = drop).padding(end = side - 6.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GlassCircle(CinemaIcons.Camera, "截图", onClick = onScreenshot)
                    GlassCircle(CinemaIcons.Rotate, "切换全屏方向", onClick = onRotate)
                }
            }
        }
    }
}

/** 锁定态：左下角玻璃胶囊，点按解锁 */
@Composable
internal fun CinemaLockPill(navBottom: Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val portrait = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    val source = remember { MutableInteractionSource() }
    Row(
        modifier
            .padding(start = sideInset(portrait), bottom = navBottom + 20.dp)
            .pressFeedback(source)
            .clip(RoundedCornerShape(999.dp))
            .background(GlassFill)
            .border(0.5.dp, GlassEdge, RoundedCornerShape(999.dp))
            .clickable(interactionSource = source, indication = tvFocusIndication(), onClick = onClick)
            .padding(start = 12.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(CinemaIcons.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(7.dp))
        Text("已锁定", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 手势提示：横向胶囊，图标 · 细条 · 数值 */
@Composable
internal fun CinemaHud(hud: GestureHud) {
    val icon = when {
        hud.label.startsWith("亮度") -> CinemaIcons.Sun
        hud.label.startsWith("音量") -> CinemaIcons.Speaker
        hud.label.startsWith("后退") -> CinemaIcons.Rewind
        hud.label.startsWith("前进") -> CinemaIcons.Forward
        else -> null
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(PopupFill)
                .border(0.5.dp, GlassEdge, RoundedCornerShape(999.dp))
                .padding(start = if (icon != null) 14.dp else 18.dp, end = 18.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
            }
            if (hud.progress >= 0f) {
                Box(
                    Modifier
                        .width(110.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(0x33FFFFFF)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(hud.progress.coerceIn(0f, 1f))
                            .background(Color.White),
                    )
                }
                Spacer(Modifier.width(12.dp))
            }
            Text(hud.label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, style = Mono)
        }
    }
}

/** 顶部提示：居中玻璃胶囊 */
@Composable
internal fun CinemaToast(text: String, top: Dp, modifier: Modifier = Modifier) {
    Text(
        text,
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier
            .padding(top = top)
            .clip(RoundedCornerShape(999.dp))
            .background(PopupFill)
            .border(0.5.dp, GlassEdge, RoundedCornerShape(999.dp))
            .padding(horizontal = 16.dp, vertical = 9.dp),
    )
}

// ================================================================ 部件

/** 整体压暗 18%，再叠上下两条渐变；中段保持通透 */
@Composable
private fun Shade() {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.18f))
            .background(
                androidx.compose.ui.graphics.Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.42f),
                    0.32f to Color.Transparent,
                    0.52f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.68f),
                ),
            ),
    )
}

/** 中央三键 */
@Composable
private fun CenterTransport(
    tvPlayFocus: FocusRequester? = null,
    session: PlayerSession,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    large: Boolean,
    gap: Dp,
    modifier: Modifier = Modifier,
) {
    val main = if (large) 52.dp else 40.dp
    val mainBox = if (large) 80.dp else 60.dp
    val side = if (large) 34.dp else 26.dp
    val sideBox = if (large) 64.dp else 48.dp
    val canSeek = session.duration > 0
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(gap)) {
        if (hasPrev) {
            CenterGlyph(CinemaIcons.SkipPrevious, "上一集", side, sideBox, onClick = onPrev)
        } else {
            CenterGlyph(CinemaIcons.Rewind, "后退 ${PlaybackPrefs.seekStep} 秒", side, sideBox, enabled = canSeek, seekLabel = true) {
                session.skipBack()
            }
        }
        Box(
            Modifier.size(mainBox)
                .then(if (tvPlayFocus != null && isBuffering(session)) Modifier.focusRequester(tvPlayFocus).focusable() else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            if (isBuffering(session)) {
                CircularProgressIndicator(
                    color = Color.White,
                    trackColor = Color(0x40FFFFFF),
                    strokeWidth = 3.dp,
                    modifier = Modifier.size(main * 0.6f),
                )
            } else {
                CenterGlyph(
                    if (session.playing) CinemaIcons.Pause else CinemaIcons.Play,
                    if (session.playing) "暂停" else "播放",
                    main,
                    mainBox,
                    focusRequester = tvPlayFocus,
                ) { session.togglePlay() }
            }
        }
        if (hasNext) {
            CenterGlyph(CinemaIcons.SkipNext, "下一集", side, sideBox, onClick = onNext)
        } else {
            CenterGlyph(CinemaIcons.Forward, "前进 ${PlaybackPrefs.seekStep} 秒", side, sideBox, enabled = canSeek, seekLabel = true) {
                session.skipForward()
            }
        }
    }
}

/**
 * 中央大图标：背后一层模糊黑影提升亮画面上的可读性（Android 12+，低版本只靠整体压暗，不画假影子）；
 * [seekLabel] 时在圆弧中心写上快进快退秒数。
 */
@Composable
private fun CenterGlyph(
    vector: ImageVector,
    label: String,
    icon: Dp,
    box: Dp,
    enabled: Boolean = true,
    seekLabel: Boolean = false,
    focusRequester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val tint = if (enabled) Color.White else Color(0x52FFFFFF)
    val density = LocalDensity.current
    Box(
        Modifier
            .peekTooltip(label)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .size(box)
            .pressFeedback(source)
            .clip(CircleShape)
            .clickable(interactionSource = source, indication = tvFocusIndication(), enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(icon)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Icon(
                    vector,
                    contentDescription = null,
                    tint = Color.Black.copy(alpha = 0.35f),
                    modifier = Modifier
                        .matchParentSize()
                        .offset(y = 1.dp)
                        .blur(6.dp, BlurredEdgeTreatment.Unbounded),
                )
            }
            Icon(vector, contentDescription = label, tint = tint, modifier = Modifier.matchParentSize())
            if (seekLabel) {
                // 圆弧圆心在图标 (12, 13)：上边留 2/24，剩余区域的中心正好落在 13/24
                Box(Modifier.matchParentSize().padding(top = icon * (2f / 24f)), contentAlignment = Alignment.Center) {
                    Text(
                        "${PlaybackPrefs.seekStep}",
                        color = tint,
                        fontSize = with(density) { (icon * 0.29f).toSp() },
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        style = Mono,
                    )
                }
            }
        }
    }
}

/** 普通图标按钮：无底盘，按下缩小变暗 */
@Composable
private fun Glyph(
    vector: ImageVector,
    label: String,
    box: Dp,
    icon: Dp,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .peekTooltip(label)
            .size(box)
            .pressFeedback(source)
            .clip(CircleShape)
            .clickable(interactionSource = source, indication = tvFocusIndication(), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(vector, contentDescription = label, tint = tint, modifier = Modifier.size(icon))
    }
}

/** 单个玻璃圆键（返回、两侧工具） */
@Composable
private fun GlassCircle(
    vector: ImageVector,
    label: String,
    size: Dp = 40.dp,
    icon: Dp = 20.dp,
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .peekTooltip(label)
            .size(size)
            .pressFeedback(source)
            .clip(CircleShape)
            .background(GlassFill)
            .border(0.5.dp, GlassEdge, CircleShape)
            .clickable(interactionSource = source, indication = tvFocusIndication(), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(vector, contentDescription = label, tint = tint, modifier = Modifier.size(icon))
    }
}

/** 玻璃胶囊：把几个相关按钮收成一组 */
@Composable
internal fun GlassCapsule(height: Dp, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(GlassFill)
            .border(0.5.dp, GlassEdge, RoundedCornerShape(999.dp))
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 弹幕开关：开启时点亮为状态蓝 */
@Composable
private fun DanmakuGlyph(session: PlayerSession, box: Dp, icon: Dp) {
    val on = session.danmakuOn
    Glyph(
        if (on) CinemaIcons.DanmakuOn else CinemaIcons.DanmakuOff,
        if (on) "关闭弹幕" else "开启弹幕",
        box = box,
        icon = icon,
        tint = if (on) Lit else Color.White,
    ) { session.toggleDanmaku() }
}

/** 倍速不是 1x 时直接显示数值（点亮），代替倍速图标 */
@Composable
private fun SpeedText(speed: Float, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .peekTooltip("倍速")
            .height(40.dp)
            .widthIn(min = 44.dp)
            .pressFeedback(source)
            .clip(RoundedCornerShape(10.dp))
            .clickable(interactionSource = source, indication = tvFocusIndication(), onClick = onClick)
            .padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            formatSpeedLabel(speed).replace('x', '×'),
            color = Lit,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            style = Mono,
        )
    }
}

/** 状态：网速 · 时钟 · 电量 */
@Composable
private fun StatusLine(session: PlayerSession, modifier: Modifier = Modifier) {
    val clock = rememberClock()
    val battery = rememberBatteryLevel()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        formatHeaderSpeed(session.tcpSpeed)?.let {
            Text(it, color = White50, fontSize = 11.sp, style = Mono.merge(TextStyle(shadow = TextShade)))
            Spacer(Modifier.width(8.dp))
        }
        Text(clock, color = White72, fontSize = 12.sp, fontWeight = FontWeight.Medium, style = Mono.merge(TextStyle(shadow = TextShade)))
        Spacer(Modifier.width(8.dp))
        val color = if (battery in 1..19) Color(0xFFFF453A) else White72
        Box(
            Modifier
                .size(width = 21.dp, height = 10.dp)
                .border(1.dp, color, RoundedCornerShape(3.dp))
                .padding(1.5.dp),
        ) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(battery.coerceIn(0, 100) / 100f)
                    .background(color, RoundedCornerShape(1.dp)),
            )
        }
        Box(
            Modifier
                .padding(start = 1.dp)
                .size(width = 1.5.dp, height = 4.dp)
                .background(color, RoundedCornerShape(999.dp)),
        )
    }
}

@Composable
private fun TimeText(
    text: String,
    color: Color,
    size: TextUnit,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start,
) {
    Text(
        text,
        color = color,
        fontSize = size,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        textAlign = align,
        style = Mono.merge(TextStyle(shadow = TextShade)),
        modifier = modifier,
    )
}

/** 剩余时间，例如 -12:34 */
private fun remainingLabel(position: Long, duration: Long): String =
    if (duration <= 0L) "--:--" else "-" + formatTime((duration - position).coerceAtLeast(0L))

private fun delayEntry(session: PlayerSession, onOpen: (PlayerSheet) -> Unit) = MenuEntry(
    "弹幕时延",
    CinemaIcons.Timer,
    value = session.formatDanmakuOffset(session.danmakuOffsetMs),
    checked = session.danmakuOffsetMs != 0L,
) { onOpen(PlayerSheet.DanmakuDelay) }

/** 菜单打开期间通知宿主暂停自动隐藏；控件被卸载时一并解除 */
@Composable
private fun MenuHold(open: Boolean, onMenuOpen: (Boolean) -> Unit) {
    val current by rememberUpdatedState(onMenuOpen)
    LaunchedEffect(open) { current(open) }
    DisposableEffect(Unit) { onDispose { current(false) } }
}

/**
 * iOS 上下文菜单：从右上角弹出，左侧勾选位、中间标题、右侧当前值和图标，行间细分隔线。
 * 点空白处或返回键关闭。
 */
@Composable
private fun BoxScope.ChromeMenu(
    visible: Boolean,
    onDismiss: () -> Unit,
    entries: List<MenuEntry>,
    maxHeight: Dp,
    modifier: Modifier,
) {
    if (visible) {
        BackHandler(onBack = onDismiss)
        Box(
            Modifier
                .matchParentSize()
                .focusProperties { canFocus = false }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
    }
    val shape = RoundedCornerShape(14.dp)
    val origin = TransformOrigin(1f, 0f)
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.align(Alignment.TopEnd),
        enter = fadeIn(tween(120)) +
            scaleIn(spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessMediumLow), initialScale = 0.82f, transformOrigin = origin),
        exit = fadeOut(tween(110)) + scaleOut(tween(110), targetScale = 0.9f, transformOrigin = origin),
    ) {
        Column(
            Modifier
                .width(240.dp)
                .heightIn(max = maxHeight.coerceAtLeast(88.dp))
                .shadow(24.dp, shape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(shape)
                .background(MenuFill)
                .border(0.5.dp, MenuLine, shape)
                .verticalScroll(rememberScrollState()),
        ) {
            entries.forEachIndexed { index, entry ->
                if (index > 0) Box(Modifier.fillMaxWidth().height(0.5.dp).background(MenuLine))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clickable {
                            onDismiss()
                            entry.onClick()
                        }
                        .padding(start = 10.dp, end = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(22.dp)) {
                        if (entry.checked) {
                            Icon(CinemaIcons.Check, contentDescription = "已设置", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                    Text(
                        entry.label,
                        color = Color.White,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    entry.value?.let {
                        Text(it, color = White55, fontSize = 14.sp, maxLines = 1, style = Mono)
                        Spacer(Modifier.width(10.dp))
                    }
                    Icon(entry.icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/**
 * 进度条：平时细条，按住弹性长粗并浮出时间气泡；按下即定位、拖动实时预览、松手提交，被打断时撤销预览。
 */
@Composable
private fun Scrubber(
    position: Long,
    duration: Long,
    buffered: Int,
    idleTrack: Dp,
    activeTrack: Dp,
    onDrag: (Float) -> Unit,
    onCommit: (Long) -> Unit,
    modifier: Modifier = Modifier,
    segments: List<com.github.tvbox.osc.mobile.data.Segment> = emptyList(),
    introSec: Int = 0,
    outroSec: Int = 0,
) {
    val total = duration.coerceAtLeast(1L)
    var touch by remember { mutableFloatStateOf(-1f) }
    val active = touch >= 0f
    val fraction = if (active) touch else (position.toFloat() / total).coerceIn(0f, 1f)
    val track by animateDpAsState(
        if (active) activeTrack else idleTrack,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "scrubTrack",
    )
    val bubble by animateFloatAsState(if (active) 1f else 0f, tween(140), label = "scrubBubble")
    val introFraction = if (duration > 0) (introSec * 1000f / duration).coerceIn(0f, 1f) else 0f
    val outroStart = if (duration > 0) ((duration - outroSec * 1000f) / duration).coerceIn(0f, 1f) else 1f
    val density = LocalDensity.current

    BoxWithConstraints(modifier.fillMaxWidth().height(24.dp).testTag("playerSeekBar")) {
        if (bubble > 0.01f) {
            val bubbleWidth = 66.dp
            val x = with(density) {
                (maxWidth.toPx() * fraction - bubbleWidth.toPx() / 2f)
                    .coerceIn(0f, (maxWidth - bubbleWidth).toPx().coerceAtLeast(0f))
                    .toDp()
            }
            Text(
                formatTime((total * fraction).toLong()),
                color = Color.Black,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 1,
                style = Mono,
                modifier = Modifier
                    .offset(x = x, y = (-32).dp)
                    .graphicsLayer {
                        alpha = bubble
                        scaleX = 0.85f + 0.15f * bubble
                        scaleY = 0.85f + 0.15f * bubble
                    }
                    .width(bubbleWidth)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White)
                    .padding(vertical = 5.dp),
            )
        }
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(total) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        touch = (down.position.x / size.width).coerceIn(0f, 1f)
                        onDrag(total * touch)
                        var released = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                released = true
                                break
                            }
                            change.consume()
                            touch = (change.position.x / size.width).coerceIn(0f, 1f)
                            onDrag(total * touch)
                        }
                        if (released) onCommit((total * touch).toLong()) else onDrag(-1f)
                        touch = -1f
                    }
                },
        ) {
            val h = track.toPx()
            val cy = size.height / 2f
            val top = cy - h / 2f
            val r = CornerRadius(h / 2f, h / 2f)
            drawRoundRect(Color(0x47FFFFFF), Offset(0f, top), Size(size.width, h), r)
            drawRoundRect(Color(0x38FFFFFF), Offset(0f, top), Size(size.width * (buffered / 100f), h), r)
            val lane = h / 2f + 2.dp.toPx()
            if (introSec > 0 && introFraction > 0f) {
                drawSkipZone(0f, introFraction, cy, lane, Color(0x4064B5FF), Color(0x2064B5FF))
                drawBoundary(introFraction, cy, lane, Lit)
            }
            if (outroSec > 0 && outroStart < 1f) {
                drawSkipZone(outroStart, 1f, cy, lane, Color(0x1AFFFFFF), Color(0x33FFFFFF))
                drawBoundary(outroStart, cy, lane, Color.White)
            }
            drawRoundRect(Color.White, Offset(0f, top), Size(size.width * fraction, h), r)
            drawSegments(segments, duration, cy)
        }
    }
}

// ================================================================ 交互工具

/** 按下时弹性缩到 90%、透明度降到 60%（iOS 按钮手感） */
private fun Modifier.pressFeedback(source: MutableInteractionSource): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.9f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "pressScale",
    )
    val alpha by animateFloatAsState(if (pressed) 0.6f else 1f, tween(90), label = "pressAlpha")
    graphicsLayer {
        scaleX = scale
        scaleY = scale
        this.alpha = alpha
    }
}

/** 左右对称边距：避开挖孔与系统栏后至少 竖屏 20 / 横屏 32 */
@Composable
private fun sideInset(portrait: Boolean): Dp {
    val bars = WindowInsets.systemBars.asPaddingValues()
    val cutout = WindowInsets.displayCutout.asPaddingValues()
    val edge = maxOf(
        maxOf(bars.calculateLeftPadding(LayoutDirection.Ltr), bars.calculateRightPadding(LayoutDirection.Ltr)),
        maxOf(cutout.calculateLeftPadding(LayoutDirection.Ltr), cutout.calculateRightPadding(LayoutDirection.Ltr)),
    )
    return maxOf(if (edge > 0.dp) edge + 12.dp else 0.dp, if (portrait) 20.dp else 32.dp)
}
