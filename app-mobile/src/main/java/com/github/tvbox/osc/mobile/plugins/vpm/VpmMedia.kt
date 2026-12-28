package com.github.tvbox.osc.mobile.plugins.vpm

import com.fongmi.vodplus.module.media.ModuleEpisode
import com.fongmi.vodplus.module.media.ModuleLine
import com.fongmi.vodplus.module.media.ModuleMedia
import com.github.catvod.crawler.Spider
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import org.json.JSONArray
import org.json.JSONObject

/**
 * 整部影片推送（media.push.series / media.resolve）。
 *
 * openMedia 把 ModuleMedia 存入进程内缓存（≤48 部、估算 ≤12 MiB、单部文本
 * ≤4M 字符），并注册合成站源 key=vpm_media_<moduleId>（type 3、hide=1 不进
 * 站源列表、searchable=0 不进搜索）。详情页经 Spider.detailContent 拿到
 * vod_play_from/url：静态集直出地址，动态集用 token 编码引用，playerContent
 * 时经 entry.media().resolve 取址；缓存缺失时先 entry.media().restore 重建。
 * 起播线路/集通过把 start 线路与 start 集排到首位实现（详情页默认首集）。
 */
internal object VpmMedia {

    private const val MAX_ITEMS = 48
    private const val MAX_TOTAL_CHARS = 12 * 1024 * 1024 / 2
    private const val MAX_ITEM_CHARS = 4 * 1024 * 1024
    private const val TOKEN_PREFIX = "vpm-media-token:"

    private class Entry(val moduleId: String, val media: ModuleMedia, val chars: Int)

    private val cache = LinkedHashMap<String, Entry>()

    fun sourceKey(moduleId: String): String = "vpm_media_$moduleId"

    fun isMediaSource(key: String): Boolean = key.startsWith("vpm_media_")

    /** 合成站源注册（hide=1 隐藏于站源列表，changeable=0 不可切换为首页源）。 */
    fun sourceBean(moduleId: String, moduleName: String): SourceBean = SourceBean().apply {
        key = sourceKey(moduleId)
        name = moduleName.ifBlank { moduleId }
        api = "vpm-media://$moduleId"
        ext = moduleId
        type = 3
        setSearchable(0)
        setQuickSearch(0)
        setFilterable(0)
        setChangeable(0)
        hide = 1
    }

    fun registerSource(moduleId: String, moduleName: String) {
        runCatching {
            ApiConfig.get().putModuleSource(sourceBean(moduleId, moduleName))
        }.onFailure { VpmRuntime.log(moduleId, "媒体站源注册失败：${it.javaClass.simpleName}") }
    }

    fun unregisterSource(moduleId: String) {
        synchronized(cache) { cache.keys.removeAll { it.startsWith("$moduleId\u0001") } }
        runCatching { ApiConfig.get().removeModuleSource(sourceKey(moduleId)) }
    }

    /**
     * 存缓存并经桥打开详情。校验失败抛 IllegalArgumentException，
     * 由 PageHost.openMedia 转为 message 提示，不拖垮页面。
     */
    fun open(moduleId: String, moduleName: String, media: ModuleMedia, opener: android.content.Context? = null) {
        if (VpmReadingMedia.open(moduleId, moduleName, media, opener)) return
        val chars = estimateChars(media)
        require(chars <= MAX_ITEM_CHARS) { "推送影片文本超过 4M 字符限制" }
        cacheMedia(moduleId, media, chars)
        registerSource(moduleId, moduleName)
        VpmUiBridge.requestOpenDetail(sourceKey(moduleId), media.id, media.title, media.poster)
    }

    private fun cacheMedia(moduleId: String, media: ModuleMedia, chars: Int) {
        synchronized(cache) {
            cache.remove(cacheKey(moduleId, media.id))
            cache[cacheKey(moduleId, media.id)] = Entry(moduleId, media, chars)
            var total = cache.values.sumOf { it.chars }
            val iterator = cache.entries.iterator()
            while ((cache.size > MAX_ITEMS || total > MAX_TOTAL_CHARS) && iterator.hasNext()) {
                val eldest = iterator.next()
                total -= eldest.value.chars
                iterator.remove()
            }
        }
    }

    /** 宿主阅读扩展按章节取正文、音频或图片列表。 */
    fun resolveReading(
        moduleId: String,
        media: ModuleMedia,
        lineName: String,
        episode: ModuleEpisode,
    ): JSONObject {
        val entry = VpmRuntime.entryFor(moduleId)
            ?: throw IllegalStateException("阅读模块未启用")
        val resolver = runCatching { entry.media() }.getOrNull()
            ?: throw IllegalStateException("模块不提供阅读内容解析")
        return runCatching { resolver.resolve("", media.id, lineName, episode) }
            .onFailure { VpmRuntime.log(moduleId, "reading resolve 异常：${it.javaClass.simpleName}") }
            .getOrNull()?.let { JSONObject(it.toString()) }
            ?: throw IllegalStateException("阅读章节解析为空")
    }

    fun spiderFor(sourceBean: SourceBean): Spider? {
        if (!isMediaSource(sourceBean.key)) return null
        val moduleId = VpmRuntime.moduleIdForMediaKey(sourceBean.key) ?: return null
        return MediaSpider(moduleId).apply { siteKey = sourceBean.key }
    }

    private fun cacheKey(moduleId: String, mediaId: String): String = "$moduleId\u0001$mediaId"

    private fun estimateChars(media: ModuleMedia): Int {
        var total = media.id.length + media.title.length + media.poster.length +
            media.description.length + media.year.length
        for (line in media.lines) {
            total += line.name.length
            for (episode in line.episodes) {
                total += episode.id.length + episode.label.length +
                    episode.resource.length + episode.options.length
            }
        }
        return total
    }

    private fun lookup(moduleId: String, mediaId: String): ModuleMedia? {
        synchronized(cache) {
            val key = cacheKey(moduleId, mediaId)
            val entry = cache.remove(key) ?: return null
            cache[key] = entry
            return entry.media
        }
    }

    private fun restore(moduleId: String, mediaId: String): ModuleMedia? {
        val entry = VpmRuntime.entryFor(moduleId) ?: return null
        val resolver = runCatching { entry.media() }.getOrNull() ?: return null
        val media = runCatching { resolver.restore("", mediaId) }
            .onFailure { VpmRuntime.log(moduleId, "media restore 异常：${it.javaClass.simpleName}") }
            .getOrNull() ?: return null
        val chars = estimateChars(media)
        if (chars > MAX_ITEM_CHARS || media.id != mediaId) return null
        cacheMedia(moduleId, media, chars)
        return media
    }

    private fun mediaOf(moduleId: String, mediaId: String): ModuleMedia? =
        lookup(moduleId, mediaId) ?: restore(moduleId, mediaId)

    /** start 线路排首位、start 集排首位，其余保持原顺序。 */
    private fun orderedLines(media: ModuleMedia): List<ModuleLine> {
        if (media.startLine.isBlank()) return media.lines
        val start = media.lines.firstOrNull { it.name == media.startLine } ?: return media.lines
        return listOf(start) + media.lines.filter { it !== start }
    }

    private fun orderedEpisodes(media: ModuleMedia, line: ModuleLine): List<ModuleEpisode> {
        if (line.name != media.startLine || media.startEpisode.isBlank()) return line.episodes
        val start = line.episodes.firstOrNull { it.id == media.startEpisode } ?: return line.episodes
        return listOf(start) + line.episodes.filter { it !== start }
    }

    private fun token(mediaId: String, line: String, episode: ModuleEpisode): String {
        val payload = JSONObject()
            .put("media", mediaId)
            .put("line", line)
            .put("episode", episode.id)
            .toString()
        // Base64 避免 id 中的 $/# 破坏 vod_play_url 分隔符。
        return TOKEN_PREFIX + android.util.Base64.encodeToString(
            payload.toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP,
        )
    }

    private class MediaSpider(private val moduleId: String) : Spider() {

        override fun detailContent(ids: List<String>): String {
            val mediaId = ids.firstOrNull().orEmpty()
            val media = mediaOf(moduleId, mediaId) ?: return JSONObject()
                .put("list", JSONArray())
                .toString()
            val lines = orderedLines(media)
            val playFrom = lines.joinToString("$$$") { it.name }
            val playUrl = lines.joinToString("$$$") { line ->
                orderedEpisodes(media, line).joinToString("#") { episode ->
                    val value = if (episode.dynamic || episode.options != "{}") {
                        token(media.id, line.name, episode)
                    } else {
                        episode.resource
                    }
                    episode.label.replace("$", " ").replace("#", " ") + "$" + value
                }
            }
            val item = JSONObject()
                .put("vod_id", media.id)
                .put("vod_name", media.title)
                .put("vod_pic", media.poster)
                .put("vod_year", media.year)
                .put("vod_content", media.description)
                .put("vod_play_from", playFrom)
                .put("vod_play_url", playUrl)
            return JSONObject().put("list", JSONArray().put(item)).toString()
        }

        override fun playerContent(flag: String, id: String, vipFlags: List<String>): String {
            if (!id.startsWith(TOKEN_PREFIX)) {
                // 静态直出：地址即 id；带 options 的静态集走 token 形式合并参数。
                return JSONObject()
                    .put("parse", 0)
                    .put("url", id)
                    .toString()
            }
            val payload = runCatching {
                JSONObject(
                    String(
                        android.util.Base64.decode(
                            id.removePrefix(TOKEN_PREFIX),
                            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP,
                        ),
                        Charsets.UTF_8,
                    )
                )
            }.getOrNull()
                ?: return ""
            val mediaId = payload.optString("media")
            val lineName = payload.optString("line").ifBlank { flag }
            val episodeId = payload.optString("episode")
            val media = mediaOf(moduleId, mediaId) ?: return ""
            val line = media.lines.firstOrNull { it.name == lineName } ?: return ""
            val episode = line.episodes.firstOrNull { it.id == episodeId } ?: return ""
            if (!episode.dynamic) {
                val result = JSONObject().put("parse", 0).put("url", episode.resource)
                mergeOptions(result, episode)
                return result.toString()
            }
            val entry = VpmRuntime.entryFor(moduleId) ?: return ""
            val resolver = runCatching { entry.media() }.getOrNull() ?: return ""
            val resolved = runCatching { resolver.resolve("", mediaId, lineName, episode) }
                .onFailure {
                    VpmRuntime.log(moduleId, "media resolve 异常：${it.javaClass.simpleName}")
                }
                .getOrNull() ?: return ""
            // resolve 结果沿用爬虫公开字段（url/header/format/sub/parse/jx），不记日志。
            if (!resolved.has("parse")) resolved.put("parse", 0)
            return resolved.toString()
        }

        private fun mergeOptions(result: JSONObject, episode: ModuleEpisode) {
            val options = runCatching { JSONObject(episode.options) }.getOrNull() ?: return
            val keys = options.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                if (!result.has(key)) result.put(key, options.opt(key))
            }
        }
    }
}
