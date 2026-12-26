package com.github.tvbox.osc.mobile.ui.settings

import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.util.concurrent.TimeUnit

internal const val KOREPLAY_REPO_OWNER = "ingriddaleusag-dotcom"
internal const val KOREPLAY_REPO_NAME = "Koreplay"
internal const val KOREPLAY_REPO_URL = "https://github.com/$KOREPLAY_REPO_OWNER/$KOREPLAY_REPO_NAME"
internal const val KOREPLAY_PULLS_URL = "$KOREPLAY_REPO_URL/pulls"
internal const val KOREPLAY_NEW_ISSUE_URL = "$KOREPLAY_REPO_URL/issues/new"

internal enum class MedalKind { LaurelStar, FacetDiamond, CrownCrest, ShieldSpark }

internal data class ContributorPr(
    val number: Int,
    val title: String,
    val mergedDate: String,
    val url: String = "$KOREPLAY_REPO_URL/pull/$number",
    val summary: String = "",
)

internal data class ContributorProfile(
    val login: String,
    val displayName: String,
    val avatarUrl: String,
    val localAssetPath: String? = null,
    val profileUrl: String,
    val medal: MedalKind = MedalKind.FacetDiamond,
    val prs: List<ContributorPr>,
)

internal data class RemoteMergedPr(
    val number: Int,
    val title: String,
    val mergedDate: String,
    val url: String,
    val login: String,
    val avatarUrl: String,
    val profileUrl: String,
)

/**
 * 开源贡献者数据：
 * - 内置已合入的社区 PR 快照与真实 GitHub 头像资产（离线与直连网络环境均即刻完整呈现）；
 * - 进入页面后静默从 GitHub 拉取新合入的社区 PR 并与内置名单合并去重。
 */
internal object ContributorsRepository {

    private const val CACHE_JSON_KEY = "mobile_contributors_prs_json"
    private const val CACHE_AT_KEY = "mobile_contributors_prs_at"
    private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    val builtin: List<ContributorProfile> = listOf(
        ContributorProfile(
            login = "savetti1987",
            displayName = "savetti1987",
            avatarUrl = "https://avatars.githubusercontent.com/u/70793049?v=4&s=240",
            localAssetPath = "contributors/savetti1987.png",
            profileUrl = "https://github.com/savetti1987",
            medal = MedalKind.LaurelStar,
            prs = listOf(
                ContributorPr(
                    number = 16,
                    title = "跨区域站内小窗播放（含 TMDB 内联）",
                    mergedDate = "2026-12-26",
                    summary = "将点播与 TMDB 内联会话提升到根层，支持可拖动、等比缩放与 16:9/9:16 切换的站内小窗。",
                ),
                ContributorPr(
                    number = 11,
                    title = "AI 字幕翻译与语音字幕",
                    mergedDate = "2026-12-25",
                    summary = "引入离线语音识别与多语种实时字幕翻译能力。",
                ),
            ),
        ),
        ContributorProfile(
            login = "shcqiu",
            displayName = "shcqiu",
            avatarUrl = "https://avatars.githubusercontent.com/u/22738753?v=4&s=240",
            localAssetPath = "contributors/shcqiu.jpg",
            profileUrl = "https://github.com/shcqiu",
            medal = MedalKind.FacetDiamond,
            prs = listOf(
                ContributorPr(
                    number = 15,
                    title = "网盘分享链接检测",
                    mergedDate = "2026-12-26",
                    summary = "支持夸克、UC、阿里、百度、115、123、天翼分享状态校验。",
                ),
            ),
        ),
        ContributorProfile(
            login = "24kbaby",
            displayName = "派大星",
            avatarUrl = "https://avatars.githubusercontent.com/u/38720688?v=4&s=240",
            localAssetPath = "contributors/24kbaby.jpg",
            profileUrl = "https://github.com/24kbaby",
            medal = MedalKind.CrownCrest,
            prs = listOf(
                ContributorPr(
                    number = 8,
                    title = "弹幕类型分级显示开关",
                    mergedDate = "2026-12-25",
                    summary = "支持滚动、顶部、底部与逆向弹幕独立控制。",
                ),
            ),
        ),
        ContributorProfile(
            login = "Gin0715",
            displayName = "Gin0715",
            avatarUrl = "https://avatars.githubusercontent.com/u/193784557?v=4&s=240",
            localAssetPath = "contributors/Gin0715.png",
            profileUrl = "https://github.com/Gin0715",
            medal = MedalKind.ShieldSpark,
            prs = listOf(
                ContributorPr(
                    number = 13,
                    title = "弹幕请求超时优化",
                    mergedDate = "2026-12-26",
                    summary = "延长慢速弹幕接口等待至 60 秒，减少误超时失败。",
                ),
            ),
        ),
    )

    /** 先读本地缓存与内置名单合并结果，无任何网络阻塞。 */
    fun cached(): List<ContributorProfile> {
        val raw = runCatching { Hawk.get<String?>(CACHE_JSON_KEY, null) }.getOrNull()
        if (raw.isNullOrBlank()) return builtin
        val remote = runCatching { parseGithubPullsJson(raw) }.getOrDefault(emptyList())
        return mergeContributors(builtin, remote)
    }

    /** 后台静默刷新社区已合并 PR（6 小时内命中缓存不重复请求）；失败静默沿用本地快照。 */
    suspend fun refresh(force: Boolean = false): List<ContributorProfile> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val lastAt = runCatching { Hawk.get(CACHE_AT_KEY, 0L) }.getOrDefault(0L)
        if (!force && now - lastAt < CACHE_TTL_MS) return@withContext cached()
        val url = "https://api.github.com/repos/$KOREPLAY_REPO_OWNER/$KOREPLAY_REPO_NAME/pulls?state=closed&sort=updated&direction=desc&per_page=50"
        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Koreplay-Android")
            .build()
        val raw = runCatching {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body()?.string()
            }
        }.getOrNull()
        if (raw.isNullOrBlank()) return@withContext cached()
        val remote = runCatching { parseGithubPullsJson(raw) }.getOrDefault(emptyList())
        if (remote.isNotEmpty()) {
            runCatching {
                Hawk.put(CACHE_JSON_KEY, raw)
                Hawk.put(CACHE_AT_KEY, now)
            }
        }
        mergeContributors(builtin, remote)
    }
}

internal fun parseGithubPullsJson(raw: String): List<RemoteMergedPr> {
    val array = JSONArray(raw)
    val out = ArrayList<RemoteMergedPr>(array.length())
    for (i in 0 until array.length()) {
        val obj = array.optJSONObject(i) ?: continue
        val mergedAt = obj.optString("merged_at", "")
        if (mergedAt.isBlank() || mergedAt == "null") continue
        val user = obj.optJSONObject("user") ?: continue
        val login = user.optString("login", "").trim()
        if (login.isEmpty() || login.equals(KOREPLAY_REPO_OWNER, ignoreCase = true)) continue
        if (user.optString("type", "").equals("Bot", ignoreCase = true)) continue
        val number = obj.optInt("number", 0)
        if (number <= 0) continue
        val title = cleanPrTitle(obj.optString("title", ""))
        val date = mergedAt.take(10)
        val url = obj.optString("html_url", "").ifBlank { "$KOREPLAY_REPO_URL/pull/$number" }
        val avatar = user.optString("avatar_url", "")
        val profile = user.optString("html_url", "").ifBlank { "https://github.com/$login" }
        out += RemoteMergedPr(
            number = number,
            title = title,
            mergedDate = date,
            url = url,
            login = login,
            avatarUrl = avatar,
            profileUrl = profile,
        )
    }
    return out
}

internal fun cleanPrTitle(raw: String): String = raw
    .trim()
    .replace(Regex("""^(?:feat|fix|chore|refactor|docs|style|perf)(?:\([^)]*\))?:\s*""", RegexOption.IGNORE_CASE), "")
    .trim()
    .ifEmpty { raw.trim() }

/**
 * 合并内置名单与远端同步的社区已合并 PR：
 * - 同 login 归并展示，内置 PR 保留精炼中文标题与简介；
 * - 新贡献者自动加入，按合入 PR 编号倒序排列。
 */
internal fun mergeContributors(
    builtin: List<ContributorProfile>,
    remote: List<RemoteMergedPr>,
): List<ContributorProfile> {
    val byLogin = LinkedHashMap<String, ContributorProfile>()
    builtin.forEach { profile -> byLogin[profile.login.lowercase()] = profile }
    remote.forEach { pr ->
        val key = pr.login.lowercase()
        val existing = byLogin[key]
        if (existing != null) {
            if (existing.prs.none { it.number == pr.number }) {
                val mergedPrs = (listOf(
                    ContributorPr(
                        number = pr.number,
                        title = pr.title,
                        mergedDate = pr.mergedDate,
                        url = pr.url,
                    ),
                ) + existing.prs).sortedByDescending { it.number }
                byLogin[key] = existing.copy(
                    avatarUrl = existing.avatarUrl.ifBlank { pr.avatarUrl },
                    prs = mergedPrs,
                )
            }
        } else {
            byLogin[key] = ContributorProfile(
                login = pr.login,
                displayName = pr.login,
                avatarUrl = pr.avatarUrl,
                localAssetPath = null,
                profileUrl = pr.profileUrl,
                prs = listOf(
                    ContributorPr(
                        number = pr.number,
                        title = pr.title,
                        mergedDate = pr.mergedDate,
                        url = pr.url,
                    ),
                ),
            )
        }
    }
    return byLogin.values.toList()
}
