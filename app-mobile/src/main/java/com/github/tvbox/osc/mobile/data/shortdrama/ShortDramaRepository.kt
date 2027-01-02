package com.github.tvbox.osc.mobile.data.shortdrama

import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.mobile.data.playHeaders
import com.github.tvbox.osc.mobile.data.push.MobilePlayResolver
import com.github.tvbox.osc.mobile.data.network.awaitTextResponse
import com.github.tvbox.osc.mobile.node.NodeJsApiStore
import com.github.tvbox.osc.mobile.node.NodeJsSpiderService
import com.github.tvbox.osc.util.DefaultConfig
import com.github.tvbox.osc.server.ControlManager
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** 短剧独立源上下文；不会切换首页选中的源，也不会丢弃源扩展字段。 */
object ShortDramaRepository {
    private val gson = Gson()
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS).build()
    private data class PlayKey(val interfaceUrl: String, val sourceKey: String, val sourceIdentity: String, val runtime: String, val flag: String, val id: String)
    private const val PLAY_CACHE_TTL_MS = 120_000L
    private const val HOME_CACHE_TTL_MS = 120_000L
    private val serializedMethods = setOf("home", "homeVod", "category", "search")
    private val playRequests = SharedRequestCache<PlayKey, DramaPlay>(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        capacity = 32,
        ttlMs = PLAY_CACHE_TTL_MS,
        idleGraceMs = 200,
        valueTtlMs = ::playCacheTtl,
    )
    private val _revision = MutableStateFlow(0)
    val revision = _revision.asStateFlow()
    private val _sourceRevision = MutableStateFlow(0)
    val sourceRevision = _sourceRevision.asStateFlow()
    private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // 冷启动进短剧时剧场和推荐流会同时向同一个本地 py 源要 home：两个 homeContent
    // 并发打在同一个蜘蛛实例上（Python 桥全局状态、初始化还未完成）会互相踩，
    // 推荐流先超时报未能加载、要重启才好。home 结果短时缓存共用一份，
    // 同源的 home/category/search 调用串行排队，详情/播放不排队不拖慢起播。
    private val homeMutexes = ConcurrentHashMap<String, Mutex>()
    private val sourceCallMutexes = ConcurrentHashMap<String, Mutex>()
    private data class HomeCache(val identity: String, val at: Long, val home: DramaHome)
    private val homeCache = ConcurrentHashMap<String, HomeCache>()
    private fun mutexFor(map: ConcurrentHashMap<String, Mutex>, key: String): Mutex {
        val created = Mutex()
        return map.putIfAbsent(key, created) ?: created
    }
    private fun scope() = Hawk.get(HawkConfig.API_URL, "").trim().ifEmpty { "__default__" }
    private fun scoped(key: String) = "short_drama_${key}_${NodeJsApiStore.md5(scope())}"

    /** 本地注入源名字带 [本地] 前缀，归类/去重/手动匹配都按去掉前缀的名字认，
     *  否则在本地接口手动归类过的源注入到别的接口后名字对不上、像没归类。 */
    private fun normalizedName(name: String): String =
        name.trim().removePrefix("[本地]").trim()

    private val sourceVersionPattern = Regex("(?i)(?:^|[^a-z0-9])v(\\d{1,6})(?:$|[^0-9])")
    private fun sourceVersion(source: SourceBean): Int =
        listOf(source.name, source.api).firstNotNullOfOrNull {
            sourceVersionPattern.find(it)?.groupValues?.get(1)?.toIntOrNull()
        } ?: 0

    /**
     * 同一短剧源换文件名升级时（红果短剧 / 红果短剧源 v302）按同一家族认，
     * 不再靠文件名完全一致对暗号。只对带短剧正信号的源归族，普通源不合并。
     */
    private fun sourceFamily(source: SourceBean): String? {
        val name = normalizedName(source.name).lowercase()
        val api = source.api.lowercase()
        val dramaSignal = name.contains("短剧") || name.contains("shortdrama") ||
            name.contains("short_drama") || api.contains("shortdrama") ||
            api.contains("short_drama") || api.contains("短剧")
        if (!dramaSignal) return null
        if ((name.contains("红果") || api.contains("hongguo")) &&
            (name.contains("短剧") || api.contains("short_drama") || api.contains("shortdrama"))
        ) return "红果短剧"
        var family = name.replace(Regex("(?i)v\\d+"), "")
            .replace("[短]", "")
            .replace(Regex("[\\s_\\-·.()（）【】\\[\\]]+"), "")
            .trim()
        if (family.endsWith("源")) family = family.dropLast(1)
        return family.ifBlank { null }
    }

    /** 同家族只保留版本最高的一份；无版本号时保留先出现的一份（当前接口优先于旧快照）。 */
    private fun dedupeDramaSources(list: List<SourceBean>): List<SourceBean> {
        val bySlot = LinkedHashMap<String, SourceBean>()
        for (source in list) {
            val family = sourceFamily(source)
            val slot = if (family == null) "key:${source.key}" else "family:$family"
            val existing = bySlot[slot]
            if (existing == null || sourceVersion(source) > sourceVersion(existing)) {
                bySlot[slot] = source
            }
        }
        return bySlot.values.toList()
    }

    private fun currentSources(): List<SourceBean> {
        val current = ApiConfig.get().sourceBeanList.filter { it.hide != 1 }
        // 注入源必须参与短剧归类：同 key 当前接口自带版优先时表里是接口版、可能没带
        // category/genre，注入快照里有；接口还没解析/注入没进表时快照也要能认。
        val injected = runCatching { ApiConfig.get().injectedSources }.getOrDefault(emptyList())
            .filter { it.hide != 1 }
        if (injected.isEmpty()) return current
        val injectedByKey = injected.associateBy { it.key }
        val merged = current.map { source ->
            val snap = injectedByKey[source.key]
            if (snap != null && source.category.isBlank() && source.genre.isBlank() &&
                (snap.category.isNotBlank() || snap.genre.isNotBlank())
            ) {
                copySource(source) { it }.apply {
                    setCategory(snap.category); setGenre(snap.genre)
                }
            } else source
        }
        val keys = merged.map { it.key }.toSet()
        return merged + injected.filter { it.key !in keys }
    }

    // 短剧源不能只认当前接口：切到自定义站源等不含短剧源的接口后，当前接口站源表里没有
    // 之前添加好的短剧源，sources() 就为空、首页「短剧」变灰像被清掉。把识别到的短剧源
    // 完整定义（key/name/api/ext/jar/type 等）全局快照持久化，当前接口没有时用快照认回，
    // 播放调用也按快照解析（py/js/jar/http 源不依赖当前接口即可起播）。
    private const val SNAPSHOT_KEY = "short_drama_sources_global_v2"
    // 本地脚本源在自定义接口里加载时，api 已被 clanContentFix 换成本机文件服务器的
    // http://127.0.0.1:端口/file/... 临时地址。快照若原样存这个地址，切接口清 Spider
    // 缓存后（或重启直进别的接口、本机服务器还没启动/端口变了）按旧地址重载 .py/.js
    // 就失败：列表靠快照还在，详情/播放却起不来。快照统一存 clan://localhost/相对路径，
    // 真正调用时再换成当前本机服务器地址（getAddress 会把服务器拉起来、端口以当前为准）。
    private val localFileUrl = Regex("""^https?://(?:127\.0\.0\.1|localhost|\d{1,3}(?:\.\d{1,3}){3})(?::\d+)?/file/(.+)$""")
    private fun snapshotLocalPath(value: String): String {
        val v = value.trim()
        if (v.isEmpty()) return v
        localFileUrl.matchEntire(v)?.let { return "clan://localhost/" + it.groupValues[1] }
        if (v.startsWith("file:///storage/emulated/0/")) return "clan://localhost/" + v.removePrefix("file:///storage/emulated/0/")
        if (v.startsWith("file://")) return "clan://localhost/" + v.removePrefix("file://").trimStart('/')
        // 裸文件名/相对路径的本地脚本（hongguo_short_drama.py、./x.js）：按自定义站源目录认
        val bare = v.removePrefix("./")
        if (!bare.contains("://") && (bare.endsWith(".py") || bare.endsWith(".js")) && !bare.startsWith("/")) {
            return if (bare.contains("peekpro_sources/")) "clan://localhost/" + bare.substringAfter("peekpro_sources/").let { "Yingshiche/peekpro_sources/$it" }
            else "clan://localhost/Yingshiche/peekpro_sources/" + bare.substringAfterLast('/')
        }
        return v
    }
    private fun runtimeLocalPath(value: String): String {
        val v = snapshotLocalPath(value)
        if (!v.startsWith("clan://localhost/")) return v
        val address = runCatching { ControlManager.get().getAddress(true) }.getOrDefault("")
        return if (address.isBlank()) v else address + "file/" + v.removePrefix("clan://localhost/")
    }
    private fun copySource(source: SourceBean, transform: (String) -> String): SourceBean {
        val copy = SourceBean()
        copy.setKey(source.key); copy.setName(source.name); copy.setApi(transform(source.api))
        copy.setType(source.type); copy.setSearchable(if (source.isSearchable) 1 else 0)
        copy.setQuickSearch(if (source.isQuickSearch) 1 else 0); copy.setPush(if (source.isPush) 1 else 0); copy.setIndexs(source.indexs)
        copy.setChangeable(if (source.isChangeable) 1 else 0); copy.setFilterable(source.filterable)
        copy.setPlayerUrl(source.playerUrl); copy.setExt(transform(source.ext)); copy.setJar(transform(source.jar))
        copy.setCategories(source.categories?.let { ArrayList(it) }); copy.setPlayerType(source.playerType)
        copy.setTimeout(source.timeout); copy.setClickSelector(source.clickSelector); copy.setStyle(source.style)
        copy.setCategory(source.category); copy.setGenre(source.genre); copy.setHide(source.hide); copy.setHeader(source.header)
        return copy
    }
    private fun persistedSources(): List<SourceBean> = runCatching {
        gson.fromJson(Hawk.get(SNAPSHOT_KEY, "[]"), Array<SourceBean>::class.java)
            ?.filter { it.key.isNotBlank() && it.api.isNotBlank() && it.hide != 1 }
            // 旧快照里存的本机临时地址读时就规范化，之后保存自动写回 clan 相对路径
            ?.map { copySource(it, ::snapshotLocalPath) }.orEmpty()
    }.getOrDefault(emptyList())
    private fun savePersistedSources(list: List<SourceBean>) {
        val deduped = dedupeDramaSources(list.distinctBy { it.key })
        Hawk.put(SNAPSHOT_KEY, gson.toJson(deduped.map { copySource(it, ::snapshotLocalPath) }))
    }
    private fun rememberSources(list: List<SourceBean>) {
        if (list.isEmpty()) return
        val merged = persistedSources().associateBy { it.key }.toMutableMap()
        list.forEach { merged[it.key] = copySource(it, ::snapshotLocalPath) }
        savePersistedSources(merged.values.toList())
    }
    fun resolveSource(sourceKey: String): SourceBean? =
        ApiConfig.get().getSource(sourceKey)
            ?: persistedSources().firstOrNull { it.key == sourceKey }?.let { copySource(it, ::runtimeLocalPath) }

    /** 当前接口站源 + 跨接口保留的短剧源快照（归类页也能看到并可取消手动归类）。 */
    fun allSources(): List<SourceBean> {
        val current = currentSources()
        val keys = current.map { it.key }.toSet()
        val names = current.map { normalizedName(it.name) }.toSet()
        return dedupeDramaSources(
            current + persistedSources().filter { it.key !in keys && normalizedName(it.name) !in names }
        )
    }
    private val dramaTags = setOf("短剧", "shortdrama", "short_drama")
    // 自动归类在设置里无法取消，避免把短视频、短篇小说等误判成短剧。
    private val dramaName = Regex("""短[剧劇]|漫短|(?<![\p{L}\p{N}])短(?![\p{L}\p{N}])""")
    fun isAutomatic(source: SourceBean): Boolean =
        source.category.trim().lowercase() in dramaTags || source.genre.trim().lowercase() in dramaTags ||
            source.name.contains("[短]") || dramaName.containsMatchIn(source.name) ||
            // 旧注入快照 category 被写成本地注入、本地 sources.json 以前也不写 category，
            // 靠站源名/脚本文件名里的短剧标记兜底认回（非短剧源不会带这种标记）
            normalizedName(source.name).contains("短剧") ||
            source.api.lowercase().let {
                it.contains("shortdrama") || it.contains("short_drama") || it.contains("短剧")
            }
    // 手动短剧分类不能只按接口地址分桶：更新/刷新接口后 API_URL 变化（影视车接口重生成、切自定义站源），
    // 旧分桶读不到就像被清掉要重新添加。改全局持久化，并合并旧分桶数据迁移；同时存站源名，
    // 接口刷新导致 key 变化时仍能认回。
    // 特殊源归类经此读短剧手动归类，故公开；存储为全局+旧分桶迁移
    fun manualKeys(): MutableSet<String> {
        val global = Hawk.get("short_drama_assignments_global", arrayListOf<String>())
        val scopedKeys = Hawk.get(scoped("assignments"), arrayListOf<String>())
        val merged = (global + scopedKeys).toMutableSet()
        // 旧分桶只读合并、不写回全局的话，切接口后新分桶读不到又像丢了：发现旧分桶有
        // 全局没有的，立即迁移写回全局（只在缺失时写，避免每次读都写 Hawk）。
        if (scopedKeys.any { it !in global }) {
            Hawk.put("short_drama_assignments_global", ArrayList(merged.sorted()))
        }
        return merged
    }
    private fun saveManualKeys(keys: Set<String>) {
        Hawk.put("short_drama_assignments_global", ArrayList(keys.sorted()))
        Hawk.put(scoped("assignments"), ArrayList(keys.sorted()))
    }
    fun isManual(source: SourceBean): Boolean =
        manualKeys().let {
            it.contains(source.key) || it.contains("name:${source.name.trim()}") ||
                it.contains("name:${normalizedName(source.name)}")
        }
    fun isShortDramaSource(source: SourceBean): Boolean = isAutomatic(source) || isManual(source)
    fun sources(): List<SourceBean> {
        val current = dedupeDramaSources(currentSources().filter(::isShortDramaSource))
        // 当前接口识别到的短剧源立即快照，之后切接口/刷新接口/同版本覆盖都不丢
        rememberSources(current)
        val keys = current.map { it.key }.toSet()
        val names = current.map { normalizedName(it.name) }.toSet()
        val retained = persistedSources().filter {
            it.key !in keys && normalizedName(it.name) !in names && isShortDramaSource(it)
        }
        return dedupeDramaSources(current + retained)
    }
    fun selectedSource(): SourceBean? {
        val global = Hawk.get("short_drama_selected_global", "")
        val selected = global.ifEmpty { Hawk.get(scoped("selected"), "") }
        if (global.isEmpty() && selected.isNotEmpty()) Hawk.put("short_drama_selected_global", selected)
        val previous = persistedSources().firstOrNull { it.key == selected }
        val available = sources()
        available.firstOrNull { it.key == selected }?.let { return it }
        // 旧版源被同家族新版顶掉时，选中状态跟着迁到新版，推荐不再继续走旧源。
        val migrated = previous?.let { old ->
            val family = sourceFamily(old)
            if (family == null) null else available.firstOrNull { sourceFamily(it) == family }
        }
        if (migrated != null) {
            Hawk.put("short_drama_selected_global", migrated.key)
            Hawk.put(scoped("selected"), migrated.key)
            return migrated
        }
        // 没有选中记录/选中源已不在时，默认优先名字带短剧的源（如红果短剧），
        // 不让声明为听书/小说/漫画的源靠列表顺序当上短剧默认源。
        val readingTags = setOf("听书", "聽書", "有声书", "有聲書", "audio", "audiobook", "小说", "小說", "novel", "漫画", "漫畫", "comic", "manga")
        return available.firstOrNull {
            normalizedName(it.name).contains("短剧") || normalizedName(it.name).contains("短劇")
        } ?: available.firstOrNull {
            it.category.trim().lowercase() !in readingTags && it.genre.trim().lowercase() !in readingTags
        } ?: available.firstOrNull()
    }
    fun selectSource(key: String) {
        if (sources().none { it.key == key }) return
        Hawk.put("short_drama_selected_global", key)
        Hawk.put(scoped("selected"), key)
        _sourceRevision.update { it + 1 }
    }
    fun setManual(source: SourceBean, enabled: Boolean) {
        if (isAutomatic(source)) return
        val keys = manualKeys()
        if (enabled) {
            keys.add(source.key); keys.add("name:${source.name.trim()}")
            keys.add("name:${normalizedName(source.name)}")
        } else {
            keys.remove(source.key); keys.remove("name:${source.name.trim()}")
            keys.remove("name:${normalizedName(source.name)}")
        }
        saveManualKeys(keys)
        // 手动加入即快照完整定义跨接口保留；取消则同步删快照，避免切接口后又复活
        if (enabled) rememberSources(listOf(source))
        else savePersistedSources(persistedSources().filter {
            it.key != source.key && normalizedName(it.name) != normalizedName(source.name)
        })
        _sourceRevision.update { it + 1 }
        _revision.update { it + 1 }
    }
    fun clearManual() {
        Hawk.delete("short_drama_assignments_global")
        Hawk.delete(scoped("assignments"))
        // 只清手动快照，自动归类（category/genre/[短]）的快照保留
        savePersistedSources(persistedSources().filter(::isAutomatic))
        _sourceRevision.update { it + 1 }
        _revision.update { it + 1 }
    }

    suspend fun home(sourceKey: String): DramaHome {
        val source = resolveSource(sourceKey)
        val identity = listOf(scope(), source?.api.orEmpty(), source?.ext.orEmpty(),
            source?.jar.orEmpty(), source?.type?.toString().orEmpty()).joinToString("|")
        homeCache[sourceKey]?.takeIf {
            it.identity == identity && System.currentTimeMillis() - it.at < HOME_CACHE_TTL_MS
        }?.let { return it.home }
        return mutexFor(homeMutexes, sourceKey).withLock {
            homeCache[sourceKey]?.takeIf {
                it.identity == identity && System.currentTimeMillis() - it.at < HOME_CACHE_TTL_MS
            }?.let { return@withLock it.home }
            val result = fetchHome(sourceKey)
            // 空 home 不缓存：源还没就绪时下一次重试要能重新去取
            if (result.categories.isNotEmpty() || result.items.isNotEmpty()) {
                homeCache[sourceKey] = HomeCache(identity, System.currentTimeMillis(), result)
            }
            result
        }
    }

    private suspend fun fetchHome(sourceKey: String): DramaHome {
        val json = call(sourceKey, "home", mapOf("filter" to true))
        var items = items(json.optJSONArray("list"), sourceKey)
        if (items.isEmpty()) items = optional { items(call(sourceKey, "homeVod").optJSONArray("list"), sourceKey) }.orEmpty()
        val classes = json.optJSONArray("class").objects().map {
            DramaCategory(it.text("type_id"), it.text("type_name"), parseStyle(it.opt("style")))
        }.toMutableList()
        if (items.isNotEmpty() && classes.none { it.id == "recommend" }) classes.add(0, DramaCategory("recommend", "推荐"))
        val declared = resolveSource(sourceKey)?.categories.orEmpty()
        val filteredClasses = if (declared.isEmpty()) classes else classes.filter { it.id == "recommend" || it.name in declared || it.id in declared }
        val filterJson = json.optJSONObject("filters")
        val filters = filterJson?.keys()?.asSequence()?.associateWith { id ->
            filterJson.optJSONArray(id).objects().map { group ->
                val options = group.optJSONArray("value").objects().map { DramaFilterOption(it.text("n"), it.text("v")) }
                val init = group.text("init")
                DramaFilter(group.text("key"), group.text("name"), options,
                    options.firstOrNull { it.value == init || it.name == init }?.value.orEmpty())
            }
        }.orEmpty()
        return DramaHome(filteredClasses, filters, items)
    }

    suspend fun category(sourceKey: String, id: String, page: Int, filters: Map<String, String> = emptyMap()): DramaPage =
        page(call(sourceKey, "category", mapOf("id" to id, "tid" to id, "page" to page, "pg" to page,
            "filter" to true, "filters" to filters, "extend" to filters)), sourceKey, page)

    suspend fun search(sourceKey: String, keyword: String, page: Int = 1): DramaPage =
        page(call(sourceKey, "search", mapOf("wd" to keyword, "page" to page, "pg" to page, "quick" to false)), sourceKey, page)

    suspend fun detail(item: DramaItem): DramaDetail {
        val json = call(item.sourceKey, "detail", mapOf("id" to item.id, "ids" to listOf(item.id)))
        val data = json.optJSONArray("list")?.optJSONObject(0)
            ?: throw IllegalStateException(json.text("msg").ifEmpty { "详情加载失败" })
        return parseDetail(data, item)
    }

    internal fun parseDetail(data: JSONObject, fallback: DramaItem): DramaDetail {
        val incoming = item(data, fallback.sourceKey)
        val item = incoming.copy(id = incoming.id.ifEmpty { fallback.id }, name = incoming.name.ifEmpty { fallback.name },
            pic = incoming.pic.ifEmpty { fallback.pic }, remarks = incoming.remarks.ifEmpty { fallback.remarks },
            content = incoming.content.ifEmpty { fallback.content }, year = incoming.year.ifEmpty { fallback.year },
            style = incoming.style ?: fallback.style)
        val structured = data.optJSONArray("vod_play_sources").objects().mapIndexed { index, source ->
            val name = source.text("name").trim().ifBlank { source.text("show").trim() }
                .ifBlank { source.text("flag").trim() }.ifBlank { "线路${index + 1}" }
            DramaPlaySource(name, parseEpisodes(source), source.text("flag").trim().ifBlank { name })
        }.filter { it.episodes.isNotEmpty() }
        val baseSources = if (structured.isNotEmpty()) structured else {
            val flags = data.text("vod_play_from").split("$$$")
            data.text("vod_play_url").split("$$$").mapIndexed { index, raw ->
                DramaPlaySource(flags.getOrNull(index).orEmpty().trim().ifBlank { "线路${index + 1}" },
                    raw.split('#').filter { it.isNotBlank() }.mapIndexed { episode, untrimmed ->
                        val entry = untrimmed.trim()
                        val separator = entry.indexOf('$')
                        if (separator >= 0) DramaEpisode(entry.substring(0, separator).trim().ifBlank { "第${episode + 1}集" }, entry.substring(separator + 1).trim())
                        else DramaEpisode("第${episode + 1}集", entry)
                    }.filter { it.url.isNotBlank() })
            }.filter { it.episodes.isNotEmpty() }
        }
        // vodFlags separates the displayed line name from the backend play flag.
        val rawFlags = data.optJSONArray("vodFlags") ?: data.optJSONArray("vod_flags")
            ?: optionalArray(data.text("vodFlags")) ?: optionalArray(data.text("vod_flags"))
        val flagSources = rawFlags.objects().mapIndexed { index, source ->
            val fallbackName = baseSources.getOrNull(index)?.name.orEmpty()
            val name = source.text("show").trim().ifBlank { source.text("flag").trim() }
                .ifBlank { fallbackName }.ifBlank { "线路${index + 1}" }
            val flag = source.text("flag").trim().ifBlank { fallbackName }.ifBlank { name }
            DramaPlaySource(name, parseEpisodes(source), flag)
        }.filter { it.episodes.isNotEmpty() }
        val sources = flagSources.ifEmpty { baseSources }
        val info = data.optJSONObject("vod_detail") ?: data.optJSONObject("vodDetail")
            ?: optionalJson(data.text("vod_detail")) ?: optionalJson(data.text("vodDetail"))
        return DramaDetail(item, sources, info?.takeIf(::hasInfoContent))
    }

    private fun parseEpisodes(source: JSONObject) = source.optJSONArray("episodes").objects().mapIndexed { index, episode ->
        DramaEpisode(episode.text("name").trim().ifBlank { "第${index + 1}集" }, episode.text("url").trim())
    }.filter { it.url.isNotBlank() }

    suspend fun play(sourceKey: String, flag: String, id: String): DramaPlay {
        val requestScope = scope()
        val source = resolveSource(sourceKey) ?: error("该短剧源已不存在")
        val key = PlayKey(requestScope, sourceKey, sourceIdentity(source),
            if (ApiConfig.isNodeJsSource(source)) NodeJsSpiderService.serverBaseUrl else "", flag, id)
        val result = playRequests.get(key) {
            check(scope() == requestScope) { "接口已切换" }
            val json = if (source.type == 0 || source.type == 1) JSONObject().put("url", id).put("playUrl", source.playerUrl).put("flag", flag)
                else call(sourceKey, "play", mapOf("id" to id, "flag" to flag), expectedScope = requestScope)
            check(scope() == requestScope && resolveSource(sourceKey)?.let(::sourceIdentity) == key.sourceIdentity) { "短剧源已更新，请重试" }
            val play = parsePlay(json, source)
            val resolved = MobilePlayResolver.resolve(json, sourceKey, flag, play.url, play.headers)
            play.copy(url = normalizeUrl(resolved.url, source), headers = resolved.headers,
                qualities = if (resolved.parsed) emptyList() else play.qualities.map {
                    it.copy(url = normalizeUrl(json.optString("playUrl") + it.url, source))
                })
        }
        currentCoroutineContext().ensureActive()
        check(scope() == requestScope) { "接口已切换" }
        check(resolveSource(sourceKey)?.let(::sourceIdentity) == key.sourceIdentity) { "短剧源已更新，请重试" }
        return result
    }

    /** 后台把后续剧集的播放地址先要下来，切集时不用再等接口。 */
    fun prefetchPlay(sourceKey: String, flag: String, ids: List<String>) {
        val requestScope = scope()
        val source = resolveSource(sourceKey) ?: return
        val identity = sourceIdentity(source)
        ids.distinct().forEach { id ->
            prefetchScope.launch {
                val key = PlayKey(requestScope, sourceKey, identity,
                    if (ApiConfig.isNodeJsSource(source)) NodeJsSpiderService.serverBaseUrl else "", flag, id)
                if (playRequests.cached(key)) return@launch
                runCatching { play(sourceKey, flag, id) }
            }
        }
    }

    /** Call before retrying a failed/expired media URL; existing consumers retain their request. */
    fun invalidatePlay(sourceKey: String, flag: String, id: String) {
        val currentScope = scope()
        playRequests.invalidateWhere { it.interfaceUrl == currentScope && it.sourceKey == sourceKey && it.flag == flag && it.id == id }
    }

    /** Refresh the current interface, or one source. Detached old requests cannot refill the cache. */
    fun invalidatePlayCache(sourceKey: String? = null) {
        val currentScope = scope()
        playRequests.invalidateWhere { it.interfaceUrl == currentScope && (sourceKey == null || it.sourceKey == sourceKey) }
    }

    private fun sourceIdentity(source: SourceBean): String = NodeJsApiStore.md5(listOf(
        source.type.toString(), source.api, source.ext, source.header, source.jar,
    ).joinToString("\u0001"))

    private fun playCacheTtl(play: DramaPlay): Long = playUrlCacheTtlMs(
        listOf(play.url) + play.qualities.map { it.url }, System.currentTimeMillis(), PLAY_CACHE_TTL_MS,
    )

    internal fun parsePlay(json: JSONObject, source: SourceBean): DramaPlay {
        val rawUrl = json.opt("url")
        val qualities = (json.optJSONArray("qualities") ?: json.optJSONArray("quality")).objects().mapNotNull {
            val name = it.text("name").trim().ifBlank { it.text("quality").trim() }
            val url = normalizeUrl(it.text("url").trim(), source)
            if (name.isBlank() || url.isBlank()) null else DramaQuality(name, url, playHeaders(it))
        }.toMutableList()
        // TVBox 多清晰度 url 数组：标签、地址交错。
        if (rawUrl is JSONArray) {
            for (i in 0 until rawUrl.length() - 1 step 2) {
                val name = if (rawUrl.isNull(i)) "" else rawUrl.optString(i).trim()
                val url = if (rawUrl.isNull(i + 1)) "" else normalizeUrl(rawUrl.optString(i + 1).trim(), source)
                if (name.isNotBlank() && url.isNotBlank()) qualities += DramaQuality(name, url)
            }
        }
        var url = (rawUrl as? String)?.trim().orEmpty().ifBlank { qualities.firstOrNull()?.url.orEmpty() }
        if (url.isBlank()) throw IllegalStateException(json.text("msg").ifBlank { "未取得播放地址" })
        url = normalizeUrl(url, source)
        val header = sourceHeaders(source) + playHeaders(json)
        val quality = (json.opt("quality") as? String).orEmpty()
        return DramaPlay(url, header, normalizeUrl(json.text("danmaku").ifBlank { json.text("danmu") }, source), qualities, quality)
    }

    suspend fun info(sourceKey: String, id: String): JSONObject? = optional {
        call(sourceKey, "dramaInfo", mapOf("id" to id, "series_id" to id)).takeIf(::hasInfoContent)
    }
    suspend fun reviews(sourceKey: String, id: String, cursor: String = "", count: Int = 10): JSONObject =
        call(sourceKey, "dramaReview", mapOf("id" to id, "series_id" to id, "cursor" to cursor, "count" to count))
            .takeIf(::hasReviewList) ?: throw IllegalStateException("该源未实现剧评接口")
    private val actorCache = ConcurrentHashMap<String, JSONObject>()
    suspend fun actor(sourceKey: String, celebrity: JSONObject): JSONObject? {
        val key = "${scope()}|$sourceKey|${celebrity.text("id")}|${celebrity.text("user_id")}"
        actorCache[key]?.let { return it }
        return optional { call(sourceKey, "dramaActor", mapOf("actor_id" to celebrity.text("id"), "celebrity_id" to celebrity.text("id"),
            "user_id" to celebrity.text("user_id"), "name" to celebrity.text("name"), "avatar" to celebrity.text("avatar"), "intro" to celebrity.text("intro"))) }
            ?.takeIf { it.text("name").isNotBlank() || it.optJSONArray("works").objects().isNotEmpty() }
            ?.also { if (actorCache.size > 64) actorCache.clear(); actorCache[key] = it }
    }

    private fun hasInfoContent(info: JSONObject) = info.text("title").isNotBlank() ||
        info.text("intro").isNotBlank() || info.optJSONArray("celebrities").objects().isNotEmpty()

    /** 只认带正文或作者的条目，免得没实现 dramaReview 的接口回一份影片列表当剧评。 */
    private fun hasReviewList(json: JSONObject): Boolean {
        if (!json.has("list")) return false
        val items = json.optJSONArray("list").objects()
        if (items.isEmpty()) return json.has("cursor") || json.has("has_more") || json.has("total")
        return items.any { it.text("text").isNotBlank() || it.text("author").isNotBlank() }
    }

    private data class CommentCache(val at: Long, val data: JSONObject)
    private val commentsCache = ConcurrentHashMap<String, CommentCache>()
    private val unsupportedUntil = ConcurrentHashMap<String, Long>()
    private val supportedComments = ConcurrentHashMap.newKeySet<String>()
    private val commentLocks = ConcurrentHashMap<String, Mutex>()
    private const val COMMENT_TTL = 600_000L
    fun invalidateComments(sourceKey: String, id: String) {
        val prefix = "${scope()}|$sourceKey|$id|"
        commentsCache.keys.filter { it.startsWith(prefix) }.forEach(commentsCache::remove)
        unsupportedUntil.remove("${scope()}|$sourceKey")
    }
    suspend fun commentPreview(detail: DramaDetail, episode: DramaEpisode): JSONObject? {
        val sourceKey = detail.item.sourceKey
        val sourceId = "${scope()}|$sourceKey"
        if (sourceId !in supportedComments && (unsupportedUntil[sourceId] ?: 0) > System.currentTimeMillis()) return null
        val ids = listOf(detail.item.id) + episode.url.trim().takeIf { it.isNotEmpty() }.let { if (it == null) emptyList() else listOf(it) }
        return optional { comments(sourceKey, ids) }
    }
    suspend fun comments(sourceKey: String, ids: List<String>, page: Int = 1): JSONObject {
        val source = resolveSource(sourceKey) ?: error("该短剧源已不存在")
        val sourceId = "${scope()}|$sourceKey"
        val key = "$sourceId|${ids.joinToString("|")}|$page"
        return commentLocks.getOrPut(key) { Mutex() }.withLock {
            commentsCache[key]?.takeIf { page == 1 && System.currentTimeMillis() - it.at < COMMENT_TTL }?.let { return@withLock it.data }
            var failure: Exception? = null
            val methods = if (ApiConfig.isNodeJsSource(source)) listOf("comment", "commentContent") else listOf("commentContent", "comment")
            for (method in methods) {
                try {
                    val json = call(sourceKey, method, mapOf("ids" to ids, "pg" to page, "page" to page))
                    if (json.optJSONArray("list") == null || listOf("hasMore", "pageSize", "pageCount", "version").none(json::has)) {
                        error("该源未实现评论接口")
                    }
                    supportedComments.add(sourceId)
                    unsupportedUntil.remove(sourceId)
                    if (page == 1) {
                        if (commentsCache.size > 100) commentsCache.clear()
                        commentsCache[key] = CommentCache(System.currentTimeMillis(), json)
                    }
                    return@withLock json
                } catch (cancel: CancellationException) { throw cancel }
                catch (error: Exception) { failure = error }
            }
            // A temporary paging/network error must not hide a previously working comment source.
            if (sourceId !in supportedComments) unsupportedUntil[sourceId] = System.currentTimeMillis() + COMMENT_TTL
            throw failure ?: IllegalStateException("该源未实现评论接口")
        }
    }

    private data class DanmakuCache(val at: Long, val text: String)
    private val danmakuCache = ConcurrentHashMap<String, DanmakuCache>()
    private val unsupportedDanmakuUntil = ConcurrentHashMap<String, Long>()
    private val supportedDanmaku = ConcurrentHashMap.newKeySet<String>()
    private const val DANMAKU_TTL = 600_000L

    /** 播放响应没带弹幕时按集再要一次：源可以回 XML，也可以回 {danmaku|danmu|url|xml}。 */
    suspend fun danmaku(sourceKey: String, ids: List<String>): String {
        val sourceId = "${scope()}|$sourceKey"
        if ((unsupportedDanmakuUntil[sourceId] ?: 0) > System.currentTimeMillis()) return ""
        val key = "$sourceId|${ids.joinToString("|")}"
        danmakuCache[key]?.takeIf { System.currentTimeMillis() - it.at < DANMAKU_TTL }?.let { return it.text }
        val args = mapOf("ids" to ids, "id" to ids.firstOrNull().orEmpty(), "url" to ids.getOrElse(1) { "" })
        for (method in listOf("danmaku", "danmu")) {
            try {
                val text = danmakuText(callRaw(sourceKey, method, args))
                if (text.isBlank()) continue
                supportedDanmaku.add(sourceId)
                unsupportedDanmakuUntil.remove(sourceId)
                if (danmakuCache.size > 64) danmakuCache.clear()
                danmakuCache[key] = DanmakuCache(System.currentTimeMillis(), text)
                return text
            } catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { }
        }
        if (sourceId !in supportedDanmaku) unsupportedDanmakuUntil[sourceId] = System.currentTimeMillis() + DANMAKU_TTL
        return ""
    }

    internal fun danmakuText(raw: String): String {
        val text = raw.trim()
        if (text.startsWith("<")) return if (text.contains("<d ")) text else ""
        val json = optionalJson(text) ?: return ""
        return listOf("danmaku", "danmu", "url", "xml").firstNotNullOfOrNull { key ->
            json.text(key).trim().takeIf { it.isNotEmpty() }
        }.orEmpty()
    }

    suspend fun action(item: DramaItem): JSONObject = call(item.sourceKey, "action", mapOf("action" to item.action.ifEmpty { item.id }, "id" to item.id))

    private suspend fun call(sourceKey: String, method: String, args: Map<String, Any?> = emptyMap(), expectedScope: String? = null): JSONObject {
        val raw = callRaw(sourceKey, method, args, expectedScope)
        val result = if (raw.trimStart().startsWith('<')) parseXml(raw) else JSONObject(raw)
        if (result.has("error") && !result.has("list") && !result.has("url")) error(result.text("error"))
        return result
    }

    /** 各通道统一回原始文本：弹幕可能是 XML，调用方自己决定怎么解。 */
    private suspend fun callRaw(sourceKey: String, method: String, args: Map<String, Any?> = emptyMap(), expectedScope: String? = null): String {
        val source = resolveSource(sourceKey) ?: error("该短剧源已不存在，请切换源")
        val requestScope = scope()
        check(expectedScope == null || requestScope == expectedScope) { "接口已切换" }
        return withShortDramaRequestTimeout(90_000, method) {
            val result = if (ApiConfig.isNodeJsSource(source)) {
                NodeJsSpiderService.callSpider(sourceKey, source.type, method, args, source.api, NodeJsApiStore.activeUrl()).toString()
            } else if (source.type == 3 && method in serializedMethods) {
                // 同一个蜘蛛实例的 home/category/search 串行：并发初始化/调用会互相踩，
                // 冷启动推荐流和剧场同时要数据时最容易把源打到未加载成功。
                mutexFor(sourceCallMutexes, sourceKey).withLock {
                    withContext(Dispatchers.IO) { spiderCall(source, method, args) }
                }
            } else withContext(Dispatchers.IO) {
                if (source.type == 3) spiderCall(source, method, args) else httpCall(source, method, args)
            }
            check(scope() == requestScope) { "接口已切换" }
            result
        }
    }

    /** type 3 按 api 后缀分派 jar / js / py，扩展方法都走 callExtension。 */
    private fun spiderCall(rawSource: SourceBean, method: String, args: Map<String, Any?>): String {
        // 快照源 api 是 clan 相对路径/裸文件名时，换当前本机服务器地址再加载脚本；
        // 当前接口源已是可加载地址时 runtimeLocalPath 原样返回，不影响原链路
        val source = copySource(rawSource, ::runtimeLocalPath)
        ApiConfig.get().setCurrentPlaySourceKey(source.key)
        val spider = ApiConfig.get().getCSP(source)
        if (spider == null || spider is com.github.catvod.crawler.SpiderNull) error("该短剧源未加载成功")
        val result = when (method) {
            "home" -> spider.homeContent(true)
            "homeVod" -> spider.homeVideoContent()
            "category" -> {
                @Suppress("UNCHECKED_CAST") val filters = args["filters"] as? Map<String, String> ?: emptyMap()
                spider.categoryContent(args["id"].toString(), args["page"].toString(), true, HashMap(filters))
            }
            "search" -> spider.searchContent(args["wd"].toString(), false, args["page"].toString())
            "detail" -> spider.detailContent(listOf(args["id"].toString()))
            "play" -> spider.playerContent(args["flag"].toString(), args["id"].toString(), ApiConfig.get().vipParseFlags)
            "action" -> spider.action(args["action"].toString())
            else -> spider.callExtension(method, HashMap(args))
        }
        return result?.takeIf { it.isNotBlank() } ?: error("源未返回 $method 数据")
    }

    private suspend fun httpCall(rawSource: SourceBean, method: String, args: Map<String, Any?>): String {
        val source = copySource(rawSource, ::runtimeLocalPath)
        val url = HttpUrl.parse(source.api)?.newBuilder() ?: error("接口地址无效")
        when (method) {
            "home" -> url.addQueryParameter("filter", "true")
            "homeVod" -> url.addQueryParameter("ac", "detail")
            "category" -> {
                url.addQueryParameter("ac", if (source.type == 0) "videolist" else "detail")
                url.addQueryParameter("t", args["id"].toString()).addQueryParameter("pg", args["page"].toString())
                url.addQueryParameter("ext", android.util.Base64.encodeToString(gson.toJson(args["filters"]).toByteArray(), android.util.Base64.NO_WRAP))
            }
            "detail" -> url.addQueryParameter("ac", if (source.type == 0) "videolist" else "detail").addQueryParameter("ids", args["id"].toString())
            "search" -> url.addQueryParameter("ac", "detail").addQueryParameter("wd", args["wd"].toString()).addQueryParameter("pg", args["page"].toString())
            "play" -> url.addQueryParameter("play", args["id"].toString()).addQueryParameter("flag", args["flag"].toString())
            "comment", "commentContent" -> extensionQuery(url, "comment", args)
            "dramaInfo", "dramaReview", "dramaActor", "danmaku", "danmu" -> extensionQuery(url, method, args)
            else -> error("该源未实现 $method")
        }
        if (source.ext.isNotBlank()) url.addQueryParameter("extend", source.ext)
        val request = Request.Builder().url(url.build())
        sourceHeaders(source).forEach { (key, value) -> request.header(key, value) }
        val response = client.newCall(request.build()).awaitTextResponse()
        check(response.isSuccessful) { "请求失败 HTTP ${response.code}" }
        return response.body
    }

    /** 扩展方法固定带 ac=<方法名>，其余参数按同名查询参数透传，数组用逗号拼。 */
    private fun extensionQuery(url: HttpUrl.Builder, ac: String, args: Map<String, Any?>) {
        url.addQueryParameter("ac", ac)
        args.forEach { (key, value) ->
            if (key in longTextArgs) return@forEach
            val text = when (value) {
                null -> ""
                is Iterable<*> -> value.joinToString(",") { it?.toString().orEmpty() }
                else -> value.toString()
            }
            if (text.isNotEmpty()) url.addQueryParameter(key, text)
        }
    }

    private val longTextArgs = setOf("intro")

    private fun parseXml(raw: String): JSONObject {
        val parser = android.util.Xml.newPullParser().apply { setInput(raw.reader()) }
        val result = JSONObject(); val list = JSONArray(); val classes = JSONArray()
        var video: JSONObject? = null; var tag = ""; var flag = ""; var categoryId = ""
        val flags = mutableListOf<String>(); val urls = mutableListOf<String>()
        var event = parser.eventType
        while (event != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
            when (event) {
                org.xmlpull.v1.XmlPullParser.START_TAG -> {
                    tag = parser.name
                    if (tag == "list") for (key in listOf("page", "pagecount", "total")) parser.getAttributeValue(null, key)?.let { result.put(key, it) }
                    if (tag == "video") { video = JSONObject(); flags.clear(); urls.clear() }
                    if (tag == "ty") categoryId = parser.getAttributeValue(null, "id").orEmpty()
                    if (tag == "dd") flag = parser.getAttributeValue(null, "flag").orEmpty()
                }
                org.xmlpull.v1.XmlPullParser.TEXT -> {
                    val text = parser.text.orEmpty()
                    if (tag == "ty" && text.isNotBlank()) classes.put(JSONObject().put("type_id", categoryId).put("type_name", text))
                    if (tag == "dd" && text.isNotBlank()) { flags.add(flag); urls.add(text) }
                    val key = mapOf("id" to "vod_id", "name" to "vod_name", "pic" to "vod_pic", "note" to "vod_remarks", "des" to "vod_content", "year" to "vod_year", "actor" to "vod_actor", "director" to "vod_director", "type" to "type_name")[tag]
                    if (key != null && video != null) video.put(key, video.optString(key) + text)
                }
                org.xmlpull.v1.XmlPullParser.END_TAG -> {
                    if (parser.name == "video") { video?.put("vod_play_from", flags.joinToString("$$$"))?.put("vod_play_url", urls.joinToString("$$$")); list.put(video); video = null }
                    tag = ""
                }
            }
            event = parser.next()
        }
        return result.put("list", list).put("class", classes)
    }

    private fun sourceHeaders(source: SourceBean) = optionalJson(source.header)?.let { json -> json.keys().asSequence().associateWith { json.optString(it) } }.orEmpty()
    private fun normalizeUrl(raw: String, source: SourceBean): String {
        if (raw.isBlank()) return ""
        // 本地 /proxy 播放地址先换成本壳代理，不能被 Node 源的本机地址改写带偏。
        val proxyUrl = DefaultConfig.checkReplaceProxy(raw.trim().removePrefix("video://"))
        if (proxyUrl != raw.trim().removePrefix("video://")) return proxyUrl
        if (ApiConfig.isNodeJsSource(source)) {
            val base = NodeJsSpiderService.serverBaseUrl
            if (raw.startsWith('/')) return base + raw
            val uri = runCatching { java.net.URI(raw) }.getOrNull()
            if (uri?.host in listOf("localhost", "127.0.0.1", "0.0.0.0") && base.isNotEmpty()) {
                return base + uri!!.rawPath.orEmpty() + (uri.rawQuery?.let { "?$it" } ?: "")
            }
        }
        return raw
    }
    internal fun item(json: JSONObject, sourceKey: String) = DramaItem(
        id = json.text("vod_id").ifEmpty { json.text("id") }, name = json.text("vod_name").ifEmpty { json.text("name") },
        pic = json.text("vod_pic").ifEmpty { json.text("cover") }, remarks = json.text("vod_remarks"), content = json.text("vod_content"),
        tag = json.text("vod_tag").ifEmpty { json.text("tag") }, sourceKey = sourceKey,
        // Same aliases as AbsJson; the value may be a year or a label such as "爆剧".
        year = json.text("vod_year").trim().ifEmpty { json.text("year").trim() }.ifEmpty { json.text("vodYear").trim() },
        type = json.text("type_name"), actor = json.text("vod_actor"), director = json.text("vod_director"), action = json.text("vod_action").ifEmpty { json.text("action") },
        style = parseStyle(json.opt("style")),
    )

    /** Style declared on the short-drama source itself in the interface config. */
    fun sourceStyle(sourceKey: String): DramaStyle? = parseStyle(resolveSource(sourceKey)?.style)

    /**
     * Same rules as the main home: either a bare "rect"/"oval"/"circle"/"list" or an object like
     * {"type":"rect","ratio":1.33}; circle/land flags are accepted, and oval defaults to 1:1.
     */
    internal fun parseStyle(raw: Any?): DramaStyle? {
        if (raw == null || raw == JSONObject.NULL) return null
        val obj = raw as? JSONObject ?: raw.toString().trim().let { text ->
            if (text.isEmpty()) return null
            if (!text.startsWith("{")) {
                val type = if (text.equals("circle", true)) "oval" else text.lowercase()
                return DramaStyle(type, if (type == "oval") 1f else 0f)
            }
            optionalJson(text) ?: return null
        }
        var type = obj.text("type").trim().lowercase()
        if (type == "circle" || (type.isEmpty() && obj.optInt("circle") == 1)) type = "oval"
        if (type.isEmpty()) type = "rect"
        val ratio = obj.optDouble("ratio", 0.0).toFloat().takeIf { it.isFinite() && it > 0f } ?: when {
            type == "oval" -> 1f
            obj.optInt("land") == 1 -> 1.33f
            else -> 0f
        }
        return DramaStyle(type, ratio)
    }
    private fun items(array: JSONArray?, sourceKey: String) = array.objects().map { item(it, sourceKey) }.distinctBy { it.id.ifEmpty { it.name } }
    private fun page(json: JSONObject, sourceKey: String, requested: Int): DramaPage {
        val list = items(json.optJSONArray("list"), sourceKey)
        val current = json.optInt("page", requested).coerceAtLeast(1)
        val pageCount = json.optInt("pagecount", json.optInt("pageCount", if (list.isEmpty()) current else current + 1)).coerceAtLeast(current)
        return DramaPage(list, current, if (list.isEmpty()) current else pageCount, json.optInt("total", list.size))
    }

    private fun readProgress(key: String): List<DramaProgress> = runCatching {
        gson.fromJson(Hawk.get(scoped(key), "[]"), Array<DramaProgress>::class.java).toList().sortedByDescending { it.updatedAt }
    }.getOrDefault(emptyList())
    private fun writeProgress(key: String, rows: List<DramaProgress>) {
        Hawk.put(scoped(key), gson.toJson(rows)); _revision.update { it + 1 }
    }
    fun history(): List<DramaProgress> = readProgress("history")
    fun browseHistory(): List<DramaProgress> = readProgress("browse")
    fun favorites(): List<DramaProgress> = readProgress("favorites")
    fun progress(sourceKey: String, id: String) = history().firstOrNull { it.item.sourceKey == sourceKey && it.item.id == id }
    @Synchronized fun saveProgress(detail: DramaDetail, sourceIndex: Int, episodeIndex: Int, positionMs: Long, durationMs: Long, historyType: Int = 1) {
        val key = if (historyType == 0) "browse" else "history"
        val episode = detail.sources.getOrNull(sourceIndex)?.episodes?.getOrNull(episodeIndex) ?: return
        val row = DramaProgress(detail.item, sourceIndex, episodeIndex, episode.name, positionMs.coerceAtLeast(0), durationMs.coerceAtLeast(0), historyType = historyType)
        writeProgress(key, (listOf(row) + readProgress(key).filterNot { same(it, detail.item.sourceKey, detail.item.id) }).take(200))
    }
    @Synchronized fun recordBrowse(item: DramaItem) {
        val existing = browseHistory().firstOrNull { same(it, item.sourceKey, item.id) }
        val row = existing?.copy(updatedAt = System.currentTimeMillis()) ?: DramaProgress(item, historyType = 0)
        writeProgress("browse", (listOf(row) + browseHistory().filterNot { same(it, item.sourceKey, item.id) }).take(200))
    }
    fun isFavorite(sourceKey: String, id: String) = favorites().any { same(it, sourceKey, id) }
    @Synchronized fun toggleFavorite(detail: DramaDetail, sourceIndex: Int = 0, episodeIndex: Int = 0): Boolean {
        val old = favorites(); val item = detail.item; val enabled = old.none { same(it, item.sourceKey, item.id) }
        val remaining = old.filterNot { same(it, item.sourceKey, item.id) }
        writeProgress("favorites", if (enabled) listOf(DramaProgress(item, sourceIndex, episodeIndex,
            detail.sources.getOrNull(sourceIndex)?.episodes?.getOrNull(episodeIndex)?.name.orEmpty())) + remaining else remaining)
        return enabled
    }
    private fun same(row: DramaProgress, sourceKey: String, id: String) = row.item.sourceKey == sourceKey && row.item.id == id
    fun removeHistory(sourceKey: String, id: String) = writeProgress("history", history().filterNot { same(it, sourceKey, id) })
    fun removeBrowse(sourceKey: String, id: String) = writeProgress("browse", browseHistory().filterNot { same(it, sourceKey, id) })
    fun removeFavorite(sourceKey: String, id: String) = writeProgress("favorites", favorites().filterNot { same(it, sourceKey, id) })
    fun clearHistory() = writeProgress("history", emptyList())
    fun clearBrowse() = writeProgress("browse", emptyList())
    fun clearFavorites() = writeProgress("favorites", emptyList())

    private suspend fun <T> optional(block: suspend () -> T): T? = try { block() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { null }
    private fun optionalJson(value: String) = runCatching { JSONObject(value) }.getOrNull()
    private fun optionalArray(value: String) = runCatching { JSONArray(value) }.getOrNull()
    private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key, "")
    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)
}
