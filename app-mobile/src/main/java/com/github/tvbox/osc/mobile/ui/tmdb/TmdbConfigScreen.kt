package com.github.tvbox.osc.mobile.ui.tmdb

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BrandingWatermark
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Source
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbAutoScraper
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.player.TmdbWatermarkLogo
import com.github.tvbox.osc.mobile.ui.player.watermarkAlignment
import com.github.tvbox.osc.mobile.ui.settings.SettingsBlock
import com.github.tvbox.osc.mobile.ui.settings.SettingsChoices
import com.github.tvbox.osc.mobile.ui.settings.SettingsGroup
import com.github.tvbox.osc.mobile.ui.settings.SettingsPage
import com.github.tvbox.osc.mobile.ui.settings.SettingsPrimaryButton
import com.github.tvbox.osc.mobile.ui.settings.SettingsRow
import com.github.tvbox.osc.mobile.ui.settings.SettingsSecondaryButton
import com.github.tvbox.osc.mobile.ui.settings.SettingsSlider
import com.github.tvbox.osc.mobile.ui.settings.SettingsSwitchRow
import com.github.tvbox.osc.mobile.ui.settings.settingsSearchAnchor
import com.github.tvbox.osc.mobile.ui.settings.tmdbWatermarkOptions
import com.github.tvbox.osc.mobile.ui.settings.SettingsTextField
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import kotlin.math.roundToInt

/**
 * TMDB 配置页：功能开关 → 站源匹配管理 → Access Token → 代理设置 → 底部按钮。
 * 改动只在点「保存配置」时写入。
 */
@Composable
fun TmdbConfigScreen(
    onBack: () -> Unit,
    onOpenSourceMatch: () -> Unit,
) {
    val context = LocalContext.current
    val sources = remember { ApiConfig.get().getSourceBeanList() }

    var accessToken by rememberSaveable {
        mutableStateOf(TmdbStore.accessToken)
    }
    var mdbKey by rememberSaveable { mutableStateOf(TmdbStore.mdbListKey) }
    var mdbKeyVisible by rememberSaveable { mutableStateOf(false) }
    var apiProxy by rememberSaveable { mutableStateOf(TmdbStore.apiProxy) }
    var imageProxy by rememberSaveable { mutableStateOf(TmdbStore.imageProxy) }
    var tokenVisible by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var integration by rememberSaveable { mutableStateOf(TmdbStore.integrationEnabled) }
    var inlinePlay by rememberSaveable { mutableStateOf(TmdbStore.inlinePlaybackEnabled) }
    var style2 by rememberSaveable { mutableStateOf(TmdbStore.style2Enabled) }
    var trailerAutoplay by rememberSaveable { mutableStateOf(TmdbStore.trailerAutoplayEnabled) }
    var autoScrape by rememberSaveable { mutableStateOf(TmdbStore.autoScrapeEnabled) }
    var silentSkip by rememberSaveable { mutableStateOf(TmdbStore.silentSkipEnabled) }
    var segments by rememberSaveable { mutableStateOf(TmdbStore.segmentMatchEnabled) }
    var watermark by rememberSaveable { mutableStateOf(TmdbStore.playerWatermarkEnabled) }
    var watermarkCorner by rememberSaveable { mutableIntStateOf(TmdbStore.playerWatermarkCorner) }
    var watermarkSize by rememberSaveable { mutableIntStateOf(TmdbStore.playerWatermarkSize) }
    var watermarkAlpha by rememberSaveable { mutableIntStateOf(TmdbStore.playerWatermarkAlpha) }
    // 打开集成时自动纠正依赖关系
    if (!integration && inlinePlay) inlinePlay = false

    val matchCount = remember(integration) { TmdbStore.sourceMatchEnabledCount(sources.map { it.key }) }
    // 预览用已匹配影片的 Logo，一条都没匹配过就用占位提示
    val previewLogo = remember(TmdbStore.logoLocks) {
        TmdbStore.allSavedMatches().values
            .mapNotNull { (TmdbStore.lockedLogo(it.tmdbId, it.isMovie) ?: it.logoPath)?.takeIf { path -> path.isNotEmpty() } }
            .firstOrNull()
            ?.let { TmdbApi.getImageUrl(it, "w500") }
            .orEmpty()
    }

    SettingsPage(
        title = "TMDB 配置",
        onBack = onBack,
        bottomBar = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsSecondaryButton(
                    text = "清除配置",
                    danger = true,
                    onClick = { confirmClear = true },
                    modifier = Modifier.weight(1f),
                )
                SettingsPrimaryButton(
                    text = "保存配置",
                    onClick = {
                        val token = accessToken.trim()
                        if (token.isEmpty()) {
                            Toast.makeText(context, "请填写 Access Token", Toast.LENGTH_SHORT).show()
                        } else {
                            TmdbStore.accessToken = token
                            TmdbStore.mdbListKey = mdbKey
                            TmdbStore.apiProxy = apiProxy.trim()
                            TmdbStore.imageProxy = imageProxy.trim()
                            TmdbStore.integrationEnabled = integration
                            TmdbStore.inlinePlaybackEnabled = integration && inlinePlay
                            TmdbStore.style2Enabled = style2
                            TmdbStore.trailerAutoplayEnabled = trailerAutoplay
                            TmdbStore.autoScrapeEnabled = autoScrape
                            TmdbStore.silentSkipEnabled = silentSkip
                            TmdbStore.segmentMatchEnabled = segments
                            TmdbStore.playerWatermarkEnabled = watermark
                            TmdbStore.playerWatermarkCorner = watermarkCorner
                            TmdbStore.playerWatermarkSize = watermarkSize
                            TmdbStore.playerWatermarkAlpha = watermarkAlpha
                            TmdbAutoScraper.reset()
                            Toast.makeText(context, "配置已保存", Toast.LENGTH_SHORT).show()
                            onBack()
                        }
                    },
                    modifier = Modifier.weight(2f),
                )
            }
        },
    ) {
        SettingsGroup("功能") {
            SettingsSwitchRow(
                title = "启用 TMDB 集成",
                modifier = Modifier.settingsSearchAnchor(null, if (integration) emptySet() else tmdbWatermarkOptions),
                icon = Icons.Rounded.Movie,
                iconColor = SettingsTint.Teal,
                subtitle = "视频详情页显示 TMDB 剧情、演员等信息",
                checked = integration,
                onCheckedChange = { value ->
                    integration = value
                    if (!value) inlinePlay = false
                },
            )
            SettingsSwitchRow(
                title = "详情页内联播放",
                icon = Icons.Rounded.PlayCircle,
                iconColor = SettingsTint.Green,
                subtitle = if (integration) "在 TMDB 详情页内预加载视频，当前页面直接播放和选集" else "需先启用 TMDB 集成",
                checked = integration && inlinePlay,
                enabled = integration,
                onCheckedChange = { inlinePlay = it },
            )
            SettingsSwitchRow(
                title = "详情页样式二",
                icon = Icons.Rounded.Style,
                iconColor = SettingsTint.Purple,
                subtitle = "切换到沉浸式布局，横竖屏均生效",
                checked = style2,
                onCheckedChange = { style2 = it },
            )
            SettingsSwitchRow(
                title = "自动播放预告片",
                icon = Icons.Rounded.PlayCircle,
                iconColor = SettingsTint.Teal,
                subtitle = "轮播停留后自动播放并缓存预告片；关闭后仍可手动观看并缓存",
                checked = trailerAutoplay,
                onCheckedChange = { trailerAutoplay = it },
            )
            SettingsSwitchRow(
                title = "自动刮削",
                icon = Icons.Rounded.AutoAwesome,
                iconColor = SettingsTint.Amber,
                subtitle = if (integration) "列表加载完后台匹配 TMDB，匹配成功的点开直接进 TMDB 详情页" else "需先启用 TMDB 集成",
                checked = autoScrape,
                enabled = integration,
                onCheckedChange = { value ->
                    autoScrape = value
                    if (value) TmdbAutoScraper.reset() else TmdbAutoScraper.stop()
                },
            )
            SettingsSwitchRow(
                title = "智能匹配片头片尾",
                icon = Icons.Rounded.SkipNext,
                iconColor = SettingsTint.Red,
                subtitle = if (integration) "向第三方发送影视编号、季集及时长。回顾、片头、片尾和预告倒计时 5 秒后跳过，可点 × 取消" else "需先启用 TMDB 集成",
                checked = segments,
                enabled = integration,
                onCheckedChange = { segments = it },
            )
            SettingsSwitchRow(
                title = "失败静默跳过",
                icon = Icons.Rounded.SkipNext,
                iconColor = SettingsTint.Red,
                subtitle = if (integration) "TMDB 匹配失败时不弹窗提示，直接打开视频详情页" else "需先启用 TMDB 集成",
                checked = silentSkip,
                enabled = integration,
                onCheckedChange = { silentSkip = it },
            )
            SettingsSwitchRow(
                title = "播放水印",
                modifier = Modifier.settingsSearchAnchor(null, if (integration && !watermark) tmdbWatermarkOptions else emptySet()),
                icon = Icons.AutoMirrored.Rounded.BrandingWatermark,
                iconColor = SettingsTint.Indigo,
                subtitle = if (integration) "全屏播放控件隐藏后显示影片 Logo，可调位置、大小和深浅；没有 Logo 的不显示" else "需先启用 TMDB 集成",
                checked = watermark,
                enabled = integration,
                onCheckedChange = { watermark = it },
            )
            if (integration && watermark) {
                SettingsBlock(title = "效果预览") {
                    WatermarkPreview(
                        logoUrl = previewLogo,
                        corner = watermarkCorner,
                        heightDp = watermarkSize,
                        alphaPercent = watermarkAlpha,
                    )
                }
                SettingsBlock(title = "水印位置") {
                    SettingsChoices(
                        options = listOf(0 to "左下", 1 to "左上", 2 to "右下", 3 to "右上"),
                        selected = watermarkCorner,
                        onSelect = { watermarkCorner = it },
                        columns = 4,
                    )
                }
                SettingsBlock(title = "水印大小", hint = "Logo 显示高度") {
                    SettingsSlider(
                        title = "高度",
                        valueLabel = "$watermarkSize dp",
                        value = watermarkSize.toFloat(),
                        onValueChange = { watermarkSize = it.roundToInt() },
                        range = 24f..96f,
                    )
                }
                SettingsBlock(title = "水印深浅", hint = "数值越大越清楚，越小越淡") {
                    SettingsSlider(
                        title = "不透明度",
                        valueLabel = "$watermarkAlpha%",
                        value = watermarkAlpha.toFloat(),
                        onValueChange = { watermarkAlpha = it.roundToInt() },
                        range = 10f..100f,
                    )
                }
            }
            SettingsRow(
                title = "站源匹配管理",
                icon = Icons.Rounded.Source,
                iconColor = SettingsTint.Blue,
                value = "已启用 $matchCount / ${sources.size}",
                onClick = onOpenSourceMatch,
                divider = false,
            )
        }

        SettingsGroup(
            title = "Access Token",
            action = "去获取",
            onAction = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.themoviedb.org/settings/api")))
                }
            },
            footer = "在 TMDB 官网「设置 → API」申请，填 API Read Access Token（以 eyJ 开头）。",
        ) {
            SettingsBlock(divider = false) {
                SettingsTextField(
                    value = accessToken,
                    onValueChange = { accessToken = it },
                    singleLine = !tokenVisible,
                    placeholder = "以 eyJ 开头的长字符串",
                    visualTransformation = if (tokenVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    leadingIcon = { Icon(Icons.Rounded.Key, null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = {
                        IconButton(onClick = { tokenVisible = !tokenVisible }) {
                            Icon(
                                if (tokenVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (tokenVisible) "隐藏 Token" else "显示 Token",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    },
                )
            }
        }

        SettingsGroup(
            title = "MDBList API Key",
            footer = "选填。样式二竖屏详情可显示多个平台的评分和票数，留空或没有匹配时显示原 TMDB 评分。",
        ) {
            SettingsBlock(divider = false) {
                SettingsTextField(
                    value = mdbKey, onValueChange = { mdbKey = it }, placeholder = "输入 MDBList API Key",
                    visualTransformation = if (mdbKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    leadingIcon = { Icon(Icons.Rounded.Key, null, modifier = Modifier.size(20.dp)) },
                    trailingIcon = {
                        IconButton(onClick = { mdbKeyVisible = !mdbKeyVisible }) {
                            Icon(if (mdbKeyVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (mdbKeyVisible) "隐藏 MDBList Key" else "显示 MDBList Key",
                                modifier = Modifier.size(20.dp))
                        }
                    },
                )
            }
        }

        SettingsGroup("代理", footer = "国内网络需设置代理才能访问 TMDB，留空使用官方地址。") {
            ProxyInput(
                label = "API 代理",
                hint = "https://api.tmdb.org",
                value = apiProxy,
                onValueChange = { apiProxy = it },
                proxies = TmdbStore.recommendedApiProxies,
            )
            ProxyInput(
                label = "图片代理",
                hint = "https://images.tmdb.org/t/p",
                value = imageProxy,
                onValueChange = { imageProxy = it },
                proxies = TmdbStore.recommendedImageProxies,
                divider = false,
            )
        }
    }

    if (confirmClear) {
        BaseThemeOverlay {
            val scheme = MaterialTheme.colorScheme
            AlertDialog(
                onDismissRequest = { confirmClear = false },
                title = { Text("清除配置？") },
                text = {
                    Text("清空 Access Token、MDBList API Key 和 API / 图片代理。功能开关和站源匹配记录保留。")
                },
                confirmButton = {
                    TextButton(onClick = {
                        confirmClear = false
                        TmdbStore.clearConfig()
                        accessToken = ""
                        mdbKey = ""
                        apiProxy = ""
                        imageProxy = ""
                        Toast.makeText(context, "配置已清除", Toast.LENGTH_SHORT).show()
                    }) { Text("清除", color = scheme.error) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClear = false }) { Text("取消") }
                },
            )
        }
    }
}

/** 水印预览：深色底上按当前的位置、大小、深浅画一遍 */
@Composable
private fun WatermarkPreview(
    logoUrl: String,
    corner: Int,
    heightDp: Int,
    alphaPercent: Int,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(112.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF23262B), Color(0xFF0E1013)))),
    ) {
        if (logoUrl.isEmpty()) {
            Text(
                text = "还没有匹配到带 Logo 的影片，播放时以实际影片为准",
                fontSize = 12.sp,
                color = Color(0xFF9AA0A6),
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 20.dp),
            )
        } else {
            TmdbWatermarkLogo(
                logoUrl = logoUrl,
                height = heightDp.coerceAtMost(72).dp,
                opacity = alphaPercent / 100f,
                modifier = Modifier
                    .align(watermarkAlignment(corner))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

/** 代理输入：输入框 + 推荐地址（点一下直接填入，当前值命中的高亮） */
@Composable
private fun ProxyInput(
    label: String,
    hint: String,
    value: String,
    onValueChange: (String) -> Unit,
    proxies: List<Pair<String, String>>,
    divider: Boolean = true,
) {
    val current = proxies.firstOrNull { it.second == value.trim() }?.second
    SettingsBlock(title = label, divider = divider) {
        SettingsTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = hint,
            leadingIcon = { Icon(Icons.Rounded.Dns, null, modifier = Modifier.size(20.dp)) },
            trailingIcon = if (value.isNotEmpty()) {
                {
                    IconButton(onClick = { onValueChange("") }) {
                        Icon(Icons.Rounded.Clear, contentDescription = "清空", modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                null
            },
        )
        Spacer(Modifier.height(10.dp))
        SettingsChoices(
            options = proxies.map { (name, url) -> url to name },
            selected = current.orEmpty(),
            onSelect = { url -> onValueChange(url) },
            columns = proxies.size.coerceIn(1, 3),
        )
    }
}
