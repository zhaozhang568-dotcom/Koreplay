package com.github.tvbox.osc.mobile.ui.emby

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.SubcomposeAsyncImage
import com.github.tvbox.osc.mobile.data.emby.EmbyClient
import com.github.tvbox.osc.mobile.data.emby.EmbyProxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState

/** Emby 品牌绿（画廊式布局的强调色，只用于选中态/角标/分区标题）。 */
private val EmbyGreen = Color(0xFF3E9B47)

/**
 * Emby 页：登录服务器、片库浏览、搜索、详情选集、直连播放。
 * 节点代理设置也在本页：自定义订阅链接解析节点，只对 Emby 生效。
 * 布局参考 Emby 式画廊：最新入库为焦点横幅 + 我的媒体/分组横滑 + 海报墙，
 * 选片库/搜索为整面海报墙，详情为头图 + 选集卡片；数据加载、默认服务器、
 * 节点测速与播放逻辑不变，只动 UI 布局。
 */
@Composable
fun EmbyScreen(onPlay: (title: String, url: String, pic: String) -> Unit) {
    val scope = rememberCoroutineScope()
    var loggedIn by remember { mutableStateOf(EmbyClient.loggedIn) }
    var showProxy by remember { mutableStateOf(false) }
    var proxyVersion by remember { mutableStateOf(0) }
    var detail by remember { mutableStateOf<EmbyClient.Item?>(null) }
    // 列表/详情互斥切换会销毁重建：用 holder 按页归档 rememberSaveable 状态，
    // 从详情返回片库时滚动位置、所选片库和搜索状态都还在
    val pageStateHolder = rememberSaveableStateHolder()

    Box(Modifier.fillMaxSize()) {
        if (!loggedIn) {
            LoginForm(
                onLoggedIn = { loggedIn = true },
                onProxy = { showProxy = true },
            )
        } else if (detail != null) {
            pageStateHolder.SaveableStateProvider("emby-detail-${detail!!.id}") {
                DetailView(
                    item = detail!!,
                    onBack = { detail = null },
                    onPlay = onPlay,
                )
            }
        } else key(proxyVersion) {
            pageStateHolder.SaveableStateProvider("emby-library") {
                LibraryView(
                    onOpen = { detail = it },
                    onProxy = { showProxy = true },
                    onLogout = { EmbyClient.logout(); loggedIn = false },
                )
            }
        }
        if (showProxy) {
            ProxyDialog(onDismiss = { showProxy = false; proxyVersion++ })
        }
    }
}

@Composable
private fun LoginForm(onLoggedIn: () -> Unit, onProxy: () -> Unit) {
    val scope = rememberCoroutineScope()
    var server by remember { mutableStateOf(EmbyClient.server()) }
    var user by remember { mutableStateOf(EmbyClient.username()) }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .padding(22.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(5.dp).height(26.dp).clip(RoundedCornerShape(3.dp)).background(EmbyGreen))
            Spacer(Modifier.width(10.dp))
            Text("Emby", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            "登录你的 Emby 服务器看片库" +
                if (EmbyProxy.enabled) "（当前经节点：${EmbyProxy.selectedNode()?.name}）" else "",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(server, { server = it }, label = { Text("服务器地址") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(user, { user = it }, label = { Text("用户名") },
            singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(pass, { pass = it }, label = { Text("密码") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth())
        if (error.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(error, color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(20.dp))
        Button(
            enabled = !busy && server.isNotBlank() && user.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                busy = true; error = ""
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { EmbyClient.login(server, user, pass) } }
                        .onSuccess { onLoggedIn() }
                        .onFailure { error = it.message ?: "登录失败" }
                    busy = false
                }
            },
        ) { Text(if (busy) "登录中…" else "登录") }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(onClick = onProxy, modifier = Modifier.fillMaxWidth()) {
            Text("节点代理设置（只对 Emby 生效）")
        }
    }
    }
}

@Composable
private fun LibraryView(onOpen: (EmbyClient.Item) -> Unit, onProxy: () -> Unit, onLogout: () -> Unit) {
    val scope = rememberCoroutineScope()
    var libraries by remember { mutableStateOf<List<EmbyClient.Item>>(emptyList()) }
    var selectedLib by rememberSaveable { mutableStateOf<String?>(null) } // null = 最新
    var items by remember { mutableStateOf<List<EmbyClient.Item>>(emptyList()) }
    var total by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var keyword by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }

    fun load() {
        loading = true; error = ""
        scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    if (libraries.isEmpty()) libraries = EmbyClient.libraries()
                    if (searching && keyword.isNotBlank()) {
                        EmbyClient.search(keyword) to 0
                    } else if (selectedLib == null) {
                        EmbyClient.latest() to 0
                    } else {
                        EmbyClient.browse(selectedLib!!, 0, 60)
                    }
                }
            }.onSuccess { (list, t) -> items = list; total = t }
                .onFailure { error = it.message ?: "加载失败" }
            loading = false
        }
    }
    LaunchedEffect(selectedLib, searching) { load() }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(5.dp).height(22.dp).clip(RoundedCornerShape(3.dp)).background(EmbyGreen))
            Spacer(Modifier.width(9.dp))
            Column {
                Text("Emby", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("片库画廊", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onProxy) {
                Text(if (EmbyProxy.enabled) "节点：${EmbyProxy.selectedNode()?.name}" else "节点代理")
            }
            TextButton(onClick = onLogout) { Text("退出") }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                keyword, { keyword = it }, label = { Text("搜索片库") }, singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { searching = keyword.isNotBlank(); if (!searching) load() }) { Text("搜") }
            if (searching) TextButton(onClick = { searching = false; keyword = "" }) { Text("清除") }
        }
        if (!searching) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Chip("最新入库", selectedLib == null) { selectedLib = null }
                }
                items(libraries) { lib ->
                    Chip(lib.name, selectedLib == lib.id) { selectedLib = lib.id }
                }
            }
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error.isNotBlank() -> Column(
                Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(error, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { load() }) { Text("重试") }
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("没有内容", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            selectedLib == null && !searching -> GalleryHome(
                libraries = libraries,
                items = items,
                onOpen = onOpen,
                onSelectLib = { selectedLib = it },
            )
            else -> PosterWall(
                title = if (searching) "搜索结果" else libraries.firstOrNull { it.id == selectedLib }?.name ?: "片库",
                items = items,
                total = if (searching) items.size else total,
                onOpen = onOpen,
                onLoadMore = if (selectedLib != null && !searching && items.size < total) {
                    {
                        scope.launch {
                            runCatching {
                                withContext(Dispatchers.IO) {
                                    EmbyClient.browse(selectedLib!!, items.size, 60)
                                }
                            }.onSuccess { (more, t) -> items = items + more; total = t }
                        }
                    }
                } else null,
            )
        }
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) EmbyGreen else scheme.surfaceVariant)
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(label, color = if (selected) Color.White else scheme.onSurfaceVariant, fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

/** 画廊分区标题：绿色竖条 + 标题 + 数量（Emby 首页分区样式）。 */
@Composable
private fun SectionHeader(title: String, count: Int, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(EmbyGreen))
        Spacer(Modifier.width(8.dp))
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (count > 0) {
            Spacer(Modifier.width(8.dp))
            Text("$count", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun typeLabel(item: EmbyClient.Item): String = when (item.type) {
    "Series" -> "剧集"
    "Movie" -> "电影"
    else -> item.type
}

private fun metaLine(item: EmbyClient.Item): String = listOf(
    if (item.year > 0) item.year.toString() else "",
    if (item.rating > 0) "★ %.1f".format(item.rating) else "",
    typeLabel(item),
).filter { it.isNotBlank() }.joinToString(" · ")

/** 海报图：加载/失败时给首字占位，不留白块。 */
@Composable
private fun PosterImage(item: EmbyClient.Item, modifier: Modifier, maxWidth: Int = 400) {
    val scheme = MaterialTheme.colorScheme
    val placeholder: @Composable () -> Unit = {
        Box(Modifier.fillMaxSize().background(scheme.surfaceVariant), contentAlignment = Alignment.Center) {
            Text(item.name.take(1), fontSize = 28.sp, fontWeight = FontWeight.Bold,
                color = scheme.onSurfaceVariant.copy(alpha = 0.6f))
        }
    }
    SubcomposeAsyncImage(
        model = EmbyClient.imageUrl(item, maxWidth),
        contentDescription = item.name,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(scheme.surfaceVariant),
        loading = { placeholder() },
        error = { placeholder() },
    )
}

/**
 * 最新入库画廊首页（Emby 式）：焦点横幅 + 我的媒体横滑 +
 * 电影/剧集分组横滑 + 全部最新海报墙。只重排已加载数据，不新增请求。
 */
@Composable
private fun GalleryHome(
    libraries: List<EmbyClient.Item>,
    items: List<EmbyClient.Item>,
    onOpen: (EmbyClient.Item) -> Unit,
    onSelectLib: (String) -> Unit,
) {
    val movies = items.filter { it.type == "Movie" }
    val series = items.filter { it.type == "Series" }
    val galleryState = rememberSaveable(key = "emby-gallery", saver = LazyListState.Saver) { LazyListState() }
    LazyColumn(
        state = galleryState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item { HeroBanner(items.first()) { onOpen(items.first()) } }
        if (libraries.isNotEmpty()) {
            item {
                Column {
                    SectionHeader("我的媒体", libraries.size, Modifier.padding(horizontal = 16.dp))
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(libraries) { lib -> LibraryCard(lib) { onSelectLib(lib.id) } }
                    }
                }
            }
        }
        if (movies.isNotEmpty()) {
            item { PosterRow("最新电影", movies, onOpen) }
        }
        if (series.isNotEmpty()) {
            item { PosterRow("最新剧集", series, onOpen) }
        }
        item {
            SectionHeader("全部最新", items.size, Modifier.padding(horizontal = 16.dp))
        }
        // 海报墙：三列分行排布（画廊页内嵌，避免嵌套懒加载网格）
        items(items.chunked(3)) { rowItems ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowItems.forEach { item ->
                    PosterCard(item, Modifier.weight(1f)) { onOpen(item) }
                }
                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** 焦点横幅：最新入库第一部的宽幅头图 + 底部渐变标题。 */
@Composable
private fun HeroBanner(item: EmbyClient.Item, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(196.dp)
            .clip(RoundedCornerShape(18.dp)).clickable { onClick() },
    ) {
        PosterImage(item, Modifier.fillMaxSize(), maxWidth = 800)
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color(0x59000000), Color(0xE6000000)),
                ),
            ),
        )
        Box(
            Modifier.align(Alignment.TopStart).padding(12.dp)
                .clip(RoundedCornerShape(6.dp)).background(EmbyGreen)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) { Text("最新入库", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
        Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
            Text(item.name, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = metaLine(item)
            if (meta.isNotBlank()) Text(meta, color = Color(0xFFD8D8DE), fontSize = 12.sp)
            if (item.overview.isNotBlank()) Text(
                item.overview, color = Color(0xFFC9C9D1), fontSize = 12.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** 我的媒体卡：16:9 片库封面 + 底部渐变库名（Emby 首页媒体库样式）。 */
@Composable
private fun LibraryCard(lib: EmbyClient.Item, onClick: () -> Unit) {
    Box(
        Modifier.width(168.dp).aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(14.dp)).clickable { onClick() },
    ) {
        PosterImage(lib, Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))),
            ),
        )
        Text(
            lib.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
        )
    }
}

/** 分组横滑行：一行海报横向滑动（Emby 首页分区样式）。 */
@Composable
private fun PosterRow(title: String, rowItems: List<EmbyClient.Item>, onOpen: (EmbyClient.Item) -> Unit) {
    Column {
        SectionHeader(title, rowItems.size, Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(rowItems) { item ->
                PosterCard(item, Modifier.width(112.dp)) { onOpen(item) }
            }
        }
    }
}

/** 选片库/搜索的整面海报墙：分区标题 + 海报网格 + 加载更多整行。 */
@Composable
private fun PosterWall(
    title: String,
    items: List<EmbyClient.Item>,
    total: Int,
    onOpen: (EmbyClient.Item) -> Unit,
    onLoadMore: (() -> Unit)?,
) {
    val wallState = rememberSaveable(key = "emby-wall-$title", saver = LazyGridState.Saver) { LazyGridState() }
    LazyVerticalGrid(
        state = wallState,
        columns = GridCells.Adaptive(104.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            SectionHeader(title, if (total > items.size) total else items.size)
        }
        items(items) { item -> PosterCard(item) { onOpen(item) } }
        if (onLoadMore != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedButton(onClick = onLoadMore, modifier = Modifier.fillMaxWidth()) {
                    Text("加载更多（${items.size}/$total）")
                }
            }
        }
    }
}

/** 海报卡：2:3 海报 + 评分/年份角标 + 底部类型渐变 + 片名与年份评分。 */
@Composable
private fun PosterCard(item: EmbyClient.Item, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.clickable { onClick() }) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp)).background(scheme.surfaceVariant),
        ) {
            PosterImage(item, Modifier.fillMaxSize())
            if (item.rating > 0) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(6.dp)
                        .clip(RoundedCornerShape(6.dp)).background(Color(0xB3000000))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text("★ %.1f".format(item.rating), color = Color(0xFFFFC94D), fontSize = 10.sp,
                        fontWeight = FontWeight.Bold)
                }
            }
            if (item.year > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp)
                        .clip(RoundedCornerShape(6.dp)).background(Color(0x8A000000))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) { Text(item.year.toString(), color = Color.White, fontSize = 10.sp) }
            }
            val label = typeLabel(item)
            if (label.isNotBlank()) {
                Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000))))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) { Text(label, color = Color.White, fontSize = 10.sp) }
            }
        }
        Text(item.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        val sub = listOf(
            if (item.year > 0) item.year.toString() else "",
            if (item.rating > 0) "★ %.1f".format(item.rating) else "",
        ).filter { it.isNotBlank() }.joinToString(" · ")
        if (sub.isNotBlank()) Text(sub, fontSize = 11.sp, color = scheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun DetailView(
    item: EmbyClient.Item,
    onBack: () -> Unit,
    onPlay: (title: String, url: String, pic: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var detail by remember { mutableStateOf(item) }
    var seasons by remember { mutableStateOf<List<EmbyClient.Item>>(emptyList()) }
    var selectedSeason by remember { mutableStateOf<String?>(null) }
    var episodes by remember { mutableStateOf<List<EmbyClient.Item>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(item.id) {
        runCatching {
            withContext(Dispatchers.IO) {
                detail = EmbyClient.detail(item.id)
                if (detail.type == "Series") {
                    seasons = EmbyClient.seasons(item.id)
                    selectedSeason = seasons.firstOrNull()?.id
                }
            }
        }.onFailure { error = it.message ?: "详情加载失败" }
        loading = false
    }
    LaunchedEffect(selectedSeason) {
        val sid = selectedSeason ?: return@LaunchedEffect
        runCatching {
            withContext(Dispatchers.IO) { episodes = EmbyClient.episodes(item.id, sid) }
        }.onFailure { error = it.message ?: "选集加载失败" }
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            // 头图：宽幅海报 + 渐变 + 返回/片名叠层（Emby 详情样式）
            Box(
                Modifier.fillMaxWidth().height(208.dp).clip(RoundedCornerShape(18.dp)),
            ) {
                PosterImage(detail, Modifier.fillMaxSize(), maxWidth = 800)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color(0x33000000), Color.Transparent, Color(0xE6000000)),
                        ),
                    ),
                )
                Box(
                    Modifier.align(Alignment.TopStart).padding(12.dp)
                        .clip(RoundedCornerShape(16.dp)).background(Color(0x8A000000))
                        .clickable { onBack() }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) { Text("← 返回", color = Color.White, fontSize = 13.sp) }
                Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                    Text(detail.name, color = Color.White, fontSize = 23.sp,
                        fontWeight = FontWeight.Bold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    val meta = listOf(
                        if (detail.year > 0) detail.year.toString() else "",
                        if (detail.rating > 0) "★ %.1f".format(detail.rating) else "",
                        if (detail.runtimeMin > 0) "${detail.runtimeMin} 分钟" else "",
                        detail.genres,
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    if (meta.isNotBlank()) Text(meta, color = Color(0xFFD8D8DE), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.width(84.dp).aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(12.dp)),
                ) { PosterImage(detail, Modifier.fillMaxSize()) }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(typeLabel(detail).ifBlank { "影片" }, fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (detail.type != "Series") {
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = {
                            scope.launch {
                                val url = withContext(Dispatchers.IO) { EmbyClient.playbackUrl(detail) }
                                onPlay(detail.name, url, EmbyClient.imageUrl(detail))
                            }
                        }) { Text("▶ 播放") }
                    } else {
                        Text("选季后点选集播放", fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (detail.overview.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(14.dp),
                ) {
                    Text(detail.overview, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp)
                }
            }
            if (loading) {
                Spacer(Modifier.height(16.dp)); CircularProgressIndicator()
            }
            if (error.isNotBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(error, color = MaterialTheme.colorScheme.error)
            }
            if (seasons.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                SectionHeader("选季", seasons.size)
                Spacer(Modifier.height(10.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons) { season ->
                        Chip(season.name, selectedSeason == season.id) { selectedSeason = season.id }
                    }
                }
            }
            if (episodes.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                SectionHeader("选集", episodes.size)
            }
        }
        items(episodes) { ep ->
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .clickable {
                        val title = "${detail.name} S${ep.season}E${ep.episode} ${ep.name}"
                        scope.launch {
                            val url = withContext(Dispatchers.IO) { EmbyClient.playbackUrl(ep) }
                            onPlay(title, url, EmbyClient.imageUrl(detail))
                        }
                    }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.width(38.dp).height(38.dp)
                        .clip(RoundedCornerShape(19.dp)).background(EmbyGreen.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${ep.episode}", fontWeight = FontWeight.Bold, color = EmbyGreen)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(ep.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Medium)
                    if (ep.overview.isNotBlank()) Text(
                        ep.overview, fontSize = 12.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text("▶", color = EmbyGreen)
            }
        }
    }
}

/** 节点代理设置：自定义订阅链接 → 解析节点 → 选择，只对 Emby 生效。 */
@Composable
private fun ProxyDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var subUrl by remember { mutableStateOf(EmbyProxy.subscriptionUrl()) }
    var nodes by remember { mutableStateOf(EmbyProxy.nodes()) }
    var selected by remember { mutableStateOf(EmbyProxy.selectedId()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var latencies by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    // 测速进行中用户手动选了节点：测速结果不再覆盖手动选择
    var manualPick by remember { mutableStateOf(false) }

    // 自动测速选最快：并行（最多 8 个）真拨号到 Emby 服务器计时，
    // 延迟最低且通的自动选中；都不通则保持原选择并提示。
    suspend fun testAndPick(list: List<EmbyProxy.Node>): String {
        val targets = list.filter { it.supported }
        if (targets.isEmpty()) return "没有可测速的节点"
        val (host, port) = EmbyClient.serverHostPort()
        // 硬截止返回，不等卡住的线程：此前用 async+awaitAll+withTimeoutOrNull，
        // 子任务阻塞在 Java Semaphore.acquire()/future.get() 里，协程取消不中断
        // 阻塞线程，结构化并发又必须等全部子任务结束，超时形同虚设、一直处理中。
        // 改为完成队列轮询：24 并发真拨号，15 秒到点直接用已测完的结果选最快，
        // 未测完的守护线程 shutdownNow 后自行消亡，不拖住界面。
        val result = java.util.concurrent.ConcurrentHashMap<String, Long>()
        latencies = emptyMap()
        val deadline = System.currentTimeMillis() + 15_000
        val executor = java.util.concurrent.Executors.newFixedThreadPool(24) { r ->
            Thread(r, "emby-test").apply { isDaemon = true }
        }
        val completion =
            java.util.concurrent.ExecutorCompletionService<Pair<String, Long>>(executor)
        try {
            targets.forEach { node ->
                completion.submit(java.util.concurrent.Callable {
                    node.id to if (System.currentTimeMillis() > deadline) -1L
                    else EmbyProxy.testNode(node, host, port, 3000)
                })
            }
            var done = 0
            withContext(Dispatchers.IO) {
                while (done < targets.size && isActive) {
                    val remain = deadline - System.currentTimeMillis()
                    if (remain <= 0) break
                    val future = completion.poll(
                        minOf(remain, 200L), java.util.concurrent.TimeUnit.MILLISECONDS,
                    ) ?: continue
                    // poll 返回的 future 已完成，get 不会阻塞
                    val (id, ms) = runCatching { future.get() }.getOrNull() ?: continue
                    done++; result[id] = ms
                    withContext(Dispatchers.Main) { latencies = HashMap(result) }
                }
            }
        } finally {
            executor.shutdownNow()
        }
        latencies = HashMap(result)
        val fastest = targets
            .filter { (result[it.id] ?: -1L) >= 0L }
            .minByOrNull { result[it.id]!! }
        val partial = if (result.size < targets.size) "（已测 ${result.size}/${targets.size}）" else ""
        return when {
            fastest == null -> "节点都不通，保持原选择$partial"
            manualPick -> "测速完成，最快 ${fastest.name}（${result[fastest.id]}ms），保留你手动选的节点$partial"
            else -> {
                selected = fastest.id; EmbyProxy.select(fastest.id)
                "已自动选最快：${fastest.name}（${result[fastest.id]}ms）$partial"
            }
        }
    }

    // 打开弹窗已有节点时自动测速选最快一次（手动改选在测速完成后仍可覆盖）
    LaunchedEffect(Unit) {
        if (nodes.isNotEmpty() && !busy) {
            busy = true; message = "自动测速中…"
            try {
                message = runCatching { testAndPick(nodes) }.getOrDefault("自动测速失败")
            } finally { busy = false }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        // 显式不透明底色：主题 surface 带透明时弹窗会透出背景图与底层列表重叠看不清
        containerColor = Color(0xFF1E1E24),
        titleContentColor = Color.White,
        textContentColor = Color(0xFFE8E8EC),
        title = { Text("Emby 节点代理") },
        text = {
            Column {
                Text(
                    "填订阅链接，或直接粘贴节点内容（anytls:// 等分享链接多行），选中的节点只走 Emby 的登录/片库/海报/播放，" +
                        "站源直播不受影响。支持 SS/Trojan/AnyTLS/VLESS（含 ECH）/SOCKS5/HTTP。拉取后自动测速并选中最快节点。",
                    fontSize = 12.sp, color = Color(0xFFB8B8C2),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    subUrl, { subUrl = it }, label = { Text("订阅链接或节点内容") }, singleLine = false, maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row {
                    Button(
                        enabled = !busy && subUrl.isNotBlank(),
                        onClick = {
                            busy = true; message = ""
                            scope.launch {
                                runCatching { withContext(Dispatchers.IO) { EmbyProxy.fetchSubscription(subUrl) } }
                                    .onSuccess {
                                        nodes = it; selected = EmbyProxy.selectedId()
                                        message = "解析到 ${it.size} 个节点，自动测速中…"
                                        message = "解析到 ${it.size} 个节点，" +
                                            runCatching { testAndPick(it) }.getOrDefault("自动测速失败")
                                    }
                                    .onFailure { message = it.message ?: "订阅拉取失败" }
                                busy = false
                            }
                        },
                    ) { Text(if (busy) "处理中…" else "拉取订阅") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        enabled = !busy,
                        onClick = {
                            val clip = clipboard.getText()?.text.orEmpty()
                            if (clip.isBlank()) message = "剪贴板是空的"
                            else {
                                subUrl = clip; busy = true; message = ""
                                scope.launch {
                                    runCatching { withContext(Dispatchers.IO) { EmbyProxy.fetchSubscription(clip) } }
                                        .onSuccess {
                                            nodes = it; selected = EmbyProxy.selectedId()
                                            message = "解析到 ${it.size} 个节点，自动测速中…"
                                            message = "解析到 ${it.size} 个节点，" +
                                                runCatching { testAndPick(it) }.getOrDefault("自动测速失败")
                                        }
                                        .onFailure { message = it.message ?: "剪贴板解析失败" }
                                    busy = false
                                }
                            }
                        },
                    ) { Text("读剪贴板") }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(
                        enabled = nodes.isNotEmpty() && !busy,
                        onClick = {
                            busy = true; message = "测速中…"; manualPick = false
                            scope.launch {
                                try {
                                    message = runCatching { testAndPick(nodes) }
                                        .getOrDefault("测速失败")
                                } finally { busy = false }
                            }
                        },
                    ) { Text("测速选最快") }
                }
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(8.dp)); Text(message, fontSize = 12.sp)
                }
                Spacer(Modifier.height(10.dp))
                LazyColumn(Modifier.height(300.dp)) {
                    item {
                        NodeRow("直连（不用节点）", "", selected.isEmpty()) {
                            selected = ""; EmbyProxy.select(""); manualPick = true
                            message = "已切换：直连"
                        }
                    }
                    items(nodes.sortedBy { latencies[it.id]?.takeIf { ms -> ms >= 0 } ?: Long.MAX_VALUE }) { node ->
                        val latency = latencies[node.id]
                        val sub = buildString {
                            append("${node.type} · ${node.server}:${node.port}"); if (node.echEnable) append(" · ECH")
                            if (!node.supported) append(" · 不支持")
                            if (latency != null) append(if (latency < 0) " · 不通" else " · ${latency}ms")
                        }
                        NodeRow(node.name, sub, selected == node.id) {
                            if (node.supported) {
                                selected = node.id; EmbyProxy.select(node.id); manualPick = true
                                message = "已切换：${node.name}"
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } },
    )
}

@Composable
private fun NodeRow(name: String, sub: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (selected) "●" else "○", color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(
                sub, fontSize = 11.sp, color = Color(0xFFB8B8C2),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
