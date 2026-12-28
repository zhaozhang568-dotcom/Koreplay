package com.github.tvbox.osc.mobile.reading.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Album
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.reading.data.ReadingItem

/**
 * 旗舰级「书架 / 追漫 / 收藏」页（小说 / 漫画 / 听书共用）：
 * - 默认进入「仿真 3D 实木书架」视图：立式书脊 + 宣纸题签竖排书名 + 点击展卷精装封面 + 底部展台铭牌
 * - 一键切换「画廊」网格/列表视图，满足大量藏书快速一览与批量管理
 */
@Composable
fun ReadingShelfScreen(
    title: String,
    items: List<ReadingItem>,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpen: (ReadingItem) -> Unit,
    onRemove: (ReadingItem) -> Unit,
    domain: ReadingDomain = ReadingDomain.Novel,
    progressHint: (ReadingItem) -> String? = { null },
) {
    var shelf3dMode by rememberSaveable { mutableStateOf(true) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var listMode by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    val shown = remember(items, query) {
        val key = query.trim()
        if (key.isEmpty()) items
        else items.filter {
            it.name.contains(key, ignoreCase = true) || it.author.contains(key, ignoreCase = true)
        }
    }

    if (shelf3dMode) {
        if (domain == ReadingDomain.Audio) {
            ReadingAudioAlbumShelf(
                items = shown,
                allCount = items.size,
                query = query,
                onQueryChange = { query = it },
                editing = editing,
                onToggleEdit = { editing = !editing },
                onSwitchToGallery = { shelf3dMode = false },
                bottomPadding = bottomPadding,
                progressHint = progressHint,
                onBack = onBack,
                onOpen = onOpen,
                onRemove = onRemove,
            )
        } else {
            ReadingWoodenBookshelf(
                title = title,
                items = shown,
                allCount = items.size,
                query = query,
                onQueryChange = { query = it },
                editing = editing,
                onToggleEdit = { editing = !editing },
                onSwitchToGallery = { shelf3dMode = false },
                bottomPadding = bottomPadding,
                domain = domain,
                progressHint = progressHint,
                onBack = onBack,
                onOpen = onOpen,
                onRemove = onRemove,
            )
        }
        return
    }

    ReadingShelfGalleryBody(
        title = title,
        items = items,
        shown = shown,
        query = query,
        onQueryChange = { query = it },
        editing = editing,
        onToggleEdit = { editing = !editing },
        listMode = listMode,
        onToggleListMode = { listMode = !listMode },
        onSwitchToShelf3d = { shelf3dMode = true },
        bottomPadding = bottomPadding,
        domain = domain,
        progressHint = progressHint,
        onBack = onBack,
        onOpen = onOpen,
        onRemove = onRemove,
    )
}

@Composable
private fun ReadingShelfGalleryBody(
    title: String,
    items: List<ReadingItem>,
    shown: List<ReadingItem>,
    query: String,
    onQueryChange: (String) -> Unit,
    editing: Boolean,
    onToggleEdit: () -> Unit,
    listMode: Boolean,
    onToggleListMode: () -> Unit,
    onSwitchToShelf3d: () -> Unit,
    bottomPadding: Dp,
    domain: ReadingDomain,
    progressHint: (ReadingItem) -> String?,
    onBack: () -> Unit,
    onOpen: (ReadingItem) -> Unit,
    onRemove: (ReadingItem) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val accent = readingAccent(domain)
    val dark = isReadingDark()

    Column(Modifier.fillMaxSize()) {
        ReadingTopBar(
            title = title,
            subtitle = if (items.isEmpty()) "空书架" else "已收藏 ${items.size} 部",
            onBack = onBack,
        ) {
            // 切回 3D 书架 / 3D 专辑架快捷按钮
            Row(
                Modifier
                    .padding(end = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(accent.copy(alpha = if (dark) 0.20f else 0.12f))
                    .border(0.6.dp, accent.copy(alpha = 0.40f), RoundedCornerShape(50))
                    .clickable(onClick = onSwitchToShelf3d)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = if (domain == ReadingDomain.Audio) Icons.Outlined.Album else Icons.Outlined.AutoStories,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = if (domain == ReadingDomain.Audio) "专辑" else "书架",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (items.isNotEmpty()) {
                IconButton(onClick = onToggleListMode, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (listMode) Icons.Outlined.GridView else Icons.AutoMirrored.Outlined.ViewList,
                        contentDescription = if (listMode) "切换网格" else "切换列表",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Box(
                    Modifier
                        .padding(end = 4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (editing) accent.copy(alpha = if (dark) 0.22f else 0.14f)
                            else scheme.surfaceVariant.copy(alpha = if (dark) 0.58f else 0.72f),
                        )
                        .clickable(onClick = onToggleEdit)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                ) {
                    Text(
                        text = if (editing) "完成" else "管理",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (editing) accent else scheme.onSurface,
                    )
                }
            }
        }

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ReadingEmpty(
                    text = "书架还是空的。\n在${domain.label}详情页或阅读时点击收藏，心仪作品会自动收录到这里。",
                    icon = Icons.Outlined.Bookmarks,
                )
            }
            return@Column
        }

        AnimatedVisibility(visible = items.size >= 4) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .height(40.dp)
                    .clip(RoundedCornerShape(50))
                    .background(scheme.surfaceVariant.copy(alpha = if (dark) 0.56f else 0.74f))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(17.dp))
                Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text("在书架中查找…", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        cursorBrush = SolidColor(accent),
                        textStyle = TextStyle(color = scheme.onSurface, fontSize = 13.5.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (query.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "清空",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(17.dp).clip(CircleShape).clickable { onQueryChange("") },
                    )
                }
            }
        }

        if (shown.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                ReadingEmpty("书架里没有找到与「$query」匹配的作品。")
            }
            return@Column
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val cols = if (listMode) readingListColumns(maxWidth) else readingPosterColumns(maxWidth)
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    top = 12.dp,
                    bottom = readingBottomSpacer(bottomPadding),
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(if (listMode) 10.dp else 16.dp),
            ) {
                items(shown, key = { it.sourceKey + "/" + it.id }) { item ->
                    val hint = remember(item.sourceKey, item.id) { progressHint(item) }
                    if (listMode) {
                        ShelfListCard(
                            item = item,
                            domain = domain,
                            hint = hint,
                            editing = editing,
                            accent = accent,
                            onOpen = { if (!editing) onOpen(item) },
                            onRemove = { onRemove(item) },
                        )
                    } else {
                        Box {
                            ReadingItemCell(
                                item = item,
                                domain = domain,
                                badgeOverride = hint ?: item.remarks,
                                onClick = { if (!editing) onOpen(item) },
                            )
                            if (editing) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(26.dp)
                                        .shadow(4.dp, CircleShape)
                                        .clip(CircleShape)
                                        .background(scheme.error)
                                        .clickable { onRemove(item) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Rounded.Close,
                                        contentDescription = "移出书架",
                                        tint = scheme.onError,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfListCard(
    item: ReadingItem,
    domain: ReadingDomain,
    hint: String?,
    editing: Boolean,
    accent: Color,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val dark = isReadingDark()
    val shape = RoundedCornerShape(16.dp)
    val title = readableName(item.name, "未命名")
    Row(
        Modifier
            .fillMaxWidth()
            .shadow(if (dark) 0.dp else 2.dp, shape, ambientColor = Color.Black.copy(0.05f))
            .clip(shape)
            .background(readingCardContainer())
            .border(0.6.dp, readingCardBorder(), shape)
            .clickable(onClick = onOpen)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val w = if (domain == ReadingDomain.Audio) 58.dp else 52.dp
        val h = if (domain == ReadingDomain.Audio) 58.dp else 72.dp
        ReadingCover(
            url = item.cover,
            modifier = Modifier.size(w, h),
            radius = if (domain == ReadingDomain.Audio) 12.dp else 8.dp,
            title = title,
            domain = domain,
        )
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 6.dp)) {
            Text(
                text = title,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!hint.isNullOrBlank()) {
                Text(
                    text = hint,
                    modifier = Modifier.padding(top = 4.dp),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val meta = listOfNotNull(
                item.author.takeIf { it.isNotBlank() },
                item.remarks.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    modifier = Modifier.padding(top = 3.dp),
                    fontSize = 11.5.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (editing) {
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Outlined.DeleteOutline,
                    contentDescription = "移出书架",
                    tint = scheme.error,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
    }
}
