package com.github.tvbox.osc.mobile.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.data.FavoriteItem
import com.github.tvbox.osc.mobile.data.HistoryItem
import com.github.tvbox.osc.mobile.data.LibraryViewModel
import com.github.tvbox.osc.mobile.data.VodItem

/**
 * 收藏页，读取 Room 的 vodCollect 表（RoomDataManger）。
 * 横屏、竖屏、平板都走影院版式（LibraryWide.kt），经典、现代两种界面共用。
 */
@Composable
fun FavoriteScreen(
    vm: LibraryViewModel,
    onBack: () -> Unit,
    onOpenItem: (VodItem) -> Unit,
    tmdbMatchAvailable: Boolean = false,
    onMatchTmdb: ((FavoriteItem) -> Unit)? = null,
) {
    CinemaFavoriteScreen(
        vm = vm,
        onBack = onBack,
        onOpenItem = onOpenItem,
        tmdbMatchAvailable = tmdbMatchAvailable,
        onMatchTmdb = onMatchTmdb,
    )
}

/**
 * 历史页，读取 Room 的 vodRecord 表（VodRecord.dataJson = VodInfo，带播放进度）。
 * 横屏、竖屏、平板都走影院版式（LibraryWide.kt），经典、现代两种界面共用。
 */
@Composable
fun HistoryScreen(
    vm: LibraryViewModel,
    onBack: () -> Unit,
    onOpenHistory: (HistoryItem) -> Unit,
    historyApi: String = RoomDataManger.currentHistoryApi(),
) {
    val state by vm.state.collectAsState()
    if (state.historyApi == historyApi) CinemaHistoryScreen(vm, onBack, onOpenHistory)
}

/** 相对时间：X天前 / X小时前 / X分钟前 / 刚刚 */
internal fun formatRelativeTime(timeMillis: Long): String {
    val diff = System.currentTimeMillis() - timeMillis
    val days = diff / (24 * 3600_000L)
    val hours = diff / 3600_000L
    val minutes = diff / 60_000L
    return when {
        days > 0 -> "${days}天前"
        hours > 0 -> "${hours}小时前"
        minutes > 0 -> "${minutes}分钟前"
        else -> "刚刚"
    }
}

/** 时长格式：秒 -> HH:MM:SS 或 MM:SS */
internal fun formatDuration(seconds: Long): String {
    if (seconds < 0) return "00:00"
    val hours = seconds / 3600
    val mins = (seconds % 3600) / 60
    val secs = seconds % 60
    return if (hours > 0) {
        "%02d:%02d:%02d".format(hours, mins, secs)
    } else {
        "%02d:%02d".format(mins, secs)
    }
}
