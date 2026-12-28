package com.github.tvbox.osc.mobile.reading.data

import android.util.Base64
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import org.json.JSONObject

/** 筛选里的一个可选值 */
data class FilterOption(val name: String, val value: String)

/** 一组筛选（比如「作品分类」「排序」），[key] 就是提交给接口的字段名 */
data class FilterGroup(val key: String, val name: String, val options: List<FilterOption>) {
    /** 当前值对应的名字（找不到就返回空） */
    fun labelOf(value: String): String = options.firstOrNull { it.value == value }?.name.orEmpty()
}

/**
 * 筛选数据解析 / 提交编码。
 *
 * 接口约定（drpyS / T4）：`ext` 必须传 **Base64 编码的 JSON**，
 * 例如 `{"作品分类":"56"}` → `eyLkvZzlk4HliIbnsbsiOiI1NiJ9`。
 * 不传 `ext` 时服务端按默认筛选出数据，这就是「不传筛选拿不到想要的数据」的原因。
 *
 * 另外有些源会把 `filters` 整段做 base64 + gzip/deflate 压缩后再塞进响应里，
 * 所以解析前先尝试解一次压缩，解不开就按原文处理。
 */
object ReadingFilters {

    /** 「全部 / 默认 / 不限」这类选项代表不加筛选 */
    private val ALL_LABELS = setOf("全部", "默认", "不限", "所有")

    // ---------------- 解析 ----------------

    fun parse(root: JSONObject): Map<String, List<FilterGroup>> {
        val node = root.opt("filters") ?: return emptyMap()
        val obj = when (node) {
            is JSONObject -> node
            is String -> runCatching { JSONObject(decodePayload(node)) }.getOrNull() ?: return emptyMap()
            else -> return emptyMap()
        }
        val out = LinkedHashMap<String, List<FilterGroup>>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val classId = keys.next()
            val array = obj.optJSONArray(classId) ?: continue
            val groups = ArrayList<FilterGroup>()
            for (index in 0 until array.length()) {
                val groupNode = array.optJSONObject(index) ?: continue
                val name = groupNode.optString("name").ifBlank { groupNode.optString("key") }.trim()
                val key = groupNode.optString("key").ifBlank { name }.trim()
                if (key.isBlank()) continue
                val values = groupNode.optJSONArray("value") ?: continue
                val options = ArrayList<FilterOption>()
                for (i in 0 until values.length()) {
                    val valueNode = values.optJSONObject(i) ?: continue
                    val label = valueNode.optString("n").ifBlank { valueNode.optString("name") }.trim()
                    val raw = valueNode.optString("v").ifBlank { valueNode.optString("value") }
                    val value = decodeValue(raw)
                    if (label.isBlank() && value.isBlank()) continue
                    options.add(FilterOption(name = label.ifBlank { value }, value = value))
                }
                if (options.isNotEmpty()) groups.add(FilterGroup(key = key, name = name.ifBlank { key }, options = options))
            }
            if (groups.isNotEmpty()) out[classId] = groups
        }
        return out
    }

    /** 单个筛选项的值偶尔也是压缩/编码过的，能解开就用解开的 */
    fun decodeValue(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return text
        if (looksPlain(text)) return text
        val decoded = runCatching { decodePayload(text) }.getOrNull()
        return when {
            decoded == null -> text
            decoded == text -> text
            looksPlain(decoded) -> decoded
            else -> text
        }
    }

    private fun looksPlain(text: String): Boolean {
        if (text.startsWith("{") || text.startsWith("[")) return true
        // 常见筛选值：数字、a、click、words_num、路径、中文
        if (text.length <= 64 && text.none { it == '\u0000' }) {
            val printable = text.all { it.code in 0x20..0x7E || it.code > 0x7F }
            if (printable && !text.startsWith("H4sI")) return true
        }
        return false
    }

    // ---------------- 提交 ----------------

    /** 把用户选中的筛选拼成 Base64(JSON)，空选择返回空串（表示不加筛选） */
    fun encodeExt(selected: Map<String, String>, groups: List<FilterGroup>): String {
        if (selected.isEmpty()) return ""
        val obj = JSONObject()
        groups.forEach { group ->
            val value = selected[group.key] ?: return@forEach
            if (value.isBlank()) return@forEach
            val option = group.options.firstOrNull { it.value == value }
            if (option != null && option.name in ALL_LABELS) return@forEach
            obj.put(group.key, value)
        }
        if (obj.length() == 0) return ""
        return runCatching {
            Base64.encodeToString(obj.toString().toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        }.getOrDefault("")
    }

    /** 当前选中值的展示文案，比如「历史 · 30万以下」 */
    fun summary(groups: List<FilterGroup>, selected: Map<String, String>): String =
        groups.mapNotNull { group ->
            val value = selected[group.key] ?: return@mapNotNull null
            val label = group.labelOf(value)
            if (label.isBlank()) null else label
        }.filter { it !in ALL_LABELS }.joinToString(" · ")

    fun activeCount(groups: List<FilterGroup>, selected: Map<String, String>): Int =
        groups.count { group ->
            val value = selected[group.key] ?: return@count false
            if (value.isBlank()) return@count false
            val option = group.options.firstOrNull { it.value == value }
            option == null || option.name !in ALL_LABELS
        }

    // ---------------- 解压 ----------------

    /**
     * 响应 / 字段可能是 base64 + gzip / deflate / 明文 三种之一。
     * 返回最像 JSON 或最长的那份文本，识别不了就原样返回。
     */
    fun decodePayload(raw: String): String {
        val text = raw.trim()
        if (text.isEmpty()) return text
        if (text.startsWith("{") || text.startsWith("[")) return text
        val bytes = base64(text) ?: return text
        val inflated = inflate(bytes)
        if (inflated != null && inflated.isNotBlank()) return inflated
        // 不是压缩，就是一段 base64 的 JSON
        val plain = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
        return if (plain != null && plain.trimStart().let { it.startsWith("{") || it.startsWith("[") }) plain else text
    }

    private fun base64(text: String): ByteArray? = runCatching {
        val clean = text.filterNot { it == '\n' || it == '\r' || it == ' ' }
        Base64.decode(clean, Base64.DEFAULT)
    }.getOrNull()

    private fun inflate(bytes: ByteArray): String? {
        if (bytes.size < 2) return null
        // gzip 头 1F 8B
        if (bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()) {
            return runCatching {
                GZIPInputStream(ByteArrayInputStream(bytes)).use { readText(it) }
            }.getOrNull()
        }
        // zlib 头：78 01 / 78 9C / 78 DA
        if (bytes[0] == 0x78.toByte()) {
            return runCatching {
                InflaterInputStream(ByteArrayInputStream(bytes)).use { readText(it) }
            }.getOrNull()
        }
        // raw deflate
        return runCatching {
            InflaterInputStream(ByteArrayInputStream(bytes), java.util.zip.Inflater(true)).use { readText(it) }
        }.getOrNull()
    }

    private fun readText(input: java.io.InputStream): String {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(4096)
        while (true) {
            val read = input.read(chunk)
            if (read <= 0) break
            buffer.write(chunk, 0, read)
            if (buffer.size() > 4 * 1024 * 1024) break
        }
        return String(buffer.toByteArray(), Charsets.UTF_8)
    }
}
