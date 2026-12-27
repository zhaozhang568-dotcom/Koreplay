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
    // MPV lut3d 滤镜是否已挂上：没挂过就不发 vf remove，
    // 免得每次起播（apply+800ms 补应用）都给 MPV 发无谓命令干扰开流
    private var mpvLutActive = false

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
        // 先限量读入再解析，避免超大文件全量进内存 OOM（12MB 上限在读时就生效）
        val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
            val buf = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(chunk); if (n < 0) break
                buf.write(chunk, 0, n)
                require(buf.size() <= 12_000_000) { ".cube 文件过大" }
            }
            buf.toByteArray()
        } ?: error("读不到文件")
        val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
        var size = 0
        var skip1d = 0
        val domainMin = doubleArrayOf(0.0, 0.0, 0.0)
        val domainMax = doubleArrayOf(1.0, 1.0, 1.0)
        val entries = ArrayList<FloatArray>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim().removePrefix("\uFEFF")
            val upper = line.uppercase()
            fun keywordInt(): Int = line.split(Regex("[\\s,]+")).mapNotNull { it.toIntOrNull() }.firstOrNull() ?: 0
            fun keywordFloats(): List<Double> = line.split(Regex("[\\s,]+")).mapNotNull { it.toDoubleOrNull() }
            when {
                upper.startsWith("LUT_3D_SIZE") -> size = keywordInt()
                upper.startsWith("LUT_1D_SIZE") -> skip1d = keywordInt()
                upper.startsWith("DOMAIN_MIN") -> keywordFloats().take(3).forEachIndexed { i, v -> domainMin[i] = v }
                upper.startsWith("DOMAIN_MAX") -> keywordFloats().take(3).forEachIndexed { i, v -> domainMax[i] = v }
                line.isEmpty() || line.startsWith("#") || upper.startsWith("TITLE") ||
                    upper.startsWith("DOMAIN") || upper.startsWith("LUT_1D") ||
                    upper.startsWith("LUT_3D") || upper.startsWith("KEYWORDS") -> Unit
                else -> {
                    if (skip1d > 0) { skip1d--; return@forEach }
                    val p = line.split(Regex("[\\s,]+")).mapNotNull { it.toFloatOrNull() }
                    if (p.size >= 3) {
                        require(p.take(3).all { it.isFinite() }) { ".cube 含无效数值" }
                        entries.add(floatArrayOf(p[0], p[1], p[2]))
                    }
                }
            }
        }
        require(size in 2..64) { "不是有效的 .cube（缺 LUT_3D_SIZE）" }
        require(entries.size >= size * size * size) { ".cube 条目不完整" }
        require((0..2).all { domainMax[it] > domainMin[it] && domainMin[it].isFinite() && domainMax[it].isFinite() }) {
            ".cube DOMAIN 范围无效"
        }
        val dir = File(context.filesDir, "luts").apply { mkdirs() }
        val file = File(dir, name.replace(Regex("[^\\w\\-.]"), "_").let { if (it.endsWith(".cube", true)) it else "$it.cube" })
        file.writeText(text)
        PlaybackPrefs.lutPath = file.absolutePath
        PlaybackPrefs.lutName = name.replace(Regex("(?i)\\.cube$"), "")
        PlaybackPrefs.lutMatrix = fitMatrix(size, entries, domainMin, domainMax).toList()
        PlaybackPrefs.lutStyle = "custom"
        PlaybackPrefs.lutName
    }

    private fun queryName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) ?: "" else ""
        } ?: ""
    }.getOrDefault("")

    /** 最小二乘拟合 out = M·in + offset（每通道独立），cube 顺序为 R 最快。 */
    private fun fitMatrix(size: Int, e: List<FloatArray>, domainMin: DoubleArray, domainMax: DoubleArray): FloatArray {
        val n = size * size * size
        // 正规方程 4x4（r,g,b,1），三通道共用系数矩阵
        val a = Array(4) { DoubleArray(4) }
        val b = Array(3) { DoubleArray(4) }
        for (i in 0 until n) {
            // 输入坐标用 DOMAIN 实际值拟合，矩阵直接作用于 0..1 视频值才对
            val r = domainMin[0] + (domainMax[0] - domainMin[0]) * (i % size) / (size - 1.0)
            val g = domainMin[1] + (domainMax[1] - domainMin[1]) * ((i / size) % size) / (size - 1.0)
            val bl = domainMin[2] + (domainMax[2] - domainMin[2]) * (i / (size * size)) / (size - 1.0)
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
        // 先清两条通道的旧效果，切换/不支持时不残留上一种调色
        if (session.engine == 3 && mpvLutActive) {
            mpvCommand(session, "vf", "remove", "@lut")
            mpvLutActive = false
        }
        if (Build.VERSION.SDK_INT >= 31) session.videoView.setRenderEffect(null)
        if (style == "off" || PlaybackPrefs.lutIntensity <= 0f) return true
        // MPV 完整 cube 仅强度拉满时走 lut3d，强度<100% 走矩阵近似才能调强度
        if (session.engine == 3 && style == "custom" && PlaybackPrefs.lutPath.isNotBlank()
            && PlaybackPrefs.lutIntensity >= 0.99f && File(PlaybackPrefs.lutPath).exists()) {
            val path = PlaybackPrefs.lutPath.replace("'", "\\'")
            if (mpvCommand(session, "vf", "add", "@lut:lavfi=[lut3d=file='$path']")) {
                // 命令发出不等于滤镜挂上（lavfi/lut3d 不可用时 mpv 只记日志）：
                // 能读到 vf 链且里面没有 lut3d 就算失败，落到下面矩阵近似，不假报生效
                val vf = mpvProperty(session, "vf")
                if (vf == null || vf.contains("lut3d")) { mpvLutActive = true; return true }
                mpvCommand(session, "vf", "remove", "@lut")
                mpvLutActive = false
            }
        }
        val m = matrix(style, PlaybackPrefs.lutIntensity) ?: return false
        if (m.any { !it.isFinite() }) return false
        if (Build.VERSION.SDK_INT < 31) return false
        // 以实际渲染层为准（设置页改渲染下次起播才换）：SurfaceView 画面不走 View
        // 渲染，RenderEffect 染不到视频（含 MPV 内置风格），如实报不支持。
        // 弹幕/字幕是 videoView 的兄弟层，不会被染色。
        if (session.videoView.surfaceView != null) return false
        session.videoView.setRenderEffect(
            RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix(m))),
        )
        return true
    }

    private fun mpvCommand(session: PlayerSession, vararg args: String): Boolean = runCatching {
        val player = session.videoView.mediaPlayer ?: return false
        // MpvPlayer 没有公开 command()（只有内部 mMpv.command），反射它永远找不到、
        // MPV 完整 LUT 曾是死代码；认 MpvPlayer.mpvCommand(Array<String>) 并看其返回值。
        // setPropertyString 拼 "vf remove @lut" 不是合法 mpv 语法，会假报成功，不作兜底。
        val method = player.javaClass.methods.firstOrNull {
            it.name == "mpvCommand" && it.parameterCount == 1 && it.parameterTypes[0].isArray
        } ?: return false
        method.invoke(player, arrayOf(args)) as? Boolean ?: false
    }.getOrDefault(false)

    private fun mpvProperty(session: PlayerSession, name: String): String? = runCatching {
        val player = session.videoView.mediaPlayer ?: return null
        val method = player.javaClass.methods.firstOrNull {
            it.name == "mpvGetPropertyString" && it.parameterCount == 1 &&
                it.parameterTypes[0] == String::class.java
        } ?: return null
        method.invoke(player, name) as? String
    }.getOrNull()
}
