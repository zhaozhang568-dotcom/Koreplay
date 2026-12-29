package com.github.tvbox.osc.mobile.ui.settings

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import com.github.tvbox.osc.mobile.BuildConfig
import com.github.tvbox.osc.mobile.ui.tv.TvMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** 在线更新：查 GitHub Releases 最新正式版，下载 APK 后拉起系统安装器覆盖安装。 */
object AppUpdate {
    private const val LatestApi =
        "https://api.github.com/repos/zhaozhang568-dotcom/Koreplay/releases/latest"

    data class Release(
        val build: Int,
        val name: String,
        val apkUrl: String,
        val notes: String,
        val version: String = "",
        val target: String = "all",
    )

    suspend fun check(): Release? = withContext(Dispatchers.IO) {
        // 直连 GitHub API 在部分网络不通/超时，依次走加速镜像兜底（与下载同口径）
        val endpoints = listOf(
            "https://gh-proxy.com/" + LatestApi,
            LatestApi,
            "https://ghfast.top/" + LatestApi,
        )
        var fetched: JSONObject? = null
        for (endpoint in endpoints) {
            fetched = runCatching {
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 12000
                    instanceFollowRedirects = true
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Yingshiche")
                }
                try {
                    if (conn.responseCode != 200) null
                    else JSONObject(conn.inputStream.bufferedReader().readText())
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
            if (fetched != null) break
        }
        val json = fetched ?: return@withContext null
        val tag = json.optString("tag_name")
        val build = tag.substringAfterLast('-').toIntOrNull() ?: return@withContext null
        val assets = json.optJSONArray("assets") ?: return@withContext null
        var apkUrl = ""
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (asset.optString("name").endsWith(".apk")) {
                apkUrl = asset.optString("browser_download_url")
                break
            }
        }
        if (apkUrl.isBlank()) return@withContext null
        val name = json.optString("name", tag)
        val notes = json.optString("body")
        Release(build, name, apkUrl, notes, extractVersion(name, notes), extractTarget(notes))
    }

    private val versionPattern = Regex("""(?<!\d)(\d+\.\d+\.\d+)(?!\d)""")

    /** Release 标题优先，其次正文；都没有时留空，界面用 build 号兜底。 */
    fun extractVersion(name: String, notes: String): String =
        versionPattern.find(name)?.groupValues?.get(1)
            ?: versionPattern.find(notes)?.groupValues?.get(1)
            ?: ""

    private val targetPattern = Regex("""update-target:\s*(all|tv|mobile)""", RegexOption.IGNORE_CASE)

    /** 发布说明里的适用端标记；没标记的旧发布按通用包处理。 */
    fun extractTarget(notes: String): String =
        targetPattern.find(notes)?.groupValues?.get(1)?.lowercase() ?: "all"

    /** 按 x.y.z 逐段比较版本号；解析不了的段按 0 算。 */
    fun compareVersion(a: String, b: String): Int {
        val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
        val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val diff = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
            if (diff != 0) return diff
        }
        return 0
    }

    /**
     * 只认版本号：同版本哪怕构建号更高（例如只发 TV 修复的同版包）也不提示，
     * 避免手机端被电视端同版构建反复提醒。旧发布标题没带版本号时才退回构建号比较。
     */
    fun hasUpdate(release: Release): Boolean {
        if (release.build <= BuildConfig.UPDATE_BUILD) return false
        if (release.version.isBlank()) return true
        return compareVersion(release.version, BuildConfig.VERSION_NAME) > 0
    }

    /** 适用端区分：标了 tv 的发布只提醒电视，标了 mobile 的只提醒手机，all 两端都提醒。 */
    fun matchesDevice(context: Context, release: Release): Boolean = when (release.target) {
        "tv" -> TvMode.isTv(context)
        "mobile" -> !TvMode.isTv(context)
        else -> true
    }

    private const val PrefsName = "app_update_prompt"
    private const val IgnoredBuildKey = "ignored_build"

    /** 自动提示只在正式版出现；用户明确忽略过的同一 build 不再弹，更高 build 仍会提醒。 */
    fun shouldAutoPrompt(context: Context, release: Release): Boolean {
        if (BuildConfig.DEBUG || !hasUpdate(release) || !matchesDevice(context, release)) return false
        val ignored = context.getSharedPreferences(PrefsName, Context.MODE_PRIVATE)
            .getInt(IgnoredBuildKey, 0)
        return release.build > ignored
    }

    fun ignoreBuild(context: Context, release: Release) {
        context.getSharedPreferences(PrefsName, Context.MODE_PRIVATE)
            .edit()
            .putInt(IgnoredBuildKey, release.build)
            .apply()
    }

    suspend fun downloadAndInstall(context: Context, release: Release, onProgress: (String) -> Unit) {
        val file = withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "market-apks").apply { mkdirs() }
            val target = File(dir, "koreplay-update-${release.build}.apk")
            // 直连 GitHub 慢/不通时依次走加速镜像；覆盖安装有签名校验，镜像改包也装不上
            val urls = listOf(
                "https://gh-proxy.com/" + release.apkUrl,
                release.apkUrl,
                "https://ghfast.top/" + release.apkUrl,
            )
            var lastError: Exception? = null
            var downloaded = false
            for (url in urls) {
                try {
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15000
                        readTimeout = 30000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Yingshiche")
                    }
                    if (conn.responseCode !in 200..299) error("HTTP " + conn.responseCode)
                    val total = conn.contentLengthLong
                    conn.inputStream.use { input ->
                        target.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var done = 0L
                            var lastReport = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                done += read
                                if (done - lastReport >= 512 * 1024) {
                                    lastReport = done
                                    val label = if (total > 0) {
                                        "下载中 " + (done * 100 / total) + "%"
                                    } else {
                                        "下载中 " + (done / 1048576) + "MB"
                                    }
                                    withContext(Dispatchers.Main) { onProgress(label) }
                                }
                            }
                        }
                    }
                    if (target.length() < 1024 * 1024) error("文件太小")
                    downloaded = true
                    break
                } catch (e: Exception) {
                    lastError = e
                }
            }
            if (!downloaded) throw lastError ?: IllegalStateException("下载失败")
            target
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure {
            Toast.makeText(context, "无法打开安装器", Toast.LENGTH_SHORT).show()
        }
    }
}
