package com.github.tvbox.osc.mobile.node

import com.github.tvbox.osc.mobile.node.NodeJsSpiderService.NodeSpiderException
import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.mobile.data.network.awaitTextResponse
import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody

/**
 * node 接口运行时：
 * 1. 按 URL 准备 index.js（有缓存先启动，md5 只做限时检查）
 * 2. 复用常驻 libnode + service_manager，仅端口冲突时回收旧 Worker 并重试
 * 3. Worker 主动上报端口，/config 即就绪信号
 * 4. /msg 接收 toast / openInternalWebview / danmuPush / queryProfile / saveProfile / getPlayInfo
 */
object NodeJsSpiderEngine : NodePlugin {
    private const val TAG = "NodeJsSpider"
    private const val SERVICE_ID = "nodejs_spider"
    private const val SCRIPT_NAME = "run-bundle.cjs"
    // 首启引导壳要在 Worker 内现下载数 MB 本体才监听，预算给足 3 分钟；
    // Worker 真退出会在 awaitConfig 里按状态提前失败，不会干等满。
    private const val READY_TIMEOUT_MS = 180_000L
    private const val PROBE_INTERVAL_MS = 80L
    private const val INIT_ATTEMPT_TIMEOUT_MS = 8_000L
    private const val PENDING_DANMU_RETENTION_MS = 30_000L
    private const val DANMU_PUSH_DEDUPE_MS = 2_000L
    private const val TOAST_DEDUPE_MS = 5_000L

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()

    private val probeClient: OkHttpClient by lazy {
        NodeServiceManager.httpClient.newBuilder()
            .connectTimeout(800, TimeUnit.MILLISECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .build()
    }

    private fun localSpiderDispatcher(): Dispatcher = Dispatcher().apply {
        // OkHttp defaults to five requests per host. All Node calls target
        // 127.0.0.1, so the default silently serialized concurrent source requests.
        maxRequests = 64
        maxRequestsPerHost = 32
    }

    private val spiderClient: OkHttpClient by lazy {
        NodeServiceManager.httpClient.newBuilder()
            .dispatcher(localSpiderDispatcher())
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val initClient: OkHttpClient by lazy {
        NodeServiceManager.httpClient.newBuilder()
            .dispatcher(localSpiderDispatcher())
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(INIT_ATTEMPT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private val _state = MutableStateFlow(NodeServiceState())
    override val state: StateFlow<NodeServiceState> = _state.asStateFlow()

    @Volatile private var configUrl: String = ""
    @Volatile private var serverPort: Int = 0
    @Volatile private var currentConfig: JsonObject? = null
    @Volatile private var runtimeDir: File? = null
    @Volatile private var launchAtMs: Long = 0

    @Volatile private var generation = 0L

    @Volatile override var onToast: ((String) -> Unit)? = null
    @Volatile override var onOpenWebview: ((String) -> Unit)? = null
    @Volatile override var onDanmuPush: ((String) -> Unit)? = null

    private val danmuLock = Any()
    private var pendingDanmuUrl: String? = null
    private var pendingDanmuAt: Long = 0L
    private var lastDanmuUrl: String? = null
    private var lastDanmuAt: Long = 0L

    private val toastLock = Any()
    private var lastToastText: String = ""
    private var lastToastAt: Long = 0L

    private val profileSnapshotJobs = ConcurrentHashMap<String, Job>()
    private val recentNetworkLogs = ArrayDeque<String>()

    /** 当前接口可复用；仅确认端口冲突时才回收旧 Worker。 */
    private data class RunningInstance(
        val url: String,
        val dir: File,
        val serviceId: String,
        var port: Int,
        var config: JsonObject,
        var messageServer: MessageServer?,
        var messagePort: Int,
        var queueJob: Job? = null,
        val initializedSources: MutableSet<String> = ConcurrentHashMap.newKeySet(),
        val sourceInitLocks: ConcurrentHashMap<String, Mutex> = ConcurrentHashMap(),
    )

    private val runningInstances = ConcurrentHashMap<String, RunningInstance>()

    private fun serviceId(url: String): String = "$SERVICE_ID-${NodeJsApiStore.md5(NodeJsApiStore.normalizeUrlForCache(url)).take(16)}"


    override val serverBaseUrl: String
        get() = if (serverPort > 0) "http://127.0.0.1:$serverPort" else ""

    override fun isReady(): Boolean = serverPort > 0 && _state.value.phase == NodePhase.Ready

    /** 详情页开始监听时补发上次挂起的弹幕地址，超过 30 秒作废。 */
    override fun dispatchPendingDanmuPushIfAny() {
        val handler = onDanmuPush ?: return
        val url = synchronized(danmuLock) {
            val pending = pendingDanmuUrl ?: return
            if (System.currentTimeMillis() - pendingDanmuAt > PENDING_DANMU_RETENTION_MS) {
                pendingDanmuUrl = null
                pendingDanmuAt = 0L
                return
            }
            pending
        }
        handler(url)
    }

    /** 播放器已经接手这条推送，避免详情页重组/回前台时重复加载。 */
    override fun acknowledgeDanmuPush(url: String) {
        synchronized(danmuLock) {
            if (pendingDanmuUrl == url) {
                pendingDanmuUrl = null
                pendingDanmuAt = 0L
            }
        }
    }

    /** node /config 的 video.danmuSearchUrl，端口换成本次 Worker 实际端口。 */
    override fun danmuSearchUrl(): String? {
        val config = currentConfig ?: return null
        val video = config.get("video")?.takeIf { it.isJsonObject }?.asJsonObject
        val raw = (video?.get("danmuSearchUrl") ?: config.get("danmuSearchUrl"))
            ?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val port = serverPort
        if (port <= 0) return raw
        if (!raw.contains("://")) return "http://127.0.0.1:$port/${raw.trimStart('/')}"
        return runCatching {
            val uri = java.net.URI(raw)
            java.net.URI(
                "http", null, "127.0.0.1", port,
                uri.rawPath.ifEmpty { "/" }, uri.rawQuery, null,
            ).toString()
        }.getOrDefault(raw)
    }


    fun cacheDirFor(context: Context, url: String): File = NodeJsApiStore.cacheDirFor(context, url)

    /** 应用启动时预热；失败只记录，等首页/接口页重试 */
    override suspend fun warmup(context: Context) {
        val target = NodeJsApiStore.activeUrl()
        if (target.isEmpty()) return
        runCatching { init(context, target) }
            .onFailure { Log.w(TAG, "warmup failed: ${it.message}") }
    }

    override suspend fun init(context: Context, url: String, forceRefresh: Boolean) = withContext(Dispatchers.IO) {
        val target = url.trim()
        if (target.isEmpty()) throw NodeSpiderException("未配置 NodeJS 接口")
        if (!NodeJsApiStore.isNodeUrl(target)) {
            throw NodeSpiderException("NodeJS 接口地址应指向 index.js.md5")
        }
        if (isReadyFor(target) && !forceRefresh && runningInstances[target]?.let { alive(it.port) } == true) return@withContext
        lifecycleMutex.withLock {
            if (NodeJsApiStore.activeUrl() != target) throw NodeSpiderException("接口已切换，请重试")
            if (isReadyFor(target) && !forceRefresh && runningInstances[target]?.let { alive(it.port) } == true) return@withLock
            startLocked(context.applicationContext, target, forceRefresh)
        }
    }

    override suspend fun ensureReady(context: Context): Int {
        val target = NodeJsApiStore.activeUrl()
        if (target.isEmpty()) throw NodeSpiderException("未配置 NodeJS 接口")
        init(context, target)
        return serverPort
    }

    override suspend fun restart(context: Context): Int = withContext(Dispatchers.IO) { lifecycleMutex.withLock {
        val target = NodeJsApiStore.activeUrl()
        if (target.isEmpty()) throw NodeSpiderException("未配置 NodeJS 接口")
        stopInstanceLocked(target)
        startLocked(context.applicationContext, target, forceRefresh = false)
        serverPort
    } }

    override suspend fun stop() = withContext(Dispatchers.IO) { lifecycleMutex.withLock {
        runningInstances.keys.toList().forEach { stopInstanceLocked(it) }
        runningInstances.clear()
        clearActiveBinding()
        configUrl = ""
        setState(NodePhase.Idle, step = "已停止", url = "", port = 0, siteCount = 0, error = null)
    } }

    /** 只停 Worker，保留 libnode / service_manager，下次切换更快 */
    override suspend fun stopWorker() = withContext(Dispatchers.IO) { lifecycleMutex.withLock {
        stopWorkerLocked()
    } }

    /** 切到普通接口时解除 Node 绑定，但让已启动的各 Node Worker 留在进程内。 */
    override suspend fun deactivateActive() = withContext(Dispatchers.IO) {
        // 防堵：启动中途切走时不排队等 lifecycleMutex（首启最长等满预算，
        // 用户会被堵在切换弹窗里）。只解除绑定；启动流程收尾时会发现当前
        // 接口已切换并自己停掉 Worker，不会把站点合并回新接口。
        if (!lifecycleMutex.tryLock()) {
            clearActiveBinding()
            setState(NodePhase.Idle, step = "已停止", url = "", port = 0, siteCount = 0, error = null)
            return@withContext
        }
        try {
            clearActiveBinding()
            setState(NodePhase.Idle, step = "已停止", url = "", port = 0, siteCount = 0, error = null)
        } finally {
            lifecycleMutex.unlock()
        }
    }

    override suspend fun fetchAndMergeSites(context: Context, forceRefresh: Boolean): Int =
        withContext(Dispatchers.IO) {
            val target = NodeJsApiStore.activeUrl()
            if (target.isEmpty()) throw NodeSpiderException("未配置 NodeJS 接口")
            init(context.applicationContext, target, forceRefresh)
            val count = _state.value.siteCount
            if (count <= 0) throw NodeSpiderException("Node 接口返回 0 个站点")
            val hasNodeSites = ApiConfig.get().getSourceBeanList().any { ApiConfig.isNodeJsSource(it) }
            if (!hasNodeSites) currentConfig?.let { applyConfigJson(it.toString()) }
            NodeUiEvents.emitSitesMerged(_state.value.siteCount)
            _state.value.siteCount
        }

    /** 配置中心改完站点开关/排序后重新拉一次 /config，不重启 Worker */
    override suspend fun refreshConfig(context: Context): Int = withContext(Dispatchers.IO) {
        val target = NodeJsApiStore.activeUrl()
        if (target.isEmpty()) return@withContext 0
        if (!isReadyFor(target)) return@withContext fetchAndMergeSites(context)
        lifecycleMutex.withLock {
        if (!isReadyFor(target) || NodeJsApiStore.activeUrl() != target) return@withLock 0
        val instance = runningInstances[target] ?: return@withLock 0
        val json = getConfigAt(instance.port)
        instance.config = json
        currentConfig = json
        val count = applyConfigJson(json.toString())
        NodeRuntimeFiles.writeConfigCache(cacheDirFor(context, target), json.toString())
        NodeProfileStore.snapshotDatabase(context, target, cacheDirFor(context, target))
        NodeUiEvents.emitSitesMerged(count)
        count
        }
    }

    /** 用上次成功的 /config 先把站点铺出来，避免启动期间首页空白 */
    override suspend fun applyCachedSites(context: Context): Int = withContext(Dispatchers.IO) {
        val target = NodeJsApiStore.activeUrl()
        if (target.isEmpty()) return@withContext 0
        val json = NodeRuntimeFiles.configCache(cacheDirFor(context, target)) ?: return@withContext 0
        lifecycleMutex.withLock {
            if (NodeJsApiStore.activeUrl() != target || isReadyFor(target)) return@withLock _state.value.siteCount
            runCatching { applyConfigJson(json) }.getOrDefault(0)
        }
    }

    override suspend fun callSpider(
        key: String,
        type: Int,
        method: String,
        args: Map<String, Any?>,
        api: String?,
        expectedUrl: String?,
    ): JsonObject = withContext(Dispatchers.IO) {
        val context = App.getInstance()
        val target = NodeJsApiStore.activeUrl()
        if (target.isEmpty()) throw NodeSpiderException("未配置 NodeJS 接口")
        if (expectedUrl != null && expectedUrl != target) throw NodeSpiderException("请求所属接口已切换")
        if (!isReadyFor(target)) init(context, target)
        val instance = runningInstances[target] ?: throw NodeSpiderException("Node 服务未就绪")
        val sessionGeneration = generation
        val base = "http://127.0.0.1:${instance.port}"
        fun checkSession() {
            if (generation != sessionGeneration || !isReadyFor(target) || NodeJsApiStore.activeUrl() != target ||
                runningInstances[target] !== instance
            ) {
                throw NodeSpiderException("请求所属接口已切换")
            }
        }
        checkSession()
        try {
            val result = callInternal(instance, key, type, method, args, api, base, sessionGeneration)
            checkSession()
            result
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            checkSession()
            if (alive(instance.port)) throw error
            Log.w(TAG, "service dead, restarting worker: ${error.message}")
            lifecycleMutex.withLock {
                if (NodeJsApiStore.activeUrl() != target) throw NodeSpiderException("请求所属接口已切换")
                // Concurrent requests may observe the same death. Only the first
                // one rebuilds the worker; subsequent requests use its replacement.
                if (runningInstances[target] === instance) {
                    stopInstanceLocked(target)
                    startLocked(context, target, forceRefresh = false)
                }
            }
            if (!isReadyFor(target)) throw error
            val recovered = runningInstances[target] ?: throw error
            val recoveredGeneration = generation
            val result = callInternal(recovered, key, type, method, args, api,
                "http://127.0.0.1:${recovered.port}", recoveredGeneration)
            if (generation != recoveredGeneration || !isReadyFor(target) || NodeJsApiStore.activeUrl() != target) throw error
            result
        }
    }

    override suspend fun clearCache(context: Context, url: String, resetProfile: Boolean) = withContext(Dispatchers.IO) { lifecycleMutex.withLock {
        val wasActive = configUrl == url
        if (runningInstances.containsKey(url)) stopInstanceLocked(url)
        if (wasActive) {
            clearActiveBinding()
            setState(NodePhase.Idle, step = "", url = "", port = 0, siteCount = 0, error = null)
        }
        val directory = NodeJsApiStore.cacheDirFor(context, url)
        if (!directory.deleteRecursively()) throw NodeServiceException("无法清空该接口缓存目录")
        if (resetProfile) NodeProfileStore.clear(context, url)
    } }

    override suspend fun logs(context: Context, url: String): List<String> = withContext(Dispatchers.IO) {
        val dir = if (url.isNotEmpty()) NodeJsApiStore.cacheDirFor(context, url) else runtimeDir
        val lines = ArrayList<String>()
        if (dir != null) {
            File(dir, "startup_error.log").takeIf { it.exists() }?.let { lines += "startup_error: ${it.readText()}" }
            File(dir, "service.log").takeIf { it.exists() }?.let { file ->
                val tail = file.readLines().takeLast(120)
                lines += tail
            }
        }
        lines += NodeServiceManager.serviceLogs(limit = 80)
        lines += NodeServiceManager.managerLog(context, 60)
        synchronized(recentNetworkLogs) { lines += recentNetworkLogs.toList() }
        lines
    }

    // ── 启动流程 ─────────────────────────────────────────────────────────
    private suspend fun startLocked(context: Context, target: String, forceRefresh: Boolean) {
        val startAt = SystemClock.elapsedRealtime()
        runningInstances[target]?.let { existing ->
            // The manager may briefly report "starting"/no entry while a
            // resident worker is already listening (especially immediately
            // after switching away from another interface). The worker port
            // is the authoritative liveness signal for reuse; otherwise the
            // first return to A incorrectly tears down and starts A again.
            val workerAlive = alive(existing.port)
            val latestConfig = if (!forceRefresh && workerAlive) {
                runCatching { getConfigAt(existing.port) }.getOrNull()
            } else null
            if (!forceRefresh && workerAlive) {
                // A temporary /config failure is not a reason to kill a live
                // package; its last successful config can still restore sites.
                if (latestConfig != null) existing.config = latestConfig
                bindActive(existing)
                val count = applyConfigJson(existing.config.toString())
                val elapsed = SystemClock.elapsedRealtime() - startAt
                setState(NodePhase.Ready, step = "就绪", url = target, port = existing.port, siteCount = count,
                    error = null, perf = mapOf("reuse" to elapsed, "total" to elapsed))
                Log.i(TAG, "reused url=$target port=${existing.port} ${elapsed}ms")
                return
            }
            stopInstanceLocked(target)
        }
        launchAtMs = System.currentTimeMillis()
        val perf = LinkedHashMap<String, Long>()
        fun mark(name: String) {
            perf[name] = SystemClock.elapsedRealtime() - startAt
        }

        setState(
            NodePhase.Preparing,
            step = if (File(cacheDirFor(context, target), "index.js").exists()) "准备源文件" else "下载源文件",
            url = target,
            port = 0,
            siteCount = 0,
            error = null,
            perf = emptyMap(),
        )

        // 防堵标记：从这里到就绪/正常失败之间进程若强退，下次冷启动暂停自动启动
        NodeJsApiStore.markStartupPending(target)
        generation++
        configUrl = target
        serverPort = 0
        currentConfig = null
        val dir = cacheDirFor(context, target)
        runtimeDir = dir
        if (forceRefresh) File(dir, "startup-http-cache.json").delete()
        NodeJsApiStore.setActive(target)

        var startedMessageServer: MessageServer? = null
        val targetServiceId = serviceId(target)
        try {
            // libnode 预热和文件准备并行，首启不用串行等两件事。
            coroutineScope {
                val managerJob = async { NodeServiceManager.ensureManagerStarted(context) }
                val files = NodeRuntimeFiles.prepare(context, target, dir, forceRefresh) { step ->
                    setState(NodePhase.Preparing, step = step, url = target)
                }
                mark("prepare")
                startedMessageServer = createMessageServer(context, target, dir)
                setState(NodePhase.Starting, step = "正在启动 Node.js 服务...", url = target)
                managerJob.await()
                files
            }
            mark("manager")

            val env = buildMap {
                startedMessageServer?.let { put("T4_DART_MESSAGE_PORT", it.listeningPort.toString()) }
                put("NODE_ENV", "production")
                put("NODE_PATH", dir.absolutePath)
                put("T4_STARTUP_CACHE_TTL_MS", if (forceRefresh) "0" else
                    (NodeJsApiStore.cacheDurationMinutes(target) * 60_000L).toString())
                // The package owns its listening port; other instances are left untouched
                // unless startup confirms a port conflict and enters the retry path.
            }
            // 启动/下载期间每 5 秒把已等待时长写进状态，界面提示不假死
            val startTicker = scope.launch {
                while (true) {
                    delay(5_000L)
                    val st = _state.value
                    if (st.phase != NodePhase.Starting) break
                    val waited = (SystemClock.elapsedRealtime() - startAt) / 1000
                    setState(NodePhase.Starting,
                        step = "正在启动 Node.js...（已等待 ${waited} 秒，首次启动需下载源文件，请稍候）",
                        url = target)
                }
            }
            val ready = try {
                val reported = NodeServiceManager.startService(
                    context = context,
                    scriptPath = SCRIPT_NAME,
                    workingDir = dir.absolutePath,
                    env = env,
                    id = targetServiceId,
                )
                mark("worker")

                setState(NodePhase.Starting, step = "正在获取 Node.js 配置信息...", url = target)
                awaitConfig(context, dir, reported, targetServiceId)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (!hasPortConflict(dir, error)) throw error
                Log.w(TAG, "node start hit port conflict, stopping stale workers before retry: ${error.message}")
                runCatching { NodeServiceManager.stopService(targetServiceId) }
                    .onFailure { Log.w(TAG, "stop failed node worker before port retry: ${it.message}") }
                stopOtherWorkersLocked(target)
                setState(NodePhase.Starting, step = "端口被占用，正在回收旧 Node 服务并重试...", url = target)
                val retryReported = NodeServiceManager.startService(
                    context = context,
                    scriptPath = SCRIPT_NAME,
                    workingDir = dir.absolutePath,
                    env = env,
                    id = targetServiceId,
                )
                mark("workerRetry")
                awaitConfig(context, dir, retryReported, targetServiceId)
            } finally {
                startTicker.cancel()
            }
            mark("ready")

            if (NodeJsApiStore.activeUrl() != target) throw NodeSpiderException("接口已切换")

            val count = applyConfigJson(ready.second.toString())
            mark("merge")
            NodeRuntimeFiles.writeConfigCache(dir, ready.second.toString())
            mark("cache")
            NodeProfileStore.snapshotDatabase(context, target, dir)
            mark("snapshot")
            val instance = RunningInstance(
                url = target,
                dir = dir,
                serviceId = targetServiceId,
                port = ready.first,
                config = ready.second,
                messageServer = startedMessageServer,
                messagePort = startedMessageServer?.listeningPort ?: 0,
            )
            instance.queueJob = startQueuePolling(context, target, dir)
            runningInstances[target] = instance
            bindActive(instance)
            perf["total"] = SystemClock.elapsedRealtime() - startAt
            setState(
                NodePhase.Ready,
                step = "就绪",
                url = target,
                port = serverPort,
                siteCount = count,
                error = null,
                perf = perf,
            )
            NodeJsApiStore.clearStartupPending(target)
            Log.i(TAG, "ready port=${instance.port} sites=$count perf=$perf")
        } catch (error: Throwable) {
            // 正常失败/取消都清标记：只有进程没来得及走到这里（强退）才留标记
            NodeJsApiStore.clearStartupPending(target)
            val message = buildErrorMessage(context, dir, error)
            Log.e(TAG, "start failed: $message", error)
            withContext(NonCancellable) {
                runCatching { NodeServiceManager.stopService(targetServiceId) }
                runCatching { NodeServiceManager.waitForWorkerStop(targetServiceId) }
                runCatching { startedMessageServer?.stop() }
                profileSnapshotJobs.remove(target)?.cancelAndJoin()
                runningInstances.remove(target)
                if (configUrl == target) clearActiveBinding()
            }
            File(dir, "server_port.txt").delete()
            setState(
                NodePhase.Error,
                step = "",
                url = target,
                port = 0,
                siteCount = 0,
                error = message,
                perf = perf,
            )
            if (error is CancellationException) throw error
            throw NodeSpiderException(message)
        }
    }

    private suspend fun awaitConfig(context: Context, dir: File, reportedPort: Int, serviceId: String): Pair<Int, JsonObject> {
        val deadline = SystemClock.elapsedRealtime() + READY_TIMEOUT_MS
        val portFile = File(dir, "server_port.txt")
        val portsFile = File(dir, "server_ports.json")
        var lastError = ""
        var round = 0
        while (SystemClock.elapsedRealtime() < deadline) {
            val candidates = LinkedHashSet<Int>()
            if (reportedPort > 0) candidates.add(reportedPort)
            readFreshPort(portFile)?.let { candidates.add(it) }
            readObservedPorts(portsFile).forEach { candidates.add(it) }
            if (round % 10 == 0) {
                NodeServiceManager.getServicePort(serviceId)?.let { candidates.add(it) }
            }
            // Worker 已退出/报错就提前失败，不等满首启预算
            if (round % 12 == 11) {
                val info = NodeServiceManager.serviceStatus(serviceId)
                if (info != null && (info.status == "error" || info.status == "stopped")) {
                    throw NodeSpiderException(
                        info.lastError?.ifBlank { "Node 服务已退出" } ?: "Node 服务已退出")
                }
            }
            round++
            for (port in candidates) {
                try {
                    return port to getConfigAt(port)
                } catch (error: Exception) {
                    lastError = error.message.orEmpty()
                }
            }
            delay(PROBE_INTERVAL_MS)
        }
        throw NodeSpiderException(buildStartupTimeout(context, dir, lastError))
    }

    private fun readFreshPort(file: File): Int? {
        if (!file.exists()) return null
        if (file.lastModified() < launchAtMs - 1500) return null
        return file.readText().trim().toIntOrNull()?.takeIf { it > 0 }
    }

    private fun readObservedPorts(file: File): List<Int> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val root = JsonParser.parseString(file.readText()).asJsonObject
            root.getAsJsonArray("ports")
                ?.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asInt }
                ?.filter { it > 0 && it != 57575 }
                ?: emptyList()
        }.getOrDefault(emptyList())
    }

    private fun getConfigAt(port: Int): JsonObject {
        val request = Request.Builder().url("http://127.0.0.1:$port/config").get().build()
        probeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw NodeSpiderException("HTTP ${response.code()}")
            val text = response.body()?.string().orEmpty()
            val root = JsonParser.parseString(text).takeIf { it.isJsonObject }?.asJsonObject
                ?: throw NodeSpiderException("配置不是 JSON 对象")
            val hasSites = root.has("video") || root.has("sites")
            if (!hasSites) throw NodeSpiderException("接口未就绪")
            return root
        }
    }

    private fun buildStartupTimeout(context: Context, dir: File, lastError: String): String {
        val builder = StringBuilder("Node 服务就绪超时")
        if (lastError.isNotBlank()) builder.append("\n").append(lastError.take(200))
        File(dir, "startup_error.log").takeIf { it.exists() }?.let {
            builder.append("\n").append(it.readText().take(500))
        }
        File(dir, "service.log").takeIf { it.exists() }?.let {
            val tail = it.readLines().takeLast(12).joinToString("\n")
            if (tail.isNotBlank()) builder.append("\n").append(tail.take(700))
        }
        NodeServiceManager.managerLog(context, 20).takeIf { it.isNotEmpty() }?.let {
            builder.append("\n--- manager ---\n").append(it.joinToString("\n").take(700))
        }
        if (!NodeRuntime.isRunning()) {
            builder.append("\nNode 运行时已退出，请重启应用")
        }
        return builder.toString()
    }

    private fun buildErrorMessage(context: Context, dir: File, error: Throwable): String {
        val base = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        val builder = StringBuilder(base)
        File(dir, "startup_error.log").takeIf { it.exists() }?.let {
            builder.append("\n").append(it.readText().take(500))
        }
        NodeServiceManager.managerLog(context, 20).takeIf { it.isNotEmpty() }?.let {
            builder.append("\n--- manager ---\n").append(it.joinToString("\n").take(700))
        }
        if (!NodeRuntime.isRunning()) {
            builder.append("\nNode 运行时已退出，请重启应用")
        }
        return builder.toString()
    }

    /** 停止本地登记和管理器中除目标接口外的所有 Worker。 */
    private suspend fun stopOtherWorkersLocked(target: String) {
        runningInstances.keys
            .filter { it != target }
            .toList()
            .forEach { oldUrl ->
                runCatching { stopInstanceLocked(oldUrl) }
                    .onFailure { Log.w(TAG, "stop old node worker failed url=$oldUrl: ${it.message}") }
            }
        NodeServiceManager.stopOtherServices(serviceId(target))
    }

    private fun hasPortConflict(dir: File, error: Throwable): Boolean {
        val text = buildString {
            append(error.message.orEmpty())
            append('\n')
            listOf("startup_error.log", "service.log").forEach { name ->
                File(dir, name).takeIf { it.exists() && it.lastModified() >= launchAtMs - 2_000L }?.let {
                    append(runCatching { it.readText().takeLast(12_000) }.getOrDefault(""))
                }
            }
        }.lowercase()
        return text.contains("eaddrinuse") ||
            text.contains("address already in use") ||
            text.contains("address in use") ||
            text.contains("port is already in use")
    }

    private suspend fun stopWorkerLocked() {
        val target = configUrl
        if (target.isNotEmpty()) stopInstanceLocked(target)
        clearActiveBinding()
        setState(NodePhase.Idle, step = "已停止", url = "", port = 0, siteCount = 0, error = null)
    }

    private suspend fun stopInstanceLocked(url: String) {
        val instance = runningInstances[url]
        val id = instance?.serviceId ?: serviceId(url)
        instance?.queueJob?.cancelAndJoin()
        NodeServiceManager.stopService(id)
        NodeServiceManager.waitForWorkerStop(id)
        runningInstances.remove(url)
        if (instance != null) {
            instance.messageServer?.stop()
            profileSnapshotJobs.remove(url)?.cancelAndJoin()
            runCatching { NodeProfileStore.snapshotDatabase(App.getInstance(), url, instance.dir) }
            File(instance.dir, "server_port.txt").delete()
        }
        if (configUrl == url) clearActiveBinding()
    }

    private fun bindActive(instance: RunningInstance) {
        generation++
        configUrl = instance.url
        serverPort = instance.port
        currentConfig = instance.config
        runtimeDir = instance.dir
    }

    private fun clearActiveBinding() {
        generation++
        configUrl = ""
        serverPort = 0
        currentConfig = null
        runtimeDir = null
    }

    private fun isReadyFor(url: String): Boolean =
        configUrl == url && serverPort > 0 && _state.value.phase == NodePhase.Ready

    private fun setState(
        phase: NodePhase,
        step: String,
        url: String = _state.value.url,
        port: Int = _state.value.port,
        siteCount: Int = _state.value.siteCount,
        error: String? = _state.value.error,
        perf: Map<String, Long> = _state.value.perfMs,
    ) {
        _state.update {
            it.copy(
                phase = phase,
                step = step,
                url = url,
                port = port,
                siteCount = siteCount,
                error = error,
                perfMs = perf,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    private fun applyConfigJson(json: String): Int {
        val count = ApiConfig.get().applyNodeConfig(json)
        _state.update { it.copy(siteCount = count, updatedAt = System.currentTimeMillis()) }
        return count
    }

    // ── 爬虫调用 ─────────────────────────────────────────────────────────
    private suspend fun callInternal(
        instance: RunningInstance,
        key: String,
        type: Int,
        method: String,
        args: Map<String, Any?>,
        api: String?,
        base: String,
        sessionGeneration: Long,
    ): JsonObject {
        if (base.isEmpty()) throw NodeSpiderException("Node 服务未就绪")
        val cleanKey = key.removePrefix("nodejs_")
        val apiPath = api?.takeIf { it.startsWith("/spider/") }
            ?: "/spider/$cleanKey/$type"
        val sourceId = apiPath
        instance.sourceInitLocks.getOrPut(sourceId) { Mutex() }.withLock {
            if (!instance.initializedSources.contains(sourceId)) {
                try {
                    postJson("$base$apiPath/init", "{}", initClient)
                    instance.initializedSources.add(sourceId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // A missing init endpoint is allowed; cancellation is not a completed init.
                    instance.initializedSources.add(sourceId)
                    Log.i(TAG, "init $sourceId skipped: ${error.message}")
                }
            }
        }
        if (generation != sessionGeneration) throw NodeSpiderException("请求所属接口已切换")
        val sanitized = args.filterValues { it != null }
        val body = if (sanitized.isEmpty()) "{}" else gson.toJson(sanitized)
        val startedAt = SystemClock.elapsedRealtime()
        val text = postJson("$base$apiPath/$method", body, spiderClient)
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        if (elapsed > 2000) Log.i(TAG, "slow call $cleanKey/$method ${elapsed}ms")
        val parsed = runCatching { JsonParser.parseString(text) }.getOrNull()
        return when {
            parsed == null -> JsonObject().apply { addProperty("data", text) }
            parsed.isJsonObject -> parsed.asJsonObject
            else -> JsonObject().apply { add("data", parsed) }
        }
    }

    private suspend fun postJson(url: String, body: String, client: OkHttpClient): String {
        val request = Request.Builder()
            .url(url)
            .post(RequestBody.create(MediaType.parse("application/json; charset=utf-8"), body))
            .build()
        val response = client.newCall(request).awaitTextResponse()
        if (!response.isSuccessful) {
            throw NodeSpiderException("HTTP ${response.code} $url\n${response.body.take(200)}")
        }
        return response.body
    }

    private fun alive(port: Int): Boolean {
        if (port <= 0) return false
        return runCatching {
            val request = Request.Builder().url("http://127.0.0.1:$port/check").get().build()
            // A package may not implement /check; any response proves the listener is alive.
            probeClient.newCall(request).execute().use { true }
        }.getOrDefault(false)
    }

    // ── 壳层消息 ─────────────────────────────────────────────────────────
    private class MessageServer(private val handler: (JsonObject) -> JsonObject) :
        NanoHTTPD("127.0.0.1", 0) {
        override fun serve(session: IHTTPSession): Response {
            if (session.method != Method.POST || session.uri != "/msg") {
                return newFixedLengthResponse(
                    Response.Status.NOT_FOUND, "application/json",
                    """{"success":false,"error":"Not Found"}""",
                )
            }
            val response = try {
                // NanoHTTPD keeps HTTP connections alive. Reading until EOF waits
                // for the client to close while the client waits for our reply.
                val body = readUtf8Body(session)
                val parsed = JsonParser.parseString(body.ifBlank { "{}" })
                if (parsed.isJsonObject) handler(parsed.asJsonObject) else JsonObject()
            } catch (error: Exception) {
                Log.w(TAG, "message failed", error)
                JsonObject().apply { addProperty("success", false) }
            }
            return newFixedLengthResponse(Response.Status.OK, "application/json", response.toString())
        }

        /** NanoHTTPD 把 application/json 当 US-ASCII 解，中文会变成问号；这里按 Content-Length 自己读 UTF-8。 */
        private fun readUtf8Body(session: IHTTPSession): String {
            val length = session.headers["content-length"]?.trim()?.toIntOrNull() ?: -1
            if (length <= 0) {
                val files = HashMap<String, String>()
                session.parseBody(files)
                return files["postData"].orEmpty()
            }
            val bytes = ByteArray(length)
            var offset = 0
            val input = session.inputStream
            while (offset < length) {
                val read = input.read(bytes, offset, length - offset)
                if (read <= 0) break
                offset += read
            }
            return String(bytes, 0, offset, Charsets.UTF_8)
        }
    }

    private fun createMessageServer(context: Context, target: String, dir: File): MessageServer? {
        return runCatching {
            val server = MessageServer { message -> handleNodeMessage(context.applicationContext, target, dir, message) }
            server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
            Log.i(TAG, "message server for ${serviceId(target)} on :${server.listeningPort}")
            server
        }.onFailure {
            Log.w(TAG, "message server unavailable: ${it.message}")
        }.getOrNull()
    }

    private fun handleNodeMessage(context: Context, target: String, dir: File, message: JsonObject): JsonObject {
        val isActive = NodeJsApiStore.activeUrl() == target && configUrl == target
        val action = message.get("action")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        val opt = message.get("opt")?.takeIf { it.isJsonObject }?.asJsonObject
        return when (action) {
            "toast" -> {
                if (!isActive) return ok()
                val text = opt?.get("message")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (text.isNotEmpty() && shouldShowToast(text)) onToast?.invoke(text)
                ok()
            }
            "openInternalWebview" -> {
                if (!isActive) return ok()
                val url = opt?.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (url.isNotEmpty()) onOpenWebview?.invoke(url)
                ok()
            }
            "danmuPush" -> {
                if (!isActive) return ok()
                val url = opt?.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                if (url.isNotEmpty()) handleDanmuPush(url)
                ok()
            }
            // The source's on-disk database is authoritative.
            // Replaying an older shell snapshot can overwrite a newer local save.
            "queryProfile" -> JsonObject()
            "saveProfile" -> {
                if (opt != null) {
                    NodeProfileStore.save(context, target, opt)
                        profileSnapshotJobs.remove(target)?.cancel()
                        profileSnapshotJobs[target] = scope.launch {
                            delay(600)
                            NodeProfileStore.snapshotDatabase(context, target, dir)
                        }
                }
                ok()
            }
            "getPlayInfo" -> buildNodePlayInfo(App.getInstance().vodInfo)
            "t4NetworkLog" -> {
                if (opt != null) {
                    val line = "${opt.get("method")?.asString ?: "GET"} ${opt.get("url")?.asString.orEmpty()} " +
                        "${opt.get("statusCode")?.asInt ?: 0} ${opt.get("durationMs")?.asLong ?: 0}ms"
                    synchronized(recentNetworkLogs) {
                        recentNetworkLogs.addLast(line)
                        while (recentNetworkLogs.size > 100) recentNetworkLogs.removeFirst()
                    }
                    recoverDanmuPushFromNetworkLog(opt)
                }
                ok()
            }
            else -> ok()
        }
    }

    /** 同一句提示在很短时间内会从 HTTP 消息服务和控制台队列各来一次，只弹一次。 */
    private fun shouldShowToast(text: String): Boolean {
        val now = System.currentTimeMillis()
        synchronized(toastLock) {
            if (text == lastToastText && now - lastToastAt < TOAST_DEDUPE_MS) return false
            lastToastText = text
            lastToastAt = now
            return true
        }
    }

    private fun handleDanmuPush(url: String) {
        val now = System.currentTimeMillis()
        synchronized(danmuLock) {
            if (lastDanmuUrl == url && now - lastDanmuAt < DANMU_PUSH_DEDUPE_MS) return
            lastDanmuUrl = url
            lastDanmuAt = now
            pendingDanmuUrl = url
            pendingDanmuAt = now
        }
        Log.i(TAG, "danmu push: $url")
        onDanmuPush?.invoke(url)
    }

    /** 消息服务不可用时，弹幕推送只在 t4NetworkLog 的请求体里留下痕迹。 */
    private fun recoverDanmuPushFromNetworkLog(opt: JsonObject) {
        val rawBody = opt.get("body") ?: return
        val bodyObject = rawBody.takeIf { it.isJsonObject }?.asJsonObject
        val bodyText = rawBody.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
        if (bodyObject == null && (bodyText.isBlank() || !bodyText.contains("danmuPush"))) return
        runCatching {
            val message = bodyObject ?: JsonParser.parseString(bodyText).asJsonObject
            if (message.get("action")?.asString != "danmuPush") return
            val pushOpt = message.get("opt")?.takeIf { it.isJsonObject }?.asJsonObject ?: return
            val url = pushOpt.get("url")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (url.isNotEmpty()) {
                Log.i(TAG, "danmu push recovered from network log")
                handleDanmuPush(url)
            }
        }.onFailure { Log.w(TAG, "network log danmuPush parse failed: ${it.message}") }
    }

    private fun ok(): JsonObject = JsonObject().apply { addProperty("success", true) }

    private fun startQueuePolling(context: Context, target: String, dir: File): Job = scope.launch {
            val queue = File(dir, "message_queue.jsonl")
            var offset = 0L
            var pending = ""
            while (true) {
                delay(800)
                if (!queue.exists()) continue
                if (queue.length() < offset) { offset = 0; pending = "" }
                val content = runCatching {
                    java.io.RandomAccessFile(queue, "r").use { file ->
                        file.seek(offset)
                        val bytes = ByteArray((file.length() - offset).coerceAtMost(1024 * 1024).toInt())
                        file.readFully(bytes)
                        offset += bytes.size
                        bytes.toString(Charsets.UTF_8)
                    }
                }.getOrNull().orEmpty()
                if (content.isBlank()) continue
                pending += content
                val lastNewline = pending.lastIndexOf('\n')
                if (lastNewline < 0) continue
                val complete = pending.substring(0, lastNewline)
                pending = pending.substring(lastNewline + 1)
                complete.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
                    runCatching {
                        val parsed = JsonParser.parseString(line)
                        if (parsed.isJsonObject) handleNodeMessage(context, target, dir, parsed.asJsonObject)
                    }
                }
            }
    }
}
