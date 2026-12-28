package com.github.tvbox.osc.mobile.plugins.vpm

import com.fongmi.vodplus.module.settings.ConfigHost
import com.fongmi.vodplus.module.settings.SettingsHost
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.mobile.data.live.LiveConfigEntry
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.mobile.ui.theme.ThemeCodec
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperStore
import com.github.tvbox.osc.mobile.ui.wallpaper.WallpaperType
import com.github.tvbox.osc.util.HawkConfig
import com.github.tvbox.osc.util.HistoryHelper
import com.orhanobut.hawk.Hawk
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject

/**
 * 模块独占配置存储（第二批 2a）：activateAsset/activateJson 把配置落盘到
 * filesDir/vpm-config/<模块ID>.json，当前接口地址记为 vpm://模块ID/vod，
 * core 加载时经桥接读回。启用时记录原选择，停用/卸载或 restorePrevious
 * 时仅当仍在使用模块配置才恢复。
 */
internal object VpmConfigStore {

    const val MAX_CONFIG_BYTES = 512 * 1024
    private const val KEY_PREVIOUS_PREFIX = "vpm_config_previous_"
    private const val KEY_NAME_PREFIX = "vpm_config_name_"

    fun urlOf(moduleId: String): String = "vpm://$moduleId/vod"

    private fun fileOf(moduleId: String): File =
        File(VpmRuntime.appContext().filesDir, "vpm-config/$moduleId.json")

    fun load(apiUrl: String): String? {
        val moduleId = apiUrl.removePrefix("vpm://").substringBefore("/")
        if (moduleId.isBlank()) return null
        val file = fileOf(moduleId)
        return if (file.isFile) runCatching { file.readText(Charsets.UTF_8) }.getOrNull() else null
    }

    fun activate(moduleId: String, json: String, name: String) {
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_CONFIG_BYTES) {
            "模块配置超过 512 KB 上限"
        }
        JSONObject(json) // 先校验是合法 JSON 对象，失败不切换
        val file = fileOf(moduleId)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "$moduleId.json.tmp")
        temp.writeText(json, Charsets.UTF_8)
        if (!temp.renameTo(file)) {
            file.writeText(json, Charsets.UTF_8)
            temp.delete()
        }
        val current = Hawk.get(HawkConfig.API_URL, "").orEmpty()
        if (current != urlOf(moduleId)) {
            Hawk.put(KEY_PREVIOUS_PREFIX + moduleId, current)
        }
        Hawk.put(KEY_NAME_PREFIX + moduleId, name)
        VpmConfigActivation.activate(urlOf(moduleId))
    }

    /** 仅当当前仍是该模块配置时恢复启用前的选择。 */
    fun restore(moduleId: String) {
        val current = Hawk.get(HawkConfig.API_URL, "").orEmpty()
        if (current != urlOf(moduleId)) return
        val previous = Hawk.get(KEY_PREVIOUS_PREFIX + moduleId, "").orEmpty()
        Hawk.delete(KEY_PREVIOUS_PREFIX + moduleId)
        if (previous.isBlank()) {
            Hawk.put(HawkConfig.API_URL, "")
            ApiConfig.get().clearNodeSites()
        } else {
            VpmConfigActivation.activate(previous)
        }
    }

    fun nameOf(moduleId: String): String = Hawk.get(KEY_NAME_PREFIX + moduleId, "").orEmpty()
}

/** 同步激活点播接口（模块在后台线程调用）；失败回滚到原接口。 */
internal object VpmConfigActivation {

    fun activate(target: String) {
        val previous = Hawk.get(HawkConfig.API_URL, "").orEmpty()
        Hawk.put(HawkConfig.API_URL, target)
        HistoryHelper.setApiHistory(target)
        if (!loadOnce()) {
            if (previous.isNotBlank() && previous != target) {
                Hawk.put(HawkConfig.API_URL, previous)
                loadOnce()
            }
            throw IllegalStateException("配置加载失败，已恢复原接口")
        }
        val spider = ApiConfig.get().spider.orEmpty()
        if (spider.isNotEmpty() && !loadJarOnce(spider)) {
            VpmRuntime.log("host", "站源 Jar 加载失败")
        }
        LiveConfigStore.syncFromApiConfig()
    }

    private fun loadOnce(): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        ApiConfig.get().loadConfig(false, object : ApiConfig.LoadConfigCallback {
            override fun success() {
                ok = true
                latch.countDown()
            }

            override fun error(msg: String) {
                latch.countDown()
            }

            override fun notice(msg: String) = Unit
        }, null)
        latch.await(60, TimeUnit.SECONDS)
        return ok
    }

    private fun loadJarOnce(spider: String): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        ApiConfig.get().loadJar(false, spider, object : ApiConfig.LoadConfigCallback {
            override fun success() {
                ok = true
                latch.countDown()
            }

            override fun error(msg: String) {
                latch.countDown()
            }

            override fun notice(msg: String) = Unit
        })
        latch.await(60, TimeUnit.SECONDS)
        return ok
    }
}

/**
 * ConfigHost（第二批 2a）：snapshot 与 12 个 execute 动作映射到现有
 * 接口列表（API_LINE_LIST）、直播配置（LiveConfigStore）、壁纸
 * （WallpaperStore）与本地配置目录。type：0 点播、1 直播、2 壁纸。
 */
internal class VpmConfig(private val moduleId: String) : ConfigHost {

    override fun snapshot(): JSONObject {
        val api = ApiConfig.get()
        val currentUrl = Hawk.get(HawkConfig.API_URL, "").orEmpty()
        val lines = readLines()
        val vodName = lines.firstOrNull { it.second == currentUrl }?.first
            ?: if (currentUrl.startsWith("vpm://")) {
                VpmConfigStore.nameOf(currentUrl.removePrefix("vpm://").substringBefore("/"))
            } else ""
        val sites = JSONArray()
        val homeKey = api.homeSourceBean.key
        for (source in api.sourceBeanList) {
            sites.put(
                JSONObject()
                    .put("key", source.key)
                    .put("name", source.name)
                    .put("type", source.type)
                    .put("hidden", source.hide == 1)
                    .put("searchable", source.isSearchable())
                    .put("filterable", source.filterable != 0)
                    .put("localTag", "")
                    .put("current", source.key == homeKey)
            )
        }
        val parses = JSONArray()
        for (parse in api.parseBeanList) {
            parses.put(
                JSONObject()
                    .put("name", parse.name)
                    .put("current", parse.name == api.defaultParse?.name)
            )
        }
        val vodLines = JSONArray()
        for ((name, url) in lines) {
            vodLines.put(
                JSONObject().put("name", name).put("url", url).put("current", url == currentUrl)
            )
        }
        val liveLines = JSONArray()
        for (entry in LiveConfigStore.configs.value) {
            liveLines.put(
                JSONObject()
                    .put("name", entry.name)
                    .put("url", entry.url)
                    .put("current", entry.id == LiveConfigStore.currentId.value)
            )
        }
        val wallpapers = JSONArray()
        val wallState = WallpaperStore.state.value
        for (item in wallState.history) {
            wallpapers.put(
                JSONObject()
                    .put("name", item.name ?: "")
                    .put("url", item.originalUrl ?: item.path)
                    .put("current", item.originalUrl != null && item.originalUrl == wallState.networkUrl)
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("device", "mobile")
            .put(
                "vod", JSONObject()
                    .put("name", vodName)
                    .put("url", currentUrl)
                    .put("history", historyArray(lines))
            )
            .put(
                "live", JSONObject()
                    .put("url", LiveConfigStore.current?.url.orEmpty())
                    .put("history", JSONArray().apply {
                        LiveConfigStore.configs.value.forEach {
                            put(JSONObject().put("name", it.name).put("url", it.url))
                        }
                    })
            )
            .put(
                "wall", JSONObject()
                    .put("url", wallState.networkUrl)
                    .put("history", JSONArray().apply {
                        wallState.history.forEach {
                            put(
                                JSONObject()
                                    .put("name", it.name ?: "")
                                    .put("url", it.originalUrl ?: it.path)
                            )
                        }
                    })
            )
            .put("sites", sites)
            .put("parses", parses)
            .put("vodLines", vodLines)
            .put("liveLines", liveLines)
            .put("wallpapers", wallpapers)
    }

    override fun execute(action: String, arguments: JSONObject): JSONObject {
        val args = arguments ?: JSONObject()
        when (action) {
            "saveConfig" -> saveConfig(args)
            "selectConfig" -> selectConfig(args)
            "deleteConfig" -> deleteConfig(args)
            "selectSite" -> selectSite(args)
            "selectVodLine" -> VpmConfigActivation.activate(args.getString("url"))
            "selectLiveLine" -> selectLiveLine(args)
            "selectParse" -> selectParse(args)
            "selectWallpaper" -> selectWallpaper(args)
            "refreshWallpaper" -> refreshWallpaper()
            "saveLocal" -> saveLocal(args)
            "selectLocal" -> selectLocal(args)
            "resetLocal" -> resetLocal(args)
            else -> throw IllegalArgumentException("未知配置动作：$action")
        }
        return snapshot()
    }

    override fun activateAsset(path: String, name: String) {
        val record = VpmRuntime.recordOf(moduleId)
            ?: throw IllegalStateException("模块未安装")
        require(path in record.manifest.files) { "配置资源不在签名清单中：$path" }
        val file = File(record.moduleDir(), path)
        require(file.isFile) { "配置资源不存在：$path" }
        require(file.length() <= VpmConfigStore.MAX_CONFIG_BYTES) { "模块配置超过 512 KB 上限" }
        VpmConfigStore.activate(moduleId, file.readText(Charsets.UTF_8), name)
    }

    override fun activateJson(config: JSONObject, name: String) {
        VpmConfigStore.activate(moduleId, config.toString(), name)
    }

    override fun restorePrevious() {
        VpmConfigStore.restore(moduleId)
    }

    // ---- 动作实现 ----

    private fun saveConfig(args: JSONObject) {
        val type = args.optInt("type", 0)
        val url = args.getString("url")
        val name = args.optString("name", url)
        val activate = args.optBoolean("activate", false)
        when (type) {
            0 -> {
                val original = args.optString("originalUrl", "")
                writeLines { list ->
                    list.removeAll {
                        HistoryHelper.getApiLineUrl(it) == url ||
                            (original.isNotEmpty() && HistoryHelper.getApiLineUrl(it) == original)
                    }
                    list.add(0, HistoryHelper.buildApiLine(name, url))
                }
                if (activate) VpmConfigActivation.activate(url)
            }
            1 -> {
                val entry = LiveConfigEntry(id = md5(url), name = name, url = url)
                LiveConfigStore.upsert(entry)
                if (activate) LiveConfigStore.setCurrent(entry.id)
            }
            2 -> if (activate) applyWallpaper(url, name)
            else -> throw IllegalArgumentException("未知配置类型：$type")
        }
    }

    private fun selectConfig(args: JSONObject) {
        when (val type = args.optInt("type", 0)) {
            0 -> VpmConfigActivation.activate(args.getString("url"))
            1 -> {
                val url = args.optString("url", "")
                val entry = LiveConfigStore.configs.value.firstOrNull { it.url == url }
                    ?: throw IllegalArgumentException("直播配置不存在")
                LiveConfigStore.setCurrent(entry.id)
            }
            2 -> applyWallpaper(args.getString("url"), args.optString("name", ""))
            else -> throw IllegalArgumentException("未知配置类型：$type")
        }
    }

    private fun deleteConfig(args: JSONObject) {
        when (val type = args.optInt("type", 0)) {
            0 -> {
                val url = args.getString("url")
                val wasActive = Hawk.get(HawkConfig.API_URL, "").orEmpty() == url
                writeLines { list -> list.removeAll { HistoryHelper.getApiLineUrl(it) == url } }
                if (wasActive) {
                    val next = readLines().firstOrNull()?.second
                    if (next.isNullOrBlank()) {
                        Hawk.put(HawkConfig.API_URL, "")
                        ApiConfig.get().clearNodeSites()
                    } else {
                        VpmConfigActivation.activate(next)
                    }
                }
            }
            1 -> {
                val url = args.getString("url")
                LiveConfigStore.configs.value.firstOrNull { it.url == url }
                    ?.let { LiveConfigStore.delete(it.id) }
            }
            2 -> {
                // 壁纸历史无单删接口：删当前壁纸等同关闭壁纸。
                val url = args.optString("url", "")
                if (url.isEmpty() || url == WallpaperStore.state.value.networkUrl) {
                    WallpaperStore.setEnabled(false)
                }
            }
            else -> throw IllegalArgumentException("未知配置类型：$type")
        }
    }

    private fun selectSite(args: JSONObject) {
        val key = args.getString("key")
        val source = ApiConfig.get().getSource(key)
            ?: throw IllegalArgumentException("站源不存在：$key")
        ApiConfig.get().setSourceBean(source)
    }

    private fun selectLiveLine(args: JSONObject) {
        val name = args.getString("name")
        val entry = LiveConfigStore.configs.value.firstOrNull { it.name == name }
            ?: throw IllegalArgumentException("直播线路不存在：$name")
        LiveConfigStore.setCurrent(entry.id)
    }

    private fun selectParse(args: JSONObject) {
        val name = args.getString("name")
        val parse = ApiConfig.get().parseBeanList.firstOrNull { it.name == name }
            ?: throw IllegalArgumentException("解析不存在：$name")
        ApiConfig.get().setDefaultParse(parse)
    }

    private fun selectWallpaper(args: JSONObject) {
        val url = args.optString("url", "")
        val name = args.optString("name", "")
        if (url.isNotBlank()) {
            applyWallpaper(url, name)
            return
        }
        val item = WallpaperStore.state.value.history.firstOrNull { it.name == name }
            ?: throw IllegalArgumentException("壁纸不存在：$name")
        WallpaperStore.switchToHistoryItem(item)
        WallpaperStore.setEnabled(true)
    }

    private fun refreshWallpaper() {
        val state = WallpaperStore.state.value
        if (state.networkUrl.isNotBlank()) {
            applyWallpaper(state.networkUrl, "")
        }
    }

    private fun applyWallpaper(url: String, name: String) {
        WallpaperStore.setType(WallpaperType.NETWORK)
        runBlocking {
            WallpaperStore.setNetworkUrl(
                VpmRuntime.appContext(),
                url,
                name.takeIf { it.isNotBlank() },
            )
        }
        WallpaperStore.setEnabled(true)
    }

    // 本地配置：filesDir/vpm-local-configs/<name>.json，接口行以 file:// 登记。
    private fun localDir(): File =
        File(VpmRuntime.appContext().filesDir, "vpm-local-configs").apply { mkdirs() }

    private fun localFile(name: String): File {
        require(name.matches(Regex("[A-Za-z0-9._-]{1,64}"))) { "本地配置名无效" }
        return File(localDir(), "$name.json")
    }

    private fun saveLocal(args: JSONObject) {
        val name = args.getString("name")
        val content = args.optJSONObject("config")?.toString()
            ?: args.optString("content", "")
        require(content.isNotBlank()) { "本地配置内容为空" }
        require(content.toByteArray(Charsets.UTF_8).size <= VpmConfigStore.MAX_CONFIG_BYTES) {
            "本地配置超过 512 KB 上限"
        }
        JSONObject(content)
        localFile(name).writeText(content, Charsets.UTF_8)
        val url = "file://" + localFile(name).absolutePath
        writeLines { list ->
            list.removeAll { HistoryHelper.getApiLineUrl(it) == url }
            list.add(0, HistoryHelper.buildApiLine(name, url))
        }
        if (args.optBoolean("activate", false)) VpmConfigActivation.activate(url)
    }

    private fun selectLocal(args: JSONObject) {
        val name = args.getString("name")
        val file = localFile(name)
        require(file.isFile) { "本地配置不存在：$name" }
        VpmConfigActivation.activate("file://" + file.absolutePath)
    }

    private fun resetLocal(args: JSONObject) {
        val name = args.optString("name", "")
        if (name.isBlank()) {
            val current = Hawk.get(HawkConfig.API_URL, "").orEmpty()
            localDir().listFiles()?.forEach { it.delete() }
            writeLines { list ->
                list.removeAll { HistoryHelper.getApiLineUrl(it).contains("vpm-local-configs") }
            }
            if (current.contains("vpm-local-configs")) {
                val next = readLines().firstOrNull()?.second
                if (next.isNullOrBlank()) Hawk.put(HawkConfig.API_URL, "")
                else VpmConfigActivation.activate(next)
            }
            return
        }
        val file = localFile(name)
        val url = "file://" + file.absolutePath
        file.delete()
        writeLines { list -> list.removeAll { HistoryHelper.getApiLineUrl(it) == url } }
        if (Hawk.get(HawkConfig.API_URL, "").orEmpty() == url) {
            val next = readLines().firstOrNull()?.second
            if (next.isNullOrBlank()) Hawk.put(HawkConfig.API_URL, "")
            else VpmConfigActivation.activate(next)
        }
    }

    private fun readLines(): List<Pair<String, String>> =
        Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
            .filter { it.isNotBlank() }
            .map { HistoryHelper.getApiLineName(it) to HistoryHelper.getApiLineUrl(it) }

    private fun writeLines(block: (MutableList<String>) -> Unit) {
        val list = Hawk.get(HawkConfig.API_LINE_LIST, ArrayList<String>())
            .filter { it.isNotBlank() }
            .toMutableList()
        block(list)
        Hawk.put(HawkConfig.API_LINE_LIST, ArrayList(list))
    }

    private fun historyArray(lines: List<Pair<String, String>>): JSONArray {
        val array = JSONArray()
        for ((name, url) in lines) {
            array.put(JSONObject().put("name", name).put("url", url))
        }
        return array
    }

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/**
 * SettingsHost（第二批 2a）：白名单设置注册表映射现有 Hawk/主题，
 * 不提供宿主授权数据、TMDB 密钥与翻译令牌。未知键 update 时逐项报错不落盘。
 */
internal class VpmSettings : SettingsHost {

    private data class Setting(
        val key: String,
        val name: String,
        val description: String,
        val type: String,
        val read: () -> Any?,
        val write: (Any?) -> Boolean,
    )

    private val registry: List<Setting> = listOf(
        Setting(
            "setting.QuickSearch", "快速搜索", "搜索时优先快速模式", "boolean",
            { Hawk.get(HawkConfig.FAST_SEARCH_MODE, false) },
            { value -> boolOf(value)?.let { Hawk.put(HawkConfig.FAST_SEARCH_MODE, it); true } ?: false },
        ),
        Setting(
            "setting.HomeRecommend", "首页推荐来源", "0 豆瓣热播 1 数据源推荐 2 历史", "int",
            { Hawk.get(HawkConfig.HOME_REC, HawkConfig.DEFAULT_HOME_REC) },
            { value ->
                intOf(value)?.takeIf { it in 0..2 }
                    ?.let { Hawk.put(HawkConfig.HOME_REC, it); true } ?: false
            },
        ),
        Setting(
            "setting.PlayerType", "默认播放器", "1 IJK 2 Exo 10 外部", "int",
            { Hawk.get(HawkConfig.PLAY_TYPE, 2) },
            { value ->
                intOf(value)?.takeIf { it in setOf(1, 2, 10) }
                    ?.let { Hawk.put(HawkConfig.PLAY_TYPE, it); true } ?: false
            },
        ),
        Setting(
            "setting.SearchView", "搜索展示", "0 列表 1 缩略图", "int",
            { Hawk.get(HawkConfig.SEARCH_VIEW, 0) },
            { value ->
                intOf(value)?.takeIf { it in 0..1 }
                    ?.let { Hawk.put(HawkConfig.SEARCH_VIEW, it); true } ?: false
            },
        ),
        Setting(
            "setting.Danmaku", "弹幕开关", "播放时是否开启弹幕", "boolean",
            { Hawk.get(HawkConfig.DANMU_OPEN, true) },
            { value -> boolOf(value)?.let { Hawk.put(HawkConfig.DANMU_OPEN, it); true } ?: false },
        ),
        Setting(
            "setting.HistoryMerge", "历史合并", "同名历史记录合并", "boolean",
            { Hawk.get(HawkConfig.HISTORY_MERGE, false) },
            { value -> boolOf(value)?.let { Hawk.put(HawkConfig.HISTORY_MERGE, it); true } ?: false },
        ),
        Setting(
            "setting.AutoSwitchLine", "自动换线", "直播播放失败自动切换线路", "boolean",
            { Hawk.get(HawkConfig.AUTO_SWITCH_LINE, false) },
            { value -> boolOf(value)?.let { Hawk.put(HawkConfig.AUTO_SWITCH_LINE, it); true } ?: false },
        ),
    )

    override fun list(): JSONArray {
        val array = JSONArray()
        for (setting in registry) {
            array.put(
                JSONObject()
                    .put("key", setting.key)
                    .put("name", setting.name)
                    .put("description", setting.description)
                    .put("type", setting.type)
                    .put("value", setting.read() ?: JSONObject.NULL)
            )
        }
        return array
    }

    override fun update(values: JSONObject): JSONObject {
        val applied = JSONArray()
        val rejected = JSONArray()
        val keys = values.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val setting = registry.firstOrNull { it.key == key }
            if (setting != null && setting.write(values.opt(key))) {
                applied.put(key)
            } else {
                rejected.put(key)
            }
        }
        return JSONObject()
            .put("ok", rejected.length() == 0)
            .put("applied", applied)
            .put("rejected", rejected)
    }

    override fun theme(): JSONObject = JSONObject(ThemeCodec.encode(ThemeState.config.value))

    override fun applyTheme(theme: JSONObject) {
        val ok = ThemeState.importCode(VpmRuntime.appContext(), theme.toString())
        require(ok) { "主题格式无效" }
    }

    override fun resetTheme() {
        ThemeState.reset()
    }

    private fun boolOf(value: Any?): Boolean? = when (value) {
        is Boolean -> value
        is Number -> value.toInt() != 0
        is String -> value.toBooleanStrictOrNull()
        else -> null
    }

    private fun intOf(value: Any?): Int? = when (value) {
        is Number -> value.toInt()
        is String -> value.toIntOrNull()
        else -> null
    }
}
