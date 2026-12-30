package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.data.isGenericPushTitle
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.tmdb.TmdbItem
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TmdbSearchSheetViewModel : ViewModel() {
    data class State(
        val loading: Boolean = false,
        val results: List<TmdbItem> = emptyList(),
        val searched: Boolean = false,
        val error: String = "",
    )

    private val _state = MutableStateFlow(State())
    val state = _state.asStateFlow()

    fun reset() {
        _state.value = State()
    }

    fun search(query: String, type: String = "multi") {
        val q = query.trim()
        if (q.isEmpty()) return
        _state.update { it.copy(loading = true, results = emptyList(), error = "") }
        viewModelScope.launch {
            try {
                val results = when (type) {
                    "movie" -> TmdbApi.searchMovie(q).results
                    "tv" -> TmdbApi.searchTv(q).results
                    else -> TmdbApi.searchMulti(q).results.filter { it.mediaType == "movie" || it.mediaType == "tv" }
                }
                _state.update { it.copy(loading = false, results = results, searched = true) }
            } catch (e: Exception) {
                _state.update { it.copy(loading = false, error = e.message ?: e.toString(), searched = true) }
            }
        }
    }
}

/**
 * 匹配失败弹窗：上半「未找到匹配 + 跳过/手动搜索」，下半 85% 屏高搜索列表，选中即保存匹配并进 TMDB 详情。
 * [pushManualPrompt] 为 true 时用于推送视频首次打开：跳过无意义的自动搜索，直接提供「直接播放 / 搜索 TMDB」。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TmdbMatchFailedSheet(
    title: String,
    sourceKey: String?,
    vodId: String,
    onDismiss: () -> Unit,
    onSkip: () -> Unit,
    onMatched: (tmdbId: Int, isMovie: Boolean) -> Unit,
    pushManualPrompt: Boolean = false,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val vm: TmdbSearchSheetViewModel = viewModel(key = "tmdb_match_failed")
    val state by vm.state.collectAsStateWithLifecycle()
    val initialQuery = remember(title, pushManualPrompt) {
        if (pushManualPrompt || isGenericPushTitle(title)) "" else title.trim()
    }
    var query by rememberSaveable(sourceKey, vodId, title, pushManualPrompt) { mutableStateOf(initialQuery) }
    var showSearch by rememberSaveable(sourceKey, vodId, title, pushManualPrompt) { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    val scheme = MaterialTheme.colorScheme

    LaunchedEffect(sourceKey, vodId, title, pushManualPrompt) {
        vm.reset()
        if (showSearch && query.isNotBlank()) vm.search(query)
    }
    LaunchedEffect(showSearch) {
        if (showSearch && query.isBlank()) runCatching { searchFocus.requestFocus() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = scheme.background,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    ) {
        if (!showSearch) {
            // 初始选择态：内容自适应高度，只弹出一小截
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(24.dp)
                    .navigationBarsPadding(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    color = if (pushManualPrompt) scheme.primaryContainer.copy(alpha = 0.5f) else scheme.errorContainer.copy(alpha = 0.3f),
                    shape = androidx.compose.foundation.shape.CircleShape,
                ) {
                    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            if (pushManualPrompt) Icons.Rounded.Search else Icons.Rounded.SearchOff,
                            contentDescription = null,
                            tint = if (pushManualPrompt) scheme.primary else scheme.error,
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    if (pushManualPrompt) "关联 TMDB 影视信息" else "未找到匹配",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (pushManualPrompt) "推送视频尚未关联 TMDB，可手动搜索绑定，或直接进入播放"
                    else "无法自动匹配「$title」的影视信息",
                    fontSize = 14.sp,
                    color = scheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                Spacer(Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onSkip()
                        },
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("tmdb-match-skip"),
                    ) {
                        Icon(
                            if (pushManualPrompt) Icons.Rounded.PlayArrow else Icons.Rounded.SkipNext,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (pushManualPrompt) "直接播放" else "跳过")
                    }
                    Button(
                        onClick = {
                            showSearch = true
                            if (query.isNotBlank()) vm.search(query)
                        },
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .testTag("tmdb-match-manual-search"),
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (pushManualPrompt) "搜索 TMDB" else "手动搜索")
                    }
                }
            }
        } else {
            // 搜索界面：85% 高，结果列表可滚
            Column(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.85f),
            ) {
                // 搜索界面
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showSearch = false }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回")
                    }
                    Text("搜索 TMDB", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("输入影视名称搜索...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Rounded.Clear, contentDescription = "清空", modifier = Modifier.size(18.dp))
                                }
                            }
                            if (query.isNotBlank()) {
                                IconButton(onClick = { vm.search(query) }) {
                                    Icon(Icons.Rounded.Search, contentDescription = "搜索", tint = scheme.primary)
                                }
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { vm.search(query) }),
                    shape = RoundedCornerShape(12.dp),
                    colors = androidx.compose.material3.TextFieldDefaults.colors(
                        focusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                        unfocusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .focusRequester(searchFocus)
                        .testTag("tmdb-search-input"),
                )
                Spacer(Modifier.height(12.dp))
                Box(Modifier.weight(1f)) {
                    when {
                        state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = scheme.primary)
                        }
                        state.results.isEmpty() -> Column(
                            Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = null, tint = scheme.onSurfaceVariant.copy(alpha = 0.5f), modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(16.dp))
                            Text(
                                when {
                                    state.error.isNotEmpty() -> "搜索失败: ${state.error}"
                                    state.searched -> "没有找到匹配结果，换个关键词试试"
                                    else -> "输入片名并点击搜索开始匹配"
                                },
                                color = scheme.onSurfaceVariant,
                            )
                        }
                        else -> LazyColumn(
                            Modifier.fillMaxSize(),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        ) {
                            items(state.results) { item ->
                                SearchResultRow(item = item) {
                                    val isMovie = item.mediaType == "movie"
                                    TmdbStore.saveMatch(
                                        sourceKey, vodId,
                                        TmdbStore.SavedMatch(item.id, isMovie, item.displayTitle, item.posterPath, null),
                                    )
                                    onDismiss()
                                    onMatched(item.id, isMovie)
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 编辑匹配弹窗：默认词自动搜，类型 chips（综合/电影/电视剧），选中保存并跳转新 TMDB 详情。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TmdbEditMatchSheet(
    defaultQuery: String,
    sourceKey: String?,
    vodId: String,
    onDismiss: () -> Unit,
    onMatched: (tmdbId: Int, isMovie: Boolean) -> Unit,
    sheetTitle: String = "编辑匹配",
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val vm: TmdbSearchSheetViewModel = viewModel(key = "tmdb_edit_match")
    val state by vm.state.collectAsStateWithLifecycle()
    val initialQuery = remember(defaultQuery) {
        if (isGenericPushTitle(defaultQuery)) "" else defaultQuery.trim()
    }
    var query by rememberSaveable(sourceKey, vodId, initialQuery) { mutableStateOf(initialQuery) }
    var type by rememberSaveable(sourceKey, vodId) { mutableStateOf("multi") }
    val searchFocus = remember { FocusRequester() }
    val scheme = MaterialTheme.colorScheme

    LaunchedEffect(sourceKey, vodId, initialQuery) {
        vm.reset()
        if (initialQuery.isNotBlank()) {
            vm.search(initialQuery, type)
        } else {
            runCatching { searchFocus.requestFocus() }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
        containerColor = scheme.background,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.85f),
        ) {
            Box(
                Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 12.dp, bottom = 12.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(scheme.onSurfaceVariant.copy(alpha = 0.3f)),
            )
            Text(
                sheetTitle,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(12.dp))
            TextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("输入影视名称搜索...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "清空", modifier = Modifier.size(18.dp))
                            }
                        }
                        if (query.isNotBlank()) {
                            IconButton(onClick = { vm.search(query, type) }) {
                                Icon(Icons.Rounded.Search, contentDescription = "搜索", tint = scheme.primary)
                            }
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search(query, type) }),
                shape = RoundedCornerShape(12.dp),
                colors = androidx.compose.material3.TextFieldDefaults.colors(
                    focusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                    unfocusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .focusRequester(searchFocus)
                    .testTag("tmdb-edit-search-input"),
            )
            Spacer(Modifier.height(12.dp))
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("multi" to "综合", "movie" to "电影", "tv" to "电视剧").forEach { (key, label) ->
                    val selected = type == key
                    Surface(
                        color = if (selected) scheme.primary else scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable {
                                type = key
                                if (query.isNotBlank()) vm.search(query, key)
                            },
                    ) {
                        Text(
                            label,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.weight(1f)) {
                when {
                    state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = scheme.primary)
                    }
                    state.results.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            when {
                                state.error.isNotEmpty() -> "搜索失败: ${state.error}"
                                state.searched -> "没有结果"
                                else -> "输入片名搜索并绑定 TMDB"
                            },
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    else -> LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    ) {
                        items(state.results) { item ->
                            SearchResultRow(item = item) {
                                val isMovie = item.mediaType == "movie"
                                TmdbStore.saveMatch(
                                    sourceKey, vodId,
                                    TmdbStore.SavedMatch(item.id, isMovie, item.displayTitle, item.posterPath, null),
                                )
                                onDismiss()
                                onMatched(item.id, isMovie)
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
    }
}

/** 搜索结果行：50x75 海报 + 标题 + 类型徽标(电影蓝/剧集绿) + 年份 + 星级评分 */
@Composable
fun SearchResultRow(item: TmdbItem, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val isMovie = item.mediaType == "movie"
    Surface(
        color = scheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(width = 50.dp, height = 75.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(scheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                val poster = TmdbApi.getImageUrl(item.posterPath, "w185")
                if (poster.isNotEmpty()) {
                    AsyncImage(model = rememberPicModel(poster), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(
                        androidx.compose.material.icons.Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.displayTitle, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = if (isMovie) Color(0xFF1976D2).copy(alpha = 0.1f) else Color(0xFF388E3C).copy(alpha = 0.1f),
                        shape = RoundedCornerShape(4.dp),
                    ) {
                        Text(
                            if (isMovie) "电影" else "剧集",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (isMovie) Color(0xFF1976D2) else Color(0xFF388E3C),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    item.date?.take(4)?.takeIf { it.isNotEmpty() }?.let {
                        Spacer(Modifier.width(6.dp))
                        Text(it, fontSize = 12.sp, color = scheme.onSurfaceVariant)
                    }
                    item.voteAverage?.takeIf { it > 0 }?.let {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Rounded.Star, contentDescription = null, tint = Color(0xFFFFC107), modifier = Modifier.size(12.dp))
                        Text("%.1f".format(it), fontSize = 12.sp)
                    }
                }
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant)
        }
    }
}
