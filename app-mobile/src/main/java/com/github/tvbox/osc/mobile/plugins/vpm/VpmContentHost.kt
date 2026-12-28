package com.github.tvbox.osc.mobile.plugins.vpm

import android.content.Context
import com.fongmi.vodplus.module.content.ContentHost
import com.fongmi.vodplus.module.content.MusicHost
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * 内容处理器会话（SDK 11 content.handlers / content.music）。
 *
 * detail/resolve 复用 2a 的 VpmCatalog/Spider 链路；progress 按
 * 签名+处理器+配置地址+site+id 隔离存 SharedPreferences。
 * 宿主当前无无痕模式开关，进度正常保存（注明取舍）。
 */
internal class VpmContentHost(
    private val rule: ContentRule,
    private val signer: String,
    private val itemData: JSONObject,
    private val queueData: List<JSONObject>,
    private val onClose: () -> Unit,
) : ContentHost {

    override fun handler(): String = rule.id()
    override fun route(): String = rule.route()
    override fun type(): String =
        rule.exclusive().firstOrNull() ?: rule.types().firstOrNull().orEmpty()

    override fun site(): String = itemData.optString("site")
    override fun id(): String = itemData.optString("id").ifBlank { itemData.optString("vod_id") }
    override fun title(): String =
        itemData.optString("title").ifBlank { itemData.optString("vod_name") }

    override fun poster(): String =
        itemData.optString("poster").ifBlank { itemData.optString("vod_pic") }

    override fun item(): JSONObject = JSONObject(itemData.toString())

    override fun queue(offset: Int, limit: Int): JSONObject {
        val from = offset.coerceIn(0, queueData.size)
        val count = limit.coerceIn(0, 100)
        val items = JSONArray()
        for (index in from until minOf(queueData.size, from + count)) {
            items.put(JSONObject(queueData[index].toString()))
        }
        val currentIndex = queueData.indexOfFirst {
            it.optString("id").ifBlank { it.optString("vod_id") } == id() &&
                it.optString("site") == site()
        }
        return JSONObject()
            .put("items", items)
            .put("index", currentIndex)
            .put("total", queueData.size)
    }

    override fun detail(): JSONObject = VpmCatalog(rule.module()).detail(site(), id())

    override fun resolve(flag: String, episode: String): JSONObject {
        val resolver = VpmRuntime.entryFor(rule.module())?.media()
        if (resolver != null) {
            val media = runCatching { resolver.restore(site(), id()) }.getOrNull()
            val line = media?.lines?.firstOrNull { it.name == flag }
            val selected = line?.episodes?.firstOrNull { it.resource == episode || it.id == episode }
            if (media != null && line != null && selected != null) {
                val resolved = resolver.resolve(flag, media.id, line.name, selected)
                if (!resolved.has("parse")) resolved.put("parse", 0)
                if (!resolved.has("jx")) resolved.put("jx", 0)
                return resolved
            }
        }
        val source = ApiConfig.get().getSource(site())
            ?: throw IllegalArgumentException("站源不存在")
        val spider = ApiConfig.get().getCSP(source)
        val text = spider.playerContent(flag, episode, emptyList())
        if (text.isNullOrBlank()) throw IllegalStateException("播放解析为空")
        return JSONObject(text)
    }

    override fun progress(): Long =
        prefs().getLong(progressKey(), 0L)

    override fun saveProgress(position: Long) {
        prefs().edit().putLong(progressKey(), position).apply()
    }

    override fun music(): MusicHost = VpmMusicHost

    override fun openOriginal() {
        // 交还宿主原生详情；UI 层 openDetail 不再做处理器匹配，避免递归。
        onClose()
        VpmUiBridge.requestOpenDetail(site(), id(), title(), poster())
    }

    private fun prefs() =
        VpmRuntime.appContext().getSharedPreferences("vpm_content_progress", Context.MODE_PRIVATE)

    private fun progressKey(): String {
        val config = runCatching { Hawk.get(HawkConfig.API_URL, "").orEmpty() }.getOrDefault("")
        val raw = listOf(signer, rule.module(), rule.id(), config, site(), id())
            .joinToString("\u0001")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/** MusicHost 基于 VpmUiBridge 的音乐状态与控制（UI 层注册）。 */
internal object VpmMusicHost : MusicHost {
    private fun state() = VpmUiBridge.musicState.value
    private fun controls() = VpmUiBridge.musicControls

    override fun active(): Boolean = state().active
    override fun playing(): Boolean = state().playing
    override fun title(): String = state().title
    override fun artist(): String = state().artist
    override fun artwork(): String = state().artwork
    override fun index(): Int = state().index
    override fun position(): Long = state().position
    override fun duration(): Long = state().duration
    override fun toggle() { controls()?.toggle() }
    override fun previous() { controls()?.previous() }
    override fun next() { controls()?.next() }
    override fun seek(milliseconds: Long) { controls()?.seek(milliseconds) }
    override fun select(index: Int) { controls()?.select(index) }
    override fun stop() { controls()?.stop() }
}
