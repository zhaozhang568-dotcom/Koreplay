package com.github.tvbox.osc.mobile.data.history

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.orhanobut.hawk.Hawk
import org.json.JSONObject

/** 跨站源共享播放记录的开关（设置 → 播放设置 → 记录与续播），默认开。 */
object SharedHistoryPrefs {
    private const val KEY_ENABLED = "mobileSharedHistory"
    private var state by mutableStateOf(Hawk.get(KEY_ENABLED, true) ?: true)
    var enabled: Boolean
        get() = state
        set(value) {
            state = value
            Hawk.put(KEY_ENABLED, value)
        }
}

data class SharedHistoryEntry(
    val progress: SharedProgress,
    val sourceName: String,
    val strong: Boolean,
    val origin: String = "",
    val tmdbKey: String? = null,
)

/**
 * 共享进度表：身份键（见 [WorkIdentity]）→ 进度，Hawk 存 JSON，纯本地。
 * 上限 500 条，按更新时间淘汰最旧的。
 */
object SharedHistoryStore {
    private const val KEY = "mobileSharedHistoryTable"
    private const val MAX_ENTRIES = 500
    private val lock = Any()

    fun record(identity: WorkIdentity, progress: SharedProgress, sourceName: String, origin: String = "") {
        if (!SharedHistoryPrefs.enabled || progress.episode <= 0) return
        synchronized(lock) {
            val table = load()
            val strongKey = identity.strongKey
            val keys = listOfNotNull(strongKey, identity.weakKey.takeIf { normalizeTitle(identity.title).isNotEmpty() })
            for (key in keys) {
                val old = table[key]?.progress
                val merged = mergeProgress(old, progress) ?: continue
                if (merged === progress) {
                    table[key] = SharedHistoryEntry(progress, sourceName, key == strongKey, origin, strongKey)
                }
            }
            if (table.size > MAX_ENTRIES) {
                table.entries.sortedBy { it.value.progress.updatedAt }
                    .take(table.size - MAX_ENTRIES)
                    .forEach { table.remove(it.key) }
            }
            save(table)
        }
    }

    /** 强身份优先；弱身份命中时 strong=false，调用方只能提示、不能自动跳转。 */
    fun lookup(identity: WorkIdentity): SharedHistoryEntry? {
        if (!SharedHistoryPrefs.enabled) return null
        synchronized(lock) {
            val table = load()
            identity.strongKey?.let { table[it]?.let { e -> return fresh(e) } }
            if (isRejected(identity)) return null
            val weak = table[identity.weakKey] ?: return null
            val entry = fresh(weak) ?: return null
            if (entry.tmdbKey != null && identity.strongKey != null && entry.tmdbKey != identity.strongKey) return null
            // 已确认过的弱身份升级为强身份行为
            return if (isConfirmed(identity)) entry.copy(strong = true) else entry
        }
    }

    fun remove(api: String, source: String? = null, id: String? = null) {
        synchronized(lock) {
            val table = load()
            val prefix = "${api.length}:$api:"
            val changed = table.entries.removeAll {
                if (source == null) it.value.origin.startsWith(prefix)
                else it.value.origin == origin(api, source, id.orEmpty())
            }
            if (changed) save(table)
        }
    }

    fun origin(api: String, source: String, id: String) = "${api.length}:$api:${source.length}:$source:$id"

    fun clear() {
        synchronized(lock) {
            Hawk.delete(KEY)
            Hawk.delete(KEY_CONFIRMED)
            Hawk.delete(KEY_REJECTED)
        }
    }

    private const val KEY_CONFIRMED = "mobileSharedHistoryConfirmed"
    private const val KEY_REJECTED = "mobileSharedHistoryRejected"
    private const val EXPIRE_MS = 180L * 24 * 3600 * 1000

    /** 用户确认弱身份匹配正确：之后该弱键按强身份自动续播。年份缺失时不学习，防同名串剧。 */
    fun confirmWeak(identity: WorkIdentity) {
        if (identity.year <= 0) return
        synchronized(lock) {
            val set = Hawk.get<Set<String>>(KEY_CONFIRMED)?.toMutableSet() ?: mutableSetOf()
            set += identity.weakKey
            Hawk.put(KEY_CONFIRMED, set)
        }
    }

    fun isConfirmed(identity: WorkIdentity): Boolean =
        Hawk.get<Set<String>>(KEY_CONFIRMED)?.contains(identity.weakKey) == true

    /** 用户否认弱身份匹配：记住这一对，之后不再提示。 */
    fun rejectWeak(identity: WorkIdentity) {
        synchronized(lock) {
            val set = Hawk.get<Set<String>>(KEY_REJECTED)?.toMutableSet() ?: mutableSetOf()
            set += identity.weakKey
            Hawk.put(KEY_REJECTED, set)
        }
    }

    fun isRejected(identity: WorkIdentity): Boolean =
        Hawk.get<Set<String>>(KEY_REJECTED)?.contains(identity.weakKey) == true

    private fun fresh(e: SharedHistoryEntry): SharedHistoryEntry? =
        e.takeIf { System.currentTimeMillis() - it.progress.updatedAt < EXPIRE_MS }

    private fun load(): MutableMap<String, SharedHistoryEntry> {
        val raw = Hawk.get<String>(KEY) ?: return mutableMapOf()
        val out = mutableMapOf<String, SharedHistoryEntry>()
        runCatching {
            val json = JSONObject(raw)
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val o = json.optJSONObject(key) ?: continue
                out[key] = SharedHistoryEntry(
                    SharedProgress(
                        episode = o.optInt("ep"),
                        positionMs = o.optLong("pos"),
                        durationMs = o.optLong("dur"),
                        updatedAt = o.optLong("at"),
                    ),
                    sourceName = o.optString("src"),
                    strong = o.optBoolean("strong"),
                    origin = o.optString("origin"),
                    tmdbKey = o.optString("tmdb").ifBlank { null },
                )
            }
        }
        return out
    }

    private fun save(table: Map<String, SharedHistoryEntry>) {
        val json = JSONObject()
        for ((key, e) in table) {
            json.put(
                key,
                JSONObject()
                    .put("ep", e.progress.episode)
                    .put("pos", e.progress.positionMs)
                    .put("dur", e.progress.durationMs)
                    .put("at", e.progress.updatedAt)
                    .put("src", e.sourceName)
                    .put("origin", e.origin)
                    .put("tmdb", e.tmdbKey)
                    .put("strong", e.strong),
            )
        }
        Hawk.put(KEY, json.toString())
    }
}
