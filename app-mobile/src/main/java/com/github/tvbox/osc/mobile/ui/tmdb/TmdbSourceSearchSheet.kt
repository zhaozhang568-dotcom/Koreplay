package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.awaitNext
import com.github.tvbox.osc.mobile.data.visibleSources
import com.github.tvbox.osc.viewmodel.SourceViewModel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withPermit

data class SourceSearchItem(val sourceKey: String, val sourceName: String, val vodId: String, val vodName: String, val pic: String, val note: String)
data class SourceSearchState(val loading: Boolean = false, val results: List<SourceSearchItem> = emptyList(), val done: Int = 0, val total: Int = 0)

class TmdbSourceSearchViewModel : ViewModel() {
    private val _state = MutableStateFlow(SourceSearchState())
    val state = _state.asStateFlow()
    private var job: Job? = null
    fun cancel() {
        job?.cancel()
        _state.value = SourceSearchState()
    }

    fun search(raw: String) {
        cancel()
        val query = raw.trim()
        if (query.isEmpty()) return
        val beans = ApiConfig.get().sourceBeanList.visibleSources().filter { it.isSearchable() }
        _state.value = SourceSearchState(loading = beans.isNotEmpty(), total = beans.size)
        job = viewModelScope.launch {
            val semaphore = kotlinx.coroutines.sync.Semaphore(10)
            for (bean in beans) launch {
                val items = semaphore.withPermit {
                    try {
                        val source = SourceViewModel()
                        val xml = withTimeoutOrNull(10_000L) {
                            val result = async(start = CoroutineStart.UNDISPATCHED) {
                                source.detailFallbackSearchResult.awaitNext()
                            }
                            withContext(Dispatchers.IO) {
                                source.getDetailFallbackSearch(bean.key, query, "tmdb_source_search")
                            }
                            result.await()
                        }
                        xml?.movie?.videoList.orEmpty()
                            .filter { !it.id.isNullOrBlank() && it.tag != "folder" && it.name.orEmpty().contains(query, true) }
                            .distinctBy { it.id }
                            .map { SourceSearchItem(bean.key, bean.name.orEmpty().ifBlank { bean.key },
                                it.id, it.name.orEmpty(), it.pic.orEmpty(), it.note.orEmpty()) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
                ensureActive()
                _state.update {
                    it.copy(done = it.done + 1, results = it.results + items, loading = it.done + 1 < it.total)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TmdbSourceSearchSheet(defaultQuery: String, onDismiss: () -> Unit, onPicked: (SourceSearchItem) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val vm: TmdbSourceSearchViewModel = viewModel(key = "tmdb_source_search")
    val state by vm.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(defaultQuery) }
    val scheme = MaterialTheme.colorScheme
    DisposableEffect(vm) {
        vm.search(query)
        onDispose { vm.cancel() }
    }
    val compact = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 400
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = sheetState, dragHandle = null,
        containerColor = scheme.background, shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    ) {
        val focus = androidx.compose.ui.platform.LocalFocusManager.current
        Column(Modifier.fillMaxWidth().fillMaxHeight(if (compact) 0.95f else 0.85f)) {
            if (!compact) {
                Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 12.dp)
                    .width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                    .background(scheme.onSurfaceVariant.copy(alpha = 0.3f)))
                Text("搜索站源", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp))
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    placeholder = { Text("输入影视名称搜索") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "搜索站源") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focus.clearFocus()
                        vm.search(query)
                    }),
                    shape = RoundedCornerShape(12.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                        unfocusedContainerColor = scheme.surfaceContainerHighest.copy(alpha = 0.5f),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onDismiss) { Text("取消") }
            }
            Spacer(Modifier.height(8.dp))
            if (state.total > 0) {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(if (state.loading) "搜索中 ${state.done}/${state.total}" else "搜索完成 ${state.total}/${state.total}", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                        Text("${state.results.size} 个结果", fontSize = 13.sp, color = scheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { state.done.toFloat() / state.total }, modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)), color = scheme.primary)
                }
                Spacer(Modifier.height(8.dp))
            }
            Box(Modifier.weight(1f)) {
                when {
                    state.loading && state.results.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = scheme.primary) }
                    state.results.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("没有结果", color = scheme.onSurfaceVariant) }
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                        items(state.results, key = { "${it.sourceKey}#${it.vodId}" }) { item ->
                            Surface(color = scheme.surfaceContainerHighest.copy(alpha = 0.35f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPicked(item) }) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(model = item.pic, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(width = 50.dp, height = 75.dp).clip(RoundedCornerShape(8.dp)))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(item.sourceName, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Spacer(Modifier.height(4.dp))
                                        Text(item.vodName + if (item.note.isNotBlank()) " · ${item.note}" else "", fontSize = 13.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
    }
}
