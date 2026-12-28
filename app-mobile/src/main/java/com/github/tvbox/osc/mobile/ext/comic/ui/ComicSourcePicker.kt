package com.github.tvbox.osc.mobile.ext.comic.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.ui.ReadingDomain
import com.github.tvbox.osc.mobile.reading.ui.ReadingSourcePicker

/**
 * 漫画换源抽屉：统一复用于竖屏底部抽屉 / 横屏侧边面板的高定视觉。
 */
@Composable
internal fun ComicSourcePicker(
    sources: List<ComicSource>,
    currentKey: String,
    onDismiss: () -> Unit,
    onSelect: (ComicSource) -> Unit,
) {
    val mapped = remember(sources) {
        sources.map { ReadingSource(it.key, it.name, it.api, it.header, it.ext) }
    }
    val byKey = remember(sources) { sources.associateBy { it.key } }
    ReadingSourcePicker(
        sources = mapped,
        currentKey = currentKey,
        onDismiss = onDismiss,
        onSelect = { picked -> byKey[picked.key]?.let(onSelect) },
        domain = ReadingDomain.Comic,
    )
}
