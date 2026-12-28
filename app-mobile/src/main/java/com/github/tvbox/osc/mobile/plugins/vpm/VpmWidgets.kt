package com.github.tvbox.osc.mobile.plugins.vpm

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.PathParser
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import kotlinx.coroutines.runBlocking
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.fongmi.vodplus.module.MediaCard
import com.fongmi.vodplus.module.PageWidgets
import java.util.function.IntConsumer
import org.json.JSONArray

internal fun vpmDp(context: Context, value: Int): Int =
    Math.round(context.resources.displayMetrics.density * value)

/** 宿主色板读取：优先 UI 层推送的 themeColors，空时按系统深浅给默认色。 */
internal object VpmColors {
    fun get(context: Context, key: String): Int {
        VpmUiBridge.themeColors.value[key]?.let { return it }
        val dark = (context.resources.configuration.uiMode and
            Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        return when (key) {
            "primary" -> if (dark) 0xFF9ECAFF.toInt() else 0xFF0061A4.toInt()
            "onPrimary" -> if (dark) 0xFF003258.toInt() else 0xFFFFFFFF.toInt()
            "secondary" -> if (dark) 0xFFBBC7DB.toInt() else 0xFF535F70.toInt()
            "onSecondary" -> if (dark) 0xFF253140.toInt() else 0xFFFFFFFF.toInt()
            "background" -> if (dark) 0xFF101418.toInt() else 0xFFF8F9FF.toInt()
            "onBackground" -> if (dark) 0xFFE2E2E9.toInt() else 0xFF191C20.toInt()
            "surface" -> if (dark) 0xFF1D2024.toInt() else 0xFFFFFFFF.toInt()
            "onSurface" -> if (dark) 0xFFE2E2E9.toInt() else 0xFF191C20.toInt()
            "surfaceVariant" -> if (dark) 0xFF43474E.toInt() else 0xFFDFE2EB.toInt()
            "onSurfaceVariant" -> if (dark) 0xFFC3C7CF.toInt() else 0xFF43474E.toInt()
            else -> if (dark) 0xFFE2E2E9.toInt() else 0xFF191C20.toInt()
        }
    }

    fun rounded(fill: Int, radiusDp: Int, context: Context, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = vpmDp(context, radiusDp).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(vpmDp(context, 1), stroke)
        }
}

/** 图片加载统一走宿主 Coil 单例（与原生界面共享缓存）。 */
internal object VpmImages {
    fun load(context: Context, url: String, target: ImageView) {
        if (url.isBlank()) {
            target.setImageDrawable(null)
            return
        }
        Thread {
            runCatching {
                val result = runBlocking { SingletonImageLoader.get(context).execute(
                    ImageRequest.Builder(context).data(url).build()
                ) } as? SuccessResult ?: return@runCatching
                val bitmap = result.image.toBitmap()
                target.post { target.setImageBitmap(bitmap) }
            }.onFailure { VpmRuntime.log("host", "图片加载异常：${it.javaClass.simpleName}") }
        }.start()
    }

    /** 大海报取色（artwork.palette）：加载图片并把主色设为底板色与 tag。 */
    fun artwork(context: Context, url: String, target: ImageView) {
        if (url.isBlank()) {
            target.setImageDrawable(null)
            return
        }
        Thread {
            runCatching {
                val result = runBlocking { SingletonImageLoader.get(context).execute(
                    ImageRequest.Builder(context).data(url).build()
                ) } as? SuccessResult ?: return@runCatching
                val bitmap = result.image.toBitmap()
                target.post { target.setImageBitmap(bitmap) }
                Palette.from(bitmap).maximumColorCount(16).generate { palette ->
                    val color = palette?.vibrantSwatch?.rgb
                        ?: palette?.dominantSwatch?.rgb
                        ?: return@generate
                    target.post {
                        target.setBackgroundColor(color)
                        target.tag = color
                    }
                }
            }.onFailure { VpmRuntime.log("host", "海报取色异常：${it.javaClass.simpleName}") }
        }.start()
    }
}

/** 24×24 Android Path 矢量图标（ModuleTab.iconPath / widgets.vector）。 */
internal class VpmVectorDrawable(
    private val path: Path,
    private val sizePx: Int,
    color: Int,
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.width() <= 0 || bounds.height() <= 0) return
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx
}

internal fun vpmVector(context: Context, pathData: String, sizeDp: Int, color: Int): Drawable {
    val sizePx = vpmDp(context, sizeDp.coerceIn(8, 96))
    val path = runCatching { PathParser.createPathFromPathData(pathData) }.getOrNull()
        ?: Path().apply { addRect(RectF(4f, 4f, 20f, 20f), Path.Direction.CW) }
    return VpmVectorDrawable(path, sizePx, color).apply {
        setBounds(0, 0, sizePx, sizePx)
    }
}

/**
 * PageWidgets 实现：平台 View + 宿主色板，不复制宿主 Compose 主题。
 * 颜色在创建时取当前色板；主题变化后新创建的控件自动跟随。
 */
internal class VpmWidgets(private val context: Context) : PageWidgets {

    override fun text(value: String, style: PageWidgets.Text): TextView {
        val view = TextView(context)
        view.text = value
        when (style) {
            PageWidgets.Text.TITLE -> {
                view.textSize = 20f
                view.setTextColor(VpmColors.get(context, "onSurface"))
                view.paint.isFakeBoldText = true
            }
            PageWidgets.Text.HEADING -> {
                view.textSize = 16f
                view.setTextColor(VpmColors.get(context, "onSurface"))
                view.paint.isFakeBoldText = true
            }
            PageWidgets.Text.BODY -> {
                view.textSize = 14f
                view.setTextColor(VpmColors.get(context, "onSurface"))
            }
            PageWidgets.Text.SECONDARY -> {
                view.textSize = 13f
                view.setTextColor(VpmColors.get(context, "onSurfaceVariant"))
            }
            PageWidgets.Text.CAPTION -> {
                view.textSize = 12f
                view.setTextColor(VpmColors.get(context, "onSurfaceVariant"))
            }
        }
        return view
    }

    override fun chip(value: String, click: Runnable?): TextView {
        val view = TextView(context)
        view.text = value
        view.textSize = 13f
        view.gravity = Gravity.CENTER
        view.setTextColor(VpmColors.get(context, "onSurfaceVariant"))
        view.background = VpmColors.rounded(
            VpmColors.get(context, "surfaceVariant"), 16, context,
            VpmColors.get(context, "onSurfaceVariant"),
        )
        val horizontal = vpmDp(context, 12)
        val vertical = vpmDp(context, 6)
        view.setPadding(horizontal, vertical, horizontal, vertical)
        if (click != null) {
            view.isClickable = true
            view.isFocusable = true
            view.setOnClickListener { runCatching { click.run() } }
        }
        return view
    }

    override fun icon(icon: PageWidgets.Icon, description: String, click: Runnable?): ImageView {
        val pathData = when (icon) {
            PageWidgets.Icon.SEARCH ->
                "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z"
            PageWidgets.Icon.SETTINGS ->
                "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94 0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41l-0.36,2.54c-0.59,0.24 -1.13,0.57 -1.62,0.94l-2.39,-0.96c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6 3.6,1.62 3.6,3.6 -1.62,3.6 -3.6,3.6z"
            PageWidgets.Icon.REFRESH ->
                "M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z"
            PageWidgets.Icon.BACK -> "M20,11H7.83l5.59,-5.59L12,4l-8,8 8,8 1.41,-1.41L7.83,13H20v-2z"
            PageWidgets.Icon.FORWARD -> "M12,4l-1.41,1.41L16.17,11H4v2h12.17l-5.58,5.59L12,20l8,-8z"
        }
        val view = ImageView(context)
        val size = vpmDp(context, 24)
        view.layoutParams = ViewGroup.LayoutParams(size, size)
        view.setImageDrawable(vpmVector(context, pathData, 24, VpmColors.get(context, "onSurface")))
        view.contentDescription = description
        if (click != null) {
            view.isClickable = true
            view.isFocusable = true
            val pad = vpmDp(context, 8)
            view.setPadding(pad, pad, pad, pad)
            view.setOnClickListener { runCatching { click.run() } }
        }
        return view
    }

    override fun search(hint: String): EditText {
        val view = EditText(context)
        view.hint = hint
        view.textSize = 14f
        view.setSingleLine(true)
        view.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        view.setTextColor(VpmColors.get(context, "onSurface"))
        view.setHintTextColor(VpmColors.get(context, "onSurfaceVariant"))
        view.background = VpmColors.rounded(VpmColors.get(context, "surfaceVariant"), 24, context)
        val horizontal = vpmDp(context, 16)
        val vertical = vpmDp(context, 10)
        view.setPadding(horizontal, vertical, horizontal, vertical)
        return view
    }

    override fun surface(view: View) {
        view.background = VpmColors.rounded(
            VpmColors.get(context, "surface"), 16, context,
            VpmColors.get(context, "surfaceVariant"),
        )
        if (view is TextView) view.setTextColor(VpmColors.get(context, "onSurface"))
    }

    override fun vector(path: String, sizeDp: Int): Drawable =
        vpmVector(context, path, sizeDp, VpmColors.get(context, "onSurface"))

    /** 横滑分类 chip 行；选中态用 primary，回调下标与 labels 一致。 */
    override fun categories(labels: List<String>, current: Int, selected: IntConsumer): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val pad = vpmDp(context, 4)
            setPadding(pad, pad, pad, pad)
        }
        labels.forEachIndexed { index, label ->
            val item = chip(label, null)
            if (index == current) {
                item.setTextColor(VpmColors.get(context, "onPrimary"))
                item.background = VpmColors.rounded(VpmColors.get(context, "primary"), 16, context)
            }
            item.isClickable = true
            item.isFocusable = true
            item.setOnClickListener { runCatching { selected.accept(index) } }
            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            params.marginEnd = vpmDp(context, 8)
            row.addView(item, params)
        }
        return HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    /** 推荐网格：点击按片名走宿主搜索入口（站外 ID 不参与取址）。空列表返回 null。 */
    override fun recommendations(cards: JSONArray?): View? {
        if (cards == null || cards.length() == 0) return null
        val grid = GridLayout(context).apply {
            columnCount = 3
            val pad = vpmDp(context, 4)
            setPadding(pad, pad, pad, pad)
        }
        val widthDp = 104
        for (i in 0 until minOf(cards.length(), 60)) {
            val card = cards.optJSONObject(i) ?: continue
            val title = card.optString("title")
            val mediaCard = mediaCard(widthDp, 146)
            mediaCard.bind(title, card.optString("poster"), card.optString("remarks"), 0) {
                if (title.isNotBlank()) VpmUiBridge.requestSearch(title)
            }
            val params = GridLayout.LayoutParams().apply {
                width = vpmDp(context, widthDp)
                height = ViewGroup.LayoutParams.WRAP_CONTENT
                setMargins(vpmDp(context, 4), vpmDp(context, 4), vpmDp(context, 4), vpmDp(context, 4))
            }
            grid.addView(mediaCard.view(), params)
        }
        if (grid.childCount == 0) return null
        return grid
    }

    override fun mediaSurface(view: View) {
        view.background = VpmColors.rounded(
            VpmColors.get(context, "surfaceVariant"), 12, context,
            VpmColors.get(context, "onSurfaceVariant"),
        )
        if (view is TextView) view.setTextColor(VpmColors.get(context, "onSurfaceVariant"))
    }

    override fun floatingAction(action: TextView) {
        action.setTextColor(VpmColors.get(context, "onSecondary"))
        action.background = VpmColors.rounded(VpmColors.get(context, "secondary"), 24, context)
        val horizontal = vpmDp(context, 16)
        val vertical = vpmDp(context, 10)
        if (action.paddingLeft == 0 && action.paddingTop == 0) {
            action.setPadding(horizontal, vertical, horizontal, vertical)
        }
        action.isClickable = true
        action.isFocusable = true
    }

    override fun mediaCard(widthDp: Int, imageHeightDp: Int): MediaCard =
        VpmMediaCard(context, widthDp, imageHeightDp)
}

private class VpmMediaCard(
    private val context: Context,
    widthDp: Int,
    imageHeightDp: Int,
) : MediaCard {
    private val image = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        setBackgroundColor(VpmColors.get(context, "surfaceVariant"))
    }
    private val badgeView = TextView(context).apply {
        textSize = 11f
        setTextColor(Color.WHITE)
        setBackgroundColor(0x99000000.toInt())
        val horizontal = vpmDp(context, 6)
        val vertical = vpmDp(context, 2)
        setPadding(horizontal, vertical, horizontal, vertical)
        visibility = View.GONE
    }
    private val progressView = View(context).apply {
        setBackgroundColor(VpmColors.get(context, "primary"))
        visibility = View.GONE
    }
    private val titleView = TextView(context).apply {
        textSize = 13f
        maxLines = 2
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextColor(VpmColors.get(context, "onSurface"))
        val pad = vpmDp(context, 6)
        setPadding(pad, pad, pad, pad)
    }
    private val root: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = VpmColors.rounded(
            VpmColors.get(context, "surface"), 12, context,
            VpmColors.get(context, "surfaceVariant"),
        )
        clipToOutline = true
        layoutParams = ViewGroup.LayoutParams(
            vpmDp(context, widthDp), ViewGroup.LayoutParams.WRAP_CONTENT
        )
        val frame = FrameLayout(context)
        frame.addView(
            image,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, vpmDp(context, imageHeightDp)
            ),
        )
        val badgeParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.END,
        )
        frame.addView(badgeView, badgeParams)
        val progressParams = FrameLayout.LayoutParams(0, vpmDp(context, 3), Gravity.BOTTOM)
        frame.addView(progressView, progressParams)
        addView(frame)
        addView(titleView)
    }

    override fun view(): View = root

    override fun bind(
        title: String,
        imageUrl: String,
        badge: String,
        progressPercent: Int,
        click: Runnable?,
    ) {
        titleView.text = title
        badgeView.text = badge
        badgeView.visibility = if (badge.isBlank()) View.GONE else View.VISIBLE
        val percent = progressPercent.coerceIn(0, 100)
        progressView.visibility = if (percent > 0) View.VISIBLE else View.GONE
        if (percent > 0) {
            root.post {
                val params = progressView.layoutParams as FrameLayout.LayoutParams
                params.width = root.width * percent / 100
                progressView.layoutParams = params
            }
        }
        VpmImages.load(context, imageUrl, image)
        root.isClickable = click != null
        root.isFocusable = click != null
        root.setOnClickListener(if (click == null) null else View.OnClickListener {
            runCatching { click.run() }
        })
    }

    override fun recycle() {
        image.setImageDrawable(null)
        titleView.text = ""
        badgeView.text = ""
        root.setOnClickListener(null)
    }
}

/** PageHost.style：按控件角色与 tag 给异步创建的控件套宿主色。 */
internal fun vpmStyleView(context: Context, view: View) {
    when (val tag = view.tag as? String) {
        "theme:ignore", "font:local" -> return
        "theme:surface" -> {
            view.background = VpmColors.rounded(
                VpmColors.get(context, "surface"), 12, context,
                VpmColors.get(context, "surfaceVariant"),
            )
            if (view is TextView) view.setTextColor(VpmColors.get(context, "onSurface"))
            return
        }
        "theme:action_primary" -> {
            view.background = VpmColors.rounded(VpmColors.get(context, "primary"), 24, context)
            if (view is TextView) view.setTextColor(VpmColors.get(context, "onPrimary"))
            return
        }
        "theme:text_action" -> {
            if (view is TextView) view.setTextColor(VpmColors.get(context, "primary"))
            return
        }
        "theme:control_row" -> {
            if (view is TextView) view.setTextColor(VpmColors.get(context, "onSurface"))
            return
        }
        else -> if (tag != null && tag.startsWith("theme:")) return
    }
    when (view) {
        is TextView -> {
            if (view.currentTextColor == Color.BLACK || view.currentTextColor == Color.WHITE) {
                view.setTextColor(VpmColors.get(context, "onSurface"))
            }
        }
        is ViewGroup -> for (i in 0 until view.childCount) vpmStyleView(context, view.getChildAt(i))
    }
}
