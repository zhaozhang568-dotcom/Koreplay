package com.github.tvbox.osc.mobile.plugins.vpm

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.fongmi.vodplus.module.PlaybackSession
import com.fongmi.vodplus.module.media.ModuleEpisode
import com.fongmi.vodplus.module.media.ModuleLine
import com.fongmi.vodplus.module.media.ModuleMedia
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.extension.PushedSource
import com.github.tvbox.osc.mobile.extension.ReadingPushBridge
import com.github.tvbox.osc.mobile.extension.ReadingPushes
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * VPM 媒体推送到宿主阅读扩展的适配层。
 *
 * 模块只提供 ModuleMedia 与按集解析器；电子书/漫画/有声书的书架、阅读器和
 * 历史仍走宿主扩展。推送内容保存在应用私有目录对应的 SharedPreferences 中，
 * 进程重启或从书架、历史重新打开时仍能解析章节。
 */
internal object VpmReadingMedia : ReadingPushBridge {

    private const val TAG = "VpmReadingMedia"
    private const val API_PREFIX = "vpm-reading://"
    private const val PREFS = "vpm_reading_media"
    private const val KEY_RECORDS = "records"
    private const val MAX_TOTAL_CHARS = 6 * 1024 * 1024
    private const val MAX_RECORDS = 240
    private const val MAX_ARCHIVE_CHARS = 4 * 1024 * 1024

    internal enum class Kind(val key: String, val label: String) {
        Novel("novel", "小说"),
        Comic("comic", "漫画"),
        Audio("audio", "听书"),
    }

    private data class Entry(
        val moduleId: String,
        val moduleName: String,
        val media: ModuleMedia,
        val savedAt: Long,
    )

    private val lock = Any()
    private val records = ArrayList<Entry>()
    private var loaded = false
    private val playbackRefs = ConcurrentHashMap<String, String>()

    private fun prefs(): android.content.SharedPreferences =
        VpmRuntime.appContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        val raw = prefs().getString(KEY_RECORDS, "").orEmpty()
        if (raw.length > MAX_TOTAL_CHARS) {
            prefs().edit().remove(KEY_RECORDS).apply()
            return
        }
        if (raw.isBlank()) return
        runCatching {
            val array = JSONArray(raw)
            for (index in 0 until minOf(array.length(), MAX_RECORDS)) {
                val node = array.optJSONObject(index) ?: continue
                val moduleId = node.optString("moduleId")
                val media = decodeMedia(node.optJSONObject("media")) ?: continue
                if (moduleId.isBlank() || media.id.isBlank()) continue
                records.add(
                    Entry(
                        moduleId = moduleId,
                        moduleName = node.optString("moduleName"),
                        media = media,
                        savedAt = node.optLong("savedAt"),
                    ),
                )
            }
        }.onFailure { android.util.Log.w(TAG, "读取阅读推送缓存失败：${it.javaClass.simpleName}") }
    }

    private fun saveLocked(newEntry: Entry) {
        val serialized = StringBuilder("[")
        val kept = ArrayList<Entry>()
        for (entry in (listOf(newEntry) + records.filterNot { it.moduleId == newEntry.moduleId && it.media.id == newEntry.media.id }).take(MAX_RECORDS)) {
            val encoded = JSONObject()
                .put("moduleId", entry.moduleId)
                .put("moduleName", entry.moduleName)
                .put("savedAt", entry.savedAt)
                .put("media", encodeMedia(entry.media)).toString()
            if (serialized.length + encoded.length + 2 > MAX_TOTAL_CHARS) {
                require(kept.isNotEmpty()) { "阅读推送序列化后超过缓存限制" }
                break
            }
            if (kept.isNotEmpty()) serialized.append(',')
            serialized.append(encoded)
            kept.add(entry)
        }
        records.clear()
        records.addAll(kept)
        prefs().edit().putString(KEY_RECORDS, serialized.append(']').toString()).apply()
    }

    // ---- 推送入口 ----

    /** 可识别为阅读内容时保存并直接打开宿主阅读器；普通影视推送返回 false。 */
    fun open(
        moduleId: String,
        moduleName: String,
        media: ModuleMedia,
        opener: Context? = null,
    ): Boolean {
        val kinds = kindsOf(media)
        if (kinds.isEmpty()) return false
        val calculated = estimateChars(media)
        if (calculated > MAX_ARCHIVE_CHARS) {
            throw IllegalArgumentException("阅读推送内容超过 4M 字符限制")
        }
        val initial = kindOfStart(media) ?: kinds.first()
        synchronized(lock) {
            ensureLoadedLocked()
            saveLocked(Entry(moduleId, moduleName, media, System.currentTimeMillis()))
        }
        ReadingPushes.changed()
        val context = opener ?: VpmRuntime.appContext()
        val intent = Intent(context, VpmReaderActivity::class.java)
            .putExtra(VpmReaderActivity.EXTRA_MODULE, moduleId)
            .putExtra(VpmReaderActivity.EXTRA_MEDIA, media.id)
            .putExtra(VpmReaderActivity.EXTRA_KIND, initial.key)
        val lineIndex = media.lines.indexOfFirst { it.name == media.startLine }.coerceAtLeast(0)
        val episodeIndex = media.lines[lineIndex].episodes.indexOfFirst { it.id == media.startEpisode }
        if (episodeIndex >= 0) {
            intent.putExtra(VpmReaderActivity.EXTRA_CHAPTER, "vpm|||" + token(media.id, lineIndex, episodeIndex))
        }
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return true
    }

    fun source(moduleId: String, kind: Kind): ReadingSource {
        val name = synchronized(lock) {
            ensureLoadedLocked()
            records.firstOrNull { it.moduleId == moduleId && kind in kindsOf(it.media) }?.moduleName
        }.orEmpty().ifBlank { moduleId }
        return ReadingSource(
            key = sourceKey(moduleId, kind),
            name = name,
            api = "$API_PREFIX$moduleId/${kind.key}",
            ext = "tvbox",
        )
    }

    fun pushedSource(moduleId: String, kind: String): PushedSource? {
        val target = Kind.entries.firstOrNull { it.key == kind } ?: return null
        if (!VpmRuntime.isModuleEnabled(moduleId)) return null
        val source = source(moduleId, target)
        return PushedSource(source.key, source.name, source.api, source.ext)
    }

    fun sourceForKey(sourceKey: String): ReadingSource? {
        val meta = metadataForKey(sourceKey) ?: return null
        return source(meta.first, meta.second)
    }

    // ---- ReadingPushBridge ----

    override fun handles(api: String): Boolean = api.startsWith(API_PREFIX)

    override fun sources(kind: String): List<PushedSource> {
        val target = Kind.entries.firstOrNull { it.key == kind } ?: return emptyList()
        val modules = synchronized(lock) {
            ensureLoadedLocked()
            records.asSequence()
                .filter { target in kindsOf(it.media) }
                .sortedByDescending { it.savedAt }
                .map { it.moduleId to it.moduleName }
                .distinctBy { it.first }
                .toList()
        }
        return modules.mapNotNull { (moduleId, _) ->
            if (!VpmRuntime.isModuleEnabled(moduleId)) return@mapNotNull null
            val source = source(moduleId, target)
            PushedSource(source.key, source.name, source.api, source.ext)
        }
    }

    override fun request(api: String, query: String): String = response(api, query).toString()

    override fun closed(sourceKey: String, itemId: String, chapterId: String) {
        report(sourceKey, itemId, chapterId, -1, false, PlaybackSession.Event.STOP)
    }

    override fun opened(sourceKey: String, itemId: String, chapterId: String, position: Int) {
        report(sourceKey, itemId, chapterId, position, completed = false, event = PlaybackSession.Event.START)
    }

    override fun progress(
        sourceKey: String,
        itemId: String,
        chapterId: String,
        position: Int,
        completed: Boolean,
    ) {
        report(
            sourceKey, itemId, chapterId, position, completed,
            if (completed) PlaybackSession.Event.STOP else PlaybackSession.Event.PROGRESS,
        )
    }

    // ---- 标准 TVBox 五接口适配 ----

    private fun metaOfApi(api: String): Pair<String, Kind>? {
        if (!handles(api)) return null
        val rest = api.removePrefix(API_PREFIX).substringBefore('?')
        val module = rest.substringBefore('/', "")
        val kind = Kind.entries.firstOrNull { it.key == rest.substringAfter('/', "") } ?: return null
        if (module.isBlank()) return null
        return module to kind
    }

    private fun metadataForKey(sourceKey: String): Pair<String, Kind>? {
        val kind = Kind.entries.firstOrNull { sourceKey.endsWith("_${it.key}") } ?: return null
        val modules = synchronized(lock) {
            ensureLoadedLocked()
            records.map { it.moduleId }.distinct()
        }
        val module = modules.firstOrNull { sourceKey(it, kind) == sourceKey } ?: return null
        return module to kind
    }

    private fun entries(module: String, kind: Kind): List<Entry> = synchronized(lock) {
        ensureLoadedLocked()
        records.filter { it.moduleId == module && kind in kindsOf(it.media) }
            .sortedByDescending { it.savedAt }
    }

    private fun response(api: String, query: String): JSONObject {
        val (module, kind) = metaOfApi(api) ?: throw IllegalArgumentException("无效的 VPM 阅读源")
        check(VpmRuntime.isModuleEnabled(module)) { "阅读模块未启用" }
        val uri = Uri.parse("vpm-reading://local/?$query")
        val play = uri.getQueryParameter("play")
        if (play != null) return resolveChapter(module, kind, play)
        val all = entries(module, kind)
        val id = uri.getQueryParameter("ids") ?: uri.getQueryParameter("id")
        if (uri.getQueryParameter("ac") == "detail" || id != null) {
            val mediaId = id.orEmpty().substringBefore(',')
            val entry = all.firstOrNull { it.media.id == mediaId }
                ?: return JSONObject().put("list", JSONArray())
            return JSONObject().put("list", JSONArray().put(detailOf(module, kind, entry)))
        }
        val word = uri.getQueryParameter("wd")?.trim().orEmpty()
        val matched = if (word.isEmpty()) all else all.filter { entry ->
            entry.media.title.contains(word, ignoreCase = true) ||
                entry.media.description.contains(word, ignoreCase = true) ||
                entry.media.id.contains(word, ignoreCase = true)
        }
        val array = JSONArray()
        for (entry in matched) array.put(itemOf(module, kind, entry))
        return JSONObject()
            .put("class", JSONArray())
            .put("list", array)
            .put("page", 1)
            .put("pagecount", 1)
            .put("limit", matched.size)
            .put("total", matched.size)
    }

    private fun itemOf(module: String, kind: Kind, entry: Entry): JSONObject {
        val media = entry.media
        return JSONObject()
            .put("vod_id", media.id)
            .put("vod_name", media.title.ifBlank { "未命名${entry.moduleName.ifBlank { "作品" }}" })
            .put("vod_pic", media.poster)
            .put("vod_content", media.description)
            .put("vod_remarks", media.year.ifBlank { entry.moduleName })
            .put("sourceKey", sourceKey(module, kind))
    }

    private fun detailOf(module: String, kind: Kind, entry: Entry): JSONObject {
        val media = entry.media
        val node = itemOf(module, kind, entry)
        val chapters = ArrayList<String>()
        val singleKind = kindsOf(media).singleOrNull()
        var ordinal = 0
        for ((lineIndex, line) in media.lines.withIndex()) {
            for ((episodeIndex, episode) in line.episodes.withIndex()) {
                val actualKind = kindOfEpisode(episode) ?: singleKind
                if (actualKind != kind) continue
                val label = episode.label.ifBlank { "第 ${ordinal + 1} 章" }
                    .replace('$', ' ').replace('#', ' ').trim()
                val token = token(media.id, lineIndex, episodeIndex)
                chapters.add("$label$$token")
                ordinal++
            }
        }
        if (chapters.isNotEmpty()) {
            node.put("vod_play_from", "vpm")
            node.put("vod_play_url", chapters.joinToString("#"))
        }
        return node
    }

    private fun resolveChapter(module: String, kind: Kind, chapter: String): JSONObject {
        val token = chapter.substringAfter("|||")
        val payload = runCatching {
            JSONObject(String(android.util.Base64.decode(token, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP)))
        }.getOrNull() ?: throw IllegalArgumentException("VPM 阅读章节标识无效")
        val mediaId = payload.optString("m")
        val lineIndex = payload.optInt("l", -1)
        val episodeIndex = payload.optInt("e", -1)
        val entry = entries(module, kind).firstOrNull { it.media.id == mediaId }
            ?: throw IllegalStateException("阅读内容缓存不存在，请从模块重新打开")
        val media = entry.media
        val line = media.lines.getOrNull(lineIndex) ?: throw IllegalStateException("播放线路不存在")
        val episode = line.episodes.getOrNull(episodeIndex) ?: throw IllegalStateException("章节不存在")
        val result = if (episode.dynamic) {
            VpmMedia.resolveReading(module, media, line.name, episode)
        } else {
            JSONObject().put("url", episode.resource)
        }
        mergeOptions(result, episode)
        // Reading extensions consume a TVBox-shaped chapter result. The module
        // media resolver returns generic fields (url/mime/format/...), so adapt
        // its payload to the contracts those readers already understand.
        when (kind) {
            Kind.Novel -> {
                normalizeNovel(result, episode.label.ifBlank { line.name })
            }
            Kind.Comic -> {
                val images = result.optJSONArray("images")
                    ?: result.optJSONArray("pages")
                    ?: result.optJSONArray("pics")
                if (images != null) {
                    val list = ArrayList<String>()
                    for (i in 0 until images.length()) {
                        val value = images.optString(i).trim()
                        if (value.isNotBlank()) list.add(value)
                    }
                    if (list.isNotEmpty()) result.put("url", "pics://" + list.joinToString("&&"))
                } else if (result.optString("url").isBlank() && result.optString("image").isNotBlank()) {
                    result.put("url", "pics://" + result.optString("image"))
                }
            }
            Kind.Audio -> Unit
        }
        // Some resolvers echo their private resource after a backend failure.
        // Never feed that placeholder to a reader, cache or player.
        check(!result.optString("url").trim().startsWith("dlv://", ignoreCase = true)) {
            "模块未能加载章节，请重试或重新打开模块"
        }
        val ref = result.optString("modulePlayback").ifBlank { episodeOptions(episode).optString("modulePlayback") }
        if (ref.isNotBlank()) {
            val key = sourceKey(module, kind)
            playbackRefs[refKey(key, mediaId, "vpm|||$token")] = ref
            playbackRefs[refKey(key, mediaId, token)] = ref
        }
        return result
    }

    internal fun normalizeNovel(result: JSONObject, title: String) {
        val novel = result.optJSONObject("novel")
        val text = sequenceOf(novel?.opt("content"), result.opt("content"), result.opt("text"),
            result.opt("body"), result.opt("novel"), result.opt("url"), result.opt("data"))
            .filterIsInstance<String>().firstOrNull { it.isNotBlank() }?.trim() ?: return
        check(!text.startsWith("dlv://", ignoreCase = true)) {
            "模块未能加载正文，请重试或重新打开模块"
        }
        val url = when {
            text.startsWith("novel://") || text.startsWith("https://") || text.startsWith("http://") -> text
            else -> "novel://" + JSONObject()
                .put("title", novel?.optString("title")?.takeIf { it.isNotBlank() } ?: title)
                .put("content", text)
        }
        result.put("url", url)
    }

    private fun report(
        sourceKey: String,
        itemId: String,
        chapterId: String,
        position: Int,
        completed: Boolean,
        event: PlaybackSession.Event,
    ) {
        val (module, _) = metadataForKey(sourceKey) ?: return
        val ref = playbackRefs[refKey(sourceKey, itemId, chapterId)]
            ?: playbackRefs[refKey(sourceKey, itemId, chapterId.substringAfter("|||"))]
            ?: return
        VpmRuntime.reportModulePlayback(
            moduleId = module,
            sessionKey = sourceKey,
            itemId = itemId,
            reference = ref,
            positionMs = position.coerceIn(-1, 1000).toLong(),
            completed = completed,
            event = event,
        )
    }

    private fun refKey(sourceKey: String, itemId: String, chapterId: String): String =
        "$sourceKey\u0001$itemId\u0001$chapterId"

    private fun token(mediaId: String, lineIndex: Int, episodeIndex: Int): String =
        android.util.Base64.encodeToString(
            JSONObject().put("m", mediaId).put("l", lineIndex).put("e", episodeIndex).toString().toByteArray(Charsets.UTF_8),
            android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP,
        )

    // ---- 内容类型识别 ----

    private fun kindForFormat(value: String): Kind? = when (value.trim().lowercase()) {
        "novel", "book", "ebook", "txt", "小说", "小說", "书", "書" -> Kind.Novel
        "comic", "manga", "pics", "picture", "漫画", "漫畫", "画", "畫" -> Kind.Comic
        "audio", "audiobook", "listen", "听书", "聽書", "有声书", "有聲書" -> Kind.Audio
        else -> null
    }

    private fun episodeOptions(episode: ModuleEpisode): JSONObject =
        runCatching { JSONObject(episode.options.ifBlank { "{}" }) }.getOrDefault(JSONObject())

    private fun kindOfEpisode(episode: ModuleEpisode): Kind? {
        val explicit = episodeOptions(episode).optString("format")
        kindForFormat(explicit)?.let { return it }
        val resource = episode.resource.trim().lowercase()
        return when {
            resource.startsWith("dlv://novel/") || resource.startsWith("novel://") -> Kind.Novel
            resource.startsWith("dlv://comic/") || resource.startsWith("dlv://manga/") -> Kind.Comic
            resource.startsWith("dlv://audio/") || resource.startsWith("dlv://audiobook/") -> Kind.Audio
            else -> null
        }
    }

    private fun kindsOf(media: ModuleMedia): List<Kind> {
        val result = LinkedHashSet<Kind>()
        for (line in media.lines) for (episode in line.episodes) {
            kindOfEpisode(episode)?.let { result.add(it) }
        }
        return result.toList()
    }

    internal fun kindOfStart(media: ModuleMedia): Kind? {
        val line = media.lines.firstOrNull { it.name == media.startLine } ?: media.lines.firstOrNull()
            ?: return null
        val episode = line.episodes.firstOrNull { it.id == media.startEpisode }
            ?: line.episodes.firstOrNull() ?: return null
        return kindOfEpisode(episode)
    }

    private fun sourceKey(moduleId: String, kind: Kind): String =
        "vpm_read_${moduleId}_${kind.key}"

    private fun mergeOptions(result: JSONObject, episode: ModuleEpisode) {
        val options = episodeOptions(episode)
        val keys = options.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (!result.has(key)) result.put(key, options.opt(key))
        }
    }

    private fun estimateChars(media: ModuleMedia): Int {
        var total = media.id.length + media.title.length + media.poster.length +
            media.description.length + media.year.length
        for (line in media.lines) {
            total += line.name.length
            for (episode in line.episodes) {
                total += episode.id.length + episode.label.length + episode.resource.length + episode.options.length
            }
        }
        return total
    }

    // ---- 序列化 ----

    internal fun encodeMedia(media: ModuleMedia): JSONObject {
        val lines = JSONArray()
        for (line in media.lines) {
            val episodes = JSONArray()
            for (episode in line.episodes) {
                episodes.put(
                    JSONObject()
                        .put("id", episode.id)
                        .put("label", episode.label)
                        .put("resource", episode.resource)
                        .put("options", episode.options)
                        .put("dynamic", episode.dynamic),
                )
            }
            lines.put(JSONObject().put("name", line.name).put("episodes", episodes))
        }
        return JSONObject()
            .put("id", media.id)
            .put("title", media.title)
            .put("poster", media.poster)
            .put("description", media.description)
            .put("year", media.year)
            .put("startLine", media.startLine)
            .put("startEpisode", media.startEpisode)
            .put("lines", lines)
    }

    internal fun decodeMedia(node: JSONObject?): ModuleMedia? {
        if (node == null) return null
        val id = node.optString("id")
        if (id.isBlank()) return null
        val builder = ModuleMedia.builder()
            .id(id)
            .title(node.optString("title"))
            .poster(node.optString("poster"))
            .description(node.optString("description"))
            .year(node.optString("year"))
        val lines = node.optJSONArray("lines") ?: JSONArray()
        for (lineIndex in 0 until lines.length()) {
            val lineNode = lines.optJSONObject(lineIndex) ?: continue
            val lineBuilder = ModuleLine.builder(lineNode.optString("name"))
            val episodes = lineNode.optJSONArray("episodes") ?: JSONArray()
            for (episodeIndex in 0 until episodes.length()) {
                val episodeNode = episodes.optJSONObject(episodeIndex) ?: continue
                val episodeId = episodeNode.optString("id")
                val label = episodeNode.optString("label")
                val resource = episodeNode.optString("resource")
                var episode = if (episodeNode.optBoolean("dynamic", false)) {
                    ModuleEpisode.dynamic(episodeId, label, resource)
                } else {
                    ModuleEpisode.direct(episodeId, label, resource)
                }
                val options = runCatching { JSONObject(episodeNode.optString("options", "{}")) }.getOrNull()
                // ModuleEpisode.options returns an immutable copy; dropping the
                // result loses format=comic/audio and misroutes restored media.
                if (options != null && options.length() > 0) episode = episode.options(options)
                lineBuilder.addEpisode(episode)
            }
            val built = lineBuilder.build()
            if (built.episodes.isNotEmpty()) builder.addLine(built)
        }
        val startLine = node.optString("startLine")
        val startEpisode = node.optString("startEpisode")
        if (startLine.isNotBlank() && startEpisode.isNotBlank()) builder.start(startLine, startEpisode)
        return builder.build().takeIf { it.lines.isNotEmpty() }
    }
}
