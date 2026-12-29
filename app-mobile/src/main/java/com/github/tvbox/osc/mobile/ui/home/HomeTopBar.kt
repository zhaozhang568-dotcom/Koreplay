@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.github.tvbox.osc.mobile.ui.home

import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import coil3.compose.SubcomposeAsyncImage
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.modern.ModernIcons
import com.github.tvbox.osc.mobile.ui.wallpaper.wallpaperSurface

/** 顶栏高度，不含状态栏 */
val TopBarHeight = 56.dp

/** 顶栏：接口入口 + 站源名 + 推送/搜索/历史/收藏。 */
@Composable
fun HomeTopBar(
    sourceName: String,
    logoUrl: String,
    onLogoClick: () -> Unit,
    onLogoLongClick: () -> Unit,
    onTitleClick: () -> Unit,
    onSearch: () -> Unit,
    onPush: () -> Unit,
    onHistory: () -> Unit = {},
    onFavorite: () -> Unit = {},
    height: Dp = TopBarHeight,
) {
    // TV 下顶栏紧凑：外层已留安全边距，这里不再叠加左右边距，图标字号一并缩小
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val floatingPush by HomePushPreferences.floating.collectAsStateWithLifecycle()
    Row(
        Modifier
            .fillMaxWidth()
            .background(wallpaperSurface(scheme.surface))
            .windowInsetsPadding(WindowInsets.statusBarsIgnoringVisibility)
            .height(height)
            .padding(horizontal = if (tvMode) 0.dp else 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hasLogo = logoUrl.isNotBlank()
        Box(
            Modifier
                .size(if (tvMode) 28.dp else 32.dp)
                .clip(RoundedCornerShape(8.dp))
                .then(if (hasLogo) Modifier else Modifier.background(scheme.primaryContainer))
                .combinedClickable(
                    onClick = onLogoClick,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLogoLongClick()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (hasLogo) {
                SubcomposeAsyncImage(
                    // 32dp 的容器很小，动图 logo 按 120px 解码，避免被降采样成静态单帧
                    model = rememberPicModel(logoUrl, sizePx = 120),
                    contentDescription = "接口配置",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                    loading = { },
                    error = {
                        Icon(
                            Icons.Rounded.LiveTv,
                            contentDescription = "接口配置",
                            tint = scheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                )
            } else {
                Icon(
                    Icons.Rounded.LiveTv,
                    contentDescription = "接口配置",
                    tint = scheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier
                .weight(1f)
                // 站名长按强制刷新接口：不依赖主题图标，换主题也在；点按仍是换源
                .combinedClickable(
                    onClick = onTitleClick,
                    onLongClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLogoLongClick()
                    },
                ),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = sourceName.ifBlank { "T4" },
                style = MaterialTheme.typography.titleMedium,
                fontSize = if (tvMode) 14.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.basicMarquee(velocity = 30.dp),
            )
        }
        if (!floatingPush) {
        Icon(
            ModernIcons.Push,
            contentDescription = "推送",
            tint = scheme.onSurfaceVariant,
            modifier = Modifier
                .size(if (tvMode) 20.dp else 24.dp)
                .clickable(onClick = onPush),
        )
        Spacer(Modifier.width(if (tvMode) 12.dp else 16.dp))
        }
        Icon(
            Icons.Rounded.Search,
            contentDescription = "搜索",
            tint = scheme.onSurfaceVariant,
            modifier = Modifier
                .size(if (tvMode) 20.dp else 24.dp)
                .clickable(onClick = onSearch),
        )
        Spacer(Modifier.width(if (tvMode) 12.dp else 16.dp))
        Icon(
            Icons.Outlined.History,
            contentDescription = "播放历史",
            tint = scheme.onSurfaceVariant,
            modifier = Modifier
                .size(if (tvMode) 20.dp else 24.dp)
                .clickable(onClick = onHistory),
        )
        Spacer(Modifier.width(if (tvMode) 12.dp else 16.dp))
        Icon(
            Icons.Outlined.FavoriteBorder,
            contentDescription = "我的收藏",
            tint = scheme.onSurfaceVariant,
            modifier = Modifier
                .size(if (tvMode) 20.dp else 24.dp)
                .clickable(onClick = onFavorite),
        )
        Spacer(Modifier.width(4.dp))
    }
}

/** 分类栏右侧的图标按钮，保持 24x32 的点击区 */
@Composable
fun BarIcon(
    icon: ImageVector,
    contentDescription: String?,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    size: Dp = 20.dp,
) {
    Box(
        Modifier
            .size(width = 24.dp, height = 32.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(size))
    }
}
