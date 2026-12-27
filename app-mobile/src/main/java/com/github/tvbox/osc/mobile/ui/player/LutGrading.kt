package com.github.tvbox.osc.mobile.ui.player

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.io.File
import kotlin.math.abs

/**
 * LUT 调色：内置风格用色彩矩阵；导入的 .cube 在 MPV 上尽量走 lut3d 完整滤镜，
 * EXO/IJK 用由 cube 采样拟合的矩阵近似（界面已注明），不支持时不伪造效果。
 */
object LutGrading {
    val styles = listOf(
        "off" to "关闭", "film" to "电影", "vivid" to "鲜艳",
        "warm" to "暖色", "cool" to "冷色", "bw" to "黑白", "custom" to "自定义",
    )

    fun label(style: String): String =
        if (style == "custom" && PlaybackPrefs.lutName.isNotBlank()) PlaybackPrefs.lutName
        else styles.firstOrNull { it.first == style }?.second ?: "关闭"

    private fun sat(s: Float): FloatArray {
        val r = 0.213f; val g = 0.715f; val b = 0.072f
        return floatArrayOf(
            r + (1 - r) * s, g - g * s, b - b * s, 0f, 0f,
            r - r * s, g + (1 - g) * s, b - b * s, 0f, 0f,
            r - r * s, g - g * s, b + (1 - b) * s, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    private fun mul(a: FloatArray, b: FloatArray): FloatArray {
        val out = FloatArray(20)
        for (row in 0..3) for (col in 0..4) {
            var v = if (col == 4) a[row * 5 + 4] else 0f
            for (k in 0..3) v += a[row * 5 + k] * b[k * 5 + col]
            out[row * 5 + col] = v
        }
        return out
    }

    private fun tint(r: Float, g: Float, b: Float, lift: Float = 0f) = floatArrayOf(
        r, 0f, 0f, 0f, lift, 0f, g, 0f, 0f, lift, 0f, 0f, b, 0f, lift, 0f, 0f, 0f, 1f, 0f,
    )

    fun matrix(style: String, intensity: Float): FloatArray? {
        val base = when (style) {
            "film" -> mul(tint(1.06f, 1.0f, 0.92f, 6f), sat(0.82f))
            "vivid" -> mul(tint(1.05f, 1.03f, 1.05f), sat(1.35f))
            "warm" -> tint(1.12f, 1.02f, 0.86f)
            "cool" -> tint(0.88f, 0.98f, 1.14f)
            "bw" -> sat(0f)
            "custom" -> PlaybackPrefs.lutMatrix?.takeIf { it.size == 20 }?.toFloatArray() ?: return null
            else -> return null
        }
        val t = intensity.coerceIn(0f, 1f)
        return FloatArray(20) { i ->
            val identity = if (i % 6 == 0) 1f else 0f
            identity + (base[i] - identity) * t
        }
    }

    /** 导入 .cube：校验 LUT_3D_SIZE 与条目数，存到私有目录，拟合近似矩阵供 EXO/IJK。 */
    fun importCube(context: Context, uri: Uri): Result<String> = runCatching {
        val name = queryName(context, uri).ifBlank { "自定义LUT" }
        val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
            ?: error("读不到文件")
        require(text.length <= 12_000_000) { ".cube 文件过大" }
        var size = 0
        var skip1d = 0
        val entries = ArrayList<FloatArray>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("LUT_3D_SIZE") -> size = line.split(Regex("\\s+")).last().toIntOrNull() ?: 0
                line.startsWith("LUT_1D_SIZE") -> skip1d = line.split(Regex("\\s+")).last().toIntOrNull() ?: 0
                line.isEmpty() || line.startsWith("#") || line.startsWith("TITLE") ||
                    line.startsWith("DOMAIN") || line.startsWith("LUT_1D") -> Unit
                else -> {
                    if (skip1d > 0) { skip1d--; return@forEach }
                    val p = line.split(Regex("\\s+")).mapNotNull { it.toFloatOrNull() }
                    if (p.size >= 3) entries.add(floatArrayOf(p[0], p[1], p[2]))
                }
            }
        }
        require(size in 2..64) { "不是有效的 .cube（缺 LUT_3D_SIZE）" }
        require(entries.size >= size * size * size) { ".cube 条目不完整" }
        val dir = File(context.filesDir, "luts").apply { mkdirs() }
        val file = File(dir, name.replace(Regex("[^\\w\\-.]"), "_").let { if (it.endsWith(".cube", true)) it else "$it.cube" })
        file.writeText(text)
        PlaybackPrefs.lutPath = file.absolutePath
        PlaybackPrefs.lutName = name.replace(Regex("(?i)\\.cube$"), "")
        PlaybackPrefs.lutMatrix = fitMatrix(size, entries).toList()
        PlaybackPrefs.lutStyle = "custom"
        PlaybackPrefs.lutName
    }

    private fun queryName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) ?: "" else ""
        } ?: ""
    }.getOrDefault("")

    /** 最小二乘拟合 out = M·in + offset（每通道独立），cube 顺序为 R 最快。 */
    private fun fitMatrix(size: Int, e: List<FloatArray>): FloatArray {
        val n = size * size * size
        // 正规方程 4x4（r,g,b,1），三通道共用系数矩阵
        val a = Array(4) { DoubleArray(4) }
        val b = Array(3) { DoubleArray(4) }
        for (i in 0 until n) {
            val r = (i % size) / (size - 1.0); val g = ((i / size) % size) / (size - 1.0)
            val bl = (i / (size * size)) / (size - 1.0)
            val x = doubleArrayOf(r, g, bl, 1.0)
            for (p in 0..3) for (q in 0..3) a[p][q] += x[p] * x[q]
            for (c in 0..2) for (p in 0..3) b[c][p] += x[p] * e[i][c]
        }
        val out = FloatArray(20)
        for (c in 0..2) {
            val sol = solve(a.map { it.clone() }.toTypedArray(), b[c].clone())
            for (p in 0..3) out[c * 5 + p] = sol[p].toFloat()
            out[c * 5 + 4] = (sol[3] * 255).toFloat(); out[c * 5 + 3] = 0f
            // 上面把 offset 放进第4列，修正：sol[0..2] 系数，sol[3] offset
            out[c * 5 + 0] = sol[0].toFloat(); out[c * 5 + 1] = sol[1].toFloat(); out[c * 5 + 2] = sol[2].toFloat()
        }
        out[18] = 1f
        return out
    }

    private fun solve(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val n = b.size
        for (i in 0 until n) {
            var piv = i
            for (r in i + 1 until n) if (abs(a[r][i]) > abs(a[piv][i])) piv = r
            if (piv != i) { val t = a[i]; a[i] = a[piv]; a[piv] = t; val tb = b[i]; b[i] = b[piv]; b[piv] = tb }
            val d = a[i][i].takeIf { abs(it) > 1e-12 } ?: 1e-12
            for (r in i + 1 until n) {
                val f = a[r][i] / d
                for (c in i until n) a[r][c] -= f * a[i][c]
                b[r] -= f * b[i]
            }
        }
        val x = DoubleArray(n)
        for (i in n - 1 downTo 0) {
            var s = b[i]
            for (c in i + 1 until n) s -= a[i][c] * x[c]
            x[i] = s / (a[i][i].takeIf { abs(it) > 1e-12 } ?: 1e-12)
        }
        return x
    }

    /**
     * 应用到当前会话。MPV 自定义 cube 先反射尝试 lut3d 完整滤镜；
     * 其余走 RenderEffect 色彩矩阵（Android 12+）。返回是否生效。
     */
    fun apply(session: PlayerSession): Boolean {
        val style = PlaybackPrefs.lutStyle
        // 先清 MPV 上次的 lut 滤镜（带标签，只删自己的），避免切风格叠加
        if (session.engine == 3) mpvCommand(session, "vf", "remove", "@lut")
        if (style == "off") {
            if (Build.VERSION.SDK_INT >= 31) session.videoView.setRenderEffect(null)
            return true
        }
        // MPV 完整 cube 仅强度拉满时走 lut3d，强度<100% 走矩阵近似才能调强度
        if (session.engine == 3 && style == "custom" && PlaybackPrefs.lutPath.isNotBlank()
            && PlaybackPrefs.lutIntensity >= 0.99f && File(PlaybackPrefs.lutPath).exists()) {
            val path = PlaybackPrefs.lutPath.replace("'", "\\'")
            if (mpvCommand(session, "vf", "add", "@lut:lavfi=[lut3d=file='$path']")) {
                if (Build.VERSION.SDK_INT >= 31) session.videoView.setRenderEffect(null)
                return true
            }
        }
        val m = matrix(style, PlaybackPrefs.lutIntensity) ?: return false
        if (Build.VERSION.SDK_INT < 31) return false
        // SurfaceView 画面不走 View 渲染，RenderEffect 只会染弹幕字幕：如实报不支持
        if (PlaybackPrefs.render == 1 && session.engine != 3) return false
        session.videoView.setRenderEffect(
            RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix(m))),
        )
        return true
    }

    private fun mpvCommand(session: PlayerSession, vararg args: String): Boolean = runCatching {
        val player = session.videoView.mediaPlayer ?: return false
        val cls = player.javaClass
        // 常见 mpv 封装：command(Array<String>) / setPropertyString(String,String)
        cls.methods.firstOrNull { it.name == "command" && it.parameterCount == 1 }?.let {
            it.invoke(player, arrayOf(args)); return true
        }
        if (args.size >= 3) cls.methods.firstOrNull {
            it.name in setOf("setPropertyString", "setOptionString") && it.parameterCount == 2
        }?.let { it.invoke(player, args[0], args.drop(1).joinToString(" ")); return true }
        false
    }.getOrDefault(false)
}
