package com.github.tvbox.osc.mobile.ui.detail

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fongmi.vodplus.module.detail.DetailHost
import com.fongmi.vodplus.module.detail.DetailSlot
import com.fongmi.vodplus.module.player.PlayerLayout
import com.fongmi.vodplus.module.player.PlayerSurface
import com.fongmi.vodplus.module.slot.SlotHost
import com.fongmi.vodplus.module.slot.SlotInfo
import com.github.tvbox.osc.mobile.data.DetailUiState
import com.github.tvbox.osc.mobile.plugins.vpm.VpmDetailContent
import com.github.tvbox.osc.mobile.plugins.vpm.VpmRuntime
import com.github.tvbox.osc.mobile.ui.player.PlayerSession
import java.util.function.Consumer
import org.json.JSONArray
import org.json.JSONObject

/**
 * VPM 详情插槽的 UI 层落点与 DetailHost 实现。
 *
 * 宿主 API 以 VPM 2b 规格为准（plugins.vpm 包，宿主路并行实现）：
 * - [VpmRuntime.slotSession] 提供 SlotHost 会话，标准位置按位置挂载、
 *   comment.actions 按 list+open 渲染按钮行；
 * - [VpmRuntime.createDetailPage] 创建 detail.content 整页内容；
 * - 模块 View 任何异常都在这里隔离，绝不拖垮原生详情页；
 * - selection/media 快照只含展示字段与线路/集名，不含播放地址与凭据。
 */

/** 详情页回给模块的受控动作，由 DetailScreen 每帧刷新到控制器。 */
internal class VpmDetailActions(
    val onSelectSource: (Int) -> Unit = {},
    val onPlayEpisode: (Int) -> Unit = {},
    val onNext: () -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onToggleFavorite: () -> Unit = {},
    val isFavorite: () -> Boolean = { false },
    val setFullscreen: (Boolean) -> Unit = {},
    val isFullscreen: () -> Boolean = { false },
    val isPip: () -> Boolean = { false },
)

internal fun Context.vpmActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

internal fun vpmLog(message: String, error: Throwable? = null) {
    android.util.Log.e("VpmDetailSlots", message, error)
    runCatching { VpmRuntime.log("host-ui", "$message${error?.let { ": ${it.javaClass.simpleName}" } ?: ""}") }
}

/**
 * 媒体快照：site/id/title/poster/year/type/director/actors/description/
 * doubanId（宿主无此字段，恒空）/lines（线路名 + 集名）。
 * 明确不含 Episode.url 等播放地址。
 */
internal fun vpmMediaSnapshot(state: DetailUiState): JSONObject {
    val info = state.effectiveInfo ?: state.info
    val lines = JSONArray()
    state.sources.forEach { source ->
        val episodes = JSONArray()
        source.episodes.forEach { episodes.put(it.name) }
        lines.put(JSONObject().put("name", source.flag).put("episodes", episodes))
    }
    return JSONObject()
        .put("site", info?.sourceKey.orEmpty())
        .put("id", info?.id.orEmpty())
        .put("title", info?.name.orEmpty())
        .put("poster", info?.pic.orEmpty())
        .put("year", info?.year?.takeIf { it > 0 }?.toString().orEmpty())
        .put("type", info?.type.orEmpty())
        .put("director", info?.director.orEmpty())
        .put("actors", info?.actor.orEmpty())
        .put("description", stripHtml(info?.content.orEmpty()))
        .put("doubanId", "")
        .put("lines", lines)
}

/**
 * 一部影片一个控制器：持有 DetailHost、插槽会话与播放器布局状态。
 * state/session/actions 由 DetailScreen 经 SideEffect 刷新，
 * 模块回调读到的始终是当前详情的真实状态。
 */
internal class VpmDetailController(
    val site: String,
    val mediaId: String,
) : DetailHost {

    var state: DetailUiState? = null
    var session: PlayerSession? = null
    var activity: Activity? = null
    var actions: VpmDetailActions = VpmDetailActions()

    /** detail.content 提供方模块 id（slots() 防递归路径用），无则空。 */
    var contentModuleId: String = ""

    /** 皮肤是否已取走 descriptionHeader 容器（取走后宿主不再在内容上方重复挂评论行）。 */
    var headerRequested by mutableStateOf(false)
        private set

    private var nativeSession: SlotHost? = null
    private var skinSession: SlotHost? = null
    private var headerContainer: FrameLayout? = null
    private var headerBinding: SlotHost.Binding? = null
    private var closed = false

    // ---- PlayerSurface 状态 ----
    var surfaceLayout by mutableStateOf<PlayerLayout?>(null)
        private set
    private val viewportListeners = LinkedHashSet<Consumer<PlayerSurface.Viewport>>()
    private var viewportWidth = 0
    private var viewportHeight = 0
    private var viewportScrollY = 0
    private var viewportFullscreen = false

    private val surface = object : PlayerSurface {
        override fun available(): Boolean = !closed

        override fun apply(layout: PlayerLayout): Boolean {
            if (closed) return false
            surfaceLayout = layout
            return true
        }

        override fun reset() {
            surfaceLayout = null
        }

        override fun observe(listener: Consumer<PlayerSurface.Viewport>): AutoCloseable {
            viewportListeners += listener
            runCatching { listener.accept(currentViewport()) }
            return AutoCloseable { viewportListeners -= listener }
        }
    }

    private fun currentViewport() = PlayerSurface.Viewport(
        viewportWidth, viewportHeight, viewportScrollY, viewportFullscreen,
    )

    /** 只更新滚动/全屏分量（尺寸沿用上次布局通知）。 */
    fun notifyViewportState(scrollY: Int, fullscreen: Boolean) {
        notifyViewport(viewportWidth, viewportHeight, scrollY, fullscreen)
    }

    /** DetailScreen 布局/滚动/全屏变化时调用，通知 observe 订阅者。 */
    fun notifyViewport(width: Int, height: Int, scrollY: Int, fullscreen: Boolean) {
        if (width == viewportWidth && height == viewportHeight &&
            scrollY == viewportScrollY && fullscreen == viewportFullscreen
        ) return
        viewportWidth = width
        viewportHeight = height
        viewportScrollY = scrollY
        viewportFullscreen = fullscreen
        if (viewportListeners.isEmpty()) return
        val viewport = currentViewport()
        viewportListeners.toList().forEach { listener ->
            runCatching { listener.accept(viewport) }
                .onFailure { vpmLog("playerSurface observe callback failed", it) }
        }
    }

    // ---- 插槽会话 ----

    /** 原生落点会话：路径只含 host:detail，皮肤自身声明的其它插槽照常出现。 */
    fun nativeSlots(): SlotHost? {
        if (closed) return null
        nativeSession?.let { return it }
        val host = activity ?: return null
        val current = state ?: return null
        val created = runCatching {
            VpmRuntime.slotSession(host, vpmMediaSnapshot(current), this, setOf("host:detail"))
        }.onFailure { vpmLog("slotSession create failed", it) }.getOrNull()
        nativeSession = created
        return created
    }

    fun close() {
        if (closed) return
        closed = true
        surfaceLayout = null
        viewportListeners.clear()
        runCatching { headerBinding?.close() }
        headerBinding = null
        runCatching { nativeSession?.close() }
            .onFailure { vpmLog("native slot session close failed", it) }
        runCatching { skinSession?.close() }
            .onFailure { vpmLog("skin slot session close failed", it) }
        nativeSession = null
        skinSession = null
        headerContainer = null
    }

    // ---- DetailHost ----

    override fun media(): JSONObject {
        val current = state ?: return JSONObject()
            .put("site", site).put("id", mediaId)
        return vpmMediaSnapshot(current)
    }

    override fun playback(): JSONObject {
        val current = state
        val player = session
        return JSONObject()
            .put("line", current?.let {
                if (it.playingSourceIndex >= 0) it.playingSourceIndex else it.sourceIndex
            } ?: 0)
            .put("episode", current?.let {
                if (it.playingEpisodeIndex >= 0) it.playingEpisodeIndex else it.episodeIndex
            } ?: -1)
            .put("position", player?.position ?: 0L)
            .put("duration", player?.duration ?: 0L)
            .put("buffered", player?.buffered ?: 0)
            .put("speed", (player?.speed ?: 1f).toDouble())
            .put("playing", player?.playing ?: false)
            .put("player", if ((player?.engine ?: 2) == 1) "ijk" else "media3")
            .put("width", viewportWidth)
            .put("height", viewportHeight)
            .put("fullscreen", actions.isFullscreen() || actions.isPip())
    }

    override fun descriptionHeader(): View? {
        if (closed) return null
        val host = activity ?: return null
        headerRequested = true
        headerContainer?.let { return it }
        val container = FrameLayout(host)
        // 宿主在简介区挂载 comment.actions 行：按钮行直接填进皮肤给的容器。
        val row = createCommentActionsView(host, this)
        container.addView(
            row.view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        headerBinding = row.binding
        headerContainer = container
        return container
    }

    override fun slots(): SlotHost? {
        if (closed) return null
        skinSession?.let { return it }
        val host = activity ?: return null
        // 防递归：祖先路径含 host:detail 与 detail.content 提供方自身。
        val path = buildSet {
            add("host:detail")
            if (contentModuleId.isNotBlank()) add(contentModuleId)
        }
        val created = runCatching {
            VpmRuntime.slotSession(host, media(), this, path)
        }.onFailure { vpmLog("skin slotSession create failed", it) }.getOrNull()
        skinSession = created
        return created
    }

    override fun playerSurface(): PlayerSurface = surface

    override fun selectEpisode(line: Int, episode: Int) {
        if (closed) return
        runCatching {
            val current = state ?: return
            if (line in current.sources.indices && line != current.sourceIndex) {
                actions.onSelectSource(line)
            }
            val episodes = (state ?: current).sources
                .getOrNull(line)?.episodes.orEmpty()
            if (episode in episodes.indices) actions.onPlayEpisode(episode)
        }.onFailure { vpmLog("selectEpisode failed", it) }
    }

    override fun control(action: String, value: Long) {
        if (closed) return
        runCatching {
            val player = session
            when (action) {
                "play" -> player?.play()
                "pause" -> player?.pause()
                // stop 只停播回零，不释放会话（详情页仍持有播放器）。
                "stop" -> {
                    player?.pause()
                    player?.seekTo(0L)
                }
                "seek" -> player?.seekTo(value)
                // speed 以 100 表示一倍速。
                "speed" -> if (value > 0) player?.updateSpeed(value / 100f)
                "fullscreen" -> actions.setFullscreen(value != 0L)
                "inline" -> actions.setFullscreen(false)
                "next" -> actions.onNext()
                "previous" -> actions.onPrevious()
                // favorite 按目标状态解释：与当前收藏态不一致才切换。
                "favorite" -> if ((value != 0L) != actions.isFavorite()) {
                    actions.onToggleFavorite()
                }
                else -> Unit
            }
        }.onFailure { vpmLog("control($action) failed", it) }
    }
}

/** comment.actions 行的 View 与其刷新绑定，关闭时一并释放内嵌挂载。 */
internal class VpmCommentRow(val view: View, val binding: SlotHost.Binding)

/**
 * comment.actions 按钮行（原生 View 版，供 Compose 落点与
 * descriptionHeader 容器共用）：
 * - 支持 sheet/page 的入口渲染为按钮，点击经会话 open；
 * - 只有 inline 的入口直接内嵌挂载在按钮行下方；
 * - 无入口时整行零高度，不留白；
 * - 模块启停经 onChanged 自动刷新，异常隔离。
 */
internal fun createCommentActionsView(
    context: Context,
    controller: VpmDetailController,
): VpmCommentRow {
    val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    val inlineBindings = mutableListOf<SlotHost.Binding>()
    var changedBinding: SlotHost.Binding? = null

    fun rebuild() {
        inlineBindings.forEach { runCatching { it.close() } }
        inlineBindings.clear()
        root.removeAllViews()
        val slots = controller.nativeSlots() ?: return
        val items = runCatching { slots.list(DetailSlot.COMMENT_ACTIONS) }
            .onFailure { vpmLog("comment.actions list failed", it) }
            .getOrDefault(emptyList())
        if (items.isEmpty()) return

        val buttons = items.filter { it.supports(SlotInfo.SHEET) || it.supports(SlotInfo.PAGE) }
        if (buttons.isNotEmpty()) {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            buttons.forEach { info ->
                val button = Button(context).apply {
                    text = info.title.ifBlank { info.moduleName }
                    setAllCaps(false)
                    setOnClickListener {
                        runCatching {
                            val mode = if (info.supports(SlotInfo.SHEET)) {
                                SlotInfo.SHEET
                            } else {
                                SlotInfo.PAGE
                            }
                            slots.open(info, mode)
                        }.onFailure { vpmLog("comment.actions open failed", it) }
                    }
                }
                row.addView(
                    button,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
            root.addView(
                HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(row)
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        items.filter {
            !it.supports(SlotInfo.SHEET) && !it.supports(SlotInfo.PAGE) &&
                it.supports(SlotInfo.INLINE)
        }.forEach { info ->
            val container = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }
            root.addView(
                container,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            runCatching { slots.mount(info, container) }
                .onSuccess { inlineBindings += it }
                .onFailure { vpmLog("comment.actions inline mount failed", it) }
        }
    }

    rebuild()
    controller.nativeSlots()?.let { slots ->
        changedBinding = runCatching { slots.onChanged { rebuild() } }
            .onFailure { vpmLog("comment.actions onChanged failed", it) }
            .getOrNull()
    }
    val binding = object : SlotHost.Binding {
        override fun close() {
            runCatching { changedBinding?.close() }
            inlineBindings.forEach { runCatching { it.close() } }
            inlineBindings.clear()
            root.removeAllViews()
        }
    }
    return VpmCommentRow(root, binding)
}

/**
 * 按位置挂载插槽（内嵌呈现）：空时零高度。
 * 会话内部跟随模块启停刷新；离开组合关闭绑定并摘除模块 View。
 */
@Composable
internal fun VpmSlotMount(
    controller: VpmDetailController,
    position: String,
    modifier: Modifier = Modifier,
) {
    key(controller, position) {
        var binding by remember { mutableStateOf<SlotHost.Binding?>(null) }
        AndroidView(
            modifier = modifier.fillMaxWidth(),
            factory = { context ->
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    runCatching {
                        controller.nativeSlots()?.mount(position, this)
                    }.onSuccess { binding = it }
                        .onFailure { vpmLog("slot mount $position failed", it) }
                }
            },
        )
        DisposableEffect(controller, position) {
            onDispose {
                runCatching { binding?.close() }
                binding = null
            }
        }
    }
}

/** 挂载单个插槽声明（相关推荐等额外页签点击后才组合到这里）。 */
@Composable
internal fun VpmSlotItemMount(
    controller: VpmDetailController,
    info: SlotInfo,
    modifier: Modifier = Modifier,
) {
    key(controller, info.moduleId, info.position, info.route) {
        var binding by remember { mutableStateOf<SlotHost.Binding?>(null) }
        AndroidView(
            modifier = modifier.fillMaxWidth(),
            factory = { context ->
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                    runCatching {
                        controller.nativeSlots()?.mount(info, this)
                    }.onSuccess { binding = it }
                        .onFailure { vpmLog("slot item mount ${info.position} failed", it) }
                }
            },
        )
        DisposableEffect(controller, info.moduleId, info.position, info.route) {
            onDispose {
                runCatching { binding?.close() }
                binding = null
            }
        }
    }
}

/** comment.actions 落点（Compose 版）：无入口零高度。 */
@Composable
internal fun VpmCommentActions(
    controller: VpmDetailController,
    modifier: Modifier = Modifier,
) {
    key(controller) {
        var row by remember { mutableStateOf<VpmCommentRow?>(null) }
        AndroidView(
            modifier = modifier.fillMaxWidth(),
            factory = { context ->
                runCatching { createCommentActionsView(context, controller) }
                    .onFailure { vpmLog("comment.actions view create failed", it) }
                    .getOrNull()
                    ?.also { row = it }
                    ?.view
                    ?: FrameLayout(context)
            },
        )
        DisposableEffect(controller) {
            onDispose {
                runCatching { row?.binding?.close() }
                row = null
            }
        }
    }
}

/**
 * detail.content 整页内容：宿主创建失败（返回 null 或抛错）时回调
 * [onFailed]，调用方回退原生简介页签。页面生命周期由返回 View 的
 * attach/detach 管理（宿主层约定），这里只负责挂载与摘除。
 */
@Composable
internal fun VpmDetailContent(
    controller: VpmDetailController,
    spec: VpmDetailContent,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier,
) {
    key(controller, spec.moduleId, spec.route) {
        AndroidView(
            modifier = modifier.fillMaxWidth(),
            factory = { context ->
                val host = context.vpmActivity() ?: controller.activity
                val view = if (host == null) {
                    null
                } else {
                    runCatching { VpmRuntime.createDetailPage(spec, controller, host) }
                        .onFailure { vpmLog("detail.content create failed", it) }
                        .getOrNull()
                }
                if (view == null) {
                    // factory 在组合应用阶段执行，延后一帧再回退避免重组期写状态。
                    android.os.Handler(android.os.Looper.getMainLooper()).post { onFailed() }
                    FrameLayout(context)
                } else {
                    view
                }
            },
        )
    }
}

/**
 * PlayerSurface 布局 → PlayerHost Modifier。
 * 返回 null 表示沿用宿主默认布局（inline 且无自定义尺寸/隐藏）。
 * 全屏/画中画由调用方优先处理，不走这里。
 *
 * 取舍：SurfaceView 独立图层不保证被 Compose clip 裁圆角，
 * backdrop 纯色底用于遮住四角（与 SDK 说明一致）；
 * visible=false 只隐藏画面（alpha 0），不发播放命令。
 */
@Composable
internal fun BoxScope.vpmPlayerModifier(
    layout: PlayerLayout?,
    statusTop: Dp,
    startInset: Dp,
    endInset: Dp,
    containerWidthDp: Int,
): Modifier? {
    // 动画状态无条件调用，避免布局出现/消失时组合槽位错位；
    // 是否沿用宿主默认布局在动画状态之后再判定。
    val mode = layout?.mode ?: PlayerLayout.Mode.INLINE
    val layoutWidth = layout?.width ?: 0
    val layoutHeight = layout?.height ?: 0
    val targetWidth: Dp = when {
        layoutWidth > 0 -> layoutWidth.dp
        mode == PlayerLayout.Mode.FLOATING -> 240.dp
        mode == PlayerLayout.Mode.LEFT || mode == PlayerLayout.Mode.RIGHT -> 360.dp
        else -> containerWidthDp.dp
    }
    val targetHeight: Dp = if (layoutHeight > 0) {
        layoutHeight.dp
    } else {
        targetWidth * 9f / 16f
    }
    val duration = (layout?.duration ?: 0).coerceIn(0, 2000)
    val animWidth by animateDpAsState(targetWidth, tween(duration), label = "vpmPlayerWidth")
    val animHeight by animateDpAsState(targetHeight, tween(duration), label = "vpmPlayerHeight")

    val anchor = layout?.anchor ?: PlayerLayout.Anchor.TOP_LEFT
    val layoutX = layout?.x ?: 0
    val layoutY = layout?.y ?: 0
    val alignment: Alignment
    val targetOffsetX: Dp
    val targetOffsetY: Dp
    when (mode) {
        PlayerLayout.Mode.FLOATING -> {
            alignment = when (anchor) {
                PlayerLayout.Anchor.TOP_LEFT -> Alignment.TopStart
                PlayerLayout.Anchor.TOP_RIGHT -> Alignment.TopEnd
                PlayerLayout.Anchor.BOTTOM_LEFT -> Alignment.BottomStart
                PlayerLayout.Anchor.BOTTOM_RIGHT -> Alignment.BottomEnd
                PlayerLayout.Anchor.CENTER -> Alignment.Center
            }
            // x/y 为从所选边缘向内的偏移；居中时为有符号偏移。
            targetOffsetX = when (anchor) {
                PlayerLayout.Anchor.TOP_LEFT, PlayerLayout.Anchor.BOTTOM_LEFT ->
                    startInset + layoutX.dp
                PlayerLayout.Anchor.TOP_RIGHT, PlayerLayout.Anchor.BOTTOM_RIGHT ->
                    -(endInset + layoutX.dp)
                PlayerLayout.Anchor.CENTER -> layoutX.dp
            }
            targetOffsetY = when (anchor) {
                PlayerLayout.Anchor.TOP_LEFT, PlayerLayout.Anchor.TOP_RIGHT ->
                    statusTop + layoutY.dp
                PlayerLayout.Anchor.BOTTOM_LEFT, PlayerLayout.Anchor.BOTTOM_RIGHT ->
                    -layoutY.dp
                PlayerLayout.Anchor.CENTER -> layoutY.dp
            }
        }
        PlayerLayout.Mode.LEFT -> {
            alignment = Alignment.TopStart
            targetOffsetX = startInset + layoutX.dp
            targetOffsetY = statusTop + layoutY.dp
        }
        PlayerLayout.Mode.RIGHT -> {
            alignment = Alignment.TopEnd
            targetOffsetX = -(endInset + layoutX.dp)
            targetOffsetY = statusTop + layoutY.dp
        }
        else -> {
            // INLINE 自定义尺寸：顶部居中，x/y 作有符号偏移。
            alignment = Alignment.TopCenter
            targetOffsetX = layoutX.dp
            targetOffsetY = statusTop + layoutY.dp
        }
    }
    val animOffsetX by animateDpAsState(targetOffsetX, tween(duration), label = "vpmPlayerOffsetX")
    val animOffsetY by animateDpAsState(targetOffsetY, tween(duration), label = "vpmPlayerOffsetY")

    if (layout == null) return null
    val customSize = layout.width > 0 || layout.height > 0
    if (layout.mode == PlayerLayout.Mode.INLINE && !customSize && layout.visible) return null
    // 分栏可用宽度不足 600dp 时回到内嵌默认布局。
    if ((layout.mode == PlayerLayout.Mode.LEFT || layout.mode == PlayerLayout.Mode.RIGHT) &&
        containerWidthDp < 600
    ) return null

    var modifier: Modifier = Modifier
        .align(alignment)
        .offset(x = animOffsetX, y = animOffsetY)
        .width(animWidth)
    modifier = if (layout.height > 0) {
        modifier.height(animHeight)
    } else {
        modifier.aspectRatio(16f / 9f)
    }
    if (layout.radius > 0) {
        modifier = modifier.clip(RoundedCornerShape(layout.radius.dp))
    }
    layout.backdrop?.let { argb ->
        modifier = modifier.background(Color(argb))
    }
    if (!layout.visible) {
        modifier = modifier.alpha(0f)
    }
    return modifier
}
