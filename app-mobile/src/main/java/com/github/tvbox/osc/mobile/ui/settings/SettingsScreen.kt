package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding

import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.wallpaper.hasValidWallpaper
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 设置页：大标题 + 分组列表（内容源 / 播放 / 个性化 / 服务与存储 / 其他） */
@Composable
fun SettingsScreen(
    onEditApi: () -> Unit,
    onLiveConfig: () -> Unit = {},
    onAbout: () -> Unit,
    onTmdbConfig: () -> Unit = {},
    onExtensionEntry: (com.github.tvbox.osc.mobile.extension.SettingsEntry) -> Unit = {},
    onWallpaperSetting: () -> Unit = {},
    onSpecialSources: () -> Unit = {},
    onThemeSetting: () -> Unit = {},
    onRfwTheme: () -> Unit = {},
    onNavigationSetting: () -> Unit = {},
    onDanmakuStyleSetting: () -> Unit = {},
    onPlaybackSetting: () -> Unit = {},
    onChangelog: () -> Unit = {},
    onSponsors: () -> Unit = {},
    onCacheCleared: () -> Unit = {},
    onCacheManage: () -> Unit = {},
    onDownloads: () -> Unit = {},
    onLogSettings: () -> Unit = {},
    onPluginManager: () -> Unit = {},
    onBackupSync: () -> Unit = {},
    onAi: () -> Unit = {},
    onAiSubtitle: () -> Unit = {},
) {
    // TV 版 AI 只保留 AI 字幕：不进 AI 助手聊天，设置行直达字幕设置，吉祥物也不显示；手机不变
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    // 首页DIY 的主题文件读取与解析提前在后台做掉，第一次点进去不用现场解析十几套主题
    val rfwPrewarmContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(600)
        com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore.prewarm(rfwPrewarmContext)
    }
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val themeConfig by ThemeState.config.collectAsStateWithLifecycle()
    // 从弹幕外观页返回时设置页重新组合，读一次当前快照版本刷新副标题
    val danmakuStyleVersion = com.github.tvbox.osc.player.danmu.DanmuStyle.current().version
    val wallpaperState by com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore.state
        .collectAsStateWithLifecycle()
    var cacheSize by remember { mutableStateOf<String?>(null) }
    var showDisclaimer by remember { mutableStateOf(false) }
    var showQrSync by remember { mutableStateOf(false) }
    var showKeepAlive by remember { mutableStateOf(false) }
    var keepAliveVersion by remember { mutableStateOf(0) }
    var showDoh by remember { mutableStateOf(false) }
    var dohVersion by remember { mutableStateOf(0) }
    var aiKeyVersion by remember { mutableStateOf(0) }
    var showMascotSign by remember { mutableStateOf(false) }
    LaunchedEffect(showMascotSign) { if (showMascotSign) { kotlinx.coroutines.delay(1400); showMascotSign = false; onAi() } }
    val tmdbConfigured = remember { com.github.tvbox.osc.mobile.tmdb.TmdbApi.isConfigured }
    var installedPluginCount by remember { mutableStateOf<Int?>(null) }

    // 接口验证锁：只验登录生成的「影视车」接口本身，与当前使用接口无关；
    // 当前是本地/自定义接口时不锁、也不触发验证（切本地即能进设置修接口）。
    // 验证成功一次即持久记住（Hawk），之后进设置直接解锁、不再反复验证卡 app；
    // 当前影视车接口站源已拉取加载成功同样记为验证通过。未记住时只异步验一次，
    // 失败不轮询，点锁定横幅可手动重试；验证走干净直连客户端，不吃当前接口的
    // 代理/hosts/DoH 污染（切过本地接口后复验永远失败、切回也解不开的根因之一）。
    var settingsUnlocked by remember { mutableStateOf(initialSettingsUnlocked()) }
    var settingsChecking by remember { mutableStateOf(false) }
    var showSettingsLock by remember { mutableStateOf(false) }
    fun runVerifyOnce() {
        if (settingsUnlocked || settingsChecking) return
        val url = InternalAuth.loginUrl()
        if (url.isBlank() || !isInternalCurrentApi(url)) {
            if (url.isNotBlank()) settingsUnlocked = true
            return
        }
        settingsChecking = true
        scope.launch {
            val ok = verifyInternalApi(url)
            settingsChecking = false
            if (ok) {
                rememberSettingsVerified(url)
                settingsUnlocked = true
            }
        }
    }
    LaunchedEffect(Unit) { runVerifyOnce() }
    fun guard(action: () -> Unit): () -> Unit = {
        if (settingsUnlocked) action() else showSettingsLock = true
    }

    LaunchedEffect(Unit) {
        // 和「存储与缓存」页同一份统计（同样的目录归类、同样的单位换算），两边数字对得上
        cacheSize = runCatching {
            formatBytes(com.github.tvbox.osc.mobile.cache.CacheCenter.scan(context).total)
        }.getOrNull()
        installedPluginCount = runCatching {
            withContext(Dispatchers.IO) {
                com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller.installedPlugins(context).size
            }
        }.getOrNull()
    }

    // 扩展插件登记的设置项：order < 0 排在该组本体行前面，其余排在后面；
    // 不认识的分组标题各自成组，放在「其他」前面
    val extensionEntries = remember { runCatching { com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.settingsEntries }.getOrDefault(emptyList()) }
    val knownGroups = setOf("内容源", "播放", "个性化", "服务与存储", "其他")
    fun extensionRows(group: String, before: Boolean) = extensionEntries.filter { it.group == group && (it.order < 0) == before }
    /** 本体最后一行后面还有扩展行时，它要画分隔线 */
    fun hasTrailing(group: String) = extensionRows(group, before = false).isNotEmpty()
    @Composable
    fun ExtensionRows(group: String, before: Boolean) {
        val entries = extensionRows(group, before)
        entries.forEachIndexed { index, entry ->
            SettingsRow(
                icon = entry.icon,
                iconColor = entry.iconColor,
                title = entry.title,
                value = runCatching { entry.value() }.getOrNull(),
                onClick = guard { onExtensionEntry(entry) },
                divider = before || index < entries.lastIndex,
            )
        }
    }

    if (showMascotSign) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showMascotSign = false }) {
            com.github.tvbox.osc.mobile.ui.ai.MascotSignImage(Modifier.size(260.dp))
        }
    }
    // TV 设置左菜单当前组：焦点落到菜单项即切换右侧面板
    var tvSettingsGroup by rememberSaveable { mutableStateOf(0) }
    val tvMenuFocus = remember { List(5) { FocusRequester() } }
    val tvPanelScrolls = listOf(
        rememberScrollState(), rememberScrollState(), rememberScrollState(),
        rememberScrollState(), rememberScrollState(),
    )
    LaunchedEffect(tvMode) {
        if (tvMode) {
            kotlinx.coroutines.delay(80)
            runCatching { tvMenuFocus[tvSettingsGroup.coerceIn(0, 4)].requestFocus() }
        }
    }
    val layout = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout()
    // 宽屏（横屏/平板/折叠屏展开）分组排成左右两栏，竖屏保持单列
    val twoColumns = layout.widthDp >= 720
    val settingsScroll = rememberScrollState()
    com.github.tvbox.osc.mobile.ui.adaptive.NavigationScrollToTop(settingsScroll)
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .tabContentPadding()
            .then(if (tvMode) Modifier else Modifier.verticalScroll(settingsScroll))
            .padding(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = if (tvMode) {
                    16.dp
                } else {
                    com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance(
                        132.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                    )
                },
            )
            .then(if (tvMode || twoColumns) Modifier else Modifier.readableWidth()),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "设置",
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                modifier = Modifier.padding(start = 4.dp).weight(1f),
            )
            if (!tvMode) {
                // 顶部扫一扫：机器人旁边，扫电视二维码同步密钥/登录账号
                Box(
                    Modifier.size(40.dp).clickable { if (settingsUnlocked) showQrSync = true else showSettingsLock = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.QrCodeScanner,
                        contentDescription = "扫一扫",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Spacer(Modifier.size(4.dp))
                com.github.tvbox.osc.mobile.ui.ai.AiMascot(
                    Modifier.size(40.dp).clickable { if (settingsUnlocked) showMascotSign = true else showSettingsLock = true },
                )
            }
        }

        if (!settingsUnlocked) {
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.errorContainer)
                    .clickable { if (settingsChecking) showSettingsLock = true else runVerifyOnce() }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    if (settingsChecking) "正在验证接口，验证通过后解锁设置…"
                    else "接口验证未通过，设置已锁定（仅退出登录可用，点此重试）",
                    fontSize = 13.sp,
                    color = scheme.onErrorContainer,
                )
            }
        }

        val groupContent: @Composable () -> Unit = {
            SettingsGroup("内容源") {
                ExtensionRows("内容源", before = true)
                SettingsRow(icon = Icons.Rounded.Link, iconColor = SettingsTint.Blue, title = "接口配置", onClick = guard(onEditApi))
                SettingsRow(icon = Icons.Rounded.LiveTv, iconColor = SettingsTint.Red, title = "直播配置", onClick = guard(onLiveConfig))
                SettingsRow(icon = Icons.Rounded.VideoLibrary, iconColor = SettingsTint.Orange, title = "特殊源归类",
                    subtitle = if (tvMode) "短剧、听书" else "短剧、小说、漫画、听书", onClick = guard(onSpecialSources))
                SettingsRow(icon = Icons.Rounded.Movie, iconColor = SettingsTint.Teal, title = "TMDB 配置",
                    value = if (tmdbConfigured) "已配置" else "未配置",
                    onClick = guard(onTmdbConfig),
                    divider = hasTrailing("内容源"),
                )
                SettingsRow(icon = Icons.Rounded.QrCodeScanner, iconColor = SettingsTint.Blue, title = if (tvMode) "扫码同步 / 推送" else "扫码同步到电视",
                    subtitle = if (tvMode) "用手机扫码同步密钥，或推送接口、直播、视频到电视" else "扫电视二维码，同步密钥、登录账号，或推送接口、直播、视频",
                    onClick = guard { showQrSync = true },
                )
                ExtensionRows("内容源", before = false)
            }
        }
        val groupPlayback: @Composable () -> Unit = {
            SettingsGroup("播放") {
                ExtensionRows("播放", before = true)
                SettingsRow(icon = Icons.Rounded.SmartDisplay, iconColor = SettingsTint.Green, title = "播放设置", value = playbackSubtitle(tvMode), onClick = guard(onPlaybackSetting))
                SettingsRow(icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Pink, title = "弹幕外观",
                    value = remember(danmakuStyleVersion) { com.github.tvbox.osc.mobile.ui.danmaku.danmakuStyleSubtitle() },
                    onClick = guard(onDanmakuStyleSetting),
                    divider = hasTrailing("播放"),
                )
                ExtensionRows("播放", before = false)
            }
        }
        val groupPersonal: @Composable () -> Unit = {
            SettingsGroup("个性化") {
                ExtensionRows("个性化", before = true)
                // TV 砍独立「首页DIY」入口，首页布局合并进「主题与外观」；手机保留完整 DIY
                SettingsRow(icon = Icons.Rounded.Palette, iconColor = SettingsTint.Purple, title = "主题与外观", value = themeSubtitle(themeConfig), onClick = guard(onThemeSetting))
                if (!tvMode) SettingsRow(icon = Icons.Rounded.DashboardCustomize, iconColor = SettingsTint.Pink, title = "首页DIY",
                    onClick = guard(onRfwTheme),
                )
                if (!tvMode) SettingsRow(icon = Icons.Rounded.ViewWeek, iconColor = SettingsTint.Teal, title = "底部导航栏",
                    value = if (themeConfig.navigation.enabled) {
                        "${themeConfig.navigation.layout.label} · ${themeConfig.navigation.material.label}"
                    } else {
                        "跟随主题"
                    },
                    onClick = guard(onNavigationSetting),
                )
                SettingsRow(icon = Icons.Rounded.Wallpaper, iconColor = SettingsTint.Indigo, title = "壁纸背景", value = wallpaperSubtitle(wallpaperState), onClick = guard(onWallpaperSetting),
                    divider = hasTrailing("个性化"),
                )
                ExtensionRows("个性化", before = false)
            }
        }
        val groupService: @Composable () -> Unit = {
            SettingsGroup("服务与存储") {
                ExtensionRows("服务与存储", before = true)
                if (tvMode) {
                    SettingsRow(icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Purple, title = "AI 字幕",
                        value = "播放时自动生成字幕",
                        onClick = guard(onAiSubtitle))
                } else {
                    SettingsRow(icon = Icons.Rounded.SmartToy, iconColor = SettingsTint.Purple, title = "AI 助手",
                        value = remember(aiKeyVersion) {
                            if (com.github.tvbox.osc.mobile.data.AiAssistant.userKey().isNotBlank()) "自填 Key · " + com.github.tvbox.osc.mobile.data.AiAssistant.model()
                            else if (com.github.tvbox.osc.mobile.data.AiAssistant.hasBuiltinKey()) "内置 Key · " + com.github.tvbox.osc.mobile.data.AiAssistant.model()
                            else "未填 Key"
                        },
                        onClick = guard(onAi))
                }
                SettingsRow(icon = Icons.Rounded.Dns, iconColor = SettingsTint.Cyan, title = "DoH 切换",
                    value = remember(dohVersion) {
                        com.github.tvbox.osc.util.OkGoHelper.DOH_PROVIDER_NAMES[
                            com.github.tvbox.osc.util.OkGoHelper.dohChoice()
                        ]
                    },
                    onClick = guard { showDoh = true })
                if (!tvMode) SettingsRow(icon = Icons.Rounded.Backup, iconColor = SettingsTint.Blue, title = "备份与同步",
                    value = "本地备份 · WebDAV", onClick = guard(onBackupSync))
                if (!tvMode) SettingsRow(icon = Icons.Rounded.Download, iconColor = SettingsTint.Blue, title = "下载与缓存",
                    value = "手动下载 · 离线播放", onClick = guard(onDownloads))
                // TV 版去掉防杀进程和后台运行设置（电视上没用）；手机保留
                if (!tvMode) {
                SettingsRow(icon = Icons.Rounded.Shield, iconColor = SettingsTint.Green, title = "防杀进程",
                    value = remember(keepAliveVersion) {
                        val ka = com.github.tvbox.osc.mobile.data.keepalive.KeepAlive
                        when {
                            !ka.areNotificationsEnabled(context) -> "通知未开 · 点此开启"
                            !ka.isIgnoringBatteryOptimizations(context) -> "未忽略电池优化 · 点此授权"
                            else -> "通知与电池优化已开"
                        }
                    },
                    onClick = guard { keepAliveVersion++; showKeepAlive = true })
                SettingsRow(icon = Icons.Rounded.Shield, iconColor = SettingsTint.Teal, title = "后台运行设置",
                    value = "自启动 · 后台放行",
                    onClick = guard { com.github.tvbox.osc.mobile.data.keepalive.KeepAlive.openBackgroundSettings(context) })
                }
                SettingsRow(icon = Icons.Rounded.CleaningServices, iconColor = SettingsTint.Teal, title = "存储与缓存",
                    value = cacheSize ?: "计算中…",
                    onClick = guard(onCacheManage),
                )
                if (!tvMode) SettingsRow(icon = Icons.Rounded.BugReport, iconColor = SettingsTint.Red, title = "日志与诊断",
                    value = "崩溃日志 · 问题排查",
                    onClick = guard(onLogSettings),
                    divider = hasTrailing("服务与存储"),
                )
                ExtensionRows("服务与存储", before = false)
            }
        }
        val groupUnknown: @Composable () -> Unit = {
            extensionEntries.map { it.group }.distinct().filter { it !in knownGroups }.forEach { group ->
                SettingsGroup(group) {
                    val entries = extensionEntries.filter { it.group == group }
                    entries.forEachIndexed { index, entry ->
                        SettingsRow(
                            icon = entry.icon,
                            iconColor = entry.iconColor,
                            title = entry.title,
                            value = runCatching { entry.value() }.getOrNull(),
                            onClick = guard { onExtensionEntry(entry) },
                            divider = index < entries.lastIndex,
                        )
                    }
                }
            }
        }
        val groupOther: @Composable () -> Unit = {
            SettingsGroup("其他") {
                ExtensionRows("其他", before = true)
                if (!tvMode) SettingsRow(icon = Icons.Rounded.Tune, iconColor = SettingsTint.Green, title = "插件管理",
                    value = installedPluginCount?.let { "$it 个已安装 · 独立更新" } ?: "读取中…",
                    onClick = guard(onPluginManager),
                )
                SettingsRow(icon = Icons.Rounded.History, iconColor = SettingsTint.Cyan, title = "更新日志",
                    value = "v${versionName(context)}",
                    onClick = guard(onChangelog),
                )
                SettingsRow(icon = Icons.Rounded.Favorite, iconColor = SettingsTint.Red, title = "赞助荣誉墙",
                    value = "感谢支持影视车的朋友",
                    onClick = guard(onSponsors),
                )
                if (!tvMode) SettingsRow(icon = Icons.Rounded.Gavel, iconColor = SettingsTint.Brown, title = "免责声明", onClick = guard { showDisclaimer = true })
                SettingsRow(icon = Icons.Rounded.Logout, iconColor = SettingsTint.Red, title = "退出登录",
                    value = InternalAuth.savedUser().ifBlank { null },
                    onClick = {
                        InternalAuth.clear()
                        (context as? android.app.Activity)?.recreate()
                    },
                )
                SettingsRow(icon = Icons.Rounded.Info, iconColor = SettingsTint.Blue, title = "关于影视车",
                    value = "v${versionName(context)}",
                    onClick = guard(onAbout),
                    divider = hasTrailing("其他"),
                )
                ExtensionRows("其他", before = false)
            }
        }

        val contentGroups: @Composable () -> Unit = { groupContent(); groupPlayback() }
        val otherGroups: @Composable () -> Unit = { groupPersonal(); groupService(); groupUnknown() }
        val tailGroups: @Composable () -> Unit = { groupOther() }

        if (tvMode) {
            // TV 设置：左菜单右详情。五块面板常驻组合，切换只改可见性
            // （透明度/层级/可聚焦），不销毁重建，各面板滚动位置保留。
            // 扫码同步/推送、听书归类、赞助荣誉墙、弹幕外观（含扫码）、
            // 退出登录都在原组里；TV 无插件管理、无首页DIY入口，
            // 首页布局在「主题与外观」里。
            val tvMenus = listOf(
                "内容源" to "接口 · 直播 · 扫码同步/推送",
                "播放" to "播放设置 · 弹幕外观",
                "个性化" to "主题与外观 · 壁纸背景",
                "服务与存储" to "AI 字幕 · DoH · 存储与缓存",
                "其他" to "赞助荣誉墙 · 更新日志 · 关于",
            )
            val tvPanels: List<@Composable () -> Unit> = listOf(
                groupContent,
                groupPlayback,
                groupPersonal,
                groupService,
                { groupOther(); groupUnknown() },
            )
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Column(
                    Modifier.width(236.dp).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    tvMenus.forEachIndexed { index, (title, subtitle) ->
                        var menuFocused by remember(index) { mutableStateOf(false) }
                        val menuSelected = tvSettingsGroup == index
                        val menuShape = RoundedCornerShape(14.dp)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 60.dp)
                                .clip(menuShape)
                                .background(
                                    when {
                                        menuFocused -> scheme.primary.copy(alpha = 0.20f)
                                        menuSelected -> scheme.primaryContainer.copy(alpha = 0.55f)
                                        else -> scheme.surfaceContainer.copy(alpha = 0.55f)
                                    },
                                )
                                .border(
                                    width = if (menuFocused) 2.5.dp else 1.dp,
                                    color = if (menuFocused) scheme.primary
                                    else scheme.outlineVariant.copy(alpha = 0.40f),
                                    shape = menuShape,
                                )
                                .focusRequester(tvMenuFocus[index])
                                .onFocusChanged {
                                    menuFocused = it.isFocused
                                    if (it.isFocused) tvSettingsGroup = index
                                }
                                .clickable { tvSettingsGroup = index }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                title,
                                fontSize = 17.sp,
                                fontWeight = if (menuSelected || menuFocused) {
                                    FontWeight.SemiBold
                                } else {
                                    FontWeight.Normal
                                },
                                color = scheme.onSurface,
                                maxLines = 1,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                subtitle,
                                fontSize = 12.sp,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    tvPanels.forEachIndexed { index, panel ->
                        val panelVisible = tvSettingsGroup == index
                        Column(
                            Modifier
                                .fillMaxSize()
                                .zIndex(if (panelVisible) 1f else 0f)
                                .alpha(if (panelVisible) 1f else 0f)
                                .focusProperties { canFocus = panelVisible }
                                .pointerInput(panelVisible) {
                                    awaitPointerEventScope {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            if (!panelVisible) {
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                }
                                .verticalScroll(tvPanelScrolls[index])
                                .padding(end = 6.dp, bottom = 18.dp),
                        ) {
                            panel()
                        }
                    }
                }
            }
        } else if (twoColumns) {
            // 右栏本来就比左栏长，「其他」挪到左边，两栏高度差不多
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Column(Modifier.weight(1f)) {
                    contentGroups()
                    tailGroups()
                }
                Column(Modifier.weight(1f)) { otherGroups() }
            }
        } else {
            contentGroups()
            otherGroups()
            tailGroups()
        }
    }

    if (showSettingsLock) {
        AlertDialog(
            onDismissRequest = { showSettingsLock = false },
            title = { Text("提示") },
            text = {
                Text(
                    "本软件仅供影视车内部使用，如果您是付费用户，请检查你的账号资料。" +
                        (if (settingsChecking) "\n\n接口正在验证中，验证通过后自动解锁设置。" else ""),
                )
            },
            confirmButton = {
                TextButton(onClick = { showSettingsLock = false }) { Text("知道了") }
            },
        )
    }
    if (showKeepAlive) {
        val ka = com.github.tvbox.osc.mobile.data.keepalive.KeepAlive
        val notificationsOn = ka.areNotificationsEnabled(context)
        val ignoring = ka.isIgnoringBatteryOptimizations(context)
        AlertDialog(
            onDismissRequest = { showKeepAlive = false; keepAliveVersion++ },
            title = { Text("防杀进程") },
            text = {
                Text(
                    "播放、听歌、下载或有音频输出时，影视车会拉前台服务保活（和音乐App一样靠前台通知挂住），切后台不被杀；停播后自动释放。\n\n" +
                        "想不被各品牌手机的后台管理强杀，三步都开好：\n" +
                        "1. 通知权限：" + (if (notificationsOn) "已开" else "未开，前台通知挂不住更容易被杀") + "\n" +
                        "2. 忽略电池优化：" + (if (ignoring) "已开" else "未开") + "\n" +
                        "3. 后台放行（" + ka.brandLabel() + "）：" + ka.backgroundGuideText(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showKeepAlive = false
                    keepAliveVersion++
                    when {
                        !notificationsOn -> ka.openNotificationSettings(context)
                        !ignoring -> ka.requestIgnoreBatteryOptimizations(context)
                        else -> ka.openBackgroundSettings(context)
                    }
                }) {
                    Text(
                        when {
                            !notificationsOn -> "去开通知权限"
                            !ignoring -> "去授权电池优化"
                            else -> "去后台运行设置"
                        },
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showKeepAlive = false; keepAliveVersion++ }) {
                    Text("知道了")
                }
            },
        )
    }
    if (showQrSync) {
        com.github.tvbox.osc.mobile.ui.tv.TvQrSyncDialog(isTv = tvMode, onDismiss = { showQrSync = false })
    }
    if (showDisclaimer) {
        DisclaimerDialog(onDismiss = { showDisclaimer = false })
    }
    if (showDoh) {
        DohDialog(onDismiss = { showDoh = false; dohVersion++ })
    }
}

/** 壁纸入口副标题：已启用 · 类型 / 未启用 */
private fun wallpaperSubtitle(
    state: com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState,
): String =
    if (state.enabled && state.hasValidWallpaper) "已启用 · ${state.type.label}" else "未启用"

private fun versionName(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
}.getOrDefault("")


/** DoH 切换：关/阿里/腾讯/Cloudflare/Google，选完立即重建网络客户端生效 */
@Composable
private fun DohDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var choice by remember { mutableStateOf(com.github.tvbox.osc.util.OkGoHelper.dohChoice()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("DoH 切换") },
        text = {
            Column {
                Text("DNS over HTTPS：站源、播放等网络请求走加密 DNS，防运营商劫持与污染。关闭则用系统 DNS。")
                Spacer(Modifier.height(8.dp))
                com.github.tvbox.osc.util.OkGoHelper.DOH_PROVIDER_NAMES.forEachIndexed { index, name ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { choice = index }
                            .padding(vertical = 4.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(
                            selected = choice == index,
                            onClick = { choice = index },
                        )
                        Text(name, modifier = Modifier.padding(start = 4.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val selected = choice
                scope.launch(Dispatchers.IO) {
                    runCatching { com.github.tvbox.osc.util.OkGoHelper.setDohChoice(selected) }
                }
                onDismiss()
            }) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}




private const val SETTINGS_VERIFIED_KEY = "settings_lock_verified_url"

/** 验证成功一次即持久记住（加密落盘），之后不再反复验证。 */
private fun rememberSettingsVerified(url: String) {
    runCatching {
        com.orhanobut.hawk.Hawk.put(
            SETTINGS_VERIFIED_KEY,
            com.github.tvbox.osc.util.ApiLinkCrypto.encryptSecret(url),
        )
    }
}

private fun hasRememberedSettingsVerified(url: String): Boolean = runCatching {
    com.github.tvbox.osc.util.ApiLinkCrypto.decryptSecret(
        com.orhanobut.hawk.Hawk.get<String>(SETTINGS_VERIFIED_KEY, "").orEmpty(),
    ) == url
}.getOrDefault(false)

/**
 * 当前使用接口是不是登录生成的影视车接口（或其 urls 集合展开的接口）。
 * 本地聚合（clan/file/sources.json）与用户自己添加的自定义接口都不算：
 * 那些状态下设置不锁、也不触发验证。
 */
private fun isInternalCurrentApi(loginUrl: String): Boolean {
    val current = runCatching { com.github.tvbox.osc.util.HistoryHelper.getApiUrl().trim() }
        .getOrDefault("")
    if (current.isBlank()) return true
    if (current == loginUrl) return true
    val lower = current.lowercase()
    if (lower.startsWith("clan://") || lower.startsWith("file://")) return false
    if (runCatching {
            com.github.tvbox.osc.mobile.data.LocalScriptSourceStore.isAggregate(current)
        }.getOrDefault(false)
    ) return false
    // 当前接口行名字是「影视车」即登录接口；集合展开的接口行来自登录接口时也算
    val lines = runCatching {
        com.orhanobut.hawk.Hawk.get(
            com.github.tvbox.osc.util.HawkConfig.API_LINE_LIST,
            arrayListOf<String>(),
        )
    }.getOrDefault(arrayListOf())
    val currentLine = lines.firstOrNull {
        com.github.tvbox.osc.util.HistoryHelper.getApiLineUrl(it) == current
    }
    val currentName = currentLine?.let {
        com.github.tvbox.osc.util.HistoryHelper.getApiLineName(it)
    }.orEmpty()
    if (currentName == "影视车") return true
    if (currentName == "自定义站源") return false
    val fromLoginCollection = runCatching {
        com.github.tvbox.osc.util.HistoryHelper.isApiLineSource(loginUrl)
    }.getOrDefault(false)
    return fromLoginCollection && currentLine != null
}

/** 进设置时的初始解锁状态：本地/自定义不锁；已记住验证不验；站源已拉取成功记通过。 */
private fun initialSettingsUnlocked(): Boolean {
    val url = InternalAuth.loginUrl()
    if (url.isBlank()) return false
    if (!isInternalCurrentApi(url)) return true
    if (hasRememberedSettingsVerified(url)) return true
    val loaded = runCatching {
        com.github.tvbox.osc.api.ApiConfig.get().sourceBeanList.any {
            !com.github.tvbox.osc.api.ApiConfig.get().isInjectedSource(it.key)
        }
    }.getOrDefault(false)
    if (loaded) rememberSettingsVerified(url)
    return loaded
}

/**
 * 直连拉取登录生成的接口验证账号：绕过 ApiConfig 的缓存兜底（拉取失败吃缓存也算成功，不能拿来验证），
 * 响应经 FindResult 解密后能解析出站源（sites）或接口集合（urls）才算拉取成功。
 * 只在未记住验证时异步验一次（失败不轮询），成功即持久记住。
 */
private suspend fun verifyInternalApi(url: String): Boolean = withContext(Dispatchers.IO) {
    repeat(2) { attempt ->
        val ok = runCatching {
            // 干净直连：不用 OkGoHelper 默认客户端——它带当前接口的代理规则、
            // hosts 映射与 DoH，切过本地/自定义接口后这些会污染验证请求，
            // 导致影视车接口明明能拉、验证却永远失败且切回也解不开。
            val client = okhttp3.OkHttpClient.Builder()
                .proxy(java.net.Proxy.NO_PROXY)
                .dns(okhttp3.Dns.SYSTEM)
                .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
            val request = okhttp3.Request.Builder()
                .url(url)
                .header("Cache-Control", "no-cache")
                .header("User-Agent", "okhttp/3.15")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                val body = response.body()?.string().orEmpty()
                if (body.isBlank()) return@use false
                val decoded = com.github.tvbox.osc.api.ApiConfig.FindResult(body, null)
                val trimmed = decoded.trim()
                val jsonText = if (trimmed.startsWith("{")) trimmed else {
                    val start = trimmed.indexOf('{')
                    val end = trimmed.lastIndexOf('}')
                    if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
                }
                val json = org.json.JSONObject(jsonText)
                (json.optJSONArray("sites")?.length() ?: 0) > 0 ||
                    (json.optJSONArray("urls")?.length() ?: 0) > 0
            }
        }.getOrDefault(false)
        if (ok) return@withContext true
        if (attempt < 1) kotlinx.coroutines.delay(600)
    }
    false
}
