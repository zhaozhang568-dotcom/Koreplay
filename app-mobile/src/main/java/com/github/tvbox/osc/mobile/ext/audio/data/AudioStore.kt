package com.github.tvbox.osc.mobile.ext.audio.data

import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.ReadingSites
import com.github.tvbox.osc.mobile.reading.data.site.SpecialKind
import com.orhanobut.hawk.Hawk
import org.json.JSONArray
import org.json.JSONObject

/** 听书记录（一本一条） */
data class AudioProgress(
    val sourceKey: String,
    val item: ReadingItem,
    val chapterIndex: Int,
    val chapterName: String,
    val positionMs: Long,
    val updatedAt: Long,
) {
    val hint: String
        get() {
            val total = (positionMs / 1000).toInt()
            val time = "%d:%02d".format(total / 60, total % 60)
            return (chapterName.ifBlank { "第 ${chapterIndex + 1} 章" }) + " · " + time
        }
}

/** 听书扩展的本地存储（Hawk，键前缀 `audio_`）：书架、收听记录、当前源、倍速 */
object AudioStore {

    private const val KEY_SHELF = "audio_shelf_v1"
    private const val KEY_PROGRESS = "audio_progress_v1"
    private const val KEY_SELECTED = "audio_selected_source"
    private const val KEY_SPEED = "audio_speed"
    private const val KEY_FLOAT_X = "audio_float_x"
    private const val KEY_FLOAT_Y = "audio_float_y"
    private const val KEY_NAMES = "audio_names_v1"


    /** 当前接口下自动识别和手动归类的站源。 */
    fun sources(): List<ReadingSource> = ReadingSites.all(SpecialKind.Audio)

    fun selectedSource(list: List<ReadingSource> = sources()): ReadingSource? {
        val key = read(KEY_SELECTED)
        return list.firstOrNull { it.key == key } ?: list.firstOrNull()
    }

    fun selectSource(source: ReadingSource) = write(KEY_SELECTED, source.key)

    // ---------------- 书架 ----------------

    fun shelf(): List<ReadingItem> = runCatching {
        val raw = read(KEY_SHELF).ifBlank { return emptyList() }
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { i -> array.optJSONObject(i)?.let(::itemOf) }
    }.getOrDefault(emptyList())

    fun onShelf(sourceKey: String, id: String): Boolean =
        shelf().any { it.sourceKey == sourceKey && it.id == id }

    fun toggleShelf(item: ReadingItem): Boolean {
        val list = shelf().toMutableList()
        val exists = list.any { it.sourceKey == item.sourceKey && it.id == item.id }
        if (exists) list.removeAll { it.sourceKey == item.sourceKey && it.id == item.id } else list.add(0, item)
        val array = JSONArray()
        list.take(200).forEach { array.put(itemJson(it)) }
        write(KEY_SHELF, array.toString())
        return !exists
    }

    // ---------------- 收听记录 ----------------

    fun progressList(): List<AudioProgress> = runCatching {
        val raw = read(KEY_PROGRESS).ifBlank { return emptyList() }
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val item = o.optJSONObject("item")?.let(::itemOf) ?: return@mapNotNull null
            AudioProgress(
                sourceKey = o.optString("sourceKey"),
                item = item,
                chapterIndex = o.optInt("chapterIndex"),
                chapterName = o.optString("chapterName"),
                positionMs = o.optLong("positionMs"),
                updatedAt = o.optLong("updatedAt"),
            )
        }.sortedByDescending { it.updatedAt }
    }.getOrDefault(emptyList())

    fun progress(sourceKey: String, id: String): AudioProgress? =
        progressList().firstOrNull { it.sourceKey == sourceKey && it.item.id == id }

    fun saveProgress(
        item: ReadingItem,
        chapterIndex: Int,
        chapterName: String,
        positionMs: Long,
    ) {
        val list = progressList().toMutableList()
        list.removeAll { it.item.id == item.id && it.sourceKey == item.sourceKey }
        list.add(
            0,
            AudioProgress(
                sourceKey = item.sourceKey,
                item = item,
                chapterIndex = chapterIndex,
                chapterName = chapterName,
                positionMs = positionMs.coerceAtLeast(0),
                updatedAt = System.currentTimeMillis(),
            ),
        )
        val array = JSONArray()
        list.take(200).forEach { p ->
            array.put(
                JSONObject()
                    .put("sourceKey", p.sourceKey)
                    .put("chapterIndex", p.chapterIndex)
                    .put("chapterName", p.chapterName)
                    .put("positionMs", p.positionMs)
                    .put("updatedAt", p.updatedAt)
                    .put("item", itemJson(p.item)),
            )
        }
        write(KEY_PROGRESS, array.toString())
    }

    fun removeProgress(sourceKey: String, id: String) {
        val rest = progressList().filterNot { it.sourceKey == sourceKey && it.item.id == id }
        val array = JSONArray()
        rest.forEach { p ->
            array.put(
                JSONObject()
                    .put("sourceKey", p.sourceKey)
                    .put("chapterIndex", p.chapterIndex)
                    .put("chapterName", p.chapterName)
                    .put("positionMs", p.positionMs)
                    .put("updatedAt", p.updatedAt)
                    .put("item", itemJson(p.item)),
            )
        }
        write(KEY_PROGRESS, array.toString())
    }

    // ---------------- 倍速 ----------------

    val SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

    fun speed(): Float {
        val value = read(KEY_SPEED).toFloatOrNull() ?: 1.0f
        return if (SPEEDS.any { kotlin.math.abs(it - value) < 0.01f }) value else 1.0f
    }

    fun setSpeed(value: Float) = write(KEY_SPEED, value.toString())

    // ---------------- 悬浮播放条位置 ----------------

    /** 悬浮条位置（0~1 的比例），拖动后记住，下次还停在那儿 */
    fun floatX(): Float = read(KEY_FLOAT_X).toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f

    fun floatY(): Float = read(KEY_FLOAT_Y).toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f

    fun setFloatPos(x: Float, y: Float) {
        write(KEY_FLOAT_X, x.coerceIn(0f, 1f).toString())
        write(KEY_FLOAT_Y, y.coerceIn(0f, 1f).toString())
    }

    /** 补封面：详情页/书架/进度里存过的话，列表数据缺封面时用它们兜底 */
    fun coverOf(sourceKey: String, id: String): String {
        val fromShelf = runCatching { shelf().firstOrNull { it.id == id }?.cover.orEmpty() }.getOrDefault("")
        if (fromShelf.isNotBlank()) return fromShelf
        return runCatching { progress(sourceKey, id)?.item?.cover.orEmpty() }.getOrDefault("")
    }

    /**
     * 补书名。
     *
     * 有些听书源（酷我听书就是）详情接口只回播放列表，`vod_name` 是空或是那条抓取 URL，
     * 一路传到播放页就变成「未知书名」。这里按「调用方给的 > 书架 > 收听记录 > 之前记住的」
     * 顺序挑一个像书名的，挑到就写进缓存，顺手把书架/进度里的 URL 名修好。
     */
    fun resolveName(sourceKey: String, id: String, incoming: String = ""): String {
        val candidates = listOf(
            incoming,
            runCatching { shelf().firstOrNull { it.id == id }?.name.orEmpty() }.getOrDefault(""),
            runCatching { progress(sourceKey, id)?.item?.name.orEmpty() }.getOrDefault(""),
            nameCache()[keyOf(sourceKey, id)].orEmpty(),
        )
        val picked = candidates.firstOrNull { looksLikeTitle(it) }
        if (picked != null) rememberName(sourceKey, id, picked)
        return picked ?: candidates.firstOrNull { it.isNotBlank() }.orEmpty()
    }

    /** 书名像不像书名：非空、不是 http 链接、不是一串 id */
    fun looksLikeTitle(raw: String): Boolean {
        val text = raw.trim()
        if (text.isEmpty()) return false
        if (text.startsWith("http://", true) || text.startsWith("https://", true)) return false
        if (text.length > 60) return false
        return true
    }

    /** 记住一个好书名，并修掉书架/进度里存的 URL 名 */
    fun rememberName(sourceKey: String, id: String, name: String) {
        if (!looksLikeTitle(name)) return
        runCatching {
            val cache = nameCache().toMutableMap()
            if (cache[keyOf(sourceKey, id)] != name) {
                cache[keyOf(sourceKey, id)] = name
                val obj = JSONObject()
                cache.forEach { (key, value) -> obj.put(key, value) }
                write(KEY_NAMES, obj.toString())
            }
        }
        runCatching {
            val list = shelf()
            if (list.any { it.id == id && !looksLikeTitle(it.name) }) {
                val fixed = list.map { if (it.id == id && !looksLikeTitle(it.name)) it.copy(name = name) else it }
                val array = JSONArray()
                fixed.forEach { array.put(itemJson(it)) }
                write(KEY_SHELF, array.toString())
            }
        }
        runCatching {
            val record = progress(sourceKey, id) ?: return@runCatching
            if (!looksLikeTitle(record.item.name)) {
                saveProgress(
                    item = record.item.copy(name = name),
                    chapterIndex = record.chapterIndex,
                    chapterName = record.chapterName,
                    positionMs = record.positionMs,
                )
            }
        }
    }

    private fun keyOf(sourceKey: String, id: String): String = sourceKey + "|" + id

    private fun nameCache(): Map<String, String> = runCatching {
        val raw = read(KEY_NAMES).ifBlank { return emptyMap() }
        val obj = JSONObject(raw)
        obj.keys().asSequence().associateWith { obj.optString(it) }
    }.getOrDefault(emptyMap())

    // ---------------- JSON 工具 ----------------

    private fun itemJson(item: ReadingItem): JSONObject = JSONObject()
        .put("id", item.id)
        .put("name", item.name)
        .put("cover", item.cover)
        .put("remarks", item.remarks)
        .put("author", item.author)
        .put("intro", item.intro)
        .put("sourceKey", item.sourceKey)

    private fun itemOf(o: JSONObject): ReadingItem? {
        val id = o.optString("id")
        val name = o.optString("name")
        if (id.isBlank() || name.isBlank()) return null
        return ReadingItem(
            id = id,
            name = name,
            cover = o.optString("cover"),
            remarks = o.optString("remarks"),
            author = o.optString("author"),
            intro = o.optString("intro"),
            sourceKey = o.optString("sourceKey"),
        )
    }

    private fun read(key: String): String = runCatching { Hawk.get<String>(key, "") ?: "" }.getOrDefault("")

    private fun write(key: String, value: String) {
        runCatching { Hawk.put(key, value) }
    }
}
