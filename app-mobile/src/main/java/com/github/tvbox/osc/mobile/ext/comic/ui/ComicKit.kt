package com.github.tvbox.osc.mobile.ext.comic.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.ext.comic.data.ComicItem
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.ui.ReadingChip
import com.github.tvbox.osc.mobile.reading.ui.ReadingCover
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingEmpty
import com.github.tvbox.osc.mobile.reading.ui.ReadingError
import com.github.tvbox.osc.mobile.reading.ui.ReadingItemCell
import com.github.tvbox.osc.mobile.reading.ui.ReadingLoading
import com.github.tvbox.osc.mobile.reading.ui.ReadingSectionTitle
import com.github.tvbox.osc.mobile.reading.ui.ReadingTopBar
import com.github.tvbox.osc.mobile.reading.ui.readingAccent
import com.github.tvbox.osc.mobile.reading.ui.readingBottomSpacer

internal fun ComicItem.toReadingItem(): ReadingItem = ReadingItem(
    id = id,
    name = name,
    cover = cover,
    remarks = remarks,
    author = author,
    intro = intro,
    sourceKey = sourceKey,
)

/** 漫画封面：统一委托给漫画领域视觉体系 */
@Composable
internal fun ComicCover(url: String, modifier: Modifier = Modifier, radius: Dp = 10.dp, title: String = "") =
    ReadingCover(url = url, modifier = modifier, radius = radius, title = title, domain = ReadingDomain.Comic)

/** 分类/筛选胶囊 */
@Composable
internal fun ComicChip(text: String, selected: Boolean, onClick: () -> Unit) =
    ReadingChip(text = text, selected = selected, onClick = onClick, accent = readingAccent(ReadingDomain.Comic))

@Composable
internal fun ComicSectionTitle(text: String, modifier: Modifier = Modifier, trailing: String? = null) =
    ReadingSectionTitle(text = text, trailing = trailing, modifier = modifier)

@Composable
internal fun ComicLoading(text: String = "加载中…", modifier: Modifier = Modifier) {
    Box(modifier) { ReadingLoading(text) }
}

@Composable
internal fun ComicEmpty(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Box(modifier) {
        ReadingEmpty(
            text = text,
            icon = ReadingDomain.Comic.icon,
            actionLabel = action,
            onAction = if (action != null) onAction else null,
        )
    }
}

@Composable
internal fun ComicError(message: String, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    Box(modifier) { ReadingError(message = message, onRetry = onRetry) }
}

@Composable
internal fun ComicTopBar(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    content: @Composable RowScope.() -> Unit = {},
) = ReadingTopBar(title = title, onBack = onBack, subtitle = subtitle, content = content)

internal fun bottomSpacer(padding: Dp): Dp = readingBottomSpacer(padding)

/** 漫画海报卡片（含底部渐变状态角标） */
@Composable
internal fun ComicItemCell(item: ComicItem, badgeOverride: String? = null, onClick: () -> Unit) {
    ReadingItemCell(
        item = item.toReadingItem(),
        domain = ReadingDomain.Comic,
        badgeOverride = badgeOverride,
        onClick = onClick,
    )
}

internal val ComicGridPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
