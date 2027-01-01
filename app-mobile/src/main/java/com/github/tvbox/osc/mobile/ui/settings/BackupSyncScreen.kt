package com.github.tvbox.osc.mobile.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import com.github.tvbox.osc.mobile.ui.adaptive.readableWidth
import com.github.tvbox.osc.mobile.ui.adaptive.windowLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
 * 设置 → 备份与同步。
 *
 * 版式跟 CacheManageScreen（存储与缓存）用的是同一套「仪表盘」思路，而不是 SettingsPage 的
 * 通用两栏 aside：
 * - 竖屏 / 窄屏：单列。顶部一张「数据安全」概览卡（本机备份 + WebDAV 同步各一行活状态 +
 *   一个「立即备份」主按钮），下面是一个合并的「备份与恢复」操作组。
 * - 横屏宽屏（≥720dp 且横向，或任何方向 ≥840dp）：左栏放概览卡，右栏放同一个操作组。
 *
 * 本地备份、恢复、WebDAV 这三件事以前拆成两个分组（各自一个标题+一段说明），光是标题和
 * 说明文字就占了不少高度，和概览卡配重完全不对——概览卡本身没有图表，天然比"两个完整分组"
 * 矮很多，无论怎么拼都会一边空一边满。合并成一个「备份与恢复」操作组（三行 + 一段说明）后，
 * 高度和概览卡接近，两栏都从顶部开始，不需要居中或拉伸这类凑数手段。
 *
 * 概览卡不是纯装饰：本地备份/恢复的时间来自 BackupSyncStatus（由 BackupActions.kt 的
 * BackupViewModel 成功后写入），WebDAV 地址与上次同步时间同理来自 WebDavBackupDialog.kt
 * 写入的同一个状态源，所以这张卡片展示的始终是真实状态，不是摆设。
 */

private val BackupWideMaxWidth = 1040.dp
private val FullTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

@Composable
fun BackupSyncScreen(
    onBack: () -> Unit,
    onLocalBackup: () -> Unit,
    onLocalRestore: () -> Unit,
) {
    var showWebDav by rememberSaveable { mutableStateOf(false) }
    val searchLocation = LocalSettingsSearchLocation.current
    LaunchedEffect(searchLocation) {
        if (searchLocation?.section == WebDavSearchPanel) showWebDav = true
    }
    BackHandler(enabled = !showWebDav, onBack = onBack)

    val localBackupAt by BackupSyncStatus.localBackupAt.collectAsStateWithLifecycle()
    val localRestoreAt by BackupSyncStatus.localRestoreAt.collectAsStateWithLifecycle()
    val webDavAddress by BackupSyncStatus.webDavAddress.collectAsStateWithLifecycle()
    val webDavSyncAt by BackupSyncStatus.webDavSyncAt.collectAsStateWithLifecycle()

    val layout = windowLayout()
    // 和存储与缓存页同一个宽屏判定：横屏且够宽，或者本身就很宽（大平板竖屏）
    val wide = layout.widthDp >= 720 && (layout.landscape || layout.widthDp >= 840)

    Column(Modifier.fillMaxSize().horizontalSafePadding()) {
        Box(Modifier.readableWidth(if (wide) BackupWideMaxWidth else 4000.dp)) {
            SettingsTopBar(title = "备份与同步", onBack = onBack)
        }
        if (wide) {
            BackupWideBody(
                localBackupAt = localBackupAt,
                localRestoreAt = localRestoreAt,
                webDavAddress = webDavAddress,
                webDavSyncAt = webDavSyncAt,
                onLocalBackup = onLocalBackup,
                onLocalRestore = onLocalRestore,
                onOpenWebDav = { showWebDav = true },
            )
        } else {
            BackupCompactBody(
                localBackupAt = localBackupAt,
                localRestoreAt = localRestoreAt,
                webDavAddress = webDavAddress,
                webDavSyncAt = webDavSyncAt,
                onLocalBackup = onLocalBackup,
                onLocalRestore = onLocalRestore,
                onOpenWebDav = { showWebDav = true },
            )
        }
    }

    if (showWebDav) {
        WebDavBackupDialog(onDismiss = { showWebDav = false })
    }
}

// ---------------------------------------------------------------- 布局

@Composable
private fun BackupCompactBody(
    localBackupAt: Long?,
    localRestoreAt: Long?,
    webDavAddress: String,
    webDavSyncAt: Long?,
    onLocalBackup: () -> Unit,
    onLocalRestore: () -> Unit,
    onOpenWebDav: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .readableWidth()
            .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
    ) {
        BackupHeroCard(localBackupAt, webDavAddress, webDavSyncAt, onLocalBackup, onOpenWebDav)
        PrivacyNote()

        SectionHeader("备份与恢复", "本机文件 · WebDAV 目录")
        BackupOperationsGroup(localBackupAt, localRestoreAt, webDavAddress, webDavSyncAt, onLocalBackup, onLocalRestore, onOpenWebDav)
    }
}

/** 宽屏：左栏概览卡常驻，右栏放同一个合并操作组，两栏各自独立滚动 */
@Composable
private fun BackupWideBody(
    localBackupAt: Long?,
    localRestoreAt: Long?,
    webDavAddress: String,
    webDavSyncAt: Long?,
    onLocalBackup: () -> Unit,
    onLocalRestore: () -> Unit,
    onOpenWebDav: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().readableWidth(BackupWideMaxWidth)) {
        val hPad = if (maxWidth >= 960.dp) 28.dp else 16.dp
        val gap = if (maxWidth >= 960.dp) 24.dp else 16.dp
        val side = (maxWidth * 0.36f).coerceIn(300.dp, 380.dp)
        Row(
            Modifier.fillMaxSize().padding(horizontal = hPad),
            horizontalArrangement = Arrangement.spacedBy(gap),
        ) {
            Column(
                Modifier
                    .width(side)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(top = 8.dp, bottom = 24.dp),
            ) {
                BackupHeroCard(localBackupAt, webDavAddress, webDavSyncAt, onLocalBackup, onOpenWebDav)
                PrivacyNote()
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(bottom = 24.dp),
            ) {
                SectionHeader("备份与恢复", "本机文件 · WebDAV 目录", first = true)
                BackupOperationsGroup(localBackupAt, localRestoreAt, webDavAddress, webDavSyncAt, onLocalBackup, onLocalRestore, onOpenWebDav)
            }
        }
    }
}

/** 分区小标题：比设置页的灰色小标题更醒目，右侧带一句说明——和存储页同一套视觉语言 */
@Composable
private fun SectionHeader(title: String, meta: String? = null, first: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = if (first) 8.dp else 28.dp, bottom = 12.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface, maxLines = 1)
        if (meta != null) {
            Spacer(Modifier.width(10.dp))
            Text(
                meta,
                fontSize = 12.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(bottom = 2.dp),
            )
        }
    }
}

/** 概览卡下方的一句隐私提示——和操作组里"文件格式/确认流程"这类机制性说明是两件事，不重复 */
@Composable
private fun PrivacyNote() {
    SettingsFootnote("备份只保存在本机或你填写的 WebDAV 目录里，不会上传到其它任何服务器。")
}

// ---------------------------------------------------------------- 概览卡

/** 「数据安全」概览：本机 + WebDAV 两行活状态，外加一个直达的「立即备份」主按钮 */
@Composable
private fun BackupHeroCard(
    localBackupAt: Long?,
    webDavAddress: String,
    webDavSyncAt: Long?,
    onLocalBackup: () -> Unit,
    onOpenWebDav: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    val healthy = localBackupAt != null
    // 壁纸上强调色就是文字色，光晕要压得更淡一些，不然整块发灰
    val glow = if (settingsOnWallpaper()) 0.06f else 0.14f
    SettingsSurface {
        Column(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        Brush.verticalGradient(
                            listOf(accent.copy(alpha = glow), Color.Transparent),
                            startY = 0f,
                            endY = size.height * 0.6f,
                        ),
                    )
                    drawRect(
                        Brush.radialGradient(
                            listOf(accent.copy(alpha = glow), Color.Transparent),
                            center = Offset(size.width, 0f),
                            radius = size.width * 0.9f,
                        ),
                    )
                }
                .padding(horizontal = 20.dp, vertical = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingsIconTile(Icons.Rounded.Shield, if (healthy) SettingsTint.Green else SettingsTint.Amber, 44.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("数据安全", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (healthy) "本机已有备份" else "还没有本地备份，建议先备份一次",
                        fontSize = 12.sp,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            BackupStatusLine(
                icon = Icons.Rounded.Smartphone,
                label = "本机备份",
                value = localBackupAt?.let { "上次 ${relativeTime(it)}" } ?: "尚未备份",
                dotColor = if (localBackupAt != null) SettingsTint.Green else scheme.onSurfaceVariant.copy(alpha = 0.4f),
            )
            Spacer(Modifier.height(12.dp))
            BackupStatusLine(
                icon = if (webDavAddress.isBlank()) Icons.Rounded.CloudOff else Icons.Rounded.CloudSync,
                label = "WebDAV 同步",
                value = when {
                    webDavAddress.isBlank() -> "未配置"
                    webDavSyncAt != null -> "上次 ${relativeTime(webDavSyncAt)}"
                    else -> "已连接，尚未同步"
                },
                dotColor = when {
                    webDavAddress.isBlank() -> scheme.onSurfaceVariant.copy(alpha = 0.4f)
                    webDavSyncAt != null -> SettingsTint.Green
                    else -> SettingsTint.Amber
                },
            )
            Spacer(Modifier.height(20.dp))
            // 按钮直接点名备份去哪：云端未配置时只给本机这一个选项，不用猜；
            // 配置好以后两个目标并排显示，点哪个就备份到哪个，不存在「立即备份」这种模糊选项。
            if (webDavAddress.isBlank()) {
                SettingsPrimaryButton(text = "立即备份到本机", icon = Icons.Rounded.Backup, onClick = onLocalBackup)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsSecondaryButton(
                        text = "本机备份",
                        icon = Icons.Rounded.Smartphone,
                        modifier = Modifier.weight(1f),
                        onClick = onLocalBackup,
                    )
                    Box(Modifier.weight(1f)) {
                        SettingsPrimaryButton(text = "云端同步", icon = Icons.Rounded.CloudSync, onClick = onOpenWebDav)
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupStatusLine(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    dotColor: Color,
) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 13.sp, color = scheme.onSurface, modifier = Modifier.weight(1f))
        Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        Spacer(Modifier.width(6.dp))
        Text(
            value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------------------------------------------------------------- 操作分组

/**
 * 「备份到本机文件」「从本机文件恢复」「WebDAV 备份与恢复」合并成一个分组——三件事本质都是
 * "备份去哪 / 从哪恢复"，拆成两个各带标题+说明的分组只是让页面显得更长，没有带来额外信息。
 * 合并后只有一段说明文字，和存储页顶层分组里混合不同功能入口的做法是一致的。
 */
@Composable
private fun BackupOperationsGroup(
    localBackupAt: Long?,
    localRestoreAt: Long?,
    webDavAddress: String,
    webDavSyncAt: Long?,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onOpenWebDav: () -> Unit,
) {
    val configured = webDavAddress.isNotBlank()
    SettingsSurface {
        SettingsRow(
            icon = Icons.Rounded.Backup,
            iconColor = SettingsTint.Blue,
            title = "备份到本机文件",
            subtitle = localBackupAt?.let { "上次备份于 ${FullTimeFormat.format(Date(it))}" } ?: "选择保存位置，导出当前数据",
            onClick = onBackup,
        )
        SettingsRow(
            icon = Icons.Rounded.Restore,
            iconColor = SettingsTint.Green,
            title = "从本机文件恢复",
            subtitle = localRestoreAt?.let { "上次恢复于 ${FullTimeFormat.format(Date(it))}" } ?: "选择已有备份文件，检查后恢复",
            onClick = onRestore,
        )
        SettingsRow(
            icon = Icons.Rounded.CloudSync,
            iconColor = SettingsTint.Indigo,
            title = "WebDAV 备份与恢复",
            subtitle = if (configured) {
                webDavAddress + (webDavSyncAt?.let { " · 上次同步 ${relativeTime(it)}" } ?: "")
            } else {
                "设置连接、手动或自动备份、下载恢复"
            },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsBadge(if (configured) "已连接" else "未配置", color = if (configured) SettingsTint.Green else SettingsTint.Gray)
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
            onClick = onOpenWebDav,
            divider = false,
        )
    }
    SettingsFootnote(
        "本地备份保存为 .yingshichebackup 文件（旧版 .korebackup 备份也能恢复），只存在这台设备上，恢复前会先显示备份内容。WebDAV 备份存在你填写的目录里，" +
            "可手动上传或按自定义间隔自动备份接口、收藏、历史与设置。自动备份会覆盖同名云端文件，" +
            "建议只让一台设备自动上传；恢复数据后需在本机重新开启自动备份。",
    )
}

// ---------------------------------------------------------------- 小工具

private fun relativeTime(at: Long): String {
    val diff = System.currentTimeMillis() - at
    val minute = 60_000L
    return when {
        diff < minute -> "刚刚"
        diff < 60 * minute -> "${diff / minute} 分钟前"
        diff < 24 * 60 * minute -> "${diff / (60 * minute)} 小时前"
        else -> "${diff / (24 * 60 * minute)} 天前"
    }
}
