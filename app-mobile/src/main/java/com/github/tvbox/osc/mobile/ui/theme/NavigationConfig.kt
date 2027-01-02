package com.github.tvbox.osc.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import com.github.tvbox.osc.mobile.ui.navigation.contrastRatio
import com.github.tvbox.osc.mobile.ui.navigation.resolveForeground
import com.github.tvbox.osc.mobile.ui.navigation.resolveNavRawColors
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationConfigTest {
    @Test fun oldThemesRetainTheirStyleAndHiddenLabelsWithoutEnablingCustomization() {
        for (style in UiStyle.entries) {
            val restored = requireNotNull(ThemeCodec.decode("""{"v":1,"accent":"#B9821A","uiStyle":"${style.name}","navLabels":false}"""))
            assertEquals(style, restored.uiStyle)
            assertFalse(restored.navLabels)
            assertFalse(restored.navigation.enabled)
            assertEquals(NavLabels.NEVER, restored.navigation.labels)
            assertEquals(if (style == UiStyle.MODERN) NavMaterial.LIQUID else NavMaterial.FROSTED, restored.navigation.material)
        }
    }

    @Test fun independentShareRoundTripsEveryConfigFamilyAndDarkOverrides() {
        val original = NavigationConfig(
            enabled = true, layout = NavLayout.SPLIT, material = NavMaterial.GRADIENT,
            labels = NavLabels.SELECTED, iconStyle = NavIconStyle.FILLED, indicator = NavIndicator.LINE,
            position = NavPosition.SIDE, alignment = NavAlignment.END, railOnRight = true,
            heightDp = 72, sideMarginDp = 24, bottomGapDp = 16, widthPercent = 86, maxWidthDp = 720,
            cornerDp = 20, railWidthDp = 88, iconSizeDp = 26, labelSizeSp = 12, labelGapDp = 6,
            itemGapDp = 5, horizontalLabels = true, expandSelected = true, boldSelected = false,
            maxVisibleItems = 6, colorMode = NavColorMode.CUSTOM,
            lightColors = NavColors(0xFFEDEDED.toInt(), 0xFFABCDEF.toInt(), 0xFF112233.toInt(), 0xFF445566.toInt(),
                0xFF778899.toInt(), 0xFFCCDDFF.toInt(), 0xFF992211.toInt(), 0xFF445599.toInt()),
            darkColors = NavColors(background = 0xFF020304.toInt(), selected = 0xFFAAFFFF.toInt()),
            glass = NavGlass(.3f, .2f, .1f, .9f, .8f, .7f, .6f, 125, .4f, .1f, .25f, .75f, .04f),
            darkGlass = NavGlass(transmission = .2f, lightAngle = 45), gradientAngle = 220,
            borderWidthDp = 1.5f, indicatorOpacity = .7f, indicatorInsetDp = 7, indicatorBorder = 2f,
            autoContrast = false, motion = NavMotion.LIVELY, haptics = false, animateIcons = false,
            swipeToSwitch = true, hideOnScroll = true, reselectScrollTop = true, quickAction = NavQuickAction.PUSH,
            order = listOf("ext:zhuiju", "home", "channel", "settings"), hidden = setOf("shortDrama"),
            overflow = setOf("settings"), itemOverrides = mapOf("home" to NavItemOverride("我的影院", "movie")),
            startupKey = "last",
        )
        val code = NavigationCodec.encode(original)
        assertEquals(original, NavigationCodec.decode(code))
        assertFalse(code.contains("accent"))
        assertFalse(code.contains("navigationPresets"))
    }

    @Test fun invalidNumericValuesCannotProduceBrokenSizesOrNonFiniteEffects() {
        val config = normalizeNavigation(NavigationConfig(
            heightDp = Int.MIN_VALUE, sideMarginDp = Int.MAX_VALUE, bottomGapDp = -20,
            widthPercent = 999, maxWidthDp = 1, cornerDp = -1, railWidthDp = 200,
            iconSizeDp = 0, labelSizeSp = 80, labelGapDp = -3, itemGapDp = 200,
            maxVisibleItems = 0, gradientAngle = Int.MAX_VALUE,
            borderWidthDp = Float.NaN, indicatorOpacity = Float.POSITIVE_INFINITY,
            indicatorInsetDp = -2, indicatorBorder = Float.NEGATIVE_INFINITY,
            glass = NavGlass(transmission = Float.NaN, frost = Float.POSITIVE_INFINITY, refraction = -1f,
                grain = 5f, lightAngle = -50), darkGlass = NavGlass(highlight = Float.NaN),
        ))
        assertEquals(48, config.heightDp)
        assertEquals(64, config.sideMarginDp)
        assertEquals(0, config.bottomGapDp)
        assertEquals(100, config.widthPercent)
        assertEquals(240, config.maxWidthDp)
        assertEquals(0, config.cornerDp)
        assertEquals(120, config.railWidthDp)
        assertEquals(16, config.iconSizeDp)
        assertEquals(18, config.labelSizeSp)
        assertEquals(0, config.labelGapDp)
        assertEquals(24, config.itemGapDp)
        // 0 是「自动」，保持；负数归成自动，其余夹到 3..7
        assertEquals(0, config.maxVisibleItems)
        assertEquals(0, normalizeNavigation(NavigationConfig(maxVisibleItems = -4)).maxVisibleItems)
        assertEquals(3, normalizeNavigation(NavigationConfig(maxVisibleItems = 1)).maxVisibleItems)
        assertEquals(7, normalizeNavigation(NavigationConfig(maxVisibleItems = 99)).maxVisibleItems)
        assertEquals(360, config.gradientAngle)
        assertEquals(NavigationConfig().borderWidthDp, config.borderWidthDp)
        assertEquals(NavigationConfig().indicatorOpacity, config.indicatorOpacity)
        assertEquals(NavigationConfig().indicatorBorder, config.indicatorBorder)
        assertEquals(NavGlass().transmission, config.glass.transmission)
        assertEquals(NavGlass().frost, config.glass.frost)
        assertEquals(0f, config.glass.refraction)
        assertEquals(1f, config.glass.grain)
        assertEquals(0, config.glass.lightAngle)
        assertEquals(NavGlass().highlight, config.darkGlass!!.highlight)
        assertEquals(config, normalizeNavigation(config))
    }

    @Test fun hiddenAndOverflowNeverMakeHomeOrSettingsUnreachable() {
        val result = normalizeNavigation(NavigationConfig(
            order = listOf(" home ", "home", "ext:later", "settings", "invalid/path", ""),
            hidden = setOf("home", "settings", "channel", "shortDrama"),
            overflow = setOf("home", "settings", "channel", "ext:later"),
            startupKey = "channel",
        ))
        assertEquals(listOf("home", "ext:later", "settings"), result.order)
        assertEquals(setOf("channel", "shortDrama"), result.hidden)
        assertEquals(setOf("settings", "ext:later"), result.overflow)
        assertEquals("", result.startupKey)
    }

    @Test fun unknownEnumsAndMalformedOptionalFieldsFallBackWithoutDiscardingValidSettings() {
        val root = JsonParser.parseString(NavigationCodec.encode(NavigationConfig())).asJsonObject
        val nav = root.getAsJsonObject("navigation")
        nav.addProperty("layout", "future-layout")
        nav.addProperty("material", "frosted")
        nav.addProperty("heightDp", "999999999999999999999")
        nav.addProperty("borderWidthDp", "NaN")
        nav.addProperty("order", "not-a-list")
        nav.add("labels", JsonParser.parseString("{}"))
        nav.addProperty("enabled", true)
        val result = requireNotNull(NavigationCodec.decode(root.toString()))
        assertEquals(NavLayout.CAPSULE, result.layout)
        assertEquals(NavMaterial.FROSTED, result.material)
        assertEquals(96, result.heightDp)
        assertEquals(NavigationConfig().borderWidthDp, result.borderWidthDp)
        assertEquals(NavLabels.ALWAYS, result.labels)
        assertTrue(result.order.isEmpty())
        assertTrue(result.enabled)
    }

    @Test fun navigationImportsRejectUnrelatedThemeCodesAndUnsupportedVersions() {
        assertNull(NavigationCodec.decode("{}"))
        assertNull(NavigationCodec.decode(ThemeCodec.encode(ThemeConfig())))
        assertNull(NavigationCodec.decode("""{"format":"koreplay.navigation","version":2,"navigation":{}}"""))
        assertNull(NavigationCodec.decode("""{"format":"koreplay.navigation","version":1,"navigation":true}"""))
        assertNull(NavigationCodec.decode("[1, 2]"))
        assertNull(NavigationCodec.decode(" ".repeat(131_073)))
    }

    @Test fun labelsAreBoundedAndControlCharactersCannotSpoofDestinationNames() {
        val config = normalizeNavigation(NavigationConfig(
            itemOverrides = mapOf(
                "home" to NavItemOverride("  我的\n影院\u202e ", "home"),
                "settings" to NavItemOverride("😀".repeat(30), ""),
                "invalid/path" to NavItemOverride("bad", "home"),
            ),
            order = (1..200).map { "ext:item$it" },
            lightColors = NavColors(background = 0x00123456),
        ))
        assertEquals("我的 影院", config.itemOverrides.getValue("home").label)
        assertEquals(16, config.itemOverrides.getValue("settings").label.codePointCount(0, 32))
        assertEquals(128, config.order.size)
        assertFalse(config.itemOverrides.containsKey("invalid/path"))
        assertEquals(0xFF123456.toInt(), config.lightColors.background)
    }

    @Test fun presetLimitDoesNotPreventUpdatingAnExistingNameOrSilentlyDeleteSavedChoices() {
        val presets = (1..12).map { SavedNavigationPreset("preset$it", "方案$it", NavigationConfig()) }
        assertNull(savedNavigationPresets(presets, "第十三个", NavigationConfig(), "new"))
        assertNull(savedNavigationPresets(presets, "\n\u202e", NavigationConfig(), "new"))
        val replacement = NavigationConfig(enabled = true, layout = NavLayout.DOCKED)
        val updated = requireNotNull(savedNavigationPresets(presets, "方案4", replacement, "unused"))
        assertEquals(12, updated.size)
        assertEquals("preset4", updated.first().id)
        assertEquals(replacement, updated.first().config)
        assertEquals(presets.map { it.id }.toSet(), updated.map { it.id }.toSet())
    }

    @Test fun themeSharingCarriesCurrentNavigationAndSavedPresets() {
        val navigation = NavigationConfig(enabled = true, glass = NavGlass(refraction = .9f), hidden = setOf("channel"))
        val original = ThemeConfig(mode = ThemeMode.DARK, accent = 0xFF334455.toInt(), navigation = navigation,
            navigationPresets = listOf(SavedNavigationPreset("saved-one", "夜间玻璃", navigation)))
        val exported = ThemeCodec.encode(original)
        assertEquals(2, JsonParser.parseString(exported).asJsonObject.get("v").asInt)
        assertEquals(original, ThemeCodec.decode(exported))
    }

    @Test fun importingOldThemeAppliesItsAppearanceAndPreservesLocalPresetLibrary() {
        val localNavigation = NavigationConfig(enabled = true, layout = NavLayout.SPLIT)
        val localPreset = SavedNavigationPreset("my-glass", "我的玻璃", localNavigation)
        val current = ThemeConfig(navigation = localNavigation, navigationPresets = listOf(localPreset),
            customColors = listOf(0xFF112233.toInt()))
        val imported = requireNotNull(ThemeCodec.decode(
            """{"v":1,"accent":"#B9821A","mode":"DARK","uiStyle":"CLASSIC","navLabels":false}"""))

        val result = mergeImportedTheme(current, imported)

        assertEquals(listOf(localPreset), result.navigationPresets)
        assertEquals(current.customColors, result.customColors)
        assertEquals(ThemeMode.DARK, result.mode)
        assertEquals(0xFFB9821A.toInt(), result.accent)
        assertEquals(imported.navigation, result.navigation)
        assertFalse(result.navigation.enabled)
        assertEquals(NavLabels.NEVER, result.navigation.labels)
    }

    @Test fun importingThemeKeepsLocalPresetsOnIdOrNameConflictsAndAppendsNewPresets() {
        val localPreset = SavedNavigationPreset("local", "Glass", NavigationConfig(layout = NavLayout.SPLIT))
        val incomingNavigation = NavigationConfig(enabled = true, layout = NavLayout.DOCKED)
        val incomingPreset = SavedNavigationPreset("incoming", "简洁通栏", incomingNavigation)
        val imported = ThemeConfig(navigation = incomingNavigation, navigationPresets = listOf(
            SavedNavigationPreset("local", "同 ID 不同名字", NavigationConfig()),
            SavedNavigationPreset("same-name", " glass ", NavigationConfig()),
            incomingPreset,
        ))

        val result = mergeImportedTheme(ThemeConfig(navigationPresets = listOf(localPreset)), imported)

        assertEquals(listOf(localPreset, incomingPreset), result.navigationPresets)
        assertEquals(incomingNavigation, result.navigation)
        assertEquals(result, mergeImportedTheme(result, imported))
    }

    @Test fun importingThemeFillsRemainingPresetSlotsWithoutEvictingLocalPresets() {
        val localPresets = (1 until MAX_NAVIGATION_PRESETS).map {
            SavedNavigationPreset("local-$it", "本机方案$it", NavigationConfig())
        }
        val incomingPresets = (1..3).map {
            SavedNavigationPreset("imported-$it", "导入方案$it", NavigationConfig(layout = NavLayout.DOCKED))
        }
        val imported = ThemeConfig(navigationPresets = incomingPresets)

        val result = mergeImportedTheme(ThemeConfig(navigationPresets = localPresets), imported)

        assertEquals(MAX_NAVIGATION_PRESETS, result.navigationPresets.size)
        assertEquals(localPresets + incomingPresets.first(), result.navigationPresets)
        assertEquals(result.navigationPresets, mergeImportedTheme(result, imported).navigationPresets)
    }

    @Test fun presetImportNormalizesDuplicatesOversizedNamesAndInvalidConfigs() {
        val presets = listOf(
            SavedNavigationPreset("one", " Glass ", NavigationConfig(heightDp = 999)),
            SavedNavigationPreset("two", "glass", NavigationConfig()),
            SavedNavigationPreset("one", "duplicate-id", NavigationConfig()),
            SavedNavigationPreset("bad/id", "bad", NavigationConfig()),
            SavedNavigationPreset("long", "长".repeat(40), NavigationConfig()),
        )
        val restored = requireNotNull(ThemeCodec.decode(ThemeCodec.encode(ThemeConfig(navigationPresets = presets))))
        assertEquals(listOf("one", "long"), restored.navigationPresets.map { it.id })
        assertEquals(96, restored.navigationPresets.first().config.heightDp)
        assertEquals(24, restored.navigationPresets.last().name.length)
    }

    @Test fun legacyMaxVisibleItemsMigratesWithoutAddingAnUnneededMoreButton() {
        fun decode(json: String) = NavigationCodec.decodeObject(com.google.gson.JsonParser.parseString(json).asJsonObject)
        // 旧默认 5 → 自动（旧逻辑会把第 6 个入口挤进「更多」）
        assertEquals(0, decode("""{"maxVisibleItems":5}""").maxVisibleItems)
        // 改过的旧值：旧语义不含「更多」，换算成按钮数
        assertEquals(4, decode("""{"maxVisibleItems":3}""").maxVisibleItems)
        assertEquals(7, decode("""{"maxVisibleItems":7}""").maxVisibleItems)
        // 新键优先
        assertEquals(5, decode("""{"maxVisibleItems":3,"maxItems":5}""").maxVisibleItems)
        assertEquals(0, decode("""{}""").maxVisibleItems)
        // 往返只写新键
        val encoded = NavigationCodec.encodeObject(NavigationConfig(maxVisibleItems = 6))
        assertFalse(encoded.has("maxVisibleItems"))
        assertEquals(6, NavigationCodec.decodeObject(encoded).maxVisibleItems)
    }

    @Test fun highTransmissionLiquidGlassPreservesAccentWithoutCrushingToBlack() {
        val reportedJson = """{"format":"koreplay.navigation","version":1,"navigation":{"enabled":true,"layout":"CAPSULE","material":"LIQUID","labels":"ALWAYS","iconStyle":"OUTLINED","indicator":"PILL","position":"AUTO","alignment":"CENTER","railOnRight":false,"heightDp":56,"sideMarginDp":20,"bottomGapDp":8,"widthPercent":100,"maxWidthDp":560,"cornerDp":24,"railWidthDp":76,"iconSizeDp":22,"labelSizeSp":10,"labelGapDp":3,"itemGapDp":2,"horizontalLabels":false,"expandSelected":false,"boldSelected":false,"maxItems":0,"colorMode":"CUSTOM","lightColors":{},"darkColors":{},"glass":{"transmission":1.0,"frost":1.0,"tintStrength":0.2,"refraction":0.8,"thickness":0.85,"edgeWidth":0.72,"highlight":0.35,"lightAngle":315,"edgeLight":0.7,"dispersion":0.12,"innerShadow":0.15,"shadow":0.35,"grain":0.0},"gradientAngle":0,"borderWidthDp":0.6,"indicatorOpacity":0.18,"indicatorInsetDp":4,"indicatorBorder":0.4,"autoContrast":true,"motion":"FOLLOW","haptics":true,"animateIcons":true,"swipeToSwitch":false,"hideOnScroll":false,"reselectScrollTop":false,"quickAction":"SEARCH","optionalItems":[],"order":[],"hidden":[],"overflow":[],"itemOverrides":{},"startupKey":""}}"""
        val config = requireNotNull(NavigationCodec.decode(reportedJson))
        val cobalt = Color(AccentPresets.Default.argb)
        val raw = resolveNavRawColors(
            config = config,
            dark = false,
            surface = Color.White,
            pageBackground = Color(0xFFF0F3FA),
            primary = cobalt,
            primaryContainer = Color(0xFFDCE3FF),
            outlineVariant = Color(0xFFD6DAE3),
            accentLight = cobalt,
            accentDark = Color(0xFF93A8FF),
            wallpaperActive = false,
            wallpaperLightText = false,
        )
        assertTrue(raw.effectiveLight)
        assertEquals(0.2f, raw.tintAlpha, 0.001f)
        val resolved = resolveForeground(raw.selected, raw.selectedLabel, listOf(raw.effectiveBackground), enabled = true, light = raw.effectiveLight)
        assertEquals(cobalt, resolved.icon)
        assertEquals(cobalt, resolved.label)
    }

    @Test fun autoContrastImprovesUnreadableColorsAndFlipsPolarityForDarkCustomBar() {
        // 浅色底配亮黄色文字：开启自动对比后会压暗保证可读，关闭则保持原色
        val yellow = Color(0xFFFFFF00)
        val adjusted = resolveForeground(yellow, yellow, listOf(Color.White), enabled = true, light = true)
        assertTrue(contrastRatio(adjusted.icon, Color.White) >= 3f)
        assertTrue(contrastRatio(adjusted.label, Color.White) >= 4.5f)
        val rawOff = resolveForeground(yellow, yellow, listOf(Color.White), enabled = false, light = true)
        assertEquals(yellow, rawOff.icon)
        assertEquals(yellow, rawOff.label)

        // 浅色主题下把导航底色改成纯黑：默认主色应切到深色强调色，默认描边在纯色模式下用 outlineVariant 而非白边
        val darkBar = NavigationConfig(
            enabled = true,
            material = NavMaterial.SOLID,
            colorMode = NavColorMode.CUSTOM,
            lightColors = NavColors(background = 0xFF181A20.toInt()),
        )
        val accentDark = Color(0xFF93A8FF)
        val outline = Color(0xFFD6DAE3)
        val resolved = resolveNavRawColors(
            config = darkBar,
            dark = false,
            surface = Color.White,
            pageBackground = Color(0xFFF0F3FA),
            primary = Color(AccentPresets.Default.argb),
            primaryContainer = Color(0xFFDCE3FF),
            outlineVariant = outline,
            accentLight = Color(AccentPresets.Default.argb),
            accentDark = accentDark,
            wallpaperActive = false,
            wallpaperLightText = false,
        )
        assertFalse(resolved.effectiveLight)
        assertEquals(accentDark, resolved.selected)
        assertEquals(outline, resolved.border)
    }

    @Test fun applyingAppearancePresetPreservesColorsPositionAndInteractionPreferences() {
        val custom = NavigationConfig(
            enabled = true,
            position = NavPosition.SIDE,
            railOnRight = true,
            railWidthDp = 92,
            maxVisibleItems = 5,
            colorMode = NavColorMode.CUSTOM,
            lightColors = NavColors(background = 0xFF223344.toInt(), selected = 0xFFFF8800.toInt()),
            darkColors = NavColors(background = 0xFF0A0B0C.toInt()),
            autoContrast = false,
            motion = NavMotion.LIVELY,
            haptics = false,
            animateIcons = false,
            swipeToSwitch = true,
            hideOnScroll = true,
            reselectScrollTop = true,
            order = listOf("home", "settings"),
            startupKey = "last",
        )
        val flat = custom.withPreset(NavigationPreset.FLAT)
        assertEquals(NavLayout.DOCKED, flat.layout)
        assertEquals(NavMaterial.SOLID, flat.material)
        assertEquals(0, flat.cornerDp)
        assertEquals(custom.colorMode, flat.colorMode)
        assertEquals(custom.lightColors, flat.lightColors)
        assertEquals(custom.darkColors, flat.darkColors)
        assertEquals(custom.autoContrast, flat.autoContrast)
        assertEquals(custom.position, flat.position)
        assertEquals(custom.railOnRight, flat.railOnRight)
        assertEquals(custom.railWidthDp, flat.railWidthDp)
        assertEquals(custom.maxVisibleItems, flat.maxVisibleItems)
        assertEquals(custom.motion, flat.motion)
        assertEquals(custom.haptics, flat.haptics)
        assertEquals(custom.swipeToSwitch, flat.swipeToSwitch)
        assertEquals(custom.hideOnScroll, flat.hideOnScroll)
        assertEquals(custom.reselectScrollTop, flat.reselectScrollTop)
        assertEquals(custom.order, flat.order)
        assertEquals(custom.startupKey, flat.startupKey)
        assertEquals(flat, flat.withPreset(NavigationPreset.FLAT))
    }
}
