package com.github.tvbox.osc.mobile.plugins.manager

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.mobile.bootstrap.CapabilityBootstrap
import com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller
import com.github.tvbox.osc.mobile.plugins.market.readMarketHostIdentity
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class PluginOperation { IDLE, DOWNLOADING, INSTALLING, REMOVING }

internal enum class PluginResultKind { SUCCESS, PARTIAL, ERROR, REMOVED }

internal data class PluginManagerResult(
    val id: Long,
    val kind: PluginResultKind,
    val title: String,
    val message: String,
    val restartRequired: Boolean = false,
    val retryUrl: String? = null,
)

internal data class PluginManagerState(
    val installed: List<PluginPackageInstaller.InstalledPlugin> = emptyList(),
    val loading: Boolean = true,
    val operation: PluginOperation = PluginOperation.IDLE,
    val progress: PluginDownloadProgress? = null,
    val result: PluginManagerResult? = null,
    val message: String? = null,
    val error: Boolean = false,
    val restartRequired: Boolean = false,
    val failures: Map<String, String> = CapabilityBootstrap.pluginFailures(),
    val hostVersion: String = "",
    val hostVersionKnown: Boolean = false,
    val hostVersionLabel: String = "正在读取本体版本…",
) {
    val busy: Boolean get() = operation != PluginOperation.IDLE
}

internal class PluginManagerViewModel(application: Application) : AndroidViewModel(application) {
    private val context = application
    private val downloader = PluginDownloader()
    private val mutableState = MutableStateFlow(PluginManagerState())
    val state = mutableState.asStateFlow()
    private var operationJob: Job? = null
    private val refreshVersion = AtomicInteger()
    private var resultSequence = 0L

    init { refresh() }

    fun refresh() {
        viewModelScope.launch { refreshInstalled() }
    }

    private suspend fun refreshInstalled() {
        val version = refreshVersion.incrementAndGet()
        try {
            val installed = withContext(Dispatchers.IO) { PluginPackageInstaller.installedPlugins(context) }
            val host = withContext(Dispatchers.IO) { readMarketHostIdentity(context) }
            rememberTitles(installed)
            mutableState.update { if (version == refreshVersion.get()) it.copy(installed = installed, loading = false,
                hostVersion = host.version, hostVersionKnown = host.versionKnown, hostVersionLabel = host.label) else it }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            mutableState.update { it.copy(loading = false, message = "无法读取已安装插件，请重试", error = true) }
        }
    }

    fun install(uri: Uri) = perform(PluginOperation.INSTALLING) {
        installPackage(uri)
    }

    /**
     * Installs several picked packages. Plugins updated together may need each other's new interfaces,
     * so a package rejected while an older companion is still installed is retried after the others.
     */
    fun installAll(uris: List<Uri>) {
        val unique = uris.distinct()
        if (unique.size <= 1) { unique.firstOrNull()?.let(::install); return }
        perform(PluginOperation.INSTALLING) {
            var pending = unique
            val done = mutableListOf<String>()
            var errors = emptyMap<Uri, String>()
            while (pending.isNotEmpty()) {
                val failed = linkedMapOf<Uri, String>()
                for ((index, uri) in pending.withIndex()) {
                    mutableState.update { it.copy(progress = PluginDownloadProgress((done.size + index + 1).toLong(), unique.size.toLong())) }
                    try {
                        val installed = withContext(Dispatchers.IO) { PluginPackageInstaller.install(context, uri) }
                        rememberTitles(listOf(installed))
                        done += installed.id
                        mutableState.update { it.copy(failures = it.failures - installed.id) }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        failed[uri] = installFailure(error)
                    }
                }
                errors = failed
                // Stop once a pass installs nothing new; retrying again cannot change the outcome.
                if (failed.size == pending.size) break
                pending = failed.keys.toList()
            }
            mutableState.update {
                val installedNames = done.distinct().joinToString("、") { id -> pluginTitle(id) }
                val summary = buildString {
                    if (done.isNotEmpty()) append("已安装 ").append(installedNames)
                    if (errors.isNotEmpty()) {
                        if (isNotEmpty()) append("\n")
                        append(errors.size).append(" 个未安装：").append(errors.values.distinct().joinToString("；"))
                    }
                    if (done.isNotEmpty()) append("\n重新打开应用后生效。")
                }
                val kind = when {
                    done.isEmpty() -> PluginResultKind.ERROR
                    errors.isNotEmpty() -> PluginResultKind.PARTIAL
                    else -> PluginResultKind.SUCCESS
                }
                val title = when (kind) {
                    PluginResultKind.SUCCESS -> "批量安装成功"
                    PluginResultKind.PARTIAL -> "部分插件安装完成"
                    else -> "插件安装失败"
                }
                it.copy(
                    result = PluginManagerResult(
                        id = ++resultSequence,
                        kind = kind,
                        title = title,
                        message = summary,
                        restartRequired = done.isNotEmpty(),
                    ),
                    message = null,
                    error = false,
                    restartRequired = it.restartRequired || done.isNotEmpty(),
                )
            }
            refreshInstalled()
        }
    }

    fun download(address: String) = perform(PluginOperation.DOWNLOADING, retryUrl = address) {
        var file: File? = null
        try {
            file = downloader.download(address, File(context.cacheDir, "plugin-downloads")) { progress ->
                mutableState.update { state ->
                    if (state.operation == PluginOperation.DOWNLOADING) state.copy(progress = progress) else state
                }
            }
            kotlin.coroutines.coroutineContext.ensureActive()
            mutableState.update { it.copy(operation = PluginOperation.INSTALLING, progress = null) }
            installPackage(Uri.fromFile(file))
        } finally {
            file?.delete()
        }
    }

    fun dismissMessage() {
        mutableState.update { it.copy(message = null, error = false, result = null) }
    }

    fun cancelDownload() {
        if (mutableState.value.operation == PluginOperation.DOWNLOADING) operationJob?.cancel()
    }

    fun remove(id: String) = perform(PluginOperation.REMOVING, failureTitle = "移除失败") {
        val removed = withContext(Dispatchers.IO) { PluginPackageInstaller.uninstall(context, id) }
        check(removed) { "无法移除插件文件，请重试" }
        val text = "${pluginTitle(id)}已移除，重新打开应用后生效。"
        mutableState.update {
            it.copy(
                result = PluginManagerResult(
                    id = ++resultSequence,
                    kind = PluginResultKind.REMOVED,
                    title = "插件已移除",
                    message = text,
                    restartRequired = true,
                ),
                message = null,
                error = false,
                restartRequired = true,
                failures = it.failures - id,
            )
        }
        refreshInstalled()
    }

    private suspend fun installPackage(uri: Uri) {
        val installed = withContext(Dispatchers.IO) { PluginPackageInstaller.install(context, uri) }
        rememberTitles(listOf(installed))
        val versionSuffix = installed.version.takeIf { it.isNotBlank() }?.let { " v$it" }.orEmpty()
        mutableState.update {
            it.copy(
                result = PluginManagerResult(
                    id = ++resultSequence,
                    kind = PluginResultKind.SUCCESS,
                    title = "安装成功",
                    message = "${pluginTitle(installed.id)}$versionSuffix 已安装完成，重新打开应用后生效。",
                    restartRequired = true,
                ),
                message = null,
                error = false,
                restartRequired = true,
                failures = it.failures - installed.id,
            )
        }
        refreshInstalled()
    }

    private fun perform(
        operation: PluginOperation,
        retryUrl: String? = null,
        failureTitle: String = "安装失败",
        work: suspend () -> Unit,
    ) {
        if (mutableState.value.busy) return
        mutableState.update { it.copy(operation = operation, progress = null, result = null, message = null, error = false) }
        operationJob = viewModelScope.launch {
            try {
                work()
            } catch (cancelled: CancellationException) {
                mutableState.update { it.copy(message = "已取消下载", error = false, result = null) }
                throw cancelled
            } catch (error: Exception) {
                val reason = installFailure(error)
                mutableState.update {
                    it.copy(
                        result = PluginManagerResult(
                            id = ++resultSequence,
                            kind = PluginResultKind.ERROR,
                            title = if (retryUrl != null && it.operation == PluginOperation.DOWNLOADING) "下载失败" else failureTitle,
                            message = reason,
                            retryUrl = retryUrl,
                        ),
                        message = null,
                        error = false,
                    )
                }
            } finally {
                mutableState.update { it.copy(operation = PluginOperation.IDLE, progress = null) }
            }
        }
    }
}

private fun installFailure(error: Exception): String = when (error) {
    is UnknownHostException -> "无法连接下载地址，请检查链接和网络"
    is SocketTimeoutException -> "下载超时，请重试"
    is SSLHandshakeException -> com.github.tvbox.osc.mobile.plugins.market.marketNetworkFailure(error)
    is ZipException -> "文件不是有效的插件包，请检查文件或下载链接"
    else -> error.message ?: "操作失败，请重试"
}

internal fun pluginTitle(id: String): String =
    extensionTitles[id]?.takeIf { it.isNotBlank() && it != id }
        ?: com.github.tvbox.osc.mobile.plugins.pluginDefaultTitle(id)
        ?: id

/** 扩展插件的显示名来自它自己的签名清单，读到已安装列表时登记 */
private val extensionTitles = java.util.concurrent.ConcurrentHashMap<String, String>()

private fun rememberTitles(plugins: List<PluginPackageInstaller.InstalledPlugin>) {
    plugins.filter { it.extension }.forEach { extensionTitles[it.id] = it.title }
}
