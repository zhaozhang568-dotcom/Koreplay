package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.player.MediaScrubber
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim

/** 让阅读菜单跟随纸张或暗黑画幅，使用实色混合保证高对比度，不出现半透明发灰或糊底。 */
@Composable
internal fun ReaderTheme(paper: Color, ink: Color, accent: Color, content: @Composable () -> Unit) {
    val dark = paper.luminance() < 0.30f
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val panel = if (dark) {
        lerp(paper, Color(0xFF23252F), 0.42f)
    } else {
        lerp(paper, Color.White, 0.58f)
    }
    val surfaceVar = lerp(panel, ink, if (dark) 0.10f else 0.065f)
    val outlineVar = lerp(panel, ink, if (dark) 0.22f else 0.14f)
    val subInk = lerp(panel, ink, if (dark) 0.72f else 0.62f)
    val onAccent = if (accent.luminance() > 0.52f) Color(0xFF141619) else Color.White
    MaterialTheme(
        colorScheme = base.copy(
            primary = accent,
            onPrimary = onAccent,
            background = paper,
            onBackground = ink,
            surface = panel,
            onSurface = ink,
            onSurfaceVariant = subInk,
            surfaceVariant = surfaceVar,
            outlineVariant = outlineVar,
        ),
        content = content,
    )
}

/**
 * 沉浸式阅读器悬浮顶/底工具栏（微信读书 × 哔哩哔哩漫画 级细节）：
 * - 显隐带有细腻滑动淡入淡出，不影响正文视口与阅读进度
 * - 竖屏采用通透面板 + 精雕章节滑块；横屏自动合并为超紧凑单行底座，保留最大阅读视野
 */
@Composable
internal fun ReaderControls(
    visible: Boolean,
    title: String,
    subtitle: String,
    chapterIndex: Int,
    chapterCount: Int,
    unit: String,
    onShelf: Boolean,
    onBack: () -> Unit,
    onBookmark: () -> Unit,
    onDownload: () -> Unit,
    onChapter: (Int) -> Unit,
    progress: () -> Float,
    canSeek: Boolean,
    progressText: (Float) -> String,
    onSeek: (Float) -> Unit,
    extra: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.30f
    SystemBarIconClaim(lightIcons = dark)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 540.dp && maxWidth > maxHeight
        val compact = maxHeight < 480.dp
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        val panelBg = scheme.surface.copy(alpha = if (dark) 0.94f else 0.96f)

        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { -it },
        ) {
            Surface(color = panelBg, shadowElevation = if (dark) 4.dp else 3.dp) {
                Column {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .windowInsetsPadding(sides),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(
                            Modifier
                                .widthIn(max = 1080.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = if (compact) 2.dp else 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(onClick = onBack) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = scheme.onSurface)
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                                Text(
                                    text = title,
                                    fontSize = 16.sp,
                                    lineHeight = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = scheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!compact && subtitle.isNotBlank()) {
                                    Text(
                                        text = subtitle,
                                        color = scheme.onSurfaceVariant,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (compact && chapterCount > 0) {
                                Box(
                                    Modifier
                                        .padding(end = 8.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(scheme.surfaceVariant)
                                        .padding(horizontal = 10.dp, vertical = 4.dp),
                                ) {
                                    Text(
                                        text = "${chapterIndex + 1} / $chapterCount",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = scheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(onClick = onDownload) {
                                Icon(Icons.Outlined.FileDownload, "离线下载", tint = scheme.onSurface)
                            }
                            IconButton(onClick = onBookmark) {
                                Icon(
                                    imageVector = if (onShelf) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = if (onShelf) "移出书架" else "加入书架",
                                    tint = if (onShelf) scheme.primary else scheme.onSurface,
                                )
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant)
                }
            }
        }

        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it },
            exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it },
        ) {
            Surface(color = panelBg, shadowElevation = 10.dp) {
                Column {
                    HorizontalDivider(thickness = 0.5.dp, color = scheme.outlineVariant)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .windowInsetsPadding(sides),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            Modifier
                                .widthIn(max = if (wide) 1040.dp else 640.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = if (compact) 4.dp else 8.dp),
                        ) {
                            extra()
                            val navigator: @Composable (Modifier) -> Unit = { modifier ->
                                Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                                    val prev = "上一$unit"
                                    val next = "下一$unit"
                                    if (wide) {
                                        IconButton(
                                            onClick = { onChapter(-1) },
                                            enabled = chapterIndex > 0,
                                            modifier = Modifier.size(38.dp),
                                        ) {
                                            Icon(Icons.Rounded.ChevronLeft, prev)
                                        }
                                    } else {
                                        TextButton(
                                            onClick = { onChapter(-1) },
                                            enabled = chapterIndex > 0,
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                        ) {
                                            Text(prev, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                    key(chapterIndex) {
                                        var preview by remember { mutableStateOf<Float?>(null) }
                                        val fraction = progress()
                                        MediaScrubber(
                                            value = fraction,
                                            label = "本${unit}进度",
                                            color = scheme.primary,
                                            enabled = canSeek,
                                            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                                            onPreview = { preview = it },
                                            onCommit = onSeek,
                                        )
                                        Box(
                                            Modifier
                                                .clip(RoundedCornerShape(50))
                                                .background(
                                                    if (preview != null) scheme.primary.copy(alpha = 0.16f)
                                                    else scheme.surfaceVariant,
                                                )
                                                .padding(horizontal = 8.dp, vertical = 3.dp),
                                        ) {
                                            Text(
                                                text = progressText(preview ?: fraction),
                                                fontSize = 11.5.sp,
                                                fontWeight = if (preview != null) FontWeight.Bold else FontWeight.Medium,
                                                color = if (preview != null) scheme.primary else scheme.onSurfaceVariant,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    if (wide) {
                                        IconButton(
                                            onClick = { onChapter(1) },
                                            enabled = chapterIndex + 1 < chapterCount,
                                            modifier = Modifier.size(38.dp),
                                        ) {
                                            Icon(Icons.Rounded.ChevronRight, next)
                                        }
                                    } else {
                                        TextButton(
                                            onClick = { onChapter(1) },
                                            enabled = chapterIndex + 1 < chapterCount,
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                                        ) {
                                            Text(next, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }
                            }

                            if (wide) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    navigator(Modifier.weight(1.05f))
                                    VerticalDivider(
                                        Modifier.padding(horizontal = 12.dp).height(24.dp),
                                        color = scheme.outlineVariant,
                                    )
                                    Row(Modifier.weight(0.95f), content = actions)
                                }
                            } else {
                                navigator(Modifier.fillMaxWidth())
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 2.dp),
                                    content = actions,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RowScope.ReaderAction(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tint = if (active) scheme.primary else scheme.onSurface
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(14.dp))
            .background(if (active) scheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick)
            .heightIn(min = 50.dp)
            .padding(vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
        Text(
            text = label,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}
