package com.github.tvbox.osc.mobile.ui.settings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.ui.navigation.NavIconHistory
import com.github.tvbox.osc.mobile.ui.navigation.NavigationIconImages
import com.github.tvbox.osc.mobile.ui.navigation.NavigationItem
import com.github.tvbox.osc.mobile.ui.navigation.isVisibleIn
import com.github.tvbox.osc.mobile.ui.navigation.withOverride
import com.github.tvbox.osc.mobile.ui.theme.*
import com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay
import kotlinx.coroutines.launch

private val placements = listOf("主栏", "更多", "隐藏")

private fun placementOf(c: NavigationConfig, item: NavigationItem): String = when {
    !item.isVisibleIn(c) -> "隐藏"
    item.key in c.overflow -> "更多"
    else -> "主栏"
}

@Composable
internal fun NavigationItemsPanel(c: NavigationConfig, items: List<NavigationItem>) {
    val context = LocalContext.current
    var editing by remember { mutableStateOf<NavigationItem?>(null) }
    var dragging by remember { mutableStateOf<String?>(null) }
    val order = (c.order + items.map { it.key }).distinct()
    val ordered = items.sortedBy { order.indexOf(it.key) }
    val currentOrder by rememberUpdatedState(order)
    val currentItems by rememberUpdatedState(ordered)
    val dragStep = with(LocalDensity.current) { 64.dp.toPx() }
    fun move(key: String, direction: Int) {
        val displayed = currentItems.map { it.key }
        val from = displayed.indexOf(key)
        val to = from + direction
        if (from < 0 || to !in displayed.indices) return
        val list = currentOrder.toMutableList()
        val first = list.indexOf(key)
        val second = list.indexOf(displayed[to])
        if (first < 0 || second < 0) return
        list[first] = list[second]
        list[second] = key
        changeNav { it.copy(order = list) }
    }
    NavNotice("历史和收藏可同时放入主栏；点项目选择“主栏”“更多”或“隐藏”，长按左侧手柄拖动排序。")
    SettingsGroup(title = "导航项目", action = "恢复排序", onAction = { changeNav { it.copy(order = emptyList()) } }) {
        ordered.forEachIndexed { index, item ->
            key(item.key) {
                val override = c.itemOverrides[item.key]
                val resolved = remember(override, item, ordered) { item.withOverride(override, ordered, context) }
                NavItemRow(
                    label = resolved.label,
                    icon = resolved.icon,
                    image = resolved.imageModel,
                    tag = "navItemRow-" + item.key,
                    available = item.available,
                    hint = when {
                        !item.available -> item.unavailableReason ?: "当前不可用"
                        item.optional && !item.isVisibleIn(c) -> "可添加到底栏"
                        override != null -> "已自定义"
                        else -> null
                    },
                    placement = placementOf(c, item),
                    highlighted = dragging == item.key,
                    divider = index < ordered.lastIndex,
                    onClick = { editing = item },
                    dragModifier = Modifier.pointerInput(item.key, dragStep) {
                        var travel = 0f
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragging = item.key; travel = 0f },
                            onDragEnd = { dragging = null },
                            onDragCancel = { dragging = null },
                            onDrag = { change, amount ->
                                change.consume()
                                travel += amount.y
                                if (kotlin.math.abs(travel) >= dragStep) {
                                    move(item.key, if (travel > 0) 1 else -1)
                                    travel = 0f
                                }
                            },
                        )
                    },
                )
            }
        }
        if (ordered.isEmpty()) NavEmpty("暂无可配置的导航项目")
    }
    NavSection("启动页面", subtitle = "指定的页面不可用时回到首页；“跟随原设置”继续使用已有的插件启动偏好。") {
        val choices = listOf("" to "跟随原设置", "last" to "上次主页面") +
            ordered.filter { it.available && it.action == null && it.isVisibleIn(c) }.map {
                it.key to (c.itemOverrides[it.key]?.label?.takeIf(String::isNotBlank) ?: it.label)
            }
        NavChoices("打开应用时进入", choices, c.startupKey, { v -> changeNav { it.copy(startupKey = v) } })
    }
    val missing = (c.order + c.hidden + c.overflow + c.optionalItems + c.itemOverrides.keys).distinct().count { saved -> items.none { it.key == saved } }
    if (missing > 0) NavNotice("另外保留了 $missing 个暂未安装入口的配置，重新安装相应插件后可继续使用。")
    editing?.let { item ->
        EditNavigationItem(
            item = item,
            pool = ordered,
            initial = c.itemOverrides[item.key] ?: NavItemOverride(),
            placement = placementOf(c, item),
            onDismiss = { editing = null },
            onSave = { replacement, placement ->
                changeNav { next ->
                    next.copy(
                        itemOverrides = if (replacement == NavItemOverride()) next.itemOverrides - item.key
                        else next.itemOverrides + (item.key to replacement),
                        optionalItems = if (item.optional && placement != "隐藏") next.optionalItems + item.key
                            else if (item.optional) next.optionalItems - item.key else next.optionalItems,
                        hidden = if (placement == "隐藏") next.hidden + item.key else next.hidden - item.key,
                        overflow = if (placement == "更多") next.overflow + item.key else next.overflow - item.key,
                    )
                }
                editing = null
            },
        )
    }
}

@Composable
private fun NavItemRow(
    label: String,
    icon: ImageVector,
    image: Any?,
    tag: String,
    available: Boolean,
    hint: String?,
    placement: String,
    highlighted: Boolean,
    divider: Boolean,
    onClick: () -> Unit,
    dragModifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().background(if (highlighted) settingsIdleFill() else Color.Transparent),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(dragModifier.size(34.dp), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Rounded.DragHandle,
                    contentDescription = "长按拖动" + label,
                    tint = scheme.onSurfaceVariant.copy(alpha = .5f),
                    modifier = Modifier.size(20.dp),
                )
            }
            Row(
                Modifier
                    .weight(1f)
                    .testTag(tag)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onClick)
                    .padding(horizontal = 2.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavIconView(icon, image, 30.dp, if (available) SettingsTint.Blue else SettingsTint.Gray)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        label,
                        fontSize = 15.sp,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hint != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            hint,
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Text(
                placement,
                fontSize = 12.sp,
                color = if (placement == "主栏") scheme.onSurfaceVariant else settingsAccent(),
                modifier = Modifier.padding(start = 2.dp, end = 2.dp),
            )
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = .45f),
                modifier = Modifier.size(18.dp),
            )
        }
        if (divider) SettingsDivider()
    }
}

/** 列表和弹窗共用的图标块：矢量用彩色方块，自定义图片原样铺在里面 */
@Composable
private fun NavIconView(icon: ImageVector, image: Any?, size: Dp, tint: Color, tag: String? = null) {
    val tagModifier = if (tag != null) Modifier.testTag(tag) else Modifier
    if (image != null) {
        Box(
            Modifier.size(size).then(tagModifier).clip(RoundedCornerShape(size * 0.27f)).background(settingsIdleFill()),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = image,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(size * 0.1f),
            )
        }
    } else {
        Box(tagModifier) { SettingsIconTile(icon, tint, size) }
    }
}

@Composable
private fun EditNavigationItem(
    item: NavigationItem,
    pool: List<NavigationItem>,
    initial: NavItemOverride,
    placement: String,
    onDismiss: () -> Unit,
    onSave: (NavItemOverride, String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember(item.key) { mutableStateOf(initial.label) }
    var icon by remember(item.key) { mutableStateOf(initial.icon) }
    var where by remember(item.key, placement) { mutableStateOf(placement) }
    var linkOpen by remember(item.key) { mutableStateOf(false) }
    var link by remember(item.key) { mutableStateOf("") }
    var busy by remember(item.key) { mutableStateOf(false) }
    var recent by remember(item.key) { mutableStateOf(NavIconHistory.load()) }
    var menuRef by remember(item.key) { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val isHome = item.key == "home"
    val isSettings = item.key == "settings"
    val options = when {
        isHome -> listOf("主栏")
        isSettings -> placements.filterNot { it == "隐藏" }
        else -> placements
    }

    fun copyIcon(ref: String) {
        val code = NavigationIconImages.exportText(context, ref) ?: return
        clipboard.setText(AnnotatedString(code))
        Toast.makeText(context, "图标代码已复制，对方粘到「链接/代码」就能用", Toast.LENGTH_SHORT).show()
    }

    fun shareIcon(ref: String) {
        val code = NavigationIconImages.exportText(context, ref) ?: return
        runCatching {
            context.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, code)
                    },
                    "分享图标代码",
                ),
            )
        }
    }

    fun applyIcon(saved: String) {
        icon = saved
        NavIconHistory.record(saved)
        recent = NavIconHistory.load()
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val saved = NavigationIconImages.saveLocal(context, uri)
            busy = false
            if (saved != null) applyIcon(saved)
            else Toast.makeText(context, "这张图片读取失败，换一张试试", Toast.LENGTH_SHORT).show()
        }
    }
    val current = remember(icon, name, item.key) { item.withOverride(NavItemOverride(name, icon), pool, context) }

    BaseThemeOverlay {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("自定义" + item.label) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        NavIconView(current.icon, current.imageModel, 40.dp, SettingsTint.Blue, tag = "navIconPreview")
                        Spacer(Modifier.width(12.dp))
                        SettingsTextField(
                            value = name,
                            onValueChange = { name = it.take(16) },
                            placeholder = "显示名称，留空用「" + item.label + "」",
                            modifier = Modifier.weight(1f),
                        )
                    }
                    FieldLabel("显示位置")
                    SettingsChoices(
                        options.map { it to it }, where, { where = it },
                        columns = options.size,
                    )
                    if (isHome || isSettings) {
                        Text(
                            if (isHome) "首页始终保留在主栏" else "设置不可隐藏，可放入「更多」",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    FieldLabel("图标", trailing = iconSourceLabel(icon, pool))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconActionChip("原始图标", icon.isEmpty()) { icon = "" }
                        IconActionChip("相册", false, enabled = !busy) { pickImage.launch("image/*") }
                        // 文案固定，避免展开/收起时按钮宽度变化带着整行跳
                        IconActionChip("链接/代码", linkOpen, enabled = !busy) { linkOpen = !linkOpen }
                    }
                    if (pool.isNotEmpty()) {
                        Text(
                            "借用其它入口的图标",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
                        )
                        IconGrid(pool = pool, selected = icon) { icon = it }
                    }
                    if (recent.isNotEmpty()) {
                        Text(
                            "最近用过（长按可导出）",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
                        )
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            recent.forEach { ref ->
                                RecentIconTile(
                                    ref = ref,
                                    selected = icon == ref,
                                    onClick = { icon = ref },
                                    onLongClick = { menuRef = ref },
                                )
                            }
                        }
                    }
                    if (linkOpen) {
                        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            SettingsTextField(
                                value = link,
                                onValueChange = { link = it.take(6000) },
                                placeholder = "图片地址，或直接粘贴 SVG 代码",
                                singleLine = false,
                                modifier = Modifier.weight(1f).heightIn(max = 132.dp).testTag("navIconLinkInput"),
                            )
                            Spacer(Modifier.width(8.dp))
                            if (busy) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                TextButton(enabled = link.isNotBlank(), onClick = {
                                    busy = true
                                    scope.launch {
                                        val saved = NavigationIconImages.saveUserInput(context, link)
                                        busy = false
                                        if (saved != null) {
                                            applyIcon(saved)
                                            linkOpen = false
                                            link = ""
                                        } else {
                                            Toast.makeText(context, "没认出这段内容，换张图片或检查地址", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }, modifier = Modifier.testTag("navIconLinkSave")) {
                                    Text("保存", fontSize = 14.sp, color = settingsAccent())
                                }
                            }
                        }
                    }
                    Box {
                        IconExportMenu(
                            expanded = menuRef != null,
                            onDismiss = { menuRef = null },
                            onCopy = { menuRef?.let { copyIcon(it) }; menuRef = null },
                            onShare = { menuRef?.let { shareIcon(it) }; menuRef = null },
                            onRemove = menuRef?.let { target ->
                                {
                                    NavIconHistory.remove(target)
                                    recent = NavIconHistory.load()
                                    menuRef = null
                                }
                            },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { NavIconHistory.record(icon)
                    onSave(NavItemOverride(name.trim(), icon), where) }) {
                    Text("保存", color = settingsAccent())
                }
            },
            dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        )
    }
}

@Composable
private fun FieldLabel(text: String, trailing: String? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            Text(trailing, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 单个图标的导出菜单：复制代码 / 分享 / 移除记录 */
@Composable
private fun IconExportMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onRemove: (() -> Unit)?,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("复制图标代码") }, onClick = onCopy)
        DropdownMenuItem(text = { Text("分享图标代码") }, onClick = onShare)
        onRemove?.let {
            HorizontalDivider()
            DropdownMenuItem(text = { Text("从最近用过里移除") }, onClick = it)
        }
    }
}

/** 当前图标取自哪里，用户一眼能对上 */
private fun iconSourceLabel(icon: String, pool: List<NavigationItem>): String = when {
    icon.isEmpty() -> "模块自带图标"
    NavigationIconImages.isModule(icon) -> {
        val key = icon.removePrefix(NavigationIconImages.MODULE_PREFIX)
        "借用「" + (pool.firstOrNull { it.key == key }?.label ?: key) + "」"
    }
    NavigationIconImages.isImage(icon) -> if (icon.endsWith(".svg")) "SVG 图标" else "图片图标"
    else -> "内置图标"
}

/** 最近用过的图标：点一下套用，长按导出 */
@Composable
private fun RecentIconTile(ref: String, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val context = LocalContext.current
    val accent = settingsAccent()
    val shape = RoundedCornerShape(10.dp)
    val file = remember(ref) { NavigationIconImages.fileOf(context, ref) }
    Box(
        Modifier
            .size(40.dp)
            .testTag("navRecentIcon")
            .clip(shape)
            .background(if (selected) accent.copy(alpha = .14f) else settingsIdleFill())
            .border(1.dp, if (selected) accent else Color.Transparent, shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        contentAlignment = Alignment.Center,
    ) {
        if (file != null) {
            AsyncImage(
                model = file,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(8.dp),
            )
        }
    }
}

/** 图标来源的小按钮；[selected] 只改颜色，不动字重，避免文字宽度变化带着整行跳动 */
@Composable
private fun IconActionChip(label: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val accent = settingsAccent()
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Text(
        label,
        fontSize = 13.sp,
        color = when {
            !enabled -> scheme.onSurfaceVariant.copy(alpha = .4f)
            selected -> accent
            else -> scheme.onSurfaceVariant
        },
        maxLines = 1,
        modifier = Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = .12f) else settingsIdleFill())
            .border(1.dp, if (selected) accent.copy(alpha = .4f) else Color.Transparent, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** 图标网格：条目有多少就排多少，插件新增的入口自动出现 */
@Composable
private fun IconGrid(pool: List<NavigationItem>, selected: String, onSelect: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val accent = settingsAccent()
    Column(Modifier.fillMaxWidth()) {
        pool.chunked(6).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { entry ->
                    val ref = NavigationIconImages.MODULE_PREFIX + entry.key
                    val on = ref == selected
                    val shape = RoundedCornerShape(10.dp)
                    Box(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(shape)
                            .background(if (on) accent.copy(alpha = .14f) else settingsIdleFill())
                            .border(1.dp, if (on) accent else Color.Transparent, shape)
                            .clickable { onSelect(ref) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            entry.icon,
                            contentDescription = entry.label,
                            tint = if (on) accent else scheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
