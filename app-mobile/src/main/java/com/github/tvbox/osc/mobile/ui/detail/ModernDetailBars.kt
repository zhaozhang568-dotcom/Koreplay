package com.github.tvbox.osc.mobile.ui.detail

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import com.github.tvbox.osc.mobile.ui.modern.horizontalFadingEdges
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.DetailInfo
import com.github.tvbox.osc.mobile.ui.modern.ModernHeart
import com.github.tvbox.osc.mobile.ui.modern.ModernIconButton
import com.github.tvbox.osc.mobile.ui.modern.ModernIcons
import com.github.tvbox.osc.mobile.ui.modern.modernPalette
import com.github.tvbox.osc.mobile.ui.player.CinemaIcons
import com.github.tvbox.osc.mobile.ui.theme.LocalAccentTones

/** 页签文字行高；下面 3 的下划线 + 5 留白，总高 44 与经典一致 */
private val TabTextRow = 36.dp

/**
 * 现代详情页页签：文字页签 + 弹性下划线，右侧弹幕搜索/弹幕开关/收藏收进一枚胶囊。
 * 高度与经典一致（44），播放器下缘与面板锚点不受影响。
 * 选中/未选中同字重（这台设备 CJK 粗体基线会跳），靠颜色和下划线区分。
 */
@Composable
internal fun ModernDetailTabRow(
    tabs: List<String>,
    immersive: Boolean,
    selected: Int,
    onSelect: (Int) -> Unit,
    danmakuOn: Boolean,
    onToggleDanmaku: () -> Unit,
    onDanmakuSearch: () -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    onDownload: (() -> Unit)? = null,
) {
    val palette = modernPalette()
    val accent = if (immersive) LocalAccentTones.current.dark else palette.accent
    val active = if (immersive) Color.White else palette.label
    val idle = if (immersive) Color.White.copy(alpha = 0.58f) else palette.secondary
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(
                if (immersive) Brush.verticalGradient(listOf(Color(0xE60E1116), Color(0x990E1116), Color(0x330E1116)))
                else Brush.verticalGradient(listOf(palette.canvas, palette.canvas)),
            )
            // 首个页签文字落在 16 的页面边距上（8 + 页签内边距 8），胶囊右缘也是 16
            .padding(start = 8.dp, end = 16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // 页签多时横滑，右端渐隐，不会被右侧胶囊硬切
        LazyRow(
            Modifier.weight(1f).horizontalFadingEdges(start = 0.dp, end = 18.dp),
            contentPadding = PaddingValues(end = 14.dp),
        ) {
            items(tabs.size) { index ->
                val on = index == selected
                val color by animateColorAsState(if (on) active else idle, tween(180), label = "detailTabColor")
                val bar by animateDpAsState(
                    if (on) 14.dp else 0.dp,
                    spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow),
                    label = "detailTabBar",
                )
                Column(
                    Modifier
                        .testTag("detailTab$index")
                        .selectable(selected = on, role = Role.Tab, onClick = { onSelect(index) })
                        .padding(horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.height(TabTextRow), contentAlignment = Alignment.Center) {
                        Text(tabs[index], color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                    Box(
                        Modifier
                            .width(bar)
                            .height(3.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(accent),
                    )
                }
            }
        }
        // 胶囊中心对齐页签文字中心（文字行 36 高），而不是整条 44
        Box(Modifier.height(TabTextRow), contentAlignment = Alignment.Center) {
            Row(
                Modifier
                    .height(30.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (immersive) Color.White.copy(alpha = 0.12f) else palette.fill)
                    .padding(horizontal = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tint = if (immersive) Color.White.copy(alpha = 0.88f) else palette.label
                ModernIconButton(ModernIcons.DanmakuSearch, "弹幕搜索", onClick = onDanmakuSearch, size = 30.dp, iconSize = 17.dp, tint = tint, filled = false)
                ModernIconButton(
                    if (danmakuOn) CinemaIcons.DanmakuOn else CinemaIcons.DanmakuOff,
                    if (danmakuOn) "关闭弹幕" else "开启弹幕",
                    onClick = onToggleDanmaku,
                    size = 30.dp,
                    iconSize = 17.dp,
                    tint = if (danmakuOn) accent else tint,
                    filled = false,
                )
                if (onDownload != null) Box(Modifier.size(30.dp).clickable { onDownload() }, contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(Icons.Rounded.Download, "下载当前集", tint = tint, modifier = Modifier.size(17.dp))
                }
                FavoriteHeart(isFavorite, tint, onToggleFavorite)
            }
        }
    }
}

/** 收藏爱心：点亮时弹一下 */
@Composable
private fun FavoriteHeart(on: Boolean, idleTint: Color, onClick: () -> Unit) {
    val scale = remember { Animatable(1f) }
    val first = remember { booleanArrayOf(true) }
    LaunchedEffect(on) {
        if (first[0]) {
            first[0] = false
            return@LaunchedEffect
        }
        if (on) {
            scale.snapTo(0.6f)
            scale.animateTo(1f, spring(dampingRatio = 0.38f, stiffness = Spring.StiffnessMedium))
        }
    }
    ModernIconButton(
        if (on) ModernIcons.HeartFill else ModernIcons.Heart,
        if (on) "取消收藏" else "收藏",
        onClick = onClick,
        modifier = Modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
        size = 30.dp,
        iconSize = 17.dp,
        tint = if (on) ModernHeart else idleTint,
        filled = false,
    )
}
