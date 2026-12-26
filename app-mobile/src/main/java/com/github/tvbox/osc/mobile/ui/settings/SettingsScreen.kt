package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import androidx.compose.foundation.clickable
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
    var showSponsors by remember { mutableStateOf(false) }
    var showKeepAlive by remember { mutableStateOf(false) }
    var keepAliveVersion by remember { mutableStateOf(0) }
    var showDoh by remember { mutableStateOf(false) }
    var dohVersion by remember { mutableStateOf(0) }
    var aiKeyVersion by remember { mutableStateOf(0) }
    var showMascotSign by remember { mutableStateOf(false) }
    LaunchedEffect(showMascotSign) { if (showMascotSign) { kotlinx.coroutines.delay(1400); showMascotSign = false; onAi() } }
    val tmdbConfigured = remember { com.github.tvbox.osc.mobile.tmdb.TmdbApi.isConfigured }
    var installedPluginCount by remember { mutableStateOf<Int?>(null) }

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
                onClick = { onExtensionEntry(entry) },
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
                Modifier.size(40.dp).clickable { showMascotSign = true },
            )
        }

        val contentGroups: @Composable () -> Unit = {
            SettingsGroup("内容源") {
                ExtensionRows("内容源", before = true)
                SettingsRow(icon = Icons.Rounded.Link, iconColor = SettingsTint.Blue, title = "接口配置", onClick = onEditApi)
                SettingsRow(icon = Icons.Rounded.LiveTv, iconColor = SettingsTint.Red, title = "直播配置", onClick = onLiveConfig)
                SettingsRow(icon = Icons.Rounded.VideoLibrary, iconColor = SettingsTint.Orange, title = "短剧源归类", onClick = onShortDramaSources)
                SettingsRow(icon = Icons.Rounded.Movie, iconColor = SettingsTint.Teal, title = "TMDB 配置",
                    value = if (tmdbConfigured) "已配置" else "未配置",
                    onClick = onTmdbConfig,
                    divider = hasTrailing("内容源"),
                )
                ExtensionRows("内容源", before = false)
            }

            SettingsGroup("播放") {
                ExtensionRows("播放", before = true)
                SettingsRow(icon = Icons.Rounded.SmartDisplay, iconColor = SettingsTint.Green, title = "播放设置", value = playbackSubtitle(), onClick = onPlaybackSetting)
                SettingsRow(icon = Icons.Rounded.Subtitles, iconColor = SettingsTint.Pink, title = "弹幕外观",
                    value = remember(danmakuStyleVersion) { com.github.tvbox.osc.mobile.ui.danmaku.danmakuStyleSubtitle() },
                    onClick = onDanmakuStyleSetting,
                    divider = hasTrailing("播放"),
                )
                ExtensionRows("播放", before = false)
            }
        }
        val otherGroups: @Composable () -> Unit = {
            SettingsGroup("个性化") {
                ExtensionRows("个性化", before = true)
                SettingsRow(icon = Icons.Rounded.Palette, iconColor = SettingsTint.Purple, title = "主题与外观", value = themeSubtitle(themeConfig), onClick = onThemeSetting)
                SettingsRow(icon = Icons.Rounded.DashboardCustomize, iconColor = SettingsTint.Pink, title = "首页DIY",
                    onClick = onRfwTheme,
                )
                SettingsRow(icon = Icons.Rounded.ViewWeek, iconColor = SettingsTint.Teal, title = "底部导航栏",
                    value = if (themeConfig.navigation.enabled) {
                        "${themeConfig.navigation.layout.label} · ${themeConfig.navigation.material.label}"
                    } else {
                        "跟随主题"
                    },
                    onClick = onNavigationSetting,
                )
                SettingsRow(icon = Icons.Rounded.Wallpaper, iconColor = SettingsTint.Indigo, title = "壁纸背景", value = wallpaperSubtitle(wallpaperState), onClick = onWallpaperSetting,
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
                    onClick = onAi)
                SettingsRow(icon = Icons.Rounded.Dns, iconColor = SettingsTint.Cyan, title = "DoH 切换",
                    value = remember(dohVersion) {
                        com.github.tvbox.osc.util.OkGoHelper.DOH_PROVIDER_NAMES[
                            com.github.tvbox.osc.util.OkGoHelper.dohChoice()
                        ]
                    },
                    onClick = { showDoh = true })
                SettingsRow(icon = Icons.Rounded.Backup, iconColor = SettingsTint.Blue, title = "备份与同步",
                    value = "本地备份 · WebDAV", onClick = onBackupSync)
                SettingsRow(icon = Icons.Rounded.Download, iconColor = SettingsTint.Blue, title = "下载与缓存",
                    value = "手动下载 · 离线播放", onClick = onDownloads)
                SettingsRow(icon = Icons.Rounded.Shield, iconColor = SettingsTint.Green, title = "防杀进程",
                    value = remember(keepAliveVersion) {
                        val ka = com.github.tvbox.osc.mobile.data.keepalive.KeepAlive
                        when {
                            !ka.areNotificationsEnabled(context) -> "通知未开 · 点此开启"
                            !ka.isIgnoringBatteryOptimizations(context) -> "未忽略电池优化 · 点此授权"
                            else -> "通知与电池优化已开"
                        }
                    },
                    onClick = { keepAliveVersion++; showKeepAlive = true })
                SettingsRow(icon = Icons.Rounded.Shield, iconColor = SettingsTint.Teal, title = "后台运行设置",
                    value = "自启动 · 后台放行",
                    onClick = { com.github.tvbox.osc.mobile.data.keepalive.KeepAlive.openBackgroundSettings(context) })
                SettingsRow(icon = Icons.Rounded.CleaningServices, iconColor = SettingsTint.Teal, title = "存储与缓存",
                    value = cacheSize ?: "计算中…",
                    onClick = onCacheManage,
                )
                SettingsRow(icon = Icons.Rounded.BugReport, iconColor = SettingsTint.Red, title = "日志与诊断",
                    value = "崩溃日志 · 问题排查",
                    onClick = onLogSettings,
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
                            onClick = { onExtensionEntry(entry) },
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
                    onClick = onPluginManager,
                )
                SettingsRow(icon = Icons.Rounded.History, iconColor = SettingsTint.Cyan, title = "更新日志",
                    value = "v${versionName(context)}",
                    onClick = onChangelog,
                )
                SettingsRow(icon = Icons.Rounded.Favorite, iconColor = SettingsTint.Red, title = "赞助榜",
                    value = "感谢支持影视车的朋友",
                    onClick = { showSponsors = true },
                )
                SettingsRow(icon = Icons.Rounded.Gavel, iconColor = SettingsTint.Brown, title = "免责声明", onClick = { showDisclaimer = true })
                SettingsRow(icon = Icons.Rounded.Logout, iconColor = SettingsTint.Red, title = "退出登录",
                    value = InternalAuth.savedUser().ifBlank { null },
                    onClick = {
                        InternalAuth.clear()
                        (context as? android.app.Activity)?.recreate()
                    },
                )
                SettingsRow(icon = Icons.Rounded.Info, iconColor = SettingsTint.Blue, title = "关于影视车",
                    value = "v${versionName(context)}",
                    onClick = onAbout,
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
    if (showSponsors) {
        SponsorsDialog(onDismiss = { showSponsors = false })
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


/** 赞助榜：名单在官网静态文件 sponsors.json，改名单大家刷新即可看到，无需更新软件 */
@Composable
private fun SponsorsDialog(onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("正在同步赞助名单…") }
    LaunchedEffect(Unit) {
        text = withContext(Dispatchers.IO) {
            runCatching {
                val conn = (java.net.URL("https://yingshiche.pages.dev/sponsors.json")
                    .openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 8000; readTimeout = 8000
                    setRequestProperty("Cache-Control", "no-cache")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val root = org.json.JSONObject(body)
                val entries = root.optJSONArray("entries")
                val sb = StringBuilder()
                root.optString("description").takeIf { it.isNotBlank() }?.let { sb.append(it).append("\n\n") }
                val count = entries?.length() ?: 0
                if (count == 0) {
                    sb.append(root.optString("note").ifBlank { "虚位以待，等你来上榜。" }).append("\n\n")
                } else {
                    for (i in 0 until count) {
                        val e = entries!!.optJSONObject(i) ?: continue
                        val name = e.optString("name").ifBlank { "热心朋友" }
                        val amount = e.optString("amount")
                        val msg = e.optString("message")
                        sb.append("${i + 1}. ").append(name)
                        if (amount.isNotBlank()) sb.append(" · ").append(amount)
                        if (msg.isNotBlank()) sb.append("\n    ").append(msg)
                        sb.append("\n")
                    }
                }
                // 前三名没满时虚位以待占位（与官网一致）
                for (i in count until 3) {
                    sb.append("${i + 1}. 虚位以待 · 等你来上榜\n")
                }
                root.optString("updatedAt").takeIf { it.isNotBlank() }?.let { sb.append("\n名单更新于 ").append(it) }
                sb.toString().trim()
            }.getOrElse { "赞助名单同步失败，检查网络后重试。\n名单在官网 yingshiche.pages.dev，同步好了打开这里就能看到。" }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("赞助榜") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(text)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("知道了") } },
    )
}
