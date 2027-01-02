package com.github.tvbox.osc.mobile.node

import android.content.Context
import android.util.Log
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import okhttp3.Request

/**
 * 每个 node 接口的运行目录：index.js / index.config.js / server_config.json / 运行时脚本。
 * 每个接口独立缓存时长，默认每次启动校验 MD5；
 * 有效期内直接复用。
 */
object NodeRuntimeFiles {
    private const val TAG = "NodeRuntimeFiles"
    private const val META_FILE = "nodejs_cache_meta.json"
    private const val CONFIG_CACHE = "config_cache.json"

    data class Prepared(val expectedMd5: String)

    suspend fun prepare(
        context: Context,
        url: String,
        dir: File,
        forceCheck: Boolean = false,
        onProgress: (String) -> Unit = {},
    ): Prepared = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        dir.mkdirs()
        NodeProfileStore.restoreDatabaseIfMissing(context, url, dir)
        if (NodeJsApiStore.isLocal(url)) {
            onProgress("正在准备 Node.js 本地源文件...")
            return@withContext prepareLocal(context, url, dir)
        }
        val auth = NodeJsApiStore.basicAuthHeader(url)
        val clean = NodeJsApiStore.stripBasicAuth(url)
        val base = clean.substringBeforeLast('/')
        val indexFile = File(dir, "index.js")
        val meta = readMeta(dir)

        val hasIndex = indexFile.exists() && indexFile.length() > 0
        val durationMs = NodeJsApiStore.cacheDurationMinutes(url) * 60_000L
        val age = System.currentTimeMillis() - meta.lastCheckedAt
        val fresh = hasIndex && !forceCheck && durationMs > 0 && age in 0..durationMs
        if (!fresh) {
            onProgress("正在校验 Node.js 源文件...")
            val expected = runCatching { fetchMd5(clean, auth) }.getOrNull()
            if (expected != null) {
                val local = if (hasIndex) md5File(indexFile) else ""
                if (local != expected) downloadIndex(base, auth, dir, expected, onProgress)
                writeMd5(dir, expected)
                meta.lastCheckedAt = System.currentTimeMillis()
                meta.expectedMd5 = expected
                writeMeta(dir, meta)
            } else if (!hasIndex) {
                throw NodeServiceException("下载 index.js.md5 失败，检查网络或接口地址")
            }
        }
        onProgress("正在准备 Node.js 配置文件...")
        ensureConfigFile(base, auth, dir)
        writeServerConfig(dir, base, auth)
        copyRuntimeScript(context, dir)
        Prepared(meta.expectedMd5)
    }

    fun configCache(dir: File): String? {
        val file = File(dir, CONFIG_CACHE)
        if (!file.exists()) return null
        return runCatching { JsonParser.parseString(file.readText()).asJsonObject.get("json")?.asString }.getOrNull()
    }

    fun writeConfigCache(dir: File, json: String) {
        runCatching {
            val payload = JsonObject().apply {
                addProperty("at", System.currentTimeMillis())
                addProperty("json", json)
            }
            atomicWrite(File(dir, CONFIG_CACHE), payload.toString())
        }
    }

    fun clearConfigCache(dir: File) {
        File(dir, CONFIG_CACHE).delete()
    }

    private fun prepareLocal(context: Context, url: String, dir: File): Prepared {
        val entry = NodeJsApiStore.localEntryFile(url, context)
            ?: throw NodeServiceException("无法读取 Node 配置原路径，请重新选择本地配置；系统未提供真实路径时请使用导入副本")
        val source = NodeJsApiStore.validateLocalPackage(entry)
        val sourceDir = source.entry.parentFile ?: throw NodeServiceException("无效的本地路径：$url")
        val sourceIndex = source.index
        val target = File(dir, "index.js")
        if (!target.isFile || target.length() != sourceIndex.length() || md5File(target) != source.expectedMd5) {
            val temp = File(dir, "index.js.tmp")
            try {
                sourceIndex.copyTo(temp, overwrite = true)
                if (md5File(temp) != source.expectedMd5) {
                    throw NodeServiceException("本地 Node 配置在读取时发生变化，请待文件保存完成后重试")
                }
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                }
                target.setLastModified(sourceIndex.lastModified())
            } finally {
                temp.delete()
            }
        }
        File(sourceDir, "index.config.js").takeIf { it.isFile && !File(dir, "index.config.js").exists() }
            ?.copyTo(File(dir, "index.config.js"), overwrite = true)
        atomicWrite(File(dir, "index.js.md5"), source.expectedMd5)
        copyRuntimeScript(context, dir)
        NodeProfileStore.restoreDatabaseIfMissing(context, url, dir)
        return Prepared(source.expectedMd5)
    }

    private fun ensureConfigFile(base: String, auth: String?, dir: File) {
        val configFile = File(dir, "index.config.js")
        // This file can be edited by the source's configuration center. A
        // bundle refresh is never permission to replace saved user settings.
        if (configFile.exists()) return
        // 配置拉不到会变成空站点：给足超时并重试一次，别一慢就吞掉
        var lastError: Throwable? = null
        for (attempt in 1..2) {
            val text = runCatching {
                httpGetText("$base/index.config.js", auth, readTimeoutMs = 8000, connectTimeoutMs = 5000)
            }.onFailure { lastError = it }.getOrNull()
            if (!text.isNullOrBlank()) {
                atomicWrite(configFile, text)
                return
            }
            if (text != null) return
        }
        Log.w(TAG, "index.config.js fetch failed: ${lastError?.message}")
    }

    private fun writeServerConfig(dir: File, base: String, auth: String?) {
        val origin = Regex("^(https?://[^/]+)").find(base)?.groupValues?.get(1) ?: base
        val payload = JsonObject().apply {
            addProperty("url", origin)
            addProperty("authorization", auth ?: "")
        }
        atomicWrite(File(dir, "server_config.json"), payload.toString())
    }

    private fun copyRuntimeScript(context: Context, dir: File) {
        NodeServiceManager.copyAssetIfChanged(context, "nodejs/run-bundle.cjs", File(dir, "run-bundle.cjs"))
        NodeServiceManager.copyAssetIfChanged(context, "nodejs/bundle-code-cache.cjs", File(dir, "bundle-code-cache.cjs"))
        NodeServiceManager.copyAssetIfChanged(context, "nodejs/startup-http-cache.cjs", File(dir, "startup-http-cache.cjs"))
    }

    private fun downloadIndex(base: String, auth: String?, dir: File, expectedMd5: String, onProgress: (String) -> Unit) {
        val target = File(dir, "index.js")
        val temp = File(dir, "index.js.tmp")
        val client = NodeServiceManager.httpClient.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
        // 断点续传 + 重试：电视网络一抖不用从零重下，临时文件保留进度
        var lastError: Exception? = null
        for (attempt in 1..3) {
            val existing = if (temp.isFile) temp.length() else 0L
            val request = Request.Builder().url("$base/index.js").get().apply {
                auth?.let { header("Authorization", it) }
                if (existing > 0) header("Range", "bytes=$existing-")
            }.build()
            try {
                val digest = MessageDigest.getInstance("MD5")
                client.newCall(request).execute().use { response ->
                    if (response.code() == 416) {
                        // 本地临时文件已不小于远端，丢弃重下
                        temp.delete()
                        throw IOException("range not satisfiable, restart download")
                    }
                    if (!response.isSuccessful) {
                        if (response.code() >= 500) throw IOException("HTTP ${response.code()}")
                        throw NodeServiceException("下载 index.js 失败：HTTP ${response.code()}")
                    }
                    val append = existing > 0 && response.code() == 206
                    if (append) {
                        FileInputStream(temp).use { input ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buf)
                                if (read < 0) break
                                digest.update(buf, 0, read)
                            }
                        }
                    }
                    val bodyLength = response.body()!!.contentLength()
                    val length = if (append && bodyLength > 0) existing + bodyLength else bodyLength
                    var downloaded = if (append) existing else 0L
                    var lastUpdate = 0L
                    DigestInputStream(response.body()!!.byteStream(), digest).use { input ->
                        FileOutputStream(temp, append).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                val now = android.os.SystemClock.elapsedRealtime()
                                if (now - lastUpdate >= 150 || downloaded == length) {
                                    val detail = if (length > 0) "${downloaded * 100 / length}%" else "${downloaded / 1024} KB"
                                    onProgress("正在下载 Node.js 源文件（$detail）")
                                    lastUpdate = now
                                }
                            }
                        }
                    }
                }
                val got = digest.digest().joinToString("") { "%02x".format(it) }
                if (expectedMd5.isNotEmpty() && got != expectedMd5) {
                    temp.delete()
                    throw NodeServiceException("index.js 校验失败，请稍后重试")
                }
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                Log.i(TAG, "index.js downloaded (${target.length()} bytes)")
                return
            } catch (error: NodeServiceException) {
                throw error
            } catch (error: IOException) {
                lastError = error
                Log.w(TAG, "index.js download attempt $attempt failed: ${error.message}")
                if (attempt < 3) onProgress("正在下载 Node.js 源文件（网络中断，正在重试 $attempt/3）...")
            }
        }
        throw NodeServiceException("下载 index.js 失败：${lastError?.message ?: "网络异常"}")
    }

    private fun fetchMd5(url: String, auth: String?): String {
        // 电视网络一慢旧的 2s/1.5s 第一步就超时：放宽并重试 3 次
        var lastError: Exception? = null
        repeat(3) {
            try {
                return normalizeMd5(httpGetText(url, auth, readTimeoutMs = 5000, connectTimeoutMs = 5000))
            } catch (error: Exception) {
                lastError = error
            }
        }
        throw lastError ?: NodeServiceException("下载 index.js.md5 失败")
    }

    private fun httpGetText(url: String, auth: String?, readTimeoutMs: Long, connectTimeoutMs: Long = 2000): String {
        val client = NodeServiceManager.httpClient.newBuilder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val request = Request.Builder().url(url).get().apply {
            auth?.let { header("Authorization", it) }
        }.build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw NodeServiceException("HTTP ${response.code()}")
            return response.body()?.string().orEmpty()
        }
    }

    private class Meta {
        var lastCheckedAt: Long = 0
        var expectedMd5: String = ""
    }

    private fun readMeta(dir: File): Meta {
        val file = File(dir, META_FILE)
        if (!file.exists()) return Meta()
        return runCatching {
            val obj = JsonParser.parseString(file.readText()).asJsonObject
            Meta().apply {
                lastCheckedAt = obj.get("lastCheckedAt")?.asLong ?: 0
                expectedMd5 = obj.get("expectedMd5")?.asString.orEmpty()
            }
        }.getOrDefault(Meta())
    }

    private fun writeMeta(dir: File, meta: Meta) {
        val obj = JsonObject().apply {
            addProperty("lastCheckedAt", meta.lastCheckedAt)
            addProperty("expectedMd5", meta.expectedMd5)
        }
        atomicWrite(File(dir, META_FILE), obj.toString())
    }

    private fun writeMd5(dir: File, value: String) {
        atomicWrite(File(dir, "index.js.md5"), value)
    }

    internal fun atomicWrite(target: File, text: String) {
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeText(text)
        if (!temp.renameTo(target)) {
            target.writeText(text)
            temp.delete()
        }
    }

    private fun normalizeMd5(value: String?): String =
        Regex("(?i)\\b[0-9a-f]{32}\\b").find(value.orEmpty())?.value?.lowercase()
            ?: throw NodeServiceException("index.js.md5 格式无效")

    private fun md5File(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
