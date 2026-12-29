package com.github.tvbox.osc.mobile.data.health

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.orhanobut.hawk.Hawk
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * 站源健康学习排序（功能 1）。
 *
 * 记录每个站源在搜索 / 详情 / 播放三类动作上的成功率（EMA）与响应延迟（EMA），
 * 算出 0..100 健康分，用于：
 *  - 搜索排队顺序：健康的源先搜，先返回先显示；
 *  - 自动换源候选排序：健康分高的候选先试；
 *  - 搜索页站源栏徽标：延迟 + 成功率，状态可见。
 *
 * 保守原则（与网盘检测一致）：
 *  - 没数据 = 中性分 50，不沉底、不标红；
 *  - 空结果（搜到了但没这部片）算成功，不惩罚；
 *  - 只有明确失败（异常 / 超时 / 播放报错）才记失败；
 *  - 连续失败只标「不稳定」，不标「失效」，源恢复后自动回升。
 */
object SourceHealthPrefs {
    private const val KEY_ENABLED = "mobileSourceHealthSort"
    private var state by mutableStateOf(Hawk.get(KEY_ENABLED, true) ?: true)
    var enabled: Boolean
        get() = state
        set(value) {
            state = value
            Hawk.put(KEY_ENABLED, value)
        }
}

enum class HealthEvent { SEARCH, DETAIL, PLAY }

data class SourceHealthRecord(
    val key: String,
    /** 三类动作的成功率 EMA，-1 表示无样本 */
    val searchRate: Double = -1.0,
    val detailRate: Double = -1.0,
    val playRate: Double = -1.0,
    val samples: Int = 0,
    /** 响应延迟 EMA（毫秒），-1 表示无样本 */
    val emaLatencyMs: Long = -1L,
    val consecutiveFails: Int = 0,
    val lastSuccessAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    /**
     * 健康分 0..100。无样本返回中性 50。
     * 成功率权重：播放 0.4 / 详情 0.3 / 搜索 0.3，缺哪类就按已有类归一化。
     * 延迟只做小幅修正（最多 ±10），避免快但常挂的源排前面。
     * 连续失败每多一次扣 5 分、上限 20，成功一次清零。
     */
    fun score(now: Long = System.currentTimeMillis()): Int {
        if (samples == 0) return NEUTRAL_SCORE
        var weighted = 0.0
        var weightSum = 0.0
        if (playRate >= 0) { weighted += playRate * 0.4; weightSum += 0.4 }
        if (detailRate >= 0) { weighted += detailRate * 0.3; weightSum += 0.3 }
        if (searchRate >= 0) { weighted += searchRate * 0.3; weightSum += 0.3 }
        if (weightSum == 0.0) return NEUTRAL_SCORE
        var s = weighted / weightSum * 100.0
        // 样本越少越向中性收缩，防一次成功就满分、一次失败就沉底
        val confidence = 1.0 - exp(-samples / 8.0)
        s = NEUTRAL_SCORE + (s - NEUTRAL_SCORE) * confidence
        if (emaLatencyMs >= 0) {
            // 300ms 以内 +10，3s 时 0，10s 时 -10 封顶
            val lat = emaLatencyMs.toDouble()
            s += when {
                lat <= 300 -> 10.0
                lat >= 10_000 -> -10.0
                else -> 10.0 - (lat - 300) / (10_000 - 300) * 20.0
            } * confidence
        }
        s -= minOf(consecutiveFails * 5, 20)
        // 30 天没更新的数据向中性衰减，源修好了能自然回来
        val ageDays = (now - updatedAt).coerceAtLeast(0) / 86_400_000.0
        if (ageDays > 30) {
            val decay = exp(-(ageDays - 30) / 30.0)
            s = NEUTRAL_SCORE + (s - NEUTRAL_SCORE) * decay
        }
        return s.roundToInt().coerceIn(0, 100)
    }

    /** 站源栏徽标文案；无数据返回 null（不显示）。 */
    fun badge(): String? {
        if (samples < 3) return null
        if (consecutiveFails >= 3) return "不稳定"
        val rate = listOf(searchRate, detailRate, playRate).filter { it >= 0 }
            .takeIf { it.isNotEmpty() }?.average() ?: return null
        val pct = (rate * 100).roundToInt()
        return if (emaLatencyMs >= 0) "${emaLatencyMs}ms · $pct%" else "$pct%"
    }

    companion object { const val NEUTRAL_SCORE = 50 }
}

object SourceHealthStore {
    private const val KEY = "mobileSourceHealthTable"
    private const val MAX_ENTRIES = 300
    private const val EXPIRE_MS = 90L * 24 * 3600 * 1000
    private const val ALPHA = 0.2 // EMA 平滑系数，约等于看最近 10 次
    private const val SAVE_THROTTLE_MS = 2_000L
    private val lock = Any()
    @Volatile private var cache: MutableMap<String, SourceHealthRecord>? = null
    /** 落盘节流：记账在主线程触发，Hawk 全量序列化+加密不能每次都做 */
    private var lastSaveAt = 0L
    private var savePending = false

    fun record(key: String, event: HealthEvent, success: Boolean, latencyMs: Long = -1L) {
        if (key.isBlank()) return
        synchronized(lock) {
            val table = load()
            val old = table[key] ?: SourceHealthRecord(key)
            val now = System.currentTimeMillis()
            fun ema(prev: Double): Double =
                if (prev < 0) (if (success) 1.0 else 0.0)
                else prev * (1 - ALPHA) + (if (success) 1.0 else 0.0) * ALPHA
            table[key] = old.copy(
                searchRate = if (event == HealthEvent.SEARCH) ema(old.searchRate) else old.searchRate,
                detailRate = if (event == HealthEvent.DETAIL) ema(old.detailRate) else old.detailRate,
                playRate = if (event == HealthEvent.PLAY) ema(old.playRate) else old.playRate,
                samples = minOf(old.samples + 1, 200),
                emaLatencyMs = when {
                    latencyMs < 0 -> old.emaLatencyMs
                    old.emaLatencyMs < 0 -> latencyMs
                    else -> (old.emaLatencyMs * (1 - ALPHA) + latencyMs * ALPHA).toLong()
                },
                consecutiveFails = if (success) 0 else old.consecutiveFails + 1,
                lastSuccessAt = if (success) now else old.lastSuccessAt,
                updatedAt = now,
            )
            if (table.size > MAX_ENTRIES) {
                table.entries.sortedBy { it.value.updatedAt }
                    .take(table.size - MAX_ENTRIES).forEach { table.remove(it.key) }
            }
            // 2 秒内合并落盘；连续失败这类重要信号立即落盘。
            // 进程内以 cache 为准，节流窗口内被杀最多丢最近 2 秒记账，可接受。
            val rec = table[key]
            if (now - lastSaveAt >= SAVE_THROTTLE_MS || (rec != null && rec.consecutiveFails >= 3)) {
                save(table)
                lastSaveAt = now
                savePending = false
            } else {
                savePending = true
            }
        }
    }

    fun scoreOf(key: String): Int =
        if (!SourceHealthPrefs.enabled) SourceHealthRecord.NEUTRAL_SCORE
        else synchronized(lock) { load()[key]?.score() ?: SourceHealthRecord.NEUTRAL_SCORE }

    fun badgeOf(key: String): String? =
        synchronized(lock) { load()[key]?.badge() }

    /**
     * 按健康分降序排站源 key；同分保持原配置顺序（稳定排序）。
     * [pinnedKey]（首页选中源）始终第一，不受健康分影响。
     */
    fun sortKeys(keys: List<String>, pinnedKey: String? = null): List<String> {
        if (!SourceHealthPrefs.enabled) return keys
        val scores = synchronized(lock) { val t = load(); keys.associateWith { t[it]?.score() ?: 50 } }
        return keys.sortedWith(
            compareByDescending<String> { it == pinnedKey }
                .thenByDescending { scores[it] ?: 50 }
        )
    }

    fun clear() = synchronized(lock) {
        cache = mutableMapOf()
        savePending = false
        Hawk.delete(KEY)
    }

    /** 有节流未落盘的记账时补写，搜索结束/退后台等时机可调用 */
    fun flush() = synchronized(lock) {
        if (savePending) {
            cache?.let { save(it) }
            lastSaveAt = System.currentTimeMillis()
            savePending = false
        }
    }

    private fun load(): MutableMap<String, SourceHealthRecord> {
        cache?.let { return it }
        val table = mutableMapOf<String, SourceHealthRecord>()
        runCatching {
            val raw = Hawk.get<String>(KEY) ?: return@runCatching
            val root = JSONObject(raw)
            val now = System.currentTimeMillis()
            for (k in root.keys()) {
                val o = root.optJSONObject(k) ?: continue
                val rec = SourceHealthRecord(
                    key = k,
                    searchRate = o.optDouble("sr", -1.0),
                    detailRate = o.optDouble("dr", -1.0),
                    playRate = o.optDouble("pr", -1.0),
                    samples = o.optInt("n"),
                    emaLatencyMs = o.optLong("lat", -1L),
                    consecutiveFails = o.optInt("cf"),
                    lastSuccessAt = o.optLong("ls"),
                    updatedAt = o.optLong("ua"),
                )
                if (now - rec.updatedAt <= EXPIRE_MS) table[k] = rec
            }
        }
        cache = table
        return table
    }

    private fun save(table: Map<String, SourceHealthRecord>) {
        val root = JSONObject()
        for ((k, r) in table) {
            root.put(k, JSONObject().apply {
                put("sr", r.searchRate); put("dr", r.detailRate); put("pr", r.playRate)
                put("n", r.samples); put("lat", r.emaLatencyMs); put("cf", r.consecutiveFails)
                put("ls", r.lastSuccessAt); put("ua", r.updatedAt)
            })
        }
        Hawk.put(KEY, root.toString())
    }
}
