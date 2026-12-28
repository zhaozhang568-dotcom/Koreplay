package com.github.tvbox.osc.mobile.data

internal fun readingKind(url: String): String? = when {
    url.startsWith("novel://") -> "novel"
    url.startsWith("pics://") -> "comic"
    else -> null
}

data class ReadingPosition(val source: String, val chapter: String, val updated: Long)

// 阅读记录只保存稳定标识，不写入可能带有访问参数的配置地址。
internal fun readingKey(api: String, source: String, id: String, flag: String): String {
    val identity = "${api.length}:$api:${source.length}:$source:${id.length}:$id:$flag"
    return "episode:" + java.util.UUID.nameUUIDFromBytes(identity.toByteArray())
}

internal fun readingTarget(api: String, source: String, id: String, lines: List<PlaySource>,
                           positions: List<ReadingPosition>): Pair<Int, Int>? {
    val keys = lines.map { readingKey(api, source, id, it.flag) }
    for (position in positions.sortedByDescending { it.updated }) {
        val line = keys.indexOf(position.source)
        if (line < 0) continue
        val chapter = lines[line].episodes.indexOfFirst { it.url == position.chapter }
        if (chapter >= 0) return line to chapter
    }
    return null
}

data class ReadingResponse(val url: String, val headers: Map<String, String>)

class EpisodeReading(
    val kind: String,
    val info: DetailInfo,
    val line: PlaySource,
    val index: Int,
    private val firstUrl: String,
    headers: Map<String, String>,
    private val resolve: suspend (String) -> ReadingResponse,
) {
    val key = readingKey(info.historyApi, info.sourceKey, info.id, line.flag)
    val sessionApi = "episode://$kind/${java.util.UUID.randomUUID()}"
    private val chapterHeaders = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>().apply {
        put(line.episodes[index].url, headers)
    }

    fun headers(id: String) = chapterHeaders[id].orEmpty()

    var currentIndex = index

    suspend fun load(id: String): String {
        if (id == line.episodes[index].url) return firstUrl
        val response = resolve(id)
        check(readingKind(response.url) == kind) { "该集不是当前阅读类型，请返回详情页打开" }
        chapterHeaders[id] = response.headers
        return response.url
    }
}
