package com.github.tvbox.osc.mobile.ui.tmdb

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cake
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Facebook
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonOutline
import androidx.compose.material.icons.rounded.AlternateEmail
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.github.tvbox.osc.mobile.tmdb.TmdbApi
import com.github.tvbox.osc.mobile.ui.image.rememberPicModel

/** 弹窗内强制暗色 */
private val SheetBg = Color(0xFF16181D)
private val SheetOnSurface = Color.White.copy(alpha = 0.94f)
private val SheetOnVariant = Color.White.copy(alpha = 0.72f)
private val SheetOutline = Color.White.copy(alpha = 0.45f)
private val SheetPrimary = Color.White.copy(alpha = 0.92f)
private val SheetContainerHighest = Color.White.copy(alpha = 0.08f)

/**
 * TMDB 人物底部弹窗：85% 屏高、顶部圆角 20、强制暗色 0xFF16181D。
 * 播放详情页/剧情页点演员头像弹出。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TmdbPersonSheet(
    personId: Int,
    initialName: String?,
    onDismiss: () -> Unit,
    onOpenItem: (Int, Boolean) -> Unit,
    anchorTop: Dp? = null,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val vm: TmdbPersonViewModel = androidx.lifecycle.viewmodel.compose.viewModel(key = "tmdb_person_sheet_$personId")
    LaunchedEffect(personId) { vm.start(personId) }
    val state by vm.state.collectAsStateWithLifecycle()
    var bioExpanded by remember { mutableStateOf(false) }

    val personContent: @Composable (Modifier) -> Unit = { panelModifier ->
        Column(panelModifier) {
            // 标题栏
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, top = 12.dp, end = 12.dp, bottom = 12.dp)) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 12.dp)
                        .width(40.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(SheetOnVariant.copy(alpha = 0.3f)),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.PersonOutline, contentDescription = null, tint = SheetPrimary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            state.detail?.name ?: initialName ?: "人物详情",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = SheetOnSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text("TMDB 人物档案", fontSize = 11.sp, color = SheetOnVariant)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = SheetOnSurface)
                    }
                }
            }

            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SheetPrimary)
                }
                state.detail == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.PersonOutline, contentDescription = null, tint = SheetOutline, modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("无法获取人物信息", color = SheetOutline)
                        Spacer(Modifier.height(12.dp))
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .background(SheetContainerHighest)
                                .clickable { vm.load(personId) },
                        ) {
                            Text("重试", color = SheetOnSurface, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                        }
                    }
                }
                else -> Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 40.dp),
                ) {
                    val person = state.detail ?: return@Column
                    // 头部：头像 + 信息 chips
                    Row(Modifier.fillMaxWidth()) {
                        Box(
                            Modifier
                                .size(width = 100.dp, height = 150.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(SheetContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            val url = TmdbApi.getImageUrl(person.profilePath, "h632")
                            if (url.isNotEmpty()) {
                                AsyncImage(model = rememberPicModel(url), contentDescription = person.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Icon(Icons.Rounded.Person, contentDescription = null, tint = SheetOnVariant, modifier = Modifier.size(40.dp))
                            }
                        }
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(person.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = SheetOnSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(8.dp))
                            InfoChip(Icons.Rounded.Work, person.knownForDepartment.orEmpty())
                            if ((person.gender ?: 0) > 0) InfoChip(Icons.Rounded.Person, person.genderText)
                            person.birthday?.let { InfoChip(Icons.Rounded.Cake, it) }
                            person.placeOfBirth?.let { InfoChip(Icons.Rounded.LocationOn, it, maxLines = 2) }
                        }
                    }
                    Spacer(Modifier.height(20.dp))

                    // 简介
                    val bio = person.biography.orEmpty()
                    if (bio.isNotEmpty()) {
                        Text("简介", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SheetOnSurface)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            bio,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            color = SheetOnSurface.copy(alpha = 0.8f),
                            maxLines = if (bioExpanded) Int.MAX_VALUE else 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (bio.length > 100) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (bioExpanded) "收起" else "展开",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = SheetPrimary,
                                modifier = Modifier.clickable { bioExpanded = !bioExpanded },
                            )
                        }
                        Spacer(Modifier.height(20.dp))
                    }

                    DarkSocialLinks(
                        imdbId = state.externalIds?.imdbId ?: person.imdbId,
                        facebookId = state.externalIds?.facebookId,
                        instagramId = state.externalIds?.instagramId,
                        twitterId = state.externalIds?.twitterId,
                    )
                    Spacer(Modifier.height(20.dp))

                    // 相册
                    val profiles = state.images?.profiles.orEmpty()
                    if (profiles.isNotEmpty()) {
                        Text("相册", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SheetOnSurface)
                        Spacer(Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(profiles) { img ->
                                Box(
                                    Modifier
                                        .size(width = 87.dp, height = 130.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(SheetContainerHighest),
                                ) {
                                    AsyncImage(
                                        model = rememberPicModel(TmdbApi.getImageUrl(img.filePath, "w185")),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(20.dp))
                    }

                    // 影视作品（前 20 条）
                    Text("影视作品", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SheetOnSurface)
                    Spacer(Modifier.height(12.dp))
                    val list = remember(state.credits) {
                        (state.credits?.cast.orEmpty().map { it to "cast" } + state.credits?.crew.orEmpty().map { it to "crew" })
                            .sortedByDescending { (it.first.date ?: "") }
                    }
                    if (list.isEmpty()) {
                        Text("暂无作品", color = SheetOutline, modifier = Modifier.padding(20.dp))
                    } else {
                        list.take(20).forEach { (entry, _) ->
                            DarkCreditEntry(entry) {
                                onOpenItem(entry.id, entry.mediaType == "movie")
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        if (list.size > 20) {
                            Text("还有 ${list.size - 20} 部作品", fontSize = 12.sp, color = SheetOutline, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        }
    }

    if (anchorTop != null) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val panelHeight = (maxHeight - anchorTop).coerceAtLeast(0.dp)
                Box(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(top = anchorTop)
                            .background(Color.Black.copy(alpha = 0.4f))
                            .clickable(onClick = onDismiss),
                    )
                    personContent(
                        Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .padding(top = anchorTop)
                            .height(panelHeight)
                            .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                            .background(SheetBg),
                    )
                }
            }
        }
    } else {
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = sheetState,
            dragHandle = null,
            containerColor = SheetBg,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            contentWindowInsets = { WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom) },
        ) {
            personContent(Modifier.fillMaxWidth().fillMaxHeight(0.85f))
        }
    }
}

@Composable
private fun InfoChip(icon: ImageVector, text: String, maxLines: Int = 1) {
    if (text.isEmpty()) return
    Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = SheetPrimary, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            text,
            fontSize = 12.sp,
            color = SheetOnVariant,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}

/** 弹窗暗色版外部链接 */
@Composable
private fun DarkSocialLinks(
    imdbId: String?,
    facebookId: String?,
    instagramId: String?,
    twitterId: String?,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    data class Link(val icon: ImageVector, val label: String, val url: String)
    val links = buildList {
        imdbId?.let { add(Link(Icons.Rounded.MovieCreation, "IMDb", "https://www.imdb.com/name/$it")) }
        facebookId?.let { add(Link(Icons.Rounded.Facebook, "Facebook", "https://www.facebook.com/$it")) }
        instagramId?.let { add(Link(Icons.Rounded.CameraAlt, "Instagram", "https://www.instagram.com/$it")) }
        twitterId?.let { add(Link(Icons.Rounded.AlternateEmail, "Twitter", "https://twitter.com/$it")) }
    }
    if (links.isEmpty()) return
    Text("社交媒体", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SheetOnSurface)
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        links.forEach { link ->
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(SheetContainerHighest.copy(alpha = 0.5f))
                    .clickable {
                        runCatching {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link.url)))
                        }
                    },
            ) {
                Icon(link.icon, contentDescription = "Open ${link.label}", tint = SheetPrimary, modifier = Modifier.padding(10.dp).size(20.dp))
            }
        }
    }
}

/** 弹窗暗色版作品条目 */
@Composable
private fun DarkCreditEntry(entry: com.github.tvbox.osc.mobile.tmdb.TmdbPersonCreditEntry, onOpen: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(SheetContainerHighest.copy(alpha = 0.3f))
            .clickable(onClick = onOpen)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 40.dp, height = 60.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(SheetContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            val poster = TmdbApi.getImageUrl(entry.posterPath, "w92")
            if (poster.isNotEmpty()) {
                AsyncImage(model = rememberPicModel(poster), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.Person, contentDescription = null, tint = SheetOnVariant, modifier = Modifier.size(16.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.displayTitle, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = SheetOnSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val subtitle = entry.character ?: listOfNotNull(entry.department, entry.job).joinToString(" / ")
            if (subtitle.isNotEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, fontSize = 12.sp, color = SheetOnVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                entry.date?.let {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(3.dp))
                            .border(1.dp, SheetOutline.copy(alpha = 0.3f), RoundedCornerShape(3.dp)),
                    ) {
                        Text(it.substringBefore("-"), fontSize = 9.sp, color = SheetOnVariant, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                }
                entry.episodeCount?.let { n ->
                    Spacer(Modifier.width(6.dp))
                    Text("$n 集", fontSize = 10.sp, color = SheetOnVariant)
                }
                Spacer(Modifier.weight(1f))
                entry.voteAverage?.takeIf { it > 0 }?.let {
                    Text(
                        "★ %.1f".format(it),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFA000),
                    )
                }
            }
        }
    }
}
