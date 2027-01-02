package com.github.tvbox.osc.mobile.node

import android.content.Context
import android.util.Log
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

/**
 * Node 服务管理器：整个进程只启动一次 libnode，跑 service_manager.cjs；
 * 每个爬虫包在独立 Worker Thread 里运行。确认端口冲突时才回收旧 Worker 并重试。
 */
object NodeServiceManager {
    private const val TAG = "NodeServiceManager"
    private const val SERVICE_ID = "nodejs_spider"

    /** 管理端口文件轮询（50ms × 600 = 30s，慢电视首启 libnode 给足时间） */
    private const val MANAGER_PORT_ATTEMPTS = 600
    private const val POLL_MS = 50L

    data class ServiceInfo(
        val id: String,
        val port: Int,
        val status: String,
        val workingDir: String?,
        val lastError: String?,
        val startedAt: Long,
    )

    private val jsonMedia = MediaType.parse("application/json; charset=utf-8")!!

    private val controlClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val localClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    /** 下载 / 远程请求 */
    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    @Volatile private var controlPort = 0
    private val startMutex = Mutex()
    private var managerDir: File? = null

    val isManagerRunning: Boolean get() = controlPort > 0
    private val controlBase: String get() = "http://127.0.0.1:$controlPort"

    fun managerDirPath(context: Context): File =
        File(context.filesDir, "node_service_manager").apply { mkdirs() }

    suspend fun ensureManagerStarted(context: Context) {
        startMutex.withLock {
            if (controlPort > 0 && health(controlPort)) return
            controlPort = 0
            startManager(context)
        }
    }

    private suspend fun startManager(context: Context) {
        val dir = managerDirPath(context)
        managerDir = dir
        copyAssetIfChanged(context, "nodejs/service_manager.cjs", File(dir, "service_manager.cjs"))
        copyAssetIfChanged(context, "nodejs/worker_entry.cjs", File(dir, "worker_entry.cjs"))
        val alreadyRunning = NodeRuntime.isRunning()
        if (!alreadyRunning) File(dir, "service_manager_port.txt").delete()

        val scriptDir = dir.absolutePath.replace('\\', '/')
        val scriptPath = "$scriptDir/service_manager.cjs"
        val code = buildString {
            append("const path = require('path');\n")
            append("const fs = require('fs');\n")
            append("const scriptDir = '").append(scriptDir.replace("'", "\\'")).append("';\n")
            append("try { process.chdir(scriptDir); } catch (e) { console.error('chdir failed:', e.message); }\n")
            append("global.__dirname = scriptDir;\n")
            append("try { require('").append(scriptPath.replace("'", "\\'")).append("'); }\n")
            append("catch (error) { console.error('service manager load failed:', error.message); }\n")
        }
        Log.i(TAG, "starting embedded node runtime")
        val rc = if (alreadyRunning) 0 else NodeRuntime.start(listOf("node", "-e", code))
        if (rc != 0) {
            throw NodeServiceException(NodeRuntime.describeCode(rc))
        }

        val portFile = File(dir, "service_manager_port.txt")
        var port = 0
        for (i in 0 until MANAGER_PORT_ATTEMPTS) {
            if (portFile.exists()) {
                val value = runCatching { portFile.readText().trim().toInt() }.getOrDefault(0)
                if (value > 0) {
                    port = value
                    if (health(value)) break
                }
            }
            if (i == MANAGER_PORT_ATTEMPTS - 1) break
            delay(POLL_MS)
        }
        if (port <= 0 || !health(port)) {
            throw NodeServiceException("Node 运行时启动失败（管理端口未就绪）")
        }
        controlPort = port
        Log.i(TAG, "manager ready on $controlPort")
    }

    /** 启动 / 重启 worker，返回端口（0 表示 worker 未及时上报，调用方继续探测） */
    suspend fun startService(
        context: Context,
        scriptPath: String,
        workingDir: String,
        env: Map<String, String>,
        id: String = SERVICE_ID,
    ): Int {
        ensureManagerStarted(context)
        val payload = JsonObject().apply {
            addProperty("id", id)
            addProperty("scriptPath", scriptPath)
            addProperty("workingDir", workingDir)
            add("env", com.google.gson.Gson().toJsonTree(env))
        }
        val request = Request.Builder()
            .url("$controlBase/start")
            .post(RequestBody.create(jsonMedia, payload.toString()))
            .build()
        controlClient.newCall(request).execute().use { response ->
            val text = response.body()?.string().orEmpty()
            val json = runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
            if (!response.isSuccessful || json?.get("success")?.asBoolean != true) {
                val error = json?.get("error")?.takeIf { it.isJsonPrimitive }?.asString
                    ?: "HTTP ${response.code()}"
                throw NodeServiceException("启动 Node 服务失败：$error")
            }
            val port = json.get("port")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
            if (port > 0) return port
        }
        return pollServicePort(id)
    }

    suspend fun stopService(id: String = SERVICE_ID) {
        if (controlPort <= 0) return
            val body = JsonObject().apply { addProperty("id", id) }
            val request = Request.Builder()
                .url("$controlBase/stop")
                .post(RequestBody.create(jsonMedia, body.toString()))
                .build()
            controlClient.newBuilder().callTimeout(6, TimeUnit.SECONDS).build()
                .newCall(request).execute().use { response ->
                val result = JsonParser.parseString(response.body()?.string().orEmpty()).asJsonObject
                if (!response.isSuccessful || result.get("success")?.asBoolean != true) {
                    throw NodeServiceException("停止 Node 服务失败：HTTP ${response.code()}")
                }
                Log.i(TAG, "stopService $id -> ${response.code()}")
            }
    }

    /** 停止除 keepId 外的所有 Worker，清理切换接口时遗留的端口占用。 */
    suspend fun stopOtherServices(keepId: String) {
        listServices()
            .map { it.id }
            .filter { it.isNotBlank() && it != keepId }
            .distinct()
            .forEach { id ->
                runCatching { stopService(id) }
                    .onFailure { Log.w(TAG, "stop stale service $id failed: ${it.message}") }
            }
    }

    suspend fun listServices(): List<ServiceInfo> {
        if (controlPort <= 0) return emptyList()
        return runCatching {
            val request = Request.Builder().url("$controlBase/list").get().build()
            localClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val root = JsonParser.parseString(response.body()?.string()).asJsonObject
                val array = root.getAsJsonArray("services") ?: return emptyList()
                array.mapNotNull { element ->
                    val obj = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    ServiceInfo(
                        id = obj.get("id")?.asString.orEmpty(),
                        port = obj.get("port")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0,
                        status = obj.get("status")?.asString.orEmpty(),
                        workingDir = obj.get("workingDir")?.takeIf { it.isJsonPrimitive }?.asString,
                        lastError = obj.get("lastError")?.takeIf { it.isJsonPrimitive }?.asString,
                        startedAt = obj.get("startedAt")?.takeIf { it.isJsonPrimitive }?.asLong ?: 0,
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun serviceStatus(id: String = SERVICE_ID): ServiceInfo? =
        listServices().firstOrNull { it.id == id }

    suspend fun getServicePort(id: String = SERVICE_ID): Int? =
        serviceStatus(id)?.takeIf { it.status == "running" && it.port > 0 }?.port

    suspend fun serviceLogs(id: String = SERVICE_ID, limit: Int = 200): List<String> {
        if (controlPort <= 0) return emptyList()
        return runCatching {
            val request = Request.Builder().url("$controlBase/logs?id=$id&limit=$limit").get().build()
            localClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyList()
                val root = JsonParser.parseString(response.body()?.string()).asJsonObject
                root.getAsJsonArray("lines")?.map { it.asString } ?: emptyList()
            }
        }.getOrDefault(emptyList())
    }

    suspend fun health(): JsonObject? = if (controlPort <= 0) null else healthJson(controlPort)

    /** 管理器自己的日志（libnode 启动阶段的错误只能落在这里） */
    fun managerLog(context: Context, maxLines: Int = 80): List<String> {
        val file = File(managerDirPath(context), "manager.log")
        if (!file.exists()) return emptyList()
        return runCatching { file.readLines().takeLast(maxLines) }.getOrDefault(emptyList())
    }

    private fun health(port: Int): Boolean = healthJson(port) != null

    private fun healthJson(port: Int): JsonObject? {
        if (port <= 0) return null
        return runCatching {
            val request = Request.Builder().url("http://127.0.0.1:$port/health").get().build()
            localClient.newBuilder()
                .connectTimeout(1, TimeUnit.SECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .build()
                .newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return null
                    JsonParser.parseString(response.body()?.string()).asJsonObject
                }
        }.getOrNull()
    }

    private suspend fun pollServicePort(id: String): Int {
        // 端口没及时上报不等于失败：调用方 awaitConfig 会继续探测到首启预算
        repeat(10) {
            getServicePort(id)?.let { return it }
            delay(100)
        }
        return 0
    }

    /** 资产只在内容变化时写盘 */
    fun copyAssetIfChanged(context: Context, assetPath: String, target: File) {
        val bytes = context.applicationContext.assets.open(assetPath).use { it.readBytes() }
        if (target.exists() && target.length() == bytes.size.toLong() && target.readBytes().contentEquals(bytes)) return
        target.parentFile?.mkdirs()
        val temp = File(target.parentFile, "${target.name}.tmp")
        temp.writeBytes(bytes)
        if (!temp.renameTo(target)) {
            target.writeBytes(bytes)
            temp.delete()
        }
        Log.i(TAG, "asset $assetPath updated (${bytes.size} bytes)")
    }

    suspend fun waitForWorkerStop(id: String = SERVICE_ID) {
        repeat(20) {
            val info = serviceStatus(id)
            if (info == null || info.status != "running") return
            delay(100)
        }
    }

    fun isConnectionRefused(error: Throwable): Boolean =
        error is IOException && (error.message?.contains("refused") == true ||
            error.message?.contains("Failed to connect") == true)
}

class NodeServiceException(message: String) : Exception(message)
