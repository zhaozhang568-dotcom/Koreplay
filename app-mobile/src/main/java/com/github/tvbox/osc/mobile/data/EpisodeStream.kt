package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.mobile.data.push.MobilePlayResolver
import com.github.tvbox.osc.viewmodel.SourceViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal sealed interface EpisodeStream {
    data class Failure(val message: String) : EpisodeStream
    data class Reading(val kind: String, val url: String, val response: JSONObject) : EpisodeStream
    data class Redirect(val url: String) : EpisodeStream
    data class Ready(
        val response: JSONObject,
        val pageUrl: String,
        val resolved: MobilePlayResolver.Result,
        val qualities: List<QualityItem>,
        val qualityIndex: Int,
        val isLive: Boolean,
    ) : EpisodeStream
}

/** 播放、下一集预载和下载共用。调用方在主线程注册 LiveData，不修改选集和历史。 */
internal suspend fun resolveEpisodeStream(
    sourceKey: String,
    flag: String,
    episodeUrl: String,
    preferredQualityName: String?,
    preferredQualityIndex: Int,
    allowInteractiveChallenge: Boolean,
): EpisodeStream {
    val source = SourceViewModel().apply { setResolvePushDetails(false) }
    val result = source.playResult.request {
        withContext(Dispatchers.IO) { source.getPlay(sourceKey, flag, "", episodeUrl, "") }
    } ?: return EpisodeStream.Failure("解析播放地址失败")
    val rawUrl = result.optString("url", "")
    if (rawUrl.isEmpty()) return EpisodeStream.Failure("没有拿到播放地址")

    val (fallback, options) = parsePlayUrlAndQualities(rawUrl)
    val index = refreshedQualityIndex(options.map { it.name }, preferredQualityName, preferredQualityIndex)
    val pageUrl = options.getOrNull(index)?.url ?: fallback
    readingKind(pageUrl)?.let { return EpisodeStream.Reading(it, pageUrl, result) }
    if (pageUrl.startsWith("push://")) return EpisodeStream.Redirect(pageUrl)
    // 解析器全军覆没抛 IOException 是正常失败，转 Failure 交上层提示/自动换源，不冒泡闪退
    val resolved = try {
        MobilePlayResolver.resolve(
            result, sourceKey, flag, pageUrl, parseHeaders(result),
            allowInteractiveChallenge = allowInteractiveChallenge,
        )
    } catch (error: CancellationException) {
        throw error
    } catch (error: Throwable) {
        return EpisodeStream.Failure(error.message?.takeIf(String::isNotBlank) ?: "解析播放地址失败")
    }
    val qualities = if (resolved.parsed) emptyList() else options.map {
        it.copy(url = MobilePlayResolver.normalizeUrl(result.optString("playUrl") + it.url))
    }
    val live = result.optBoolean("isLive") || result.optBoolean("live") ||
        LivePlaybackPolicy.isLiveUrl(resolved.url)
    return EpisodeStream.Ready(result, pageUrl, resolved, qualities, index, live)
}

/**
 * playerContent 的 url 数组解析：偶数长度 ≥4 的 ["画质名","url",...] 成对数组为多画质，返回画质列表并播第一个；
 * 其余数组形态（含不成对/单项）取第一个含 http 的项直接播。
 */
internal fun parsePlayUrlAndQualities(rawUrl: String): Pair<String, List<QualityItem>> {
    if (!rawUrl.startsWith("[") || !rawUrl.endsWith("]")) return rawUrl to emptyList()
    return try {
        val array = JSONArray(rawUrl)
        val items = ArrayList<QualityItem>()
        var i = 0
        while (i + 1 < array.length()) {
            val name = array.optString(i).trim()
            val url = array.optString(i + 1).trim()
            if (name.isNotEmpty() && url.isNotEmpty()) items.add(QualityItem(name, url))
            i += 2
        }
        if (array.length() >= 4 && array.length() % 2 == 0 && items.size > 1) {
            items.first().url to items
        } else {
            // 不成对的单数组：找第一个像播放地址的项（TV firstUrlByArray 找含 http 的）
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

private fun parseHeaders(json: JSONObject): Map<String, String> {
    val headers = playHeaders(json).toMutableMap()
    // ExoMediaSourceHelper 靠这个内部头识别 HLS/DASH，spider 的 format 转过来
    val format = json.optString("format").trim()
    if (format.isNotEmpty()) headers["TVBox-Format"] = format
    return headers
}
