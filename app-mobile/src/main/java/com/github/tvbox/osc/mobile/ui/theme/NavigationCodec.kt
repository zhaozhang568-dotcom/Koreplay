package com.github.tvbox.osc.mobile.ui.theme

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** Navigation-only shares do not contain or replace the rest of the user's theme. */
object NavigationCodec {
    private const val FORMAT = "koreplay.navigation"
    private const val VERSION = 1
    private const val MAX_CODE_LENGTH = 131_072

    fun encode(config: NavigationConfig): String = JsonObject().apply {
        addProperty("format", FORMAT)
        addProperty("version", VERSION)
        add("navigation", encodeObject(config))
    }.toString()

    fun decode(code: String): NavigationConfig? = runCatching {
        if (code.length > MAX_CODE_LENGTH) return null
        val root = JsonParser.parseString(code.trim()).takeIf { it.isJsonObject }?.asJsonObject ?: return null
        if (root.text("format") != FORMAT || root.text("version")?.toIntOrNull() != VERSION) return null
        decodeObject(root.obj("navigation") ?: return null)
    }.getOrNull()

    fun encodeObject(config: NavigationConfig): JsonObject {
        val c = normalizeNavigation(config)
        return JsonObject().apply {
            addProperty("enabled", c.enabled)
            addProperty("layout", c.layout.name)
            addProperty("material", c.material.name)
            addProperty("labels", c.labels.name)
            addProperty("iconStyle", c.iconStyle.name)
            addProperty("indicator", c.indicator.name)
            addProperty("position", c.position.name)
            addProperty("alignment", c.alignment.name)
            addProperty("railOnRight", c.railOnRight)
            addProperty("heightDp", c.heightDp)
            addProperty("sideMarginDp", c.sideMarginDp)
            addProperty("bottomGapDp", c.bottomGapDp)
            addProperty("widthPercent", c.widthPercent)
            addProperty("maxWidthDp", c.maxWidthDp)
            addProperty("cornerDp", c.cornerDp)
            addProperty("railWidthDp", c.railWidthDp)
            addProperty("iconSizeDp", c.iconSizeDp)
            addProperty("labelSizeSp", c.labelSizeSp)
            addProperty("labelGapDp", c.labelGapDp)
            addProperty("itemGapDp", c.itemGapDp)
            addProperty("horizontalLabels", c.horizontalLabels)
            addProperty("expandSelected", c.expandSelected)
            addProperty("boldSelected", c.boldSelected)
            // v2 语义：含「更多」在内的按钮上限，0 = 自动。旧键 maxVisibleItems 不再写
        addProperty("maxItems", c.maxVisibleItems)
            addProperty("colorMode", c.colorMode.name)
            add("lightColors", colors(c.lightColors))
            add("darkColors", colors(c.darkColors))
            add("glass", glass(c.glass))
            c.darkGlass?.let { add("darkGlass", glass(it)) }
            addProperty("gradientAngle", c.gradientAngle)
            addProperty("borderWidthDp", c.borderWidthDp)
            addProperty("indicatorOpacity", c.indicatorOpacity)
            addProperty("indicatorInsetDp", c.indicatorInsetDp)
            addProperty("indicatorBorder", c.indicatorBorder)
            addProperty("autoContrast", c.autoContrast)
            addProperty("motion", c.motion.name)
            addProperty("haptics", c.haptics)
            addProperty("animateIcons", c.animateIcons)
            addProperty("swipeToSwitch", c.swipeToSwitch)
            addProperty("hideOnScroll", c.hideOnScroll)
            addProperty("reselectScrollTop", c.reselectScrollTop)
            addProperty("quickAction", c.quickAction.name)
            add("optionalItems", strings(c.optionalItems))
            add("order", strings(c.order))
            add("hidden", strings(c.hidden))
            add("overflow", strings(c.overflow))
            addProperty("blindBoxOverflowInitialized", c.blindBoxOverflowInitialized)
            add("itemOverrides", JsonObject().apply {
                c.itemOverrides.forEach { (id, item) ->
                    add(id, JsonObject().apply {
                        addProperty("label", item.label)
                        addProperty("icon", item.icon)
                    })
                }
            })
            addProperty("startupKey", c.startupKey)
        }
    }

    fun decodeObject(o: JsonObject, fallback: NavigationConfig = NavigationConfig()): NavigationConfig {
        val d = normalizeNavigation(fallback)
        return normalizeNavigation(NavigationConfig(
            enabled = o.bool("enabled", d.enabled),
            layout = o.enumValue("layout", d.layout),
            material = o.enumValue("material", d.material),
            labels = o.enumValue("labels", d.labels),
            iconStyle = o.enumValue("iconStyle", d.iconStyle),
            indicator = o.enumValue("indicator", d.indicator),
            position = o.enumValue("position", d.position),
            alignment = o.enumValue("alignment", d.alignment),
            railOnRight = o.bool("railOnRight", d.railOnRight),
            heightDp = o.int("heightDp", d.heightDp),
            sideMarginDp = o.int("sideMarginDp", d.sideMarginDp),
            bottomGapDp = o.int("bottomGapDp", d.bottomGapDp),
            widthPercent = o.int("widthPercent", d.widthPercent),
            maxWidthDp = o.int("maxWidthDp", d.maxWidthDp),
            cornerDp = o.int("cornerDp", d.cornerDp),
            railWidthDp = o.int("railWidthDp", d.railWidthDp),
            iconSizeDp = o.int("iconSizeDp", d.iconSizeDp),
            labelSizeSp = o.int("labelSizeSp", d.labelSizeSp),
            labelGapDp = o.int("labelGapDp", d.labelGapDp),
            itemGapDp = o.int("itemGapDp", d.itemGapDp),
            horizontalLabels = o.bool("horizontalLabels", d.horizontalLabels),
            expandSelected = o.bool("expandSelected", d.expandSelected),
            boldSelected = o.bool("boldSelected", d.boldSelected),
            maxVisibleItems = maxItemsOf(o, d.maxVisibleItems),
            colorMode = o.enumValue("colorMode", d.colorMode),
            lightColors = o.obj("lightColors")?.let(::readColors) ?: d.lightColors,
            darkColors = o.obj("darkColors")?.let(::readColors) ?: d.darkColors,
            glass = o.obj("glass")?.let(::readGlass) ?: d.glass,
            darkGlass = o.obj("darkGlass")?.let(::readGlass) ?: d.darkGlass,
            gradientAngle = o.int("gradientAngle", d.gradientAngle),
            borderWidthDp = o.float("borderWidthDp", d.borderWidthDp),
            indicatorOpacity = o.float("indicatorOpacity", d.indicatorOpacity),
            indicatorInsetDp = o.int("indicatorInsetDp", d.indicatorInsetDp),
            indicatorBorder = o.float("indicatorBorder", d.indicatorBorder),
            autoContrast = o.bool("autoContrast", d.autoContrast),
            motion = o.enumValue("motion", d.motion),
            haptics = o.bool("haptics", d.haptics),
            animateIcons = o.bool("animateIcons", d.animateIcons),
            swipeToSwitch = o.bool("swipeToSwitch", d.swipeToSwitch),
            hideOnScroll = o.bool("hideOnScroll", d.hideOnScroll),
            reselectScrollTop = o.bool("reselectScrollTop", d.reselectScrollTop),
            quickAction = o.enumValue("quickAction", d.quickAction),
            optionalItems = o.list("optionalItems", d.optionalItems.toList()).toSet(),
            order = o.list("order", d.order),
            hidden = o.list("hidden", d.hidden.toList()).toSet(),
            overflow = o.list("overflow", d.overflow.toList()).toSet(),
            blindBoxOverflowInitialized = o.bool("blindBoxOverflowInitialized", d.blindBoxOverflowInitialized),
            itemOverrides = o.obj("itemOverrides")?.entrySet()?.asSequence()?.take(256)?.mapNotNull { (id, element) ->
                val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                id to NavItemOverride(item.text("label").orEmpty(), item.text("icon").orEmpty())
            }?.toMap() ?: d.itemOverrides,
            startupKey = o.text("startupKey") ?: d.startupKey,
        ))
    }

    internal fun encodePresets(presets: List<SavedNavigationPreset>): JsonArray = JsonArray().apply {
        normalizeNavigationPresets(presets).forEach { preset ->
            add(JsonObject().apply {
                addProperty("id", preset.id)
                addProperty("name", preset.name)
                add("config", encodeObject(preset.config))
            })
        }
    }

    internal fun decodePresets(value: JsonElement?): List<SavedNavigationPreset> = normalizeNavigationPresets(
        value?.takeIf { it.isJsonArray }?.asJsonArray?.asSequence()?.take(128)?.mapNotNull { element ->
            val o = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            SavedNavigationPreset(o.text("id") ?: return@mapNotNull null,
                o.text("name") ?: return@mapNotNull null, decodeObject(o.obj("config") ?: return@mapNotNull null))
        }?.toList().orEmpty(),
    )

    private fun colors(c: NavColors): JsonObject = JsonObject().apply {
        c.background?.let { addProperty("background", it.toHexColor()) }
        c.gradientEnd?.let { addProperty("gradientEnd", it.toHexColor()) }
        c.selected?.let { addProperty("selected", it.toHexColor()) }
        c.inactive?.let { addProperty("inactive", it.toHexColor()) }
        c.selectedLabel?.let { addProperty("selectedLabel", it.toHexColor()) }
        c.label?.let { addProperty("label", it.toHexColor()) }
        c.indicator?.let { addProperty("indicator", it.toHexColor()) }
        c.border?.let { addProperty("border", it.toHexColor()) }
    }

    private fun readColors(o: JsonObject): NavColors = NavColors(
        background = o.text("background")?.let(::parseHexColor),
        gradientEnd = o.text("gradientEnd")?.let(::parseHexColor),
        selected = o.text("selected")?.let(::parseHexColor),
        inactive = o.text("inactive")?.let(::parseHexColor),
        selectedLabel = o.text("selectedLabel")?.let(::parseHexColor),
        label = o.text("label")?.let(::parseHexColor),
        indicator = o.text("indicator")?.let(::parseHexColor),
        border = o.text("border")?.let(::parseHexColor),
    )

    private fun glass(g: NavGlass): JsonObject = JsonObject().apply {
        addProperty("transmission", g.transmission)
        addProperty("frost", g.frost)
        addProperty("tintStrength", g.tintStrength)
        addProperty("refraction", g.refraction)
        addProperty("thickness", g.thickness)
        addProperty("edgeWidth", g.edgeWidth)
        addProperty("highlight", g.highlight)
        addProperty("lightAngle", g.lightAngle)
        addProperty("edgeLight", g.edgeLight)
        addProperty("dispersion", g.dispersion)
        addProperty("innerShadow", g.innerShadow)
        addProperty("shadow", g.shadow)
        addProperty("grain", g.grain)
    }

    private fun readGlass(o: JsonObject): NavGlass {
        val d = NavGlass()
        return NavGlass(
            transmission = o.float("transmission", d.transmission),
            frost = o.float("frost", d.frost),
            tintStrength = o.float("tintStrength", d.tintStrength),
            refraction = o.float("refraction", d.refraction),
            thickness = o.float("thickness", d.thickness),
            edgeWidth = o.float("edgeWidth", d.edgeWidth),
            highlight = o.float("highlight", d.highlight),
            lightAngle = o.int("lightAngle", d.lightAngle),
            edgeLight = o.float("edgeLight", d.edgeLight),
            dispersion = o.float("dispersion", d.dispersion),
            innerShadow = o.float("innerShadow", d.innerShadow),
            shadow = o.float("shadow", d.shadow),
            grain = o.float("grain", d.grain),
        )
    }

    private fun strings(values: Iterable<String>) = JsonArray().apply { values.forEach { add(it) } }
    private fun JsonObject.text(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString
    private fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject
    private fun JsonObject.bool(key: String, fallback: Boolean): Boolean = when (text(key)?.lowercase()) {
        "true" -> true
        "false" -> false
        else -> fallback
    }
    private fun JsonObject.int(key: String, fallback: Int): Int =
        text(key)?.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt() ?: fallback
    private fun JsonObject.float(key: String, fallback: Float): Float =
        text(key)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: fallback
    private fun JsonObject.list(key: String, fallback: List<String>): List<String> =
        get(key)?.takeIf { it.isJsonArray }?.asJsonArray?.asSequence()?.take(256)
            ?.mapNotNull { it.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString }?.toList() ?: fallback
    private inline fun <reified E : Enum<E>> JsonObject.enumValue(key: String, fallback: E): E =
        enumValues<E>().firstOrNull { it.name.equals(text(key), ignoreCase = true) } ?: fallback

    /**
     * 主栏按钮上限。新键 maxItems（含「更多」，0 = 自动）直接用；
     * 只有旧键 maxVisibleItems 时：旧默认值 5 当作「自动」（几乎所有人都没改过，旧逻辑下它会把第 6 个入口挤进「更多」），
     * 用户改过的值按旧语义（不含「更多」）换算成按钮数，主栏显示的项目数不变。
     */
    private fun maxItemsOf(o: JsonObject, fallback: Int): Int {
        if (o.has("maxItems")) return o.int("maxItems", fallback)
        if (!o.has("maxVisibleItems")) return fallback
        val legacy = o.int("maxVisibleItems", 5)
        return if (legacy == 5) 0 else (legacy + 1).coerceAtMost(7)
    }
}
