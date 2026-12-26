package com.github.tvbox.osc.mobile.node.projects.api

import android.content.Context
import com.github.tvbox.osc.mobile.bootstrap.CapabilityBootstrap
import com.github.tvbox.osc.mobile.security.ReleaseIntegrity

/** Stable host contract. Implementations are supplied by the independently installed Node plugin. */
object NodeProjectRuntime {
    const val API_VERSION = 1
    @Volatile private var instance: ProjectRuntime? = null

    fun available(): Boolean = CapabilityBootstrap.hasCapability("node") && runCatching {
        Class.forName("com.github.tvbox.osc.mobile.node.projects.EmbeddedProjectRuntime")
    }.isSuccess

    @Synchronized
    fun get(): ProjectRuntime {
        check(CapabilityBootstrap.hasCapability("node")) { "尚未安装 Node.js 运行时插件，请在插件管理中安装。" }
        ReleaseIntegrity.requireCapability("node")
        instance?.let { return it }
        val loaded = try {
            Class.forName("com.github.tvbox.osc.mobile.node.projects.EmbeddedProjectRuntime")
                .getField("INSTANCE").get(null) as ProjectRuntime
        } catch (error: ReflectiveOperationException) {
            throw IllegalStateException("当前 Node.js 插件不支持项目执行 API v$API_VERSION，请升级 Node.js 运行时插件。", error)
        } catch (error: LinkageError) {
            throw IllegalStateException("Node.js 项目执行接口不兼容，请升级本体和运行时插件。", error)
        }
        instance = loaded
        return loaded
    }
}

interface ProjectRuntime {
    suspend fun inspect(context: Context): RuntimeCapabilities
    /** Runs until exit. Events are delivered in order; callbacks must not block the executor. */
    suspend fun execute(context: Context, request: RuntimeRequest, onEvent: (RuntimeEvent) -> Unit): RuntimeResult
    suspend fun stop(taskId: String): Boolean
    fun runningTasks(): List<RuntimeTask>
}

data class RuntimeCapabilities(
    val available: Boolean,
    val nodeVersion: String = "",
    val npmVersion: String = "",
    val abi: String = "",
    val shellAvailable: Boolean = false,
    val maxConcurrentTasks: Int = 8,
    val message: String = "",
)

data class RuntimeRequest(
    val taskId: String,
    val projectId: String,
    val workingDirectory: String,
    val executable: String = "node",
    val arguments: List<String> = emptyList(),
    val environment: Map<String, String> = emptyMap(),
    val serviceMode: Boolean = false,
    val expectedPort: Int? = null,
    val startupTimeoutMs: Long = 30_000,
    val operation: String = "run",
    /** Zero means no overall limit. Startup timeout still applies to service mode. */
    val executionTimeoutMs: Long = 0,
    /** Original project root; workingDirectory may be any directory inside it. */
    val projectDirectory: String = workingDirectory,
)

enum class RuntimeEventKind { PREPARING, STARTED, STDOUT, STDERR, PORT, READY, EXIT, ERROR, STATUS }

data class RuntimeEvent(
    val kind: RuntimeEventKind,
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val pid: Int? = null,
    val port: Int? = null,
    val exitCode: Int? = null,
)

data class RuntimeResult(
    val taskId: String,
    val pid: Int?,
    val exitCode: Int?,
    val elapsedMs: Long,
    val stopped: Boolean = false,
    val timedOut: Boolean = false,
    val error: String? = null,
)

data class RuntimeTask(
    val taskId: String,
    val projectId: String,
    val pid: Int?,
    val operation: String,
    val startedAt: Long,
    val ports: List<Int> = emptyList(),
)
