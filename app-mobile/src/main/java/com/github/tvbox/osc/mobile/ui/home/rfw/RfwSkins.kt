package com.github.tvbox.osc.mobile.ui.home.rfw

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 主题的「多风格」（壳子扩展）。主题里声明一个带状态的 skins 组件，状态里每个键就是一套风格：
 *
 *   widget skins {
 *     cream: { name: "奶油", bg: 0xFFF1EEE8, ink: 0xFF2A2420, accent: 0xFFB9572E, cardRadius: 10.0, more: "pill" },
 *     glow:  { name: "流光", dynamic: true },          // 底色跟着当前主视觉海报自动变
 *     dusk:  { name: "暮色", bg: 0xFF23201D, ink: 0xFFF3EBDF, accent: 0xFFE8A55A },
 *   } = SizedBoxShrink();
 *
 * 第一套是默认，后面的只写和它不同的键（没写的继承第一套）。键名、取值随主题自己定，颜色、数字、字符串都行，
 * 主题里用 data.home.skin.xxx 读当前风格，data.home.skins 是全部风格（画切换器用），
 * event "selectSkin" { id: "glow" } 切换，壳子按主题记住选择。
 * orientation: "landscape" / "portrait" 可限定风格的可用方向；旋转时只临时回落，不覆盖保存的选择。
 * menuOrder 控制切换器显示顺序（默认 0，越小越靠前），不改变默认风格和继承基底。
 *
 * 壳子自动补的键（主题没写才补）：
 *   clear / heroTop / heroMid / heroDeep / heroLeft / heroLeftMid / bar / bgGlow
 *   panelGlass / glassMaterial / panelMaterial / glassBlur / panelBlur
 *   accentSoft                         = accent 的 12% 透明度版本
 *   chipOn / chipOnText                = accent / onAccent
 *   hair                               = ink 的 25% 透明度版本，细分隔线用
 *   dark                               = bg 是不是深色
 * dynamic: true 按主视觉取色生成浅色调（流光）；dynamic: "dark" 生成深色沉浸通透色调（通透）。
 */
object RfwSkins {

    const val DECL = "skins"

    class Table(val order: List<String>, val raw: Map<String, Map<String, Any?>>)

    data class Resolved(val id: String, val skin: Map<String, Any?>, val list: List<Map<String, Any?>>) {
        companion object {
            val None = Resolved("", emptyMap(), emptyList())
        }
    }

    fun of(runtime: RfwRuntime): Table? {
        val init = runtime.initialState(DECL) ?: return null
        val entries = init.mapNotNull { (key, value) ->
            (value as? Map<*, *>)?.let { m -> key to m.entries.associate { it.key.toString() to it.value } }
        }
        if (entries.isEmpty()) return null
        return Table(entries.map { it.first }, entries.toMap())
    }

    /** [immersive] 是沉浸取色的四色（primary / secondary / background / accent） */
    fun resolve(
        table: Table?,
        selected: String?,
        immersive: List<Long> = RfwImmersive.DEFAULT_COLORS,
        landscape: Boolean? = null,
    ): Resolved {
        if (table == null) return Resolved.None
        val first = table.order.first()
        val available = table.order.filter { key ->
            when (table.raw.getValue(key)["orientation"]) {
                "landscape" -> landscape != false
                "portrait" -> landscape != true
                else -> true
            }
        }
        if (available.isEmpty()) return Resolved.None
        val id = selected?.takeIf { it in available } ?: available.first()
        val base = table.raw.getValue(first)
        fun build(key: String): Map<String, Any?> {
            val own = table.raw.getValue(key)
            val m = LinkedHashMap<String, Any?>(base)
            m.putAll(own)
            when (own["dynamic"]) {
                true -> applyDynamic(m, immersive)
                "dark" -> applyDarkDynamic(m, immersive)
            }
            derive(m)
            m["id"] = key
            if (m["name"] !is String) m["name"] = key
            return m
        }
        val skin = build(id)
        val menu = available.sortedBy { key ->
            (table.raw.getValue(key)["menuOrder"] as? Number)?.toDouble() ?: 0.0
        }
        val list = menu.mapIndexed { i, key ->
            val s = if (key == id) skin else build(key)
            linkedMapOf(
                "index" to i.toLong(),
                "id" to key,
                "name" to s["name"],
                "selected" to (key == id),
                "dynamic" to (s["dynamic"] == true || s["dynamic"] == "dark"),
                "bg" to s["bg"],
                "card" to s["card"],
                "ink" to s["ink"],
                "accent" to s["accent"],
            )
        }
        return Resolved(id, skin, list)
    }

    private fun derive(m: MutableMap<String, Any?>) {
        val bg = m["bg"] as? Long
        if (bg != null) {
            val clear = withAlpha(bg, 0x00)
            m.putIfAbsent("clear", clear)
            m.putIfAbsent("heroTop", withAlpha(bg, 0x73))
            m.putIfAbsent("heroFade1", withAlpha(bg, 0x33))
            m.putIfAbsent("heroMid", withAlpha(bg, 0xA6))
            m.putIfAbsent("heroDeep", bg)
            m.putIfAbsent("heroLeft", withAlpha(bg, 0xCC))
            m.putIfAbsent("heroLeftMid", withAlpha(bg, 0x6B))
            m.putIfAbsent("bgGlow", clear)
            m.putIfAbsent("bar", withAlpha(bg, 0xF5))
            m["dark"] = luminance(bg) < 0.4
        }
        val accent = m["accent"] as? Long
        if (accent != null) {
            m.putIfAbsent("accentSoft", withAlpha(accent, 0x1F))
            m.putIfAbsent("chipOn", accent)
        }
        (m["ink"] as? Long)?.let { m.putIfAbsent("hair", withAlpha(it, 0x40)) }
        m.putIfAbsent("onAccent", 0xFFFFFFFFL)
        m.putIfAbsent("chipOnText", m["onAccent"])
        m["glass"]?.let { m.putIfAbsent("panelGlass", it) }
        m.putIfAbsent("glassMaterial", "blur")
        m.putIfAbsent("panelMaterial", m["glassMaterial"])
        m.putIfAbsent("glassBlur", 24.0)
        m.putIfAbsent("panelBlur", 26.0)
    }

    /**
     * 流光：取主视觉的主色色相，生成一套浅色调（底色亮度 0.80，正文接近黑、略带同色相，点缀色压暗到能在底色上读）。
     * 黑白 / 低饱和的海报退回中性暖灰，不硬染色。
     */
    private fun applyDynamic(m: MutableMap<String, Any?>, colors: List<Long>) {
        val source = colors.getOrNull(0) ?: RfwImmersive.DEFAULT_COLORS[0]
        val (h, s0, _) = toHsl(source)
        val gray = s0 < 0.10
        val hue = if (gray) 36.0 else h
        val s = if (gray) 0.10 else s0
        fun tone(sat: Double, lum: Double) = withLuminance(hue, sat, lum)
        m["bg"] = tone((s * 0.55).coerceIn(0.10, 0.40), 0.78)
        m["card"] = tone((s * 0.45).coerceIn(0.08, 0.32), 0.58)
        m["skeleton"] = tone((s * 0.40).coerceIn(0.08, 0.30), 0.67)
        m["ink"] = tone(0.30, 0.016)
        m["ink2"] = tone(0.18, 0.11)
        m["ink3"] = tone(0.14, 0.24)
        val accent = tone(s.coerceIn(0.45, 0.85), 0.085)
        m["accent"] = accent
        m["star"] = accent
        m["onAccent"] = 0xFFFFFFFFL
        m["glass"] = withAlpha(tone((s * 0.40).coerceIn(0.08, 0.30), 0.90), 0xC7)
        m["glassBorder"] = 0x8CFFFFFFL
        m["tile"] = 0x80FFFFFFL
        m["tileBorder"] = 0x66FFFFFFL
        m["scrim"] = withAlpha(tone(0.30, 0.01), 0x33)
        m["shadow"] = withAlpha(tone(0.40, 0.02), 0x1F)
        m["dotOff"] = withAlpha(accent, 0x40)
        m["groupLabel"] = accent
        m["groupLabelBg"] = withAlpha(tone((s * 0.5).coerceIn(0.10, 0.36), 0.60), 0xFF)
        m["glyphA"] = tone(s.coerceIn(0.45, 0.85), 0.30)
        m["glyphB"] = accent
        m["line"] = 0x14000000L
    }

    /**
     * 通透（深色动态取色沉浸式）：
     * - 优先贴合海报下缘色相（让主视觉底部零接缝融进画布），下缘偏黑/无彩时回退到海报主色，
     *   避免深色衣物把紫/红/青等浓烈氛围拉回纯黑；
     * - 整体维持深影院沉浸明度（对比度 > 14:1），并输出 bgGlow 氛围光晕与高透玻璃着色。
     * - 黑白 / 低饱和海报保持干净深石板灰，不硬染色。
     */
    private fun applyDarkDynamic(m: MutableMap<String, Any?>, colors: List<Long>) {
        val primary = colors.getOrNull(0) ?: RfwImmersive.DEFAULT_COLORS[0]
        val edgeBg = colors.getOrNull(2) ?: RfwImmersive.DEFAULT_COLORS[2]
        val accentRaw = colors.getOrNull(3) ?: RfwImmersive.DEFAULT_COLORS[3]
        val (ph, ps, _) = toHsl(primary)
        val (eh, es, _) = toHsl(edgeBg)
        val (ah, as0, _) = toHsl(accentRaw)

        val gray = ps < 0.12 && es < 0.12
        val useEdge = !gray && es >= 0.18
        val bgHue = when {
            gray -> 215.0
            useEdge -> eh
            else -> ph
        }
        val bgSat = when {
            gray -> 0.08
            useEdge -> max(es, ps * 0.72).coerceIn(0.24, 0.56)
            else -> (ps * 0.72).coerceIn(0.24, 0.54)
        }
        val glowHue = if (gray) 215.0 else ph
        val glowSat = if (gray) 0.10 else (ps * 0.80).coerceIn(0.28, 0.62)

        val bg = withLuminance(bgHue, bgSat, 0.019)
        val accent = if (gray) 0xFF7AC8FFL else withLuminance(ah, as0.coerceIn(0.52, 0.88), 0.50)
        val panelTone = withLuminance(bgHue, (bgSat * 0.50).coerceIn(0.08, 0.30), 0.028)

        m["bg"] = bg
        m["bgGlow"] = withAlpha(withLuminance(glowHue, glowSat, 0.052), 0x7A)
        m["card"] = withLuminance(bgHue, (bgSat * 0.65).coerceIn(0.08, 0.34), 0.042)
        m["skeleton"] = withLuminance(bgHue, (bgSat * 0.55).coerceIn(0.06, 0.28), 0.030)
        m["ink"] = 0xFFF7F9FCL
        m["ink2"] = 0xEBEBF0F7L
        m["ink3"] = 0x9ECFD8E3L
        m["accent"] = accent
        m["onAccent"] = 0xFF0A0D12L
        m["star"] = 0xFFFFCA58L
        m["heroTop"] = 0x1F000000L
        m["heroFade1"] = withAlpha(bg, 0x33)
        m["heroMid"] = withAlpha(bg, 0x8A)
        m["heroDeep"] = withAlpha(bg, 0xE3)
        m["heroLeft"] = withAlpha(bg, 0xCC)
        m["heroLeftMid"] = withAlpha(bg, 0x6B)
        m["bar"] = withAlpha(bg, 0xEB)
        // 顶部悬浮玻璃用恒定高透亮白薄膜，直接透出海报真实色彩并避免换页重建 AGSL 着色器
        m["glass"] = 0x22FFFFFFL
        m["panelGlass"] = withAlpha(panelTone, 0x85)
        m["glassBorder"] = 0x7AFFFFFFL
        m["tile"] = 0x1CFFFFFFL
        m["tileBorder"] = 0x2EFFFFFFL
        m["line"] = 0x1FFFFFFFL
        m["scrim"] = 0x59000000L
        m["shadow"] = 0x4D000000L
        m["dotOff"] = 0x59FFFFFFL
        m["accentSoft"] = 0x22FFFFFFL
        m["groupLabel"] = 0xDCE6EFF7L
        m["groupLabelBg"] = 0x1CFFFFFFL
        m["glyphA"] = if (gray) 0xFF63D4E3L else withLuminance(ah, as0.coerceIn(0.55, 0.88), 0.56)
        m["glyphB"] = if (gray) 0xFF2E95D6L else withLuminance(ph, ps.coerceIn(0.45, 0.85), 0.24)
    }

    // ------------------------------------------------------------ 纯 Kotlin 的颜色计算（单测里也能跑）

    private fun withAlpha(argb: Long, alpha: Int): Long = (argb and 0x00FFFFFFL) or (alpha.toLong() shl 24)

    private fun channel(c: Double): Double = if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

    fun luminance(argb: Long): Double {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
    }

    private fun toHsl(argb: Long): Triple<Double, Double, Double> {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        val mx = max(r, max(g, b))
        val mn = min(r, min(g, b))
        val l = (mx + mn) / 2
        if (mx == mn) return Triple(0.0, 0.0, l)
        val d = mx - mn
        val s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn)
        val h = when (mx) {
            r -> ((g - b) / d + (if (g < b) 6 else 0)) * 60
            g -> ((b - r) / d + 2) * 60
            else -> ((r - g) / d + 4) * 60
        }
        return Triple(h, s, l)
    }

    private fun fromHsl(h: Double, s: Double, l: Double): Long {
        val c = (1 - abs(2 * l - 1)) * s
        val x = c * (1 - abs((h / 60) % 2 - 1))
        val m = l - c / 2
        val (r, g, b) = when {
            h < 60 -> Triple(c, x, 0.0)
            h < 120 -> Triple(x, c, 0.0)
            h < 180 -> Triple(0.0, c, x)
            h < 240 -> Triple(0.0, x, c)
            h < 300 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        fun ch(v: Double) = ((v + m) * 255).toInt().coerceIn(0, 255).toLong()
        return 0xFF000000L or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    /** 保留色相和饱和度，二分 HSL 亮度到目标相对亮度 */
    private fun withLuminance(h: Double, s: Double, target: Double): Long {
        var lo = 0.0
        var hi = 1.0
        repeat(18) {
            val mid = (lo + hi) / 2
            if (luminance(fromHsl(h, s, mid)) < target) lo = mid else hi = mid
        }
        return fromHsl(h, s, (lo + hi) / 2)
    }
}
