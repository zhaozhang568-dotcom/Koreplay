package com.github.tvbox.osc.mobile.data

import android.app.Activity
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.mobile.node.NodeJsSpiderService
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

sealed interface ApiStatus {
    data object Idle : ApiStatus
    data class Loading(val step: String = "正在切换接口...") : ApiStatus
    data class Ok(val message: String) : ApiStatus
    data class Fail(val message: String) : ApiStatus
}

/** 一条已保存的接口，存储格式同 core：名字 + 制表符 + 地址 */
data class ApiLine(val name: String, val url: String, val raw: String) {
    val isNode: Boolean get() = NodeJsApiStore.isNodeUrl(url)
}

/** 接口配置列表；node 接口与普通接口共用一份列表 */
class ApiConfigViewModel : ViewModel() {
    // Shared across page/view-model recreation. A late stop/rollback must never
    // tear down a service started by a subsequent selection.
    companion object {
        private val activationMutex = Mutex()
        // 防堵：正在启动的切换可以被下一次切换取消。Node 首启最长等满预算，
        // 若切换不可取消，用户点错猫源就被堵在弹窗里连原接口都切不回去。
        @Volatile private var activationJob: Job? = null
        @Volatile private var activationGeneration = 0
    }

    private val _lines = MutableStateFlow<List<ApiLine>>(emptyList())
    val lines: StateFlow<List<ApiLine>> = _lines.asStateFlow()

    private val _activeUrl = MutableStateFlow("")
    val activeUrl: StateFlow<String> = _activeUrl.asStateFlow()

    private val _status = MutableStateFlow<ApiStatus>(ApiStatus.Idle)
    val status: StateFlow<ApiStatus> = _status.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        _activeUrl.value = HistoryHelper.getApiUrl()
        _lines.value = readLines().map {
            ApiLine(HistoryHelper.getApiLineName(it), HistoryHelper.getApiLineUrl(it), it)
        }
    }

    /** 批量导入本地 py/js，并生成聚合的“自定义站源”接口。 */
    fun importLocalScripts(
        activity: Activity,
        uris: List<Uri>,
        onDone: (Int) -> Unit = {},
    ) {
        viewModelScope.launch {
            val count = withContext(Dispatchers.IO) {
                LocalScriptSourceStore.importUris(activity.applicationContext, uris)
            }
            if (count <= 0) {
                onDone(0)
                return@launch
            }
            ensureCustomSourceLine()
            activate(activity, LocalScriptSourceStore.aggregateApi()) {
                onDone(count)
            }
        }
    }

    /** 清除聚合自定义站源及其接口记录。 */
    fun removeCustomSources(activity: Activity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            if (!withContext(Dispatchers.IO) { LocalScriptSourceStore.deleteAll() }) {
                android.widget.Toast.makeText(activity, "备份或删除失败，请检查存储权限和剩余空间", android.widget.Toast.LENGTH_LONG).show()
                return@launch
            }
            removeCustomLine(activity, onDone)
        }
    }

    fun restoreCustomSources(activity: Activity, time: Long, onDone: () -> Unit) {
        viewModelScope.launch {
            if (!withContext(Dispatchers.IO) { LocalScriptSourceStore.restoreBackup(time) }) {
                android.widget.Toast.makeText(activity, "恢复失败，请检查备份、文件权限及是否存在同名冲突", android.widget.Toast.LENGTH_LONG).show()
                return@launch
            }
            if (LocalScriptSourceStore.records().isNotEmpty()) {
                ensureCustomSourceLine(preservePosition = true)
                // 旧版目录的聚合地址也认（isAggregate），恢复后切到当前影视车聚合接口重载
                if (LocalScriptSourceStore.isAggregate(_activeUrl.value)) {
                    activate(activity, LocalScriptSourceStore.aggregateApi(), onDone)
                    return@launch
                }
            }
            onDone()
        }
    }

    private fun removeCustomLine(activity: Activity, onDone: () -> Unit) {
        // 影视车定制：旧版 Koreplay/peekpro_sources 聚合行也认（isAggregate），一并移除，不留旧行
        val wasActive = LocalScriptSourceStore.isAggregate(_activeUrl.value)
        val remaining = readLines().filter {
            !LocalScriptSourceStore.isAggregate(HistoryHelper.getApiLineUrl(it))
        }
        Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(remaining))
        refresh()
        if (wasActive) {
            val next = remaining.firstOrNull()?.let { HistoryHelper.getApiLineUrl(it) }
            if (next.isNullOrBlank()) {
                HistoryHelper.putApiUrl("")
                ApiConfig.get().clearNodeSites()
                refresh()
                onDone()
            } else {
                activate(activity, next, onDone)
            }
        } else {
            onDone()
        }
    }

    fun addCustomHttpSource(
        activity: Activity,
        name: String,
        key: String,
        apiUrl: String,
        siteType: Int = 4,
        ext: String? = null,
        header: String? = null,
        onDone: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            val added = withContext(Dispatchers.IO) {
                LocalScriptSourceStore.addHttpSource(name, key, apiUrl, siteType, ext, header)
            }
            if (!added) {
                onDone(false)
                return@launch
            }
            ensureCustomSourceLine()
            activate(activity, LocalScriptSourceStore.aggregateApi()) {
                onDone(true)
            }
        }
    }

    fun updateCustomSource(
        activity: Activity,
        record: LocalScriptSourceStore.Record,
        onDone: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) {
                LocalScriptSourceStore.updateRecord(record)
            }
            if (!updated) {
                onDone(false)
                return@launch
            }
            ensureCustomSourceLine()
            activate(activity, LocalScriptSourceStore.aggregateApi()) {
                onDone(true)
            }
        }
    }

    fun deleteCustomSource(
        activity: Activity,
        id: String,
        onDone: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { LocalScriptSourceStore.deleteRecord(id) }
            if (!deleted) {
                onDone(false)
                return@launch
            }
            if (LocalScriptSourceStore.records().isEmpty()) {
                removeCustomLine(activity) { onDone(true) }
            } else {
                ensureCustomSourceLine()
                activate(activity, LocalScriptSourceStore.aggregateApi()) { onDone(true) }
            }
        }
    }

    fun reorderCustomSources(
        orderedKeys: List<String>,
        onDone: (Boolean) -> Unit = {},
    ) {
        viewModelScope.launch {
            val changed = withContext(Dispatchers.IO) {
                LocalScriptSourceStore.reorderRecordsByKeys(orderedKeys)
            }
            if (changed) {
                // 聚合接口整表重排；非聚合接口只重排注入的自定义源占位，
                // 否则首页站源顺序一直是旧快照，排序要重启才生效。
                if (LocalScriptSourceStore.isAggregate(_activeUrl.value)) {
                    ApiConfig.get().reorderSources(orderedKeys)
                } else {
                    ApiConfig.get().reorderInjectedSources(orderedKeys)
                }
            }
            onDone(changed)
        }
    }

    /** 扫描本地 Koreplay/peekpro_sources 目录并同步 .py/.js 站源。 */
    fun syncLocalScriptSources(
        activity: Activity,
        activateIfAvailable: Boolean = false,
        reloadIfActive: Boolean = true,
        onDone: (LocalScriptSourceStore.SyncResult) -> Unit = {},
    ) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { LocalScriptSourceStore.syncDirectory() }
            if (!result.readable) {
                onDone(result)
                return@launch
            }
            val aggregateUrl = LocalScriptSourceStore.aggregateApi()
            val wasActive = LocalScriptSourceStore.isAggregate(_activeUrl.value)
            if (result.total > 0) {
                ensureCustomSourceLine(preservePosition = true)
                val shouldActivate = (wasActive && (reloadIfActive || result.changed)) ||
                    (activateIfAvailable && (_activeUrl.value.isBlank() || wasActive))
                if (shouldActivate) {
                    activate(activity, aggregateUrl) { onDone(result) }
                } else {
                    onDone(result)
                }
            } else {
                val linesNow = readLines()
                if (linesNow.any { LocalScriptSourceStore.isAggregate(HistoryHelper.getApiLineUrl(it)) }) {
                    val remaining = linesNow.filter {
                        !LocalScriptSourceStore.isAggregate(HistoryHelper.getApiLineUrl(it))
                    }
                    Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(remaining))
                    refresh()
                }
                if (wasActive) {
                    val next = readLines().firstOrNull()?.let { HistoryHelper.getApiLineUrl(it) }
                    if (next.isNullOrBlank()) {
                        HistoryHelper.putApiUrl("")
                        ApiConfig.get().clearNodeSites()
                        refresh()
                        onDone(result)
                    } else {
                        activate(activity, next) { onDone(result) }
                    }
                } else {
                    onDone(result)
                }
            }
        }
    }

    private fun ensureCustomSourceLine(preservePosition: Boolean = false) {
        val url = LocalScriptSourceStore.aggregateApi()
        val line = HistoryHelper.buildApiLine(LocalScriptSourceStore.configName(), url)
        writeLines { list ->
            // 旧版目录的聚合接口行也认，刷新后原地换成当前影视车目录地址，不留重复行
            val existing = list.indexOfFirst {
                LocalScriptSourceStore.isAggregate(HistoryHelper.getApiLineUrl(it))
            }
            if (preservePosition && existing >= 0) {
                list[existing] = line
                list.removeAll {
                    it != line && LocalScriptSourceStore.isAggregate(HistoryHelper.getApiLineUrl(it))
                }
            } else {
                list.removeAll { LocalScriptSourceStore.isAggregate(HistoryHelper.getApiLineUrl(it)) }
                list.add(0, line)
            }
        }
    }

    /** original 为空是新增，否则是编辑那条 */
    fun save(
        original: ApiLine?,
        name: String,
        url: String,
        activity: Activity,
        onDone: () -> Unit,
    ) {
        val wasActive = original != null && original.url == _activeUrl.value
        if (original != null && original.url != url && original.isNode && NodeJsApiStore.isNodeUrl(url)) {
            NodeJsApiStore.setCacheDurationMinutes(url, NodeJsApiStore.cacheDurationMinutes(original.url))
        }
        writeLines { list ->
            val line = HistoryHelper.buildApiLine(name, url)
            if (original == null) {
                list.removeAll { HistoryHelper.getApiLineUrl(it) == url }
                list.add(0, line)
            } else {
                val index = list.indexOfFirst { it == original.raw }
                if (index >= 0) list[index] = line else list.add(0, line)
            }
        }
        if (original == null || wasActive) activate(activity, url, onDone) else onDone()
    }

    /** 切换到某条已保存的接口；force 用于失败后原地重试 */
    fun apply(line: ApiLine, activity: Activity, force: Boolean = false, onDone: () -> Unit) {
        if (LocalScriptSourceStore.isAggregate(line.url)) {
            viewModelScope.launch {
                val result = withContext(Dispatchers.IO) { LocalScriptSourceStore.syncDirectory() }
                if (result.readable && result.total == 0) {
                    val wasActive = LocalScriptSourceStore.isAggregate(_activeUrl.value)
                    val remaining = readLines().filter {
                        !LocalScriptSourceStore.isAggregate(HistoryHelper.getApiLineUrl(it))
                    }
                    Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(remaining))
                    refresh()
                    if (wasActive) {
                        val next = remaining.firstOrNull()?.let { HistoryHelper.getApiLineUrl(it) }
                        if (next.isNullOrBlank()) {
                            HistoryHelper.putApiUrl("")
                            ApiConfig.get().clearNodeSites()
                            refresh()
                            onDone()
                        } else {
                            activate(activity, next, onDone)
                        }
                    } else {
                        onDone()
                    }
                    return@launch
                }
                if (result.total > 0) ensureCustomSourceLine(preservePosition = true)
                activate(activity, line.url, onDone)
            }
            return
        }
        if (line.url == _activeUrl.value && !force) {
            if (line.isNode &&
                NodeJsSpiderService.state.value.phase != com.github.tvbox.osc.mobile.node.NodePhase.Ready
            ) {
                activate(activity, line.url, onDone)
            }
            else onDone()
            return
        }
        activate(activity, line.url, onDone)
    }

    fun remove(line: ApiLine, activity: Activity, onDone: () -> Unit) {
        val remaining = mutableListOf<String>()
        writeLines { list ->
            list.remove(line.raw)
            remaining += list
        }
        if (line.url == _activeUrl.value) {
            val next = remaining.firstOrNull()
            if (next == null) {
                HistoryHelper.putApiUrl("")
                NodeJsApiStore.clearActive()
                ApiConfig.get().clearNodeSites()
                viewModelScope.launch {
                    activationMutex.withLock {
                        deactivateNode()
                        refresh()
                        onDone()
                    }
                }
                return
            }
            activate(activity, HistoryHelper.getApiLineUrl(next), onDone)
            return
        }
        if (line.isNode) {
            // 删掉的是非当前 node 接口：只清它的运行缓存，不动当前服务
            viewModelScope.launch {
                runCatching { NodeJsSpiderService.clearCache(activity, line.url) }
            }
        }
    }

    /** 拖拽排序，结果立即落盘 */
    fun move(from: Int, to: Int) {
        val list = _lines.value
        if (from !in list.indices || to !in list.indices || from == to) return
        writeLines { raw ->
            val moved = raw.removeAt(from)
            raw.add(to, moved)
        }
    }

    fun clearStatus() {
        _status.value = ApiStatus.Idle
    }

    private fun readLines(): MutableList<String> =
        Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
            .filter { it.isNotBlank() }
            .toMutableList()

    private fun writeLines(block: (MutableList<String>) -> Unit) {
        val list = readLines()
        block(list)
        Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(list))
        refresh()
    }

    private fun activate(activity: Activity, target: String, onDone: () -> Unit) {
        val generation = ++activationGeneration
        activationJob?.cancel()
        activationJob = viewModelScope.launch {
          try {
          activationMutex.withLock {
            // 排队期间已被更新的切换取代：直接让路，不写接口、不回滚新选择
            if (generation != activationGeneration) return@withLock
            val previous = HistoryHelper.getApiUrl().orEmpty().trim()
            rememberHome(previous)
            restoreHome(target)
            val isNode = NodeJsApiStore.isNodeUrl(target)
            _status.value = ApiStatus.Loading(if (isNode) "正在启动 Node.js..." else "正在切换接口...")
            HistoryHelper.putApiUrl(target)
            HistoryHelper.setApiHistory(target)
            refresh()

            val result = if (isNode) activateNodeJs(activity, target) else activateTraditional(activity)
            // 已被更新的切换取代：不报状态、不回滚，用户的新选择说了算
            if (generation != activationGeneration) return@withLock
            if (result.first) {
                _status.value = ApiStatus.Ok(result.second.trim())
                onDone()
            } else {
                _status.value = ApiStatus.Loading("正在恢复上一个接口...")
                restorePrevious(activity, previous, target)
                if (generation == activationGeneration) {
                    _status.value = ApiStatus.Fail(result.second)
                }
            }
          }
          } catch (cancelled: CancellationException) {
            // 被下一次切换取消是正常逃生路径，不当失败处理
            if (generation == activationGeneration) throw cancelled
          }
        }
    }

    /** 返回 (成功, 失败原因) */
    private suspend fun activateNodeJs(activity: Activity, target: String): Pair<Boolean, String> {
        // 引擎步骤（下载进度/已等待时长）实时接到切换状态行
        val progressJob = viewModelScope.launch {
            NodeJsSpiderService.state.collect { st ->
                if (st.step.isNotBlank() &&
                    (st.phase == com.github.tvbox.osc.mobile.node.NodePhase.Preparing ||
                        st.phase == com.github.tvbox.osc.mobile.node.NodePhase.Starting)
                ) {
                    _status.value = ApiStatus.Loading(st.step)
                }
            }
        }
        return try {
            // 手动点选重试：解除冷启动防堵暂停，允许这次启动
            NodeJsApiStore.clearStartupBlock(target)
            NodeJsApiStore.setActive(target)
            val count = NodeJsSpiderService.fetchAndMergeSites(activity)
            NodeJsApiStore.preferredSource()?.let { ApiConfig.get().setSourceBean(it) }
            true to ""
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            android.util.Log.w("ApiConfigVM", "node activate failed", error)
            false to (error.message ?: "Node 服务启动失败")
        } finally {
            progressJob.cancel()
        }
    }

    private suspend fun activateTraditional(activity: Activity): Pair<Boolean, String> {
        ApiConfig.get().clearNodeSites()
        NodeJsApiStore.clearActive()
        deactivateNode()
        val ok = suspendCancellableCoroutine { cont ->
            ApiConfig.get().loadConfig(true, object : ApiConfig.LoadConfigCallback {
                override fun success() {
                    if (cont.isActive) cont.resume(true)
                }

                override fun error(msg: String) {
                    if (cont.isActive) cont.resume(false)
                }

                override fun notice(msg: String) = Unit
            }, activity)
        }
        if (!ok) return false to "加载失败，检查地址或网络"
        val spider = ApiConfig.get().spider.orEmpty()
        var jarWarning = ""
        if (spider.isNotEmpty()) {
            val jarReady = suspendCancellableCoroutine { cont ->
                ApiConfig.get().loadJar(true, spider, object : ApiConfig.LoadConfigCallback {
                    override fun success() { if (cont.isActive) cont.resume(true) }
                    override fun error(msg: String) { if (cont.isActive) cont.resume(false) }
                    override fun notice(msg: String) { jarWarning = msg }
                })
            }
            if (!jarReady) return false to "站源 Jar 加载失败"
        }
        // 接口自带 lives 时自动登记成直播源
        LiveConfigStore.syncFromApiConfig()
        return true to jarWarning
    }

    private suspend fun deactivateNode() = withContext(Dispatchers.IO) {
        // Switching to a traditional source only releases the active binding.
        // Keep already-started Node workers alive so returning to them is instant.
        NodeJsSpiderService.deactivateActive()
    }

    fun clearNodeCache(line: ApiLine, activity: Activity, onFailed: (String) -> Unit, onCleared: () -> Unit) {
        if (!line.isNode) return
        viewModelScope.launch {
            activationMutex.withLock {
                try {
                    NodeJsSpiderService.clearCache(activity, line.url, resetProfile = true)
                    onCleared()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    onFailed("清空缓存失败：${error.message.orEmpty()}")
                }
            }
        }
    }

    private fun rememberHome(url: String) {
        if (url.isNotEmpty()) Hawk.put("api_home_${NodeJsApiStore.md5(url)}", Hawk.get(HawkConfig.HOME_API, ""))
    }

    private fun restoreHome(url: String) {
        Hawk.put(HawkConfig.HOME_API, Hawk.get("api_home_${NodeJsApiStore.md5(url)}", ""))
    }

    /**
     * 切换失败：把当前接口恢复成上一个，并尽量把上一个 node 的缓存站点铺回去，
     * 首页不会因为一次失败切到空列表。
     */
    private suspend fun restorePrevious(activity: Activity, previous: String, failed: String) {
        if (previous.isEmpty() || previous == failed) return
        // 编辑当前接口时旧 URL 已被替换掉，回滚会指向列表里不存在的条目
        val stillListed = readLines().any { HistoryHelper.getApiLineUrl(it) == previous }
        if (!stillListed) return
        HistoryHelper.putApiUrl(previous)
        restoreHome(previous)
        refresh()
        if (NodeJsApiStore.isNodeUrl(previous)) {
            NodeJsApiStore.setActive(previous)
            runCatching { NodeJsSpiderService.applyCachedSites(activity) }
            runCatching { NodeJsSpiderService.fetchAndMergeSites(activity) }
        } else {
            NodeJsApiStore.clearActive()
            activateTraditional(activity)
        }
    }
}
