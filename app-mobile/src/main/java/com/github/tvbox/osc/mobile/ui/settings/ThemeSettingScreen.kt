package com.github.tvbox.osc.mobile.ui.settings

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.DailySplashOverlay
import com.github.tvbox.osc.mobile.ui.FestivalCalendar
import com.github.tvbox.osc.mobile.ui.FestivalKind
import com.github.tvbox.osc.mobile.ui.FestivalSplashOverlay
import com.github.tvbox.osc.mobile.ui.FestivalSplashPrefs
import com.github.tvbox.osc.mobile.ui.MobileSplashBackdrop
import com.github.tvbox.osc.mobile.ui.component.ColorPickerDialog
import com.github.tvbox.osc.mobile.ui.component.HueStops
import com.github.tvbox.osc.mobile.ui.theme.AccentPresets
import com.github.tvbox.osc.mobile.ui.theme.CornerStyle
import com.github.tvbox.osc.mobile.ui.theme.DarkStyle
import com.github.tvbox.osc.mobile.ui.theme.FontScale
import com.github.tvbox.osc.mobile.ui.theme.LocalThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.MotionSpeed
import com.github.tvbox.osc.mobile.ui.theme.ThemeConfig
import com.github.tvbox.osc.mobile.ui.theme.ThemeMode
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.theme.UiStyle
import com.github.tvbox.osc.mobile.ui.theme.accentTones
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import com.github.tvbox.osc.mobile.ui.theme.toHexColor

/** 设置页入口副标题：强调色名 · 外观模式 */
fun themeSubtitle(config: ThemeConfig): String {
    val accent = if (config.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        "壁纸取色"
    } else {
        AccentPresets.nameOf(config.accent) ?: config.accent.toHexColor()
    }
    val style = if (config.uiStyle == UiStyle.MODERN) " · 现代" else ""
    return "$accent · ${config.mode.label}$style"
}

/**
 * 主题与外观：外观模式 / 强调色（快捷色 + 取色盘 + 壁纸取色）/ 背景染色 /
 * 字号 / 圆角 / 底栏文字 / 动画速度 / 触感 / 模块品牌色 / 主题代码导入导出。
 * 所有改动即时生效，顶部预览卡同步展示。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeSettingScreen(onBack: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val config by ThemeState.config.collectAsStateWithLifecycle()
    val detailTitleSize = config.detailTitleSizeSp ?: if (config.uiStyle == UiStyle.MODERN) 19 else 16
    val dynamicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val dynamicOn = config.dynamicColor && dynamicSupported

    var pickerInitial by remember { mutableStateOf<Int?>(null) }
    var showImport by remember { mutableStateOf(false) }
    var showReset by remember { mutableStateOf(false) }
    var festivalOn by remember { mutableStateOf(FestivalSplashPrefs.enabled()) }
    var dailyOn by remember { mutableStateOf(FestivalSplashPrefs.dailyEnabled()) }
    var festivalPreview by remember { mutableStateOf<FestivalKind?>(null) }
    var dailyPreview by remember { mutableStateOf(false) }

    SettingsPage(
        title = "主题与外观",
        onBack = onBack,
        actions = { SettingsTopAction("恢复默认", onClick = { showReset = true }) },
        // 宽屏：预览固定在左栏，右边改什么左边立刻看到；竖屏仍在最上面
        aside = {
            Spacer(Modifier.height(8.dp))
            ThemePreviewCard()
        },
    ) {

        // TV 照 FeiPlay-TV：首页布局合并进主题，砍独立 DIY 入口；手机保留完整 DIY 不显示此组
        if (com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) {
            val layouts = listOf(
                "" to "海报墙",
                "沉浸光影-动态取色" to "大横幅",
                "横向影廊" to "腾讯风格",
                "百变Emby-多风格分区" to "Emby影院",
            )
            val store = com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore
            val revision by store.revision.collectAsStateWithLifecycle()
            val current = remember(revision) {
                if (!store.enabled()) "" else store.rules().firstOrNull { it.enabled && it.isUnconditional }?.themeId ?: ""
            }
            SettingsGroup(
                "首页布局",
                footer = "海报墙为经典首页；其余三种为大屏首页样式，选中即时生效，回首页查看。",
            ) {
                SettingsBlock(divider = false) {
                    SettingsChoices(layouts, current, { themeId ->
                        if (themeId.isEmpty()) {
                            store.setEnabled(false)
                        } else {
                            store.setRules(listOf(com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeRule(themeId)))
                            store.setEnabled(true)
                        }
                    })
                }
            }
        }

        SettingsGroup(
            "界面风格",
            footer = if (config.uiStyle == UiStyle.MODERN) {
                "现代：首页、搜索、收藏与历史、播放详情页换成新版界面，操作方式不变；播放器、短剧、直播、推荐、TMDB 页面不受影响。"
            } else {
                "经典：原有界面。切换即时生效。"
            },
        ) {
            SettingsBlock(divider = false) {
                SettingsChoices(UiStyle.entries.map { it to it.label }, config.uiStyle, { style ->
                    ThemeState.update { it.copy(uiStyle = style) }
                })
            }
        }

        if (!com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current) {
            SettingsGroup("个性化启动页", footer = "平时显示新动态启动图；节日窗口优先节日主题，节日过后自动回平时启动图，原 Logo、图标和机器人形象不变。点按启动页可跳过。下方可预览平时版和全部 14 个节日主题。软件背景与启动图同步：节日窗口全软件铺对应节日纯背景，非节日铺平时纯背景（自选壁纸优先），关掉开关恢复原样。") {
                SettingsSwitchRow(
                    title = "平时启动图",
                    subtitle = "非节日显示新动态启动图并铺平时纯背景，关闭回到原静态启动图与原背景",
                    checked = dailyOn,
                    onCheckedChange = { on -> dailyOn = on; FestivalSplashPrefs.setDailyEnabled(on) },
                )
                SettingsSwitchRow(
                    title = "节日启动页",
                    subtitle = "14 个节日主题到时自动显示并同步全软件节日背景，关闭显示平时启动图与平时背景",
                    checked = festivalOn,
                    onCheckedChange = { on -> festivalOn = on; FestivalSplashPrefs.setEnabled(on) },
                )
                SettingsRow(
                    title = "预览平时启动页",
                    subtitle = "好片开场 · 机器人原形象",
                    onClick = { dailyPreview = true },
                    divider = true,
                )
                FestivalCalendar.previewKinds.forEachIndexed { index, kind ->
                    val theme = FestivalCalendar.preview(kind)
                    SettingsRow(
                        title = "预览${theme.name}启动页",
                        subtitle = "${theme.greeting} · 机器人${FestivalCalendar.accessoryName(kind)}",
                        onClick = { festivalPreview = kind },
                        divider = index != FestivalCalendar.previewKinds.lastIndex,
                    )
                }
            }
        }

        SettingsGroup("外观模式") {
            SettingsBlock(divider = config.mode != ThemeMode.LIGHT) {
                SettingsChoices(ThemeMode.entries.map { it to it.label }, config.mode, { mode ->
                    ThemeState.update { it.copy(mode = mode) }
                })
            }
            if (config.mode != ThemeMode.LIGHT) {
                SettingsBlock(title = "深色底色", hint = "纯黑更省电，适合 OLED 屏幕", divider = false) {
                    SettingsChoices(DarkStyle.entries.map { it to it.label }, config.darkStyle, { style ->
                        ThemeState.update { it.copy(darkStyle = style) }
                    })
                }
            }
        }

        SettingsGroup("强调色") {
            if (dynamicSupported) {
                SettingsSwitchRow(
                    title = "跟随系统壁纸取色",
                    icon = Icons.Rounded.AutoAwesome,
                    iconColor = SettingsTint.Purple,
                    subtitle = "根据桌面壁纸自动生成强调色",
                    checked = config.dynamicColor,
                    onCheckedChange = { on -> ThemeState.update { it.copy(dynamicColor = on) } },
                )
            }
            SettingsBlock(divider = config.customColors.isNotEmpty()) {
                FlowRow(
                    Modifier.fillMaxWidth().alpha(if (dynamicOn) 0.45f else 1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AccentPresets.all.forEach { preset ->
                        Swatch(
                            color = Color(preset.argb),
                            label = preset.name,
                            selected = !dynamicOn && config.accent == preset.argb,
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                ThemeState.setAccent(preset.argb)
                            },
                        )
                    }
                    PickerSwatch(onClick = { pickerInitial = config.accent })
                }
            }
            if (config.customColors.isNotEmpty()) {
                SettingsBlock(title = "最近自定义", hint = "长按可移除", divider = false) {
                    FlowRow(
                        Modifier.fillMaxWidth().alpha(if (dynamicOn) 0.45f else 1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        config.customColors.forEach { argb ->
                            Swatch(
                                color = Color(argb),
                                label = argb.toHexColor().removePrefix("#"),
                                selected = !dynamicOn && config.accent == argb,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    ThemeState.setAccent(argb)
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    ThemeState.update { it.copy(customColors = it.customColors - argb) }
                                },
                            )
                        }
                    }
                }
            }
        }

        SettingsGroup("背景染色", footer = "让页面底色和卡片带上一点强调色") {
            SettingsBlock(divider = false) {
                SettingsSlider(
                    title = "染色强度",
                    valueLabel = if (config.tint <= 0f) "关闭" else "${(config.tint * 100).toInt()}%",
                    value = config.tint,
                    onValueChange = { v -> ThemeState.update { it.copy(tint = v) } },
                )
            }
        }

        SettingsGroup("界面") {
            SettingsBlock(title = "字体大小", hint = "叠加在系统字体大小之上；弹窗内的字号重启后同步") {
                SettingsChoices(FontScale.entries.map { it to it.label }, config.fontScale, { scale ->
                    ThemeState.update { it.copy(fontScale = scale) }
                })
            }
            SettingsBlock(
                title = "卡片圆角",
                hint = if (config.navigation.enabled) "海报与列表卡片；导航圆角已独立设置" else "海报、列表卡片和底部导航栏",
                divider = false,
            ) {
                SettingsChoices(CornerStyle.entries.map { it to it.label }, config.corner, { corner ->
                    ThemeState.update { it.copy(corner = corner) }
                })
            }
        }

        SettingsGroup("字号与间距微调", footer = "点击 − / + 单步调整，也可拖动滑条；修改立即生效并自动保存。") {
            SettingsBlock(title = "详情页标题字体大小", hint = "12–36 sp，每步 1 sp；文字片名随全局字号缩放，图片 Logo 不受影响") {
                SettingsStepper(
                    title = "详情页标题字体大小",
                    value = detailTitleSize,
                    unit = "sp",
                    range = ThemeConfig.DETAIL_TITLE_SIZE_RANGE,
                    onValueChange = { value -> ThemeState.update { it.copy(detailTitleSizeSp = value) } },
                    onReset = { ThemeState.update { it.copy(detailTitleSizeSp = null) } },
                    canReset = config.detailTitleSizeSp != null,
                )
                Text(
                    "片名预览：长风破浪",
                    fontSize = detailTitleSize.sp,
                    lineHeight = (detailTitleSize * 1.3f).sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            }
            SettingsBlock(title = "首页分类项间距", hint = "分类栏选项之间的横向间距；0–32 dp，每步 1 dp，默认 8 dp") {
                SettingsStepper(
                    title = "首页分类项间距",
                    value = config.homeCategorySpacingDp,
                    unit = "dp",
                    range = ThemeConfig.ITEM_SPACING_RANGE,
                    onValueChange = { value -> ThemeState.update { it.copy(homeCategorySpacingDp = value) } },
                    onReset = { ThemeState.update { it.copy(homeCategorySpacingDp = 8) } },
                    canReset = config.homeCategorySpacingDp != 8,
                )
            }
            SettingsBlock(title = "筛选项间距", hint = "筛选栏每行选项之间的横向间距；0–32 dp，每步 1 dp，默认 8 dp", divider = false) {
                SettingsStepper(
                    title = "筛选项间距",
                    value = config.filterItemSpacingDp,
                    unit = "dp",
                    range = ThemeConfig.ITEM_SPACING_RANGE,
                    onValueChange = { value -> ThemeState.update { it.copy(filterItemSpacingDp = value) } },
                    onReset = { ThemeState.update { it.copy(filterItemSpacingDp = 8) } },
                    canReset = config.filterItemSpacingDp != 8,
                )
            }
        }

        SettingsGroup("动效与反馈") {
            SettingsBlock(title = "界面切换动画", hint = "页面、面板和标签页的切换速度") {
                SettingsChoices(MotionSpeed.entries.map { it to it.label }, config.motion, { speed ->
                    ThemeState.update { it.copy(motion = speed) }
                })
            }
            SettingsSwitchRow(
                title = "触感反馈",
                subtitle = "长按、切换分类等操作时轻微振动",
                checked = config.haptics,
                onCheckedChange = { on -> ThemeState.update { it.copy(haptics = on) } },
                divider = false,
            )
        }

        SettingsGroup("模块配色") {
            SettingsSwitchRow(
                title = "保留模块品牌色",
                subtitle = "短剧红橙、直播蓝和设置页彩色图标；关闭后统一使用强调色",
                checked = config.brandColors,
                onCheckedChange = { on -> ThemeState.update { it.copy(brandColors = on) } },
                divider = false,
            )
        }

        SettingsGroup("分享主题", footer = "把当前配置复制成主题代码发给别人，或导入别人的主题。") {
            SettingsRow(
                title = "导出主题代码",
                icon = Icons.Rounded.ContentCopy,
                iconColor = SettingsTint.Blue,
                onClick = {
                    clipboard.setText(AnnotatedString(ThemeState.exportCode(context)))
                    Toast.makeText(context, "主题代码已复制", Toast.LENGTH_SHORT).show()
                },
            )
            SettingsRow(
                title = "导入主题代码",
                icon = Icons.Rounded.Download,
                iconColor = SettingsTint.Green,
                onClick = { showImport = true },
                divider = false,
            )
        }
    }

    if (dailyPreview) {
        var previewProgress by remember { mutableStateOf(0f) }
        LaunchedEffect(Unit) {
            val start = System.currentTimeMillis()
            while (true) {
                val elapsed = System.currentTimeMillis() - start
                previewProgress = (elapsed / 1200f).coerceIn(0f, 1f)
                if (elapsed >= 1200) break
                kotlinx.coroutines.delay(50)
            }
            // 预览停留看清效果，点按关闭（平时与 14 个节日同标准）
        }
        Dialog(onDismissRequest = { dailyPreview = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color(0xFF0B0E14))) {
                MobileSplashBackdrop()
                DailySplashOverlay(previewProgress) { dailyPreview = false }
            }
        }
    }

    festivalPreview?.let { kind ->
        var previewProgress by remember(kind) { mutableStateOf(0f) }
        LaunchedEffect(kind) {
            val start = System.currentTimeMillis()
            while (true) {
                val elapsed = System.currentTimeMillis() - start
                previewProgress = (elapsed / 1500f).coerceIn(0f, 1f)
                if (elapsed >= 1500) break
                kotlinx.coroutines.delay(50)
            }
            // 预览停留看清效果，点按关闭（平时与 14 个节日同标准）
        }
        Dialog(onDismissRequest = { festivalPreview = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.fillMaxSize().background(Color(0xFF0B0E14))) {
                MobileSplashBackdrop()
                FestivalSplashOverlay(FestivalCalendar.preview(kind), previewProgress) { festivalPreview = null }
            }
        }
    }

    pickerInitial?.let { initial ->
        ColorPickerDialog(
            initial = initial,
            title = "自定义强调色",
            onDismiss = { pickerInitial = null },
            onConfirm = { argb ->
                pickerInitial = null
                ThemeState.setAccent(argb, remember = AccentPresets.nameOf(argb) == null)
            },
            preview = { color -> AccentTonePreview(color) },
        )
    }

    if (showImport) {
        ImportThemeDialog(
            initial = clipboard.getText()?.text?.trim()?.takeIf { it.startsWith("{") }.orEmpty(),
            onDismiss = { showImport = false },
            onImport = { code ->
                if (ThemeState.importCode(context, code)) {
                    showImport = false
                    Toast.makeText(context, "已应用主题", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "主题代码无效", Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    if (showReset) {
        com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
        val scheme = MaterialTheme.colorScheme
            AlertDialog(
                onDismissRequest = { showReset = false },
                containerColor = scheme.surface,
                title = { Text("恢复默认外观", color = scheme.onSurface) },
                text = { Text("强调色、深浅模式和界面选项都会恢复默认，最近自定义的颜色会保留。", color = scheme.onSurfaceVariant) },
                confirmButton = {
                    TextButton(onClick = {
                        showReset = false
                        ThemeState.reset()
                    }) { Text("恢复", color = scheme.primary) }
                },
                dismissButton = { TextButton(onClick = { showReset = false }) { Text("取消") } },
            )
        }
    }
}

/** 预览卡：海报、标签、按钮、开关、进度条和底栏，所有选项改动在这里即时可见 */
@Composable
private fun ThemePreviewCard() {
    val scheme = MaterialTheme.colorScheme
    val config = LocalThemeConfig.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer)
            .border(1.dp, settingsBorder(), RoundedCornerShape(16.dp))
            .padding(16.dp),
    ) {
        Text("预览", fontSize = 12.sp, color = scheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf("正在热播", "新番", "纪录片").forEachIndexed { index, name ->
                Column(Modifier.weight(1f)) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.75f)
                            .clip(themedShape(8.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(scheme.primaryContainer, scheme.primary.copy(alpha = 0.55f + index * 0.15f)),
                                ),
                            ),
                        contentAlignment = Alignment.BottomEnd,
                    ) {
                        if (index == 0) {
                            Text(
                                "更新至 12 集",
                                fontSize = 10.sp,
                                color = Color.White,
                                modifier = Modifier
                                    .padding(4.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black.copy(alpha = 0.4f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PreviewChip("全部", selected = true)
            PreviewChip("电影", selected = false)
            PreviewChip("剧集", selected = false)
            Spacer(Modifier.weight(1f))
            Switch(checked = true, onCheckedChange = null)
        }
        Spacer(Modifier.height(12.dp))
        LinearProgressIndicator(progress = { 0.62f }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = {}) {
                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("立即播放")
            }
            Spacer(Modifier.width(12.dp))
            // 迷你底栏
            Row(
                Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(themedShape(22.dp))
                    .background(scheme.surfaceVariant)
                    .border(1.dp, scheme.outlineVariant, themedShape(22.dp)),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(Icons.Rounded.Home to "首页", Icons.Rounded.Favorite to "收藏", Icons.Rounded.Settings to "设置")
                    .forEachIndexed { index, (icon, label) ->
                        val tint = if (index == 0) scheme.primary else scheme.onSurfaceVariant.copy(alpha = 0.6f)
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                            if (config.navLabels) {
                                Text(label, fontSize = 9.sp, lineHeight = 10.sp, color = tint)
                            }
                        }
                    }
            }
        }
    }
}

@Composable
private fun PreviewChip(text: String, selected: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        fontSize = 12.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) scheme.primary else scheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Swatch(
    color: Color,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(54.dp)
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .then(if (selected) Modifier.border(2.dp, scheme.onSurface, CircleShape) else Modifier)
                .padding(if (selected) 4.dp else 0.dp)
                .clip(CircleShape)
                .background(color),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    Icons.Rounded.Check,
                    null,
                    tint = if (color.luminance() > 0.5f) Color.Black else Color.White,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            fontSize = 10.sp,
            lineHeight = 12.sp,
            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

/** 色盘入口：彩虹环 + 加号 */
@Composable
private fun PickerSwatch(onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .width(54.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.sweepGradient(HueStops)),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(24.dp).clip(CircleShape).background(scheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Add, "自定义颜色", tint = scheme.onSurface, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text("自定义", fontSize = 10.sp, lineHeight = 12.sp, color = scheme.onSurfaceVariant, maxLines = 1)
    }
}

/** 取色时展示这个颜色在浅/深两种底色上实际上屏的样子 */
@Composable
private fun AccentTonePreview(color: Color) {
    val tones = remember(color) { accentTones(color.toArgb()) }
    Spacer(Modifier.height(14.dp))
    Text("实际效果（已按底色自动调整亮度）", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ToneSample("浅色模式", Color.White, tones.light, tones.onLight, Modifier.weight(1f))
        ToneSample("深色模式", Color(0xFF0D0D12), tones.dark, tones.onDark, Modifier.weight(1f))
    }
}

@Composable
private fun ToneSample(label: String, canvas: Color, accent: Color, onAccent: Color, modifier: Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(canvas)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Aa",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = onAccent,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(accent)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 11.sp, color = accent, maxLines = 1)
    }
}

@Composable
private fun ImportThemeDialog(initial: String, onDismiss: () -> Unit, onImport: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var code by remember { mutableStateOf(initial) }
    com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
    val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = scheme.surface,
            title = { Text("导入主题", color = scheme.onSurface) },
            text = {
                Column {
                    Text("粘贴别人分享的主题代码", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = code,
                        onValueChange = { code = it },
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, color = scheme.onSurface),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { onImport(code) }, enabled = code.isNotBlank()) { Text("应用", color = scheme.primary) }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        )
    }
}
