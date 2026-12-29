package com.github.tvbox.osc.mobile.ui.home.rfw

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.request.SuccessResult
import coil3.toBitmap
import com.github.tvbox.osc.mobile.ui.image.picSampleRequest
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * 沉浸取色，四色：[primary, secondary, background, accent]（ARGB）。
 *
 * 和 PeekPro 原版（vibrant / darkVibrant / muted → HSL 强行提饱和、定死亮度）相比改了四点：
 *  1. 按「相对亮度」而不是 HSL 亮度定色：黄、绿、蓝在同一档里看起来一样深，不会黄片发灰、蓝片发黑；
 *     白字在 primary 上的对比度约 8:1，在 background 上约 15:1。
 *  2. 饱和度有上下限并且识别黑白 / 低饱和画面：不再给黑白片硬染紫色、不出荧光色。
 *  3. background 取自画面底部 38% 的主色：大图底部渐隐时和下面的页面颜色接得上，看不出接缝。
 *  4. 多给一个 accent（明亮的点缀色），给强调条、指示器之类用，深色背景上清晰可读。
 */
object RfwPalette {

    private val FALLBACK = listOf(0xFF2A3138L, 0xFF181D22L, 0xFF0B0E11L, 0xFFC9D3DCL)

    // 目标相对亮度（0 黑 ~ 1 白）
    private const val LUM_PRIMARY = 0.070f
    private const val LUM_SECONDARY = 0.030f
    private const val LUM_BACKGROUND = 0.0105f
    private const val LUM_ACCENT = 0.42f
    private val cache = object : LinkedHashMap<String, Deferred<List<Long>>>(64, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Deferred<List<Long>>>?): Boolean = size > 50
    }

    @OptIn(kotlinx.coroutines.DelicateCoroutinesApi::class)
    suspend fun extract(context: Context, url: String): List<Long> {
        val deferred = synchronized(cache) {
            cache.getOrPut(url) { GlobalScope.async(Dispatchers.Default) { compute(context.applicationContext, url) } }
        }
        return runCatching { deferred.await() }.getOrDefault(FALLBACK)
    }

    /** 同步读取已经提取完成的内存缓存，翻页切色时单次原子更新、不再多跑一遍主题求值。 */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun cached(url: String): List<Long>? {
        val deferred = synchronized(cache) { cache[url] } ?: return null
        if (!deferred.isCompleted || deferred.isCancelled) return null
        return runCatching { deferred.getCompleted() }.getOrNull()
    }

    private suspend fun compute(context: Context, url: String): List<Long> {
        val request = picSampleRequest(context, url, 160) ?: return FALLBACK
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return FALLBACK
        val bitmap: Bitmap = runCatching { result.image.toBitmap() }.getOrNull() ?: return FALLBACK
        return withContext(Dispatchers.Default) {
            val whole = Palette.from(bitmap).maximumColorCount(16).generate()
            val w = bitmap.width
            val h = bitmap.height
            val edge = runCatching {
                Palette.from(bitmap).setRegion(0, (h * 0.62f).toInt().coerceIn(0, h - 1), w, h).maximumColorCount(12).generate()
            }.getOrNull()
            colorsFromPalette(whole, edge)
        }
    }

    private fun colorsFromPalette(p: Palette, edgePalette: Palette?): List<Long> {
        val dominant = p.dominantSwatch ?: return FALLBACK
        val vibrant = p.vibrantSwatch
        // 「有颜色的像素」太少就当黑白 / 低饱和画面处理
        val colorful = listOfNotNull(vibrant, p.darkVibrantSwatch, p.lightVibrantSwatch)
            .filter { saturation(it.rgb) > 0.22f }
            .sumOf { it.population }
        val total = p.swatches.sumOf { it.population }.coerceAtLeast(1)
        val gray = saturation(dominant.rgb) < 0.12f && colorful < total * 0.06f

        val primarySrc = (vibrant?.takeIf { it.population >= dominant.population * 0.05f } ?: p.darkVibrantSwatch ?: dominant).rgb
        var secondarySrc = (p.darkVibrantSwatch ?: p.mutedSwatch ?: dominant).rgb
        if (similar(primarySrc, secondarySrc)) secondarySrc = (p.mutedSwatch ?: p.darkMutedSwatch ?: dominant).rgb
        val edgeSrc = (edgePalette?.dominantSwatch ?: p.darkMutedSwatch ?: p.darkVibrantSwatch ?: dominant).rgb
        val accentSrc = (p.lightVibrantSwatch ?: vibrant ?: p.lightMutedSwatch ?: dominant).rgb

        val primary = tone(primarySrc, LUM_PRIMARY, 0.35f, 0.78f, 1.25f, gray)
        val secondary = tone(secondarySrc, LUM_SECONDARY, 0.25f, 0.62f, 1.10f, gray)
        val background = tone(edgeSrc, LUM_BACKGROUND, 0.18f, 0.52f, 1.00f, gray)
        val accent = if (gray) 0xFFDCE2E8.toInt() else tone(accentSrc, LUM_ACCENT, 0.50f, 0.88f, 1.30f, false)
        return listOf(primary, secondary, background, accent).map { it.toLong() and 0xFFFFFFFFL }
    }

    private fun saturation(color: Int): Float {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        // HSL 在极暗 / 极亮处的饱和度没意义，按亮度打折
        return hsl[1] * (1f - abs(hsl[2] * 2f - 1f))
    }

    private fun similar(a: Int, b: Int): Boolean {
        val diff = abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)) +
            abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)) +
            abs((a and 0xFF) - (b and 0xFF))
        return diff < 50
    }

    /** 保留色相，饱和度按倍率提升并夹在 [minSat, maxSat]，再按目标相对亮度求 HSL 亮度 */
    private fun tone(color: Int, luminance: Float, minSat: Float, maxSat: Float, boost: Float, gray: Boolean): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        val s = if (gray || hsl[1] < 0.08f) hsl[1].coerceAtMost(0.08f) else (hsl[1] * boost).coerceIn(minSat, maxSat)
        return withLuminance(hsl[0], s, luminance)
    }

    private fun withLuminance(hue: Float, saturation: Float, target: Float): Int {
        var lo = 0f
        var hi = 1f
        repeat(16) {
            val mid = (lo + hi) / 2f
            if (ColorUtils.calculateLuminance(ColorUtils.HSLToColor(floatArrayOf(hue, saturation, mid))) < target) lo = mid else hi = mid
        }
        return ColorUtils.HSLToColor(floatArrayOf(hue, saturation, (lo + hi) / 2f)) or 0xFF000000.toInt()
    }
}
