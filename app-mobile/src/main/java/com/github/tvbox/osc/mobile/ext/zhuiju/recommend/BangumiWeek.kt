package com.github.tvbox.osc.mobile.ext.zhuiju.recommend

import com.github.tvbox.osc.base.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

internal class BangumiWeek private constructor(val days: JSONArray, private val relay: Boolean) {
    fun poster(raw: String): String {
        val hostPath = raw.removePrefix("https://").removePrefix("http://")
        if (!cover.matches(hostPath)) return ""
        return if (relay) "https://wsrv.nl/?url=$hostPath&w=420" else "https://$hostPath"
    }

    companion object {
        private const val ENDPOINT = "https://api.bgm.tv/calendar"
        private const val FRESH = 30 * 60 * 1000L
        private const val MAX_AGE = 48 * 60 * 60 * 1000L
        private val cover = Regex("""lain\.bgm\.tv/pic/cover/[a-z]/[a-f0-9]{2}/[a-f0-9]{2}/[a-zA-Z0-9_]+\.(jpg|png|webp)""")
        private val lock = Mutex()
        private val client by lazy {
            OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
                .callTimeout(12, TimeUnit.SECONDS).build()
        }
        private var cached: Pair<Long, BangumiWeek>? = null
        private var retryAfter = 0L

        internal fun parse(days: JSONArray, relay: Boolean): BangumiWeek? {
            if (days.length() != 7) return null
            val ids = mutableSetOf<Int>()
            for (i in 0..6) {
                val day = days.optJSONObject(i) ?: return null
                val id = day.optJSONObject("weekday")?.optInt("id") ?: return null
                if (id !in 1..7 || !ids.add(id)) return null
                val items = day.optJSONArray("items") ?: return null
                if (items.length() > 500) return null
                for (j in 0 until items.length()) {
                    val item = items.optJSONObject(j) ?: return null
                    if (item.optInt("id") <= 0 || item.optString("name").isBlank()) return null
                }
            }
            return BangumiWeek(days, relay)
        }

        suspend fun load(): BangumiWeek? = withContext(Dispatchers.IO) {
            lock.withLock {
                val now = System.currentTimeMillis()
                val file = File(App.getInstance().cacheDir, "bangumi-week.json")
                if (cached == null && file.isFile && file.length() <= 2_000_000) {
                    cached = runCatching {
                        val json = JSONObject(file.readText())
                        parse(json.getJSONArray("days"), json.getBoolean("relay"))?.let { file.lastModified() to it }
                    }.getOrNull()
                }
                val prior = cached?.takeIf { now - it.first in 0..MAX_AGE }
                if (now < retryAfter || (prior != null && now - prior.first < FRESH)) return@withLock prior?.second
                for (relay in listOf(false, true)) {
                    val week = runCatching {
                        val url = if (relay) "https://corsproxy.net/$ENDPOINT" else ENDPOINT
                        val request = Request.Builder().url(url)
                            .header("User-Agent", "Koreplay/1.0 (https://github.com/ingriddaleusag-dotcom/Koreplay)").build()
                        val call = client.newCall(request)
                        if (!relay) call.timeout().timeout(3, TimeUnit.SECONDS)
                        call.execute().use { response ->
                            if (!response.isSuccessful) return@use null
                            val source = response.body()?.source() ?: return@use null
                            if (source.request(2_000_001L)) return@use null
                            parse(JSONArray(source.readUtf8()), relay)
                        }
                    }.getOrNull() ?: continue
                    cached = now to week
                    runCatching {
                        val temp = File(file.parentFile, "bangumi-week.tmp")
                        temp.writeText(JSONObject().put("days", week.days).put("relay", relay).toString())
                        temp.renameTo(file)
                    }
                    return@withLock week
                }
                retryAfter = now + 60_000
                prior?.second
            }
        }
    }
}
