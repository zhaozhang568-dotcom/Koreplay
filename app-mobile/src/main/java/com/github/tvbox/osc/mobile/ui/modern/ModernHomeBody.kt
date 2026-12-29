package com.github.tvbox.osc.mobile.ui.modern

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.data.HomeUiState
import com.github.tvbox.osc.mobile.data.LoadPhase
import com.github.tvbox.osc.mobile.data.VodItem
import com.github.tvbox.osc.mobile.ui.home.HomeItemList
import com.github.tvbox.osc.mobile.ui.home.swipeToSwitchCategory

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModernHomeBody(
    state: HomeUiState,
    modifier: Modifier,
    scrolled: Boolean,
    onSelectCategory: (String) -> Unit,
    onSelectFilter: (String, String) -> Unit,
    onToggleFilters: () -> Unit,
    onCycleStyle: () -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onOpenCategories: () -> Unit,
    onFolderBack: () -> Unit,
    onOpenDetail: (VodItem) -> Unit,
    onItemLongPress: (VodItem) -> Unit,
    onScroll: (Boolean, Int) -> Unit,
) {
    // 列表离开顶部后，分类栏底下浮出发丝线和内容分层
    val divider by animateFloatAsState(if (scrolled) 1f else 0f, label = "barDivider")

    Column(modifier) {
        ModernCategoryBar(
            classes = state.classes,
            selectedTypeId = state.selectedTypeId,
            displayStyle = state.displayStyle,
            showFilters = state.showFilters,
            hasFilters = state.filters.isNotEmpty(),
            canGoBack = state.canGoBack,
            onSelect = onSelectCategory,
            onBack = onFolderBack,
            onCycleStyle = onCycleStyle,
            onToggleFilters = onToggleFilters,
            onOpenPicker = onOpenCategories,
        )
        if (state.showFilters && state.filters.isNotEmpty()) {
            ModernFilterBar(groups = state.filters, selected = state.selectedFilters, onSelect = onSelectFilter)
        }
        Box(Modifier.graphicsLayer { alpha = divider }) { Hairline() }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            // 指示器至少转一会儿，结束后列表按行淡入：数据没变也看得出刷新过
            val refreshFeedback = com.github.tvbox.osc.mobile.ui.home.rememberRefreshFeedback(state.refreshing)
            // TV 没有触摸下拉：下拉刷新指示器会在遥控滚动网格时误触发，白圈压海报还带抖，电视上直接不用
            val tvMode = com.github.tvbox.osc.mobile.ui.tv.LocalTvMode.current
            val homeContent: @Composable () -> Unit = {
                androidx.compose.runtime.CompositionLocalProvider(com.github.tvbox.osc.mobile.ui.home.LocalRefreshPulse provides refreshFeedback.pulse) {
                when {
                    state.listPhase == LoadPhase.Loading -> HomeSkeleton(Modifier.fillMaxSize(), withCategories = false)

                    state.listPhase == LoadPhase.Error -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ModernEmpty(
                            icon = ModernIcons.Refresh,
                            title = "加载失败",
                            message = state.listMessage.ifBlank { null },
                            actions = { ModernButton("重试", onClick = onRefresh, height = 40.dp) },
                        )
                    }

                    state.items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ModernEmpty(
                            icon = ModernIcons.Tv,
                            title = "暂无内容",
                            message = "这个分类下还没有影片",
                            actions = { ModernButton("刷新", onClick = onRefresh, prominent = false, height = 38.dp) },
                        )
                    }

                    else -> HomeItemList(
                        state = state,
                        onLoadMore = onLoadMore,
                        onItemTap = onOpenDetail,
                        onItemLongPress = onItemLongPress,
                        onScroll = onScroll,
                    )
                }
                }
            }
            if (tvMode) {
                Box(Modifier.fillMaxSize()) { homeContent() }
            } else {
                PullToRefreshBox(
                    isRefreshing = state.refreshing || refreshFeedback.holding,
                    onRefresh = onRefresh,
                    modifier = Modifier
                        .fillMaxSize()
                        .swipeToSwitchCategory(state.classes, state.selectedTypeId, onSelectCategory),
                ) { homeContent() }
            }
        }
    }
}

/** 骨架屏：分类胶囊 + 三行海报占位，共用一束流光 */
@Composable
internal fun HomeSkeleton(modifier: Modifier, withCategories: Boolean) {
    val brush = rememberShimmerBrush()
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
    // 按实际可用宽度排骨架列数，横屏/平板不会只铺半屏
    val columns = ((maxWidth.value - 32) / 112).toInt().coerceIn(3, 10)
    // 横屏手机高度矮，少排一行
    val rows = if (maxHeight < 420.dp) 2 else 3
    Column(Modifier.padding(horizontal = ModernTokens.PagePadding)) {
        if (withCategories) {
            Row(
                Modifier.height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(52, 64, 48, 72, 56).forEach { w ->
                    SkeletonBox(Modifier.size(width = w.dp, height = 32.dp), brush, RoundedCornerShape(999.dp))
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        repeat(rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repeat(columns) {
                    Column(Modifier.weight(1f)) {
                        SkeletonBox(Modifier.fillMaxWidth().aspectRatio(0.75f), brush, RoundedCornerShape(12.dp))
                        Spacer(Modifier.height(8.dp))
                        SkeletonBox(Modifier.fillMaxWidth(0.8f).height(12.dp), brush, RoundedCornerShape(4.dp))
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
    }
}

/** 列表底部的「正在加载更多」 */
@Composable
fun ModernLoadingMore() {
    val palette = modernPalette()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 14.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(color = palette.secondary, strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(8.dp))
        Text("正在加载更多", color = palette.secondary, fontSize = 13.sp)
    }
}
