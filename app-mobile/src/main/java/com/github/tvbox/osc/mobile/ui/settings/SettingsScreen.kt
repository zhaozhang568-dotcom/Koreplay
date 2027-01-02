package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ViewWeek
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.cache.CacheCenter
import com.github.tvbox.osc.mobile.extension.MobileExtensions
import com.github.tvbox.osc.mobile.extension.SettingsEntry
import com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.ui.FestivalSplashPrefs
import com.github.tvbox.osc.mobile.ui.Page
import com.github.tvbox.osc.mobile.ui.adaptive.NavigationScrollToTop
import com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.tabContentPadding
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import com.github.tvbox.osc.mobile.ui.danmaku.danmakuStyleSubtitle
import com.github.tvbox.osc.mobile.ui.home.rfw.RfwThemeStore
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperState
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.hasValidWallpaper
import com.github.tvbox.osc.player.danmu.DanmuStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SettingsMenuItem(
    val title: String,
    val icon: ImageVector,
    val tint: Color,
    val value: String? = null,
    val subtitle: String? = null,
    val keywords: String = "",
    val links: () -> List<SettingsSearchLink> = { emptyList() },
    val open: (SettingsSearchLink?) -> Unit,
)

/** 设置首页的分组和搜索入口共用同一份菜单。 */
@Composable
internal fun SettingsScreen(
    onOpenPage: (Page, SettingsSearchLocation?) -> Unit,
    onExtensionEntry: (SettingsEntry, SettingsSearchLocation?) -> Unit,
    onAbout: () -> Unit,
    onPluginManager: () -> Unit,
    // 影视车定制入口（无对应 Page 的走回调）：AI 助手、赞助荣誉墙、离线下载
    onAi: () -> Unit = {},
    onSponsors: () -> Unit = {},
    onDownloads: () -> Unit = {},
    // 兼容旧调用方的页面回调：跳转已统一走 onOpenPage（带搜索定位），
    // 这些参数保留只为调用方不必同步改名，不再单独触发。
    onAiSubtitle: () -> Unit = {},
    onBackupSync: () -> Unit = {},
    onCacheCleared: () -> Unit = {},
    onLiveConfig: () -> Unit = {},
    onTmdbConfig: () -> Unit = {},
    onWallpaperSetting: () -> Unit = {},
    onSpecialSources: () -> Unit = {},
    onThemeSetting: () -> Unit = {},
    onRfwTheme: () -> Unit = {},
    onNavigationSetting: () -> Unit = {},
    onDanmakuStyleSetting: () -> Unit = {},
    onPlaybackSetting: () -> Unit = {},
    onChangelog: () -> Unit = {},
    onCacheManage: () -> Unit = {},
    onLogSettings: () -> Unit = {},
) {
    // TV 版 AI 只保留 AI 字幕：不进 AI 助手聊天，设置行直达字幕设置，吉祥物也不显示；手机不变
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    // null 只显示搜索图标，空字符串表示已展开、等待输入。
    var searchQuery by rememberSaveable { mutableStateOf<String?>(null) }
    val themeConfig by ThemeState.config.collectAsStateWithLifecycle()
    val wallpaperState by WallpaperStore.state.collectAsStateWithLifecycle()
    var cacheSize by remember { mutableStateOf<String?>(null) }
    var installedPluginCount by remember { mutableStateOf<Int?>(null) }
    var showDisclaimer by remember { mutableStateOf(false) }
    var showQrSync by remember { mutableStateOf(false) }
    var showKeepAlive by remember { mutableStateOf(false) }
    var keepAliveVersion by remember { mutableStateOf(0) }
    var showDoh by remember { mutableStateOf(false) }
    var dohVersion by remember { mutableStateOf(0) }
    var aiKeyVersion by remember { mutableStateOf(0) }
    var showMascotSign by remember { mutableStateOf(false) }
    LaunchedEffect(showMascotSign) { if (showMascotSign) { delay(1400); showMascotSign = false; onAi() } }
    val tmdbConfigured = remember { TmdbApi.isConfigured }
    val danmakuStyleVersion = DanmuStyle.current().version
    val danmakuSubtitle = remember(danmakuStyleVersion) { danmakuStyleSubtitle() }
    val aiKeySummary = remember(aiKeyVersion) {
        if (com.github.tvbox.osc.mobile.data.AiAssistant.userKey().isNotBlank()) "自填 Key · " + com.github.tvbox.osc.mobile.data.AiAssistant.model()
        else if (com.github.tvbox.osc.mobile.data.AiAssistant.hasBuiltinKey()) "内置 Key · " + com.github.tvbox.osc.mobile.data.AiAssistant.model()
        else "未填 Key"
    }
    val dohSummary = remember(dohVersion) {
        com.github.tvbox.osc.util.OkGoHelper.DOH_PROVIDER_NAMES[
            com.github.tvbox.osc.util.OkGoHelper.dohChoice()
        ]
    }
    val keepAliveSummary = remember(keepAliveVersion) {
        val ka = com.github.tvbox.osc.mobile.data.keepalive.KeepAlive
        when {
            !ka.areNotificationsEnabled(context) -> "通知未开 · 点此开启"
            !ka.isIgnoringBatteryOptimizations(context) -> "未忽略电池优化 · 点此授权"
            else -> "通知与电池优化已开"
        }
    }
    val version = remember(context) { "v${versionName(context)}" }

    // 接口验证：进设置时只验一次（本进程内记住结果，不反复验、不在启动时验），
    // 只验登录生成的「影视车」接口；当前是本地/自定义接口时不触发验证。
    // 设置不再锁定：验证中、离线、超时都能正常用设置；只有服务器有响应却
    // 拉不到站源（账号失效）才提示验证失败并踢回登录。验证走干净直连客户端，
    // 不吃当前接口的代理/hosts/DoH 污染。
    var settingsChecking by remember { mutableStateOf(false) }
    var showVerifyFailed by remember { mutableStateOf(false) }
    fun runVerifyOnce() {
        if (settingsChecking || showVerifyFailed) return
        val url = InternalAuth.loginUrl()
        if (url.isBlank() || !isInternalCurrentApi(url)) return
        if (sessionVerifiedUrl == url) return
        settingsChecking = true
        scope.launch {
            val result = verifyInternalApi(url)
            settingsChecking = false
            when (result) {
                VerifyResult.Passed -> sessionVerifiedUrl = url
                VerifyResult.Rejected -> showVerifyFailed = true
                // 离线/超时不踢、不锁，本次进程内不再重试，避免反复打扰
                VerifyResult.Unreachable -> sessionVerifiedUrl = url
            }
        }
    }
    LaunchedEffect(Unit) { runVerifyOnce() }
    // 设置不锁定，菜单行与搜索结果跳转直接执行
    fun guardRun(action: () -> Unit) { action() }

    LaunchedEffect(Unit) {
        // 首页DIY 的主题文件读取与解析提前在后台做掉，第一次点进去不用现场解析十几套主题
        delay(600)
        RfwThemeStore.prewarm(context)
    }
    LaunchedEffect(Unit) {
        // 和「存储与缓存」页同一份统计（同样的目录归类、同样的单位换算），两边数字对得上
        cacheSize = runCatching { formatBytes(CacheCenter.scan(context).total) }.getOrNull()
        installedPluginCount = runCatching {
            withContext(Dispatchers.IO) {
                PluginPackageInstaller.installedPlugins(context).size
            }
        }.getOrNull()
    }

    fun page(
        title: String,
        icon: ImageVector,
        tint: Color,
        destination: Page,
        value: String? = null,
        subtitle: String? = null,
        keywords: String = "",
        extraLinks: List<SettingsSearchLink> = emptyList(),
    ) = SettingsMenuItem(
        title, icon, tint, value, subtitle, keywords,
        { settingsSearchLinks[destination].orEmpty() + extraLinks },
    ) { link ->
        guardRun { onOpenPage(link?.page ?: destination, link?.location) }
    }

    fun custom(
        title: String,
        icon: ImageVector,
        tint: Color,
        value: String? = null,
        subtitle: String? = null,
        keywords: String = "",
        open: () -> Unit,
    ) = SettingsMenuItem(title, icon, tint, value, subtitle, keywords) { guardRun(open) }

    val groups = linkedMapOf(
        "内容源" to listOf(
            page("接口配置", Icons.Rounded.Link, SettingsTint.Blue, Page.ApiList, keywords = "接口 站源 API 订阅"),
            page("直播配置", Icons.Rounded.LiveTv, SettingsTint.Red, Page.LiveConfig, keywords = "直播源 IPTV m3u"),
            page("特殊源归类", Icons.Rounded.VideoLibrary, SettingsTint.Orange, Page.SpecialSources,
                subtitle = if (tvMode) "短剧、听书" else "短剧、小说、漫画、听书"),
            page("TMDB 配置", Icons.Rounded.Movie, SettingsTint.Teal, Page.TmdbConfig,
                value = if (tmdbConfigured) "已配置" else "未配置"),
            // 扫码同步只保留这一行，设置页顶部不再重复放扫码图标
            custom(
                if (tvMode) "扫码同步 / 推送" else "扫码同步到电视",
                Icons.Rounded.QrCodeScanner, SettingsTint.Blue,
                subtitle = if (tvMode) "用手机扫码同步密钥，或推送接口、直播、视频到电视"
                else "扫电视二维码，同步密钥、登录账号，或推送接口、直播、视频",
                keywords = "扫码 二维码 同步电视 推送 密钥 登录账号",
            ) { showQrSync = true },
        ),
        "播放" to buildList {
            add(page("播放设置", Icons.Rounded.SmartDisplay, SettingsTint.Green, Page.PlaybackSetting,
                value = playbackSubtitle(tvMode),
                // 黑屏检测开关只手机端有（播放设置里），目录未收录，这里补进搜索索引
                extraLinks = if (tvMode) emptyList() else listOf(
                    SettingsSearchLink("黑屏检测自动恢复", "黑屏 有声音没画面 自动切软解 换内核"),
                )))
            // 手机端不在设置页放 AI 字幕入口：机器人（AI 助手）页开关旁齿轮已有详细设置，
            // 设置页再放就是重复（2026-12-30 合入设置搜索时曾带回）。合上游/重构设置菜单时勿再加回；
            // TV 端保留原位（服务与存储组，见下）。
            add(page("弹幕外观", Icons.Rounded.Subtitles, SettingsTint.Pink, Page.DanmakuStyleSetting,
                value = danmakuSubtitle))
        },
        "个性化" to buildList {
            add(page("主题与外观", Icons.Rounded.Palette, SettingsTint.Purple, Page.ThemeSetting,
                value = themeSubtitle(themeConfig), keywords = "界面 皮肤"))
            // 个性化启动页在设置「个性化」组单独露一行（手机独有，TV 启动视频不变、不加此行）；
            // 点进去直达「主题与外观」里的个性化启动页组（开关 + 平时/14 节日预览），
            // 不再埋在主题页里让用户找不到入口。合上游/重构设置菜单时勿删此行。
            if (!tvMode) add(custom("个性化启动页", Icons.Rounded.SmartToy, SettingsTint.Amber,
                value = when {
                    FestivalSplashPrefs.dailyEnabled() && FestivalSplashPrefs.enabled() -> "平时 · 14 个节日"
                    FestivalSplashPrefs.enabled() -> "节日主题"
                    FestivalSplashPrefs.dailyEnabled() -> "平时启动图"
                    else -> "已关闭"
                },
                keywords = "启动页 启动图 节日启动页 平时启动图 预览启动页") {
                onOpenPage(Page.ThemeSetting, SettingsSearchLocation("个性化启动页"))
            })
            // TV 砍独立「首页DIY」入口，首页布局合并进「主题与外观」；手机保留完整 DIY
            if (!tvMode) add(page("首页DIY", Icons.Rounded.DashboardCustomize, SettingsTint.Pink, Page.RfwTheme,
                keywords = "首页布局 首页主题"))
            if (!tvMode) add(page("底部导航栏", Icons.Rounded.ViewWeek, SettingsTint.Teal, Page.NavigationSetting,
                value = if (themeConfig.navigation.enabled) {
                    "${themeConfig.navigation.layout.label} · ${themeConfig.navigation.material.label}"
                } else {
                    "跟随主题"
                },
                keywords = "底栏 侧栏 标签栏 tab"))
            add(page("壁纸背景", Icons.Rounded.Wallpaper, SettingsTint.Indigo, Page.WallpaperSetting,
                value = wallpaperSubtitle(wallpaperState)))
        },
        "服务与存储" to buildList {
            if (tvMode) {
                add(page("AI 字幕", Icons.Rounded.Translate, SettingsTint.Purple, Page.AiSubtitle,
                    subtitle = "播放时自动生成字幕", keywords = "字幕翻译"))
            } else {
                add(custom("AI 助手", Icons.Rounded.SmartToy, SettingsTint.Purple,
                    value = aiKeySummary, keywords = "AI 助手 模型 Key 聊天") { onAi() })
            }
            add(custom("DoH 切换", Icons.Rounded.Dns, SettingsTint.Cyan,
                value = dohSummary, keywords = "DoH DNS 加密DNS 防劫持") { showDoh = true })
            if (!tvMode) add(page("备份与同步", Icons.Rounded.Backup, SettingsTint.Blue, Page.BackupSync,
                value = "本地备份 · WebDAV"))
            // 下载只留这一个入口：新离线下载任务、已完成与旧任务都在同一页（旧任务页签）；
            // 离线下载插件不再往设置里登记第二行，合上游/重构设置菜单时勿再加回重复入口。
            // 缓存清理与缓存策略在下方「存储与缓存」，不在本行。
            if (!tvMode) add(custom("离线下载", Icons.Rounded.Download, SettingsTint.Blue,
                value = "下载任务 · 已完成 · 旧任务",
                keywords = "下载 离线下载 离线播放 我的下载 旧任务 手动下载") { onDownloads() })
            // TV 版去掉防杀进程和后台运行设置（电视上没用）；手机保留
            if (!tvMode) {
                add(custom("防杀进程", Icons.Rounded.Shield, SettingsTint.Green,
                    value = keepAliveSummary, keywords = "保活 后台 通知 电池优化") {
                    keepAliveVersion++; showKeepAlive = true
                })
                add(custom("后台运行设置", Icons.Rounded.Shield, SettingsTint.Teal,
                    value = "自启动 · 后台放行", keywords = "自启动 后台放行 保活") {
                    com.github.tvbox.osc.mobile.data.keepalive.KeepAlive.openBackgroundSettings(context)
                })
            }
            add(page("存储与缓存", Icons.Rounded.CleaningServices, SettingsTint.Teal, Page.CacheManage,
                value = cacheSize ?: "计算中…"))
            if (!tvMode) add(page("日志与诊断", Icons.Rounded.BugReport, SettingsTint.Red, Page.LogSettings,
                value = "崩溃日志 · 问题排查"))
        },
        "其他" to buildList {
            if (!tvMode) add(custom("插件管理", Icons.Rounded.Tune, SettingsTint.Green,
                value = installedPluginCount?.let { "$it 个已安装 · 独立更新" } ?: "读取中…",
                keywords = "安装插件 更新插件 卸载插件 插件市场") { onPluginManager() })
            add(page("更新日志", Icons.Rounded.History, SettingsTint.Cyan, Page.Changelog,
                value = version, keywords = "版本记录 版本历史 更新记录"))
            add(custom("赞助荣誉墙", Icons.Rounded.Favorite, SettingsTint.Red,
                value = "感谢支持影视车的朋友", keywords = "赞助 荣誉墙 支持") { onSponsors() })
            if (!tvMode) add(custom("免责声明", Icons.Rounded.Gavel, SettingsTint.Brown) { showDisclaimer = true })
            // 退出登录
            add(SettingsMenuItem("退出登录", Icons.Rounded.Logout, SettingsTint.Red,
                value = InternalAuth.savedUser().ifBlank { null },
                keywords = "退出 登录 账号") {
                InternalAuth.clear()
                (context as? android.app.Activity)?.recreate()
            })
            add(custom("关于影视车", Icons.Rounded.Info, SettingsTint.Blue,
                value = version, keywords = "版本号 官网 反馈 许可 开源协议 关于") { onAbout() })
        },
    )
    // 扩展插件登记的设置项：order < 0 排在该组本体行前面，其余排在后面；
    // 不认识的分组标题各自成组，放在「其他」前面
    val extensionEntries = remember {
        runCatching { MobileExtensions.registry.settingsEntries }.getOrDefault(emptyList())
    }
    val extensions = remember(extensionEntries) { extensionEntries.groupBy { it.group } }
    val groupOrder = remember(extensions) {
        groups.keys.toList().dropLast(1) + (extensions.keys - groups.keys) + groups.keys.last()
    }
    val menu = groupOrder.associateWith { group ->
        val (leading, trailing) = extensions[group].orEmpty().partition { it.order < 0 }
        fun extensionItem(entry: SettingsEntry) = SettingsMenuItem(
            entry.title, entry.icon, entry.iconColor,
            value = runCatching { entry.value() }.getOrNull(),
            links = {
                entry.searchLinks.map {
                    SettingsSearchLink(it.title, it.keywords, SettingsSearchLocation(it.anchor, it.section), path = it.section)
                }
            },
        ) { link -> guardRun { onExtensionEntry(entry, link?.location) } }
        leading.map(::extensionItem) + groups[group].orEmpty() + trailing.map(::extensionItem)
    }
    // 搜索索引按需构建：展开搜索并输入后才建，不拖设置页首帧。
    fun buildSearchEntries(menu: Map<String, List<SettingsMenuItem>>): List<SettingsSearchResult> =
        menu.flatMap { (group, items) ->
            items.flatMap { item ->
                val path = "$group › ${item.title}"
                listOf(
                    SettingsSearchResult(
                        title = item.title,
                        path = group,
                        keywords = "${item.keywords} ${item.subtitle.orEmpty()}",
                        icon = item.icon,
                        iconColor = item.tint,
                    ) { item.open(null) },
                ) + item.links().map { link ->
                    val linkPath = link.path?.takeUnless { it == link.title }?.let { "$path › $it" } ?: path
                    SettingsSearchResult(
                        title = link.title,
                        path = linkPath,
                        keywords = link.keywords,
                        icon = item.icon,
                        iconColor = item.tint,
                    ) { item.open(link) }
            }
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
            delay(80)
            runCatching { tvMenuFocus[tvSettingsGroup.coerceIn(0, 4)].requestFocus() }
        }
    }

    // 宽屏（横屏/平板/折叠屏展开）分组排成左右两栏，竖屏保持单列
    val twoColumns = windowLayout().widthDp >= 720
    val settingsScroll = rememberScrollState()
    var resultsScrolled by remember { mutableStateOf(false) }
    NavigationScrollToTop(settingsScroll)
    val closeSearch: () -> Unit = {
        focusManager.clearFocus()
        keyboard?.hide()
        searchQuery = null
    }
    BackHandler(enabled = searchQuery != null && !showDisclaimer, onBack = closeSearch)

    val bottomPadding = bottomNavClearance(
        132.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
    )
    val query = searchQuery.orEmpty()
    val menuScrolled = remember(settingsScroll) { derivedStateOf { settingsScroll.value > 0 } }
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .tabContentPadding()
            .imePadding()
            .then(if (tvMode || twoColumns) Modifier else Modifier.readableWidth()),
    ) {
        // 顶部只有标题 + 搜索入口（+ 手机端吉祥物），不再重复放扫码图标
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SettingsSearchHeader(searchQuery, onQueryChange = { searchQuery = it }, onClose = closeSearch)
            }
            if (!tvMode && searchQuery == null) {
                com.github.tvbox.osc.mobile.ui.ai.AiMascot(
                    Modifier
                        .padding(end = 16.dp)
                        .size(40.dp)
                        .clickable { guardRun { showMascotSign = true } },
                )
            }
        }
        SettingsHeaderDivider { if (query.isNotBlank()) resultsScrolled else menuScrolled.value }

        if (settingsChecking) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 12.dp, end = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceVariant)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    "正在验证接口…",
                    fontSize = 13.sp,
                    color = scheme.onSurfaceVariant,
                )
            }
        }

        if (query.isNotBlank()) {
            val searchEntries = remember(menu) { buildSearchEntries(menu) }
            SettingsSearchResults(
                query, searchEntries,
                Modifier.weight(1f).readableWidth().padding(horizontal = 16.dp),
                bottomPadding = bottomPadding,
                onScrolledChange = { resultsScrolled = it },
            )
        } else if (tvMode) {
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
            val knownGroups = tvMenus.map { it.first }
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 16.dp),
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
                    knownGroups.forEachIndexed { index, group ->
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
                            SettingsMenuGroup(group, menu.getValue(group))
                            // 不认识的扩展分组跟在「其他」面板后面
                            if (group == "其他") {
                                groupOrder.filter { it !in knownGroups }
                                    .forEach { SettingsMenuGroup(it, menu.getValue(it)) }
                            }
                        }
                    }
                }
            }
        } else {
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(settingsScroll)
                    .padding(start = 16.dp, end = 16.dp, bottom = bottomPadding),
            ) {
                if (twoColumns) {
                    // 右栏本来就比左栏长，「其他」挪到左边，两栏高度差不多
                    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Column(Modifier.weight(1f)) {
                            menu.keys.filter { it == "内容源" || it == "播放" || it == "其他" }
                                .forEach { SettingsMenuGroup(it, menu.getValue(it)) }
                        }
                        Column(Modifier.weight(1f)) {
                            menu.keys.filterNot { it == "内容源" || it == "播放" || it == "其他" }
                                .forEach { SettingsMenuGroup(it, menu.getValue(it)) }
                        }
                    }
                } else {
                    menu.forEach { (group, items) -> SettingsMenuGroup(group, items) }
                }
            }
        }
    }

    if (showMascotSign) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showMascotSign = false }) {
            com.github.tvbox.osc.mobile.ui.ai.MascotSignImage(Modifier.size(260.dp))
        }
    }
    if (showVerifyFailed) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("提示") },
            text = { Text("验证失败请重新登录") },
            confirmButton = {
                TextButton(onClick = {
                    showVerifyFailed = false
                    sessionVerifiedUrl = null
                    clearRememberedSettingsVerified()
                    InternalAuth.clear()
                    (context as? android.app.Activity)?.recreate()
                }) { Text("重新登录") }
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

// 只在分隔线内读取滚动状态，动画逐帧更新图层，避免触发菜单重组。
@Composable
private fun SettingsHeaderDivider(isElevated: () -> Boolean) {
    val opacity = animateFloatAsState(if (isElevated()) 1f else 0f, tween(180), label = "settingsHeaderDivider")
    HorizontalDivider(
        modifier = Modifier.graphicsLayer { alpha = opacity.value },
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
    )
}

@Composable
private fun SettingsMenuGroup(title: String, items: List<SettingsMenuItem>) {
    SettingsGroup(title) {
        items.forEachIndexed { index, item ->
            SettingsRow(
                title = item.title,
                icon = item.icon,
                iconColor = item.tint,
                value = item.value,
                subtitle = item.subtitle,
                divider = index < items.lastIndex,
                onClick = { item.open(null) },
            )
        }
    }
}

private fun wallpaperSubtitle(state: WallpaperState): String =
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

/** 本进程内已验证（或已判定离线不踢）的登录接口地址，进设置只验一次。 */
private var sessionVerifiedUrl: String? = null

private fun clearRememberedSettingsVerified() {
    runCatching { com.orhanobut.hawk.Hawk.delete(SETTINGS_VERIFIED_KEY) }
}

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

private enum class VerifyResult { Passed, Rejected, Unreachable }

/**
 * 直连拉取登录生成的接口验证账号：绕过 ApiConfig 的缓存兜底（拉取失败吃缓存也算成功，不能拿来验证），
 * 响应经 FindResult 解密后能解析出站源（sites）或接口集合（urls）才算通过。
 * 服务器有响应却拉不到站源记 Rejected（踢回登录）；离线、超时、DNS 等无响应
 * 记 Unreachable（不踢）。两次尝试都须服务器有响应才判定 Rejected，避免误踢。
 */
private suspend fun verifyInternalApi(url: String): VerifyResult = withContext(Dispatchers.IO) {
    var rejected = 0
    repeat(2) { attempt ->
        val result = runCatching {
            // 干净直连：不用 OkGoHelper 默认客户端——它带当前接口的代理规则、
            // hosts 映射与 DoH，切过本地/自定义接口后这些会污染验证请求，
            // 导致影视车接口明明能拉、验证却永远失败。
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
                // 已拿到服务器响应：拉不到站源即账号验证失败
                if (!response.isSuccessful) return@use VerifyResult.Rejected
                val body = response.body()?.string().orEmpty()
                if (body.isBlank()) return@use VerifyResult.Rejected
                val decoded = com.github.tvbox.osc.api.ApiConfig.FindResult(body, null)
                val trimmed = decoded.trim()
                val jsonText = if (trimmed.startsWith("{")) trimmed else {
                    val start = trimmed.indexOf('{')
                    val end = trimmed.lastIndexOf('}')
                    if (start >= 0 && end > start) trimmed.substring(start, end + 1) else trimmed
                }
                val json = runCatching { org.json.JSONObject(jsonText) }.getOrNull()
                    ?: return@use VerifyResult.Rejected
                if ((json.optJSONArray("sites")?.length() ?: 0) > 0 ||
                    (json.optJSONArray("urls")?.length() ?: 0) > 0
                ) VerifyResult.Passed else VerifyResult.Rejected
            }
        }.getOrDefault(VerifyResult.Unreachable)
        if (result == VerifyResult.Passed) return@withContext VerifyResult.Passed
        if (result == VerifyResult.Rejected) rejected++
        if (attempt < 1) kotlinx.coroutines.delay(600)
    }
    if (rejected == 2) VerifyResult.Rejected else VerifyResult.Unreachable
}
