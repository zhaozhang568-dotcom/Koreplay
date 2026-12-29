package com.github.tvbox.osc.mobile.ui.wallpaper

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconPriority
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

/**
 * 壁纸背景容器：未启用时使用普通主题底色；
 * 启用且有效时叠加壁纸层（不透明度/模糊）、深色遮罩和内容层。
 * 内容层的 MaterialTheme 覆写为壁纸配色：文字/图标深浅随 textMode 切换，卡片容器透明，描边使用 outlineVariant。
 * [hazeState] 传入时壁纸层注册为 Haze 源，使玻璃组件能采样壁纸。
 */
@Composable
fun WallpaperBackground(
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val state by WallpaperStore.state.collectAsStateWithLifecycle()
    val scheme = MaterialTheme.colorScheme

    if (!state.isActive) {
        Box(modifier.background(scheme.background), content = content)
        return
    }

    // 有壁纸时状态栏/导航栏图标深浅随文字模式
    SystemBarIconClaim(
        lightStatusIcons = state.useLightText,
        lightNavigationIcons = state.useLightText,
        priority = SystemBarIconPriority.Wallpaper,
    )

    Box(modifier) {
        // 加载中/图片缺失时的底色兜底
        Box(Modifier.matchParentSize().background(scheme.background))
        Box(
            Modifier
                .matchParentSize()
                .alpha(state.opacity)
                .then(if (hazeState != null) Modifier.hazeSource(hazeState) else Modifier),
        ) {
            WallpaperLayer(state)
        }
        if (state.darkOverlay > 0f) {
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = state.darkOverlay)))
        }
        CompositionLocalProvider(
            LocalWallpaperBaseScheme provides scheme,
            LocalContentColor provides state.textColor(),
        ) {
            MaterialTheme(
                colorScheme = wallpaperScheme(
                    base = scheme,
                    text = state.textColor(),
                    secondary = state.secondaryTextColor(),
                    border = state.borderColor(),
                ),
            ) {
                content()
            }
        }
    }
}

/** 当前壁纸图层：渐变色 / 本地文件 / 网络缓存文件（无缓存时回退在线加载）。 */
@Composable
private fun WallpaperLayer(state: WallpaperState, fit: ContentScale = ContentScale.Crop) {
    when (state.type) {
        WallpaperType.GRADIENT -> Box(
            Modifier.fillMaxSize().drawBehind { drawRect(state.gradientBrush(size)) },
        )
        WallpaperType.LOCAL -> WallpaperImage(
            path = state.localPath,
            blur = state.blur,
            fit = fit,
        )
        WallpaperType.NETWORK -> {
            val cached = state.cachedNetworkPath
            if (cached.isNotEmpty() && remember(cached) { java.io.File(cached).exists() }) {
                WallpaperImage(path = cached, blur = state.blur, fit = fit)
            } else {
                NetworkWallpaperImage(url = state.networkUrl, blur = state.blur, fit = fit)
            }
        }
    }
}

@Composable
private fun WallpaperImage(path: String, blur: Float, fit: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val model = remember(path, context) {
        ImageRequest.Builder(context).data(java.io.File(path)).crossfade(180).build()
    }
    val isTv = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    if (isTv) {
        // TV 大屏：竖图不拉伸变形，模糊铺满打底 + 原图完整居中；横图本地壁纸正好铺满
        Box(Modifier.fillMaxSize()) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(32.dp).alpha(0.55f),
            )
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().then(if (blur > 0f) Modifier.blur(blur.dp) else Modifier),
            )
        }
        return
    }
    val imageModifier = if (blur > 0f) Modifier.fillMaxSize().blur(blur.dp) else Modifier.fillMaxSize()
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = fit,
        modifier = imageModifier,
    )
}

@Composable
private fun NetworkWallpaperImage(url: String, blur: Float, fit: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val model = remember(url, context) {
        val builder = ImageRequest.Builder(context).data(url).crossfade(180)
        val headers = WallpaperLibraryApi.getImageHeaders(url)
        builder.httpHeaders(
            NetworkHeaders.Builder().apply { headers.forEach { (k, v) -> set(k, v) } }.build(),
        )
        builder.build()
    }
    val isTv = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    if (isTv) {
        Box(Modifier.fillMaxSize()) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(32.dp).alpha(0.55f),
            )
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().then(if (blur > 0f) Modifier.blur(blur.dp) else Modifier),
            )
        }
        return
    }
    val imageModifier = if (blur > 0f) Modifier.fillMaxSize().blur(blur.dp) else Modifier.fillMaxSize()
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = fit,
        modifier = imageModifier,
    )
}

/**
 * 壁纸主题覆写：内容区 surface 全系透明，卡片浮在壁纸上，靠 outlineVariant 细描边分层，文字/图标随深浅切换。
 * 弹窗/输入框等需要实底的组件用 [BaseThemeOverlay] 恢复原主题。
 */
private fun wallpaperScheme(
    base: ColorScheme,
    text: Color,
    secondary: Color,
    border: Color,
): ColorScheme {
    // 关键：用 base 色 copy(alpha=0) 而不是 Color.Transparent——Transparent 的 RGB 是纯黑，
    // 业务代码里大量 surface.copy(alpha=0.9f) 会泄出半透明黑块；保留原 RGB 则浅色主题
    // 下自动呈白玻璃，深色主题呈黑玻璃。
    return base.copy(
        background = base.background.copy(alpha = 0f),
        onBackground = text,
        onSurface = text,
        surfaceTint = Color.Transparent,
        surface = base.surface.copy(alpha = 0f),
        surfaceVariant = base.surfaceVariant.copy(alpha = 0f),
        surfaceContainerLow = base.surfaceContainerLow.copy(alpha = 0f),
        surfaceContainer = base.surfaceContainer.copy(alpha = 0f),
        surfaceContainerHigh = base.surfaceContainerHigh.copy(alpha = 0f),
        surfaceContainerHighest = base.surfaceContainerHighest.copy(alpha = 0f),
        onSurfaceVariant = secondary,
        outline = border,
        outlineVariant = border,
    )
}

/** 壁纸激活时保存的原主题（弹窗/输入框恢复实底用）；null=当前已在原主题 */
val LocalWallpaperBaseScheme = androidx.compose.runtime.staticCompositionLocalOf<ColorScheme?> { null }

/**
 * 恢复壁纸外的原主题：弹窗/输入框等需要实底可读的组件包这层；
 * 无壁纸时原样透传。
 */
@Composable
fun BaseThemeOverlay(content: @Composable () -> Unit) {
    val base = LocalWallpaperBaseScheme.current ?: run {
        content()
        return
    }
    CompositionLocalProvider(LocalWallpaperBaseScheme provides null) {
        MaterialTheme(colorScheme = base) {
            CompositionLocalProvider(LocalContentColor provides base.onSurface) {
                content()
            }
        }
    }
}

// ──────── 取色辅助（供显式打补丁的组件使用） ────────

/** 页面级底色：有壁纸时透明 */
@Composable
fun wallpaperSurface(fallback: Color): Color {
    val state by WallpaperStore.state.collectAsStateWithLifecycle()
    return if (state.isActive) Color.Transparent else fallback
}

/** 卡片描边：有壁纸时按深浅切白/黑细边，无壁纸时无边 */
@Composable
fun wallpaperCardBorder(): Color {
    val state by WallpaperStore.state.collectAsStateWithLifecycle()
    return if (state.isActive) state.cardBorderColor() else Color.Transparent
}
