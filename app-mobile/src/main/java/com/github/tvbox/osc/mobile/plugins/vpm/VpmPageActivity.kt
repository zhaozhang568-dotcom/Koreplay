package com.github.tvbox.osc.mobile.plugins.vpm

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.fongmi.vodplus.module.ModulePage
import com.fongmi.vodplus.module.PageWidgets
import org.json.JSONArray
import org.json.JSONObject

/**
 * 模块独立页/底部面板宿主（第二批 2b）。
 *
 * extras：module/route/instance/selection(JSON)/sheet/content(JSON 内容会话)/
 * queue(JSON 数组)/slotPath/detailToken。工具栏按 page.showHostToolbar()，
 * edgeToEdge+safeInsets、systemBars 申请与恢复、themeColors 与
 * moduleViewContext 经 [VpmPageHost] 与内嵌页共用。
 */
class VpmPageActivity : ComponentActivity(), me.jessyan.autosize.internal.CancelAdapt {

    private var page: ModulePage? = null
    private var host: VpmPageHost? = null
    private var contentHost: VpmContentHost? = null
    private var shown = false
    private var moduleId: String = ""
    private var detailToken: String = ""
    private var currentRoute: String = ""
    private var currentInstance: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.github.tvbox.osc.util.AppManager.getInstance().addActivity(this)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val handled = page?.let { current ->
                    var result = false
                    ModuleCalls.run(moduleId, "page.onBack") { result = current.onBack() }
                    result
                } ?: false
                if (!handled) finish()
            }
        })
        if (!showPage(intent, savedInstanceState)) finish()
    }

    /**
     * 独立文档任务复用（桌面快捷方式重复点击，intoExisting 匹配同模块
     * data uri）：同模块同路由只回到前台不重建页面（保住页面状态）；
     * 路由/实例/模块变了则拆掉旧页按新 intent 重建。
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newModule = intent.getStringExtra(EXTRA_MODULE).orEmpty()
        val newRoute = intent.getStringExtra(EXTRA_ROUTE).orEmpty()
        val newInstance = intent.getStringExtra(EXTRA_INSTANCE).orEmpty()
        if (page != null && newModule == moduleId &&
            newRoute == currentRoute && newInstance == currentInstance &&
            intent.getStringExtra(EXTRA_CONTENT_TOKEN).isNullOrEmpty()
        ) {
            applyTaskDescription(intent)
            return
        }
        val wasShown = shown
        closeCurrentPage(releaseDetail = true)
        if (!showPage(intent, null)) {
            finish()
            return
        }
        if (wasShown && page != null) {
            shown = true
            host?.setVisible(true)
            ModuleCalls.run(moduleId, "page.onVisible") { page?.onVisible() }
        }
    }

    /** 按 intent 建页并挂载；失败返回 false（调用方 finish）。 */
    private fun showPage(intent: Intent, savedInstanceState: Bundle?): Boolean {
        moduleId = intent.getStringExtra(EXTRA_MODULE).orEmpty()
        val routeExtra = intent.getStringExtra(EXTRA_ROUTE).orEmpty()
        val instance = intent.getStringExtra(EXTRA_INSTANCE).orEmpty()
        val sheet = intent.getBooleanExtra(EXTRA_SHEET, false)
        val selection = intent.getStringExtra(EXTRA_SELECTION)
            ?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
        detailToken = intent.getStringExtra(EXTRA_DETAIL_TOKEN).orEmpty()
        val detailContext = detailToken.takeIf { it.isNotEmpty() }
            ?.let { VpmRuntime.detailContext(it) }
        val slotPath = detailContext?.path?.takeIf { it.isNotEmpty() }
            ?: intent.getStringArrayExtra(EXTRA_SLOT_PATH)?.toSet().orEmpty()

        val entry = VpmRuntime.entryFor(moduleId)
        val environment = VpmRuntime.environmentFor(moduleId)
        val manifest = VpmRuntime.manifestOf(moduleId)
        if (entry == null || environment == null || manifest == null) {
            Toast.makeText(this, "模块页面不可用", Toast.LENGTH_SHORT).show()
            return false
        }

        // 内容会话：entry.onContentOpen 创建页面，普通页走 pages().create。
        val pending = intent.getStringExtra(EXTRA_CONTENT_TOKEN)?.let(VpmRuntime::takeContent)
        val handlerId = pending?.handlerId.orEmpty()
        var route = routeExtra
        val created: ModulePage? = if (pending != null) {
            val rule = VpmRuntime.contentRule(moduleId, handlerId)
            if (rule == null || pending.moduleId != moduleId) {
                null
            } else {
                route = rule.route()
                val session = VpmContentHost(
                    rule = rule,
                    signer = VpmRuntime.signerOf(moduleId),
                    itemData = pending.item,
                    queueData = pending.queue,
                    onClose = { finish() },
                )
                contentHost = session
                try {
                    entry.onContentOpen(session)
                } catch (error: Exception) {
                    VpmRuntime.log(moduleId, "内容页创建失败：${error.javaClass.simpleName}")
                    null
                } catch (error: LinkageError) {
                    VpmRuntime.log(moduleId, "内容页创建失败：${error.javaClass.simpleName}")
                    null
                }
            }
        } else {
            val provider = entry.pages()
            if (provider == null) {
                null
            } else {
                if (route.isEmpty()) {
                    route = runCatching { provider.settingsRoute() }.getOrDefault("settings")
                }
                try {
                    provider.create(route, instance)
                } catch (error: Exception) {
                    VpmRuntime.log(moduleId, "页面创建失败：${error.javaClass.simpleName}")
                    null
                } catch (error: LinkageError) {
                    VpmRuntime.log(moduleId, "页面创建失败：${error.javaClass.simpleName}")
                    null
                }
            }
        }
        if (created == null) {
            Toast.makeText(this, "模块页面创建失败", Toast.LENGTH_SHORT).show()
            return false
        }
        page = created
        currentRoute = routeExtra
        currentInstance = instance
        title = if (isDocumentTask(intent)) {
            manifest.name
        } else {
            runCatching { created.title() }.getOrDefault("").ifBlank { manifest.name }
        }
        applyTaskDescription(intent)

        val homeRoute = manifest.json.optString("homeRoute").trim()
        val primary = !sheet && route.isNotEmpty() &&
            (route == homeRoute || route == manifest.desktopRoute)
        val pageHost = VpmPageHost(
            activity = this,
            moduleId = moduleId,
            moduleName = manifest.name,
            instance = instance,
            environment = environment,
            selectionData = selection,
            detailHost = detailContext?.detail,
            contentHost = contentHost,
            path = slotPath,
            inlineSlot = false,
            vodHome = false,
            themeMode = if (primary) VpmThemeMode.INHERIT_ONLY else VpmThemeMode.ALWAYS,
            inheritHostTheme = manifest.inheritHostTheme,
            systemBarsAllowed = true,
            isSheet = sheet,
            backAction = { finish() },
        )
        host = pageHost
        val edge = runCatching { created.edgeToEdge() }.getOrDefault(false)
        pageHost.edgeToEdgeEnabled = edge
        val showToolbar = runCatching { created.showHostToolbar() }.getOrDefault(false)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (sheet) {
            window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window.setDimAmount(0.45f)
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }

        // 先建工具栏容器，createView 内 setToolbarActions 才能挂载。
        val toolbar = if (showToolbar) buildToolbar(created, manifest.name, pageHost) else null
        val content = try {
            created.createView(pageHost, savedInstanceState)
        } catch (error: Exception) {
            VpmRuntime.log(moduleId, "页面渲染失败：${error.javaClass.simpleName}")
            null
        } catch (error: LinkageError) {
            VpmRuntime.log(moduleId, "页面渲染失败：${error.javaClass.simpleName}")
            null
        }
        if (content == null) {
            Toast.makeText(this, "模块页面渲染失败", Toast.LENGTH_SHORT).show()
            pageHost.close()
            ModuleCalls.run(moduleId, "page.destroy") { created.destroy() }
            page = null
            host = null
            return false
        }
        (content.parent as? ViewGroup)?.removeView(content)

        val root = if (sheet) {
            buildSheetRoot(manifest, route, toolbar, content)
        } else {
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(VpmColors.get(this@VpmPageActivity, "background"))
                if (toolbar != null) {
                    addView(
                        toolbar,
                        LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, vpmDp(this@VpmPageActivity, 56),
                        ),
                    )
                }
                addView(
                    content,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f,
                    ),
                )
            }
        }
        applyInsets(root, toolbar, pageHost, edge, sheet)
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
        return true
    }

    private fun isDocumentTask(intent: Intent): Boolean =
        (intent.flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT) != 0

    /**
     * 独立文档任务的最近任务卡片标题/图标用模块的（无本地图标只设标题，
     * 图标回退应用图标）。应用内打开时不设，避免改掉本体任务卡片。
     */
    @Suppress("DEPRECATION")
    private fun applyTaskDescription(intent: Intent) {
        if (!isDocumentTask(intent)) return
        val name = VpmRuntime.manifestOf(moduleId)?.name ?: return
        runCatching {
            val bitmap = VpmRuntime.moduleIconBitmap(moduleId)
            setTaskDescription(
                if (bitmap != null) {
                    ActivityManager.TaskDescription(name, bitmap)
                } else {
                    ActivityManager.TaskDescription(name)
                }
            )
        }
    }

    /**
     * 拆掉当前页（onDestroy 与 onNewIntent 换页共用）。
     * detailToken 只在 finish/换页时释放，配置变更重建时保留给新实例。
     */
    private fun closeCurrentPage(releaseDetail: Boolean) {
        if (shown) {
            shown = false
            ModuleCalls.run(moduleId, "page.onHidden") { page?.onHidden() }
        }
        host?.close()
        host = null
        val current = page
        page = null
        if (current != null) {
            ModuleCalls.run(moduleId, "page.destroy") { current.destroy() }
        }
        val session = contentHost
        contentHost = null
        if (session != null) {
            val entry = VpmRuntime.entryFor(moduleId)
            if (entry != null) {
                ModuleCalls.run(moduleId, "onContentClose") { entry.onContentClose(session) }
            }
        }
        if (releaseDetail && detailToken.isNotEmpty()) {
            VpmRuntime.releaseDetailContext(detailToken)
            detailToken = ""
        }
        currentRoute = ""
        currentInstance = ""
    }

    private fun buildToolbar(
        page: ModulePage,
        moduleName: String,
        pageHost: VpmPageHost,
    ): LinearLayout {
        val widgets = VpmWidgets(this)
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(VpmColors.get(this@VpmPageActivity, "surface"))
            val horizontal = vpmDp(this@VpmPageActivity, 4)
            setPadding(horizontal, 0, vpmDp(this@VpmPageActivity, 12), 0)
        }
        toolbar.addView(widgets.icon(PageWidgets.Icon.BACK, "返回") { finish() })
        val label = runCatching { page.title() }.getOrDefault("").ifBlank { moduleName }
        toolbar.addView(
            TextView(this).apply {
                text = label
                textSize = 18f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setTextColor(VpmColors.get(this@VpmPageActivity, "onSurface"))
                paint.isFakeBoldText = true
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        val actions = FrameLayout(this)
        toolbar.addView(
            actions,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        pageHost.toolbarContainer = actions
        return toolbar
    }

    private fun buildSheetRoot(
        manifest: ModuleManifest,
        route: String,
        toolbar: LinearLayout?,
        content: View,
    ): FrameLayout {
        val root = FrameLayout(this)
        root.setOnClickListener { finish() }
        val percent = when {
            manifest.compactSheet(route) -> 52
            else -> manifest.json.optInt("sheetHeightPercent", 80).coerceIn(40, 90)
        }
        val sheetContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                val radius = vpmDp(this@VpmPageActivity, 20).toFloat()
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
                setColor(VpmColors.get(this@VpmPageActivity, "surface"))
            }
            isClickable = true
        }
        // 拖拽把手
        val handle = View(this).apply {
            background = VpmColors.rounded(
                VpmColors.get(this@VpmPageActivity, "onSurfaceVariant"), 2, this@VpmPageActivity,
            )
        }
        val handleParams = LinearLayout.LayoutParams(vpmDp(this, 36), vpmDp(this, 4)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = vpmDp(this@VpmPageActivity, 8)
            bottomMargin = vpmDp(this@VpmPageActivity, 4)
        }
        sheetContainer.addView(handle, handleParams)
        if (toolbar != null) {
            sheetContainer.addView(
                toolbar,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, vpmDp(this, 56),
                ),
            )
        }
        sheetContainer.addView(
            content,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        root.addView(
            sheetContainer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM,
            ),
        )
        root.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            val available = (view.height - view.paddingTop - view.paddingBottom).coerceAtLeast(0)
            val fraction = if (view.width > view.height) maxOf(percent, 80) else percent
            val height = (available * fraction / 100).coerceAtLeast(vpmDp(this, 240)).coerceAtMost(available)
            if (height > 0 && sheetContainer.layoutParams.height != height) {
                sheetContainer.layoutParams = sheetContainer.layoutParams.apply { this.height = height }
            }
        }
        return root
    }

    private fun applyInsets(
        root: View,
        toolbar: LinearLayout?,
        pageHost: VpmPageHost,
        edge: Boolean,
        sheet: Boolean,
    ) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            if (sheet) {
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                pageHost.updateInsets(Rect(safe.left, 0, safe.right, safe.bottom))
            } else if (edge) {
                view.setPadding(0, 0, 0, 0)
                if (toolbar != null) {
                    toolbar.setPadding(
                        vpmDp(this, 4) + safe.left, safe.top,
                        vpmDp(this, 12) + safe.right, 0,
                    )
                    val params = toolbar.layoutParams
                    val height = vpmDp(this, 56) + safe.top
                    if (params.height != height) {
                        params.height = height
                        toolbar.layoutParams = params
                    }
                }
                pageHost.updateInsets(
                    Rect(safe.left, if (toolbar != null) 0 else safe.top, safe.right, safe.bottom)
                )
            } else {
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
                pageHost.updateInsets(Rect(safe.left, safe.top, safe.right, safe.bottom))
            }
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        if (page != null && !shown) {
            shown = true
            host?.setVisible(true)
            ModuleCalls.run(moduleId, "page.onVisible") { page?.onVisible() }
        }
    }

    override fun onPause() {
        if (shown) {
            shown = false
            ModuleCalls.run(moduleId, "page.onHidden") { page?.onHidden() }
            host?.setVisible(false)
        }
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        page?.let { current ->
            ModuleCalls.run(moduleId, "page.saveState") { current.saveState(outState) }
        }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        com.github.tvbox.osc.util.AppManager.getInstance().finishActivity(this)
        closeCurrentPage(releaseDetail = isFinishing)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MODULE = "vpm_module"
        const val EXTRA_ROUTE = "vpm_route"
        const val EXTRA_INSTANCE = "vpm_instance"
        const val EXTRA_SELECTION = "vpm_selection"
        const val EXTRA_SHEET = "vpm_sheet"
        const val EXTRA_CONTENT_TOKEN = "vpm_content_token"
        const val EXTRA_SLOT_PATH = "vpm_slot_path"
        const val EXTRA_DETAIL_TOKEN = "vpm_detail_token"

        fun intent(context: Context, moduleId: String, route: String, instance: String): Intent =
            Intent(context, VpmPageActivity::class.java)
                .putExtra(EXTRA_MODULE, moduleId)
                .putExtra(EXTRA_ROUTE, route)
                .putExtra(EXTRA_INSTANCE, instance)

        fun open(context: Context, moduleId: String, route: String = "", instance: String = "") {
            VpmRuntime.openModulePage(context, moduleId, route, instance)
        }
    }
}
