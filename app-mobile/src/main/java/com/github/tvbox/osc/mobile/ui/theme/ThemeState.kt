package com.github.tvbox.osc.mobile.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.os.Build
import com.github.tvbox.osc.mobile.ui.navigation.NavigationIconEmbed
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode(val label: String) {
    LIGHT("浅色"),
    DARK("深色"),
    SYSTEM("跟随系统"),
}

/** 深色模式底色：标准深灰 / OLED 纯黑 */
enum class DarkStyle(val label: String) {
    STANDARD("深灰"),
    OLED("纯黑"),
}

enum class FontScale(val label: String, val factor: Float) {
    SMALL("小", 0.9f),
    NORMAL("标准", 1f),
    LARGE("大", 1.1f),
    XLARGE("特大", 1.2f),
}

/** 卡片圆角：按倍率缩放海报/卡片/底栏的圆角 */
enum class CornerStyle(val label: String, val factor: Float) {
    SQUARE("方正", 0.35f),
    STANDARD("标准", 1f),
    ROUND("圆润", 1.6f),
}

/** 界面切换动画速度：按倍率缩放 AppMotion 时长，关闭 = 0 */
enum class MotionSpeed(val label: String, val factor: Float) {
    OFF("关闭", 0f),
    FAST("快速", 0.6f),
    NORMAL("标准", 1f),
    RELAXED("舒缓", 1.4f),
}

/** 界面风格：经典 = 原有界面；现代 = 首页、搜索、收藏历史与播放详情页的新版界面，操作逻辑不变 */
enum class UiStyle(val label: String) {
    CLASSIC("经典"),
    MODERN("现代"),
}

/** 主题与外观的全部设置 */
data class ThemeConfig(
    val uiStyle: UiStyle = UiStyle.CLASSIC,
    val mode: ThemeMode = ThemeMode.LIGHT,
    /** 强调色种子（ARGB），浅/深两套主色由它推导 */
    val accent: Int = AccentPresets.Default.argb,
    /** Android 12+ 跟随系统壁纸取色，开启时忽略 [accent] */
    val dynamicColor: Boolean = false,
    val darkStyle: DarkStyle = DarkStyle.STANDARD,
    /** 背景随强调色染色的强度 0..1 */
    val tint: Float = 0f,
    val fontScale: FontScale = FontScale.NORMAL,
    /** null 保留各布局原有字号；手动设置后所有详情文字片名使用同一字号。 */
    val detailTitleSizeSp: Int? = null,
    val homeCategorySpacingDp: Int = 8,
    val filterItemSpacingDp: Int = 8,
    val corner: CornerStyle = CornerStyle.STANDARD,
    val motion: MotionSpeed = MotionSpeed.NORMAL,
    val haptics: Boolean = true,
    val navLabels: Boolean = true,
    val navigation: NavigationConfig = NavigationConfig(),
    val navigationPresets: List<SavedNavigationPreset> = emptyList(),
    /** 短剧（红橙）与直播全屏面板（蓝）保留各自品牌色；关闭后统一用强调色 */
    val brandColors: Boolean = true,
    /** 最近用过的自定义颜色，新的在前 */
    val customColors: List<Int> = emptyList(),
) {
    companion object {
        val DETAIL_TITLE_SIZE_RANGE = 12..36
        val ITEM_SPACING_RANGE = 0..32
    }
}

/** 主题设置，JSON 存 Hawk；首次启动从旧的 darkTheme 开关迁移 */
object ThemeState {

    private const val KEY = "themeConfig"
    private const val LEGACY_DARK_KEY = "darkTheme"
    /** 默认强调色从琥珀换成钴蓝后的一次性迁移标记 */
    private const val ACCENT_MIGRATION_KEY = "themeAccentMigratedCobalt"
    const val MAX_CUSTOM_COLORS = 8

    private val _config = MutableStateFlow(load())
    val config: StateFlow<ThemeConfig> = _config.asStateFlow()
    private var persistedCode: String = ThemeCodec.encode(_config.value)

    /**
     * Activity 创建时写进资源配置的字体倍率（MainActivity.attachBaseContext）。
     * 弹窗/底部面板是独立窗口，密度取自资源配置，所以它们的字号在下次启动后才跟上。
     */
    @Volatile
    var appliedFontFactor: Float = 1f

    fun update(transform: (ThemeConfig) -> ThemeConfig) {
        _config.value = normalizeTheme(transform(_config.value))
        persistCurrent()
    }

    fun updateNavigation(transform: (NavigationConfig) -> NavigationConfig) =
        update { it.copy(navigation = transform(it.navigation)) }

    /** Slider frames are visible immediately; commit once when the interaction finishes. */
    fun previewNavigation(config: NavigationConfig) {
        _config.value = _config.value.copy(navigation = normalizeNavigation(config))
    }

    fun persistNavigation() = persistCurrent()

    fun resetNavigation() = update { it.copy(navigation = legacyNavigationConfig(it.uiStyle, it.navLabels)) }

    fun saveNavigationPreset(name: String): Boolean {
        val current = _config.value
        val presets = savedNavigationPresets(current.navigationPresets, name, current.navigation,
            java.util.UUID.randomUUID().toString()) ?: return false
        update { it.copy(navigationPresets = presets) }
        return true
    }

    fun deleteNavigationPreset(id: String) = update { theme ->
        theme.copy(navigationPresets = theme.navigationPresets.filterNot { it.id == id })
    }

    fun exportNavigationCode(context: Context): String =
        NavigationCodec.encode(NavigationIconEmbed.inline(context, _config.value.navigation))

    fun importNavigationCode(context: Context, code: String): Boolean {
        val navigation = NavigationCodec.decode(code) ?: return false
        update { it.copy(navigation = NavigationIconEmbed.materialize(context, navigation)) }
        return true
    }

    private fun persistCurrent() {
        val encoded = ThemeCodec.encode(_config.value)
        if (encoded != persistedCode && Hawk.put(KEY, encoded)) persistedCode = encoded
    }

    /** 选定强调色；[remember] 为 true 时记入最近自定义颜色 */
    fun setAccent(argb: Int, remember: Boolean = false) = update {
        it.copy(
            accent = argb,
            dynamicColor = false,
            customColors = if (remember) {
                (listOf(argb) + it.customColors).distinct().take(MAX_CUSTOM_COLORS)
            } else it.customColors,
        )
    }

    fun reset() = update { ThemeConfig(customColors = it.customColors, navigationPresets = it.navigationPresets) }

    fun exportCode(context: Context): String = ThemeCodec.encode(NavigationIconEmbed.inlineTheme(context, _config.value))

    /** 导入主题代码，格式不对返回 false；保留并合并本机的最近颜色和导航预设。 */
    fun importCode(context: Context, code: String): Boolean {
        val parsed = ThemeCodec.decode(code) ?: return false
        update { mergeImportedTheme(it, NavigationIconEmbed.materializeTheme(context, parsed)) }
        return true
    }

    private fun load(): ThemeConfig {
        Hawk.get<String>(KEY, null)?.let { saved -> ThemeCodec.decode(saved)?.let { return migrateAccentOnce(it) } }
        // 新装用户直接用新默认色，标记为已迁移，以后手动选琥珀不会被改掉
        Hawk.put(ACCENT_MIGRATION_KEY, true)
        val legacyDark = Hawk.get<Boolean>(LEGACY_DARK_KEY, false) ?: false
        return ThemeConfig(mode = if (legacyDark) ThemeMode.DARK else ThemeMode.LIGHT)
    }

    /** 历届默认强调色：琥珀（正式版）与星曜蓝（仅测试包），升级时换成当前默认的钴蓝 */
    private fun migrateAccentOnce(config: ThemeConfig): ThemeConfig {
        if (Hawk.get<Boolean>(ACCENT_MIGRATION_KEY, false) == true) return config
        val migrated = migrateLegacyDefaultAccent(config)
        if (migrated != config) Hawk.put(KEY, ThemeCodec.encode(migrated))
        Hawk.put(ACCENT_MIGRATION_KEY, true)
        return migrated
    }

    /** 将应用内深浅模式同步给系统（Android 12+ 持久化生效，冷启动页会按此选择浅/深色背景）。 */
    fun syncAppNightMode(context: Context, mode: ThemeMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val uiMode = context.getSystemService(UiModeManager::class.java) ?: return
            val target = when (mode) {
                ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
                ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            }
            runCatching { uiMode.setApplicationNightMode(target) }
        }
    }

    fun isDarkInContext(context: Context, config: ThemeConfig?): Boolean {
        val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return when (config?.mode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            else -> systemDark
        }
    }

    fun launchBackgroundArgb(dark: Boolean, darkStyle: DarkStyle?): Int = when {
        !dark -> 0xFFF2F4F8.toInt()
        darkStyle == DarkStyle.OLED -> AndroidColor.BLACK
        else -> 0xFF0D0D12.toInt()
    }
}

/** 历届默认强调色：琥珀（正式版）与星曜蓝（仅测试包），升级时换成当前默认的钴蓝 */
internal val LEGACY_DEFAULT_ACCENTS = setOf(AccentPresets.Amber.argb, 0xFF4B4ACF.toInt())

internal fun migrateLegacyDefaultAccent(config: ThemeConfig): ThemeConfig =
    if (config.accent in LEGACY_DEFAULT_ACCENTS) config.copy(accent = AccentPresets.Default.argb) else config

/** Existing presets win ID/name conflicts; incoming presets fill remaining slots in their saved order. */
internal fun mergeImportedTheme(current: ThemeConfig, imported: ThemeConfig): ThemeConfig = imported.copy(
    customColors = (imported.customColors + current.customColors).distinct().take(ThemeState.MAX_CUSTOM_COLORS),
    navigationPresets = normalizeNavigationPresets(current.navigationPresets + imported.navigationPresets),
)

internal fun normalizeTheme(config: ThemeConfig): ThemeConfig = config.copy(
    tint = config.tint.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f,
    detailTitleSizeSp = config.detailTitleSizeSp?.coerceIn(ThemeConfig.DETAIL_TITLE_SIZE_RANGE),
    homeCategorySpacingDp = config.homeCategorySpacingDp.coerceIn(ThemeConfig.ITEM_SPACING_RANGE),
    filterItemSpacingDp = config.filterItemSpacingDp.coerceIn(ThemeConfig.ITEM_SPACING_RANGE),
    navigation = normalizeNavigation(config.navigation),
    navigationPresets = normalizeNavigationPresets(config.navigationPresets),
    customColors = config.customColors.distinct().take(ThemeState.MAX_CUSTOM_COLORS),
)

/**
 * 主题代码编解码。手写 JSON 而不用 Gson 反射：反射建对象不走 Kotlin 默认值，
 * 旧代码/手改代码里缺的字段会变成 null；这里缺什么就回落默认值。
 */
internal object ThemeCodec {

    fun encode(config: ThemeConfig): String = JsonObject().apply {
        val c = normalizeTheme(config)
        addProperty("v", 2)
        addProperty("uiStyle", c.uiStyle.name)
        addProperty("mode", c.mode.name)
        addProperty("accent", c.accent.toHexColor())
        addProperty("dynamicColor", c.dynamicColor)
        addProperty("darkStyle", c.darkStyle.name)
        addProperty("tint", c.tint)
        addProperty("fontScale", c.fontScale.name)
        c.detailTitleSizeSp?.let { addProperty("detailTitleSizeSp", it) }
        addProperty("homeCategorySpacingDp", c.homeCategorySpacingDp)
        addProperty("filterItemSpacingDp", c.filterItemSpacingDp)
        addProperty("corner", c.corner.name)
        addProperty("motion", c.motion.name)
        addProperty("haptics", c.haptics)
        addProperty("navLabels", c.navLabels)
        add("navigation", NavigationCodec.encodeObject(c.navigation))
        add("navigationPresets", NavigationCodec.encodePresets(c.navigationPresets))
        addProperty("brandColors", c.brandColors)
        add("customColors", JsonArray().apply { c.customColors.forEach { add(it.toHexColor()) } })
    }.toString()

    /** 必须是带 accent 的 JSON 对象，否则视为无效（防止误粘贴任意文本） */
    fun decode(text: String): ThemeConfig? = runCatching {
        if (text.length > 524_288) return null
        val o = JsonParser.parseString(text.trim()).asJsonObject
        val accent = o.string("accent")?.let(::parseHexColor) ?: return null
        val d = ThemeConfig()
        val style = o.enumOf("uiStyle", d.uiStyle)
        val navLabels = o.bool("navLabels", d.navLabels)
        val legacyNavigation = legacyNavigationConfig(style, navLabels)
        normalizeTheme(ThemeConfig(
            uiStyle = style,
            mode = o.enumOf("mode", d.mode),
            accent = accent,
            dynamicColor = o.bool("dynamicColor", d.dynamicColor),
            darkStyle = o.enumOf("darkStyle", d.darkStyle),
            tint = (o.string("tint")?.toFloatOrNull() ?: d.tint).coerceIn(0f, 1f),
            fontScale = o.enumOf("fontScale", d.fontScale),
            detailTitleSizeSp = o.string("detailTitleSizeSp")?.toIntOrNull()
                ?.coerceIn(ThemeConfig.DETAIL_TITLE_SIZE_RANGE),
            homeCategorySpacingDp = (o.string("homeCategorySpacingDp")?.toIntOrNull() ?: d.homeCategorySpacingDp)
                .coerceIn(ThemeConfig.ITEM_SPACING_RANGE),
            filterItemSpacingDp = (o.string("filterItemSpacingDp")?.toIntOrNull() ?: d.filterItemSpacingDp)
                .coerceIn(ThemeConfig.ITEM_SPACING_RANGE),
            corner = o.enumOf("corner", d.corner),
            motion = o.enumOf("motion", d.motion),
            haptics = o.bool("haptics", d.haptics),
            navLabels = navLabels,
            navigation = o.get("navigation")?.takeIf { it.isJsonObject }?.asJsonObject
                ?.let { NavigationCodec.decodeObject(it, legacyNavigation) } ?: legacyNavigation,
            navigationPresets = NavigationCodec.decodePresets(o.get("navigationPresets")),
            brandColors = o.bool("brandColors", d.brandColors),
            customColors = o.get("customColors")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { e -> e.takeIf { it.isJsonPrimitive }?.asString?.let(::parseHexColor) }
                ?.distinct()?.take(ThemeState.MAX_CUSTOM_COLORS)
                .orEmpty(),
        ))
    }.getOrNull()

    private fun JsonObject.string(key: String): String? =
        get(key)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.bool(key: String, fallback: Boolean): Boolean =
        when (string(key)?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> fallback
        }

    private inline fun <reified E : Enum<E>> JsonObject.enumOf(key: String, fallback: E): E {
        val name = string(key) ?: return fallback
        return enumValues<E>().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: fallback
    }
}

/** "#RRGGBB" / "RRGGBB" / "#AARRGGBB" → 不透明 ARGB；格式不对返回 null */
fun parseHexColor(text: String): Int? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 && hex.length != 8) return null
    val value = hex.toLongOrNull(16) ?: return null
    return value.toInt() or 0xFF000000.toInt()
}

fun Int.toHexColor(): String = "#%06X".format(this and 0xFFFFFF)
