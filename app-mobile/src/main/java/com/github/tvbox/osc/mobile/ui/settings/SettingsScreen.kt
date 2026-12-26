package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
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
    onShortDramaSources: () -> Unit = {},
    onThemeSetting: () -> Unit = {},
    onRfwTheme: () -> Unit = {},
    onNavigationSetting: () -> Unit = {},
    onDanmakuStyleSetting: () -> Unit = {},
    onPlaybackSetting: () -> Unit = {},
    onAiSubtitleSetting: () -> Unit = {},
    onChangelog: () -> Unit = {},
    onContributors: () -> Unit = {},
    onSponsors: () -> Unit = {},
    onCacheCleared: () -> Unit = {},
    onCacheManage: () -> Unit = {},
    onDownloads: () -> Unit = {},
    onLogSettings: () -> Unit = {},
    onPluginManager: () -> Unit = {},
    onBackupSync: () -> Unit = {},
    onAi: () -> Unit = {},
) {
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
    var showKeepAlive by remember { mutableStateOf(false) }
    var keepAliveVersion by remember { mutableStateOf(0) }
    var showDoh by remember { mutableStateOf(false) }
    var dohVersion by remember { mutableStateOf(0) }
    var aiKeyVersion by remember { mutableStateOf(0) }
    var showMascotSign by remember { mutableStateOf(false) }
    LaunchedEffect(showMascotSign) { if (showMascotSign) { kotlinx.coroutines.delay(1400); showMascotSign = false; onAi() } }
    val tmdbConfigured = remember { com.github.tvbox.osc.mobile.tmdb.TmdbApi.isConfigured }
    var installedPluginCount by remember { mutableStateOf<Int?>(null) }

    // 接口验证锁：登录生成的「影视车」接口直连拉取成功（绕缓存、解析出站源）才解锁设置页；
    // 拉取不成功设置页所有功能锁定，点击弹内部使用提示，只有「退出登录」可点。
    // 本进程已验证通过的账号先解锁显示，后台复验失败再锁；锁定期间每 15 秒自动复验，恢复自动解锁。
    var settingsUnlocked by remember {
        mutableStateOf(SettingsLockState.verifiedUrl.isNotBlank() && SettingsLockState.verifiedUrl == InternalAuth.loginUrl())
    }
    var settingsChecking by remember { mutableStateOf(!settingsUnlocked) }
    var showSettingsLock by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            val url = InternalAuth.loginUrl()
            if (url.isBlank()) {
                settingsUnlocked = false
                settingsChecking = false
                break
            }
            if (!settingsUnlocked) settingsChecking = true
            val ok = verifyInternalApi(url)
            settingsChecking = false
            if (ok) {
                SettingsLockState.verifiedUrl = url
                settingsUnlocked = true
                break
            }
            SettingsLockState.verifiedUrl = ""
            settingsUnlocked = false
            kotlinx.coroutines.delay(15_000)
        }
    }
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
            .verticalScroll(settingsScroll)
            .padding(
                start = 16.dp,
                top = 8.dp,
                end = 16.dp,
                bottom = com.github.tvbox.osc.mobile.ui.adaptive.bottomNavClearance(
                    132.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
            )
            .then(if (twoColumns) Modifier else Modifier.readableWidth()),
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
            com.github.tvbox.osc.mobile.ui.ai.AiMascot(
                Modifier.size(40.dp).clickable { if (settingsUnlocked) showMascotSign = true else showSettingsLock = true },
            )
        }

        if (!settingsUnlocked) {
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.errorContainer)
                    .clickable { showSettingsLock = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text(
                    if (settingsChecking) "正在验证接口，验证通过后解锁设置…"
                    else "接口验证未通过，设置已锁定（仅退出登录可用）",
                    fontSize = 13.sp,
                    color = scheme.onErrorContainer,
                )
            }
        }

        val contentGroups: @Composable () -> Unit = {
            SettingsGroup("内容源") {
                ExtensionRows("内容源", before = true)
                SettingsRow(icon = Icons.Rounded.Link, iconColor = SettingsTint.Blue, title = "接口配置", onClick = guard(onEditApi))
                SettingsRow(icon = Icons.Rounded.LiveTv, iconColor = SettingsTint.Red, title = "直播配置", onClick = guard(onLiveConfig))
                SettingsRow(icon = Icons.Rounded.VideoLibrary, iconColor = SettingsTint.Orange, title = "短剧源归类", onClick = guard(onShortDramaSources))
                SettingsRow(icon = Icons.Rounded.Movie, iconColor = SettingsTint.Teal, title = "TMDB 配置",
                    value = if (tmdbConfigured) "已配置" else "未配置",
                    onClick = guard(onTmdbConfig),
                    divider = hasTrailing("内容源"),
                )
                ExtensionRows("内容源", before = false)
            }

            SettingsGroup("播放") {
                ExtensionRows("播放", before = true)
                SettingsRow(icon = Icons.Rounded.SmartDisplay, iconColor = SettingsTint.Green, title = "播放设置", value = playbackSubtitle(), onClick = guard(onPlaybackSetting))
                SettingsRow(icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Pink, title = "弹幕外观",
                    value = remember(danmakuStyleVersion) { com.github.tvbox.osc.mobile.ui.danmaku.danmakuStyleSubtitle() },
                    onClick = guard(onDanmakuStyleSetting),
                    divider = hasTrailing("播放"),
                )
                ExtensionRows("播放", before = false)
            }
        }
        val otherGroups: @Composable () -> Unit = {
            SettingsGroup("个性化") {
                ExtensionRows("个性化", before = true)
                SettingsRow(icon = Icons.Rounded.Palette, iconColor = SettingsTint.Purple, title = "主题与外观", value = themeSubtitle(themeConfig), onClick = guard(onThemeSetting))
                SettingsRow(icon = Icons.Rounded.DashboardCustomize, iconColor = SettingsTint.Pink, title = "首页DIY",
                    onClick = guard(onRfwTheme),
                )
                SettingsRow(icon = Icons.Rounded.ViewWeek, iconColor = SettingsTint.Teal, title = "底部导航栏",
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

            SettingsGroup("服务与存储") {
                ExtensionRows("服务与存储", before = true)
                SettingsRow(icon = Icons.Rounded.SmartToy, iconColor = SettingsTint.Purple, title = "AI 助手",
                    value = remember(aiKeyVersion) {
                        if (com.github.tvbox.osc.mobile.data.AiAssistant.userKey().isNotBlank()) "自填 Key · " + com.github.tvbox.osc.mobile.data.AiAssistant.model()
                        else if (com.github.tvbox.osc.mobile.data.AiAssistant.hasBuiltinKey()) "内置 Key · " + com.github.tvbox.osc.mobile.data.AiAssistant.model()
                        else "未填 Key"
                    },
                    onClick = guard(onAi))
                SettingsRow(icon = Icons.Rounded.Dns, iconColor = SettingsTint.Cyan, title = "DoH 切换",
                    value = remember(dohVersion) {
                        com.github.tvbox.osc.util.OkGoHelper.DOH_PROVIDER_NAMES[
                            com.github.tvbox.osc.util.OkGoHelper.dohChoice()
                        ]
                    },
                    onClick = guard { showDoh = true })
                SettingsRow(icon = Icons.Rounded.Backup, iconColor = SettingsTint.Blue, title = "备份与同步",
                    value = "本地备份 · WebDAV", onClick = guard(onBackupSync))
                SettingsRow(icon = Icons.Rounded.Download, iconColor = SettingsTint.Blue, title = "下载与缓存",
                    value = "手动下载 · 离线播放", onClick = guard(onDownloads))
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
                SettingsRow(icon = Icons.Rounded.CleaningServices, iconColor = SettingsTint.Teal, title = "存储与缓存",
                    value = cacheSize ?: "计算中…",
                    onClick = guard(onCacheManage),
                )
                SettingsRow(icon = Icons.Rounded.BugReport, iconColor = SettingsTint.Red, title = "日志与诊断",
                    value = "崩溃日志 · 问题排查",
                    onClick = guard(onLogSettings),
                    divider = hasTrailing("服务与存储"),
                )
                ExtensionRows("服务与存储", before = false)
            }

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
        val tailGroups: @Composable () -> Unit = {
            SettingsGroup("其他") {
                ExtensionRows("其他", before = true)
                SettingsRow(icon = Icons.Rounded.Tune, iconColor = SettingsTint.Green, title = "插件管理",
                    value = installedPluginCount?.let { "$it 个已安装 · 独立更新" } ?: "读取中…",
                    onClick = guard(onPluginManager),
                )
                SettingsRow(icon = Icons.Rounded.History, iconColor = SettingsTint.Cyan, title = "更新日志",
                    value = "v${versionName(context)}",
                    onClick = guard(onChangelog),
                )
                SettingsRow(icon = Icons.Rounded.Favorite, iconColor = SettingsTint.Red, title = "赞助榜",
                    value = "感谢支持影视车的朋友",
                    onClick = guard(onSponsors),
                )
                SettingsRow(icon = Icons.Rounded.Gavel, iconColor = SettingsTint.Brown, title = "免责声明", onClick = guard { showDisclaimer = true })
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

        if (twoColumns) {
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




/** 本进程内已验证通过的登录接口地址：重进设置页先解锁，后台复验失败再锁。 */
private object SettingsLockState {
    @Volatile var verifiedUrl: String = ""
}

/**
 * 直连拉取登录生成的接口验证账号：绕过 ApiConfig 的缓存兜底（拉取失败吃缓存也算成功，不能拿来验证），
 * 响应经 FindResult 解密后能解析出站源（sites）或接口集合（urls）才算拉取成功。
 * 网络抖动重试 3 次，避免正常账号因一时断网被锁。
 */
private suspend fun verifyInternalApi(url: String): Boolean = withContext(Dispatchers.IO) {
    repeat(3) { attempt ->
        val ok = runCatching {
            val base = com.github.tvbox.osc.util.OkGoHelper.getDefaultClient()
                ?: com.github.catvod.net.OkHttp.client()
            val client = base.newBuilder()
                .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val request = okhttp3.Request.Builder()
                .url(url)
                .header("Cache-Control", "no-cache")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use false
                val body = response.body()?.string().orEmpty()
                if (body.isBlank()) return@use false
                val decoded = com.github.tvbox.osc.api.ApiConfig.FindResult(body, null)
                val json = org.json.JSONObject(decoded)
                (json.optJSONArray("sites")?.length() ?: 0) > 0 ||
                    (json.optJSONArray("urls")?.length() ?: 0) > 0
            }
        }.getOrDefault(false)
        if (ok) return@withContext true
        if (attempt < 2) kotlinx.coroutines.delay(800)
    }
    false
}
