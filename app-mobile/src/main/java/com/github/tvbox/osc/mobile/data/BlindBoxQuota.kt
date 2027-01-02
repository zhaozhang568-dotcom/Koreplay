package com.github.tvbox.osc.mobile.data

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 盲盒次数：每日默认 5 次，跨天刷新；每实际看满 3 个视频
 * （剧集按集、电影按部、短剧按集）奖励 1 次，奖励次数永久有效、
 * 不随日期清零，未满 3 个的观看进度也跨天保留。
 * 扣次时先扣当日 5 次，再扣永久奖励，免得奖励被白白耗掉。
 */
internal object BlindBoxQuota {
    const val DAILY_LIMIT = 5
    const val VIDEOS_PER_BONUS = 3

    data class Snapshot(
        val dailyRemaining: Int,
        val bonusBalance: Int,
        val watchProgress: Int,
    ) {
        val remaining: Int get() = dailyRemaining + bonusBalance
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences("blind_box", Context.MODE_PRIVATE)

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    /** 跨天只刷新每日次数与当日已看集合；奖励余额和观看进度不清零。 */
    private fun ensureToday(prefs: SharedPreferences) {
        val today = today()
        val editor = prefs.edit()
        var dirty = false
        if (prefs.getString("date", "") != today) {
            editor.putString("date", today).putInt("used", 0)
            dirty = true
        }
        if (prefs.getString("watched_date", "") != today) {
            editor.putString("watched_date", today)
                .putStringSet("watched_keys", emptySet())
            dirty = true
        }
        if (dirty) editor.apply()
    }

    @Synchronized
    fun snapshot(context: Context): Snapshot {
        val prefs = prefs(context)
        ensureToday(prefs)
        return Snapshot(
            dailyRemaining = (DAILY_LIMIT - prefs.getInt("used", 0)).coerceAtLeast(0),
            bonusBalance = prefs.getInt("bonus_balance", 0).coerceAtLeast(0),
            watchProgress = prefs.getInt("watch_progress", 0).coerceIn(0, VIDEOS_PER_BONUS - 1),
        )
    }

    /** 扣一次：先扣当日次数，当日扣完再扣永久奖励；都为 0 返回 null。 */
    @Synchronized
    fun consume(context: Context): Snapshot? {
        val prefs = prefs(context)
        ensureToday(prefs)
        val used = prefs.getInt("used", 0)
        val bonus = prefs.getInt("bonus_balance", 0).coerceAtLeast(0)
        when {
            used < DAILY_LIMIT -> prefs.edit().putInt("used", used + 1).apply()
            bonus > 0 -> prefs.edit().putInt("bonus_balance", bonus - 1).apply()
            else -> return null
        }
        return snapshot(context)
    }

    /**
     * 记录一个实际看过的视频。同一视频同一天只算一次，防反复点同一集刷进度；
     * 满 3 个奖励 1 次永久次数并返回 true，进度余数跨天保留。
     */
    @Synchronized
    fun recordWatchedVideo(context: Context, key: String): Boolean {
        val normalized = key.trim().lowercase()
        if (normalized.isBlank()) return false
        val prefs = prefs(context)
        ensureToday(prefs)
        val watched = prefs.getStringSet("watched_keys", emptySet()).orEmpty().toMutableSet()
        if (!watched.add(normalized)) return false
        var progress = prefs.getInt("watch_progress", 0).coerceIn(0, VIDEOS_PER_BONUS - 1) + 1
        var bonus = prefs.getInt("bonus_balance", 0).coerceAtLeast(0)
        val earned = progress >= VIDEOS_PER_BONUS
        if (earned) {
            progress = 0
            bonus += 1
        }
        prefs.edit()
            .putStringSet("watched_keys", watched)
            .putInt("watch_progress", progress)
            .putInt("bonus_balance", bonus)
            .apply()
        return earned
    }

    /** 片名归一：去标签、标点、空格，让同片换源仍是同一个视频。 */
    fun normalizeTitle(raw: String): String = raw
        .replace(Regex("<[^>]*>"), "")
        .lowercase()
        .replace(Regex("[\\s·:：\\-—_《》「」『』\\[\\]()（）!！?？,.，。'’\"]"), "")

    /** 集名归一：优先抽集号（第12集 / EP12 / 12），抽不到用归一集名。 */
    fun normalizeEpisode(raw: String, index: Int, count: Int): String {
        if (count <= 1) return "movie"
        val number = Regex("(?:第\\s*)?(\\d{1,4})\\s*(?:集|话|期)?")
            .find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return if (number != null && number > 0) "ep$number"
        else normalizeTitle(raw).ifBlank { "ep${index + 1}" }
    }
}
