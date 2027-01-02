package com.github.tvbox.osc.mobile.ui.tmdb

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.Movie
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.data.Episode
import com.github.tvbox.osc.mobile.data.danmakuUrl
import com.github.tvbox.osc.mobile.data.LivePlaybackPolicy
import com.github.tvbox.osc.mobile.data.NextEpisodePreloadPolicy
import com.github.tvbox.osc.mobile.data.NextEpisodePreloader
import com.github.tvbox.osc.mobile.data.PlayRequest
import com.github.tvbox.osc.mobile.data.PlaySource
import com.github.tvbox.osc.mobile.data.PlayUrlExpiry
import com.github.tvbox.osc.mobile.data.PreloadEpisodeContext
import com.github.tvbox.osc.mobile.data.PreloadProgressSnapshot
import com.github.tvbox.osc.mobile.data.ResolvedEpisodePayload
import com.github.tvbox.osc.mobile.data.SeamlessQueueDriver
import com.github.tvbox.osc.mobile.data.awaitNext
import com.github.tvbox.osc.mobile.data.isGenericPushTitle
import com.github.tvbox.osc.mobile.data.playbackHistoryInfo
import com.github.tvbox.osc.mobile.data.recordEpisode
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.tmdb.DoubanDetailFallbackStore
import com.github.tvbox.osc.mobile.tmdb.DoubanFallbackSeed
import com.github.tvbox.osc.mobile.extension.MobileExtensions
import com.github.tvbox.osc.mobile.tmdb.TmdbAggregateCredits
import com.github.tvbox.osc.mobile.tmdb.TmdbCastMember
import com.github.tvbox.osc.mobile.tmdb.TmdbCredits
import com.github.tvbox.osc.mobile.tmdb.TmdbCrewMember
import com.github.tvbox.osc.mobile.tmdb.TmdbExternalIds
import com.github.tvbox.osc.mobile.tmdb.TmdbGenre
import com.github.tvbox.osc.mobile.tmdb.TmdbImage
import com.github.tvbox.osc.mobile.tmdb.TmdbImages
import com.github.tvbox.osc.mobile.tmdb.TmdbItem
import com.github.tvbox.osc.mobile.tmdb.TmdbKeywords
import com.github.tvbox.osc.mobile.tmdb.TmdbMovieDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbSeasonDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbTvDetail
import com.github.tvbox.osc.mobile.tmdb.TmdbListResponse
import com.github.tvbox.osc.viewmodel.SourceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.lifecycle.LiveData
import kotlinx.coroutines.CoroutineStart
import com.github.tvbox.osc.mobile.tmdb.TmdbArtwork
import com.github.tvbox.osc.mobile.tmdb.TmdbArtworkColors
import coil3.Image
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject

/** TMDB 详情页关联的站源影片（用于播放/选集） */
data class TmdbVodRef(
    val sourceKey: String?,
    val vodId: String,
    val vodName: String?,
    val pic: String?,
)

data class TmdbDetailUiState(
    val loading: Boolean = true,
    val error: String = "",
    val movie: TmdbMovieDetail? = null,
    val tv: TmdbTvDetail? = null,
    val credits: TmdbCredits? = null,
    val images: TmdbImages? = null,
    val externalIds: TmdbExternalIds? = null,
    val keywords: TmdbKeywords? = null,
    val recommendations: TmdbListResponse? = null,
    val similar: TmdbListResponse? = null,
    // 精选季（样式二分集）
    val featuredSeason: TmdbSeasonDetail? = null,
    val featuredSeasonLoading: Boolean = false,
    val featuredSeasonNumber: Int? = null,
    // 当前展示的图片（进入页面随机一次；内联模式取首图并轮播）
    val backdropPath: String? = null,
    /** 横屏英雄图：评分最高的无字剧照 */
    val landscapeBackdropPath: String? = null,
    val posterPath: String? = null,
    val logoPath: String? = null,
) {
    val displayLogoPath: String? get() = TmdbStore.lockedLogo(movie?.id ?: tv?.id, movie != null) ?: logoPath
    val title: String get() = movie?.title ?: tv?.name ?: "未知"
    val tagline: String? get() = movie?.tagline ?: tv?.tagline
    val overview: String? get() = movie?.overview ?: tv?.overview
    val vote: Double? get() = movie?.voteAverage ?: tv?.voteAverage
    val date: String? get() = movie?.releaseDate ?: tv?.firstAirDate
    val runtimeText: String? get() = when {
        movie?.runtime != null -> "${movie!!.runtime} min"
        !tv?.episodeRunTime.isNullOrEmpty() -> "${tv!!.episodeRunTime.first()} min"
        else -> null
    }
}

/** 内联播放的 VOD 详情 */
data class InlineVodState(
    val loading: Boolean = false,
    val loadFailed: Boolean = false,
    val info: Movie.Video? = null,
    val resolvedSourceKey: String? = null,
    val sources: List<PlaySource> = emptyList(),
    val sourceIndex: Int = 0,
    val episodeIndex: Int = 0,
    val playingSourceIndex: Int = -1,
    val playingEpisodeIndex: Int = -1,
    /** 当前集的多画质列表（DetailViewModel.play 同款 url 成对数组解析） */
    val qualities: List<com.github.tvbox.osc.mobile.data.QualityItem> = emptyList(),
    val qualityIndex: Int = 0,
)

class TmdbDetailViewModel : ViewModel() {

    var isMovie: Boolean = true
        private set
    private var tmdbId: Int = 0
    var vodRef: TmdbVodRef? = null
        private set

    private val _state = MutableStateFlow(TmdbDetailUiState())
    val state: StateFlow<TmdbDetailUiState> = _state.asStateFlow()

    private val _inline = MutableStateFlow(InlineVodState())
    val inline: StateFlow<InlineVodState> = _inline.asStateFlow()
    private data class InlineVodOwner(
        val historyApi: String,
        val tmdbId: Int,
        val isMovie: Boolean,
        val sourceKey: String?,
        val vodId: String,
    )
    private var inlineOwner: InlineVodOwner? = null
    private var inlineGeneration = 0L
    private var inlineDetailJob: Job? = null
    private val preloader = NextEpisodePreloader(viewModelScope)
    private fun appContextOrNull(): Context? =
        runCatching { com.github.tvbox.osc.base.App.getInstance().applicationContext }.getOrNull()

    // 海报取色（页面底色渐变），url -> 色板
    private val _tints = MutableStateFlow<Map<String, List<Color>>>(emptyMap())
    val tints: StateFlow<Map<String, List<Color>>> = _tints.asStateFlow()

    private val _bottomColors = MutableStateFlow<Map<String, Color>>(emptyMap())
    val bottomColors: StateFlow<Map<String, Color>> = _bottomColors.asStateFlow()

    private val artworkJobs = HashMap<String, Job>()
    private val random = Random.Default

    private var landscapePaths: List<String> = emptyList()
    private var portraitPaths: List<String> = emptyList()
    var hasRefreshableArtwork: Boolean = false
        private set

    /**
     * 横屏英雄图用的「无字」剧照：TMDB 里 iso_639_1 为空的 backdrop 不带片名字样，
     * 叠上我们自己的字标不会和图里的标题撞在一起；按评分排序，没有无字图再退回全部 backdrop。
     */
    var cleanBackdrops: List<String> = emptyList()
        private set

    fun start(tmdbId: Int, isMovie: Boolean, vodRef: TmdbVodRef?) {
        val metadataChanged = this.tmdbId != tmdbId || this.isMovie != isMovie
        val owner = vodRef?.let { InlineVodOwner(RoomDataManger.currentHistoryApi(), tmdbId, isMovie, it.sourceKey, it.vodId) }
        if (!metadataChanged && this.vodRef == vodRef && inlineOwner == owner) return
        this.tmdbId = tmdbId
        this.isMovie = isMovie
        this.vodRef = vodRef
        if (metadataChanged || inlineOwner != owner) {
            // Invalidate before cancelling: an old response or cancellation must
            // never update the newly bound source's loading state or episodes.
            inlineGeneration++
            inlineDetailJob?.cancel()
            inlineDetailJob = null
            inlineOwner = owner
            preloader.resetAll(appContextOrNull())
            _inline.value = InlineVodState()
            lastInlineRequest = null
        }
        if (metadataChanged) load()
        // 内联拉源必须挂在 start 的生命周期上：vodRef 就位后再调，
        // 原先由页面层 LaunchedEffect 触发，先于 start 跑、读到 null 静默空回
        if (vodRef != null && TmdbStore.inlinePlaybackActive) loadInlineVod()
    }

    fun load() {
        val id = tmdbId
        if (id == 0) return
        if (id < 0) {
            loadFromDoubanFallback(id)
            return
        }
        _state.update { TmdbDetailUiState(loading = true) }
        viewModelScope.launch {
            try {
                // 核心三请求（详情/演职员/图片）先到就出内容，骨架立刻结束；
                // 扩展数据（视频/外部ID/关键词/推荐/相似）异步补齐，区块按需浮现
                coroutineScope {
                    awaitAll(
                        async { if (isMovie) _state.update { it.copy(movie = TmdbApi.getMovieDetail(id)) } else _state.update { it.copy(tv = TmdbApi.getTvDetail(id)) } },
                        async { _state.update { it.copy(credits = if (isMovie) TmdbApi.getMovieCredits(id) else TmdbApi.getTvCredits(id)) } },
                        async { _state.update { it.copy(images = if (isMovie) TmdbApi.getMovieImages(id, allLanguages = true) else TmdbApi.getTvImages(id, allLanguages = true)) } },
                    )
                }
                initializeImages()
                if (!isMovie) loadFeaturedSeasonIfNeeded()
                _state.update { it.copy(loading = false) }
                loadExtended(id)
            } catch (e: Exception) {
                _state.update { it.copy(error = e.message ?: e.toString(), loading = false) }
            }
        }
    }

    /** 豆瓣未匹配到 TMDB 时，通过已安装扩展的资料填充原生详情。 */
    private fun loadFromDoubanFallback(syntheticId: Int) {
        val seed = DoubanDetailFallbackStore.get(syntheticId)
        if (seed == null) {
            _state.update { TmdbDetailUiState(loading = false, error = "未找到条目资料") }
            return
        }
        // 先用已知的豆瓣海报/片名/评分立即首屏渲染，避免闪烁
        applyDoubanState(
            syntheticId = syntheticId,
            seed = seed,
            title = seed.title,
            overview = seed.intro,
            poster = seed.poster,
            date = seed.year,
            vote = seed.rating,
            voteCount = null,
            runtime = null,
            episodesCount = null,
            genres = seed.genres,
            tagline = seed.episodesInfo.takeIf { it.isNotBlank() },
            directors = emptyList(),
            actors = emptyList(),
        )
        viewModelScope.launch {
            val source = MobileExtensions.registry.doubanDataSource ?: return@launch
            val subj = runCatching {
                withContext(Dispatchers.IO) {
                    source.subject(seed.doubanId, seed.type)
                }
            }.getOrNull() ?: return@launch

            fun jsonList(arr: JSONArray?): List<String> = if (arr == null) emptyList() else buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotEmpty()) add(v)
                }
            }
            val ratingObj = subj.optJSONObject("rating")
            val ratingVal = ratingObj?.optDouble("value", 0.0)?.takeIf { !it.isNaN() && it > 0.0 } ?: seed.rating
            val ratingCount = ratingObj?.optInt("count", 0)?.takeIf { it > 0 }
            val durations = jsonList(subj.optJSONArray("durations"))
            val runtimeMin = durations.firstOrNull()?.let { Regex("\\d+").find(it)?.value?.toIntOrNull() }
            val epCount = subj.optInt("episodesCount", 0).takeIf { it > 0 }
            val epInfo = subj.optString("episodesInfo").trim().ifEmpty { seed.episodesInfo }
            val relDate = subj.optString("releaseDate").trim().ifEmpty { subj.optString("year").trim() }.ifEmpty { seed.year }
            val poster = subj.optString("poster").trim().ifEmpty { seed.poster }
            val intro = subj.optString("intro").trim().ifEmpty { seed.intro }
            val genres = jsonList(subj.optJSONArray("genres")).ifEmpty { seed.genres }
            val directors = jsonList(subj.optJSONArray("directors"))
            val actors = jsonList(subj.optJSONArray("actors"))

            applyDoubanState(
                syntheticId = syntheticId,
                seed = seed,
                title = subj.optString("title").trim().ifEmpty { seed.title },
                overview = intro,
                poster = poster,
                date = relDate,
                vote = ratingVal,
                voteCount = ratingCount,
                runtime = runtimeMin,
                episodesCount = epCount,
                genres = genres,
                tagline = epInfo.takeIf { it.isNotBlank() },
                directors = directors,
                actors = actors,
            )
        }
    }

    private fun applyDoubanState(
        syntheticId: Int,
        seed: DoubanFallbackSeed,
        title: String,
        overview: String,
        poster: String,
        date: String,
        vote: Double?,
        voteCount: Int?,
        runtime: Int?,
        episodesCount: Int?,
        genres: List<String>,
        tagline: String?,
        directors: List<String>,
        actors: List<String>,
    ) {
        val tmdbGenres = genres.mapIndexed { idx, name -> TmdbGenre(id = idx + 1, name = name) }
        val posterImg = poster.takeIf { it.isNotBlank() }?.let {
            TmdbImage(filePath = it, aspectRatio = 0.67, height = null, width = null, voteAverage = vote, voteCount = voteCount, iso3166_1 = null, iso639_1 = "zh")
        }
        val images = TmdbImages(
            backdrops = listOfNotNull(posterImg),
            posters = listOfNotNull(posterImg),
            logos = emptyList(),
        )
        val credits = TmdbCredits(
            cast = actors.mapIndexed { idx, name ->
                TmdbCastMember(id = 0, name = name, character = null, profilePath = null, order = idx)
            },
            crew = directors.map { name ->
                TmdbCrewMember(id = 0, name = name, job = "导演", department = "Directing", profilePath = null)
            },
        )
        val movieDetail = if (isMovie) {
            TmdbMovieDetail(
                id = syntheticId,
                title = title,
                overview = overview.ifBlank { null },
                posterPath = poster.ifBlank { null },
                backdropPath = poster.ifBlank { null },
                releaseDate = date.ifBlank { null },
                voteAverage = vote,
                voteCount = voteCount,
                runtime = runtime,
                genres = tmdbGenres,
                productionCompanies = emptyList(),
                tagline = tagline,
                homepage = null,
            )
        } else null
        val tvDetail = if (!isMovie) {
            TmdbTvDetail(
                id = syntheticId,
                name = title,
                overview = overview.ifBlank { null },
                posterPath = poster.ifBlank { null },
                backdropPath = poster.ifBlank { null },
                firstAirDate = date.ifBlank { null },
                voteAverage = vote,
                voteCount = voteCount,
                episodeRunTime = listOfNotNull(runtime),
                genres = tmdbGenres,
                productionCompanies = emptyList(),
                tagline = tagline,
                homepage = null,
                numberOfSeasons = if (episodesCount != null) 1 else null,
                numberOfEpisodes = episodesCount,
                seasons = emptyList(),
            )
        } else null

        landscapePaths = listOfNotNull(poster.takeIf { it.isNotBlank() })
        cleanBackdrops = landscapePaths
        portraitPaths = landscapePaths
        hasRefreshableArtwork = false

        _state.update {
            TmdbDetailUiState(
                loading = false,
                movie = movieDetail,
                tv = tvDetail,
                credits = credits,
                images = images,
                backdropPath = poster.ifBlank { null },
                landscapeBackdropPath = poster.ifBlank { null },
                posterPath = poster.ifBlank { null },
                logoPath = null,
            )
        }
    }

    /** 扩展信息：不阻塞首屏，各自到位后单独并入 state */
    private fun loadExtended(id: Int) {
        viewModelScope.launch {
            runCatching { _state.update { it.copy(externalIds = if (isMovie) TmdbApi.getMovieExternalIds(id) else TmdbApi.getTvExternalIds(id)) } }
        }
        viewModelScope.launch {
            runCatching { _state.update { it.copy(keywords = if (isMovie) TmdbApi.getMovieKeywords(id) else TmdbApi.getTvKeywords(id)) } }
        }
        viewModelScope.launch {
            runCatching {
                _state.update {
                    it.copy(
                        recommendations = if (isMovie) TmdbApi.getMovieRecommendations(id) else TmdbApi.getTvRecommendations(id),
                        similar = if (isMovie) TmdbApi.getMovieSimilar(id) else TmdbApi.getTvSimilar(id),
                    )
                }
            }
        }
    }

    // ---------- 图片选择 / 轮播 ----------

    private fun localizedPaths(images: List<com.github.tvbox.osc.mobile.tmdb.TmdbImage>, leading: String?, max: Int = 30): List<String> {
        val result = LinkedHashSet<String>()
        if (!leading.isNullOrEmpty()) result.add(leading)
        val preferred = images.filter { it.iso639_1?.trim()?.lowercase() == "zh" }
        val fallback = images.filter { it.iso639_1?.trim()?.lowercase() != "zh" }
        (preferred + fallback).forEach { img ->
            if (!img.filePath.isNullOrEmpty()) result.add(img.filePath)
            if (result.size >= max) return@forEach
        }
        return result.toList()
    }

    private fun initializeImages() {
        val s = _state.value
        landscapePaths = localizedPaths(s.images?.backdrops.orEmpty(), if (isMovie) s.movie?.backdropPath else s.tv?.backdropPath)
        cleanBackdrops = s.images?.backdrops.orEmpty()
            .filter { it.iso639_1.isNullOrBlank() && !it.filePath.isNullOrEmpty() }
            .sortedByDescending { (it.voteAverage ?: 0.0) * 100 + (it.width ?: 0) / 1000.0 }
            .mapNotNull { it.filePath }
            .distinct()
            .ifEmpty { landscapePaths }
        portraitPaths = localizedPaths(s.images?.posters.orEmpty(), if (isMovie) s.movie?.posterPath else s.tv?.posterPath)
        hasRefreshableArtwork = landscapePaths.size > 1 || portraitPaths.size > 1
        val inlineMode = TmdbStore.inlinePlaybackActive
        _state.update {
            it.copy(
                backdropPath = if (inlineMode) landscapePaths.firstOrNull() else landscapePaths.randomOrNull(random),
                landscapeBackdropPath = cleanBackdrops.firstOrNull(),
                posterPath = if (inlineMode) portraitPaths.firstOrNull() else portraitPaths.randomOrNull(random),
                logoPath = pickLogoPath(),
            )
        }
    }

    private fun pickLogoPath(): String? {
        val logos = _state.value.images?.logos.orEmpty()
        val zh = mutableListOf<String>()
        val other = mutableListOf<String>()
        logos.forEach { img ->
            val p = img.filePath ?: return@forEach
            if (p.isEmpty()) return@forEach
            if (img.iso639_1?.trim()?.lowercase() == "zh") zh.add(p) else other.add(p)
        }
        return when {
            zh.isNotEmpty() -> zh.random(random)
            other.isNotEmpty() -> other.random(random)
            else -> null
        }
    }

    /** 手动切换海报/背景（返回 toast 文案：已切换海报/已切换背景图） */
    fun refreshArtwork(portraitScreen: Boolean, preferPoster: Boolean): String? {
        var changed = false
        if (portraitPaths.size > 1) {
            val next = (portraitPaths.indexOf(_state.value.posterPath) + 1).mod(portraitPaths.size)
            _state.update { it.copy(posterPath = portraitPaths[next]) }
            changed = true
        }
        if (!portraitScreen && cleanBackdrops.size > 1) {
            // 横屏只在无字剧照里轮换
            val next = (cleanBackdrops.indexOf(_state.value.landscapeBackdropPath) + 1).mod(cleanBackdrops.size)
            _state.update { it.copy(landscapeBackdropPath = cleanBackdrops[next]) }
            changed = true
        } else if (landscapePaths.size > 1) {
            val next = (landscapePaths.indexOf(_state.value.backdropPath) + 1).mod(landscapePaths.size)
            _state.update { it.copy(backdropPath = landscapePaths[next]) }
            changed = true
        }
        if (!changed) return null
        return if (preferPoster) "已切换海报" else "已切换背景图"
    }

    // ---------- 精选季 ----------

    private var featuredSeasonRequest: Pair<Int, Int>? = null
    private var featuredSeasonJob: Job? = null

    private fun pickFeaturedSeasonNumber(): Int? {
        val tv = _state.value.tv ?: return null
        val valid = tv.seasons.filter { it.seasonNumber > 0 }.sortedByDescending { it.seasonNumber }
        if (valid.isEmpty()) return null
        TmdbStore.selectedSeasonFor(tv.id)?.let { preferred ->
            if (valid.any { it.seasonNumber == preferred }) return preferred
        }
        return valid.firstOrNull { (it.episodeCount ?: 0) > 0 }?.seasonNumber ?: valid.first().seasonNumber
    }

    private fun loadFeaturedSeasonIfNeeded() {
        if (!isMovie) pickFeaturedSeasonNumber()?.let(::requestFeaturedSeason)
    }

    fun selectSeason(seasonNumber: Int) {
        if (isMovie) return
        TmdbStore.saveSelectedSeason(tmdbId, seasonNumber)
        requestFeaturedSeason(seasonNumber)
    }

    private fun requestFeaturedSeason(number: Int) {
        val id = tmdbId
        val target = id to number
        if (target == featuredSeasonRequest && (featuredSeasonJob?.isActive == true || _state.value.featuredSeason?.seasonNumber == number)) return
        featuredSeasonJob?.cancel()
        featuredSeasonRequest = target
        _state.update { it.copy(featuredSeasonLoading = true, featuredSeason = null, featuredSeasonNumber = number) }
        featuredSeasonJob = viewModelScope.launch {
            try {
                val detail = TmdbApi.getTvSeasonDetail(id, number)
                if (tmdbId == id && !isMovie && featuredSeasonRequest == target) {
                    _state.update { it.copy(featuredSeason = detail, featuredSeasonLoading = false) }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (tmdbId == id && !isMovie && featuredSeasonRequest == target) _state.update { it.copy(featuredSeasonLoading = false) }
            }
        }
    }

    // ---------- 取色（页面底色） ----------

    fun artworkTint(url: String, context: Context) {
        requestArtworkColors(url) { TmdbArtwork.colorSample(context, url) }
    }

    fun artworkBottomColor(url: String, fraction: Float, context: Context) {
        requestArtworkColors(url) { TmdbArtwork.colorSample(context, url) }
    }

    /** The successful hero decode wins over a slower neighbouring-image prefetch. */
    fun artworkLoaded(url: String, image: Image) {
        requestArtworkColors(url, replacePending = true) { TmdbArtwork.colorSample(url, image) }
    }

    /** The page owns cancellation, so fast swipes stop obsolete neighbouring downloads. */
    suspend fun prefetchArtworkColors(urls: List<String>, context: Context) {
        for (url in urls) {
            if (_bottomColors.value.containsKey("$url|1.0")) continue
            try {
                TmdbArtwork.colorSample(context, url)?.let { publishArtworkColors(url, it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Prefetch is optional; the displayed image supplies its own sample.
            }
        }
    }

    private fun publishArtworkColors(url: String, colors: TmdbArtworkColors) {
        _bottomColors.update { old -> old + colors.seams.mapKeys { (fraction, _) -> "$url|$fraction" } }
        if (colors.palette.isNotEmpty()) _tints.update { it + (url to colors.palette) }
    }

    private fun requestArtworkColors(url: String, replacePending: Boolean = false, sample: suspend () -> TmdbArtworkColors?) {
        if (url.isBlank() || _bottomColors.value.containsKey("$url|1.0")) return
        TmdbArtwork.cachedColors(url)?.let { publishArtworkColors(url, it); return }
        if (!replacePending && artworkJobs[url]?.isActive == true) return
        if (replacePending) artworkJobs.remove(url)?.cancel()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                sample()?.let { publishArtworkColors(url, it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed fetch is retryable the next time this image is displayed.
            } finally {
                if (artworkJobs[url] === coroutineContext[Job]) artworkJobs.remove(url)
            }
        }
        artworkJobs[url] = job
        job.start()
    }

    // ---------- 内联播放：后台拉取 VOD 详情 ----------

    fun loadInlineVod() {
        val ref = vodRef ?: return
        val owner = inlineOwner ?: return
        if (owner != InlineVodOwner(owner.historyApi, tmdbId, isMovie, ref.sourceKey, ref.vodId)) return
        if (_inline.value.loading || _inline.value.sources.isNotEmpty()) return
        val generation = ++inlineGeneration
        inlineDetailJob?.cancel()
        android.util.Log.i("TmdbInline", "loadInlineVod start source=${ref.sourceKey} id=${ref.vodId}")
        _inline.update { it.copy(loading = true, loadFailed = false) }
        inlineDetailJob = viewModelScope.launch {
            try {
                val source = SourceViewModel()
                val xml = source.detailResult.request {
                    withContext(Dispatchers.IO) { source.getDetail(ref.sourceKey, ref.vodId) }
                }
                if (!isCurrentInlineRequest(owner, generation)) return@launch
                val video = xml?.movie?.videoList?.firstOrNull()
                if (video == null) {
                    android.util.Log.i(
                        "TmdbInline",
                        "inline detail empty source=${ref.sourceKey} id=${ref.vodId} xmlNull=${xml == null}",
                    )
                    _inline.update { it.copy(loading = false, loadFailed = true) }
                    return@launch
                }
                val resolvedKey = video.sourceKey?.takeIf { it.isNotBlank() }
                    ?: xml.sourceKey?.takeIf { it.isNotBlank() }
                    ?: ref.sourceKey
                val visualMeta = parseEpisodeVisualMetadata(video.episodeMetaJson)
                val playSources = video.urlBean?.infoList.orEmpty()
                    .mapIndexed { sourceIndex, urlInfo ->
                        PlaySource(
                            flag = urlInfo.flag.orEmpty(),
                            linkedDetailId = urlInfo.linkedDetailId.orEmpty(),
                            episodes = urlInfo.beanList.orEmpty().mapIndexed { episodeIndex, bean ->
                                val meta = visualMeta.getOrNull(sourceIndex)?.getOrNull(episodeIndex)
                                Episode(
                                    name = bean.name.orEmpty(),
                                    url = bean.url.orEmpty(),
                                    subtitle = bean.subtitle.orEmpty().ifBlank { meta?.subtitle.orEmpty() },
                                    desc = bean.desc.orEmpty().ifBlank { meta?.desc.orEmpty() },
                                    pic = bean.pic.orEmpty().ifBlank { meta?.pic.orEmpty() },
                                    cover = bean.cover.orEmpty().ifBlank { meta?.cover.orEmpty() },
                                )
                            },
                        )
                    }
                    .filter { it.episodes.isNotEmpty() }
                _inline.update {
                    InlineVodState(
                        loading = false,
                        info = video,
                        resolvedSourceKey = resolvedKey,
                        loadFailed = playSources.isEmpty(),
                        sources = playSources,
                        sourceIndex = 0,
                        episodeIndex = 0,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (e: Exception) {
                if (!isCurrentInlineRequest(owner, generation)) return@launch
                android.util.Log.w("TmdbInline", "inline detail failed source=${ref.sourceKey} id=${ref.vodId}", e)
                _inline.update { it.copy(loading = false, loadFailed = true) }
            } finally {
                if (isCurrentInlineRequest(owner, generation)) inlineDetailJob = null
            }
        }
    }

    private fun isCurrentInlineRequest(owner: InlineVodOwner, generation: Long): Boolean =
        owner == inlineOwner && generation == inlineGeneration

    /** Whether inline state still belongs to the route that is reading or resolving it. */
    fun isInlineBoundTo(tmdbId: Int, isMovie: Boolean, ref: TmdbVodRef?): Boolean {
        val requested = ref ?: return false
        val current = vodRef ?: return false
        return this.tmdbId == tmdbId && this.isMovie == isMovie &&
            current.sourceKey == requested.sourceKey && current.vodId == requested.vodId &&
            inlineOwner == InlineVodOwner(RoomDataManger.currentHistoryApi(), tmdbId, isMovie, requested.sourceKey, requested.vodId)
    }

    fun selectInlineEpisode(index: Int) {
        _inline.update { it.copy(episodeIndex = index) }
    }

    fun selectInlineSource(index: Int) {
        preloader.cancelPending(appContextOrNull(), evictReady = true)
        _inline.update { it.copy(sourceIndex = index, episodeIndex = 0, qualities = emptyList(), qualityIndex = 0) }
    }

    /** 切画质：只换地址重新起播，进度由 PlayerSession 保留 */
    fun selectInlineQuality(index: Int) {
        preloader.cancelPending(appContextOrNull(), evictReady = true)
        _inline.update { it.copy(qualityIndex = index) }
    }

    /** 记录当前实际在播的线路与集下标，供后台下一集预加载协调器定位目标。 */
    fun markInlinePlaying(sourceIndex: Int, episodeIndex: Int) {
        _inline.update { it.copy(playingSourceIndex = sourceIndex, playingEpisodeIndex = episodeIndex) }
    }

    fun attachSeamlessDriver(driver: SeamlessQueueDriver?) {
        preloader.attachSeamlessDriver(driver)
    }

    fun preloadStatusText(): String = preloader.liveStatus

    internal fun inlineDownloadState(): com.github.tvbox.osc.mobile.data.DetailUiState? {
        val ref = vodRef ?: return null
        val owner = inlineOwner ?: return null
        val current = _inline.value
        val video = current.info ?: return null
        val key = inlinePlaySourceKey() ?: return null
        return com.github.tvbox.osc.mobile.data.DetailUiState(
            info = com.github.tvbox.osc.mobile.data.DetailInfo(
                id = video.id.orEmpty().ifBlank { ref.vodId }, tid = video.tid.toString(),
                name = video.name.orEmpty().ifBlank { ref.vodName ?: _state.value.title },
                pic = video.pic.orEmpty().ifBlank { ref.pic.orEmpty() },
                year = video.year, area = video.area.orEmpty(), type = video.type.orEmpty(),
                remarks = video.note.orEmpty(), actor = video.actor.orEmpty(),
                director = video.director.orEmpty(), content = video.des.orEmpty(),
                sourceKey = key, sourceName = "", historyApi = owner.historyApi,
            ),
            sources = current.sources, sourceIndex = current.sourceIndex, episodeIndex = current.episodeIndex,
            playingSourceIndex = current.playingSourceIndex, playingEpisodeIndex = current.playingEpisodeIndex,
            qualities = current.qualities, qualityIndex = current.qualityIndex, inlinePlay = lastInlineRequest,
        )
    }

    private fun inlinePlaySourceKey(): String? =
        _inline.value.resolvedSourceKey?.takeIf { it.isNotBlank() }
            ?: vodRef?.sourceKey?.takeIf { it.isNotBlank() }

    fun onPreloadProgress(context: Context, snapshot: PreloadProgressSnapshot) {
        val sourceKey = inlinePlaySourceKey() ?: return
        val current = _inline.value
        val playingSourceIdx = current.playingSourceIndex
        val playingEpIdx = current.playingEpisodeIndex
        val playingSource = current.sources.getOrNull(playingSourceIdx) ?: return
        val preferredName = if (current.sourceIndex == playingSourceIdx) {
            current.qualities.getOrNull(current.qualityIndex)?.name
        } else null
        val preferredIdx = if (current.sourceIndex == playingSourceIdx) current.qualityIndex else 0
        preloader.onProgressTick(
            context = context,
            epCtx = PreloadEpisodeContext(
                sourceKey = sourceKey,
                flag = playingSource.flag,
                sourceIndex = playingSourceIdx,
                playingEpisodeIndex = playingEpIdx,
                episodes = playingSource.episodes,
                reversed = false,
                preferredQualityName = preferredName,
                preferredQualityIndex = preferredIdx,
            ),
            snapshot = snapshot,
        ) { target ->
            val src = _inline.value.sources.getOrNull(target.sourceIndex) ?: return@onProgressTick null
            val ep = src.episodes.getOrNull(target.episodeIndex) ?: return@onProgressTick null
            if (src.flag != target.flag || ep.url != target.episodeUrl) return@onProgressTick null
            resolvePlayPayload(
                sourceKey = sourceKey,
                sourceIndex = target.sourceIndex,
                flag = src.flag,
                episodeIndex = target.episodeIndex,
                episode = ep,
                preferredQualityName = target.preferredQualityName,
                preferredQualityIndex = target.preferredQualityIndex,
                allowInteractiveChallenge = false,
            )
        }
    }

    /** 消费 L1/L2 预加载或合并在途解析，未命中再走实时解析（供 TMDB 内联播放选集/连播调用）。 */
    suspend fun consumeOrResolveInlinePlay(
        context: Context,
        sourceIndex: Int,
        episodeIndex: Int,
        bypassPreload: Boolean = false,
    ): ResolvedEpisodePayload? {
        val sourceKey = inlinePlaySourceKey() ?: return null
        val current = _inline.value
        val source = current.sources.getOrNull(sourceIndex) ?: return null
        val episode = source.episodes.getOrNull(episodeIndex) ?: return null
        val preferredName = if (sourceIndex == current.playingSourceIndex) {
            current.qualities.getOrNull(current.qualityIndex)?.name
        } else null
        val preferredIdx = if (sourceIndex == current.playingSourceIndex) current.qualityIndex else 0
        val target = NextEpisodePreloader.TargetKey(
            sourceKey = sourceKey,
            flag = source.flag,
            sourceIndex = sourceIndex,
            episodeIndex = episodeIndex,
            episodeUrl = episode.url,
            preferredQualityName = preferredName,
            preferredQualityIndex = preferredIdx,
        )
        if (!bypassPreload) {
            val preloaded = preloader.consumeOrAwait(context, target)
            if (preloaded != null) {
                preloader.onEpisodeActivated(context, preloaded.request.preloadCacheKey)
                return preloaded
            }
        }
        preloader.cancelPending(context, evictReady = true)
        val payload = resolvePlayPayload(
            sourceKey = sourceKey,
            sourceIndex = sourceIndex,
            flag = source.flag,
            episodeIndex = episodeIndex,
            episode = episode,
            preferredQualityName = preferredName,
            preferredQualityIndex = preferredIdx,
            allowInteractiveChallenge = true,
        ) ?: return null
        preloader.onEpisodeActivated(context, null)
        return payload
    }

    /** L3 无缝衔播已由 Media3 原地切入下一集：同步 TMDB 内联状态、播放历史并滚动释放旧缓存。 */
    fun adoptSeamlessTransition(context: Context, token: String): Pair<Int, Int>? {
        val payload = preloader.consumeSeamlessTransition(context, token) ?: return null
        _inline.update {
            it.copy(
                sourceIndex = payload.sourceIndex,
                episodeIndex = payload.episodeIndex,
                playingSourceIndex = payload.sourceIndex,
                playingEpisodeIndex = payload.episodeIndex,
                qualities = payload.qualities,
                qualityIndex = if (payload.qualities.isEmpty()) 0 else payload.qualityIndex,
            )
        }
        lastInlineRequest = payload.request
        return payload.sourceIndex to payload.episodeIndex
    }

    fun recordInlinePreloadFailure(context: Context, failed: PlayRequest) {
        val sourceKey = inlinePlaySourceKey() ?: return
        val current = _inline.value
        val srcIdx = current.playingSourceIndex.takeIf { it >= 0 } ?: current.sourceIndex
        val flag = current.sources.getOrNull(srcIdx)?.flag ?: return
        preloader.recordPreloadFailure(context, sourceKey, flag, failed.preloadCacheKey)
    }

    fun onEpisodePlaybackReady() {
        val sourceKey = inlinePlaySourceKey() ?: return
        val current = _inline.value
        val srcIdx = current.playingSourceIndex.takeIf { it >= 0 } ?: current.sourceIndex
        val flag = current.sources.getOrNull(srcIdx)?.flag ?: return
        preloader.markRouteHealthy(sourceKey, flag)
    }

    fun clearPreloadState() {
        preloader.resetAll(appContextOrNull())
    }

    override fun onCleared() {
        preloader.resetAll(appContextOrNull())
        super.onCleared()
    }

    private fun inlineShowTitle(): String {
        val meta = _state.value
        return meta.tv?.name
            ?: meta.movie?.title
            ?: vodRef?.vodName.orEmpty().ifBlank { _inline.value.info?.name.orEmpty() }
    }

    /** 解析完一集后记录画质列表（换集/换线路时由调用方重新解析覆盖或清空） */
    fun setInlineQualities(qualities: List<com.github.tvbox.osc.mobile.data.QualityItem>) {
        _inline.update { it.copy(qualities = qualities, qualityIndex = 0) }
    }

    /** 最近一次内联解析成功并起播的完整请求（切画质时复用其标题/弹幕/字幕/请求头） */
    var lastInlineRequest: com.github.tvbox.osc.mobile.data.PlayRequest? = null

    private fun historyEntry(sourceIndex: Int, episodeIndex: Int): VodInfo? {
        val ref = vodRef ?: return null
        val key = inlinePlaySourceKey() ?: return null
        val current = _inline.value
        val video = current.info ?: return null
        val source = current.sources.getOrNull(sourceIndex) ?: return null
        if (episodeIndex !in source.episodes.indices) return null
        val isPushSource = key == "push_fallback" ||
            ref.sourceKey == "push_fallback" ||
            ApiConfig.get().getSource(key)?.isPush == true ||
            ApiConfig.get().getSource(ref.sourceKey)?.isPush == true
        val preferredName = ref.vodName?.takeUnless(::isGenericPushTitle)
            ?: _state.value.title.takeUnless { it == "未知" }
            ?: ref.vodName.orEmpty()
        return playbackHistoryInfo(
            video, key, ref.vodId,
            preferredName, ref.pic.orEmpty(),
            isPushSource = isPushSource,
        ).apply { recordEpisode(source, episodeIndex) }
    }

    /**
     * 解析某一集的播放地址（同 DetailViewModel.play，不带消息状态）。
     * 返回 (播放请求, 画质列表)：url 为成对数组时拆出多画质，默认播第一个
     */
    suspend fun resolvePlay(sourceKey: String?, flag: String, episodeUrl: String): Pair<PlayRequest, List<com.github.tvbox.osc.mobile.data.QualityItem>>? {
        val key = sourceKey ?: return null
        val payload = resolvePlayPayload(
            sourceKey = key,
            sourceIndex = _inline.value.sourceIndex,
            flag = flag,
            episodeIndex = _inline.value.episodeIndex,
            episode = Episode(name = "", url = episodeUrl),
            preferredQualityName = null,
            preferredQualityIndex = 0,
            allowInteractiveChallenge = true,
        ) ?: return null
        return payload.request.copy(title = "") to payload.qualities
    }

    private suspend fun resolvePlayPayload(
        sourceKey: String,
        sourceIndex: Int,
        flag: String,
        episodeIndex: Int,
        episode: Episode,
        preferredQualityName: String?,
        preferredQualityIndex: Int,
        allowInteractiveChallenge: Boolean,
    ): ResolvedEpisodePayload? {
        val historyApi = inlineOwner?.historyApi ?: RoomDataManger.currentHistoryApi()
        val entry = historyEntry(sourceIndex, episodeIndex)
        return try {
            val source = SourceViewModel()
            val result = source.playResult.request {
                withContext(Dispatchers.IO) { source.getPlay(sourceKey, flag, "", episode.url, "") }
            } ?: return null
            val rawUrl = result.optString("url", "")
            if (rawUrl.isEmpty()) return null
            val headers = com.github.tvbox.osc.mobile.data.playHeaders(result).toMutableMap()
            // ExoMediaSourceHelper 靠这个内部头识别 HLS/DASH，spider 的 format 转过来
            val format = result.optString("format").trim()
            if (format.isNotEmpty()) headers[xyz.doikki.videoplayer.exo.ExoMediaSourceHelper.HEADER_FORMAT] = format
            val (parsedUrl, initialQualities) = parsePlayUrlAndQualities(rawUrl)
            val qualityIndex = if (initialQualities.isEmpty()) {
                0
            } else {
                val byName = preferredQualityName?.takeIf { it.isNotBlank() }
                    ?.let { wanted -> initialQualities.indexOfFirst { it.name == wanted } }
                    ?.takeIf { it >= 0 }
                byName ?: preferredQualityIndex.coerceIn(0, initialQualities.lastIndex)
            }
            val initialUrl = initialQualities.getOrNull(qualityIndex)?.url ?: parsedUrl
            val resolved = com.github.tvbox.osc.mobile.data.push.MobilePlayResolver.resolve(
                result, sourceKey, flag, initialUrl, headers,
                allowInteractiveChallenge = allowInteractiveChallenge,
            )
            val url = resolved.url
            val qualities = if (resolved.parsed) emptyList() else initialQualities.map {
                it.copy(url = com.github.tvbox.osc.mobile.data.push.MobilePlayResolver.normalizeUrl(result.optString("playUrl") + it.url))
            }
            val extra = result.optJSONObject("extra")
            val responseLrc = result.optString("lrc").ifBlank {
                result.optString("lyric").ifBlank { extra?.optString("lrc").orEmpty() }
            }
            val isLive = result.optBoolean("isLive") || result.optBoolean("live") ||
                LivePlaybackPolicy.isLiveUrl(url)
            val qualityName = qualities.getOrNull(qualityIndex)?.name.orEmpty()
            val cacheKey = NextEpisodePreloadPolicy.stableCacheKey(sourceKey, flag, episode.url, qualityName)
            val candidateUrls = buildList {
                add(url)
                qualities.forEach { add(it.url) }
            }
            val expiresAtMs = PlayUrlExpiry.computeExpiresAtMs(candidateUrls, System.currentTimeMillis())
            val showTitle = inlineShowTitle()
            val fullTitle = if (episode.name.isNotBlank()) "$showTitle · ${episode.name}" else showTitle
            val subtitles = com.github.tvbox.osc.mobile.data.parseExternalSubtitles(result)
            val request = PlayRequest(
                segmentMedia = _inline.value.sources.getOrNull(sourceIndex)?.takeIf {
                    it.episodes.getOrNull(episodeIndex)?.url == episode.url
                }?.let {
                    com.github.tvbox.osc.mobile.data.SegmentMedia(tmdbId, isMovie, sourceKey, it, showTitle, episodeIndex)
                },
                historyApi = historyApi,
                historyEntry = entry,
                title = fullTitle,
                url = url,
                headers = resolved.headers,
                danmaku = result.danmakuUrl(),
                subtitle = subtitles.firstOrNull()?.url.orEmpty(),
                externalSubtitles = subtitles,
                poster = result.optString("pic").ifBlank {
                    result.optString("cover").ifBlank { extra?.optString("pic").orEmpty() }
                },
                lrc = responseLrc,
                singer = result.optString("singer").ifBlank { extra?.optString("singer").orEmpty() },
                audioOnly = isAudioPlayback(result, url) || responseLrc.isNotBlank(),
                isLive = isLive,
                parseFrom = resolved.from,
                // 接口按解析列表要的解析才给换，直连/网页嗅探这类不给
                origin = if (resolved.switchable) com.github.tvbox.osc.mobile.data.PlayOrigin(
                    sourceKey = sourceKey,
                    flag = flag,
                    pageUrl = initialUrl,
                    click = result.optString("click"),
                ) else null,
            )
            ResolvedEpisodePayload(
                sourceIndex = sourceIndex,
                episodeIndex = episodeIndex,
                sourceKey = sourceKey,
                flag = flag,
                episodeUrl = episode.url,
                episodeName = episode.name,
                qualities = qualities,
                qualityIndex = if (qualities.isEmpty()) 0 else qualityIndex,
                request = request,
                expiresAtMs = expiresAtMs,
                cacheKey = cacheKey,
                adaptive = NextEpisodePreloadPolicy.isAdaptiveStream(url, resolved.headers),
                precacheEligible = NextEpisodePreloadPolicy.isPrecacheEligible(url, resolved.headers, isLive),
            )
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    /**
     * playerContent 的 url 数组解析（与 DetailViewModel.parsePlayUrlAndQualities 同款）：
     * 偶数长度 ≥4 的成对数组 = 多画质；否则兜底取第一个含 http 的项直接播
     */
    private fun parsePlayUrlAndQualities(rawUrl: String): Pair<String, List<com.github.tvbox.osc.mobile.data.QualityItem>> {
        if (!rawUrl.startsWith("[") || !rawUrl.endsWith("]")) return rawUrl to emptyList()
        return try {
            val array = org.json.JSONArray(rawUrl)
            val items = ArrayList<com.github.tvbox.osc.mobile.data.QualityItem>()
            var i = 0
            while (i + 1 < array.length()) {
                val name = array.optString(i).trim()
                val url = array.optString(i + 1).trim()
                if (name.isNotEmpty() && url.isNotEmpty()) {
                    items.add(com.github.tvbox.osc.mobile.data.QualityItem(name, url))
                }
                i += 2
            }
            if (array.length() >= 4 && array.length() % 2 == 0 && items.size > 1) {
                items.first().url to items
            } else {
                val fallback = (0 until array.length())
                    .map { array.optString(it).trim() }
                    .firstOrNull { it.contains("http") }
                    ?: array.optString(0).trim()
                fallback to emptyList()
            }
        } catch (_: Throwable) {
            rawUrl to emptyList()
        }
    }

    /** 解析结果里的外挂字幕地址，字段在不同源里叫法不一 */
    private data class EpisodeVisualMeta(
        val subtitle: String = "",
        val desc: String = "",
        val pic: String = "",
        val cover: String = "",
    )

    private fun parseEpisodeVisualMetadata(raw: String?): List<List<EpisodeVisualMeta>> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val root = if (raw.trimStart().startsWith("[")) JSONArray(raw) else JSONObject(raw)
            val sources = when (root) {
                is JSONArray -> root
                is JSONObject -> root.optJSONArray("sources")
                    ?: root.optJSONArray("playSources")
                    ?: root.optJSONArray("vodFlags")
                    ?: root.optJSONArray("vod_flags")
                    ?: JSONArray().put(root)
                else -> JSONArray()
            }
            List(sources.length()) { sourceIndex ->
                val source = sources.optJSONObject(sourceIndex)
                val episodes = source?.optJSONArray("episodes") ?: source?.optJSONArray("items") ?: JSONArray()
                List(episodes.length()) { episodeIndex ->
                    val item = episodes.optJSONObject(episodeIndex)
                    EpisodeVisualMeta(
                        subtitle = item?.optString("subtitle").orEmpty(),
                        desc = item?.optString("desc").orEmpty(),
                        pic = item?.optString("pic").orEmpty(),
                        cover = item?.optString("cover").orEmpty(),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun isAudioPlayback(result: JSONObject, url: String): Boolean {
        val format = result.optString("format").lowercase()
        if (format.startsWith("audio/") || format.contains("audio") || format.contains("mp3")) return true
        val extra = result.optJSONObject("extra")
        if (extra?.optBoolean("audioOnly", false) == true || extra?.optBoolean("audio_only", false) == true) return true
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return listOf(".mp3", ".flac", ".m4a", ".aac", ".wav", ".ogg", ".opus")
            .any(path::endsWith) || path.startsWith("mp3://")
    }

    /** 详情页 LiveData 观察包装（先注册再请求），同 DetailViewModel.request */
    private suspend fun <T> LiveData<T>.request(start: suspend () -> Unit): T? =
        withContext(Dispatchers.Main.immediate) {
            withTimeoutOrNull(30_000L) {
                coroutineScope {
                    val result = async(start = CoroutineStart.UNDISPATCHED) { awaitNext() }
                    start()
                    result.await()
                }
            }
        }
}
