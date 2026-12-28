package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.animation.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.ui.player.MediaScrubber
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconClaim

/** 让阅读菜单跟随纸张，而不受应用壁纸或系统昼夜模式影响。 */
@Composable
internal fun ReaderTheme(paper: Color, ink: Color, accent: Color, content: @Composable () -> Unit) {
    val dark = paper.luminance() < .3f
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val panel = androidx.compose.ui.graphics.lerp(paper, Color.White, if (dark) .04f else .44f)
    MaterialTheme(
        colorScheme = base.copy(
            primary = accent, onPrimary = if (dark) Color(0xFF141619) else Color.White,
            surface = panel, onSurface = ink, onSurfaceVariant = ink.copy(alpha = .68f),
            surfaceVariant = ink.copy(alpha = .075f), outlineVariant = ink.copy(alpha = .11f),
        ),
        content = content,
    )
}

/** 工具栏覆盖在稳定的正文视口上，显示和隐藏不会改变阅读进度。 */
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
    SystemBarIconClaim(lightIcons = scheme.surface.luminance() < .3f)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 520.dp && maxWidth > maxHeight
        val compact = maxHeight < 500.dp
        val sides = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        AnimatedVisibility(
            visible, Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it },
        ) {
            Surface(color = scheme.surface, shadowElevation = 2.dp) {
                Box(Modifier.fillMaxWidth().statusBarsPadding().windowInsetsPadding(sides), Alignment.Center) {
                    Row(
                        Modifier.widthIn(max = 1060.dp).fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = if (compact) 0.dp else 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回") }
                        Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                            Text(title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!compact && subtitle.isNotBlank()) {
                                Text(subtitle, color = scheme.onSurfaceVariant, fontSize = 12.sp,
                                    lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (compact && chapterCount > 0) {
                            Text("${chapterIndex + 1} / $chapterCount", fontSize = 12.sp,
                                color = scheme.onSurfaceVariant, modifier = Modifier.padding(end = 10.dp))
                        }
                        IconButton(onClick = onDownload) { Icon(Icons.Outlined.FileDownload, "下载") }
                        IconButton(onClick = onBookmark) {
                            Icon(if (onShelf) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                if (onShelf) "移出书架" else "加入书架",
                                tint = if (onShelf) scheme.primary else scheme.onSurface)
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible, Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it }, exit = fadeOut() + slideOutVertically { it },
        ) {
            Surface(color = scheme.surface, shadowElevation = 8.dp) {
                Box(Modifier.fillMaxWidth().navigationBarsPadding().windowInsetsPadding(sides), Alignment.Center) {
                    Column(Modifier.widthIn(max = if (wide) 1000.dp else 640.dp).fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = if (compact) 2.dp else 7.dp)) {
                        extra()
                        val navigator: @Composable (Modifier) -> Unit = { modifier ->
                            Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                                val prev = "上一$unit"
                                val next = "下一$unit"
                                if (wide) {
                                    IconButton({ onChapter(-1) }, enabled = chapterIndex > 0) {
                                        Icon(Icons.Outlined.ChevronLeft, prev)
                                    }
                                } else {
                                    TextButton({ onChapter(-1) }, enabled = chapterIndex > 0,
                                        contentPadding = PaddingValues(4.dp)) { Text(prev) }
                                }
                                key(chapterIndex) {
                                    var preview by remember { mutableStateOf<Float?>(null) }
                                    val fraction = progress()
                                    MediaScrubber(fraction, "本${unit}进度", scheme.primary, canSeek, Modifier.weight(1f),
                                        onPreview = { preview = it }, onCommit = onSeek)
                                    Text(progressText(preview ?: fraction), fontSize = 12.sp,
                                        color = if (preview != null) scheme.primary else scheme.onSurfaceVariant,
                                        maxLines = 1, modifier = Modifier.padding(horizontal = 5.dp))
                                }
                                if (wide) {
                                    IconButton({ onChapter(1) }, enabled = chapterIndex + 1 < chapterCount) {
                                        Icon(Icons.Outlined.ChevronRight, next)
                                    }
                                } else {
                                    TextButton({ onChapter(1) }, enabled = chapterIndex + 1 < chapterCount,
                                        contentPadding = PaddingValues(4.dp)) { Text(next) }
                                }
                            }
                        }
                        if (wide) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                navigator(Modifier.weight(1f))
                                VerticalDivider(Modifier.padding(horizontal = 12.dp).height(26.dp))
                                Row(Modifier.weight(1f), content = actions)
                            }
                        } else {
                            navigator(Modifier.fillMaxWidth())
                            Row(Modifier.fillMaxWidth(), content = actions)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RowScope.ReaderAction(icon: ImageVector, label: String, active: Boolean = false, onClick: () -> Unit) {
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
        .heightIn(min = 52.dp).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(23.dp))
        Text(label, fontSize = 12.sp, lineHeight = 17.sp, color = tint, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
    }
}
