package com.github.tvbox.osc.mobile.reading.data.site

import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.extension.ReadingPushes
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.shortdrama.ShortDramaRepository
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 设置、导航和各阅读模块共用同一份判定。短剧继续使用原来的存储和变更通知。 */
enum class SpecialKind(
    val label: String,
    val tabKey: String,
    val marker: String,
    private val markers: List<String>,
    private val tags: Set<String>,
) {
    Drama("短剧", "shortDrama", "[短]", emptyList(), emptySet()),
    Novel("小说", "ext:novel.main", "[书]", listOf("[书]", "[書]", "[小说]", "[小說]", "小说", "小說", "novel"), setOf("小说", "小說", "novel")),
    Comic("漫画", "ext:comic.main", "[画]", listOf("[画]", "[畫]", "[漫画]", "[漫畫]", "[漫]", "漫画", "漫畫", "comic", "manga"), setOf("漫画", "漫畫", "comic", "manga")),
    Audio("听书", "ext:audio.main", "[听]", listOf("[听]", "[聽]", "[听书]", "[聽書]", "[有声]", "[有聲]", "听书", "聽書", "有声书", "有聲書", "audiobook"), setOf("听书", "聽書", "有声书", "有聲書", "audio", "audiobook"));

    fun eligible(source: SourceBean): Boolean {
        if (source.hide == 1 || source.key.isBlank()) return false
        if (this == Drama) return true
        if (source.isPush) return false
        // 本地 .py 阅读源合格，请求层直调脚本，不走 HTTP 接口。
        if (LocalPyReadingSite.handles(source.api)) return true
        val api = source.api.trim()
        if (api.isEmpty()) return false
        if (source.type == 3 || ApiConfig.isNodeJsSource(source)) return true
        val lower = api.lowercase()
        return ((lower.startsWith("https://") || lower.startsWith("http://")) &&
            lower.substringAfter("://").substringBefore('/').isNotBlank()) ||
            (lower.startsWith("//") && lower.removePrefix("//").substringBefore('/').isNotBlank()) ||
            lower.startsWith("/")
    }

    fun automatic(source: SourceBean): Boolean {
        if (this == Drama) return ShortDramaRepository.isAutomatic(source)
        // 名称带对应文字标识就自动归类：[书]/小说、[画]/漫画、[听]/听书都认，
        // 本地注入源名字是脚本文件名（如「七猫小说」「包子漫画」），注入后即归类不用手动。
        // key 一并看（有的源标识只写在 key 里）；category/genre 含分类词也认，不要求整串相等。
        val label = (source.name + " " + source.key).lowercase()
        if (markers.any { label.contains(it.lowercase()) }) return true
        val declared = (source.category + " " + source.genre).lowercase()
        if (tags.any { declared.contains(it) }) return true
        return false
    }

    fun selected(sources: List<SourceBean>, manual: Set<String>): List<SourceBean> =
        sources.filter {
            eligible(it) && (automatic(it) || it.key in manual ||
                // 短剧手动归类还按 name: 认回（接口刷新 key 变化不丢），与 ShortDramaRepository 一致。
                (this == Drama && ShortDramaRepository.isManual(it)))
        }
}

object SpecialSources {
    private val changes = MutableStateFlow(0)
    val revision = changes.asStateFlow()

    private fun storage(kind: SpecialKind): String {
        val scope = Hawk.get(HawkConfig.API_URL, "").trim().ifEmpty { "__default__" }
        return "reading_${kind.name}_assignments_${NodeJsApiStore.md5(scope)}"
    }

    fun manual(kind: SpecialKind): Set<String> = if (kind == SpecialKind.Drama) {
        ShortDramaRepository.manualKeys()
    } else {
        Hawk.get(storage(kind), arrayListOf<String>()).toSet()
    }

    fun set(kind: SpecialKind, source: SourceBean, enabled: Boolean) {
        if (!kind.eligible(source) || kind.automatic(source)) return
        if (kind == SpecialKind.Drama) return ShortDramaRepository.setManual(source, enabled)
        val keys = manual(kind).toMutableSet()
        if (enabled) keys.add(source.key) else keys.remove(source.key)
        Hawk.put(storage(kind), ArrayList(keys.sorted()))
        changes.update { it + 1 }
    }

    fun clear(kind: SpecialKind) {
        if (kind == SpecialKind.Drama) return ShortDramaRepository.clearManual()
        Hawk.delete(storage(kind))
        changes.update { it + 1 }
    }

    fun hasSource(tabKey: String, catalog: Map<SpecialKind, List<SourceBean>>): Boolean {
        val kind = SpecialKind.entries.firstOrNull { it.tabKey == tabKey } ?: return true
        if (!catalog[kind].isNullOrEmpty()) return true
        return !ReadingPushes.bridge?.sources(kind.name.lowercase()).isNullOrEmpty()
    }

    fun catalog(sites: List<SourceBean>): Map<SpecialKind, List<SourceBean>> {
        return SpecialKind.entries.associateWith { it.selected(sites, manual(it)) }
    }
}
