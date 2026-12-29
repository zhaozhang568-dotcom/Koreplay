package com.github.tvbox.osc.mobile.ui.modern

import com.github.tvbox.osc.mobile.ui.adaptive.horizontalSafePadding
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.SearchUiState
import com.github.tvbox.osc.mobile.data.SearchViewModel
import com.github.tvbox.osc.mobile.data.VodItem
import com.orhanobut.hawk.Hawk

internal const val KeySideBySide = "mobile_search_side_by_side"

/**
 * 现代搜索页：圆角搜索框 + 文字「搜索」按钮，热搜是带名次的排行榜，结果页左侧站源栏是胶囊选中。
 * 行为与经典搜索页一致（同一个 SearchViewModel，所有交互走原方法）。
 */
@Composable
fun ModernSearchScreen(vm: SearchViewModel, onBack: () -> Unit, onOpenItem: (VodItem) -> Unit) {
    val state by vm.state.collectAsState()
    val palette = modernPalette()
    // 按窗口宽高比判横屏：平板横放、折叠屏展开后的横向窗口都算
    val landscape = com.github.tvbox.osc.mobile.ui.adaptive.windowLayout().landscape
    var showFilter by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var sideBySide by remember { mutableStateOf(Hawk.get(KeySideBySide, false)) }
    val focusRequester = remember { FocusRequester() }
    val suggestionFirstFocus = remember { FocusRequester() }
    val isTv = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    LaunchedEffect(state.hasKeyword) {
        if (!state.hasKeyword) runCatching { focusRequester.requestFocus() }
    }
    // 一发起搜索就收键盘，结果直接可点
    LaunchedEffect(state.searching) {
        if (state.searching) {
            keyboard?.hide()
            focusManager.clearFocus()
        }
    }
    val submit = {
        vm.hideSuggestions()
        vm.search()
    }

    Column(Modifier.fillMaxSize().background(palette.canvas).horizontalSafePadding()) {
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(56.dp)
                .padding(start = 10.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModernIconButton(ModernIcons.Back, "返回", onClick = onBack, iconSize = 18.dp)
            Spacer(Modifier.width(8.dp))
            ModernSearchField(
                value = state.input,
                onValueChange = vm::onInput,
                placeholder = "搜索影片、剧集、综艺",
                modifier = Modifier.weight(1f).onPreviewKeyEvent { event ->
                    // TV：输入框向下键明确进联想第一项并收键盘
                    if (isTv && event.type == KeyEventType.KeyDown &&
                        event.key == Key.DirectionDown &&
                        state.showSuggestions && state.suggestions.isNotEmpty()
                    ) {
                        keyboard?.hide()
                        runCatching { suggestionFirstFocus.requestFocus() }
                        true
                    } else false
                },
                onSearch = submit,
                onClear = vm::clearInput,
                focusRequester = focusRequester,
            )
            if (state.input.isNotBlank()) {
                Text(
                    "搜索",
                    color = palette.accent,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.modernClick(onClick = submit).padding(horizontal = 10.dp, vertical = 8.dp),
                )
            } else {
                Spacer(Modifier.width(6.dp))
            }
            ModernIconButton(ModernIcons.Filter, "指定搜索源", onClick = { showFilter = true }, filled = false, iconSize = 20.dp)
            if (state.hasKeyword && state.tabs.isNotEmpty()) {
                if (landscape) {
                    ModernIconButton(
                        if (sideBySide) ModernIcons.ListRows else com.github.tvbox.osc.mobile.ui.player.CinemaIcons.Aspect,
                        if (sideBySide) "切换到上下布局" else "切换到左右布局",
                        onClick = {
                            sideBySide = !sideBySide
                            Hawk.put(KeySideBySide, sideBySide)
                        },
                        filled = false,
                        iconSize = 20.dp,
                    )
                }
                ModernIconButton(
                    if (state.resultViewMode == 0) ModernIcons.ListRows else ModernIcons.Grid,
                    if (state.resultViewMode == 0) "切换到列表视图" else "切换到网格视图",
                    onClick = vm::toggleResultViewMode,
                    filled = false,
                    iconSize = 20.dp,
                )
            }
        }
        Box(Modifier.fillMaxSize()) {
            when {
                !state.hasKeyword && landscape -> ModernTrendingLandscape(state, vm) { confirmClear = true }
                !state.hasKeyword -> ModernTrendingPortrait(state, vm) { confirmClear = true }
                landscape && !sideBySide -> ModernResultsStacked(state, vm, onOpenItem)
                else -> ModernResultsSplit(state, vm, onOpenItem, landscape)
            }
            if (state.showSuggestions) ModernSuggestions(state, vm, focusRequester, suggestionFirstFocus)
        }
    }

    if (showFilter) ModernSourceFilterSheet(state, vm) { showFilter = false }
    if (confirmClear) {
        ModernAlert(
            title = "清空搜索历史？",
            confirmLabel = "清空",
            destructive = true,
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                vm.clearHistory()
            },
        )
    }
}

/** 搜索建议：浮在顶栏下的圆角卡片，输入的字高亮 */
@Composable
private fun ModernSuggestions(state: SearchUiState, vm: SearchViewModel, inputFocus: FocusRequester, firstFocus: FocusRequester) {
    if (!state.suggestionsLoading && state.suggestions.isEmpty()) return
    com.github.tvbox.osc.mobile.ui.wallpaper.BaseThemeOverlay {
        val palette = modernPalette()
        val isTv = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
        val keyboard = LocalSoftwareKeyboardController.current
        var focusedIndex by remember { mutableStateOf(-1) }
        Box(
            Modifier
                .fillMaxSize()
                .then(if (isTv) Modifier.focusProperties { canFocus = false } else Modifier)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { vm.hideSuggestions() },
        ) {
            Column(
                Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth()
                    .shadow(16.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black.copy(alpha = 0.18f), spotColor = Color.Black.copy(alpha = 0.22f))
                    .clip(RoundedCornerShape(16.dp))
                    .background(androidx.compose.material3.MaterialTheme.colorScheme.surface)
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
            ) {
                if (state.suggestionsLoading && state.suggestions.isEmpty()) {
                    ModernSpinner(Modifier.fillMaxWidth().padding(16.dp), size = 20.dp)
                }
                val typed = state.input.trim()
                state.suggestions.forEachIndexed { index, word ->
                    Row(
                        Modifier.fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(firstFocus) else Modifier)
                            .then(
                                if (isTv && index == 0) Modifier.focusProperties { up = inputFocus }
                                else Modifier,
                            )
                            .onFocusChanged {
                                if (it.isFocused) {
                                    focusedIndex = index
                                    if (isTv) keyboard?.hide()
                                }
                            }
                            .background(
                                if (isTv && focusedIndex == index) palette.accent.copy(alpha = 0.12f)
                                else Color.Transparent,
                            )
                            .border(
                                width = 2.5.dp,
                                color = if (isTv && focusedIndex == index) palette.accent else Color.Transparent,
                            )
                            .rowClick { vm.onSuggestionSelected(word) }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(ModernIcons.Search, contentDescription = null, tint = palette.tertiary, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            buildAnnotatedString {
                                val at = if (typed.isEmpty()) -1 else word.indexOf(typed, ignoreCase = true)
                                if (at < 0) {
                                    append(word)
                                } else {
                                    append(word.substring(0, at))
                                    withStyle(SpanStyle(color = palette.accent, fontWeight = FontWeight.SemiBold)) {
                                        append(word.substring(at, at + typed.length))
                                    }
                                    append(word.substring(at + typed.length))
                                }
                            },
                            color = palette.label,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(ModernIcons.ArrowUpLeft, contentDescription = null, tint = palette.tertiary, modifier = Modifier.size(15.dp))
                    }
                    if (index != state.suggestions.lastIndex) Hairline(start = 44.dp)
                }
            }
        }
    }
}
