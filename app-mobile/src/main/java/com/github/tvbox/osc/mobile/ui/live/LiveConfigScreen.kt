package com.github.tvbox.osc.mobile.ui.live

import com.github.tvbox.osc.mobile.ui.adaptive.adaptivePage
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.data.live.LiveConfigEntry
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import com.github.tvbox.osc.mobile.ui.settings.SettingsBadge
import com.github.tvbox.osc.mobile.ui.settings.ConfigSourceActions
import com.github.tvbox.osc.mobile.ui.settings.LiveEditorSearchPanel
import com.github.tvbox.osc.mobile.ui.settings.LocalSettingsSearchLocation
import com.github.tvbox.osc.mobile.ui.settings.SettingsDivider
import com.github.tvbox.osc.mobile.ui.settings.SettingsEmpty
import com.github.tvbox.osc.mobile.ui.settings.SettingsIntro
import com.github.tvbox.osc.mobile.ui.settings.SettingsSurface
import com.github.tvbox.osc.mobile.ui.settings.SettingsTint
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopBar
import com.github.tvbox.osc.mobile.ui.settings.SettingsTopIcon
import com.github.tvbox.osc.mobile.ui.settings.settingsAccent
import com.github.tvbox.osc.mobile.ui.settings.settingsIdleFill
import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.util.OkGoHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/** 直播配置页：增删改、设为当前、JSON 子配置 */
@Composable
fun LiveConfigScreen(onBack: () -> Unit, onSaved: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val configs by LiveConfigStore.configs.collectAsStateWithLifecycle()
    val currentId by LiveConfigStore.currentId.collectAsStateWithLifecycle()
    val variantIndexes by LiveConfigStore.variantIndexes.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<LiveConfigEntry?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    val searchLocation = LocalSettingsSearchLocation.current
    LaunchedEffect(searchLocation) {
        if (searchLocation?.section == LiveEditorSearchPanel) {
            editing = configs.find { it.id == currentId } ?: configs.firstOrNull()
            showEditor = true
        }
    }
    var deleting by remember { mutableStateOf<LiveConfigEntry?>(null) }
    val expanded = remember { mutableStateOf(setOf<String>()) }

    // 横屏/平板：让开挖孔，整页限宽居中
    Column(Modifier.fillMaxSize().adaptivePage()) {
        SettingsTopBar(title = "直播配置", onBack = onBack) {
            SettingsTopIcon(Icons.Rounded.Add, "添加直播源") {
                editing = null
                showEditor = true
            }
        }

        if (configs.isEmpty()) {
            SettingsEmpty(
                icon = Icons.Rounded.LiveTv,
                title = "暂无直播配置",
                detail = "支持 TVBox 直播 JSON、m3u / txt 订阅和本地文件",
                action = "添加直播源",
                onAction = {
                    editing = null
                    showEditor = true
                },
                modifier = Modifier.padding(top = 60.dp),
            )
        } else {
            LazyColumn(
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    SettingsIntro("点一下即可切换为当前直播源。支持 TVBox 直播 JSON（含 lives 子配置）、m3u / txt 订阅和本地文件。")
                }
                items(configs, key = { it.id }) { entry ->
                    val isCurrent = entry.id == currentId
                    ConfigCard(
                        entry = entry,
                        current = isCurrent,
                        variantIndex = variantIndexes[entry.url] ?: LiveConfigStore.variantIndex(entry),
                        expanded = entry.id in expanded.value,
                        onClick = {
                            if (!isCurrent) {
                                LiveConfigStore.setCurrent(entry.id)
                                Toast.makeText(context, "已切换到「${entry.name}」", Toast.LENGTH_SHORT).show()
                            }
                            if (entry.variants.size > 1) expanded.value = expanded.value + entry.id
                        },
                        onToggleExpand = {
                            expanded.value = if (entry.id in expanded.value) expanded.value - entry.id else expanded.value + entry.id
                        },
                        onVariant = { index ->
                            LiveConfigStore.setVariantIndex(entry, index)
                            LiveConfigStore.setCurrent(entry.id)
                            Toast.makeText(context, "已切换到「${entry.name} · ${entry.variants[index]}」", Toast.LENGTH_SHORT).show()
                        },
                        onEdit = {
                            editing = entry
                            showEditor = true
                        },
                        onCopy = {
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                                ?.setPrimaryClip(ClipData.newPlainText("live", com.github.tvbox.osc.util.ApiLinkCrypto.maskForDisplay(entry.url)))
                            Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                        },
                        onDelete = { deleting = entry },
                    )
                }
            }
        }
    }

    if (showEditor) {
        LiveConfigEditor(
            original = editing,
            onDismiss = { showEditor = false },
            onSave = { entry, isNew ->
                val first = LiveConfigStore.configs.value.isEmpty()
                LiveConfigStore.upsert(entry)
                if (isNew) LiveConfigStore.setCurrent(entry.id)
                showEditor = false
                Toast.makeText(context, if (isNew) "已添加直播源" else "已更新直播源", Toast.LENGTH_SHORT).show()
                // 第一个源添加完直接去频道页看；之后的增改留在本页继续管理
                if (first) onSaved()
            },
        )
    }
    deleting?.let { entry ->
        BaseThemeOverlay {
            AlertDialog(
                onDismissRequest = { deleting = null },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text("删除直播源") },
                text = { Text("确定要删除「${entry.name}」吗？") },
                confirmButton = {
                    TextButton(onClick = {
                        LiveConfigStore.delete(entry.id)
                        deleting = null
                        Toast.makeText(context, "已删除直播源", Toast.LENGTH_SHORT).show()
                    }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
            )
        }
    }
}

@Composable
private fun ConfigCard(
    entry: LiveConfigEntry,
    current: Boolean,
    variantIndex: Int,
    expanded: Boolean,
    onClick: () -> Unit,
    onToggleExpand: () -> Unit,
    onVariant: (Int) -> Unit,
    onEdit: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val hasVariants = entry.variants.size > 1
    val accent = settingsAccent()
    SettingsSurface(selected = current) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 14.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (entry.isLocal) SettingsTint.Amber else SettingsTint.Red),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (entry.isLocal) Icons.Rounded.Folder else Icons.Rounded.Language,
                    null,
                    tint = Color.White,
                    modifier = Modifier.size(21.dp),
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.name,
                        color = scheme.onSurface,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (current) {
                        Spacer(Modifier.width(8.dp))
                        SettingsBadge("使用中")
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    buildString {
                        if (entry.fromApi) append("接口自带 · ")
                        append(if (entry.isLocal) "本地文件" else "在线链接")
                        if (entry.formatTag != "AUTO") append(" · ${entry.formatTag}")
                        if (hasVariants) {
                            append(" · ${entry.variants.size} 个子配置")
                            if (current) entry.variants.getOrNull(variantIndex)?.let { append(" · $it") }
                        }
                    },
                    color = scheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    displayUrl(entry.url),
                    color = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
            if (hasVariants) {
                IconButton(onClick = onToggleExpand) {
                    Icon(
                        if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        if (expanded) "收起子配置" else "展开子配置",
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Rounded.MoreVert, "更多", tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                }
                BaseThemeOverlay {
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("编辑") }, onClick = { menu = false; onEdit() })
                        DropdownMenuItem(text = { Text("复制链接") }, onClick = { menu = false; onCopy() })
                        DropdownMenuItem(text = { Text("删除", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; onDelete() })
                    }
                }
            }
        }
        AnimatedVisibility(visible = expanded && hasVariants) {
            Column(Modifier.fillMaxWidth()) {
                SettingsDivider(start = 14.dp)
                Text(
                    "子配置",
                    color = scheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp),
                )
                Column(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    entry.variants.forEachIndexed { i, name ->
                        val on = current && i == variantIndex
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (on) accent.copy(alpha = 0.14f) else settingsIdleFill())
                                .then(if (on) Modifier.border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(12.dp)) else Modifier)
                                .clickable { onVariant(i) }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (on) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                null,
                                tint = if (on) accent else scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                name,
                                color = if (on) accent else scheme.onSurface,
                                fontSize = 14.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun displayUrl(url: String): String =
    com.github.tvbox.osc.util.ApiLinkCrypto.maskForDisplay(com.github.tvbox.osc.mobile.ui.local.LocalConfig.display(url))

// ---------------------------------------------------------------- 编辑

@Composable
private fun LiveConfigEditor(
    original: LiveConfigEntry?,
    onDismiss: () -> Unit,
    onSave: (LiveConfigEntry, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(original?.name.orEmpty()) }
    var url by remember { mutableStateOf(com.github.tvbox.osc.util.ApiLinkCrypto.maskForDisplay(original?.url.orEmpty())) }
    var ua by remember { mutableStateOf(original?.ua.orEmpty()) }
    var epg by remember { mutableStateOf(original?.epg.orEmpty()) }
    var logo by remember { mutableStateOf(original?.logo.orEmpty()) }
    val showAdvanced = LocalSettingsSearchLocation.current?.section == LiveEditorSearchPanel
    var advanced by remember {
        mutableStateOf(showAdvanced || original != null && (original.ua + original.epg + original.logo).isNotBlank())
    }
    var saving by remember { mutableStateOf(false) }
    var urlError by remember { mutableStateOf<String?>(null) }

    val localConfig = com.github.tvbox.osc.mobile.ui.local.rememberLocalConfigActions("选择直播配置文件") { api, fileName ->
        url = api
        urlError = null
        if (name.isBlank()) name = fileName
    }

    fun submit() {
        val cleanUrl = if (url.trim() == com.github.tvbox.osc.util.ApiLinkCrypto.MASK) original?.url.orEmpty() else url.trim()
        if (cleanUrl.isEmpty()) {
            urlError = "填写直播源链接，或者选择一个本地文件"
            return
        }
        saving = true
        scope.launch {
            val probe = withContext(Dispatchers.IO) { probe(cleanUrl, ua.trim()) }
            saving = false
            if (probe.error != null) {
                // 校验失败的原因直接写在链接框下面
                urlError = "无法使用这个直播源：${probe.error}"
                return@launch
            }
            val urlChanged = original?.url != cleanUrl
            onSave(
                LiveConfigEntry(
                    id = original?.id ?: System.currentTimeMillis().toString(),
                    name = name.trim().ifBlank { LiveConfigStore.defaultName(cleanUrl) },
                    url = cleanUrl,
                    ua = ua.trim(),
                    epg = epg.trim(),
                    logo = logo.trim(),
                    formatHint = probe.format.ifBlank { if (urlChanged) "" else original.formatHint.orEmpty() },
                    variants = if (probe.format.isNotBlank() || urlChanged) probe.variants else original.variants.orEmpty(),
                ),
                original == null,
            )
            localConfig.onSaved(cleanUrl)
        }
    }

    val advancedSummary = listOfNotNull(
        "UA".takeIf { ua.isNotBlank() },
        "EPG".takeIf { epg.isNotBlank() },
        "台标".takeIf { logo.isNotBlank() },
    ).let { if (it.isEmpty()) "UA、节目单 EPG、台标地址" else "已设置 " + it.joinToString("、") }

    com.github.tvbox.osc.mobile.ui.settings.SettingsFormDialog(
        icon = Icons.Rounded.LiveTv,
        iconColor = SettingsTint.Red,
        title = if (original == null) "添加直播源" else "编辑直播源",
        subtitle = "直播 JSON、m3u / txt 订阅，或含 lives 的 TVBox 配置",
        confirmText = if (original == null) "添加" else "保存",
        loading = saving,
        confirmEnabled = !localConfig.busy,
        loadingText = "正在校验",
        onConfirm = ::submit,
        onDismiss = onDismiss,
    ) {
        com.github.tvbox.osc.mobile.ui.settings.SettingsFormField(
            label = "名称",
            value = name,
            onValueChange = { name = it },
            placeholder = "例如：家庭 IPTV",
            supporting = "不填就按链接自动起名",
            enabled = !saving,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Next),
        )
        Column {
            com.github.tvbox.osc.mobile.ui.settings.SettingsFormField(
                label = "链接或本地文件",
                value = url,
                onValueChange = { url = it; urlError = null },
                placeholder = "http(s):// … .json / .m3u / .txt",
                error = urlError,
                required = true,
                singleLine = false,
                maxLines = 3,
                enabled = !saving,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri),
            )
            com.github.tvbox.osc.mobile.ui.settings.LocalConfigReadMode(
                mode = localConfig.mode,
                onModeChange = localConfig.onModeChange,
                enabled = !saving && !localConfig.busy,
                modifier = Modifier.padding(top = 14.dp),
            )
            ConfigSourceActions(
                modifier = Modifier.padding(top = 10.dp),
                pasteEnabled = !saving,
                localEnabled = !saving && !localConfig.busy,
                onPaste = {
                    val text = (context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                        ?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                    if (text.isNullOrBlank()) Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show() else { url = text; urlError = null }
                },
                onLocal = localConfig.choose,
            )
        }
        com.github.tvbox.osc.mobile.ui.settings.SettingsFormExpandable(
            title = "高级选项",
            summary = advancedSummary,
            expanded = advanced,
            onToggle = { advanced = !advanced },
        ) {
            com.github.tvbox.osc.mobile.ui.settings.SettingsFormField(
                label = "UA", value = ua, onValueChange = { ua = it }, optional = true,
                placeholder = "例如：okhttp/3.15", enabled = !saving,
            )
            com.github.tvbox.osc.mobile.ui.settings.SettingsFormField(
                label = "节目单 EPG", value = epg, onValueChange = { epg = it }, optional = true,
                placeholder = "http://…/?ch={name}&date={date}", singleLine = false, maxLines = 2, enabled = !saving,
            )
            com.github.tvbox.osc.mobile.ui.settings.SettingsFormField(
                label = "台标", value = logo, onValueChange = { logo = it }, optional = true,
                placeholder = "https://…/{name}.png", singleLine = false, maxLines = 2, enabled = !saving,
            )
        }
        com.github.tvbox.osc.mobile.ui.settings.SettingsFormHint(
            "保存前会先拉取一次，识别格式和子线路；本地文件在频道页加载时读取。" +
                "“本地配置”按上方方式读取；导入副本需要配套资源时会提示选择完整文件夹。原文件修改后可长按首页左上角刷新。",
            tags = listOf("JSON", "M3U", "TXT", "本地"),
        )
    }
}

private data class ProbeResult(val format: String, val variants: List<String>, val error: String?)

/**
 * 保存前先拉一次内容识别格式和子配置。
 * 本地文件、clan:// 和拉取失败都不拦截保存，交给频道页加载时由 core 兜底。
 */
private fun probe(url: String, ua: String): ProbeResult {
    val local = !url.startsWith("http://") && !url.startsWith("https://")
    val body = runCatching {
        if (local) {
            localFile(url).takeIf { it.isFile }?.readText()
        } else {
            val client = OkGoHelper.getDefaultClient() ?: com.github.catvod.net.OkHttp.client()
            val req = Request.Builder().url(url).apply { if (ua.isNotBlank()) header("User-Agent", ua) }.build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return ProbeResult("", emptyList(), "HTTP ${resp.code()}")
                resp.body()?.string()
            }
        }
    }.getOrElse { e -> return ProbeResult("", emptyList(), if (local) null else (e.message ?: "无法访问")) }
        ?: return ProbeResult("", emptyList(), null)

    val text = body.trim().removePrefix("﻿").trim()
    if (text.startsWith("{")) {
        val lives = runCatching {
            com.google.gson.JsonParser.parseString(text).asJsonObject.getAsJsonArray("lives")
        }.getOrNull()
        val names = lives?.mapIndexed { i, el ->
            runCatching { el.asJsonObject.get("name").asString }.getOrNull() ?: "线路${i + 1}"
        }.orEmpty()
        return ProbeResult("JSON", names, null)
    }
    if (text.startsWith("[")) return ProbeResult("JSON", emptyList(), null)
    if (text.startsWith("#EXTM3U")) return ProbeResult("M3U", emptyList(), null)
    if (text.contains("#genre#") || text.lineSequence().any { it.contains(",http") || it.contains(",rtmp") || it.contains(",rtsp") }) {
        return ProbeResult("TXT", emptyList(), null)
    }
    if (text.startsWith("<")) return ProbeResult("", emptyList(), "返回的是网页，不是直播源")
    return ProbeResult("", emptyList(), null)
}

private fun localFile(url: String): File =
    com.github.tvbox.osc.mobile.ui.local.LocalConfig.fromApi(url) ?: File(url)
