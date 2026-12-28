package com.github.tvbox.osc.mobile.plugins.vpm

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.View
import androidx.activity.ComponentActivity
import com.fongmi.vodplus.module.CrawlerEngine
import com.fongmi.vodplus.module.HostServices
import com.fongmi.vodplus.module.ModuleEntry
import com.fongmi.vodplus.module.ModuleEnvironment
import com.fongmi.vodplus.module.ModulePage
import com.fongmi.vodplus.module.ModuleSource
import com.fongmi.vodplus.module.ModuleTab
import com.fongmi.vodplus.module.ModuleTasks
import com.fongmi.vodplus.module.PlaybackSession
import com.fongmi.vodplus.module.ProxyHost
import com.fongmi.vodplus.module.VpnRestore
import com.fongmi.vodplus.module.detail.DetailHost
import com.fongmi.vodplus.module.detail.DetailSlot
import com.fongmi.vodplus.module.slot.SlotHost
import com.fongmi.vodplus.module.slot.SlotInfo
import com.fongmi.vodplus.module.catalog.CatalogHost
import com.fongmi.vodplus.module.font.FontHost
import com.fongmi.vodplus.module.settings.ConfigHost
import com.fongmi.vodplus.module.settings.SettingsHost
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.extension.ReadingPushes
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** 管理界面展示的模块快照。 */
data class VpmModuleInfo(
    val id: String,
    val name: String,
    val version: String,
    val versionCode: Int,
    val kind: String,
    val description: String,
    val developer: String,
    val signer: String,
    val enabled: Boolean,
    val loaded: Boolean,
    val hasEntry: Boolean,
    val lifecycle: Boolean,
    val desktopRoute: String,
    val homeRoute: String = "",
    val isSkin: Boolean = false,
    val isDefaultHome: Boolean = false,
    val handlerTypes: Set<String> = emptySet(),
    val categories: List<String> = emptyList(),
    val navigationMode: String = "default",
    /** manifest icon 原值：模块内相对路径或 HTTP(S) 地址，空为未声明。 */
    val icon: String = "",
    /** 本地图标已落盘的绝对路径（模块目录内），无则为空。 */
    val iconFile: String = "",
)

/** detail.content 提供方规格（宿主详情内容区接管）。 */
data class VpmDetailContent(
    val moduleId: String,
    val route: String,
    val manageSlots: Boolean,
    val legacy: Boolean,
)

/** 长按菜单声明（menus）。 */
data class VpmMenu(
    val moduleId: String,
    val moduleName: String,
    val position: String,
    val title: String,
    val route: String,
)

/** 已验签、等待用户信任确认的安装请求。 */
class VpmPendingInstall internal constructor(
    val info: VpmModuleInfo,
    val firstInstall: Boolean,
    val signerChanged: Boolean,
    internal val pack: ModulePackage,
    internal val stagedArchive: File,
    internal val previousVersionCode: Int,
    internal val expectedRecord: VpmRuntime.Record?,
)

/**
 * VodPlus VPM 模块运行时（第一批：核心运行时）。
 *
 * 与 koreplugin 插件系统并行：koreplugin 是宿主自有能力拆分，VPM 是第三方
 * 签名模块包（.vpm）。第二批 2a 接入内容源引擎分发、账号站源、Catalog、
 * Config/Settings、字体服务；2b 接入详情插槽、皮肤/默认首页、内容处理器、
 * 媒体推送、导航/事件/弹窗与桌面入口；第三批接入内部代理、设备 VPN
 * 与浏览器会话管理。
 */
object VpmRuntime {

    /** 本批已实现并可声明的能力（contracts.json supports 子集）。 */
    val SUPPORTED = setOf(
        "lifecycle", "lifecycle.visibility", "tasks", "network.events",
        "catalog", "catalog.live", "history", "favorites",
        "settings", "config", "config.module", "theme", "fonts",
        // 2b 新增（且仅新增以下能力；不声明 vpn.restore，第三批）
        "slots", "page.toolbar", "page.edgeToEdge", "ui.bundled", "ui.themeColors",
        "skin.exclusive", "content.handlers", "content.music", "dialogs",
        "dialogs.catalog", "dialogs.detail", "catalog.loading", "menus",
        "media.push.series", "media.resolve", "navigation", "home", "events",
        "detail.related.tabs", "detail.recommendations", "detail.comment.actions",
        "detail.slots", "detail.playback", "detail.trailer", "detail.content",
        "detail.sheet", "player.surface", "player.music", "artwork.palette",
        // 第三批新增：设备 VPN 恢复（代理/浏览器为 kind 驱动，无能力名）
        "vpn.restore",
    )

    private const val TAG = "VpmRuntime"
    private const val MAX_ARCHIVE_BYTES = 512L * 1024 * 1024
    private const val LOG_LIMIT = 200

    private lateinit var app: Context
    private val lock = Any()
    private val lifecycleExecutor = Executors.newSingleThreadExecutor { action ->
        Thread(action, "VPM-Lifecycle").apply { isDaemon = true }
    }

    internal class Record(
        val manifest: ModuleManifest,
        val signer: String,
        val digest: String,
        var enabled: Boolean,
        var installedVersionCode: Int,
    ) {
        val id: String get() = manifest.id
        var entry: ModuleEntry? = null
        var engine: CrawlerEngine? = null
        var loader: ClassLoader? = null

        fun moduleDir(): File =
            File(app.noBackupFilesDir, "vpm/modules/$id/$digest")
        internal var environment: Environment? = null
        var viewContextBase: WeakReference<Context>? = null
        var viewContext: Context? = null
        var taskScope: ModuleTaskScope? = null
        var ready: Boolean = false
        var foregroundSent: Boolean = false
    }

    internal val fonts = VpmFonts()
    internal val settings = VpmSettings()
    private val nativeLoaded = mutableSetOf<String>()
    private val records = LinkedHashMap<String, Record>()

    /**
     * 已创建引擎的无锁快照。normalizeConfig/clearEngines 可能在配置加载线程
     * 被调用，而生命周期线程持锁等待配置激活完成，走快照避免死锁。
     */
    @Volatile
    private var engineSnapshot: List<Triple<String, CrawlerEngine, ClassLoader>> = emptyList()

    internal fun engineSnapshot(): List<Triple<String, CrawlerEngine, ClassLoader>> =
        engineSnapshot

    private fun dropEngineSnapshot(id: String) {
        engineSnapshot = engineSnapshot.filterNot { it.first == id }
    }
    private val sources = LinkedHashMap<String, ModuleSource>()
    private val logRing = ArrayDeque<String>()
    private var hostReady = false
    private var foreground = false
    private var startedActivities = 0

    private val _modules = MutableStateFlow<List<VpmModuleInfo>>(emptyList())
    val modules: StateFlow<List<VpmModuleInfo>> = _modules.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val moduleListeners = CopyOnWriteArrayList<Runnable>()

    private val _defaultHomeId = MutableStateFlow<String?>(null)
    /** 用户选择的默认首页皮肤模块 id；null 表示官方首页。 */
    val defaultHomeId: StateFlow<String?> = _defaultHomeId.asStateFlow()

    private val _originalHomeOnce = MutableStateFlow(false)
    /** 桌面「原始首页」临时恢复标志（当前进程内有效）。 */
    val originalHomeOnce: StateFlow<Boolean> = _originalHomeOnce.asStateFlow()

    /** 播放上报会话：sourceKey|itemId|reference -> 会话。 */
    private data class PlaybackKey(val moduleId: String, val source: String, val item: String, val reference: String)
    private class ActivePlayback(val session: PlaybackSession, var position: Long)
    private val playbackSessions = mutableMapOf<PlaybackKey, ActivePlayback>()

    /** 独立页携带的详情上下文（插槽 sheet/page 的 DetailHost 与防递归 path）。 */
    internal class DetailContext(val detail: DetailHost?, val path: Set<String>)

    private val detailContexts = ConcurrentHashMap<String, DetailContext>()

    internal class PendingContent(
        val moduleId: String,
        val handlerId: String,
        val item: JSONObject,
        val queue: List<JSONObject>,
        val createdAt: Long,
    )

    private val pendingContents = LinkedHashMap<String, PendingContent>()

    @JvmStatic
    fun appContext(): Context = app


    internal fun installDetailCapture() {
        com.github.tvbox.osc.viewmodel.SourceViewModel.setDetailResponseListener { sourceKey, body ->
            return@setDetailResponseListener captureDetail(sourceKey, body)
        }
    }

    private fun captureDetail(sourceKey: String, body: String): Boolean {
        return runCatching {
            val root = JSONObject(body)
            val item = root.optJSONArray("list")?.optJSONObject(0) ?: root
            if (item.optString("site").isBlank()) item.put("site", sourceKey)
            val matched = matchContent(item) != null
            if (matched) mainHandler.post { openContent(app, item) }
            matched
        }.getOrDefault(false)
    }

    @JvmStatic
    fun log(moduleId: String, message: String) {
        // 日志不记录令牌、订阅与播放地址；模块自报内容只进环形缓冲与 logcat。
        val line = "[$moduleId] ${message.take(500)}"
        Log.i(TAG, line)
        synchronized(logRing) {
            logRing.addLast(line)
            while (logRing.size > LOG_LIMIT) logRing.removeFirst()
            _logs.value = logRing.toList()
        }
    }

    private fun root(): File = File(app.noBackupFilesDir, "vpm").apply { mkdirs() }
    private fun registryFile(): File = File(root(), "registry.json")
    private fun moduleDir(record: Record): File = File(root(), "modules/${record.id}/${record.digest}")
    private fun dataDir(id: String): File = File(root(), "data/$id").apply { mkdirs() }
    internal fun processAbi(): String {
        // Build.SUPPORTED_ABIS 是设备能力；转译环境里应用可能运行在另一 ABI。
        val nativeDir = File(app.applicationInfo.nativeLibraryDir.orEmpty()).name
        val installed = when (nativeDir) {
            "arm64", "arm64-v8a" -> "arm64-v8a"
            "arm", "armeabi-v7a" -> "armeabi-v7a"
            "x86", "x86_64" -> nativeDir
            else -> null
        }
        if (installed != null) return installed
        return (if (Build.SUPPORTED_64_BIT_ABIS.isNotEmpty()) Build.SUPPORTED_64_BIT_ABIS
        else Build.SUPPORTED_ABIS).firstOrNull()?.takeIf {
            it in setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
        } ?: "arm64-v8a"
    }

    /** Application.onCreate 调用：读注册表、挂前后台计数。模块入口不在此主动加载。 */
    fun init(application: Application) {
        synchronized(lock) {
            if (::app.isInitialized) return
            app = application.applicationContext
            VpmUiBridge.attach(app)
            File(app.cacheDir, "vpm-install").listFiles()?.filter { it.name.startsWith("pending-") }?.forEach { it.delete() }
            loadRegistry()
            _defaultHomeId.value = hostPrefs().getString(KEY_DEFAULT_HOME, null)
                ?.takeIf { records.containsKey(it) }
            enforceExclusiveLocked()
            publish()
            runCatching { VpmEngines.register() }
            ReadingPushes.bridge = VpmReadingMedia
            runCatching { fonts.restoreCurrent() }
            refreshMediaSources()
            updateDynamicShortcut()
        }
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                synchronized(lock) {
                    startedActivities++
                    if (startedActivities == 1) {
                        foreground = true
                        dispatchVisibilityLocked(foreground = true)
                    }
                }
            }

            override fun onActivityStopped(activity: Activity) {
                synchronized(lock) {
                    startedActivities = (startedActivities - 1).coerceAtLeast(0)
                    if (startedActivities == 0) {
                        foreground = false
                        dispatchVisibilityLocked(foreground = false)
                    }
                }
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** 主功能就绪后调用：仅主动加载声明 lifecycle 的已启用模块并派发 onHostReady。 */
    fun onHostReady() {
        val targets: List<Record>
        synchronized(lock) {
            if (hostReady) return
            hostReady = true
            targets = records.values.filter { it.enabled && it.manifest.lifecycle }
        }
        lifecycleExecutor.execute {
            for (record in targets) {
                synchronized(lock) {
                    if (!record.enabled || records[record.id] !== record) continue
                    if (ensureLoadedLocked(record)) dispatchReadyLocked(record)
                }
            }
            publish()
        }
    }

    fun onTrimMemory(level: Int) {
        val targets: List<Record>
        synchronized(lock) { targets = records.values.filter { it.ready } }
        for (record in targets) {
            ModuleCalls.run(record.id, "onTrimMemory") { record.entry?.onTrimMemory(level) }
        }
    }

    private fun dispatchVisibilityLocked(foreground: Boolean) {
        if (!hostReady) return
        val targets = records.values.filter { it.ready }
        lifecycleExecutor.execute {
            for (record in targets) {
                synchronized(lock) {
                    if (!record.ready) return@synchronized
                    if (foreground && !record.foregroundSent) {
                        record.foregroundSent = true
                        ModuleCalls.run(record.id, "onHostForeground") { record.entry?.onHostForeground() }
                    } else if (!foreground && record.foregroundSent) {
                        record.foregroundSent = false
                        ModuleCalls.run(record.id, "onHostBackground") { record.entry?.onHostBackground() }
                    }
                }
            }
        }
    }

    // ---- 注册表 ----

    private fun loadRegistry() {
        val file = registryFile()
        if (!file.isFile) return
        runCatching {
            val array = JSONObject(file.readText(Charsets.UTF_8)).optJSONArray("modules") ?: JSONArray()
            for (i in 0 until array.length()) {
                try {
                    val item = array.getJSONObject(i)
                    val id = item.getString("id")
                    val digest = item.getString("digest")
                    require(id.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{1,95}")) && digest.matches(Regex("[0-9a-f]{64}")))
                    val archive = File(root(), "modules/$id/$digest/module.vpm")
                    if (!archive.isFile) continue
                    val pack = ModulePackage(archive)
                    if (pack.manifest.id != id || pack.digest != digest) continue
                    records[id] = Record(
                        manifest = pack.manifest,
                        signer = pack.signer,
                        digest = digest,
                        enabled = item.optBoolean("enabled", true),
                        installedVersionCode = item.optInt("installedVersionCode", pack.manifest.versionCode),
                    )
                } catch (error: Exception) {
                    log("host", "跳过无效模块记录 $i：${error.javaClass.simpleName}")
                }
            }
        }.onFailure { log("host", "注册表读取失败：${it.javaClass.simpleName}") }
    }

    private fun saveRegistryLocked() {
        val array = JSONArray()
        for (record in records.values) {
            array.put(
                JSONObject()
                    .put("id", record.id)
                    .put("digest", record.digest)
                    .put("enabled", record.enabled)
                    .put("installedVersionCode", record.installedVersionCode)
            )
        }
        val file = registryFile()
        val temp = File(file.parentFile, "registry.json.tmp")
        temp.writeText(JSONObject().put("modules", array).toString(), Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            temp.delete()
            throw IOException("无法原子更新模块注册表")
        }
    }

    private fun publish() {
        synchronized(lock) {
            _modules.value = records.values.map { record -> infoOf(record) }
                .sortedBy { it.name.lowercase() }
        }
        notifyModuleListeners()
    }

    private fun infoOf(record: Record): VpmModuleInfo {
        val manifest = record.manifest
        return VpmModuleInfo(
            id = record.id,
            name = manifest.name,
            version = manifest.version,
            versionCode = manifest.versionCode,
            kind = manifest.kind,
            description = manifest.description,
            developer = manifest.developer,
            signer = record.signer,
            enabled = record.enabled,
            loaded = record.entry != null,
            hasEntry = manifest.entry.isNotEmpty(),
            lifecycle = manifest.lifecycle,
            desktopRoute = manifest.desktopRoute,
            homeRoute = if (manifest.skin.exclusive()) manifest.json.optString("homeRoute").trim() else "",
            isSkin = manifest.skin.exclusive(),
            isDefaultHome = _defaultHomeId.value == record.id,
            handlerTypes = manifest.handlers.flatMap { it.exclusive() }.toSortedSet(),
            categories = categoriesOf(manifest),
            navigationMode = navigationModeOf(manifest),
            icon = manifest.icon,
            iconFile = localIconFile(record)?.absolutePath ?: "",
        )
    }

    /** 本地图标文件（防路径穿越，必须在模块目录内）；HTTP 图标不在此列。 */
    private fun localIconFile(record: Record): File? {
        val icon = record.manifest.icon
        if (icon.isBlank() || icon.startsWith("http://") || icon.startsWith("https://")) return null
        val dir = moduleDir(record).canonicalFile
        val file = File(dir, icon).canonicalFile
        return file.takeIf { it.path.startsWith(dir.path + File.separator) && it.isFile }
    }

    private fun navigationModeOf(manifest: ModuleManifest): String =
        manifest.json.optString("navigation").trim()
            .takeIf { it == "custom" || it == "immersive" } ?: "default"

    private fun categoriesOf(manifest: ModuleManifest): List<String> {
        val declared = manifest.json.optJSONArray("categories")
        val valid = setOf(
            "source", "handler", "skin", "enhancement",
            "network", "engine", "system", "tool",
        )
        if (declared != null) {
            val result = mutableListOf<String>()
            for (i in 0 until declared.length()) {
                val value = declared.optString(i)
                if (value in valid && value !in result) result.add(value)
            }
            if (result.isNotEmpty()) return result
        }
        // 省略时按 kind、首页、详情和字体能力归类（SDK 11）。
        val result = mutableListOf<String>()
        if (manifest.handlers.isNotEmpty()) result.add("handler")
        if (manifest.skin.exclusive() || manifest.kind.contains("font")) result.add("skin")
        if (manifest.json.optJSONArray("detailSlots") != null) result.add("enhancement")
        if (manifest.kind.contains("vpn") || manifest.kind.contains("proxy")) result.add("network")
        if (manifest.kind.contains("browser")) result.add("system")
        if (manifest.kind.contains("engine")) result.add("source")
        if (result.isEmpty()) result.add("tool")
        return result
    }

    private fun hostPrefs() = app.getSharedPreferences("vpm_host", Context.MODE_PRIVATE)

    /** 存量注册表独占收敛：双皮肤/双内置 handler 只保留先到者（默认首页优先）。 */
    private fun enforceExclusiveLocked() {
        val ordered = records.values.sortedByDescending { it.id == _defaultHomeId.value }
        var skinOccupant: String? = null
        val handlerOccupants = HashMap<String, String>()
        var changed = false
        for (record in ordered) {
            if (!record.enabled) continue
            var conflict: String? = null
            if (record.manifest.skin.exclusive()) {
                if (skinOccupant != null) conflict = "完整皮肤已被「$skinOccupant」占用"
                else skinOccupant = record.manifest.name
            }
            if (conflict == null) {
                for (rule in record.manifest.handlers) {
                    for (type in rule.exclusive()) {
                        val occupant = handlerOccupants[type]
                        if (occupant != null && occupant != record.manifest.name) {
                            conflict = "内置类型 $type 已被「$occupant」占用"
                            break
                        }
                        handlerOccupants[type] = record.manifest.name
                    }
                    if (conflict != null) break
                }
            }
            if (conflict != null) {
                record.enabled = false
                changed = true
                log(record.id, "$conflict，保持停用")
            }
        }
        if (changed) saveRegistryLocked()
    }

    // ---- 安装事务 ----

    private fun stageArchive(uri: Uri, staged: File, remaining: Long) {
        app.contentResolver.openInputStream(uri)?.use { input ->
            staged.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > remaining) throw IOException("安装暂存空间超过 512 MiB 限制")
                    output.write(buffer, 0, count)
                }
            }
        } ?: throw IOException("无法读取所选文件")
    }

    private val stagingLock = Any()

    /**
     * 复制并验签待安装包，不改变已安装状态。调用方在 IO 线程执行；
     * 首次安装或发布者迁移需经用户信任确认后再 [commitInstall]。
     */
    fun prepareInstall(uri: Uri): VpmPendingInstall {
        val staging = File(app.cacheDir, "vpm-install").apply { mkdirs() }
        val staged = File(staging, "pending-${System.nanoTime()}.vpm")
        try {
            synchronized(stagingLock) {
                val used = staging.listFiles().orEmpty().sumOf { it.length() }
                stageArchive(uri, staged, MAX_ARCHIVE_BYTES - used)
            }
            staged.setReadOnly()
            val pack = ModulePackage(staged)
            val manifest = pack.manifest
            manifest.requireCurrentSdk()
            if (manifest.abi != "any" && manifest.abi != processAbi()) {
                throw IllegalArgumentException("模块架构 ${manifest.abi} 与当前进程 ${processAbi()} 不匹配")
            }
            synchronized(lock) {
                val existing = records[manifest.id]
                if (existing != null) {
                    if (manifest.versionCode < existing.manifest.versionCode) {
                        throw IllegalArgumentException("拒绝降级安装（已装 ${existing.manifest.version}）")
                    }
                    val sameSigner = pack.signer == existing.signer
                    val transition = pack.previousSigner == existing.signer
                    if (!sameSigner && !transition) {
                        throw SecurityException("模块发布者与已安装版本不一致")
                    }
                    // 已启用模块的冲突更新直接拒绝，说明占用者（皮肤独占/内置 handler 类型）。
                    if (existing.enabled) {
                        conflictOf(manifest, excludeId = manifest.id)?.let { conflict ->
                            throw IllegalArgumentException(
                                "与已启用模块「${conflict.first}」冲突（${conflict.second}），更新被拒绝"
                            )
                        }
                    }
                }
                val info = VpmModuleInfo(
                    id = manifest.id, name = manifest.name, version = manifest.version,
                    versionCode = manifest.versionCode, kind = manifest.kind,
                    description = manifest.description, developer = manifest.developer,
                    signer = pack.signer, enabled = existing?.enabled ?: true,
                    loaded = false, hasEntry = manifest.entry.isNotEmpty(),
                    lifecycle = manifest.lifecycle, desktopRoute = manifest.desktopRoute,
                    homeRoute = if (manifest.skin.exclusive()) {
                        manifest.json.optString("homeRoute").trim()
                    } else "",
                    isSkin = manifest.skin.exclusive(),
                    isDefaultHome = _defaultHomeId.value == manifest.id,
                    handlerTypes = manifest.handlers.flatMap { it.exclusive() }.toSortedSet(),
                    categories = categoriesOf(manifest),
                    navigationMode = navigationModeOf(manifest),
                    icon = manifest.icon,
                )
                return VpmPendingInstall(
                    info = info,
                    firstInstall = existing == null,
                    signerChanged = existing != null && pack.signer != existing.signer,
                    pack = pack,
                    stagedArchive = staged,
                    expectedRecord = existing,
                    previousVersionCode = existing?.manifest?.versionCode ?: 0,
                )
            }
        } catch (error: Exception) {
            staged.delete()
            throw error
        }
    }

    fun discardInstall(pending: VpmPendingInstall) {
        pending.stagedArchive.delete()
    }

    /**
     * 原子切换到新版本：staging 解包完成后按 ID+摘要改名落位，失败保留旧版。
     * 原生库无法在进程内可靠卸载，要求先停用并重启。
     */
    fun commitInstall(pending: VpmPendingInstall) {
        val manifest = pending.pack.manifest
        val target = File(root(), "modules/${manifest.id}/${pending.pack.digest}")
        synchronized(lock) {
                try {
                    val existing = records[manifest.id]
                    // 确认框可能跨越其他安装或卸载。签名和版本绑定到准备时的不可变记录。
                    check(existing === pending.expectedRecord) { "模块已发生变化，请重新选择安装包" }
                    if (manifest.id in nativeLoaded) {
                        throw IOException("模块已加载原生库，请停用并重启应用后再更新")
                    }
                    if (existing != null && existing.enabled) {
                        conflictOf(manifest, excludeId = manifest.id)?.let { conflict ->
                            throw IllegalArgumentException(
                                "与已启用模块「${conflict.first}」冲突（${conflict.second}），更新被拒绝"
                            )
                        }
                    }
                    if (!target.isDirectory) {
                        val stagingDir = File(root(), "modules/${manifest.id}/.staging-${pending.pack.digest}")
                        stagingDir.deleteRecursively()
                        try {
                            pending.pack.extract(stagingDir)
                            val archiveCopy = File(stagingDir, "module.vpm")
                            pending.stagedArchive.copyTo(archiveCopy, overwrite = false)
                            archiveCopy.setReadOnly()
                            target.parentFile?.mkdirs()
                            if (!stagingDir.renameTo(target)) throw IOException("模块目录切换失败")
                        } finally {
                            if (stagingDir.exists()) stagingDir.deleteRecursively()
                        }
                    }
                    val wasLoaded = existing?.entry != null
                    val wasReady = existing?.ready == true
                    // 新装/停用状态更新与已启用模块冲突时保持停用，不抢占皮肤与内置类型。
                    var startEnabled = existing?.enabled ?: true
                    if (startEnabled) {
                        conflictOf(manifest, excludeId = manifest.id)?.let { conflict ->
                            startEnabled = false
                            log(
                                manifest.id,
                                "与已启用模块「${conflict.first}」冲突（${conflict.second}），保持停用",
                            )
                        }
                    }
                    val record = Record(
                        manifest = manifest,
                        signer = pending.pack.signer,
                        digest = pending.pack.digest,
                        enabled = startEnabled,
                        installedVersionCode = existing?.installedVersionCode ?: 0,
                    )
                    val startLifecycle = record.enabled && manifest.lifecycle && hostReady
                    if (existing != null) stopRecordLocked(existing, uninstall = false)
                    if (existing?.signer != record.signer) VpmProxy.forget(record.id)
                    records[manifest.id] = record
                    try {
                        if (record.enabled && manifest.entry.isNotEmpty() &&
                            (startLifecycle || wasLoaded) && !ensureLoadedLocked(record)
                        ) throw IOException("模块入口加载失败")
                        saveRegistryLocked()
                    } catch (failure: Exception) {
                        runCatching { stopRecordLocked(record, uninstall = false) }
                        if (existing == null) {
                            records.remove(record.id)
                        } else {
                            records[record.id] = existing
                            if (wasLoaded && ensureLoadedLocked(existing) && wasReady) {
                                ModuleCalls.run(existing.id, "onEnable") { existing.entry?.onEnable() }
                                dispatchReadyLocked(existing)
                            }
                        }
                        if (existing?.digest != record.digest) target.deleteRecursively()
                        publish()
                        throw failure
                    }
                    target.parentFile?.listFiles()?.filter {
                        it != target && it.name.matches(Regex("(?:[.]staging-)?[0-9a-f]{64}"))
                    }?.forEach { it.deleteRecursively() }
                    log(manifest.id, "已安装 ${manifest.version}")
                    if (_defaultHomeId.value == manifest.id && !manifest.skin.exclusive()) {
                        clearDefaultHomeLocked()
                    }
                    refreshMediaSources()
                    updateDynamicShortcut()
                    VpmEvents.emit("modules")
                    if (startLifecycle) {
                        if (ensureLoadedLocked(record)) {
                            dispatchInstallLocked(record, pending.previousVersionCode)
                            dispatchReadyLocked(record)
                        }
                    }
                    publish()
                } catch (error: Exception) {
                    log(manifest.id, "安装失败：${error.message ?: error.javaClass.simpleName}")
                    throw error
                } finally {
                    pending.stagedArchive.delete()
                }
        }
    }

    /**
     * 启停模块。启用时与已启用模块皮肤独占/内置 handler 类型冲突则拒绝，
     * 返回含占用者名称的错误文案；null 表示成功（实际启停在生命周期线程执行）。
     */
    fun setEnabled(id: String, enabled: Boolean): String? {
        synchronized(lock) {
            val record = records[id] ?: return "模块不存在"
            if (record.enabled == enabled) return null
            if (enabled) {
                conflictOf(record.manifest, excludeId = id)?.let { conflict ->
                    return "与已启用模块「${conflict.first}」冲突（${conflict.second}），请先停用对方"
                }
            }
        }
        lifecycleExecutor.execute {
            synchronized(lock) {
                val record = records[id] ?: return@synchronized
                if (record.enabled == enabled) return@synchronized
                if (enabled && conflictOf(record.manifest, excludeId = id) != null) {
                    return@synchronized
                }
                applyEnabledLocked(record, enabled)
                publish()
            }
        }
        return null
    }

    /**
     * 切换完整皮肤：停用其它皮肤、启用本皮肤；原皮肤是默认首页时转移默认选择，
     * 之前使用官方首页时保留官方首页。handler 冲突仍拒绝并返回文案。
     */
    fun switchSkin(id: String): String? {
        synchronized(lock) {
            val record = records[id] ?: return "模块不存在"
            if (!record.manifest.skin.exclusive()) return "该模块不是完整皮肤"
            // 皮肤冲突由切换本身解决，只查 handler 内置类型冲突。
            handlerConflictOf(record.manifest, excludeId = id)?.let { conflict ->
                return "与已启用模块「${conflict.first}」冲突（${conflict.second}），请先停用对方"
            }
        }
        lifecycleExecutor.execute {
            synchronized(lock) {
                val record = records[id] ?: return@synchronized
                if (!record.manifest.skin.exclusive()) return@synchronized
                val previousDefault = _defaultHomeId.value
                for (other in records.values.filter {
                    it.id != id && it.enabled && it.manifest.skin.exclusive()
                }) {
                    applyEnabledLocked(other, false)
                }
                if (!record.enabled) applyEnabledLocked(record, true)
                if (previousDefault != null && previousDefault != id) {
                    setDefaultHomeLocked(id)
                }
                refreshMediaSources()
                updateDynamicShortcut()
                publish()
                VpmEvents.emit("modules")
                VpmEvents.emit("home")
                VpmEvents.emit("navigation")
            }
        }
        return null
    }

    /** 启停的实际执行（调用方持 lock，生命周期线程）。 */
    private fun applyEnabledLocked(record: Record, enabled: Boolean) {
        val id = record.id
        record.enabled = enabled
        saveRegistryLocked()
        if (!enabled) {
            closePlaybackLocked(id)
            if (record.entry != null) {
                ModuleCalls.run(id, "onDisable") { record.entry?.onDisable() }
            }
            // 停用即断开设备 VPN、撤销内部代理路由、关闭浏览器会话。
            runCatching { VpmVpnService.stop(id) }
            runCatching { VpmProxy.onModuleStopped(record) }
            runCatching { VpmBrowser.onModuleStopped(id) }
            record.ready = false
            record.foregroundSent = false
            record.taskScope?.close()
            record.taskScope = null
            removeSourcesLocked(id)
            dropEngineSnapshot(id)
            VpmEngines.releaseModule(id)
            VpmConfigStore.restore(id)
            fonts.onModuleGone(id)
        } else if (record.manifest.lifecycle && hostReady) {
            if (ensureLoadedLocked(record)) {
                dispatchInstallLocked(record, record.installedVersionCode)
                dispatchReadyLocked(record)
                runCatching { VpmProxy.onModuleEnabled(record) }
            }
        }
        refreshMediaSources()
        updateDynamicShortcut()
        VpmEvents.emit("modules")
        if (record.manifest.skin.exclusive()) {
            VpmEvents.emit("home")
            VpmEvents.emit("navigation")
        }
    }

    /** 卸载保留模块数据目录，仅移除包与注册表项。 */
    fun uninstall(id: String) {
        lifecycleExecutor.execute {
            synchronized(lock) {
                val record = records.remove(id) ?: return@synchronized
                stopRecordLocked(record, uninstall = true)
                if (_defaultHomeId.value == id) clearDefaultHomeLocked()
                VpmMedia.unregisterSource(id)
                saveRegistryLocked()
                File(root(), "modules/$id").deleteRecursively()
                log(id, "已卸载（数据保留）")
                refreshMediaSources()
                updateDynamicShortcut()
                publish()
                VpmEvents.emit("modules")
                VpmEvents.emit("home")
                VpmEvents.emit("navigation")
            }
        }
    }

    private fun stopRecordLocked(record: Record, uninstall: Boolean) {
        // 换包/卸载先断开 VPN 与代理、关闭浏览器会话，再派发入口清理。
        // 更新换包保留恢复许可与上次成功记录，卸载则全部遗忘。
        closePlaybackLocked(record.id)
        runCatching { VpmVpnService.stop(record.id, clearRestore = uninstall) }
        if (uninstall) runCatching { VpmVpnPolicy.forget(record.id) }
        runCatching { VpmProxy.onModuleStopped(record) }
        runCatching { VpmBrowser.onModuleStopped(record.id) }
        val entry = record.entry
        if (entry != null) {
            if (record.ready || record.enabled) {
                ModuleCalls.run(record.id, "onDisable") { entry.onDisable() }
            }
            if (uninstall) ModuleCalls.run(record.id, "onUninstall") { entry.onUninstall() }
            ModuleCalls.run(record.id, "close") { entry.close() }
        }
        record.taskScope?.close()
        record.taskScope = null
        dropEngineSnapshot(record.id)
        VpmEngines.releaseModule(record.id)
        if (uninstall) {
            VpmProxy.forget(record.id)
            VpmConfigStore.restore(record.id)
            fonts.onModuleGone(record.id)
        }
        record.entry = null
        record.engine = null
        record.loader = null
        record.environment = null
        record.ready = false
        record.foregroundSent = false
        removeSourcesLocked(record.id)
    }

    private fun removeSourcesLocked(moduleId: String) {
        sources.keys.removeAll { it.startsWith("$moduleId/") }
        runCatching {
            ApiConfig.get().removeModuleSources(VpmEngines.sourceKeyPrefix(moduleId))
        }
    }

    // ---- 引擎与记录访问（供 VpmEngines/VpmFonts/VpmConfig） ----

    internal fun recordOf(id: String): Record? = synchronized(lock) { records[id] }

    internal fun enabledRecords(): List<Record> =
        synchronized(lock) { records.values.filter { it.enabled } }

    /** 已启用模块的引擎（按注册顺序，入口按需加载）。 */
    internal fun enabledEngines(): List<Triple<String, CrawlerEngine, ClassLoader>> {
        val targets = synchronized(lock) { records.values.filter { it.enabled } }
        val result = mutableListOf<Triple<String, CrawlerEngine, ClassLoader>>()
        for (record in targets) {
            engineTriple(record)?.let { result += it }
        }
        return result
    }

    /** 已加载模块的引擎（不触发新加载），供 clear/release。 */
    internal fun loadedEngines(): List<Triple<String, CrawlerEngine, ClassLoader>> {
        val targets = synchronized(lock) { records.values.filter { it.entry != null } }
        return targets.mapNotNull { record ->
            val engine = record.engine
            val loader = record.loader
            if (engine != null && loader != null) Triple(record.id, engine, loader) else null
        }
    }

    internal fun recordFor(id: String): Record? = synchronized(lock) { records[id] }

    internal fun engineOf(id: String): Pair<CrawlerEngine, ClassLoader>? {
        val record = synchronized(lock) { records[id] } ?: return null
        val engine = record.engine
        val loader = record.loader
        return if (engine != null && loader != null) engine to loader else null
    }

    private fun engineTriple(record: Record): Triple<String, CrawlerEngine, ClassLoader>? {
        synchronized(lock) {
            if (!record.enabled || records[record.id] !== record) return null
            if (!ensureLoadedLocked(record)) return null
            val loader = record.loader ?: return null
            val cached = record.engine
            if (cached != null) return Triple(record.id, cached, loader)
            val engine = runCatching {
                ModuleCalls.call(loader) { record.entry?.engine() }
            }.onFailure { log(record.id, "engine() 异常：${it.javaClass.simpleName}") }
                .getOrNull() ?: return null
            record.engine = engine
            engineSnapshot = engineSnapshot.filterNot { it.first == record.id } +
                Triple(record.id, engine, loader)
            VpmEngines.noteProxyEngine(record.id, engine)
            return Triple(record.id, engine, loader)
        }
    }

    // ---- 加载与生命周期 ----

    /** 实际使用时按需加载入口（页面打开等），不要求声明 lifecycle。 */
    fun entryFor(id: String): ModuleEntry? {
        synchronized(lock) {
            val record = records[id] ?: return null
            if (!record.enabled) return null
            return if (ensureLoadedLocked(record)) record.entry else null
        }
    }

    fun environmentFor(id: String): ModuleEnvironment? {
        synchronized(lock) {
            val record = records[id] ?: return null
            if (!record.enabled) return null
            return if (ensureLoadedLocked(record)) record.environment else null
        }
    }

    private fun ensureLoadedLocked(record: Record): Boolean {
        if (record.entry != null) return true
        val manifest = record.manifest
        if (manifest.entry.isEmpty()) return false
        return try {
            val dir = moduleDir(record)
            val archive = File(dir, "module.vpm")
            val nativeDir = File(dir, "lib/${processAbi()}")
            val loader = ModuleClassLoader(
                archive.path,
                File(app.codeCacheDir, "vpm/${record.id}").apply { mkdirs() }.path,
                if (nativeDir.isDirectory) nativeDir.path else null,
                ModuleEntry::class.java.classLoader,
                manifest.skin.bundled(),
            )
            if (nativeDir.isDirectory) nativeLoaded.add(record.id)
            val entryClass = loader.loadClass(manifest.entry)
            val entry = entryClass.getDeclaredConstructor().newInstance() as ModuleEntry
            val environment = Environment(record, loader)
            ModuleCalls.call(loader) { entry.attach(environment) }
            record.entry = entry
            record.loader = loader
            record.environment = environment
            true
        } catch (error: Exception) {
            log(record.id, "入口加载失败：${error.javaClass.simpleName}")
            false
        } catch (error: LinkageError) {
            log(record.id, "入口加载失败：${error.javaClass.simpleName}")
            false
        }
    }

    private fun dispatchInstallLocked(record: Record, previousVersionCode: Int) {
        val entry = record.entry ?: return
        if (record.installedVersionCode == 0) {
            ModuleCalls.run(record.id, "onInstall") { entry.onInstall() }
            ModuleCalls.run(record.id, "onEnable") { entry.onEnable() }
        } else if (record.installedVersionCode != record.manifest.versionCode) {
            ModuleCalls.run(record.id, "onUpdate") { entry.onUpdate(previousVersionCode) }
            ModuleCalls.run(record.id, "onEnable") { entry.onEnable() }
        } else {
            ModuleCalls.run(record.id, "onEnable") { entry.onEnable() }
        }
        record.installedVersionCode = record.manifest.versionCode
        saveRegistryLocked()
    }

    private fun dispatchReadyLocked(record: Record) {
        val entry = record.entry ?: return
        if (record.ready) return
        record.ready = true
        ModuleCalls.run(record.id, "onHostReady") { entry.onHostReady() }
        // 内部代理恢复意愿在宿主就绪后通知模块自行拉起内核。
        runCatching { VpmProxy.notifyResumeIfWanted(record) }
        if (foreground && !record.foregroundSent) {
            record.foregroundSent = true
            ModuleCalls.run(record.id, "onHostForeground") { entry.onHostForeground() }
        }
    }

    // ---- 2b：模块监听、默认首页与仲裁 ----

    private const val KEY_DEFAULT_HOME = "default_home"

    /** 模块集/启停/默认首页变化时主线程通知。 */
    fun addModuleListener(listener: Runnable): AutoCloseable {
        moduleListeners.add(listener)
        return AutoCloseable { moduleListeners.remove(listener) }
    }

    private fun notifyModuleListeners() {
        if (moduleListeners.isEmpty()) return
        mainHandler.post {
            for (listener in moduleListeners) {
                runCatching { listener.run() }
                    .onFailure { log("host", "模块监听异常：${it.javaClass.simpleName}") }
            }
        }
    }

    fun isDefaultHome(id: String): Boolean = _defaultHomeId.value == id

    internal fun registeredSource(key: String): com.github.tvbox.osc.bean.SourceBean? {
        if (VpmMedia.isMediaSource(key)) {
            val moduleId = moduleIdForMediaKey(key) ?: return null
            return VpmMedia.sourceBean(moduleId, manifestOf(moduleId)?.name.orEmpty())
        }
        val source = synchronized(lock) {
            sources.values.firstOrNull { VpmEngines.sourceKey(it) == key || it.api == key }
        } ?: return null
        if (!isModuleEnabled(source.moduleId)) return null
        return VpmEngines.toSourceBean(source)
    }

    internal fun isModuleEnabled(id: String): Boolean =
        synchronized(lock) { records[id]?.enabled == true }

    /** 已加载模块的类加载器；ModuleCalls 派发回调时据此设置 TCCL。 */
    @JvmStatic
    fun loaderOf(id: String): ClassLoader? =
        synchronized(lock) { records[id]?.loader }

    internal fun manifestOf(id: String): ModuleManifest? =
        synchronized(lock) { records[id]?.manifest }

    /** kind 逗号组合拆分（如 "ui,vpn"），小写去空白。 */
    internal fun kindTokens(manifest: ModuleManifest): Set<String> =
        manifest.kind.split(',').map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }.toSet()

    internal fun isForeground(): Boolean = synchronized(lock) { foreground }

    internal fun isCurrentRecord(record: Record): Boolean =
        synchronized(lock) { records[record.id] === record && record.enabled }

    /** VPN 入口校验：模块已启用、SDK 受支持且 kind 声明 vpn。 */
    internal fun requireVpnModule(id: String): Record {
        val record = synchronized(lock) { records[id] }
            ?: throw IllegalStateException("VPN 模块未启用")
        if (!record.enabled) throw IllegalStateException("VPN 模块未启用")
        record.manifest.requireCurrentSdk()
        if (!kindTokens(record.manifest).contains("vpn")) {
            throw IllegalArgumentException("模块未声明 VPN 能力")
        }
        return record
    }

    /**
     * 设置/取消默认首页皮肤（持久化 prefs，emit home/navigation/modules）。
     * enabled=true 时模块须为完整皮肤；未启用则先经 switchSkin 启用并转移。
     */
    fun setDefaultHome(id: String?, enabled: Boolean) {
        if (!enabled) {
            if (id == null || _defaultHomeId.value == id) {
                synchronized(lock) { clearDefaultHomeLocked() }
                publish()
                emitHomeEvents()
            }
            return
        }
        if (id == null) return
        val record = synchronized(lock) { records[id] } ?: return
        if (!record.manifest.skin.exclusive()) return
        if (!record.enabled) {
            // switchSkin 只在已有默认时转移；此处明确设为默认，切换后补设。
            val error = switchSkin(id)
            if (error != null) {
                log(id, "设为默认首页失败：$error")
                return
            }
            lifecycleExecutor.execute {
                synchronized(lock) {
                    if (records[id]?.enabled == true) setDefaultHomeLocked(id)
                    updateDynamicShortcut()
                    publish()
                }
                emitHomeEvents()
            }
            return
        }
        synchronized(lock) {
            setDefaultHomeLocked(id)
            updateDynamicShortcut()
        }
        publish()
        emitHomeEvents()
    }

    private fun emitHomeEvents() {
        VpmEvents.emit("home")
        VpmEvents.emit("navigation")
        VpmEvents.emit("modules")
    }

    private fun setDefaultHomeLocked(id: String) {
        _defaultHomeId.value = id
        hostPrefs().edit().putString(KEY_DEFAULT_HOME, id).apply()
    }

    private fun clearDefaultHomeLocked() {
        _defaultHomeId.value = null
        hostPrefs().edit().remove(KEY_DEFAULT_HOME).apply()
        updateDynamicShortcut()
    }

    /** 桌面「原始首页」：当前进程内临时跳过默认皮肤一次。 */
    fun requestOriginalHomeOnce() {
        _originalHomeOnce.value = true
        notifyModuleListeners()
        VpmEvents.emit("home")
    }

    fun consumeOriginalHomeOnce(): Boolean {
        val value = _originalHomeOnce.value
        if (value) _originalHomeOnce.value = false
        return value
    }

    /** 与已启用模块的冲突（占用者名称 to 原因）；皮肤独占与内置 handler 类型。 */
    private fun conflictOf(manifest: ModuleManifest, excludeId: String): Pair<String, String>? {
        for (other in records.values) {
            if (other.id == excludeId || !other.enabled) continue
            if (manifest.skin.conflicts(other.manifest.skin)) {
                return other.manifest.name to "完整皮肤独占"
            }
            val type = ContentRule.conflict(manifest.handlers, other.manifest.handlers)
            if (type.isNotEmpty()) return other.manifest.name to "内置类型 $type"
        }
        return null
    }

    private fun handlerConflictOf(
        manifest: ModuleManifest,
        excludeId: String,
    ): Pair<String, String>? {
        for (other in records.values) {
            if (other.id == excludeId || !other.enabled) continue
            val type = ContentRule.conflict(manifest.handlers, other.manifest.handlers)
            if (type.isNotEmpty()) return other.manifest.name to "内置类型 $type"
        }
        return null
    }

    // ---- 2b：详情插槽索引 ----

    private val standardPositions = setOf(
        DetailSlot.TOOLBAR_ACTIONS, DetailSlot.TITLE_ACTIONS, DetailSlot.AFTER_TITLE,
        DetailSlot.MEDIA_ACTIONS, DetailSlot.BEFORE_EPISODES, DetailSlot.AFTER_EPISODES,
        DetailSlot.COMMENT_ACTIONS, DetailSlot.DESCRIPTION_ACTIONS,
        DetailSlot.AFTER_DESCRIPTION, DetailSlot.RECOMMENDATIONS,
        DetailSlot.RELATED_TABS, DetailSlot.RELATED_ACTIONS,
        DetailSlot.DETAIL_BOTTOM, DetailSlot.CONTENT,
    )
    private val customPositionPattern =
        Regex("[A-Za-z0-9][A-Za-z0-9._-]{1,95}:[A-Za-z][A-Za-z0-9._-]{0,63}")

    /** presentations 显式声明（SDK 12）返回模式集；未声明返回 null 表示 legacy。 */
    private fun presentationsOf(slot: JSONObject, sdk: Int): Set<String>? {
        val modes = slot.optJSONArray("presentations") ?: return null
        if (sdk < 12) return null
        val allowed = linkedSetOf<String>()
        for (i in 0 until minOf(modes.length(), 3)) {
            val mode = modes.optString(i)
            if (mode == SlotInfo.INLINE || mode == SlotInfo.SHEET || mode == SlotInfo.PAGE) {
                allowed.add(mode)
            }
        }
        return allowed
    }

    private fun slotMatches(record: Record, slot: JSONObject, site: String): Boolean {
        if (slot.optBoolean("homeOnly", false) && _defaultHomeId.value != record.id) {
            return false
        }
        val declaredSite = slot.optString("site").trim()
        if (declaredSite.isNotEmpty()) return declaredSite == site
        if (slot.optString("position") == DetailSlot.CONTENT &&
            !slot.optBoolean("global", false)
        ) {
            // detail.content 默认限制为本模块站源，global 显式放开。
            return isModuleSite(record.id, site)
        }
        return true
    }

    private fun isModuleSite(moduleId: String, site: String): Boolean {
        if (site.isEmpty()) return false
        synchronized(lock) {
            return sources.values.any {
                it.moduleId == moduleId && VpmEngines.sourceKey(it) == site
            }
        }
    }

    internal fun instanceIdForSite(site: String): String {
        synchronized(lock) {
            return sources.values.firstOrNull { VpmEngines.sourceKey(it) == site }
                ?.instanceId.orEmpty()
        }
    }

    /**
     * 已启用模块 detailSlots 索引（只读清单，不加载入口）。
     * 含 legacy presentations 推导、site/homeOnly/global 过滤、order 排序；
     * detail.content 不在此列。path 含祖先模块 id，达 3 层不再提供子插槽。
     */
    fun slotInfos(site: String, path: Set<String>): List<SlotInfo> {
        if (path.size >= 3) return emptyList()
        val found = mutableListOf<SlotInfo>()
        val enabled = synchronized(lock) { records.values.filter { it.enabled } }
        for (record in enabled) {
            val manifest = record.manifest
            if (manifest.sdk < 10 || manifest.entry.isEmpty() || record.id in path) continue
            val items = manifest.json.optJSONArray("detailSlots") ?: continue
            for (i in 0 until minOf(32, items.length())) {
                val slot = items.optJSONObject(i) ?: continue
                val position = slot.optString("position").trim()
                val route = slot.optString("route").trim()
                if (position.isEmpty() || route.isEmpty()) continue
                if (position == DetailSlot.CONTENT) continue
                val custom = position.contains(":")
                if (custom) {
                    if (manifest.sdk < 12 || !customPositionPattern.matches(position)) continue
                } else {
                    if (position !in standardPositions) continue
                    if (site.isEmpty()) continue
                }
                if (!slotMatches(record, slot, site)) continue
                val declared = presentationsOf(slot, manifest.sdk)
                val allowed = declared ?: setOf(
                    if (position == DetailSlot.COMMENT_ACTIONS) SlotInfo.SHEET
                    else SlotInfo.INLINE
                )
                if (allowed.isEmpty()) continue
                found.add(
                    SlotInfo(
                        manifest.id, manifest.name, position, route,
                        slot.optString("title").ifBlank { manifest.name },
                        slot.optInt("order", 100), allowed,
                    )
                )
            }
        }
        return found.sortedWith(
            compareBy<SlotInfo> { it.order }.thenBy { it.moduleId }.thenBy { it.route }
        )
    }

    /** detail.content 提供方（site 匹配或 global；homeOnly 仅默认首页期间）。 */
    fun detailContentSpec(site: String): VpmDetailContent? {
        val candidates = mutableListOf<Triple<Int, String, VpmDetailContent>>()
        val enabled = synchronized(lock) { records.values.filter { it.enabled } }
        for (record in enabled) {
            val manifest = record.manifest
            if (manifest.sdk < 10 || manifest.entry.isEmpty()) continue
            val items = manifest.json.optJSONArray("detailSlots") ?: continue
            for (i in 0 until minOf(32, items.length())) {
                val slot = items.optJSONObject(i) ?: continue
                if (slot.optString("position") != DetailSlot.CONTENT) continue
                val route = slot.optString("route").trim()
                if (route.isEmpty()) continue
                if (!slotMatches(record, slot, site)) continue
                val legacy = presentationsOf(slot, manifest.sdk) == null
                candidates.add(
                    Triple(
                        slot.optInt("order", 100), manifest.id,
                        VpmDetailContent(
                            moduleId = manifest.id,
                            route = route,
                            manageSlots = manifest.sdk >= 12 &&
                                manifest.json.optBoolean("manageDetailSlots", false),
                            legacy = legacy,
                        ),
                    )
                )
            }
        }
        return candidates
            .sortedWith(compareBy<Triple<Int, String, VpmDetailContent>> { it.first }
                .thenBy { it.second })
            .firstOrNull()?.third
    }

    /** 插槽声明是否仍存在（防构造任意路由），返回 legacy 标记。 */
    private fun slotLegacy(moduleId: String, position: String, route: String): Boolean? {
        val manifest = manifestOf(moduleId) ?: return null
        val items = manifest.json.optJSONArray("detailSlots") ?: return null
        for (i in 0 until minOf(32, items.length())) {
            val slot = items.optJSONObject(i) ?: continue
            if (slot.optString("position") == position &&
                slot.optString("route").trim() == route
            ) {
                return presentationsOf(slot, manifest.sdk) == null
            }
        }
        return null
    }

    // ---- 2b：内嵌页工厂（详情内容/插槽/皮肤首页） ----

    /**
     * 创建 detail.content 页面 View；legacy 走 DetailProvider.create，
     * SDK 12 presentations 走 pages().create+selection。失败返回 null。
     * 生命周期由返回 View 的 attach/detach 与模块启停管理。
     */
    fun createDetailPage(
        spec: VpmDetailContent,
        detail: DetailHost,
        activity: Activity,
    ): View? {
        val selection = vpmSanitizeSelection(
            runCatching { detail.media() }.getOrNull(), detail = true,
        )
        val site = selection.optString("site")
        return createEmbedded(
            activity = activity,
            moduleId = spec.moduleId,
            instance = instanceIdForSite(site),
            selection = selection,
            detail = detail,
            content = null,
            path = setOf(spec.moduleId),
            inlineSlot = true,
            vodHome = false,
            themeMode = VpmThemeMode.ALWAYS,
            systemBarsAllowed = false,
            fillHeight = false,
            backAction = { dispatchBack(activity) },
        ) { entry ->
            if (spec.legacy) {
                entry.detail()?.create(spec.route, detail)
            } else {
                entry.pages()?.create(spec.route, instanceIdForSite(site))
            }
        }
    }

    /**
     * 通用单插槽挂载（相关推荐页签等处直接挂载）。
     * legacy 走 DetailProvider，其余 pages().create。失败返回 null。
     */
    fun createSlotView(
        info: SlotInfo,
        selection: JSONObject,
        detail: DetailHost?,
        activity: Activity,
        path: Set<String>,
    ): View? {
        if (info.moduleId in path || path.size >= 3) return null
        val legacy = slotLegacy(info.moduleId, info.position, info.route) ?: return null
        val snapshot = vpmSanitizeSelection(selection, detail != null)
        val site = snapshot.optString("site")
        val detailHost = detail ?: SnapshotDetailHost(snapshot, activity, path + info.moduleId)
        return createEmbedded(
            activity = activity,
            moduleId = info.moduleId,
            instance = instanceIdForSite(site),
            selection = snapshot,
            detail = detailHost,
            content = null,
            path = path + info.moduleId,
            inlineSlot = true,
            vodHome = false,
            themeMode = VpmThemeMode.ALWAYS,
            systemBarsAllowed = false,
            fillHeight = false,
            backAction = { dispatchBack(activity) },
        ) { entry ->
            if (legacy) {
                entry.detail()?.create(info.route, detailHost)
            } else {
                entry.pages()?.create(info.route, instanceIdForSite(site))
            }
        }
    }

    /** 皮肤首页 View（Tab.Home 内嵌）；失败返回 null 由 UI 回退官方首页。 */
    fun createHomeView(moduleId: String, activity: Activity): View? {
        val record = synchronized(lock) { records[moduleId] } ?: return null
        if (!record.enabled || !record.manifest.skin.exclusive()) return null
        val route = record.manifest.json.optString("homeRoute").trim()
        if (route.isEmpty()) return null
        return createEmbedded(
            activity = activity,
            moduleId = moduleId,
            instance = "",
            selection = JSONObject(),
            detail = null,
            content = null,
            path = setOf(moduleId),
            inlineSlot = false,
            vodHome = true,
            themeMode = VpmThemeMode.INHERIT_ONLY,
            systemBarsAllowed = true,
            fillHeight = true,
            backAction = { VpmUiBridge.requestShowAll() },
        ) { entry -> entry.pages()?.create(route, "") }
    }

    fun homeNavigationMode(moduleId: String): String {
        val manifest = manifestOf(moduleId) ?: return "default"
        return navigationModeOf(manifest)
    }

    /** 详情页插槽会话（DetailHost.slots 的宿主实现入口）。 */
    fun slotSession(
        activity: Activity,
        media: JSONObject?,
        detail: DetailHost?,
        path: Set<String>,
    ): SlotHost = VpmSlotSession(
        activity = activity,
        path = path,
        media = media,
        detail = detail,
        parentVisible = { !activity.isDestroyed },
        onClosed = {},
    )

    private fun dispatchBack(activity: Activity) {
        if (activity is ComponentActivity) {
            activity.onBackPressedDispatcher.onBackPressed()
        } else {
            activity.finish()
        }
    }

    /** 无真实详情时的快照 DetailHost：只读 media，播放操作不接管。 */
    private class SnapshotDetailHost(
        private val snapshot: JSONObject,
        private val activity: Activity,
        private val path: Set<String>,
    ) : DetailHost {
        override fun media(): JSONObject =
            runCatching { JSONObject(snapshot.toString()) }.getOrDefault(JSONObject())

        override fun playback(): JSONObject = JSONObject()
        override fun selectEpisode(line: Int, episode: Int) {}
        override fun control(action: String, value: Long) {}
        override fun slots(): SlotHost = VpmRuntime.slotSession(activity, snapshot, null, path)
    }

    internal fun createEmbedded(
        activity: Activity,
        moduleId: String,
        instance: String,
        selection: JSONObject,
        detail: DetailHost?,
        content: com.fongmi.vodplus.module.content.ContentHost?,
        path: Set<String>,
        inlineSlot: Boolean,
        vodHome: Boolean,
        themeMode: VpmThemeMode,
        systemBarsAllowed: Boolean,
        fillHeight: Boolean,
        backAction: () -> Unit,
        pageFactory: (ModuleEntry) -> ModulePage?,
    ): View? {
        val record = synchronized(lock) { records[moduleId] } ?: return null
        if (!record.enabled) return null
        val entry = entryFor(moduleId) ?: return null
        val environment = environmentFor(moduleId) ?: return null
        val page = try {
            pageFactory(entry)
        } catch (error: Exception) {
            log(moduleId, "页面创建失败：${error.javaClass.simpleName}")
            null
        } catch (error: LinkageError) {
            log(moduleId, "页面创建失败：${error.javaClass.simpleName}")
            null
        } ?: return null
        val host = VpmPageHost(
            activity = activity,
            moduleId = moduleId,
            moduleName = record.manifest.name,
            instance = instance,
            environment = environment,
            selectionData = selection,
            detailHost = detail,
            contentHost = content,
            path = path,
            inlineSlot = inlineSlot,
            vodHome = vodHome,
            themeMode = themeMode,
            inheritHostTheme = record.manifest.inheritHostTheme,
            systemBarsAllowed = systemBarsAllowed,
            isSheet = false,
            backAction = backAction,
        )
        host.edgeToEdgeEnabled = runCatching { page.edgeToEdge() }.getOrDefault(false)
        val view = try {
            page.createView(host, null)
        } catch (error: Exception) {
            log(moduleId, "页面渲染失败：${error.javaClass.simpleName}")
            null
        } catch (error: LinkageError) {
            log(moduleId, "页面渲染失败：${error.javaClass.simpleName}")
            null
        }
        if (view == null) {
            host.close()
            ModuleCalls.run(moduleId, "page.destroy") { page.destroy() }
            return null
        }
        return VpmEmbeddedPageView(activity, moduleId, page, host, view, fillHeight)
    }

    // ---- 2b：菜单、模块页与 tabs ----

    fun menus(position: String): List<VpmMenu> {
        val found = mutableListOf<Pair<Int, VpmMenu>>()
        val enabled = synchronized(lock) { records.values.filter { it.enabled } }
        for (record in enabled) {
            val manifest = record.manifest
            if (manifest.sdk < 10 || manifest.entry.isEmpty()) continue
            val items = manifest.json.optJSONArray("menus") ?: continue
            for (i in 0 until minOf(32, items.length())) {
                val item = items.optJSONObject(i) ?: continue
                if (item.optString("position") != position) continue
                val route = item.optString("route").trim()
                if (route.isEmpty()) continue
                found.add(
                    item.optInt("order", 100) to VpmMenu(
                        moduleId = manifest.id,
                        moduleName = manifest.name,
                        position = position,
                        title = item.optString("title").ifBlank { manifest.name },
                        route = route,
                    )
                )
            }
        }
        return found.sortedWith(compareBy<Pair<Int, VpmMenu>> { it.first }
            .thenBy { it.second.moduleId }).map { it.second }
    }

    /** 打开长按菜单路由；opensAsSheet 决定面板或独立页。 */
    fun openMenu(context: Context, menu: VpmMenu, selection: JSONObject) {
        val entry = entryFor(menu.moduleId)
        val sheet = entry?.let {
            runCatching { it.pages()?.opensAsSheet(menu.route) }.getOrDefault(false)
        } ?: false
        openModulePage(context, menu.moduleId, menu.route, "", selection, sheet)
    }

    fun openModulePage(
        context: Context,
        moduleId: String,
        route: String,
        instance: String = "",
        selection: JSONObject? = null,
        sheet: Boolean = false,
    ) {
        openModulePage(context, moduleId, route, instance, selection, sheet, emptySet(), null)
    }

    internal fun openModulePage(
        context: Context,
        moduleId: String,
        route: String,
        instance: String,
        selection: JSONObject?,
        sheet: Boolean,
        slotPath: Set<String>,
        detail: DetailHost?,
    ) {
        val intent = VpmPageActivity.intent(context, moduleId, route, instance)
            .putExtra(VpmPageActivity.EXTRA_SHEET, sheet)
        if (selection != null && selection.length() > 0) {
            val detailFlag = selection.optBoolean("detail", detail != null)
            intent.putExtra(
                VpmPageActivity.EXTRA_SELECTION,
                vpmSanitizeSelection(selection, detailFlag).toString(),
            )
        }
        if (slotPath.isNotEmpty()) {
            intent.putExtra(VpmPageActivity.EXTRA_SLOT_PATH, slotPath.toTypedArray())
        }
        if (detail != null) {
            val token = UUID.randomUUID().toString()
            detailContexts[token] = DetailContext(detail, slotPath)
            intent.putExtra(VpmPageActivity.EXTRA_DETAIL_TOKEN, token)
        }
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { log(moduleId, "打开模块页失败：${it.javaClass.simpleName}") }
    }

    internal fun detailContext(token: String): DetailContext? = detailContexts[token]

    internal fun releaseDetailContext(token: String) {
        detailContexts.remove(token)
    }

    /** 打开模块设置页（settingsRoute/settingsAsSheet 由模块决定）；无页面返回 false。 */
    fun openModuleSettings(context: Context, moduleId: String): Boolean {
        val entry = entryFor(moduleId) ?: return false
        val provider = runCatching { entry.pages() }.getOrNull() ?: return false
        val route = runCatching { provider.settingsRoute() }.getOrDefault("settings")
        val sheet = runCatching { provider.settingsAsSheet() }.getOrDefault(false)
        openModulePage(context, moduleId, route, "", null, sheet)
        return true
    }

    /** 已启用模块 tabs（按需加载入口，异常隔离）。 */
    fun moduleTabs(): List<Pair<String, ModuleTab>> {
        val enabled = synchronized(lock) { records.values.filter { it.enabled } }
        val result = mutableListOf<Pair<String, ModuleTab>>()
        for (record in enabled) {
            if (record.manifest.entry.isEmpty()) continue
            val entry = entryFor(record.id) ?: continue
            val tabs = runCatching { entry.tabs() }
                .onFailure { log(record.id, "tabs() 异常：${it.javaClass.simpleName}") }
                .getOrNull().orEmpty()
            for (tab in tabs) {
                if (tab.id.isBlank() || tab.route.isBlank() || tab.title.isBlank()) continue
                result.add(record.id to tab)
            }
        }
        return result
    }

    // ---- 2b：内容处理器 ----

    /**
     * 匹配内容处理器：读 vod_player/vod_mime/vod_extra 与标签字段，
     * site 标签由调用方放入 item["siteTag"]。无匹配返回 null 走原分发。
     */
    fun matchContent(item: JSONObject): ContentRule? {
        val rules = synchronized(lock) {
            records.values.filter { it.enabled }.flatMap { it.manifest.handlers }
        }
        if (rules.isEmpty()) return null
        val player = item.optString("vod_player")
        val labels = buildString {
            append(item.optString("siteTag"))
            append(' ')
            append(item.optString("tag"))
            append(' ')
            append(item.optString("vod_tag"))
            append(' ')
            val type = item.optString("type").ifBlank { item.optString("type_name") }
            if (type.isNotBlank()) append('[').append(type).append(']')
        }
        val extra = item.optJSONObject("vod_extra")
        val url = extra?.optString("url").orEmpty()
            .ifBlank { item.optString("url") }
            .ifBlank { item.optString("vod_url") }
            .ifBlank { item.optJSONObject("resolved")?.optString("url").orEmpty() }
        val mime = item.optString("vod_mime").ifBlank { item.optString("mime") }
        return ContentRule.match(rules, player, labels, url, mime)
    }

    /**
     * 打开内容处理器页面。engine=music 时先经桥播放该条目再打开页面。
     * 无匹配返回 false，调用方继续原分发。
     */
    fun openContent(
        context: Context,
        item: JSONObject,
        queue: List<JSONObject> = emptyList(),
    ): Boolean {
        val rule = matchContent(item) ?: return false
        val record = synchronized(lock) { records[rule.module()] } ?: return false
        if (!record.enabled) return false
        if (rule.hostMusic()) {
            VpmUiBridge.requestOpenDetail(
                item.optString("site"),
                item.optString("id").ifBlank { item.optString("vod_id") },
                item.optString("title").ifBlank { item.optString("vod_name") },
                item.optString("poster").ifBlank { item.optString("vod_pic") },
            )
        }
        val intent = VpmPageActivity.intent(context, rule.module(), rule.route(), "")
        val token = java.util.UUID.randomUUID().toString()
        synchronized(lock) {
            val now = System.currentTimeMillis()
            pendingContents.entries.removeAll { now - it.value.createdAt > 5 * 60_000L }
            while (pendingContents.size >= 16) {
                pendingContents.remove(pendingContents.keys.firstOrNull() ?: break)
            }
            pendingContents[token] = PendingContent(rule.module(), rule.id(), item, queue.take(500), now)
        }
        intent.putExtra(VpmPageActivity.EXTRA_CONTENT_TOKEN, token)
        val foreground = context as? Activity ?: runCatching {
            com.github.tvbox.osc.base.App.getInstance().currentActivity
        }.getOrNull()?.takeUnless { it.isFinishing || it.isDestroyed }
        val target = foreground ?: context
        if (target !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { target.startActivity(intent) }
            .onFailure {
                synchronized(lock) { pendingContents.remove(token) }
                log(rule.module(), "打开内容页失败：${it.javaClass.simpleName}${it.message?.let { m -> ":$m" }.orEmpty()}")
            }
            .isSuccess
    }

    internal fun takeContent(token: String): PendingContent? =
        synchronized(lock) { pendingContents.remove(token) }

    internal fun contentRule(moduleId: String, handlerId: String): ContentRule? =
        synchronized(lock) {
            records[moduleId]?.manifest?.handlers?.firstOrNull { it.id() == handlerId }
        }

    internal fun signerOf(moduleId: String): String =
        synchronized(lock) { records[moduleId]?.signer.orEmpty() }

    // ---- 2b：播放上报与阅读源 ----

    /**
     * 播放上报：仅当 sourceKey 是模块站源（含媒体推送合成源）时绑定
     * engine.playback 会话并转发；主线程按顺序派发。
     */
    fun reportPlayback(
        sourceKey: String,
        itemId: String,
        reference: String,
        positionMs: Long,
        completed: Boolean,
        event: PlaybackSession.Event,
    ) {
        mainHandler.post {
            val (moduleId, instanceId) = moduleForSourceKey(sourceKey) ?: return@post
            reportOnMain(moduleId, instanceId, sourceKey, itemId, reference, positionMs, completed, event)
        }
    }

    /** 阅读扩展的章节/收听进度，直接绑定到来源模块的 playback 会话。 */
    internal fun reportModulePlayback(
        moduleId: String,
        sessionKey: String,
        itemId: String,
        reference: String,
        positionMs: Long,
        completed: Boolean,
        event: PlaybackSession.Event,
    ) {
        mainHandler.post {
            reportOnMain(moduleId, "", sessionKey, itemId, reference, positionMs, completed, event)
        }
    }

    private fun reportOnMain(
        moduleId: String,
        instanceId: String,
        sessionKey: String,
        itemId: String,
        reference: String,
        positionMs: Long,
        completed: Boolean,
        event: PlaybackSession.Event,
    ) {
        synchronized(lock) {
            val key = PlaybackKey(moduleId, sessionKey, itemId, reference)
            val existing = playbackSessions[key]
            if (event == PlaybackSession.Event.STOP) {
                if (existing == null) return
                playbackSessions.remove(key)
                ModuleCalls.run(moduleId, "playback.stop") {
                    existing.session.report(event, if (positionMs < 0) existing.position else positionMs, completed)
                }
            } else {
                val active = existing ?: run {
                    val record = records[moduleId] ?: return
                    val engine = engineTriple(record)?.second ?: return
                    val session = runCatching { engine.playback(instanceId, itemId, reference) }
                        .onFailure { log(moduleId, "playback() 异常：${it.javaClass.simpleName}") }
                        .getOrNull() ?: return
                    ActivePlayback(session, positionMs).also {
                        playbackSessions[key] = it
                        ModuleCalls.run(moduleId, "playback.start") {
                            session.report(PlaybackSession.Event.START, positionMs, false)
                        }
                    }
                }
                if (event == PlaybackSession.Event.PROGRESS) {
                    active.position = positionMs
                    ModuleCalls.run(moduleId, "playback.report") { active.session.report(event, positionMs, completed) }
                }
            }
        }
        if (event != PlaybackSession.Event.PROGRESS) {
            VpmEvents.emit("playback")
        }
    }

    private fun closePlaybackLocked(moduleId: String) {
        for (key in playbackSessions.keys.filter { it.moduleId == moduleId }) {
            val active = playbackSessions.remove(key) ?: continue
            ModuleCalls.run(moduleId, "playback.stop") {
                active.session.report(PlaybackSession.Event.STOP, active.position, false)
            }
        }
    }

    private fun moduleForSourceKey(sourceKey: String): Pair<String, String>? {
        if (VpmMedia.isMediaSource(sourceKey)) {
            val moduleId = moduleIdForMediaKey(sourceKey) ?: return null
            return moduleId to ""
        }
        synchronized(lock) {
            val source = sources.values.firstOrNull {
                VpmEngines.sourceKey(it) == sourceKey || it.api == sourceKey
            } ?: return null
            if (records[source.moduleId]?.enabled != true) return null
            return source.moduleId to source.instanceId
        }
    }

    internal fun moduleIdForMediaKey(key: String): String? {
        synchronized(lock) {
            return records.values.firstOrNull {
                it.enabled && VpmMedia.sourceKey(it.id) == key
            }?.id
        }
    }

    fun isReadingSource(api: String): Boolean {
        if (api.isBlank()) return false
        for ((id, engine, loader) in enabledEngines()) {
            val reading = runCatching {
                ModuleCalls.call(loader) { engine.isReadingSource(api) }
            }.onFailure { log(id, "isReadingSource 异常：${it.javaClass.simpleName}") }
                .getOrDefault(false)
            if (reading) return true
        }
        return false
    }

    // ---- 2b：bundled 资源上下文与桌面入口 ----

    /**
     * bundled 资源（assets/runtime-resources.apk，包号 0x7e）上下文；
     * 非 bundled 模块返回 base。按 base Activity 缓存包装上下文。
     */
    fun moduleViewContext(id: String, base: Context): Context {
        // ModuleUi 组件要求 Material 主题，宿主 Activity 是 AppCompat 主题，统一包一层。
        val themedBase = ContextThemeWrapper(
            base, com.github.tvbox.osc.mobile.R.style.VpmModuleTheme,
        )
        val record = synchronized(lock) { records[id] } ?: return themedBase
        if (!record.manifest.skin.bundled()) return themedBase
        synchronized(lock) {
            if (record.viewContextBase?.get() === base) {
                record.viewContext?.let { return it }
            }
        }
        entryFor(id) ?: return themedBase
        val loader = synchronized(lock) { record.loader } ?: return themedBase
        val dir = moduleDir(record)
        val created = runCatching {
            ModuleContext(themedBase, id, File(dir, "module.vpm"), dataDir(id), loader)
        }.onFailure { log(id, "bundled 上下文创建失败：${it.javaClass.simpleName}") }
            .getOrNull() ?: return themedBase
        synchronized(lock) {
            record.viewContextBase = WeakReference(base)
            record.viewContext = created
        }
        return created
    }

    /**
     * 桌面入口：requestPinShortcut 指向 VpmPageActivity desktopRoute。
     *
     * 独立文档任务：NEW_TASK|NEW_DOCUMENT + 每模块唯一 data uri，
     * 配 Manifest documentLaunchMode="intoExisting"，系统按 root intent
     * （action/data/component，extras 不参与）匹配已有文档任务——同模块
     * 重复点桌面图标回到已有任务走 onNewIntent，不同模块各一张最近任务
     * 卡片，不再压进本体任务栈。不用 MULTIPLE_TASK（那是每次新建）。
     */
    fun requestDesktopShortcut(context: Context, moduleId: String): Boolean {
        val record = synchronized(lock) { records[moduleId] } ?: return false
        val manager = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!manager.isRequestPinShortcutSupported) return false
        val info = desktopShortcutInfo(context, record) ?: return false
        // 已钉在桌面的同 id 快捷方式先刷新 intent（旧版无文档标志），
        // 免得用户必须删掉重加才生效；启动器不支持时忽略。
        runCatching { manager.updateShortcuts(listOf(info)) }
        return runCatching { manager.requestPinShortcut(info, null) }
            .onFailure { log(moduleId, "桌面入口请求失败：${it.javaClass.simpleName}") }
            .getOrDefault(false)
    }

    private fun desktopRouteOf(record: Record): String =
        record.manifest.desktopRoute.ifBlank {
            record.manifest.json.optString("homeRoute").trim()
        }

    private fun desktopShortcutInfo(context: Context, record: Record): ShortcutInfo? {
        val route = desktopRouteOf(record)
        if (route.isEmpty() || record.manifest.entry.isEmpty()) return null
        val intent = VpmPageActivity.intent(context, record.id, route, "")
            .setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("koreplay://vpm/${Uri.encode(record.id)}"))
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT
            )
        return ShortcutInfo.Builder(context, "vpm_desktop_${record.id}")
            .setShortLabel(record.manifest.name)
            .setLongLabel(record.manifest.name)
            .setIcon(moduleIcon(context, record))
            .setIntent(intent)
            .build()
    }

    /**
     * 迁移已钉桌面的旧模块快捷方式：intent 还没有 NEW_DOCUMENT 标志的，
     * 用新 intent updateShortcuts 刷新，用户不用删掉重加。无旧的直接跳过。
     */
    private fun refreshPinnedDesktopShortcuts() {
        if (!::app.isInitialized) return
        runCatching {
            val manager = app.getSystemService(ShortcutManager::class.java) ?: return
            val stale = manager.pinnedShortcuts.filter { info ->
                info.id.startsWith("vpm_desktop_") &&
                    ((info.intent?.flags ?: 0) and Intent.FLAG_ACTIVITY_NEW_DOCUMENT) == 0
            }
            if (stale.isEmpty()) return
            val updates = stale.mapNotNull { info ->
                val record = synchronized(lock) {
                    records[info.id.removePrefix("vpm_desktop_")]
                } ?: return@mapNotNull null
                desktopShortcutInfo(app, record)
            }
            if (updates.isNotEmpty()) manager.updateShortcuts(updates)
        }.onFailure { log("host", "桌面快捷方式迁移失败：${it.javaClass.simpleName}") }
    }

    /** 模块本地图标 Bitmap（任务卡片用），无本地图标返回 null。 */
    internal fun moduleIconBitmap(moduleId: String): Bitmap? {
        val record = synchronized(lock) { records[moduleId] } ?: return null
        return runCatching { localIconFile(record)?.let { decodeSampledIcon(it) } }
            .getOrNull()
    }

    /** 桌面快捷方式图标：优先模块自带本地图标，拿不到回退应用图标。 */
    private fun moduleIcon(context: Context, record: Record): Icon {
        val bitmap = localIconFile(record)?.let { decodeSampledIcon(it) }
        return if (bitmap != null) Icon.createWithBitmap(bitmap) else appIcon(context)
    }

    private fun appIcon(context: Context): Icon {
        val resId = runCatching {
            context.packageManager.getApplicationInfo(context.packageName, 0).icon
        }.getOrDefault(0)
        return if (resId != 0) {
            Icon.createWithResource(context, resId)
        } else {
            Icon.createWithResource(context, android.R.drawable.sym_def_app_icon)
        }
    }

    /**
     * 动态快捷方式维护：默认皮肤启用时加「原始首页」
     * （Intent extra vpm_original_home=true 到 MainActivity），否则移除。
     */
    private fun updateDynamicShortcut() {
        if (!::app.isInitialized) return
        refreshPinnedDesktopShortcuts()
        runCatching {
            val manager = app.getSystemService(ShortcutManager::class.java) ?: return
            val defaultId = _defaultHomeId.value
            val active = defaultId != null &&
                synchronized(lock) { records[defaultId]?.enabled == true }
            if (!active) {
                manager.dynamicShortcuts = emptyList()
                return
            }
            val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)
                ?: Intent(Intent.ACTION_MAIN).setPackage(app.packageName)
            launch.putExtra("vpm_original_home", true)
            launch.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            val info = ShortcutInfo.Builder(app, "vpm_original_home")
                .setShortLabel("原始首页")
                .setLongLabel("原始首页")
                .setIcon(appIcon(app))
                .setIntent(launch)
                .build()
            manager.dynamicShortcuts = listOf(info)
        }.onFailure { log("host", "动态快捷方式更新失败：${it.javaClass.simpleName}") }
    }

    /** 合成媒体站源随启停维护（hide=1，不进站源列表）。 */
    private fun refreshMediaSources() {
        if (!::app.isInitialized) return
        val snapshot = synchronized(lock) { records.values.toList() }
        for (record in snapshot) {
            if (record.enabled && record.manifest.entry.isNotEmpty()) {
                VpmMedia.registerSource(record.id, record.manifest.name)
            } else {
                runCatching {
                    com.github.tvbox.osc.api.ApiConfig.get()
                        .removeModuleSource(VpmMedia.sourceKey(record.id))
                }
            }
        }
    }

    // ---- 模块环境 ----

    internal class Environment(
        private val record: Record,
        private val loader: ClassLoader,
    ) : ModuleEnvironment, HostServices {

        private val moduleContext: Context by lazy {
            val dir = File(VpmRuntime.root(), "modules/${record.id}/${record.digest}")
            runCatching {
                ModuleContext(app, record.id, File(dir, "module.vpm"), VpmRuntime.dataDir(record.id), loader)
            }.getOrElse { app }
        }

        override fun moduleId(): String = record.id
        override fun abi(): String = VpmRuntime.processAbi()
        override fun context(): Context = moduleContext
        override fun assetsDirectory(): File =
            File(VpmRuntime.root(), "modules/${record.id}/${record.digest}/assets")
        override fun nativeDirectory(): File =
            File(VpmRuntime.root(), "modules/${record.id}/${record.digest}/lib/${VpmRuntime.processAbi()}")
        override fun dataDirectory(): File = VpmRuntime.dataDir(record.id)
        override fun archive(): File =
            File(VpmRuntime.root(), "modules/${record.id}/${record.digest}/module.vpm")
        override fun host(): HostServices = this
        override fun supports(capability: String): Boolean = capability in SUPPORTED
        override fun catalog(): CatalogHost = VpmCatalog(record.id)
        override fun settings(): SettingsHost = VpmRuntime.settings
        override fun config(): ConfigHost = VpmConfig(record.id)
        override fun fonts(): FontHost = VpmRuntime.fonts

        /** SDK 8：仅向声明 proxy 的模块提供宿主代理设置与接管。 */
        override fun proxy(): ProxyHost {
            if (!VpmRuntime.kindTokens(record.manifest).contains("proxy")) {
                throw UnsupportedOperationException("模块未声明 proxy 能力")
            }
            return VpmProxy.hostFor(record.id, record.signer)
        }

        /** SDK 12：仅恢复已有授权和用户明确允许的设备 VPN。 */
        override fun vpn(): VpnRestore {
            if (!VpmRuntime.kindTokens(record.manifest).contains("vpn")) {
                throw UnsupportedOperationException("模块未声明 vpn 能力")
            }
            return VpmVpnRestore(record)
        }

        override fun tasks(): ModuleTasks {
            synchronized(VpmRuntime.lock) {
                val scope = record.taskScope
                if (scope != null && scope.isActive) return scope
                val created = ModuleTaskScope(
                    { record.enabled && VpmRuntime.records[record.id] === record },
                    loader,
                ) { error -> log(record.id, "任务异常：${error.javaClass.simpleName}") }
                record.taskScope = created
                return created
            }
        }

        override fun log(moduleId: String, message: String) = VpmRuntime.log(moduleId, message)

        override fun request(
            method: String,
            url: String,
            headers: Map<String, String>,
            body: String?,
        ): String {
            val connection = URL(url).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method.uppercase()
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                if (!body.isNullOrEmpty()) {
                    connection.doOutput = true
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val stream = if (connection.responseCode in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream ?: connection.inputStream
                }
                return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }

        override fun registerSource(source: ModuleSource) {
            synchronized(VpmRuntime.lock) {
                VpmRuntime.sources["${source.moduleId}/${source.instanceId}"] = source
            }
            runCatching { ApiConfig.get().putModuleSource(VpmEngines.toSourceBean(source)) }
                .onFailure { log(record.id, "站源注册失败：${it.javaClass.simpleName}") }
        }

        override fun removeSource(moduleId: String, instanceId: String) {
            val key = synchronized(VpmRuntime.lock) {
                val removed = VpmRuntime.sources.remove("$moduleId/$instanceId")
                removed?.let(VpmEngines::sourceKey)
                    ?: VpmEngines.sourceKey(ModuleSource(moduleId, instanceId, "", "", ""))
            }
            runCatching { ApiConfig.get().removeModuleSource(key) }
            VpmEngines.releaseKey(key)
        }
    }
}
