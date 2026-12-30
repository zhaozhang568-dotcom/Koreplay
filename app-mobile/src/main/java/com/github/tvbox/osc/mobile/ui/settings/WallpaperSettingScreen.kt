package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.ImageNotSupported
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.wallpaper.GradientDirection
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperHistoryItem
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperPresets
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperType
import java.io.File
import kotlinx.coroutines.launch

/**
 * 壁纸设置页：
 * 启用开关 / 壁纸库入口 / 历史壁纸 / 类型选择（本地·网络·渐变）/ 效果调整 / 文字颜色模式。
 * 本页无壁纸背景，固定主题色；组件来自 SettingsKit。
 */
@Composable
fun WallpaperSettingScreen(
    onBack: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by WallpaperStore.state.collectAsStateWithLifecycle()

    var showClearHistory by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<WallpaperHistoryItem?>(null) }
    var urlInput by remember(state.networkUrl) { mutableStateOf(state.networkUrl) }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = WallpaperStore.setLocalImage(context, uri)
                Toast.makeText(context, if (ok) "已设置壁纸" else "选择图片失败", Toast.LENGTH_SHORT).show()
            }
        }
    }

    SettingsPage(
        title = "壁纸背景",
        onBack = onBack,
        actions = {
            SettingsTopAction("重置", onClick = {
                WallpaperStore.resetToDefault()
                Toast.makeText(context, "已重置为默认设置", Toast.LENGTH_SHORT).show()
            })
        },
    ) {
        SettingsGroup(footer = "开启后首页、设置和各配置页铺上壁纸；本页固定使用主题底色，方便调整。") {
            SettingsSwitchRow(
                title = "启用壁纸背景",
                modifier = Modifier.settingsSearchAnchor(
                    null,
                    if (state.enabled) emptySet() else wallpaperTypeOptions.values.flatten().toSet() + wallpaperEffectOptions + "壁纸来源",
                ),
                icon = Icons.Rounded.Wallpaper,
                iconColor = SettingsTint.Indigo,
                checked = state.enabled,
                onCheckedChange = { WallpaperStore.setEnabled(it) },
            )
            SettingsRow(
                title = "壁纸库",
                icon = Icons.Rounded.PhotoLibrary,
                iconColor = SettingsTint.Pink,
                subtitle = "精选、AI 绘画、电脑壁纸等在线壁纸，点一下设为背景",
                onClick = onOpenLibrary,
                divider = false,
            )
        }

        SettingsGroup(
            "详情页",
            footer = "和开了 TMDB 之后的沉浸详情同一套版式，只是背景图换成详情页封面；启用壁纸时让位给壁纸。",
        ) {
            SettingsSwitchRow(
                title = "沉浸式详情",
                icon = Icons.Rounded.PhotoLibrary,
                iconColor = SettingsTint.Teal,
                subtitle = "详情页铺满封面大图 + 暗色玻璃版式，不用开 TMDB",
                checked = com.github.tvbox.osc.mobile.ui.detail.DetailBackgroundPrefs.immersive,
                onCheckedChange = { com.github.tvbox.osc.mobile.ui.detail.DetailBackgroundPrefs.immersive = it },
                divider = false,
            )
        }

        if (state.history.isNotEmpty()) {
            SettingsGroup(
                "历史壁纸",
                action = "清空",
                onAction = { showClearHistory = true },
                footer = "点击切换，长按删除",
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    state.history.forEach { item ->
                        HistoryThumb(
                            item = item,
                            isCurrent = isCurrentWallpaper(state, item),
                            onTap = {
                                WallpaperStore.switchToHistoryItem(item)
                                Toast.makeText(context, "已切换壁纸", Toast.LENGTH_SHORT).show()
                            },
                            onLongPress = { deleteTarget = item },
                        )
                    }
                }
            }
        }

        if (state.enabled) {
            SettingsGroup(
                "壁纸来源",
                modifier = Modifier.settingsSearchAnchor(
                    null,
                    wallpaperTypeOptions.filterKeys { it != state.type.label }.values.flatten().toSet(),
                ),
            ) {
                SettingsBlock(divider = false) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        WallpaperType.entries.forEach { type ->
                            TypeChip(
                                type = type,
                                selected = state.type == type,
                                modifier = Modifier.weight(1f),
                                onClick = { WallpaperStore.setType(type) },
                            )
                        }
                    }
                }
            }

            when (state.type) {
                WallpaperType.LOCAL -> SettingsGroup("本地图片") {
                    if (state.localPath.isNotEmpty()) {
                        CurrentImageRow(
                            model = File(state.localPath).takeIf { it.exists() },
                            title = state.localPath.substringAfterLast('/'),
                            subtitle = "本地文件",
                            onClear = { WallpaperStore.resetLocalPath() },
                        )
                    }
                    SettingsBlock(divider = false) {
                        SettingsSecondaryButton(
                            text = if (state.localPath.isEmpty()) "选择图片" else "更换图片",
                            icon = Icons.Rounded.AddPhotoAlternate,
                            onClick = { pickImage.launch("image/*") },
                            modifier = Modifier.fillMaxWidth().settingsSearchAnchor(if (state.localPath.isNotEmpty()) "选择图片" else null),
                        )
                    }
                }

                WallpaperType.NETWORK -> SettingsGroup("网络图片") {
                    if (state.cachedNetworkPath.isNotEmpty() && File(state.cachedNetworkPath).exists()) {
                        CurrentImageRow(
                            model = File(state.cachedNetworkPath),
                            title = "已缓存",
                            subtitle = state.networkUrl,
                            onClear = {
                                urlInput = ""
                                WallpaperStore.resetNetworkUrl()
                            },
                        )
                    }
                    SettingsBlock(title = "图片地址") {
                        SettingsTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            placeholder = "输入图片 URL",
                            leadingIcon = { Icon(Icons.Rounded.Link, null, modifier = Modifier.size(18.dp)) },
                            trailingIcon = {
                                if (state.isDownloading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    IconButton(onClick = {
                                        val url = urlInput.trim()
                                        if (url.isNotEmpty()) {
                                            scope.launch {
                                                WallpaperStore.setNetworkUrl(context, url)
                                                Toast.makeText(context, "已设置壁纸", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }) {
                                        Icon(Icons.Rounded.Check, "应用", modifier = Modifier.size(20.dp))
                                    }
                                }
                            },
                        )
                    }
                    SettingsBlock(title = "预设壁纸", divider = false) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WallpaperPresets.networkWallpapers.forEach { preset ->
                                SettingsChip(
                                    label = preset.name,
                                    selected = state.networkUrl == preset.url,
                                    onClick = {
                                        scope.launch {
                                            WallpaperStore.setNetworkUrl(context, preset.url, preset.name)
                                            urlInput = preset.url
                                            Toast.makeText(context, "已选择: ${preset.name}", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                WallpaperType.GRADIENT -> SettingsGroup("渐变色") {
                    SettingsBlock(title = "渐变方向") {
                        SettingsChoices(
                            options = GradientDirection.entries.map { it to it.label },
                            selected = state.gradientDirection,
                            onSelect = { WallpaperStore.setGradientDirection(it) },
                            columns = 2,
                        )
                    }
                    SettingsBlock(title = "预设渐变", divider = false) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WallpaperPresets.gradients.forEach { preset ->
                                val selected = state.gradientColors == preset.colors
                                Box(
                                    Modifier
                                        .width(80.dp)
                                        .height(60.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            Brush.linearGradient(
                                                0f to preset.colors[0],
                                                0.5f to preset.colors[1],
                                                1f to preset.colors[2],
                                            ),
                                        )
                                        .then(
                                            if (selected) {
                                                Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable {
                                            WallpaperStore.setGradientColors(preset.colors)
                                            Toast.makeText(context, "已选择: ${preset.name}", Toast.LENGTH_SHORT).show()
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        preset.name,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            SettingsGroup("效果") {
                SettingsBlock {
                    SettingsSlider(
                        title = "壁纸不透明度",
                        valueLabel = "${(state.opacity * 100).toInt()}%",
                        value = state.opacity,
                        range = 0.1f..1.0f,
                        steps = 8,
                        onValueChange = { WallpaperStore.setOpacity(it) },
                    )
                    SettingsSlider(
                        title = "模糊程度",
                        valueLabel = state.blur.toInt().toString(),
                        value = state.blur,
                        range = 0f..30f,
                        steps = 29,
                        onValueChange = { WallpaperStore.setBlur(it) },
                    )
                    SettingsSlider(
                        title = "深色遮罩",
                        valueLabel = "${(state.darkOverlay * 100).toInt()}%",
                        value = state.darkOverlay,
                        range = 0f..0.8f,
                        steps = 7,
                        onValueChange = { WallpaperStore.setDarkOverlay(it) },
                    )
                }
                SettingsBlock(
                    title = "文字颜色",
                    hint = if (state.textMode == 0) "适合深色壁纸，文字和图标显示为白色" else "适合浅色壁纸，文字和图标显示为黑色",
                    divider = false,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextModeChip(
                            label = "浅色文字",
                            avatarBg = Color.Black.copy(alpha = 0.87f),
                            avatarFg = Color.White,
                            selected = state.textMode == 0,
                            onClick = { WallpaperStore.setTextMode(0) },
                            modifier = Modifier.weight(1f),
                        )
                        TextModeChip(
                            label = "深色文字",
                            avatarBg = Color(0xFFE0E0E0),
                            avatarFg = Color.Black.copy(alpha = 0.87f),
                            selected = state.textMode == 1,
                            onClick = { WallpaperStore.setTextMode(1) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }

    // 清空历史确认
    if (showClearHistory) {
        AlertDialog(
            onDismissRequest = { showClearHistory = false },
            containerColor = scheme.surface,
            title = { Text("清空历史", color = scheme.onSurface) },
            text = { Text("确定要清空所有历史壁纸吗？", color = scheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = {
                    WallpaperStore.clearHistory()
                    showClearHistory = false
                    Toast.makeText(context, "已清空历史", Toast.LENGTH_SHORT).show()
                }) { Text("确定", color = scheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistory = false }) { Text("取消") }
            },
        )
    }

    // 删除单条历史确认
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = scheme.surface,
            title = { Text("删除壁纸", color = scheme.onSurface) },
            text = { Text("确定要删除\"${target.name ?: "壁纸"}\"吗？", color = scheme.onSurfaceVariant) },
            confirmButton = {
                TextButton(onClick = {
                    WallpaperStore.removeHistoryItem(target)
                    deleteTarget = null
                    Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                }) { Text("删除", color = scheme.primary) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("取消") }
            },
        )
    }
}

/** 当前历史项是否是正在使用的壁纸 */
private fun isCurrentWallpaper(
    state: com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState,
    item: WallpaperHistoryItem,
): Boolean {
    if (!state.enabled) return false
    if (state.type != item.typeName) return false
    return when (item.typeName) {
        WallpaperType.LOCAL -> state.localPath == item.path
        WallpaperType.NETWORK -> state.cachedNetworkPath == item.path || state.networkUrl == item.originalUrl
        WallpaperType.GRADIENT -> false
    }
}

@Composable
private fun HistoryThumb(
    item: WallpaperHistoryItem,
    isCurrent: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .width(70.dp)
            .height(100.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (isCurrent) {
                    Modifier
                        .border(3.dp, scheme.primary, RoundedCornerShape(10.dp))
                } else Modifier,
            )
            .pointerInput(item.id) {
                detectTapGestures(
                    onTap = { onTap() },
                    onLongPress = { onLongPress() },
                )
            },
    ) {
        when (item.typeName) {
            WallpaperType.GRADIENT -> Box(
                Modifier
                    .fillMaxSize()
                    .background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Gradient, null, tint = scheme.onSurfaceVariant) }
            else -> {
                if (File(item.path).exists()) {
                    AsyncImage(
                        model = File(item.path),
                        contentDescription = item.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(scheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.ImageNotSupported, null, tint = scheme.onSurfaceVariant) }
                }
            }
        }
        // 名称条
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.54f))
                .padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            Text(
                item.name ?: "壁纸",
                color = Color.White,
                fontSize = 9.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center),
            )
        }
        // 选中标记
        if (isCurrent) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(16.dp)
                    .background(scheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(12.dp))
            }
        }
    }
}

/** 当前图片：缩略图 + 名称 + 清除 */
@Composable
private fun CurrentImageRow(model: File?, title: String, subtitle: String, onClear: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.onSurface.copy(alpha = 0.06f)),
                contentAlignment = Alignment.Center,
            ) {
                if (model != null) {
                    AsyncImage(
                        model = model,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(Icons.Rounded.ImageNotSupported, null, tint = scheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 14.sp, color = scheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, fontSize = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onClear) {
                Icon(Icons.Rounded.Close, "清除", modifier = Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
            }
        }
        SettingsDivider()
    }
}

@Composable
private fun TypeChip(
    type: WallpaperType,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val icon = when (type) {
        WallpaperType.LOCAL -> Icons.Rounded.Folder
        WallpaperType.NETWORK -> Icons.Rounded.Cloud
        WallpaperType.GRADIENT -> Icons.Rounded.Gradient
    }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.14f) else settingsIdleFill())
            .border(if (selected) 1.5.dp else 1.dp, if (selected) accent else settingsBorder(), shape)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = if (selected) accent else scheme.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(
            type.label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) accent else scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TextModeChip(
    label: String,
    avatarBg: Color,
    avatarFg: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsChip(
        label = label,
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        leading = {
            Box(
                Modifier
                    .size(16.dp)
                    .background(avatarBg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("A", color = avatarFg, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        },
    )
}
