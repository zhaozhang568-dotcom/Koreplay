package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.mobile.data.history.SharedHistoryStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.asFlow
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.cache.VodCollect
import com.github.tvbox.osc.data.AppDataManager
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 收藏条目，对应 VodCollect 表 */
data class FavoriteItem(
    val rowId: Int,
    val vodId: String,
    val sourceKey: String,
    val name: String,
    val pic: String,
    val updateTime: Long,
    val sourceName: String?,
    /** 用户通过「换海报」设置的封面，优先于 [pic]（[pic] 此时已是生效中的地址） */
    val hasCustomPoster: Boolean = false,
    /** 是否已关联本地 TMDB 匹配记录 */
    val hasTmdbMatch: Boolean = false,
) {
    val vodItem: VodItem
        get() = VodItem(
            id = vodId,
            name = name,
            pic = pic,
            note = "",
            year = 0,
            type = "",
            area = "",
            sourceKey = sourceKey,
            tag = "",
        )
}

/** 历史条目：VodInfo 全量在手（删除/续播定位都要用），time 取 VodRecord.updateTime */
data class HistoryItem(
    val historyApi: String,
    val vodInfo: VodInfo,
    val updateTime: Long,
    val sourceName: String?,
    /** 用户通过「换海报」设置的本地文件 / 图片链接；null 时用 vodInfo.pic */
    val posterOverride: String? = null,
) {
    val coverPic: String
        get() = posterOverride?.takeIf { it.isNotBlank() } ?: vodInfo.pic.orEmpty()
    val hasCustomPoster: Boolean
        get() = !posterOverride.isNullOrBlank()
    val hasProgress: Boolean
        get() = vodInfo.playPosition > 0 && vodInfo.totalDuration > 0
    val progressRatio: Float
        get() = if (hasProgress) (vodInfo.playPosition.toFloat() / vodInfo.totalDuration).coerceIn(0f, 1f) else 0f
    val episodeName: String?
        get() = vodInfo.seriesMap?.get(vodInfo.playFlag)?.getOrNull(vodInfo.playIndex)?.name

    /**
     * 「看到的第几集」：供历史卡片展示。
     * seriesMap 不落库，优先用 saveHistory 快照的 watchedEpisodeName，其次现算 episodeName，
     * 再退回片源备注 note；全空时返回 null（卡片不显示这一行）。
     */
    val watchedText: String?
        get() = listOf(vodInfo.watchedEpisodeName, episodeName, vodInfo.note)
            .firstOrNull { !it.isNullOrBlank() }?.trim()
    val vodItem: VodItem
        get() = VodItem(
            id = vodInfo.id.orEmpty(),
            name = vodInfo.name.orEmpty(),
            pic = coverPic,
            note = vodInfo.note.orEmpty(),
            year = vodInfo.year,
            type = vodInfo.type.orEmpty(),
            area = vodInfo.area.orEmpty(),
            sourceKey = vodInfo.sourceKey.orEmpty(),
            tag = "",
        )
}

data class LibraryUiState(
    val favorites: List<FavoriteItem> = emptyList(),
    val history: List<HistoryItem> = emptyList(),
    val favoritesLoading: Boolean = true,
    val historyLoading: Boolean = true,
    val historyApi: String? = null,
    val totalWatchedMs: Long = 0L,
)

/** 收藏页/历史页的 Room 存储（RoomDataManger + 两个 DAO） */
class LibraryViewModel : ViewModel() {

    private val _state = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = _state.asStateFlow()

    private val gson = Gson()

    private var favoritesObserver: Job? = null
    private var historyObserver: Job? = null

    init {
        loadFavorites()
        loadHistory()
    }

    fun loadFavorites() {
        favoritesObserver?.cancel()
        favoritesObserver = viewModelScope.launch {
            AppDataManager.get().vodCollectDao.observeAll().asFlow().map { rows -> rows.map { it.toItem() } }
                .flowOn(Dispatchers.IO).collect { list -> _state.update { it.copy(favorites = list, favoritesLoading = false) } }
        }
    }

    fun loadHistory(apiUrl: String = RoomDataManger.currentHistoryApi()) {
        historyObserver?.cancel()
        if (_state.value.historyApi != apiUrl) {
            _state.update { it.copy(historyApi = apiUrl, history = emptyList(), historyLoading = true, totalWatchedMs = 0) }
        }
        historyObserver = viewModelScope.launch {
            launch {
                WatchTimeStore.initialize(App.getInstance())
                WatchTimeStore.totalWatchedMs(apiUrl).collect { total ->
                    _state.update { it.copy(totalWatchedMs = total) }
                }
            }
            runCatching { withContext(Dispatchers.IO) { RoomDataManger.migrateLegacyHistoryApi() } }
            AppDataManager.get().vodRecordDao.observeHistory(apiUrl).asFlow().map { records ->
                records.mapNotNull { record ->
                    val info = parseVodInfo(record.dataJson) ?: return@mapNotNull null
                    if (info.name.isNullOrBlank()) return@mapNotNull null
                    info.sourceKey = record.sourceKey
                    HistoryItem(
                        apiUrl, info, record.updateTime, ApiConfig.get().getSource(record.sourceKey)?.name,
                        PosterOverrideStore.get(info.sourceKey, info.id),
                    )
                }
            }.flowOn(Dispatchers.IO).collect { list ->
                _state.update { it.copy(history = list, historyLoading = false) }
            }
        }
    }

    fun deleteFavorite(item: FavoriteItem) {
        viewModelScope.launch(Dispatchers.IO) {
            RoomDataManger.deleteVodCollect(item.rowId)
        }
    }

    fun renameFavorite(item: FavoriteItem, newName: String, onResult: (Boolean) -> Unit = {}) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                RoomDataManger.updateVodCollectName(item.rowId, trimmed)
            }
            onResult(ok)
        }
    }

    /** 收藏条目成功匹配/改绑 TMDB 后，按需把「推送播放」占位名与空海报同步为 TMDB 信息。 */
    fun syncFavoriteFromTmdbMatch(
        sourceKey: String?,
        vodId: String,
        match: TmdbStore.SavedMatch,
        previousMatch: TmdbStore.SavedMatch? = null,
    ) {
        val key = sourceKey.orEmpty()
        if (vodId.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            val record = RoomDataManger.getVodCollect(key, vodId) ?: return@launch
            val newPoster = TmdbApi.getImageUrl(match.posterPath, "w500")
            val prevPoster = previousMatch?.let { TmdbApi.getImageUrl(it.posterPath, "w500") }
            val (mergedName, mergedPic) = mergeFavoriteTmdbMetadata(
                currentName = record.name,
                currentPic = record.pic,
                tmdbTitle = match.title,
                tmdbPosterUrl = newPoster,
                previousTmdbTitle = previousMatch?.title,
                previousTmdbPosterUrl = prevPoster,
            )
            if (mergedName != record.name.orEmpty().trim() || mergedPic != record.pic.orEmpty().trim()) {
                RoomDataManger.updateVodCollectMetadata(record.id, mergedName, mergedPic)
            }
            // 即使名/图未变（例如已有自定义名称），也刷新一次以同步 hasTmdbMatch 状态
            withContext(Dispatchers.Main) { loadFavorites() }
        }
    }

    fun clearFavorites() {
        viewModelScope.launch(Dispatchers.IO) {
            RoomDataManger.deleteVodCollectAll()
        }
    }

    fun deleteHistory(item: HistoryItem) {
        viewModelScope.launch(Dispatchers.IO) {
            AppDataManager.get().vodRecordDao.delete(item.historyApi, item.vodInfo.sourceKey, item.vodInfo.id)
            SharedHistoryStore.remove(item.historyApi, item.vodInfo.sourceKey.orEmpty(), item.vodInfo.id)
        }
    }

    fun clearHistory() {
        val apiUrl = _state.value.historyApi ?: return
        viewModelScope.launch(Dispatchers.IO) {
            AppDataManager.get().vodRecordDao.deleteAll(apiUrl)
            SharedHistoryStore.remove(apiUrl)
        }
    }

    private fun parseVodInfo(json: String?): VodInfo? = runCatching {
        json?.takeIf { it.isNotBlank() }?.let { gson.fromJson<VodInfo>(it, object : TypeToken<VodInfo>() {}.type) }
    }.getOrNull()

    private fun VodCollect.toItem(): FavoriteItem {
        val sourceKey = sourceKey.orEmpty()
        val vodId = vodId.orEmpty()
        val override = PosterOverrideStore.get(sourceKey, vodId)
        return FavoriteItem(
            rowId = id,
            vodId = vodId,
            sourceKey = sourceKey,
            name = name.orEmpty(),
            pic = override ?: pic.orEmpty(),
            updateTime = updateTime,
            sourceName = ApiConfig.get().getSource(sourceKey)?.name,
            hasCustomPoster = override != null,
            hasTmdbMatch = TmdbStore.getSavedMatch(sourceKey, vodId) != null,
        )
    }
}
