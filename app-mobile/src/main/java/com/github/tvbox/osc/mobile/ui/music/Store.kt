package com.github.tvbox.osc.mobile.ui.music

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** 音源脚本存应用私有目录 files/music_plugin/，索引 index.json。 */
internal object Store {
    private fun dir(context: Context): File =
        File(context.filesDir, "music_plugin").apply { mkdirs() }

    /**
     * 音源专用外部文件夹 Yingshiche/music_sources，与 py/js 站源的
     * Yingshiche/peekpro_sources 分开。不存在自动创建（无文件访问权限时静默失败，
     * 授权后再建）。刷新只把这里的 .js 新增导入私有目录；文件夹里删文件
     * 不影响已导入音源，已导入的也不会被刷新删掉或换掉当前音源。
     */
    fun externalMusicDir(): File =
        File(Environment.getExternalStorageDirectory(), "Yingshiche/music_sources").apply {
            if (!exists()) mkdirs()
        }

    private fun indexFile(context: Context) = File(dir(context), "index.json")
    private fun scriptFile(context: Context, id: String) = File(dir(context), "$id.js")
    private fun prefs(context: Context) =
        context.getSharedPreferences("music.plugin", Context.MODE_PRIVATE)

    fun load(context: Context): List<LxSourceFile> {
        val f = indexFile(context)
        if (!f.isFile) return emptyList()
        return try {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id")
                if (id.isBlank() || !scriptFile(context, id).isFile) return@mapNotNull null
                val platforms = mutableListOf<String>()
                o.optJSONArray("platforms")?.let { p ->
                    for (j in 0 until p.length()) platforms.add(p.optString(j))
                }
                LxSourceFile(
                    id = id,
                    name = o.optString("name", id),
                    version = o.optString("version"),
                    author = o.optString("author"),
                    origin = o.optString("origin"),
                    platforms = platforms,
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveIndex(context: Context, sources: List<LxSourceFile>) {
        val arr = JSONArray()
        for (s in sources) {
            arr.put(
                JSONObject()
                    .put("id", s.id).put("name", s.name).put("version", s.version)
                    .put("author", s.author).put("origin", s.origin)
                    .put("platforms", JSONArray(s.platforms))
            )
        }
        indexFile(context).writeText(arr.toString())
    }

    fun script(context: Context, id: String): String? =
        scriptFile(context, id).takeIf { it.isFile }?.readText()

    /** 同内容脚本的稳定 ID，批量导入用它提前识别重复文件。 */
    fun idFor(script: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(script.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }.take(16)
        return "src_$digest"
    }

    /** 导入脚本，返回更新后的列表与新条目。同名同内容覆盖。 */
    fun add(context: Context, script: String, origin: String): Pair<List<LxSourceFile>, LxSourceFile> {
        val header = parseScriptHeader(script)
        val entry = LxSourceFile(
            id = idFor(script),
            name = header["name"]?.ifBlank { null } ?: "未命名音源",
            version = header["version"] ?: "",
            author = header["author"] ?: "",
            origin = origin,
        )
        scriptFile(context, entry.id).writeText(script)
        val list = load(context).filter { it.id != entry.id } + entry
        saveIndex(context, list)
        return list to entry
    }

    fun updatePlatforms(context: Context, id: String, platforms: List<String>): List<LxSourceFile> {
        val list = load(context).map { if (it.id == id) it.copy(platforms = platforms) else it }
        saveIndex(context, list)
        return list
    }

    fun remove(context: Context, id: String): List<LxSourceFile> {
        scriptFile(context, id).delete()
        val list = load(context).filter { it.id != id }
        saveIndex(context, list)
        if (currentId(context) == id) setCurrentId(context, list.firstOrNull()?.id)
        return list
    }

    fun currentId(context: Context): String? = prefs(context).getString("current", null)
    fun setCurrentId(context: Context, id: String?) {
        prefs(context).edit().putString("current", id).apply()
    }

    fun quality(context: Context): String = prefs(context).getString("quality", "flac") ?: "flac"
    fun bool(context: Context, key: String, def: Boolean): Boolean = prefs(context).getBoolean(key, def)
    fun setBool(context: Context, key: String, v: Boolean) { prefs(context).edit().putBoolean(key, v).apply() }
    fun int(context: Context, key: String, def: Int): Int = prefs(context).getInt(key, def)
    fun setInt(context: Context, key: String, v: Int) { prefs(context).edit().putInt(key, v).apply() }
    fun setQuality(context: Context, q: String) {
        prefs(context).edit().putString("quality", q).apply()
    }
    fun favorites(context: Context): List<Song> {
        return try {
            val arr = JSONArray(prefs(context).getString("favorites", "[]") ?: "[]")
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                Song(o.optString("source"), o.optString("songmid"), o.optString("name"),
                    o.optString("singer"), o.optString("albumName"), o.optString("albumId"),
                    o.optInt("intervalSec"), o.optString("img"), o.optString("hash"),
                    o.optString("copyrightId"), o.optString("lrcUrl"), o.optBoolean("isVip"))
            }.filter { it.songmid.isNotBlank() && it.name.isNotBlank() }
        } catch (e: Exception) { emptyList() }
    }
    fun saveFavorites(context: Context, list: List<Song>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("source", it.source).put("songmid", it.songmid)
            .put("name", it.name).put("singer", it.singer).put("albumName", it.albumName)
            .put("albumId", it.albumId).put("intervalSec", it.intervalSec).put("img", it.img).put("hash", it.hash)
            .put("copyrightId", it.copyrightId).put("lrcUrl", it.lrcUrl).put("isVip", it.isVip)) }
        prefs(context).edit().putString("favorites", arr.toString()).apply()
    }
}
