package com.github.tvbox.osc.mobile.ui.settings

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import com.github.tvbox.osc.mobile.ui.tv.LocalTvMode

private const val ProjectUrl = "https://github.com/zhaozhang568-dotcom/yingshiche-mobile"
private const val SiteUrl = "https://yingshiche.pages.dev/"

/*
 * 关于：应用图标 + 名字 + 版本做头图，下面是一组链接卡片（官网、源码）、开源协议卡片和两条提醒，
 * 和新增接口 / 免责声明同一套弹窗外观。
 */
@Composable
internal fun AboutDialog(
    version: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var updateState by remember { mutableStateOf("检查新版本") }
    var pendingUpdate by remember { mutableStateOf<AppUpdate.Release?>(null) }
    val checkUpdate: () -> Unit = {
        val release = pendingUpdate
        if (release != null) {
            updateState = "下载中..."
            scope.launch {
                runCatching { AppUpdate.downloadAndInstall(context, release) { updateState = it } }
                    .onFailure { updateState = "下载失败，点按重试" }
            }
        } else {
            updateState = "检查中..."
            scope.launch {
                val latest = runCatching { AppUpdate.check() }.getOrNull()
                when {
                    latest == null -> updateState = "检查失败，点按重试"
                    AppUpdate.hasUpdate(latest) -> { pendingUpdate = latest; updateState = "有新版本，点按下载安装" }
                    else -> updateState = "已是最新版本"
                }
            }
        }
    }
    val openLink: (String) -> Unit = { url ->
        runCatching { uriHandler.openUri(url) }.onFailure {
            Toast.makeText(context, "无法打开链接，请使用浏览器访问项目地址", Toast.LENGTH_SHORT).show()
        }
    }

    val tv = LocalTvMode.current
    SettingsFormDialog(
        icon = Icons.Rounded.Info,
        iconColor = SettingsTint.Blue,
        title = "关于影视车",
        confirmText = "我知道了",
        dismissText = null,
        onConfirm = onDismiss,
        onDismiss = onDismiss,
        header = { AboutHero(version, compact = tv) },
        compact = tv,
    ) {
        if (tv) {
            // TV 一屏版：左链接与协议、右提醒，整屏看完不滚动
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AboutLinks(updateState, openLink, checkUpdate, compact = true)
                    AboutLicenseCard(
                        onLicense = { openLink("$ProjectUrl/blob/main/LICENSE") },
                        onNotice = { openLink("$ProjectUrl/blob/main/NOTICE") },
                        compact = true,
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AboutHints(compact = true)
                }
            }
            return@SettingsFormDialog
        }
        AboutLinks(updateState, openLink, checkUpdate)
        AboutLicenseCard(
            onLicense = { openLink("$ProjectUrl/blob/main/LICENSE") },
            onNotice = { openLink("$ProjectUrl/blob/main/NOTICE") },
        )
        AboutHints()
        Text(
            "© 2027 尘醉流年",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        )
    }
}


@Composable
private fun AboutLinks(updateState: String, openLink: (String) -> Unit, checkUpdate: () -> Unit, compact: Boolean = false) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f), RoundedCornerShape(18.dp)),
    ) {
        AboutLinkRow(Icons.Rounded.Public, SettingsTint.Teal, "官网主页", SiteUrl.removePrefix("https://"), compact) { openLink(SiteUrl) }
        SettingsDivider(start = if (compact) 48.dp else 60.dp)
        AboutLinkRow(Icons.Rounded.Code, SettingsTint.Indigo, "项目主页", "源码、下载与更新日志", compact) { openLink(ProjectUrl) }
        SettingsDivider(start = if (compact) 48.dp else 60.dp)
        AboutLinkRow(Icons.Rounded.SystemUpdate, SettingsTint.Green, "在线更新", updateState, compact) { checkUpdate() }
    }
}

@Composable
private fun AboutHints(compact: Boolean = false) {
    // compact 时说明卡片由外层 Column 间距排布，这里逐张放
    SettingsFormHint(
        "保留版权与署名，按协议提供完整对应源码、标注修改并履行同许可义务。修改版提供远程网络交互时，须按协议向用户提供源码。请勿抹去作者署名、违规闭源分发或冒充官方。",
        icon = Icons.Rounded.Description,
        tags = listOf("分发须知"),
        compact = compact,
    )
    SettingsFormHint(
        "本应用不提供影视内容或影视源。请合法使用内容，谨慎添加第三方接口与扩展，保护账号和隐私。软件按现状提供，详细说明见「免责声明」及协议全文。",
        icon = Icons.Rounded.VerifiedUser,
        tags = listOf("使用提醒"),
        compact = compact,
    )
    SettingsFormHint(
        "追更同步使用 Trakt 的账号与观看记录接口。影视车 uses Trakt but is not endorsed or certified by Trakt.",
        icon = Icons.Rounded.CloudSync,
        tags = listOf("第三方服务"),
        compact = compact,
    )
    if (compact) Text(
        "© 2027 尘醉流年",
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** 头图：应用图标、名字、版本胶囊和一句介绍，居中 */
@Composable
private fun AboutHero(version: String, compact: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val icon = remember(context) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(context.packageName)
            val bitmap = android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            drawable.setBounds(0, 0, 192, 192)
            drawable.draw(canvas)
            bitmap.asImageBitmap()
        }.getOrNull()
    }
    if (compact) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(48.dp))
                else Icon(Icons.Rounded.Info, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("影视车", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (version.isBlank()) "开发版" else "版本 $version",
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = scheme.primary,
                        modifier = Modifier.clip(CircleShape).background(scheme.primary.copy(alpha = 0.10f)).padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text("基于 Koreplay 二次开发 · 面向 Android 手机、平板与电视的原生媒体播放器", fontSize = 11.5.sp, color = scheme.onSurfaceVariant)
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth().padding(start = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(72.dp)
                .shadow(14.dp, RoundedCornerShape(22.dp), ambientColor = scheme.primary.copy(alpha = 0.25f), spotColor = scheme.primary.copy(alpha = 0.35f))
                .clip(RoundedCornerShape(22.dp))
                .background(scheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (icon != null) {
                Image(icon, contentDescription = null, modifier = Modifier.size(72.dp))
            } else {
                Icon(Icons.Rounded.Info, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(34.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("影视车", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(
            if (version.isBlank()) "开发版" else "版本 $version",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.primary,
            modifier = Modifier
                .clip(CircleShape)
                .background(scheme.primary.copy(alpha = 0.10f))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "基于 Koreplay 二次开发",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "面向 Android 手机与平板的原生媒体播放器",
            fontSize = 12.5.sp,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun AboutLinkRow(icon: ImageVector, color: Color, title: String, detail: String, compact: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 12.dp, top = if (compact) 8.dp else 13.dp, bottom = if (compact) 8.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingsIconTile(icon, color, if (compact) 26.dp else 32.dp)
        Spacer(Modifier.width(if (compact) 10.dp else 14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = if (compact) 13.sp else 14.5.sp, fontWeight = FontWeight.Medium, color = scheme.onSurface)
            Spacer(Modifier.height(2.dp))
            Text(detail, fontSize = if (compact) 11.sp else 12.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "打开$title", tint = scheme.onSurfaceVariant.copy(alpha = 0.55f), modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun AboutLicenseCard(onLicense: () -> Unit, onNotice: () -> Unit, compact: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.onSurface.copy(alpha = 0.035f))
            .padding(if (compact) 12.dp else 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("开源协议", fontSize = if (compact) 13.sp else 14.5.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, modifier = Modifier.weight(1f))
            SettingsBadge("AGPL-3.0", color = SettingsTint.Green)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "本项目采用 AGPL-3.0 开源协议。上游代码与第三方组件遵循各自许可，详见「版权与来源声明」。",
            fontSize = if (compact) 11.sp else 12.5.sp,
            lineHeight = if (compact) 15.sp else 18.sp,
            color = scheme.onSurfaceVariant,
        )
        Row(Modifier.padding(top = if (compact) 8.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsFormChip(Icons.Rounded.Description, "协议全文", onClick = onLicense)
            SettingsFormChip(Icons.Rounded.VerifiedUser, "版权与来源声明", onClick = onNotice)
        }
    }
}
