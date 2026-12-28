package com.github.tvbox.osc.mobile.ext.novel.data

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.github.tvbox.osc.mobile.reading.data.ReadingItem
import com.github.tvbox.osc.mobile.reading.data.ReadingSource
import com.github.tvbox.osc.mobile.reading.data.site.ReadingSites
import com.github.tvbox.osc.mobile.reading.data.site.SpecialKind
import com.orhanobut.hawk.Hawk
import org.json.JSONArray
import org.json.JSONObject

/** 阅读记录（一本书一条） */
data class NovelProgress(
    val sourceKey: String,
    val item: ReadingItem,
    val chapterId: String,
    val chapterName: String,
    val chapterIndex: Int,
    /** 章节内滚动位置，0~1000 的比例 */
    val offset: Int,
    val updatedAt: Long,
) {
    val hint: String get() = (chapterName.ifBlank { "第 ${chapterIndex + 1} 章" }) + " · " + (offset / 10) + "%"
}

enum class NovelFont(val key: String, val label: String) {
    System("system", "系统"),
    Serif("serif", "宋体"),
    Sans("sans", "黑体"),
    Mono("mono", "等宽"),
    ;

    val family: FontFamily
        get() = when (this) {
            System -> FontFamily.Default
            Serif -> FontFamily.Serif
            Sans -> FontFamily.SansSerif
            Mono -> FontFamily.Monospace
        }

    companion object {
        fun of(key: String): NovelFont = entries.firstOrNull { it.key == key } ?: System
    }
}

enum class NovelTheme(val key: String, val label: String, val bg: Color, val fg: Color, val accent: Color) {
    Paper("paper", "米黄", Color(0xFFF6EFE0), Color(0xFF2E261D), Color(0xFFA85B32)),
    White("white", "素白", Color(0xFFFAFAFC), Color(0xFF1E2026), Color(0xFF2E5C8A)),
    Green("green", "护眼", Color(0xFFD6EBD6), Color(0xFF1D2D1E), Color(0xFF28664B)),
    Sepia("sepia", "羊皮", Color(0xFFEBE0CB), Color(0xFF35291B), Color(0xFF8F5528)),
    Night("night", "墨夜", Color(0xFF121316), Color(0xFFC5C7CF), Color(0xFFE2B583)),
    Slate("slate", "静蓝", Color(0xFF141B26), Color(0xFFBCC7DA), Color(0xFF8FB4E8)),
    ;

    val isNight: Boolean get() = this == Night || this == Slate

    companion object {
        fun of(key: String): NovelTheme = entries.firstOrNull { it.key == key } ?: Paper
    }
}

/** 用户自己导进来的字体（本地 .ttf/.otf，或从网址下载的） */
data class NovelCustomFont(val name: String, val path: String)

/** 背景图的铺放方式 */
enum class NovelBgFit(val key: String, val label: String) {
    Cover("cover", "铺满"),
    Fit("fit", "适应"),
    Fill("fill", "拉伸"),
    ;

    val contentScale: androidx.compose.ui.layout.ContentScale
        get() = when (this) {
            Cover -> androidx.compose.ui.layout.ContentScale.Crop
            Fit -> androidx.compose.ui.layout.ContentScale.Fit
            Fill -> androidx.compose.ui.layout.ContentScale.FillBounds
        }

    companion object {
        fun of(key: String): NovelBgFit = entries.firstOrNull { it.key == key } ?: Cover
    }
}

/** 小说翻页模式：仿真 3D 卷页 / 覆盖滑动 / 左右平移 / 上下滚动 */
enum class NovelFlipMode(val key: String, val label: String) {
    Simulation("simulation", "仿真"),
    Cover("cover", "覆盖"),
    Slide("slide", "平移"),
    Scroll("scroll", "滚动"),
    ;

    val isPaged: Boolean get() = this != Scroll

    companion object {
        fun of(key: String): NovelFlipMode = entries.firstOrNull { it.key == key } ?: Simulation
    }
}

/** 字体 key ↔ Compose FontFamily：内置 4 种 + `custom:<绝对路径>` */
object NovelFontFamily {

    fun isCustom(key: String): Boolean = key.startsWith("custom:")

    fun customPath(key: String): String = key.removePrefix("custom:")

    fun of(key: String): FontFamily {
        if (isCustom(key)) {
            val path = customPath(key)
            val file = java.io.File(path)
            if (file.isFile && file.length() > 0L) {
                runCatching {
                    return FontFamily(androidx.compose.ui.text.font.Font(file))
                }
            }
            return FontFamily.Default
        }
        return NovelFont.of(key).family
    }
}

/**
 * 小说扩展的本地存储（Hawk，键前缀 `novel_`）：
 * 书架、阅读记录、当前源、字号 / 行距 / 字体 / 背景。
 */
object NovelStore {

    private const val KEY_SHELF = "novel_shelf_v1"
    private const val KEY_PROGRESS = "novel_progress_v1"
    private const val KEY_SELECTED = "novel_selected_source"
    private const val KEY_FONT_SIZE = "novel_font_size"
    private const val KEY_LINE_HEIGHT = "novel_line_height"
    private const val KEY_FONT = "novel_font"
    private const val KEY_THEME = "novel_theme"
    private const val KEY_BG_IMAGE = "novel_bg_image"
    private const val KEY_BG_ALPHA = "novel_bg_alpha"
    private const val KEY_BG_FIT = "novel_bg_fit"
    private const val KEY_FONT_KEY = "novel_font_key"
    private const val KEY_FONTS = "novel_custom_fonts_v1"
    private const val KEY_FLIP_MODE = "novel_flip_mode"
    private const val KEY_TTS_ENGINE = "novel_tts_engine"
    private const val KEY_TTS_SPEED = "novel_tts_speed"

    // ---------------- 源 ----------------

    /** 当前接口下自动识别和手动归类的站源。 */
    fun sources(): List<ReadingSource> = ReadingSites.all(SpecialKind.Novel)

    fun selectedSource(list: List<ReadingSource> = sources()): ReadingSource? {
        val key = read(KEY_SELECTED)
        return list.firstOrNull { it.key == key } ?: list.firstOrNull()
    }

    fun selectedKey(): String = read(KEY_SELECTED)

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

    // ---------------- 阅读记录 ----------------

    fun progressList(): List<NovelProgress> = runCatching {
        val raw = read(KEY_PROGRESS).ifBlank { return emptyList() }
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val item = o.optJSONObject("item")?.let(::itemOf) ?: return@mapNotNull null
            NovelProgress(
                sourceKey = o.optString("sourceKey"),
                item = item,
                chapterId = o.optString("chapterId"),
                chapterName = o.optString("chapterName"),
                chapterIndex = o.optInt("chapterIndex"),
                offset = o.optInt("offset"),
                updatedAt = o.optLong("updatedAt"),
            )
        }.sortedByDescending { it.updatedAt }
    }.getOrDefault(emptyList())

    fun progress(sourceKey: String, id: String): NovelProgress? =
        progressList().firstOrNull { it.sourceKey == sourceKey && it.item.id == id }

    fun saveProgress(
        item: ReadingItem,
        chapterId: String,
        chapterName: String,
        chapterIndex: Int,
        offset: Int,
    ) {
        val list = progressList().toMutableList()
        list.removeAll { it.item.id == item.id && it.sourceKey == item.sourceKey }
        list.add(
            0,
            NovelProgress(
                sourceKey = item.sourceKey,
                item = item,
                chapterId = chapterId,
                chapterName = chapterName,
                chapterIndex = chapterIndex,
                offset = offset.coerceIn(0, 1000),
                updatedAt = System.currentTimeMillis(),
            ),
        )
        val array = JSONArray()
        list.take(200).forEach { p ->
            array.put(
                JSONObject()
                    .put("sourceKey", p.sourceKey)
                    .put("chapterId", p.chapterId)
                    .put("chapterName", p.chapterName)
                    .put("chapterIndex", p.chapterIndex)
                    .put("offset", p.offset)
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
                    .put("chapterId", p.chapterId)
                    .put("chapterName", p.chapterName)
                    .put("chapterIndex", p.chapterIndex)
                    .put("offset", p.offset)
                    .put("updatedAt", p.updatedAt)
                    .put("item", itemJson(p.item)),
            )
        }
        write(KEY_PROGRESS, array.toString())
    }

    // ---------------- 阅读排版 ----------------

    fun fontSize(): Int = read(KEY_FONT_SIZE).toIntOrNull()?.coerceIn(13, 34) ?: 19

    fun setFontSize(value: Int) = write(KEY_FONT_SIZE, value.coerceIn(13, 34).toString())

    fun lineHeight(): Float = read(KEY_LINE_HEIGHT).toFloatOrNull()?.coerceIn(1.2f, 2.4f) ?: 1.7f

    fun setLineHeight(value: Float) = write(KEY_LINE_HEIGHT, "%.1f".format(value.coerceIn(1.2f, 2.4f)))

    fun font(): NovelFont = NovelFont.of(read(KEY_FONT))

    fun setFont(font: NovelFont) = write(KEY_FONT, font.key)

    fun theme(): NovelTheme = NovelTheme.of(read(KEY_THEME))

    fun setTheme(theme: NovelTheme) = write(KEY_THEME, theme.key)

    fun flipMode(): NovelFlipMode = NovelFlipMode.of(read(KEY_FLIP_MODE))

    fun setFlipMode(mode: NovelFlipMode) = write(KEY_FLIP_MODE, mode.key)

    /** 自选背景图（应用私有目录里的文件路径）；空串表示用主题纯色 */
    fun bgImage(): String = read(KEY_BG_IMAGE)

    fun setBgImage(uri: String) = write(KEY_BG_IMAGE, uri)

    fun clearBgImage() = write(KEY_BG_IMAGE, "")

    /** 背景图上面的主题蒙层强度：0 = 图全露出来，1 = 等于纯色背景（图看不见） */
    fun bgAlpha(): Float = read(KEY_BG_ALPHA).toFloatOrNull()?.coerceIn(0f, 1f) ?: 0.42f

    fun setBgAlpha(value: Float) = write(KEY_BG_ALPHA, "%.2f".format(value.coerceIn(0f, 1f)))

    fun bgFit(): NovelBgFit = NovelBgFit.of(read(KEY_BG_FIT))

    fun setBgFit(fit: NovelBgFit) = write(KEY_BG_FIT, fit.key)

    // ---------------- 自定义字体 ----------------

    fun customFonts(): List<NovelCustomFont> = runCatching {
        val raw = read(KEY_FONTS).ifBlank { return emptyList() }
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val o = array.optJSONObject(index) ?: return@mapNotNull null
            val name = o.optString("name")
            val path = o.optString("path")
            if (path.isBlank() || !java.io.File(path).exists()) null else NovelCustomFont(name.ifBlank { "自定义" }, path)
        }
    }.getOrDefault(emptyList())

    fun addCustomFont(name: String, path: String) {
        val list = customFonts().toMutableList()
        list.removeAll { it.path == path }
        list.add(0, NovelCustomFont(name.ifBlank { "自定义字体" }, path))
        val array = JSONArray()
        list.take(20).forEach { font -> array.put(JSONObject().put("name", font.name).put("path", font.path)) }
        write(KEY_FONTS, array.toString())
    }

    fun removeCustomFont(path: String) {
        val rest = customFonts().filterNot { it.path == path }
        val array = JSONArray()
        rest.forEach { font -> array.put(JSONObject().put("name", font.name).put("path", font.path)) }
        write(KEY_FONTS, array.toString())
        runCatching { java.io.File(path).delete() }
        if (NovelFontFamily.customPath(fontKey()) == path) setFontKey(NovelFont.System.key)
    }

    /** 字体选择：内置字体用枚举 key，自定义字体存 `custom:<路径>` */
    fun fontKey(): String {
        val old = read(KEY_FONT)
        if (old.isNotBlank()) return old
        return NovelFont.of(read(KEY_FONT_KEY)).key
    }

    fun setFontKey(key: String) {
        write(KEY_FONT_KEY, key)
        // 兼容旧键，免得老版本读不到
        write(KEY_FONT, key)
    }

    // ---------------- 听书（系统 TTS） ----------------

    /** 指定的语音引擎包名；空串 = 跟系统默认走 */
    fun ttsEngine(): String = read(KEY_TTS_ENGINE)

    fun setTtsEngine(pkg: String) = write(KEY_TTS_ENGINE, pkg)

    fun ttsSpeed(): Float = read(KEY_TTS_SPEED).toFloatOrNull()?.coerceIn(0.5f, 2.0f) ?: 1.0f

    fun setTtsSpeed(value: Float) = write(KEY_TTS_SPEED, "%.2f".format(value.coerceIn(0.5f, 2.0f)))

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
