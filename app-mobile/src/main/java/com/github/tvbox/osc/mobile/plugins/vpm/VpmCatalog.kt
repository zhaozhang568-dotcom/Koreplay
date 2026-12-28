package com.github.tvbox.osc.mobile.plugins.vpm

import android.util.Xml
import com.fongmi.vodplus.module.catalog.CatalogHost
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.bean.VodInfo
import com.github.tvbox.osc.cache.RoomDataManger
import com.github.tvbox.osc.mobile.data.live.LiveChannel
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.mobile.data.live.LiveEpg
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

/**
 * CatalogHost 数据层映射（第二批 2a）：站源列表/首页/分类/搜索/详情/推荐、
 * 直播分组与节目单、历史与收藏。耗时调用由模块放在 PageHost.request 内；
 * 本类全部同步执行，Spider 调用带 30 秒超时保护。
 */
internal class VpmCatalog(private val moduleId: String) : CatalogHost {

    override fun currentSite(): String = ApiConfig.get().homeSourceBean.key

    override fun sites(): JSONArray {
        val current = currentSite()
        val array = JSONArray()
        for (source in ApiConfig.get().sourceBeanList) {
            if (source.hide == 1) continue
            array.put(
                JSONObject()
                    .put("id", source.key)
                    .put("name", source.name)
                    .put("searchable", source.isSearchable())
                    .put("web", source.type == 0 || source.type == 1)
                    .put("current", source.key == current)
            )
        }
        return array
    }

    override fun home(site: String): JSONObject {
        val source = requireSource(site)
        val raw = fetchHome(source)
        return JSONObject()
            .put("site", source.key)
            .put("types", typesOf(raw))
            .put("list", cardsOf(source.key, raw.optJSONArray("list")))
            .put("pageCount", raw.optInt("pagecount", 1))
    }

    override fun category(
        site: String,
        typeId: String,
        page: Int,
        filters: Map<String, String>,
    ): JSONObject {
        val source = requireSource(site)
        val raw = fetchCategory(source, typeId, page.coerceAtLeast(1), filters.orEmpty())
        return JSONObject()
            .put("site", source.key)
            .put("list", cardsOf(source.key, raw.optJSONArray("list")))
            .put("page", raw.optInt("page", page))
            .put("pageCount", raw.optInt("pagecount", 1))
    }

    override fun search(site: String, keyword: String, page: Int): JSONObject {
        val source = requireSource(site)
        val raw = fetchSearch(source, keyword, page.coerceAtLeast(1))
        return JSONObject()
            .put("site", source.key)
            .put("list", cardsOf(source.key, raw.optJSONArray("list")))
            .put("page", raw.optInt("page", page))
            .put("pageCount", raw.optInt("pagecount", 1))
    }

    override fun detail(site: String, mediaId: String): JSONObject {
        val source = requireSource(site)
        val raw = fetchDetail(source, mediaId)
        val item = raw.optJSONArray("list")?.optJSONObject(0)
            ?: throw IllegalStateException("详情为空")
        return detailOf(source.key, item)
    }

    override fun recommend(site: String, mediaId: String, page: Int): JSONObject {
        val source = requireSource(site)
        // 站源协议无统一推荐接口：详情自带 list 多条时其余条目作推荐，否则空表。
        val raw = fetchDetail(source, mediaId)
        val list = raw.optJSONArray("list")
        val rest = JSONArray()
        if (list != null) {
            for (i in 1 until list.length()) rest.put(list.optJSONObject(i))
        }
        return JSONObject()
            .put("site", source.key)
            .put("list", cardsOf(source.key, rest))
            .put("page", page)
            .put("pageCount", 1)
    }

    override fun history(limit: Int): JSONArray {
        val array = JSONArray()
        for (info in RoomDataManger.getAllVodRecord(limit.coerceIn(1, 500))) {
            array.put(
                JSONObject()
                    .put("key", historyKey(info))
                    .put("site", info.sourceKey.orEmpty())
                    .put("id", info.id.orEmpty())
                    .put("title", info.name.orEmpty())
                    .put("poster", info.pic.orEmpty())
                    .put("remarks", info.note.orEmpty())
                    .put("position", info.playPosition)
                    .put("duration", info.totalDuration)
            )
        }
        return array
    }

    override fun favorites(limit: Int): JSONArray {
        val array = JSONArray()
        for (collect in RoomDataManger.getAllVodCollect().take(limit.coerceIn(1, 500))) {
            array.put(
                JSONObject()
                    .put("key", collect.id.toString())
                    .put("site", collect.sourceKey.orEmpty())
                    .put("id", collect.vodId.orEmpty())
                    .put("title", collect.name.orEmpty())
                    .put("poster", collect.pic.orEmpty())
            )
        }
        return array
    }

    override fun removeHistory(key: String) {
        val (site, id) = parseHistoryKey(key) ?: return
        val info = VodInfo().apply { this.id = id }
        RoomDataManger.deleteVodRecord(site, info)
    }

    override fun isFavorite(site: String, mediaId: String): Boolean =
        RoomDataManger.isVodCollect(site, mediaId)

    override fun addFavorite(site: String, mediaId: String, title: String, poster: String) {
        val info = VodInfo().apply {
            id = mediaId
            name = title
            pic = poster
        }
        RoomDataManger.insertVodCollect(site, info)
    }

    override fun deleteFavorite(site: String, mediaId: String) {
        val info = VodInfo().apply { id = mediaId }
        RoomDataManger.deleteVodCollect(site, info)
    }

    override fun removeFavorite(key: String) {
        key.toIntOrNull()?.let { RoomDataManger.deleteVodCollect(it) }
    }

    override fun liveGroups(): JSONArray {
        val array = JSONArray()
        for (group in ApiConfig.get().channelGroupList) {
            val channels = JSONArray()
            for (channel in group.liveChannels.orEmpty()) {
                channels.put(
                    JSONObject()
                        .put("name", channel.channelName.orEmpty())
                        .put("logo", channel.channelLogo.orEmpty())
                        .put("epg", channel.channelEpg.orEmpty())
                )
            }
            array.put(
                JSONObject()
                    .put("name", group.groupName.orEmpty())
                    .put("locked", !group.groupPassword.isNullOrEmpty())
                    .put("channels", channels)
            )
        }
        return array
    }

    override fun programs(group: String, channel: String): JSONArray {
        val item = ApiConfig.get().channelGroupList
            .firstOrNull { it.groupName == group }
            ?.liveChannels.orEmpty()
            .firstOrNull { it.channelName == channel }
        val liveChannel = LiveChannel(
            name = channel,
            number = 0,
            logo = item?.channelLogo.orEmpty(),
            urls = emptyList(),
            lineNames = emptyList(),
            headers = emptyMap(),
            format = "",
            catchup = null,
            parse = 0,
        )
        val tag = item?.channelEpg?.takeIf { it.isNotBlank() } ?: channel
        val array = JSONArray()
        for (program in LiveEpg.fetch(liveChannel, tag, LiveConfigStore.current?.epg.orEmpty())) {
            array.put(
                JSONObject()
                    .put("title", program.title)
                    .put("start", program.start.time)
                    .put("end", program.stop.time)
            )
        }
        return array
    }

    override fun liveLines(): JSONArray {
        val array = JSONArray()
        val currentId = LiveConfigStore.currentId.value
        for (entry in LiveConfigStore.configs.value) {
            array.put(
                JSONObject()
                    .put("name", entry.name)
                    .put("current", entry.id == currentId)
            )
        }
        return array
    }

    // ---- 站源数据获取 ----

    private fun requireSource(site: String): SourceBean {
        val key = site.ifBlank { currentSite() }
        return ApiConfig.get().getSource(key)
            ?: throw IllegalArgumentException("站源不存在：$key")
    }

    private fun usesSpider(source: SourceBean): Boolean =
        source.type == 3 || ApiConfig.isNodeJsSource(source) || source.key.startsWith("vpm_")

    private fun fetchHome(source: SourceBean): JSONObject {
        if (usesSpider(source)) {
            val home = spiderJson(source) { it.homeContent(true) }
            if (home.optJSONArray("list")?.length() == 0 || !home.has("list")) {
                val videos = runCatching { spiderJson(source) { it.homeVideoContent() } }.getOrNull()
                val list = videos?.optJSONArray("list")
                if (list != null && list.length() > 0) home.put("list", list)
            }
            return home
        }
        return httpRaw(source, emptyMap())
    }

    private fun fetchCategory(
        source: SourceBean,
        typeId: String,
        page: Int,
        filters: Map<String, String>,
    ): JSONObject {
        if (usesSpider(source)) {
            return spiderJson(source) {
                it.categoryContent(typeId, page.toString(), filters.isNotEmpty(), HashMap(filters))
            }
        }
        val params = linkedMapOf(
            "ac" to if (source.type == 0) "videolist" else "detail",
            "t" to typeId,
            "pg" to page.toString(),
        )
        params.putAll(filters)
        if (filters.isNotEmpty()) params["f"] = JSONObject(filters).toString()
        return httpRaw(source, params)
    }

    private fun fetchSearch(source: SourceBean, keyword: String, page: Int): JSONObject {
        if (usesSpider(source)) {
            return spiderJson(source) { it.searchContent(keyword, false, page.toString()) }
        }
        val params = linkedMapOf("wd" to keyword, "pg" to page.toString())
        if (source.type == 1) params["ac"] = "detail"
        return httpRaw(source, params)
    }

    private fun fetchDetail(source: SourceBean, mediaId: String): JSONObject {
        if (usesSpider(source)) {
            return spiderJson(source) { it.detailContent(listOf(mediaId)) }
        }
        return httpRaw(
            source,
            mapOf(
                "ac" to if (source.type == 0) "videolist" else "detail",
                "ids" to mediaId,
            ),
        )
    }

    private fun spiderJson(source: SourceBean, call: (com.github.catvod.crawler.Spider) -> String): JSONObject {
        val executor = Executors.newSingleThreadExecutor()
        try {
            val future = executor.submit(Callable {
                val spider = ApiConfig.get().getCSP(source)
                call(spider)
            })
            val text = future.get(30, TimeUnit.SECONDS).orEmpty()
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun httpRaw(source: SourceBean, params: Map<String, String>): JSONObject {
        val query = params.entries.joinToString("&") { (key, value) ->
            URLEncoder.encode(key, "UTF-8") + "=" + URLEncoder.encode(value, "UTF-8")
        }
        val url = source.api + if (query.isEmpty()) "" else
            (if (source.api.contains("?")) "&" else "?") + query
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "okhttp/3.15")
            applySourceHeaders(source, connection)
            val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return if (source.type == 0) xmlToRaw(text) else JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun applySourceHeaders(source: SourceBean, connection: HttpURLConnection) {
        if (source.header.isBlank()) return
        runCatching {
            val headers = JSONObject(source.header)
            val keys = headers.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                connection.setRequestProperty(key, headers.optString(key))
            }
        }
    }

    /** type 0 XML 站源转成与 JSON 站源相同的原始结构。 */
    private fun xmlToRaw(xml: String): JSONObject {
        val root = JSONObject()
        val classes = JSONArray()
        val list = JSONArray()
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        var event = parser.eventType
        var current: JSONObject? = null
        var inClass = false
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "class" -> inClass = true
                    "ty" -> if (inClass) {
                        classes.put(
                            JSONObject()
                                .put("type_id", parser.getAttributeValue(null, "id").orEmpty())
                                .put("type_name", parser.nextText())
                        )
                    }
                    "video" -> current = JSONObject()
                    "list" -> {
                        root.put("page", parser.getAttributeValue(null, "page")?.toIntOrNull() ?: 1)
                        root.put(
                            "pagecount",
                            parser.getAttributeValue(null, "pagecount")?.toIntOrNull() ?: 1,
                        )
                    }
                    else -> if (current != null) {
                        val text = parser.nextText()
                        current.put(xmlField(parser.name), text)
                        event = parser.eventType
                        continue
                    }
                }
                XmlPullParser.END_TAG -> when (parser.name) {
                    "class" -> inClass = false
                    "video" -> {
                        current?.let { list.put(it) }
                        current = null
                    }
                }
            }
            event = parser.next()
        }
        root.put("class", classes)
        root.put("list", list)
        return root
    }

    private fun xmlField(name: String): String = when (name) {
        "id" -> "vod_id"
        "name" -> "vod_name"
        "pic" -> "vod_pic"
        "year" -> "vod_year"
        "note" -> "vod_remarks"
        "type" -> "type_name"
        "actor" -> "vod_actor"
        "director" -> "vod_director"
        "des" -> "vod_content"
        "dt" -> "vod_play_from"
        else -> "vod_$name"
    }

    // ---- 字段适配 ----

    private fun typesOf(raw: JSONObject): JSONArray {
        val filters = raw.optJSONObject("filters")
        val array = JSONArray()
        val classes = raw.optJSONArray("class") ?: return array
        for (i in 0 until classes.length()) {
            val item = classes.optJSONObject(i) ?: continue
            val id = item.optString("type_id")
            val type = JSONObject()
                .put("id", id)
                .put("name", item.optString("type_name"))
            val filterArray = JSONArray()
            val declared = filters?.optJSONArray(id)
            if (declared != null) {
                for (j in 0 until declared.length()) {
                    val filter = declared.optJSONObject(j) ?: continue
                    val values = JSONArray()
                    val options = filter.optJSONArray("value")
                    if (options != null) {
                        for (k in 0 until options.length()) {
                            val option = options.optJSONObject(k) ?: continue
                            values.put(
                                JSONObject()
                                    .put("name", option.optString("n"))
                                    .put("value", option.optString("v"))
                            )
                        }
                    }
                    filterArray.put(
                        JSONObject()
                            .put("key", filter.optString("key"))
                            .put("name", filter.optString("name"))
                            .put("init", filter.optString("init"))
                            .put("values", values)
                    )
                }
            }
            type.put("filters", filterArray)
            array.put(type)
        }
        return array
    }

    private fun cardsOf(site: String, list: JSONArray?): JSONArray {
        val array = JSONArray()
        if (list == null) return array
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            array.put(cardOf(site, item))
        }
        return array
    }

    private fun cardOf(site: String, item: JSONObject): JSONObject = JSONObject()
        .put("site", site)
        .put("id", item.optString("vod_id"))
        .put("title", item.optString("vod_name"))
        .put("poster", item.optString("vod_pic"))
        .put("year", item.optString("vod_year"))
        .put("type", item.optString("type_name"))
        .put("remarks", item.optString("vod_remarks"))
        .put("folder", item.optString("vod_tag") == "folder" || item.optBoolean("folder", false))
        .put("action", item.optString("action").isNotEmpty())

    private fun detailOf(site: String, item: JSONObject): JSONObject {
        val detail = cardOf(site, item)
            .put("director", item.optString("vod_director"))
            .put("actors", item.optString("vod_actor"))
            .put("description", item.optString("vod_content"))
            .put("doubanId", item.optString("vod_douban_id"))
        val lines = JSONArray()
        val structured = item.optJSONArray("lines")
        if (structured != null) {
            for (i in 0 until structured.length()) {
                val line = structured.optJSONObject(i) ?: continue
                val episodes = JSONArray()
                val source = line.optJSONArray("episodes") ?: JSONArray()
                for (j in 0 until source.length()) {
                    val episode = source.optJSONObject(j) ?: continue
                    episodes.put(
                        JSONObject()
                            .put("name", episode.optString("name").ifBlank { episode.optString("title") })
                            .put("url", episode.optString("url").ifBlank { episode.optString("id") })
                            .put("danmaku", episode.optString("danmaku"))
                            .put("lrc", episode.optString("lrc").ifBlank { episode.optString("lyric") })
                    )
                }
                lines.put(JSONObject().put("name", line.optString("name")).put("episodes", episodes))
            }
        }
        if (lines.length() == 0) {
            val flags = item.optString("vod_play_from").split("$$$")
            val urls = item.optString("vod_play_url").split("$$$")
            for (i in flags.indices) {
                val episodes = JSONArray()
                val episodeText = urls.getOrElse(i) { "" }
                if (episodeText.isNotBlank()) {
                    for (episode in episodeText.split("#")) {
                        val name = episode.substringBefore("$").trim()
                        val url = episode.substringAfter("$", "").trim()
                        if (name.isNotEmpty()) episodes.put(JSONObject().put("name", name).put("url", url))
                    }
                }
                lines.put(JSONObject().put("name", flags[i].trim()).put("episodes", episodes))
            }
        }
        detail.put("lines", lines)
        for (key in listOf("mark", "initialEpisode", "startIndex", "lineIndex", "vod_player", "vod_extra")) {
            if (item.has(key)) detail.put(key, item.opt(key))
        }
        return detail
    }

    private fun historyKey(info: VodInfo): String =
        info.sourceKey.orEmpty() + "\u0001" + info.id.orEmpty()

    private fun parseHistoryKey(key: String): Pair<String, String>? {
        val parts = key.split("\u0001", limit = 2)
        return if (parts.size == 2) parts[0] to parts[1] else null
    }
}
