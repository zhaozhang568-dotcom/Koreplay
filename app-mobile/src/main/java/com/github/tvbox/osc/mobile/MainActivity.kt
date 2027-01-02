package com.github.tvbox.osc.mobile

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.github.tvbox.osc.mobile.bootstrap.StartupFailure
import com.github.tvbox.osc.mobile.plugins.PluginPackageInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.plugins.manager.PluginManagerScreen
import com.github.tvbox.osc.mobile.plugins.manager.PluginManagerViewModel
import com.github.tvbox.osc.mobile.plugins.manager.PluginUpdateNotice
import com.github.tvbox.osc.mobile.plugins.market.MarketViewModel
import com.github.tvbox.osc.mobile.plugins.market.PluginMarketScreen
import com.github.tvbox.osc.mobile.plugins.manager.files.FileBrowserScreen
import com.github.tvbox.osc.mobile.plugins.manager.files.FileBrowserViewModel
import com.github.tvbox.osc.mobile.plugins.manager.files.BrowserFile
import com.github.tvbox.osc.mobile.ui.settings.AppUpdate
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.theme.isDark
import com.github.tvbox.osc.base.App
import com.github.tvbox.osc.base.MediaInfoProvider
import com.github.tvbox.osc.mobile.plugins.MobileUiPlugin
import com.github.tvbox.osc.mobile.plugins.MobileUiPlugins
import com.github.tvbox.osc.mobile.plugins.vpm.VpmRuntime
import com.github.tvbox.osc.mobile.security.ReleaseIntegrity
import com.github.tvbox.osc.util.AppManager
import com.google.gson.JsonObject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

/**
 * spider 的弹幕自动匹配（wexautodanmu）通过本地代理的 /media 接口反向查询
 * 壳子当前播放的片名/集数。
 * 不实现 MediaInfoProvider、不注册 AppManager，接口的弹幕匹配就拿不到
 * 上下文、永远返回空。
 */
class MainActivity : ComponentActivity(), MediaInfoProvider, me.jessyan.autosize.internal.CancelAdapt {

    private var uiPlugin: MobileUiPlugin? = null
    private var registeredWithAppManager = false
    private val pluginManager by viewModels<PluginManagerViewModel>()
    private val pluginMarket by viewModels<MarketViewModel>()
    private val fileBrowser by viewModels<FileBrowserViewModel>()
    private var showingHostManager = false
    private var firstResume = true
    private var homeUpdateUiRegistered = false
    private var legacyHomeUpdateDialog: android.app.AlertDialog? = null
    private var appUpdateDialog: android.app.AlertDialog? = null
    /**
     * When the main UI plugin is mounted, the host manager is shown as a Compose
     * overlay so opening it does not replace MobileRoot and lose its navigation
     * state.
     */
    private val _pluginManagerVisible = MutableStateFlow(false)
    internal val pluginManagerVisible = _pluginManagerVisible.asStateFlow()
    internal val pluginManagerState get() = pluginManager.state
    internal val pluginMarketState get() = pluginMarket.state
    private val marketVisible = MutableStateFlow(false)
    private val vpmVisible = MutableStateFlow(false)
    internal val pluginMarketVisible = marketVisible.asStateFlow()
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) fileBrowser.chooseTree(uri)
    }
    private val pluginPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) confirmPluginInstall(uris)
    }

    private val saveReport = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val failure = ReleaseIntegrity.startupFailure
        if (uri != null && failure != null) exportStartupReport(failure, uri)
    }

    private fun exportStartupReport(failure: StartupFailure, destination: Uri?) {
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val report = failure.report(this@MainActivity)
                    if (destination != null) {
                        val out = contentResolver.openOutputStream(destination, "wt") ?: error("无法打开目标文件")
                        out.bufferedWriter(Charsets.UTF_8).use { it.write(report) }
                        null
                    } else {
                        val dir = File(cacheDir, "diagnostics_share")
                        check(dir.isDirectory || dir.mkdirs()) { "无法创建报告目录" }
                        File(dir, failure.filename).apply { writeText(report) }
                    }
                }
                if (file == null) Toast.makeText(this@MainActivity, "诊断报告已保存", Toast.LENGTH_SHORT).show()
                else {
                    val uri = androidx.core.content.FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", file)
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri("诊断报告", uri) }
                    startActivity(Intent.createChooser(send, "发送启动诊断报告"))
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (e: Exception) { Toast.makeText(this@MainActivity, "导出失败：${e.message}", Toast.LENGTH_LONG).show() }
        }
    }


    private var firstDeployVideoDone = false
    private var firstDeployRestarted = false

    /**
     * TV 首次部署启动页（宿主层，不依赖界面插件）：先全屏播启动视频，
     * 任意键/点按可跳过视频；视频播完后部署还没完，就切白色小启动页，
     * 标志下边一行「系统首次启动，正在部署请稍候……」；部署一完成就重启
     * 进程走正常启动进主页，重启后不再重播视频。部署比视频快时，
     * 视频播完直接进，不出部署文案页。
     */
    private fun showFirstDeploySplash() {
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        val density = resources.displayMetrics.density
        val root = android.widget.FrameLayout(this).apply {
            setBackgroundColor(Color.rgb(0xF2, 0xF4, 0xF8))
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val video = android.widget.VideoView(this).apply {
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            )
            setVideoURI(Uri.parse("android.resource://" + packageName + "/" + R.raw.splash_video))
            setOnPreparedListener { player -> player.isLooping = false; start() }
            setOnCompletionListener { onFirstDeployVideoDone(root) }
            setOnErrorListener { _, _, _ -> onFirstDeployVideoDone(root); true }
        }
        val skipHint = TextView(this).apply {
            text = "按任意键跳过"
            textSize = 13f
            setTextColor(Color.argb(140, 255, 255, 255))
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM or android.view.Gravity.END,
            ).apply { setMargins(0, 0, (28 * density).toInt(), (22 * density).toInt()) }
        }
        root.addView(video)
        root.addView(skipHint)
        root.setOnClickListener { onFirstDeployVideoDone(root) }
        root.setOnKeyListener { _, _, event ->
            if (event.action == android.view.KeyEvent.ACTION_DOWN) {
                onFirstDeployVideoDone(root)
                true
            } else false
        }
        setContentView(root)
        root.requestFocus()
        // 安全网：视频万一卡住，12 秒后也切部署页，不一直停在视频上。
        root.postDelayed({ onFirstDeployVideoDone(root) }, 12_000)
    }

    private fun onFirstDeployVideoDone(root: android.widget.FrameLayout) {
        if (firstDeployVideoDone) return
        firstDeployVideoDone = true
        if (com.github.tvbox.osc.mobile.bootstrap.FirstDeploy.state() !=
            com.github.tvbox.osc.mobile.bootstrap.FirstDeploy.PENDING
        ) {
            restartAfterFirstDeploy()
            return
        }
        // 白色小启动页：标志居中，下边一行部署文案，部署完自动重启进主页。
        val density = resources.displayMetrics.density
        root.removeAllViews()
        root.setBackgroundColor(Color.rgb(0xF2, 0xF4, 0xF8))
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
            )
        }
        val logo = android.widget.ImageView(this).apply {
            setImageResource(R.drawable.ic_splash_ysctv)
            layoutParams = LinearLayout.LayoutParams((120 * density).toInt(), (120 * density).toInt())
        }
        val label = TextView(this).apply {
            text = "系统首次启动，正在部署请稍候……"
            textSize = 16f
            setTextColor(Color.rgb(0x5A, 0x64, 0x72))
            gravity = android.view.Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = (24 * density).toInt() }
        }
        column.addView(logo)
        column.addView(label)
        root.addView(column)
        val poll = object : Runnable {
            override fun run() {
                if (isFinishing || isDestroyed) return
                if (com.github.tvbox.osc.mobile.bootstrap.FirstDeploy.state() ==
                    com.github.tvbox.osc.mobile.bootstrap.FirstDeploy.PENDING
                ) {
                    root.postDelayed(this, 300)
                } else {
                    restartAfterFirstDeploy()
                }
            }
        }
        root.postDelayed(poll, 300)
    }

    private fun restartAfterFirstDeploy() {
        if (firstDeployRestarted) return
        firstDeployRestarted = true
        com.github.tvbox.osc.mobile.bootstrap.RestoreRestartActivity.restart(this, true)
    }

    private fun showStartupFailure(failure: StartupFailure) {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        fun label(value: String, size: Float) = TextView(this).apply { text = value; textSize = size; setTextIsSelectable(true); column.addView(this) }
        fun action(title: String, click: () -> Unit) = Button(this).apply { text = title; setOnClickListener { click() }; column.addView(this) }
        label(failure.message, 21f)
        label("失败阶段：${failure.stage}\n${failure.error.javaClass.simpleName}：${failure.reason.take(600)}", 16f)
        label("请把诊断报告发给开发者，里面包含设备、插件版本和完整异常堆栈。", 14f)
        action("分享诊断报告") { exportStartupReport(failure, null) }
        action("保存报告到文件") { saveReport.launch(failure.filename) }
        action("清除旧插件并重启") {
            android.app.AlertDialog.Builder(this).setMessage("将清除所有已安装的插件，建议先保存诊断报告。")
                .setNegativeButton("取消", null).setPositiveButton("清除并重启") { _, _ ->
                    File(noBackupFilesDir, "capabilities/plugin-v2").listFiles()?.forEach { it.deleteRecursively() }
                    File(noBackupFilesDir, "plugins").listFiles()?.filter { it.name.endsWith(".koreplugin") || it.name.endsWith(".token") }?.forEach { it.delete() }
                    // 恢复入口：清掉「已卸载」标记，重启后内嵌插件全部重新释放装回。
                    PluginPackageInstaller.clearRemovedPlugins(this)
                    android.os.Process.killProcess(android.os.Process.myPid())
                }.show()
        }
        val scroll = ScrollView(this).apply { addView(column) }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
        setContentView(scroll)
    }

    companion object {
        data class PushRequest(val id: Long, val content: String)

        private val pushSequence = AtomicLong()
        private val _pendingPush = MutableStateFlow<PushRequest?>(null)
        val pendingPush = _pendingPush.asStateFlow()

        /** 保留最新推送，等界面回到前台且接口初始化完成再消费。 */
        fun enqueuePush(content: String?) {
            val value = content?.trim().orEmpty()
            if (value.isNotEmpty()) _pendingPush.value = PushRequest(pushSequence.incrementAndGet(), value)
        }

        fun consumePush(request: PushRequest) {
            _pendingPush.compareAndSet(request, null)
        }

        /** 首次部署重启后不再重播启动视频（部署前已经播过一遍）。 */
        @Volatile var skipSplashOnce = false

        /** 每个进程只自动查一次，切后台再回来、转屏重建都不重复弹。 */
        private val appUpdateCheckedThisProcess = java.util.concurrent.atomic.AtomicBoolean(false)

        private val _externalScriptUris = MutableSharedFlow<List<Uri>>(
            replay = 1,
            extraBufferCapacity = 8,
        )
        val externalScriptUris = _externalScriptUris.asSharedFlow()
    }

    /** Compose 的虚拟详情页承接 TV 独立 DetailActivity 的 finish 语义。 */
    internal var onSpiderFinish: (() -> Boolean)? = null

    /**
     * 主题字号倍率写进资源配置，弹窗/底部面板等独立窗口也能吃到。
     *
     * 密度：core 带进来的 AutoSize（TV 端屏幕适配用）会把「当前屏宽」硬换算成 360dp，横屏启动或
     * 转屏后回到前台时整屏只剩 360dp 宽、控件放大好几倍。移动端实现
     * [me.jessyan.autosize.internal.CancelAdapt] 退出 AutoSize，密度改由 Compose 根节点按短边计算
     * （见 KoreplayTheme 的 adaptiveDensity），转屏、折叠屏展开都实时跟随。
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        // TV 首次部署中：界面插件还没挂载，先不加载，只出宿主启动页。
        if (com.github.tvbox.osc.mobile.bootstrap.FirstDeploy.isPending()) return
        if (ReleaseIntegrity.failure != null) return
        val plugin = try { MobileUiPlugins.load() } catch (error: Exception) {
            ReleaseIntegrity.rejectUi(error)
            return
        } catch (error: LinkageError) {
            ReleaseIntegrity.rejectUi(error)
            return
        } catch (error: InternalError) {
            ReleaseIntegrity.rejectUi(error)
            return
        }
        val factor = plugin?.fontScale() ?: ThemeState.config.value.fontScale.factor.also { ThemeState.appliedFontFactor = it }
        if (factor != 1f) {
            applyOverrideConfiguration(
                Configuration().apply { fontScale = newBase.resources.configuration.fontScale * factor },
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 核心组件加载失败时主题类可能拿不到，先显示原始错误和诊断，不读主题二次闪退。
        ReleaseIntegrity.startupFailure?.let {
            super.onCreate(savedInstanceState)
            showStartupFailure(it)
            return
        }
        // TV 首次部署：先播启动视频，播完切白色小启动页加部署文案，部署完重启进主页。
        // 部署中插件与偏好存储都没就绪，主题等读取全部跳过，只出宿主启动页。
        if (com.github.tvbox.osc.mobile.bootstrap.FirstDeploy.beginIfNeeded(this) &&
            com.github.tvbox.osc.mobile.bootstrap.FirstDeploy.needsSplash()
        ) {
            super.onCreate(savedInstanceState)
            showFirstDeploySplash()
            return
        }
        val themeConfig = runCatching { ThemeState.config.value }.getOrNull()
        val initialDark = ThemeState.isDarkInContext(this, themeConfig)
        val initialBarStyle = if (initialDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = initialBarStyle,
            navigationBarStyle = initialBarStyle,
        )
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra("skip_splash_once", false) == true) {
            intent.removeExtra("skip_splash_once")
            skipSplashOnce = true
        }
        // TV 版：电视/盒子锁横屏（手动设置优先）；手机不改变原有方向逻辑。
        com.github.tvbox.osc.mobile.ui.tv.TvMode.applyOrientation(this)
        // TV 保留主题启动图（标志居中），重初始化期间不先闪一整片黑/纯色。
        if (!com.github.tvbox.osc.mobile.ui.tv.TvMode.isTv(this)) {
            window.setBackgroundDrawable(ColorDrawable(ThemeState.launchBackgroundArgb(initialDark, themeConfig?.darkStyle)))
        }
        themeConfig?.let { ThemeState.syncAppNightMode(this, it.mode) }
        // Every cold launch checks the user-configured source; foreground resumes are throttled.
        // 非首帧必需的刷新/检查挪到首帧之后，冷启动先把界面挂出来。
        window.decorView.postOnAnimation {
            if (isFinishing || isDestroyed) return@postOnAnimation
            runCatching { com.github.tvbox.osc.mobile.plugins.OpenSourceStarRepository.init(this) }
            if (com.github.tvbox.osc.mobile.BuildConfig.DEBUG && intent?.getBooleanExtra("debug_skip_star_startup", false) == true) {
                com.github.tvbox.osc.mobile.plugins.OpenSourceStarRepository.dismissStartupForSession()
            }
            runCatching { pluginMarket.refresh() }
            runCatching { observeLegacyHomeUpdates() }
            checkAppUpdateOnLaunch()
        }
        if (!com.github.tvbox.osc.mobile.bootstrap.CapabilityBootstrap.hasCapability("ui")) {
            if (savedInstanceState?.getBoolean("host-manager") == true) showPluginManager(savedInstanceState.getBoolean("host-market")) else showFileBrowser()
            return
        }
        val importsScript = publishExternalScriptIntent(intent)
        if (savedInstanceState == null && !importsScript) publishExternalPushIntent(intent)
        // Compose installs its own callbacks after this one. This callback is the
        // fallback for a back press at the root screen, where finishing is valid.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                finishFromUserBack()
            }
        })
        // /media 等本地代理回调靠 AppManager.currentActivity() 找到宿主 Activity
        AppManager.getInstance().addActivity(this)
        registeredWithAppManager = true
        // 界面插件加载或挂载失败只退到插件管理页，不让宿主界面跟着崩
        uiPlugin = runCatching { MobileUiPlugins.load()?.also { it.mount(this) } }
            .onFailure { android.util.Log.e("MainActivity", "ui plugin unavailable", it) }
            .getOrNull()
        if (savedInstanceState?.getBoolean("host-manager") == true) {
            showPluginManager(savedInstanceState.getBoolean("host-market"))
        } else if (com.github.tvbox.osc.mobile.BuildConfig.DEBUG && intent?.getBooleanExtra("debug_open_market", false) == true) {
            showPluginManager(openMarket = true)
        } else if (uiPlugin == null) {
            showFileBrowser()
        }
        // 冷启动时被回调链接拉起（授权期间 App 被系统回收），扩展加载完再分发
        if (savedInstanceState == null) dispatchDeepLink(intent)
        // VPM 桌面快捷方式：原始首页 / 模块桌面入口（冷启动只处理一次）
        if (savedInstanceState == null) handleVpmShortcutIntent(intent)
    }

    /**
     * VPM 桌面入口 extras：vpm_original_home=true 临时恢复原始首页；
     * vpm_module + vpm_route 打开模块桌面路由页。处理后清掉 extra，
     * 避免 Activity 重建时重复触发。
     */
    private fun handleVpmShortcutIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra("vpm_original_home", false)) {
            intent.removeExtra("vpm_original_home")
            runCatching { VpmRuntime.requestOriginalHomeOnce() }
                .onFailure { android.util.Log.e("MainActivity", "vpm original home failed", it) }
        }
        val moduleId = intent.getStringExtra("vpm_module")?.takeIf { it.isNotBlank() }
        val route = intent.getStringExtra("vpm_route")?.takeIf { it.isNotBlank() }
        if (moduleId != null && route != null) {
            intent.removeExtra("vpm_module")
            intent.removeExtra("vpm_route")
            runCatching { VpmRuntime.openModulePage(this, moduleId, route) }
                .onFailure { android.util.Log.e("MainActivity", "vpm desktop route failed", it) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("host-manager", showingHostManager)
        outState.putBoolean("host-market", marketVisible.value)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleVpmShortcutIntent(intent)
        if (dispatchDeepLink(intent)) return
        val importsScript = publishExternalScriptIntent(intent)
        if (!importsScript) publishExternalPushIntent(intent)
    }

    /** 已验证的 HTTPS 授权链接先转为内部路由，再交给登记了该 host 的扩展。 */
    private fun dispatchDeepLink(intent: Intent?): Boolean {
        val raw = intent?.dataString ?: return false
        if (intent.action != Intent.ACTION_VIEW) return false
        val route = com.github.tvbox.osc.mobile.security.OAuthCallbackLinks.route(
            raw, com.github.tvbox.osc.mobile.extension.deepLinkScheme(this),
        ) ?: return false
        val uri = Uri.parse(route)
        val handled = runCatching { com.github.tvbox.osc.mobile.extension.MobileExtensions.registry.dispatchDeepLink(uri) }
            .getOrDefault(false)
        if (!handled) android.util.Log.w("MainActivity", "no handler for deep link host=${uri.host}")
        return true
    }

    private fun publishExternalPushIntent(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_SEND -> {
                if (intent.type?.substringBefore(';') == "text/plain") {
                    val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
                        ?.takeIf { it.isNotBlank() }
                        ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
                    enqueuePush(text)
                }
            }
            Intent.ACTION_VIEW -> {
                if (intent.data?.scheme.equals("push", ignoreCase = true)) enqueuePush(intent.dataString)
            }
            com.github.tvbox.osc.event.Actions.PUSH -> enqueuePush(intent.getStringExtra("url"))
        }
    }


    /** 打开 App 后后台查一次正式版；有新版才弹框，稍后下次冷启动再提醒。 */
    private fun checkAppUpdateOnLaunch() {
        if (com.github.tvbox.osc.mobile.BuildConfig.DEBUG) return
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (appUpdateCheckedThisProcess.get()) return@repeatOnLifecycle
                // 先让打开 3 秒后的强制刷新跑完并落稳，再查更新，避免弹窗和刷新撞在一起。
                delay(12000)
                if (!appUpdateCheckedThisProcess.compareAndSet(false, true)) return@repeatOnLifecycle
                val release = runCatching { AppUpdate.check() }.getOrNull() ?: return@repeatOnLifecycle
                if (isFinishing || isDestroyed || appUpdateDialog?.isShowing == true) return@repeatOnLifecycle
                if (!AppUpdate.shouldAutoPrompt(this@MainActivity, release)) return@repeatOnLifecycle
                showAppUpdateDialog(release)
            }
        }
    }

    private fun showAppUpdateDialog(release: AppUpdate.Release) {
        val currentVersion = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        }.getOrDefault("")
        val newVersionLabel = if (release.version.isNotBlank()) "v${release.version}" else "build ${release.build}"
        val notes = release.notes
            .replace(Regex("(?m)^#{1,6}\\s*"), "")
            .replace(Regex("\\[([^]]+)]\\([^)]+\\)"), "$1")
            .replace("**", "")
            .trim()
            .take(1200)
            .ifBlank { "修复已知问题并提升稳定性。" }
        val message = buildString {
            if (currentVersion.isNotBlank()) append("当前版本 v").append(currentVersion).append("\\n")
            append("新版本 ").append(newVersionLabel)
            if (release.version.isNotBlank()) append("（build ").append(release.build).append("）")
            append("\\n\\n").append(notes)
        }
        var downloading = false
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("发现新版本 $newVersionLabel")
            .setMessage(message)
            .setPositiveButton("立即更新", null)
            .setNegativeButton("稍后", null)
            .setNeutralButton("不再提醒此版本") { _, _ -> AppUpdate.ignoreBuild(this, release) }
            .setOnDismissListener { if (appUpdateDialog === it) appUpdateDialog = null }
            .create()
        appUpdateDialog = dialog
        dialog.show()
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (downloading) return@setOnClickListener
            downloading = true
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).isEnabled = false
            dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).isEnabled = false
            dialog.setMessage(message + "\\n\\n准备下载...")
            lifecycleScope.launch {
                runCatching {
                    AppUpdate.downloadAndInstall(this@MainActivity, release) { progress ->
                        if (dialog.isShowing) dialog.setMessage(message + "\\n\\n" + progress)
                    }
                }.onSuccess {
                    if (dialog.isShowing) dialog.dismiss()
                }.onFailure {
                    downloading = false
                    if (dialog.isShowing) {
                        dialog.setMessage(message + "\\n\\n下载失败，请检查网络后重试。")
                        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).apply {
                            text = "重试更新"
                            isEnabled = true
                        }
                        dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).isEnabled = true
                    }
                }
            }
        }
    }

    private fun showPluginManager(openMarket: Boolean = false) {
        legacyHomeUpdateDialog?.dismiss()
        legacyHomeUpdateDialog = null
        showingHostManager = true
        vpmVisible.value = false
        marketVisible.value = openMarket
        pluginManager.refresh()
        pluginMarket.refreshInstalled()
        pluginMarket.refreshIfStale()
        if (uiPlugin != null) {
            _pluginManagerVisible.value = true
            return
        }
        setContent {
            val config by ThemeState.config.collectAsStateWithLifecycle()
            val dark = config.isDark()
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            KoreplayTheme(config) {
                PluginToolsContent()
            }
        }
    }

    private fun showFileBrowser() {
        showingHostManager = false
        marketVisible.value = false
        setContent {
            val state by fileBrowser.state.collectAsStateWithLifecycle()
            val market by pluginMarket.state.collectAsStateWithLifecycle()
            val config by ThemeState.config.collectAsStateWithLifecycle()
            val dark = config.isDark()
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(Color.TRANSPARENT)
                    else SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            KoreplayTheme(config) {
                val starState = com.github.tvbox.osc.mobile.plugins.rememberOpenSourceStarState()
                com.github.tvbox.osc.mobile.plugins.OpenSourceStarStartupDialog(
                    state = starState,
                    onStar = {
                        com.github.tvbox.osc.mobile.plugins.OpenSourceStarRepository.dismissStartupForSession()
                        com.github.tvbox.osc.mobile.plugins.openOpenSourceStarRepo(this@MainActivity)
                    },
                    onDismissOnce = { com.github.tvbox.osc.mobile.plugins.OpenSourceStarRepository.dismissStartupForSession() },
                    onNeverRemind = { com.github.tvbox.osc.mobile.plugins.OpenSourceStarRepository.dismissStartupForever(this@MainActivity) },
                )
                Column(Modifier.fillMaxSize(), horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                if (market.homeUpdates.isNotEmpty()) {
                    PluginUpdateNotice(
                        names = market.homeUpdates.map { it.name }, onOpenMarket = ::openPluginMarket,
                        onDismiss = ::dismissHomeUpdates, onIgnoreVersions = ::ignoreHomeUpdates,
                        onDisableNotices = { setHomeUpdateNoticesEnabled(false) },
                        modifier = Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                Box(Modifier.weight(1f)) {
                FileBrowserScreen(
                    state = state,
                    onChooseFolder = { folderPicker.launch(null) },
                    onUp = { fileBrowser.up() },
                    onJump = fileBrowser::jumpTo,
                    onRefresh = fileBrowser::refresh,
                    onOpen = { file -> if (file.directory) fileBrowser.enter(file) else openLocalFile(file) },
                    onCreateFolder = fileBrowser::createFolder,
                    onDismissMessage = { fileBrowser.report(null) },
                    onOpenExtensions = ::openPluginManager,
                    onExit = ::finishFromUserBack,
                )
                }
                }
            }
        }
    }

    private fun openLocalFile(file: BrowserFile) {
        if (file.name.endsWith(".koreplugin", ignoreCase = true)) {
            confirmPluginInstall(listOf(file.uri))
            return
        }
        try {
            val view = Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // Exclude this host's script/plugin import filters from ordinary file opening.
            @Suppress("DEPRECATION")
            val targets = packageManager.queryIntentActivities(view, 0)
                .filter { it.activityInfo.packageName != packageName }
                .map { info -> Intent(view).setClassName(info.activityInfo.packageName, info.activityInfo.name) }
            if (targets.isEmpty()) fileBrowser.report("没有找到可打开此类文件的应用")
            else startActivity(Intent.createChooser(targets.first(), "打开文件").apply {
                putExtra(Intent.EXTRA_INITIAL_INTENTS, targets.drop(1).toTypedArray())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (error: Exception) {
            fileBrowser.report("无法打开文件，请检查文件访问权限")
        }
    }

    internal fun openPluginManager() {
        showPluginManager()
    }

    /** VPM host.modules 入口：插件管理器直接落到扩展模块（VPM）页。 */
    internal fun openVpmModules() {
        showPluginManager()
        vpmVisible.value = true
    }

    internal fun openPluginMarket() {
        if (pluginManager.state.value.busy) {
            Toast.makeText(this, "请等待当前插件操作完成，或先取消下载", Toast.LENGTH_SHORT).show()
            return
        }
        pluginManager.dismissMessage()
        showPluginManager(openMarket = true)
    }

    /** New UI plugins render a dismissible notice in their home. Older UI plugins use the host fallback. */
    @androidx.annotation.Keep
    internal fun registerHomeUpdateUi() {
        homeUpdateUiRegistered = true
        legacyHomeUpdateDialog?.dismiss()
        legacyHomeUpdateDialog = null
    }

    internal fun dismissHomeUpdates() = pluginMarket.dismissHomeUpdates()
    internal fun ignoreHomeUpdates() = pluginMarket.ignoreHomeUpdates()
    internal fun setHomeUpdateNoticesEnabled(enabled: Boolean) = pluginMarket.setHomeUpdateNoticesEnabled(enabled)

    private fun observeLegacyHomeUpdates() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                pluginMarket.state.collectLatest { market ->
                    if (market.homeUpdates.isEmpty()) {
                        legacyHomeUpdateDialog?.dismiss()
                        legacyHomeUpdateDialog = null
                        return@collectLatest
                    }
                    // Allow a newly mounted UI to register its own home notice before using the fallback.
                    delay(750)
                    if (homeUpdateUiRegistered || uiPlugin == null || showingHostManager || isFinishing || legacyHomeUpdateDialog != null) return@collectLatest
                    legacyHomeUpdateDialog = android.app.AlertDialog.Builder(this@MainActivity)
                        .setTitle("${market.homeUpdates.size} 项更新可用")
                        .setMessage(market.homeUpdates.joinToString("\n") { "${it.name}  ${it.installedVersion} → ${it.latestVersion}" })
                        .setPositiveButton("前往插件市场") { _, _ -> dismissHomeUpdates(); openPluginMarket() }
                        .setNegativeButton("忽略这些版本") { _, _ -> ignoreHomeUpdates() }
                        .setNeutralButton("不再在首页提示") { _, _ -> setHomeUpdateNoticesEnabled(false) }
                        .setOnCancelListener { dismissHomeUpdates() }
                        .create().also { it.show() }
                }
            }
        }
    }

    /** Owned by the host so the market also works before a UI plugin is installed. */
    @Composable
    internal fun PluginToolsContent() {
        val market by pluginMarket.state.collectAsStateWithLifecycle()
        val manager by pluginManager.state.collectAsStateWithLifecycle()
        val showMarket by marketVisible.collectAsStateWithLifecycle()
        val showVpm by vpmVisible.collectAsStateWithLifecycle()
        LaunchedEffect(market.operation, market.installedVersions) {
            if (!market.busy) pluginManager.refresh()
        }
        LaunchedEffect(manager.operation, manager.installed) {
            if (!manager.busy) pluginMarket.refreshInstalled()
        }
        if (showVpm) {
            com.github.tvbox.osc.mobile.plugins.vpm.VpmManagerScreen(
                onBack = { vpmVisible.value = false },
            )
        } else if (showMarket) {
            PluginMarketScreen(
                state = market,
                onBack = { marketVisible.value = false; pluginManager.refresh() },
                onSaveSource = pluginMarket::saveSource,
                onRefresh = pluginMarket::refresh,
                onInstall = pluginMarket::install,
                onCancel = pluginMarket::cancel,
                onDismissMessage = pluginMarket::dismissMessage,
                onResumeApkInstall = pluginMarket::resumeApkInstall,
                onHomeUpdateNoticesChange = pluginMarket::setHomeUpdateNoticesEnabled,
                onClose = ::closePluginManagerProcess,
                onDismissResult = pluginMarket::dismissInstallResult,
                onRetryInstall = pluginMarket::retryLastInstall,
            )
        } else {
            val combined = manager.copy(
                restartRequired = manager.restartRequired || market.restartRequired,
            )
            val managerState = if (market.busy) combined.copy(
                operation = if (market.operation == com.github.tvbox.osc.mobile.plugins.market.MarketOperation.DOWNLOADING ||
                    market.operation == com.github.tvbox.osc.mobile.plugins.market.MarketOperation.VERIFYING
                ) {
                    com.github.tvbox.osc.mobile.plugins.manager.PluginOperation.DOWNLOADING
                } else {
                    com.github.tvbox.osc.mobile.plugins.manager.PluginOperation.INSTALLING
                },
                progress = if (market.operation == com.github.tvbox.osc.mobile.plugins.market.MarketOperation.DOWNLOADING)
                    market.progress?.let { com.github.tvbox.osc.mobile.plugins.manager.PluginDownloadProgress(it.received, it.total) } else null,
            ) else combined
            PluginManagerScreen(
                state = managerState, canReturn = true, onBack = ::closePluginManager,
                onChooseFile = ::choosePluginFiles, onDownload = ::downloadPlugin,
                onCancel = ::cancelPluginDownload, onRemove = ::removePlugin,
                onDismissMessage = ::dismissPluginMessage, onClose = ::closePluginManagerProcess,
                availableUpdates = market.updates.associate { it.entryId to it.latestVersion },
                onOpenMarket = ::openPluginMarket,
                onOpenVpmModules = { vpmVisible.value = true },
            )
        }
    }

    internal fun closePluginManager() {
        marketVisible.value = false
        vpmVisible.value = false
        if (uiPlugin != null) {
            showingHostManager = false
            _pluginManagerVisible.value = false
        } else {
            showFileBrowser()
        }
    }

    internal fun choosePluginFiles() {
        pluginPicker.launch(arrayOf("application/vnd.koreplay.plugin", "application/octet-stream", "*/*"))
    }

    internal fun downloadPlugin(address: String) = pluginManager.download(address)

    internal fun cancelPluginDownload() {
        if (pluginMarket.state.value.busy) pluginMarket.cancel() else pluginManager.cancelDownload()
    }

    internal fun removePlugin(id: String) = pluginManager.remove(id)

    internal fun dismissPluginMessage() {
        pluginManager.dismissMessage()
        pluginMarket.dismissMessage()
    }

    internal fun closePluginManagerProcess() {
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    /** 插件安装一律经用户确认，外部应用不能替用户把插件塞进本体。 */
    private fun confirmPluginInstall(uris: List<Uri>) {
        val names = uris.map { pluginDisplayName(it) }
        val message = if (names.size == 1) "确认安装 ${names.first()}？\n插件会获得与本软件相同的运行权限。"
        else "确认安装 ${names.joinToString("、")}？\n插件会获得与本软件相同的运行权限。"
        android.app.AlertDialog.Builder(this)
            .setTitle("安装插件")
            .setMessage(message)
            .setNegativeButton("取消", null)
            .setPositiveButton("安装") { _, _ ->
                showPluginManager()
                if (uris.size == 1) pluginManager.install(uris.first()) else pluginManager.installAll(uris)
            }
            .show()
    }

    private fun pluginDisplayName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "所选插件"

    private fun publishExternalScriptIntent(intent: Intent): Boolean {
        val uris = ArrayList<Uri>()
        val scriptMime = intent.type?.lowercase()?.let {
            it == "text/x-python" || it == "text/javascript" ||
                it == "application/javascript" || it == "application/x-javascript"
        } == true
        intent.data?.let { if (scriptMime || isScriptUri(it)) uris += it }
        val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (stream != null && (scriptMime || isScriptUri(stream))) uris += stream
        val clipData: ClipData? = intent.clipData
        if (clipData != null) {
            for (index in 0 until clipData.itemCount) {
                clipData.getItemAt(index).uri?.let { if (scriptMime || isScriptUri(it)) uris += it }
            }
        }
        if (uris.isNotEmpty()) _externalScriptUris.tryEmit(uris.distinct())
        return uris.isNotEmpty()
    }

    private fun isScriptUri(uri: Uri): Boolean {
        val path = uri.path.orEmpty().lowercase()
        return path.endsWith(".py") || path.endsWith(".js")
    }

    /** 自动画中画（Android 12 以下）：回桌面、切应用时进入小窗 */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        uiPlugin?.onUserLeave(this)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        uiPlugin?.onPictureInPicture(isInPictureInPictureMode)
    }

    override fun onDestroy() {
        // 用户退出后进程常驻电视内存，再打开算新一次打开：3 秒强制刷新要重新生效
        if (isFinishing) {
            com.github.tvbox.osc.mobile.data.HomeViewModel.coldStartForceRefreshDone = false
        }
        legacyHomeUpdateDialog?.dismiss()
        legacyHomeUpdateDialog = null
        appUpdateDialog?.dismiss()
        appUpdateDialog = null
        onSpiderFinish = null
        uiPlugin?.unmount(this)
        uiPlugin = null
        if (registeredWithAppManager) AppManager.getInstance().finishActivity(this)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        // Both view models load their own inventories on creation. Avoid a second scan during
        // launch and leave the manager uninitialized until it is actually shown.
        if (firstResume) {
            firstResume = false
            return
        }
        if (ReleaseIntegrity.startupFailure == null) {
            pluginMarket.refreshInstalled()
            pluginMarket.refreshIfStale()
            if (showingHostManager) pluginManager.refresh()
        }
    }

    /** 配置类 spider 会先关闭详情宿主，再在首页显示弹窗。 */
    override fun finish() {
        if (ReleaseIntegrity.startupFailure != null) {
            super.finish()
            return
        }
        runOnUiThread {
            if (onSpiderFinish?.invoke() == true) {
                android.util.Log.i("MobileVodClick", "finish=consumed-by-virtual-detail")
            } else {
                // 唯一 Activity 不能像 TV 的独立 DetailActivity 那样直接销毁。
                android.util.Log.w("MainActivity", "Blocked unexpected finish() call without virtual detail")
            }
        }
    }

    internal fun finishFromUserBack() {
        super.finish()
    }

    override fun getMediaInfo(): JsonObject = runCatching {
        val info = JsonObject()
        val vodInfo = App.getInstance().vodInfo
        info.addProperty("state", 3)
        info.addProperty("title", vodInfo?.name.orEmpty())
        val series = vodInfo?.seriesMap?.get(vodInfo.playFlag)
            ?.firstOrNull { it.selected }
            ?: vodInfo?.seriesMap?.values?.firstOrNull()?.firstOrNull()
        info.addProperty("artist", series?.name.orEmpty())
        info.addProperty("artwork", vodInfo?.pic.orEmpty())
        info
    }.getOrDefault(JsonObject())
}
