package com.github.tvbox.osc.mobile.plugins.vpm

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.WindowCompat
import com.fongmi.vodplus.module.ExternalResult
import com.fongmi.vodplus.module.ModuleEnvironment
import com.fongmi.vodplus.module.ModulePage
import com.fongmi.vodplus.module.PageHost
import com.fongmi.vodplus.module.PageWidgets
import com.fongmi.vodplus.module.VpnControl
import com.fongmi.vodplus.module.content.ContentHost
import com.fongmi.vodplus.module.detail.DetailHost
import com.fongmi.vodplus.module.media.ModuleMedia
import com.fongmi.vodplus.module.navigation.NavigationEntry
import com.fongmi.vodplus.module.navigation.NavigationHost
import com.fongmi.vodplus.module.player.PlayerLayout
import com.fongmi.vodplus.module.player.PlayerSurface
import com.fongmi.vodplus.module.slot.SlotHost
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.function.BiConsumer
import java.util.function.Consumer
import java.util.function.IntConsumer
import org.json.JSONArray
import org.json.JSONObject

/** 主题色板发放规则：普通二级页/面板/插槽始终给，一级页按 inheritHostTheme。 */
internal enum class VpmThemeMode { ALWAYS, INHERIT_ONLY }

/**
 * PageHost 全量实现，独立页（VpmPageActivity）与内嵌页（插槽/皮肤首页/
 * 详情内容/内容页）共用。页面销毁时 [close] 释放监听、插槽会话与系统栏。
 */
internal class VpmPageHost(
    private val activity: Activity,
    private val moduleId: String,
    private val moduleName: String,
    private val instance: String,
    private val environment: ModuleEnvironment,
    private val selectionData: JSONObject,
    private val detailHost: DetailHost?,
    private val contentHost: ContentHost?,
    private val path: Set<String>,
    private val inlineSlot: Boolean,
    private val vodHome: Boolean,
    private val themeMode: VpmThemeMode,
    private val inheritHostTheme: Boolean,
    private val systemBarsAllowed: Boolean,
    private val isSheet: Boolean,
    private val backAction: () -> Unit,
) : PageHost {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newCachedThreadPool { action ->
        Thread(action, "VPM-Page").apply { isDaemon = true }
    }
    private val closables = mutableListOf<AutoCloseable>()
    private val slotSessions = mutableListOf<VpmSlotSession>()
    private val insetsListeners = mutableListOf<Consumer<Rect>>()
    private var widgets: VpmWidgets? = null
    private var navigation: VpmNavigationHost? = null

    @Volatile
    var closed = false
        private set

    @Volatile
    var visible = false
        private set

    /** 容器在 createView 前按 page.edgeToEdge() 设置。 */
    var edgeToEdgeEnabled = false

    /** 独立页工具栏操作区容器；无工具栏时 setToolbarActions 返回 false。 */
    var toolbarContainer: FrameLayout? = null

    private var insets = Rect()
    private var barsSnapshot: BarsSnapshot? = null

    private class BarsSnapshot(
        val status: Int,
        val navigation: Int,
        val lightStatus: Boolean,
        val lightNavigation: Boolean,
    )

    /**
     * 模块建 View 的上下文：官方协议要求宿主为 ModuleUi 提供 Material 主题，
     * 内嵌页（插槽/皮肤首页/详情内容）宿主 Activity 是 AppCompat 主题，
     * 故统一包一层 Material3 主题；独立页 Activity 本身已是该主题，重复包无副作用。
     */
    private val themedContext: Context by lazy {
        ContextThemeWrapper(activity, com.github.tvbox.osc.mobile.R.style.VpmModuleTheme)
    }

    override fun context(): Context = themedContext

    override fun moduleViewContext(): Context = VpmRuntime.moduleViewContext(moduleId, activity)

    override fun themeColors(): Map<String, Int> = when (themeMode) {
        VpmThemeMode.ALWAYS -> VpmUiBridge.themeColors.value
        VpmThemeMode.INHERIT_ONLY ->
            if (inheritHostTheme) VpmUiBridge.themeColors.value else emptyMap()
    }

    override fun environment(): ModuleEnvironment = environment
    override fun instanceId(): String = instance
    override fun isVodHome(): Boolean = vodHome
    override fun isInlineSlot(): Boolean = inlineSlot

    override fun safeInsets(): Rect = if (edgeToEdgeEnabled) Rect(insets) else Rect()

    override fun onSafeInsetsChanged(listener: Consumer<Rect>): AutoCloseable {
        synchronized(insetsListeners) { insetsListeners.add(listener) }
        runCatching { listener.accept(safeInsets()) }
        return AutoCloseable { synchronized(insetsListeners) { insetsListeners.remove(listener) } }
    }

    internal fun updateInsets(rect: Rect) {
        insets = Rect(rect)
        val targets = synchronized(insetsListeners) { insetsListeners.toList() }
        val snapshot = safeInsets()
        for (target in targets) runCatching { target.accept(Rect(snapshot)) }
    }

    override fun setToolbarActions(actions: View): Boolean {
        val container = toolbarContainer ?: return false
        (actions.parent as? ViewGroup)?.removeView(actions)
        container.removeAllViews()
        container.addView(
            actions,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL or Gravity.END,
            ),
        )
        return true
    }

    override fun slots(media: JSONObject?): SlotHost {
        val snapshot = media ?: detailHost?.let { runCatching { it.media() }.getOrNull() }
        val session = VpmSlotSession(
            activity = activity,
            path = path,
            media = snapshot,
            detail = detailHost,
            parentVisible = { visible && !closed },
            onClosed = { synchronized(slotSessions) { slotSessions.remove(it) } },
        )
        synchronized(slotSessions) { slotSessions.add(session) }
        if (closed) session.close()
        return session
    }

    override fun openPage(route: String, instanceId: String) {
        VpmRuntime.openModulePage(
            activity, moduleId, route, instanceId, selectionData,
            sheet = false, slotPath = path, detail = detailHost,
        )
    }

    override fun openSheet(route: String, instanceId: String) {
        VpmRuntime.openModulePage(
            activity, moduleId, route, instanceId, selectionData,
            sheet = true, slotPath = path, detail = detailHost,
        )
    }

    override fun back() {
        mainHandler.post { runCatching { backAction() } }
    }

    override fun content(): ContentHost? = contentHost

    override fun openDetail(sourceKey: String, mediaId: String, title: String, poster: String) {
        VpmUiBridge.requestOpenDetail(sourceKey, mediaId, title, poster)
    }

    override fun openContent(item: JSONObject) {
        if (VpmRuntime.openContent(activity, item)) return
        VpmUiBridge.requestOpenDetail(
            item.optString("site"), item.optString("id"),
            item.optString("title"), item.optString("poster"),
        )
    }

    override fun play(url: String, title: String) {
        VpmUiBridge.requestPlayUrl(url, title)
    }

    override fun playTrailer(url: String, title: String): Boolean {
        val handled = VpmUiBridge.requestTrailer(url, title)
        if (handled && isSheet) back()
        return handled
    }

    override fun selection(): JSONObject =
        runCatching { JSONObject(selectionData.toString()) }.getOrDefault(JSONObject())

    override fun navigation(): NavigationHost =
        navigation ?: VpmNavigationHost(moduleId).also { navigation = it }

    override fun openMedia(media: ModuleMedia) {
        runCatching { VpmMedia.open(moduleId, moduleName, media, activity) }
            .onFailure { error ->
                VpmRuntime.log(moduleId, "openMedia 失败：${error.javaClass.simpleName}")
                message(error.message ?: "媒体推送失败")
            }
    }

    override fun isCatalogLoading(): Boolean = VpmUiBridge.catalogLoading.value

    override fun listen(event: String, callback: Runnable): AutoCloseable {
        if (closed) return AutoCloseable {}
        val registration = VpmEvents.listen(event) {
            if (!closed) runCatching { callback.run() }
        }
        synchronized(closables) { closables.add(registration) }
        return AutoCloseable {
            registration.close()
            synchronized(closables) { closables.remove(registration) }
        }
    }

    override fun systemBars(status: Int, navigation: Int, darkIcons: Boolean): Boolean {
        if (!systemBarsAllowed || closed || activity.isFinishing || activity.isDestroyed) {
            return false
        }
        val window = activity.window ?: return false
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (barsSnapshot == null) {
            @Suppress("DEPRECATION")
            barsSnapshot = BarsSnapshot(
                window.statusBarColor, window.navigationBarColor,
                controller.isAppearanceLightStatusBars,
                controller.isAppearanceLightNavigationBars,
            )
        }
        @Suppress("DEPRECATION")
        window.statusBarColor = status
        @Suppress("DEPRECATION")
        window.navigationBarColor = navigation
        controller.isAppearanceLightStatusBars = darkIcons
        controller.isAppearanceLightNavigationBars = darkIcons
        return true
    }

    internal fun restoreSystemBars() {
        val snapshot = barsSnapshot ?: return
        barsSnapshot = null
        val window = activity.window ?: return
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        @Suppress("DEPRECATION")
        window.statusBarColor = snapshot.status
        @Suppress("DEPRECATION")
        window.navigationBarColor = snapshot.navigation
        controller.isAppearanceLightStatusBars = snapshot.lightStatus
        controller.isAppearanceLightNavigationBars = snapshot.lightNavigation
    }

    override fun musicPlayer(): PlayerSurface = VpmMusicSurface

    override fun message(message: String) {
        mainHandler.post {
            if (!activity.isDestroyed) {
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun image(url: String, target: ImageView) {
        VpmImages.load(activity, url, target)
    }

    override fun artwork(url: String, target: ImageView) {
        VpmImages.artwork(activity, url, target)
    }

    override fun style(view: View) {
        vpmStyleView(activity, view)
    }

    override fun widgets(): PageWidgets = widgets ?: VpmWidgets(activity).also { widgets = it }

    private var vpnControl: VpnControl? = null

    override fun vpn(): VpnControl = vpnControl ?: VpmVpnControl(
        moduleId = moduleId,
        alive = { !closed && !activity.isDestroyed },
        visible = { visible && !closed },
        launch = { intent, result -> launch(intent, result) },
        message = { message(it) },
    ).also { vpnControl = it }

    override fun launch(intent: Intent, result: Consumer<ExternalResult>) {
        if (closed) {
            runCatching { result.accept(ExternalResult(Activity.RESULT_CANCELED, null)) }
            return
        }
        VpmResultActivity.launch(activity, intent) { external ->
            if (!closed) runCatching { result.accept(external) }
        }
    }

    override fun permissions(
        permissions: Array<String>,
        result: Consumer<Map<String, Boolean>>,
    ) {
        if (closed) {
            runCatching { result.accept(permissions.associateWith { false }) }
            return
        }
        VpmResultActivity.permissions(activity, permissions) { granted ->
            if (!closed) runCatching { result.accept(granted) }
        }
    }

    override fun showDialog(name: String): Boolean = VpmUiBridge.requestShowDialog(name)

    override fun showCategories(
        types: JSONArray,
        current: Int,
        selected: IntConsumer,
    ): Boolean {
        if (types.length() == 0 || activity.isFinishing) return false
        val labels = Array(types.length()) { index ->
            val item = types.optJSONObject(index)
            item?.optString("name")?.ifBlank { item.optString("type_name") }
                ?: types.optString(index)
        }
        mainHandler.post {
            if (closed || activity.isDestroyed) return@post
            AlertDialog.Builder(activity)
                .setTitle("分类")
                .setSingleChoiceItems(labels, current.coerceIn(0, labels.size - 1)) { dialog, which ->
                    dialog.dismiss()
                    runCatching { selected.accept(which) }
                }
                .setNegativeButton("取消", null)
                .show()
        }
        return true
    }

    override fun showFilters(
        filters: JSONArray,
        active: Map<String, String>,
        selected: BiConsumer<String, String>,
    ): Boolean {
        if (filters.length() == 0 || activity.isFinishing) return false
        mainHandler.post {
            if (closed || activity.isDestroyed) return@post
            val groups = (0 until filters.length()).mapNotNull { filters.optJSONObject(it) }
            if (groups.isEmpty()) return@post
            val labels = groups.map { group ->
                val name = group.optString("name").ifBlank { group.optString("key") }
                val value = active[group.optString("key")].orEmpty()
                if (value.isBlank()) name else "$name：$value"
            }.toTypedArray()
            AlertDialog.Builder(activity)
                .setTitle("筛选")
                .setItems(labels) { _, which ->
                    val group = groups[which]
                    val key = group.optString("key")
                    val values = group.optJSONArray("values") ?: JSONArray()
                    val options = mutableListOf<Pair<String, String>>("全部" to "")
                    for (i in 0 until values.length()) {
                        val option = values.optJSONObject(i) ?: continue
                        options.add(
                            option.optString("name").ifBlank { option.optString("n") } to
                                option.optString("value").ifBlank { option.optString("v") }
                        )
                    }
                    AlertDialog.Builder(activity)
                        .setTitle(group.optString("name").ifBlank { key })
                        .setItems(options.map { it.first }.toTypedArray()) { _, optionIndex ->
                            runCatching { selected.accept(key, options[optionIndex].second) }
                        }
                        .setNegativeButton("取消", null)
                        .show()
                }
                .setNegativeButton("取消", null)
                .show()
        }
        return true
    }

    override fun dialog(title: String, content: View, action: String, confirm: Runnable?) {
        mainHandler.post {
            if (closed || activity.isDestroyed) return@post
            (content.parent as? ViewGroup)?.removeView(content)
            val builder = AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(content)
            if (confirm != null) {
                builder.setPositiveButton(action.ifBlank { "确定" }) { _, _ ->
                    runCatching { confirm.run() }
                }
                builder.setNegativeButton("取消", null)
            } else {
                builder.setPositiveButton(action.ifBlank { "关闭" }, null)
            }
            builder.show()
        }
    }

    override fun actions(
        title: String,
        items: Array<String>,
        icons: Array<android.graphics.drawable.Drawable>?,
        selected: IntConsumer,
    ) {
        mainHandler.post {
            if (closed || activity.isDestroyed) return@post
            val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
            val dialogRef = arrayOfNulls<AlertDialog>(1)
            items.forEachIndexed { index, label ->
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val pad = vpmDp(activity, 16)
                    setPadding(pad, vpmDp(activity, 12), pad, vpmDp(activity, 12))
                    isClickable = true
                    isFocusable = true
                }
                val icon = icons?.getOrNull(index)
                if (icon != null) {
                    val image = ImageView(activity)
                    image.setImageDrawable(icon)
                    val size = vpmDp(activity, 24)
                    val params = LinearLayout.LayoutParams(size, size)
                    params.marginEnd = vpmDp(activity, 12)
                    row.addView(image, params)
                }
                row.addView(TextView(activity).apply {
                    text = label
                    textSize = 15f
                    setTextColor(VpmColors.get(activity, "onSurface"))
                })
                row.setOnClickListener {
                    dialogRef[0]?.dismiss()
                    runCatching { selected.accept(index) }
                }
                column.addView(row)
            }
            dialogRef[0] = AlertDialog.Builder(activity)
                .setTitle(title)
                .setView(ScrollView(activity).apply { addView(column) })
                .setNegativeButton("取消", null)
                .show()
        }
    }

    override fun choose(title: String, items: Array<String>, selected: IntConsumer) {
        mainHandler.post {
            if (closed || activity.isDestroyed) return@post
            AlertDialog.Builder(activity)
                .setTitle(title)
                .setItems(items) { _, which -> runCatching { selected.accept(which) } }
                .setNegativeButton("取消", null)
                .show()
        }
    }

    override fun requestDesktopShortcut() {
        if (!VpmRuntime.requestDesktopShortcut(activity, moduleId)) {
            message("当前启动器不支持桌面入口")
        }
    }

    override fun <T> request(
        action: Callable<T>,
        success: Consumer<T>,
        failure: Consumer<Throwable>,
    ) {
        if (closed) {
            mainHandler.post {
                runCatching { failure.accept(IllegalStateException("页面已关闭")) }
            }
            return
        }
        val loader = VpmRuntime.loaderOf(moduleId)
        executor.execute {
            try {
                val value = if (loader != null) {
                    ModuleCalls.call(loader) { action.call() }
                } else {
                    action.call()
                }
                mainHandler.post {
                    if (!closed) runCatching { success.accept(value) }
                }
            } catch (error: Exception) {
                mainHandler.post {
                    if (!closed) runCatching { failure.accept(error) }
                }
            } catch (error: LinkageError) {
                mainHandler.post {
                    if (!closed) runCatching { failure.accept(error) }
                }
            }
        }
    }

    internal fun setVisible(value: Boolean) {
        visible = value
        if (!value) restoreSystemBars()
        val sessions = synchronized(slotSessions) { slotSessions.toList() }
        for (session in sessions) session.onParentVisibilityChanged()
    }

    internal fun close() {
        if (closed) return
        closed = true
        visible = false
        restoreSystemBars()
        val sessions = synchronized(slotSessions) {
            val copy = slotSessions.toList()
            slotSessions.clear()
            copy
        }
        for (session in sessions) runCatching { session.close() }
        val registrations = synchronized(closables) {
            val copy = closables.toList()
            closables.clear()
            copy
        }
        for (registration in registrations) runCatching { registration.close() }
        synchronized(insetsListeners) { insetsListeners.clear() }
        executor.shutdownNow()
    }
}

/** 音乐胶囊外观：布局请求转发给 UI 层小窗。 */
private object VpmMusicSurface : PlayerSurface {
    override fun available(): Boolean = VpmUiBridge.musicState.value.active

    override fun apply(layout: PlayerLayout): Boolean {
        VpmUiBridge.setMiniLayout(layout)
        return true
    }

    override fun reset() {
        VpmUiBridge.setMiniLayout(null)
    }

    override fun observe(listener: Consumer<PlayerSurface.Viewport>): AutoCloseable {
        runCatching { listener.accept(PlayerSurface.Viewport(0, 0, 0, false)) }
        return AutoCloseable {}
    }
}

/** NavigationHost：宿主入口 + 已启用模块 tabs，open 经桥或模块页分发。 */
internal class VpmNavigationHost(private val moduleId: String) : NavigationHost {

    private val hostEntries = listOf(
        "host.home" to "首页",
        "host.vod" to "点播",
        "host.live" to "直播",
        "host.search" to "搜索",
        "host.history" to "历史",
        "host.favorites" to "收藏",
        "host.settings" to "设置",
        "host.modules" to "扩展模块",
        "host.files" to "文件",
        "host.reset" to "原始首页",
        "host.exit" to "退出",
    )

    override fun entries(): List<NavigationEntry> {
        val current = VpmUiBridge.currentEntry()
        val result = mutableListOf<NavigationEntry>()
        for ((id, title) in hostEntries) {
            result.add(NavigationEntry(id, title, "", "", id == current))
        }
        for ((owner, tab) in VpmRuntime.moduleTabs()) {
            val id = "module:$owner:${tab.id}"
            result.add(NavigationEntry(id, tab.title, owner, tab.iconPath, id == current))
        }
        return result
    }

    override fun open(id: String) {
        if (id.startsWith("module:")) {
            val rest = id.removePrefix("module:")
            val owner = rest.substringBeforeLast(":")
            val tabId = rest.substringAfterLast(":")
            val tab = VpmRuntime.moduleTabs()
                .firstOrNull { it.first == owner && it.second.id == tabId }?.second
            if (tab != null) {
                VpmRuntime.openModulePage(
                    VpmRuntime.appContext(), owner, tab.route, "", null, sheet = false,
                )
                return
            }
        }
        VpmUiBridge.requestOpenEntry(id)
    }

    override fun openLive(group: String, channel: String) {
        VpmUiBridge.requestOpenLive(group, channel)
    }

    override fun showAll() {
        VpmUiBridge.requestShowAll()
    }

    override fun isDefaultHome(): Boolean = VpmRuntime.isDefaultHome(moduleId)

    override fun setDefaultHome(enabled: Boolean) {
        VpmRuntime.setDefaultHome(moduleId, enabled)
    }
}

/**
 * 内嵌模块页容器：attach/detach 驱动 onVisible/onHidden，
 * 模块停用/卸载或 Activity 销毁时 destroy 并撤下视图。
 */
internal class VpmEmbeddedPageView(
    private val activity: Activity,
    private val moduleId: String,
    private val page: ModulePage,
    private val host: VpmPageHost,
    content: View,
    fillHeight: Boolean,
) : FrameLayout(activity) {

    private var shown = false
    private var destroyed = false
    private val moduleListener = Runnable {
        if (!VpmRuntime.isModuleEnabled(moduleId)) close()
    }
    private var listenerRegistration: AutoCloseable? = null
    private val application: Application? = activity.application
    private val activityCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
        override fun onActivityDestroyed(destroyed: Activity) {
            if (destroyed === this@VpmEmbeddedPageView.activity) close()
        }
    }

    init {
        (content.parent as? ViewGroup)?.removeView(content)
        addView(
            content,
            LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                if (fillHeight) ViewGroup.LayoutParams.MATCH_PARENT
                else ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        listenerRegistration = VpmRuntime.addModuleListener(moduleListener)
        application?.registerActivityLifecycleCallbacks(activityCallbacks)
        addOnAttachStateChangeListener(object : OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = setShown(true)
            override fun onViewDetachedFromWindow(view: View) = setShown(false)
        })
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val safe = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars() or
                    androidx.core.view.WindowInsetsCompat.Type.displayCutout() or
                    androidx.core.view.WindowInsetsCompat.Type.ime()
            )
            host.updateInsets(Rect(safe.left, safe.top, safe.right, safe.bottom))
            insets
        }
    }

    private fun setShown(value: Boolean) {
        if (destroyed || shown == value) return
        shown = value
        host.setVisible(value)
        ModuleCalls.run(moduleId, if (value) "page.onVisible" else "page.onHidden") {
            if (value) page.onVisible() else page.onHidden()
        }
    }

    fun close() {
        if (destroyed) return
        destroyed = true
        if (shown) {
            shown = false
            ModuleCalls.run(moduleId, "page.onHidden") { page.onHidden() }
        }
        host.close()
        ModuleCalls.run(moduleId, "page.destroy") { page.destroy() }
        listenerRegistration?.let { runCatching { it.close() } }
        listenerRegistration = null
        application?.unregisterActivityLifecycleCallbacks(activityCallbacks)
        removeAllViews()
        (parent as? ViewGroup)?.removeView(this)
    }
}
