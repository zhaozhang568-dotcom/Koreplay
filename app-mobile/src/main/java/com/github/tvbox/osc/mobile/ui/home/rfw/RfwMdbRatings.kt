package com.github.tvbox.osc.mobile.ui.home.rfw

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.tmdb.DoubanTmdbBridge
import com.github.tvbox.osc.mobile.tmdb.MdbListRatings
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.mobile.ui.tmdb.MdbRatingsRow
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray

@Composable
internal fun PeekMdbRatings(
    tmdbId: Int, isMovie: Boolean, color: Color, modifier: Modifier = Modifier, alignment: RAlign = RAlign.Center,
) {
    val apiKey = TmdbStore.mdbListKey
    if (tmdbId <= 0 || LocalRfwStatic.current) {
        Spacer(modifier.size(0.dp))
        return
    }
    key(tmdbId, isMovie, apiKey) {
        var ratings by remember {
            val warmMdb = if (apiKey.isNotBlank()) MdbListRatings.cachedAll(tmdbId, isMovie, apiKey) ?: JSONArray() else JSONArray()
            val warmDb = DoubanTmdbBridge.cachedRatingItem(tmdbId, isMovie)
            mutableStateOf(DoubanTmdbBridge.mergeWithDouban(warmMdb, warmDb))
        }
        // 仅按条目标识加载一次，避免轮播翻页时 LocalRfwPageActive 切换导致重复构造 JSONArray 触发重组。
        LaunchedEffect(tmdbId, isMovie, apiKey) {
            coroutineScope {
                val mdbJob = async { if (apiKey.isNotBlank()) MdbListRatings.loadAll(tmdbId, isMovie, apiKey) else JSONArray() }
                val dbJob = async { DoubanTmdbBridge.ratingItem(tmdbId, isMovie) }
                val merged = DoubanTmdbBridge.mergeWithDouban(mdbJob.await(), dbJob.await())
                if (merged.length() > 0 && merged.toString() != ratings.toString()) ratings = merged
            }
        }
        if (ratings.length() == 0) Spacer(modifier.size(0.dp)) else MdbRatingsRow(
            ratings, color, modifier, BiasAlignment(alignment.x, alignment.y), showDenominators = false,
        )
    }
}
