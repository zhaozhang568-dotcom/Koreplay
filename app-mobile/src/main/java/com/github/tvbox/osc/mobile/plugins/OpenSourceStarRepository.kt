package com.github.tvbox.osc.mobile.plugins

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

internal const val OPEN_SOURCE_STAR_GOAL = 888
internal const val OPEN_SOURCE_STAR_REPO = "ingriddaleusag-dotcom/Koreplay"
internal const val OPEN_SOURCE_STAR_URL = "https://github.com/$OPEN_SOURCE_STAR_REPO"
internal const val OPEN_SOURCE_PLUGIN_SDK_REPO = "ingriddaleusag-dotcom/koreplay-plugin-sdk"
internal const val OPEN_SOURCE_PLUGIN_SDK_URL = "https://github.com/$OPEN_SOURCE_PLUGIN_SDK_REPO"

internal data class OpenSourceStarState(
    val count: Int? = null,
    val goal: Int = OPEN_SOURCE_STAR_GOAL,
    val loading: Boolean = false,
    val live: Boolean = false,
    val showStartupPrompt: Boolean = false,
) {
    val remaining: Int? get() = count?.let { (goal - it).coerceAtLeast(0) }
    val progress: Float get() = count?.let { (it.toFloat() / goal.toFloat()).coerceIn(0f, 1f) } ?: 0f
    val unlocked: Boolean get() = count != null && count >= goal
}

/**
 * Shared live GitHub Star tracker and startup prompt preference store.
 * Races GitHub API + Shields.io JSON so shared-IP 403 rate limits never break the count.
 */
internal object OpenSourceStarRepository {
    private const val PREFS_NAME = "koreplay_open_source_star"
    private const val KEY_COUNT = "cached_source_repo_count_v2"
    private const val KEY_UPDATED_AT = "cached_source_repo_updated_at_v2"
    private const val KEY_NEVER_REMIND = "startup_never_remind"
    private const val CACHE_TTL_MS = 2 * 60 * 1000L

    private const val GITHUB_API = "https://api.github.com/repos/$OPEN_SOURCE_STAR_REPO"
    private const val SHIELDS_API = "https://img.shields.io/github/stars/$OPEN_SOURCE_STAR_REPO.json"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialized = AtomicBoolean(false)
    private val fetching = AtomicBoolean(false)

    private var appContext: Context? = null
    private var lastFetchAt: Long = 0L
    private var sessionDismissed: Boolean = false

    private val _state = MutableStateFlow(OpenSourceStarState())
    val state: StateFlow<OpenSourceStarState> = _state.asStateFlow()

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (initialized.compareAndSet(false, true)) {
            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val cached = if (prefs.contains(KEY_COUNT)) prefs.getInt(KEY_COUNT, -1).takeIf { it >= 0 } else null
            lastFetchAt = prefs.getLong(KEY_UPDATED_AT, 0L)
            // 千星计划已达成，旧版启动进度弹窗退役，由首页开源信封弹窗替代
            _state.update {
                it.copy(
                    count = cached ?: it.count,
                    showStartupPrompt = false,
                )
            }
        }
        refreshIfStale()
    }

    fun dismissStartupForSession() {
        sessionDismissed = true
        _state.update { it.copy(showStartupPrompt = false) }
    }

    fun dismissStartupForever(context: Context? = appContext) {
        sessionDismissed = true
        context?.applicationContext
            ?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            ?.edit()
            ?.putBoolean(KEY_NEVER_REMIND, true)
            ?.apply()
        _state.update { it.copy(showStartupPrompt = false) }
    }

    fun refreshIfStale(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && lastFetchAt > 0L && now - lastFetchAt < CACHE_TTL_MS && _state.value.count != null) {
            return
        }
        if (!fetching.compareAndSet(false, true)) return
        _state.update { it.copy(loading = true) }

        val exactDelivered = AtomicBoolean(false)
        val anyDelivered = AtomicBoolean(false)
        val remainingTasks = java.util.concurrent.atomic.AtomicInteger(2)

        fun finishOne(result: Int?, exact: Boolean) {
            val shouldAccept = if (result != null && result >= 0) {
                if (exact) {
                    exactDelivered.set(true)
                    anyDelivered.set(true)
                    true
                } else {
                    !exactDelivered.get() && anyDelivered.compareAndSet(false, true)
                }
            } else {
                false
            }
            if (shouldAccept && result != null) {
                val ts = System.currentTimeMillis()
                lastFetchAt = ts
                appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    ?.edit()
                    ?.putInt(KEY_COUNT, result)
                    ?.putLong(KEY_UPDATED_AT, ts)
                    ?.apply()
                _state.update { it.copy(count = result, loading = false, live = true) }
            }
            if (remainingTasks.decrementAndGet() == 0) {
                fetching.set(false)
                if (!anyDelivered.get()) {
                    _state.update { it.copy(loading = false) }
                }
            }
        }

        scope.launch { finishOne(fetchFromGitHub(), exact = true) }
        scope.launch { finishOne(fetchFromShields(), exact = false) }
    }

    private fun fetchFromGitHub(): Int? = runCatching {
        val conn = (URL(GITHUB_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Koreplay-Android")
        }
        try {
            if (conn.responseCode != 200) return@runCatching null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            if (json.has("stargazers_count")) json.getInt("stargazers_count") else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun fetchFromShields(): Int? = runCatching {
        val conn = (URL(SHIELDS_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6000
            readTimeout = 6000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "Koreplay-Android")
        }
        try {
            if (conn.responseCode != 200) return@runCatching null
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val raw = json.optString("value").ifBlank { json.optString("message") }
            parseShieldsCount(raw)
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun parseShieldsCount(raw: String): Int? {
        val cleaned = raw.trim().lowercase().replace(",", "")
        if (cleaned.isEmpty()) return null
        val match = Regex("^([\\d.]+)\\s*([km])?$").matchEntire(cleaned) ?: return null
        val base = match.groupValues[1].toDoubleOrNull() ?: return null
        val mul = when (match.groupValues[2]) {
            "m" -> 1_000_000.0
            "k" -> 1_000.0
            else -> 1.0
        }
        return (base * mul).toInt()
    }
}

internal fun openOpenSourceStarRepo(context: Context) {
    openExternalRepo(context, OPEN_SOURCE_STAR_URL)
}

internal fun openOpenSourcePluginSdkRepo(context: Context) {
    openExternalRepo(context, OPEN_SOURCE_PLUGIN_SDK_URL)
}

private fun openExternalRepo(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "无法打开浏览器，请访问 $url", Toast.LENGTH_LONG).show() }
}
