package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * 自定义徽章包（播放设置 → 徽章包 → 添加徽章包）。
 * 徽章包是轻量资源包，不是代码插件，不执行包内任何代码。
 *
 * 支持三种导入：
 * 1. zip 包：内含 manifest.json + 图标文件（png/webp/jpg/svg）。
 *    manifest 格式：
 *    {
 *      "name": "我的徽章包", "description": "说明", "author": "作者",
 *      "badges": [
 *        {"key": "4k", "name": "4K", "icon": "icons/4k.png"},
 *        {"key": "tencent", "name": "腾讯视频", "icon": "icons/tencent.png"}
 *      ]
 *    }
 *    key/name 与规格（4K/1080P/HDR/Dolby Vision/HEVC/Dolby Atmos…）或平台
 *    （腾讯视频/爱奇艺/优酷/芒果TV/哔哩哔哩/Netflix…）对上就用图标绘制，
 *    对不上/缺图回退文字徽章。也可给条目加 "pattern" 正则，按徽章文字匹配。
 * 2. Nuvio json 包：{groups:[...], filters:[{name,pattern,imageURL,tagColor,...}]}
 *    imageURL 为远程图标直链（也支持 data:image base64），pattern 按徽章文字匹配。
 * 3. 粘贴链接：http(s) 直链下载 zip 或 json 后自动识别导入。
 *
 * 导入后存应用私有目录 files/badge_packs/<id>/，可选可删；
 * 删除正在用的包自动回退内置彩色包。
 */
internal data class BadgePackEntry(
    val key: String,
    val name: String,
    /** 本地图标文件；远程图标时为 null，用 imageUrl */
    val iconFile: File?,
    val imageUrl: String?,
    val pattern: String?,
    val colorHex: String?,
    val textColorHex: String?,
    val borderColorHex: String?,
)

internal data class BadgePack(
    val id: String,
    val name: String,
    val description: String,
    val source: String,
    val entries: List<BadgePackEntry>,
) {
    /** 按徽章文字找包内条目：先 key/name 精确（归一化+别名），再 pattern 正则 */
    fun find(label: String): BadgePackEntry? {
        val norm = normalizeBadgeKey(label)
        entries.firstOrNull { normalizeBadgeKey(it.key) == norm || normalizeBadgeKey(it.name) == norm }
            ?.let { return it }
        val aliases = BADGE_ALIASES[norm].orEmpty()
        if (aliases.isNotEmpty()) {
            entries.firstOrNull {
                normalizeBadgeKey(it.key) in aliases || normalizeBadgeKey(it.name) in aliases
            }?.let { return it }
        }
        return entries.firstOrNull { entry ->
            val p = entry.pattern ?: return@firstOrNull false
            runCatching { Regex(p).containsMatchIn(label) }.getOrDefault(false)
        }
    }
}

internal data class BadgePackInfo(
    val id: String,
    val name: String,
    val description: String,
    val source: String,
    val count: Int,
)

internal object BadgePacks {
    private const val MAX_PACK_BYTES = 30L * 1024 * 1024
    private const val MAX_ENTRIES = 3000
    private const val MAX_ENTRY_BYTES = 5L * 1024 * 1024

    /** 导入/删除后自增，驱动设置页与播放器刷新 */
    val revision = mutableIntStateOf(0)

    private fun root(context: Context) = File(context.filesDir, "badge_packs")

    fun list(context: Context): List<BadgePackInfo> {
        val dirs = root(context).listFiles { f -> f.isDirectory } ?: return emptyList()
        return dirs.mapNotNull { dir ->
            val meta = runCatching {
                JSONObject(File(dir, "pack.json").readText())
            }.getOrNull() ?: return@mapNotNull null
            BadgePackInfo(
                id = dir.name,
                name = meta.optString("name").ifBlank { dir.name },
                description = meta.optString("description"),
                source = meta.optString("source"),
                count = meta.optInt("count"),
            )
        }.sortedBy { it.name }
    }

    fun load(context: Context, id: String): BadgePack? {
        if (id.isBlank()) return null
        val dir = File(root(context), id)
        val metaFile = File(dir, "pack.json")
        if (!metaFile.isFile) return null
        return runCatching {
            val meta = JSONObject(metaFile.readText())
            val arr = meta.optJSONArray("entries") ?: JSONArray()
            val entries = (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val icon = o.optString("icon").takeIf { it.isNotBlank() }
                    ?.let { File(dir, it) }?.takeIf { it.isFile }
                BadgePackEntry(
                    key = o.optString("key"),
                    name = o.optString("name"),
                    iconFile = icon,
                    imageUrl = o.optString("imageUrl").takeIf { it.isNotBlank() },
                    pattern = o.optString("pattern").takeIf { it.isNotBlank() },
                    colorHex = o.optString("color").takeIf { it.isNotBlank() },
                    textColorHex = o.optString("textColor").takeIf { it.isNotBlank() },
                    borderColorHex = o.optString("borderColor").takeIf { it.isNotBlank() },
                )
            }
            BadgePack(
                id = id,
                name = meta.optString("name").ifBlank { id },
                description = meta.optString("description"),
                source = meta.optString("source"),
                entries = entries,
            )
        }.getOrNull()
    }

    fun delete(context: Context, id: String) {
        File(root(context), id).deleteRecursively()
        revision.intValue++
    }

    /** 从用户选的文件导入（zip 或 json），返回包信息；失败抛带中文说明的异常 */
    fun importFromUri(context: Context, uri: Uri): BadgePackInfo {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("文件读不到，换个文件试试")
        val name = queryDisplayName(context, uri)
        return importBytes(context, bytes, name.ifBlank { "本地文件" })
    }

    /** 粘贴链接导入：下载后按内容识别 zip/json */
    fun importFromUrl(context: Context, url: String): BadgePackInfo {
        val trimmed = url.trim()
        require(trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            "链接要以 http:// 或 https:// 开头"
        }
        val conn = (URL(trimmed).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android) Yingshiche")
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("下载失败（HTTP ${conn.responseCode}），检查链接是不是直链")
            }
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_PACK_BYTES) throw IllegalStateException("徽章包太大了（超过 30MB）")
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            val fileName = trimmed.substringBefore('?').substringAfterLast('/')
            return importBytes(context, bytes, fileName.ifBlank { "链接导入" })
        } finally {
            conn.disconnect()
        }
    }

    private fun importBytes(context: Context, bytes: ByteArray, sourceName: String): BadgePackInfo {
        if (bytes.isEmpty()) throw IllegalStateException("文件是空的")
        if (bytes.size > MAX_PACK_BYTES) throw IllegalStateException("徽章包太大了（超过 30MB）")
        val isZip = bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()
        val id = "pack_" + sha1(bytes).take(12)
        val dir = File(root(context), id)
        dir.deleteRecursively()
        dir.mkdirs()
        try {
            val parsed = if (isZip) parseZip(bytes, dir) else parseJsonPack(bytes.decodeToString(), dir)
            if (parsed.entries.isEmpty()) {
                throw IllegalStateException("包里没有可用徽章：zip 要有 manifest.json，json 要是 Nuvio 格式（groups/filters）")
            }
            val packName = parsed.name.ifBlank {
                sourceName.substringBeforeLast('.').ifBlank { "自定义徽章包" }
            }
            val meta = JSONObject().apply {
                put("name", packName)
                put("description", parsed.description)
                put("source", sourceName)
                put("count", parsed.entries.size)
                put("entries", JSONArray().apply {
                    parsed.entries.forEach { e ->
                        put(JSONObject().apply {
                            put("key", e.key)
                            put("name", e.name)
                            e.iconFile?.let { put("icon", it.relativeTo(dir).path) }
                            e.imageUrl?.let { put("imageUrl", it) }
                            e.pattern?.let { put("pattern", it) }
                            e.colorHex?.let { put("color", it) }
                            e.textColorHex?.let { put("textColor", it) }
                            e.borderColorHex?.let { put("borderColor", it) }
                        })
                    }
                })
            }
            File(dir, "pack.json").writeText(meta.toString())
            revision.intValue++
            return BadgePackInfo(id, packName, parsed.description, sourceName, parsed.entries.size)
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw if (e is IllegalStateException) e
            else IllegalStateException("导入失败：${e.message ?: "格式不对"}")
        }
    }

    private data class ParsedPack(
        val name: String,
        val description: String,
        val entries: List<BadgePackEntry>,
    )

    /** zip：找 manifest.json（任意层级），图标按相对路径解出；防路径穿越与 zip 炸弹 */
    private fun parseZip(bytes: ByteArray, dir: File): ParsedPack {
        var manifestText: String? = null
        var manifestDir = ""
        val files = mutableMapOf<String, File>()
        var count = 0
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                if (++count > MAX_ENTRIES) throw IllegalStateException("包里文件太多了")
                val path = entry.name.replace('\\', '/').trimStart('/')
                if (path.contains("..")) continue
                val data = readEntry(zip)
                val base = path.substringAfterLast('/')
                when {
                    base.equals("manifest.json", true) || base.equals("badges.json", true) -> {
                        if (manifestText == null || base.equals("manifest.json", true)) {
                            manifestText = data.decodeToString()
                            manifestDir = path.substringBeforeLast('/', "")
                        }
                    }
                    isIconPath(path) -> {
                        val out = File(dir, "icons/${files.size}_$base")
                        out.parentFile?.mkdirs()
                        out.writeBytes(data)
                        files[path] = out
                        files[base] = out
                    }
                }
                zip.closeEntry()
            }
        }
        val text = manifestText ?: throw IllegalStateException("zip 里没有 manifest.json")
        val rootJson = runCatching { JSONObject(text) }.getOrNull()
            ?: throw IllegalStateException("manifest.json 不是合法 JSON")
        val entries = parseEntries(rootJson).map { e ->
            val iconPath = e.iconPath?.replace('\\', '/')?.trimStart('/')
            val file = iconPath?.let {
                files[it] ?: files["$manifestDir/$it"] ?: files[it.substringAfterLast('/')]
            }
            e.toEntry(file)
        }
        return ParsedPack(
            name = rootJson.optString("name").ifBlank { rootJson.optString("title") },
            description = rootJson.optString("description").ifBlank { rootJson.optString("desc") },
            entries = entries,
        )
    }

    /** Nuvio json（groups/filters）或本应用 manifest 格式的单 json 文件 */
    private fun parseJsonPack(text: String, dir: File): ParsedPack {
        val rootJson = runCatching { JSONObject(text.trim().trimStart('﻿')) }.getOrNull()
            ?: throw IllegalStateException("不是合法 JSON，Nuvio 包要是 groups/filters 格式")
        val entries = parseEntries(rootJson).map { e ->
            // data:image base64 图标落成本地文件，其余远程直链原样保留
            val url = e.imageUrl
            if (url != null && url.startsWith("data:image")) {
                val b64 = url.substringAfter("base64,", "")
                val file = runCatching {
                    val data = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                    File(dir, "icons/data_${sha1(data).take(10)}.png").apply {
                        parentFile?.mkdirs()
                        writeBytes(data)
                    }
                }.getOrNull()
                e.toEntry(file).copy(imageUrl = if (file != null) null else url)
            } else {
                e.toEntry(null)
            }
        }
        return ParsedPack(
            name = rootJson.optString("name").ifBlank { rootJson.optString("title") },
            description = rootJson.optString("description").ifBlank { rootJson.optString("desc") },
            entries = entries,
        )
    }

    private data class RawEntry(
        val key: String,
        val name: String,
        val iconPath: String?,
        val imageUrl: String?,
        val pattern: String?,
        val colorHex: String?,
        val textColorHex: String?,
        val borderColorHex: String?,
    ) {
        fun toEntry(file: File?) = BadgePackEntry(
            key = key, name = name, iconFile = file, imageUrl = imageUrl,
            pattern = pattern, colorHex = colorHex,
            textColorHex = textColorHex, borderColorHex = borderColorHex,
        )
    }

    /**
     * 条目解析，兼容：
     * - 本应用 manifest：badges[] {key,name,icon,pattern,color}
     * - Nuvio：filters[] {id,name,pattern,imageURL,tagColor,textColor,borderColor,isEnabled}
     * - 简写映射：{"icons": {"4k": "icons/4k.png", ...}} 或 spec/platform 分组映射
     */
    private fun parseEntries(root: JSONObject): List<RawEntry> {
        val out = mutableListOf<RawEntry>()
        for (arrayKey in listOf("badges", "filters", "items")) {
            val arr = root.optJSONArray(arrayKey) ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                if (o.has("isEnabled") && !o.optBoolean("isEnabled", true)) continue
                val name = o.optString("name").ifBlank { o.optString("label") }
                val key = o.optString("key").ifBlank { o.optString("id") }.ifBlank { name }
                if (name.isBlank() && key.isBlank()) continue
                val icon = listOf("icon", "image", "file", "path")
                    .firstNotNullOfOrNull { o.optString(it).takeIf { v -> v.isNotBlank() } }
                val imageUrl = listOf("imageURL", "imageUrl", "url")
                    .firstNotNullOfOrNull { o.optString(it).takeIf { v -> v.isNotBlank() } }
                    ?.takeIf { it.startsWith("http") || it.startsWith("data:image") }
                out += RawEntry(
                    key = key,
                    name = name.ifBlank { key },
                    iconPath = icon?.takeUnless { it.startsWith("http") || it.startsWith("data:") },
                    imageUrl = imageUrl ?: icon?.takeIf { it.startsWith("http") || it.startsWith("data:image") },
                    pattern = o.optString("pattern").ifBlank { o.optString("regex") }
                        .takeIf { it.isNotBlank() },
                    colorHex = o.optString("tagColor").ifBlank { o.optString("color") }
                        .takeIf { it.isNotBlank() },
                    textColorHex = o.optString("textColor").takeIf { it.isNotBlank() },
                    borderColorHex = o.optString("borderColor").takeIf { it.isNotBlank() },
                )
            }
            if (out.isNotEmpty()) return out
        }
        for (mapKey in listOf("icons", "spec", "platform", "platforms")) {
            val map = root.optJSONObject(mapKey) ?: continue
            map.keys().forEach { k ->
                val v = map.optString(k)
                if (v.isNotBlank()) {
                    out += RawEntry(
                        key = k, name = k,
                        iconPath = v.takeUnless { it.startsWith("http") || it.startsWith("data:") },
                        imageUrl = v.takeIf { it.startsWith("http") || it.startsWith("data:image") },
                        pattern = null, colorHex = null, textColorHex = null, borderColorHex = null,
                    )
                }
            }
        }
        return out
    }

    private fun readEntry(zip: ZipInputStream): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val n = zip.read(buf)
            if (n < 0) break
            total += n
            if (total > MAX_ENTRY_BYTES) throw IllegalStateException("包里单个文件太大了")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun isIconPath(path: String): Boolean {
        val lower = path.lowercase()
        return lower.endsWith(".png") || lower.endsWith(".webp") ||
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".svg")
    }

    private fun queryDisplayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else ""
        } ?: ""
    }.getOrDefault("")

    private fun sha1(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(bytes)
            .joinToString("") { "%02x".format(it) }
}

/** 徽章 key 归一化：小写、去空格与标点，4K/dolby-vision/腾讯视频 都能对上 */
internal fun normalizeBadgeKey(text: String): String =
    text.lowercase().filter { it.isLetterOrDigit() }

/** 规格/平台别名：左边是本应用徽章文字归一化，右边是包里常见的写法 */
private val BADGE_ALIASES: Map<String, Set<String>> = mapOf(
    "4k" to setOf("2160p", "uhd", "4kuhd"),
    "2k" to setOf("1440p", "qhd"),
    "1080p" to setOf("fhd", "1080", "fullhd"),
    "720p" to setOf("hd", "720"),
    "480p" to setOf("sd", "480"),
    "dolbyvision" to setOf("dv", "dovi", "vision"),
    "hdr10" to setOf("hdr10plus"),
    "hevc" to setOf("h265", "265", "x265"),
    "h264" to setOf("avc", "264", "x264"),
    "dolbyatmos" to setOf("atmos"),
    "dd" to setOf("eac3", "ddplus", "dolbydigitalplus", "dolbydigital"),
    "ac3" to setOf("dolbydigital"),
    "腾讯视频" to setOf("tencent", "tencentvideo", "qq", "wetv"),
    "爱奇艺" to setOf("iqiyi", "qiyi"),
    "优酷" to setOf("youku"),
    "芒果tv" to setOf("mgtv", "mangotv"),
    "哔哩哔哩" to setOf("bilibili", "bili"),
    "咪咕视频" to setOf("migu"),
    "搜狐视频" to setOf("sohu"),
    "西瓜视频" to setOf("ixigua"),
    "netflix" to setOf("nf", "奈飞"),
    "disney" to setOf("disneyplus", "dplus"),
    "max" to setOf("hbo", "hbomax"),
    "primevideo" to setOf("prime", "amazon", "amazonprime"),
    "appletv" to setOf("apple", "atvplus"),
    "youtube" to setOf("yt"),
)

/** #RRGGBB / #AARRGGBB 转 Compose Color，解析不了返回 null */
internal fun parseBadgeColor(hex: String?): androidx.compose.ui.graphics.Color? {
    val h = hex?.trim()?.removePrefix("#") ?: return null
    val value = h.toLongOrNull(16) ?: return null
    return when (h.length) {
        6 -> androidx.compose.ui.graphics.Color(0xFF000000L or value)
        8 -> androidx.compose.ui.graphics.Color(value)
        else -> null
    }
}
