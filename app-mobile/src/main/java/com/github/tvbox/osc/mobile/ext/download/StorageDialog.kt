package com.github.tvbox.osc.mobile.ext.download

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun DownloadStorageDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val selected by OfflineDownloadPrefs.storage.collectAsStateWithLifecycle()
    val wifi by OfflineDownloadPrefs.wifiOnly.collectAsStateWithLifecycle()
    val threads by OfflineDownloadPrefs.threads.collectAsStateWithLifecycle()
    val maxConcurrent by OfflineDownloadPrefs.maxConcurrent.collectAsStateWithLifecycle()
    val merge by OfflineDownloadPrefs.mergeVideo.collectAsStateWithLifecycle()
    val palette = rememberDownloadPalette()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        if (hasPublicStorageAccess(context)) {
            OfflineDownloadPrefs.set(context, DownloadStorage.PUBLIC)
        } else {
            Toast.makeText(context, "未获得公共存储权限，仍使用应用私有存储", Toast.LENGTH_SHORT).show()
        }
    }
    val settingsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (hasPublicStorageAccess(context)) {
            OfflineDownloadPrefs.set(context, DownloadStorage.PUBLIC)
        } else {
            Toast.makeText(context, "未获得公共存储权限，仍使用应用私有存储", Toast.LENGTH_SHORT).show()
        }
    }

    fun select(storage: DownloadStorage) {
        if (storage != DownloadStorage.PUBLIC || hasPublicStorageAccess(context)) {
            OfflineDownloadPrefs.set(context, storage)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageLegacy()) {
            runCatching {
                settingsLauncher.launch(
                    Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse("package:${context.packageName}"),
                    ),
                )
            }.recoverCatching {
                settingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }.onFailure {
                Toast.makeText(context, "无法打开文件访问权限设置", Toast.LENGTH_SHORT).show()
            }
        } else {
            permissionLauncher.launch(
                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE),
            )
        }
    }

    fun onCellularChanged(enabled: Boolean) {
        OfflineDownloadPrefs.setWifiOnly(!enabled)
        Toast.makeText(
            context,
            if (enabled) "已允许移动网络下载，可能产生流量费用" else "已切换为仅 Wi-Fi 下载",
            Toast.LENGTH_SHORT,
        ).show()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val split = isSplitLandscape(maxWidth, maxHeight)
            val dialogMaxWidth = if (split) 700.dp else 440.dp
            Surface(
                modifier = Modifier
                    .widthIn(max = dialogMaxWidth)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight),
                shape = RoundedCornerShape(if (split) 20.dp else 24.dp),
                color = palette.canvas,
                border = BorderStroke(1.dp, palette.cardBorder),
            ) {
                Column(Modifier.fillMaxWidth()) {
                    // Header
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(
                                start = if (split) 16.dp else 20.dp,
                                end = if (split) 12.dp else 12.dp,
                                top = if (split) 8.dp else 16.dp,
                                bottom = if (split) 8.dp else 12.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DownloadIconTile(
                            icon = Icons.Rounded.Tune,
                            tint = palette.accent,
                            size = if (split) 30.dp else 38.dp,
                            iconSize = if (split) 16.dp else 20.dp,
                            radius = 10.dp,
                        )
                        Spacer(Modifier.width(11.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "下载设置",
                                color = palette.textPrimary,
                                fontSize = if (split) 17.sp else 19.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (!split) {
                                Text(
                                    text = "网络策略、并发加速与本地保存目录",
                                    color = palette.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (split) {
                            Button(
                                onClick = onDismiss,
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = palette.onAccent,
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Text("完成", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                        } else {
                            IconButton(onClick = onDismiss) {
                                Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = palette.textSecondary)
                            }
                        }
                    }

                    HorizontalDivider(color = palette.cardBorder, thickness = 0.8.dp)

                    if (split) {
                        // Landscape 2-Column Body: zero scrolling needed on 640x360dp
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Column(
                                Modifier.weight(1.14f),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                SectionLabel("网络与传输")
                                TransferSettingsCard(
                                    allowCellular = !wifi,
                                    onCellularChanged = ::onCellularChanged,
                                    threads = threads,
                                    onThreadsChanged = OfflineDownloadPrefs::setThreads,
                                    merge = merge,
                                    onMergeChanged = OfflineDownloadPrefs::setMerge,
                                    compact = true,
                                )
                            }
                            Column(
                                Modifier.weight(0.92f),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                SectionLabel("同时下载数")
                                ConcurrentLimitCard(
                                    selected = maxConcurrent,
                                    onSelect = OfflineDownloadPrefs::setMaxConcurrent,
                                    compact = true,
                                )
                                Spacer(Modifier.height(2.dp))
                                SectionLabel("保存位置")
                                StorageLocationSection(
                                    selected = selected,
                                    onSelect = ::select,
                                    compact = true,
                                )
                            }
                        }
                    } else {
                        // Portrait Single-Column Body
                        Column(
                            Modifier
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SectionLabel("网络与传输")
                                TransferSettingsCard(
                                    allowCellular = !wifi,
                                    onCellularChanged = ::onCellularChanged,
                                    threads = threads,
                                    onThreadsChanged = OfflineDownloadPrefs::setThreads,
                                    merge = merge,
                                    onMergeChanged = OfflineDownloadPrefs::setMerge,
                                    compact = false,
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SectionLabel("同时下载数")
                                ConcurrentLimitCard(
                                    selected = maxConcurrent,
                                    onSelect = OfflineDownloadPrefs::setMaxConcurrent,
                                    compact = false,
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SectionLabel("保存位置")
                                StorageLocationSection(
                                    selected = selected,
                                    onSelect = ::select,
                                    compact = false,
                                )
                            }
                        }

                        HorizontalDivider(color = palette.cardBorder, thickness = 0.8.dp)
                        Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp)) {
                            Button(
                                onClick = onDismiss,
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = palette.onAccent,
                                ),
                            ) {
                                Text("完成", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    val palette = rememberDownloadPalette()
    Text(
        text = text,
        color = palette.textSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun TransferSettingsCard(
    allowCellular: Boolean,
    onCellularChanged: (Boolean) -> Unit,
    threads: Int,
    onThreadsChanged: (Int) -> Unit,
    merge: Boolean,
    onMergeChanged: (Boolean) -> Unit,
    compact: Boolean,
) {
    val palette = rememberDownloadPalette()
    val vPad = if (compact) 4.dp else 12.dp
    DownloadCard(modifier = Modifier.fillMaxWidth(), radius = 16.dp) {
        Column(Modifier.fillMaxWidth()) {
            // 1. Mobile Data Toggle (first toggleable control)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = vPad),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DownloadIconTile(
                    icon = Icons.Rounded.SignalCellularAlt,
                    tint = palette.amber,
                    size = if (compact) 28.dp else 34.dp,
                    iconSize = if (compact) 15.dp else 18.dp,
                    radius = 9.dp,
                )
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f).padding(end = 6.dp)) {
                    Text(
                        text = "允许移动流量下载",
                        color = palette.textPrimary,
                        fontSize = if (compact) 13.sp else 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "关闭时仅在 Wi-Fi 下自动下载",
                        color = palette.textSecondary,
                        fontSize = if (compact) 10.5.sp else 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(checked = allowCellular, onCheckedChange = onCellularChanged)
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 12.dp),
                color = palette.cardBorder,
                thickness = 0.8.dp,
            )

            // 2. Multi-thread Acceleration
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = if (compact) 6.dp else vPad),
                verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 9.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DownloadIconTile(
                        icon = Icons.Rounded.Bolt,
                        tint = palette.accent,
                        size = if (compact) 28.dp else 34.dp,
                        iconSize = if (compact) 15.dp else 18.dp,
                        radius = 9.dp,
                    )
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "多线程加速",
                            color = palette.textPrimary,
                            fontSize = if (compact) 13.sp else 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "下个任务生效 · 不支持并发的线路自动单路",
                            color = palette.textSecondary,
                            fontSize = if (compact) 10.5.sp else 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                ThreadSegmentedSelector(
                    selected = threads,
                    onSelect = onThreadsChanged,
                    compact = compact,
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 12.dp),
                color = palette.cardBorder,
                thickness = 0.8.dp,
            )

            // 3. Auto Merge Segments
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = vPad),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DownloadIconTile(
                    icon = Icons.Rounded.Movie,
                    tint = palette.emerald,
                    size = if (compact) 28.dp else 34.dp,
                    iconSize = if (compact) 15.dp else 18.dp,
                    radius = 9.dp,
                )
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f).padding(end = 6.dp)) {
                    Text(
                        text = "自动合并分片",
                        color = palette.textPrimary,
                        fontSize = if (compact) 13.sp else 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "优先无损封装 MP4，其次合并 TS",
                        color = palette.textSecondary,
                        fontSize = if (compact) 10.5.sp else 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(checked = merge, onCheckedChange = onMergeChanged)
            }
        }
    }
}

@Composable
private fun ThreadSegmentedSelector(
    selected: Int,
    onSelect: (Int) -> Unit,
    compact: Boolean = false,
) {
    val palette = rememberDownloadPalette()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.cardAlt)
            .border(0.8.dp, palette.cardBorder, RoundedCornerShape(10.dp))
            .padding(2.5.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        listOf(1, 2, 4).forEach { n ->
            val isSelected = selected == n
            val bg by animateColorAsState(
                targetValue = if (isSelected) palette.card else Color.Transparent,
                animationSpec = tween(160),
                label = "threadBg",
            )
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .then(
                        if (isSelected) Modifier.border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        else Modifier,
                    )
                    .clickable { onSelect(n) }
                    .padding(vertical = if (compact) 5.dp else 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (n == 1) "关闭" else "$n 路",
                    color = if (isSelected) palette.accent else palette.textSecondary,
                    fontSize = 12.5.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ConcurrentLimitCard(
    selected: Int,
    onSelect: (Int) -> Unit,
    compact: Boolean,
) {
    val palette = rememberDownloadPalette()
    DownloadCard(modifier = Modifier.fillMaxWidth(), radius = 15.dp) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (compact) 7.dp else 11.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DownloadIconTile(
                    icon = Icons.Rounded.Layers,
                    tint = palette.accent,
                    size = if (compact) 26.dp else 32.dp,
                    iconSize = if (compact) 14.dp else 17.dp,
                    radius = 8.dp,
                )
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "同时下载任务数",
                        color = palette.textPrimary,
                        fontSize = if (compact) 12.5.sp else 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!compact) {
                        Text(
                            text = "立即生效，建议 2 个兼顾网速与流畅度",
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.cardAlt)
                    .border(0.8.dp, palette.cardBorder, RoundedCornerShape(10.dp))
                    .padding(2.5.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                listOf(1, 2, 3).forEach { count ->
                    val isSelected = selected == count
                    val bg by animateColorAsState(
                        targetValue = if (isSelected) palette.card else Color.Transparent,
                        animationSpec = tween(160),
                        label = "concurrentBg",
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(bg)
                            .then(
                                if (isSelected) Modifier.border(1.dp, palette.accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                else Modifier,
                            )
                            .clickable { onSelect(count) }
                            .padding(vertical = if (compact) 4.5.dp else 7.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "$count 个",
                            color = if (isSelected) palette.accent else palette.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageLocationSection(
    selected: DownloadStorage,
    onSelect: (DownloadStorage) -> Unit,
    compact: Boolean,
) {
    val palette = rememberDownloadPalette()
    Column(verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)) {
        DownloadStorageChoice(
            selected = selected == DownloadStorage.PRIVATE,
            icon = Icons.Rounded.Lock,
            tint = palette.accent,
            title = "应用私有存储",
            subtitle = "仅本应用可见，卸载应用时移除",
            compact = compact,
            onClick = { onSelect(DownloadStorage.PRIVATE) },
        )
        DownloadStorageChoice(
            selected = selected == DownloadStorage.PUBLIC,
            icon = Icons.Rounded.Folder,
            tint = palette.emerald,
            title = "公共目录保存",
            subtitle = "Movies/Yingshiche/ · 系统文件管理器可见",
            compact = compact,
            onClick = { onSelect(DownloadStorage.PUBLIC) },
        )
        if (!compact) {
            Text(
                text = "保存位置仅对新加入的下载任务生效，已有文件位置不变。",
                color = palette.textMuted,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun DownloadStorageChoice(
    selected: Boolean,
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    compact: Boolean,
    onClick: () -> Unit,
) {
    val palette = rememberDownloadPalette()
    val border = if (selected) BorderStroke(1.5.dp, palette.accent) else BorderStroke(1.dp, palette.cardBorder)
    val bg = if (selected) palette.accentSoft else palette.card
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = bg,
        border = border,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = if (compact) 7.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DownloadIconTile(
                icon = icon,
                tint = tint,
                size = if (compact) 28.dp else 36.dp,
                iconSize = if (compact) 15.dp else 19.dp,
                radius = 9.dp,
            )
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                Text(
                    text = title,
                    color = palette.textPrimary,
                    fontSize = if (compact) 12.5.sp else 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    color = palette.textSecondary,
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    lineHeight = 14.sp,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (selected) palette.accent else Color.Transparent)
                    .border(
                        width = if (selected) 0.dp else 1.5.dp,
                        color = if (selected) Color.Transparent else palette.textMuted.copy(alpha = 0.5f),
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        Icons.Rounded.Check,
                        contentDescription = null,
                        tint = palette.onAccent,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
        }
    }
}

private fun hasPublicStorageAccess(context: Context): Boolean {
    val legacy = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager() || (Environment.isExternalStorageLegacy() && legacy)
    } else {
        legacy
    }
}
