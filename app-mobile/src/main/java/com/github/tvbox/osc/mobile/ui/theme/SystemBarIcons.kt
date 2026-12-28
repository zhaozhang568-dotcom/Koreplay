package com.github.tvbox.osc.mobile.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

enum class SystemBarIconPriority { Wallpaper, Home, Page }

/** 转场中保留的退出页面不再控制窗口图标，所有权立即交给目标页面。 */
internal val LocalSystemBarIconClaimsEnabled = compositionLocalOf { true }

/** Higher layers win even when a background is recreated during a page transition. */
object SystemBarIcons {
    data class Appearance(val lightStatusIcons: Boolean, val lightNavigationIcons: Boolean)

    class Claim(lightIcons: Boolean) {
        internal var appearance by mutableStateOf(Appearance(lightIcons, lightIcons))
        internal var priority by mutableStateOf(SystemBarIconPriority.Page)
    }

    val claims = mutableStateListOf<Claim>()
    private val observers = mutableSetOf<() -> Unit>()

    /** Equal priorities retain the order in which their pages were mounted. */
    val effective: Appearance?
        get() = claims.asReversed().maxByOrNull { it.priority.ordinal }?.appearance

    // UI 1.0.11 links the original Boolean getter by its JVM descriptor.
    @JvmName("getEffective")
    fun legacyEffective(): Boolean? = effective?.lightStatusIcons

    internal fun update(claim: Claim, appearance: Appearance, priority: SystemBarIconPriority) {
        val changed = claim.appearance != appearance || claim.priority != priority || claim !in claims
        claim.appearance = appearance
        claim.priority = priority
        if (claim !in claims) claims.add(claim)
        if (changed) notifyObservers()
    }

    internal fun remove(claim: Claim) {
        if (claims.remove(claim)) notifyObservers()
    }

    internal fun observe(observer: () -> Unit): () -> Unit {
        observers.add(observer)
        return { observers.remove(observer) }
    }

    private fun notifyObservers() {
        observers.toList().forEach { it() }
    }
}

/**
 * 声明当前页面背景该用浅色还是深色系统栏图标，状态栏与导航栏一起切换。
 * 值变化原地更新，保持栈内位置。
 */
@Composable
fun SystemBarIconClaim(lightIcons: Boolean) {
    SystemBarIconClaim(lightStatusIcons = lightIcons, lightNavigationIcons = lightIcons)
}

@Composable
fun SystemBarIconClaim(
    lightStatusIcons: Boolean,
    lightNavigationIcons: Boolean,
    priority: SystemBarIconPriority = SystemBarIconPriority.Page,
) {
    if (!LocalSystemBarIconClaimsEnabled.current) return
    val claim = remember { SystemBarIcons.Claim(lightStatusIcons) }
    SideEffect {
        SystemBarIcons.update(claim, SystemBarIcons.Appearance(lightStatusIcons, lightNavigationIcons), priority)
    }
    DisposableEffect(claim) {
        onDispose { SystemBarIcons.remove(claim) }
    }
}

/** Updates and removals apply before the next draw, including child effects in this composition. */
@Composable
internal fun SystemBarIconApplier(
    defaultLightIcons: Boolean,
    apply: (lightStatusIcons: Boolean, lightNavigationIcons: Boolean) -> Unit,
) {
    val currentDefault = rememberUpdatedState(defaultLightIcons)
    val currentApply = rememberUpdatedState(apply)
    val applyCurrent = remember {
        {
            val appearance = SystemBarIcons.effective
            currentApply.value(
                appearance?.lightStatusIcons ?: currentDefault.value,
                appearance?.lightNavigationIcons ?: currentDefault.value,
            )
        }
    }
    DisposableEffect(applyCurrent) {
        val stopObserving = SystemBarIcons.observe(applyCurrent)
        onDispose { stopObserving() }
    }
    SideEffect { applyCurrent() }
}

/** 背景色明暗粗判：均亮 < 0.5 视为深色底（浅色图标） */
internal fun Color.isDarkTone(): Boolean = (red + green + blue) / 3f < 0.5f
