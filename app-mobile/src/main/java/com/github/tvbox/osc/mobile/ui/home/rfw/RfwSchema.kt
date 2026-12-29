package com.github.tvbox.osc.mobile.ui.home.rfw

/**
 * 宿主组件的参数表，用于语法检查。
 * core.widgets 部分由 rfw 1.1.3 的 core_widgets.dart 逐项抽取，peek.home 部分对照 peek_custom_home.dart。
 *
 * 类型码：D 小数、I 整数、S 字符串、B 布尔、C 颜色（整数）、A 对齐 {x,y}、P 边距 [..]、R 圆角 [..]、
 * M 对象、L 列表、W 组件、WL 组件列表、E 事件、T 文本（字符串或字符串数组）
 */
object RfwSchema {

    val WIDGETS: Map<String, Map<String, String>> = mapOf(
        "AnimationDefaults" to mapOf("duration" to "I", "curve" to "S", "child" to "W"),
        "Align" to mapOf("widthFactor" to "D", "heightFactor" to "D", "duration" to "I", "curve" to "S", "alignment" to "A", "onEnd" to "E", "child" to "W"),
        "AspectRatio" to mapOf("aspectRatio" to "D", "child" to "W"),
        "Center" to mapOf("widthFactor" to "D", "heightFactor" to "D", "child" to "W"),
        "ClipRRect" to mapOf("borderRadius" to "R", "clipBehavior" to "S", "child" to "W"),
        "ColoredBox" to mapOf("color" to "C", "child" to "W"),
        "Column" to mapOf("mainAxisAlignment" to "S", "mainAxisSize" to "S", "crossAxisAlignment" to "S", "textDirection" to "S", "verticalDirection" to "S", "textBaseline" to "S", "children" to "WL"),
        "Container" to mapOf("width" to "D", "height" to "D", "duration" to "I", "curve" to "S", "alignment" to "A", "padding" to "P", "color" to "C", "decoration" to "M", "foregroundDecoration" to "M", "constraints" to "M", "margin" to "P", "transform" to "L", "transformAlignment" to "A", "clipBehavior" to "S", "onEnd" to "E", "child" to "W"),
        "DefaultTextStyle" to mapOf("softWrap" to "B", "maxLines" to "I", "duration" to "I", "curve" to "S", "style" to "M", "textAlign" to "S", "overflow" to "S", "textWidthBasis" to "S", "textHeightBehavior" to "M", "onEnd" to "E", "child" to "W"),
        "Directionality" to mapOf("textDirection" to "S", "child" to "W"),
        "Expanded" to mapOf("flex" to "I", "child" to "W"),
        "Flexible" to mapOf("flex" to "I", "fit" to "S", "child" to "W"),
        "FittedBox" to mapOf("fit" to "S", "alignment" to "A", "clipBehavior" to "S", "child" to "W"),
        "FractionallySizedBox" to mapOf("widthFactor" to "D", "heightFactor" to "D", "alignment" to "A", "child" to "W"),
        "GestureDetector" to mapOf("behavior" to "S", "onTap" to "E", "onTapDown" to "E", "onTapUp" to "E", "onTapCancel" to "E", "onDoubleTap" to "E", "onLongPress" to "E", "child" to "W"),
        "GridView" to mapOf("reverse" to "B", "primary" to "B", "shrinkWrap" to "B", "addAutomaticKeepAlives" to "B", "addRepaintBoundaries" to "B", "addSemanticIndexes" to "B", "cacheExtent" to "D", "semanticChildCount" to "I", "restorationId" to "S", "scrollDirection" to "S", "padding" to "P", "gridDelegate" to "M", "dragStartBehavior" to "S", "keyboardDismissBehavior" to "S", "clipBehavior" to "S", "children" to "WL"),
        "Icon" to mapOf("size" to "D", "semanticLabel" to "S", "color" to "C", "textDirection" to "S", "icon" to "I", "fontFamily" to "S", "matchTextDirection" to "B"),
        "IconTheme" to mapOf("child" to "W", "color" to "C", "opacity" to "D", "size" to "D"),
        "IntrinsicHeight" to mapOf("child" to "W"),
        "IntrinsicWidth" to mapOf("width" to "D", "height" to "D", "child" to "W"),
        "Image" to mapOf("semanticLabel" to "S", "excludeFromSemantics" to "B", "width" to "D", "height" to "D", "matchTextDirection" to "B", "gaplessPlayback" to "B", "isAntiAlias" to "B", "color" to "C", "blendMode" to "S", "fit" to "S", "alignment" to "A", "repeat" to "S", "centerSlice" to "M", "filterQuality" to "S", "source" to "S", "scale" to "D"),
        "ListBody" to mapOf("reverse" to "B", "mainAxis" to "S", "children" to "WL"),
        "ListView" to mapOf("reverse" to "B", "primary" to "B", "shrinkWrap" to "B", "itemExtent" to "D", "addAutomaticKeepAlives" to "B", "addRepaintBoundaries" to "B", "addSemanticIndexes" to "B", "cacheExtent" to "D", "semanticChildCount" to "I", "restorationId" to "S", "scrollDirection" to "S", "padding" to "P", "clipBehavior" to "S", "dragStartBehavior" to "S", "keyboardDismissBehavior" to "S", "prototypeItem" to "W", "children" to "WL"),
        "Opacity" to mapOf("opacity" to "D", "alwaysIncludeSemantics" to "B", "duration" to "I", "curve" to "S", "onEnd" to "E", "child" to "W"),
        "Padding" to mapOf("duration" to "I", "curve" to "S", "padding" to "P", "onEnd" to "E", "child" to "W"),
        "Placeholder" to mapOf("strokeWidth" to "D", "placeholderWidth" to "D", "placeholderHeight" to "D", "color" to "C"),
        "Positioned" to mapOf("start" to "D", "top" to "D", "end" to "D", "bottom" to "D", "width" to "D", "height" to "D", "duration" to "I", "curve" to "S", "onEnd" to "E", "child" to "W"),
        "Rotation" to mapOf("turns" to "D", "duration" to "I", "curve" to "S", "alignment" to "A", "filterQuality" to "S", "onEnd" to "E", "child" to "W"),
        "Row" to mapOf("mainAxisAlignment" to "S", "mainAxisSize" to "S", "crossAxisAlignment" to "S", "textDirection" to "S", "verticalDirection" to "S", "textBaseline" to "S", "children" to "WL"),
        "SafeArea" to mapOf("left" to "B", "top" to "B", "right" to "B", "bottom" to "B", "maintainBottomViewPadding" to "B", "minimum" to "P", "child" to "W"),
        "Scale" to mapOf("scale" to "D", "duration" to "I", "curve" to "S", "alignment" to "A", "filterQuality" to "S", "onEnd" to "E", "child" to "W"),
        "SingleChildScrollView" to mapOf("reverse" to "B", "primary" to "B", "restorationId" to "S", "scrollDirection" to "S", "padding" to "P", "dragStartBehavior" to "S", "clipBehavior" to "S", "keyboardDismissBehavior" to "S", "child" to "W"),
        "SizedBox" to mapOf("width" to "D", "height" to "D", "child" to "W"),
        "SizedBoxExpand" to mapOf("child" to "W"),
        "SizedBoxShrink" to mapOf("child" to "W"),
        "Spacer" to mapOf("flex" to "I"),
        "Stack" to mapOf("alignment" to "A", "textDirection" to "S", "fit" to "S", "clipBehavior" to "S", "children" to "WL"),
        "Text" to mapOf("text" to "T", "textScaleFactor" to "D", "softWrap" to "B", "maxLines" to "I", "semanticsLabel" to "S", "style" to "M", "strutStyle" to "M", "textAlign" to "S", "textDirection" to "S", "locale" to "M", "overflow" to "S", "textWidthBasis" to "S", "textHeightBehavior" to "M"),
        "Wrap" to mapOf("spacing" to "D", "runSpacing" to "D", "direction" to "S", "alignment" to "S", "runAlignment" to "S", "crossAxisAlignment" to "S", "textDirection" to "S", "verticalDirection" to "S", "clipBehavior" to "S", "children" to "WL"),
        // peek.home
        "PeekThemeInspector" to mapOf("name" to "S", "line" to "I", "child" to "W"),
        // fadeBottom / fadeLeft / fadeLeftMin / drift / parallax / dropShadow 是壳子扩展
        "T4Image" to mapOf(
            "url" to "S", "fit" to "S", "alignment" to "S", "placeholderColor" to "C", "useOldImageOnUrlChange" to "B",
            "fadeBottom" to "D", "fadeBottomCurve" to "S", "fadeLeft" to "D", "fadeLeftMin" to "D", "drift" to "B", "blur" to "D",
            "trailerPreview" to "B", "parallax" to "D", "dropShadow" to "B",
        ),
        "PeekMdbRatings" to mapOf("tmdbId" to "I", "isMovie" to "B", "color" to "C", "alignment" to "A"),
        "PeekTrailerSlide" to mapOf("tmdbId" to "I", "isMovie" to "B", "poster" to "W", "child" to "W"),
        "PeekCarousel" to mapOf(
            "children" to "WL", "autoPlay" to "B", "style" to "S", "showIndicators" to "B", "indicatorAlignment" to "S",
            "interval" to "I", "viewportFraction" to "D", "activeColor" to "C", "inactiveColor" to "C", "stackScale" to "D",
            "stackOpacity" to "D", "stackOffset" to "D", "stackRotation" to "D", "syncImmersivePalette" to "B",
            // 壳子扩展：style 多一个 "bleed"（通栏转场），指示器位置可调
            "indicatorInset" to "D", "indicatorBottom" to "D", "paused" to "B",
        ),
        // 独立背景与子轮播共用滑动进度和预告片，背景可延伸到轮播下方的首分区。
        "PeekCarouselScene" to mapOf("backgrounds" to "WL", "backgroundHeight" to "D", "child" to "W"),
        "PeekGlass" to mapOf(
            "child" to "W", "blur" to "D", "radius" to "D", "tintColor" to "C", "borderColor" to "C",
            "material" to "S", "refraction" to "D", "elevation" to "D",
        ),
        "PeekImmersiveScaffold" to mapOf("imageUrl" to "S", "primaryColor" to "C", "secondaryColor" to "C", "backgroundColor" to "C", "child" to "W"),
        "PeekImmersiveHero" to mapOf(
            "imageUrl" to "S", "primaryColor" to "C", "secondaryColor" to "C", "backgroundColor" to "C", "fit" to "S",
            "portraitFit" to "S", "landscapeFit" to "S", "portraitAlignment" to "S", "landscapeAlignment" to "S", "child" to "W",
        ),
        "PeekImmersiveBackdrop" to mapOf("imageUrl" to "S", "primaryColor" to "C", "secondaryColor" to "C", "backgroundColor" to "C"),
        "PeekStickyGrid" to mapOf(
            "hero" to "W", "pinnedHeader" to "W", "sectionHeader" to "W", "empty" to "W", "children" to "WL",
            "heroHeight" to "D", "pinnedHeight" to "D", "sectionHeight" to "D", "crossAxisCount" to "I", "childAspectRatio" to "D",
            "mainAxisSpacing" to "D", "crossAxisSpacing" to "D", "horizontalPadding" to "D", "bottomPadding" to "D",
            // 壳子扩展：heroHeight 填负数 = 按内容自适应；悬浮顶栏让位；滚动后浮出的精简条
            "topPadding" to "D", "collapsedHeader" to "W", "collapsedHeight" to "D", "keepScrollWhenEmpty" to "B",
            // 壳子扩展：顶部下拉刷新
            "onRefresh" to "E", "refreshing" to "B", "refreshColor" to "C", "refreshBackground" to "C",
            // 壳子扩展：轮播贴顶（钻到状态栏下）+ 吸顶栏底色
            "heroBleedTop" to "B", "pinnedBackground" to "C",
        ),
        // 壳子扩展：原地变形的液态玻璃块（胶囊 ↔ 面板）
        "PeekMorph" to mapOf(
            "open" to "B", "onDismiss" to "E", "alignment" to "S", "padding" to "P", "safeArea" to "B", "fillWidth" to "B",
            "radius" to "D", "expandedRadius" to "D", "tintColor" to "C", "expandedTintColor" to "C",
            "borderColor" to "C", "blur" to "D", "expandedBlur" to "D", "material" to "S", "expandedMaterial" to "S",
            "refraction" to "D", "elevation" to "D", "scrimColor" to "C",
            "stiffness" to "D", "damping" to "D", "collapsed" to "W", "expanded" to "W", "hideWhenCollapsed" to "B",
        ),
        // 壳子扩展：抽屉 / 底部弹层
        "PeekDrawer" to mapOf(
            "open" to "B", "side" to "S", "onDismiss" to "E", "scrimColor" to "C", "duration" to "I", "child" to "W",
        ),
    )

    /** _handleEvent 认识的事件 */
    val EVENTS: Set<String> = setOf(
        "showNativeAppBar", "selectType", "selectFilter", "toggleFilters", "showCategoryPicker", "showFilterPicker",
        "cycleDisplayStyle", "showDisplayStylePicker", "openSearch", "openPush", "openHistory", "openFavorite",
        "showSourcePicker", "showApiConfigPicker", "openItem", "openRecommend", "longPressItem", "refresh", "loadMore",
        "navigateBack",
        // 壳子扩展：二级分类页、分区条目、回到顶部
        "openCategory", "closeCategory", "openSectionItem", "scrollToTop",
        // 壳子扩展：多风格切换、强制刷新接口（接口按钮的长按会自动补上，也可以自己绑）
        "selectSkin", "refreshApi",
    )

    /** 主题里常用到的字段名在 data.home 里的位置，给“字段拼错”提示用 */
    val HOME_FIELDS: Set<String> by lazy {
        RfwHomeData.build(
            com.github.tvbox.osc.mobile.data.HomeUiState(),
            "", 400.0, 800.0, RfwImmersive(), RfwSchemeColors.Baseline,
        ).keys
    }

    /** 小数参数里放整数时 PeekPro 会忽略：这些尺寸值写错是最常见的“我改了没反应” */
    fun expectsDouble(widget: String, arg: String): Boolean = WIDGETS[widget]?.get(arg) == "D"

    fun expectsInt(widget: String, arg: String): Boolean = WIDGETS[widget]?.get(arg).let { it == "I" || it == "C" }
}
