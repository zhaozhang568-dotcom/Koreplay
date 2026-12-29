package com.github.tvbox.osc.mobile.ui

import android.graphics.drawable.ColorDrawable
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.tvbox.osc.mobile.MainActivity
import com.github.tvbox.osc.mobile.ui.settings.InternalLoginGate
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconApplier
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.theme.isDark

/** 主题外壳：沉浸页声明栈顶优先，无声明跟随深浅模式 */
@Composable
fun KoreplayApp(onDecline: () -> Unit = {}) {
    val config by ThemeState.config.collectAsStateWithLifecycle()
    val dark = config.isDark()
    val context = LocalContext.current
    val activity = context as? MainActivity
    DisposableEffect(activity) {
        activity?.registerHomeUpdateUi()
        onDispose {}
    }
    val pluginManagerVisibleState = if (activity != null) {
        activity.pluginManagerVisible.collectAsStateWithLifecycle()
    } else {
        null
    }
    val pluginManagerVisible = pluginManagerVisibleState?.value == true
    val window = (context as? ComponentActivity)?.window
    LaunchedEffect(config.mode, config.darkStyle, dark) {
        ThemeState.syncAppNightMode(context, config.mode)
        window?.setBackgroundDrawable(ColorDrawable(ThemeState.launchBackgroundArgb(dark, config.darkStyle)))
    }
    val systemBarController = remember(window) {
        window?.let { WindowCompat.getInsetsController(it, it.decorView) }
    }
    SystemBarIconApplier(defaultLightIcons = dark) { lightStatusIcons, lightNavigationIcons ->
        systemBarController?.let { controller ->
            val darkStatusIcons = !lightStatusIcons
            val darkNavigationIcons = !lightNavigationIcons
            if (controller.isAppearanceLightStatusBars != darkStatusIcons) {
                controller.isAppearanceLightStatusBars = darkStatusIcons
            }
            if (controller.isAppearanceLightNavigationBars != darkNavigationIcons) {
                controller.isAppearanceLightNavigationBars = darkNavigationIcons
            }
        }
    }

    // TV 版：判定结果下发全树；TV 下默认 clickable 聚焦有描边+放大，遥控看得清焦点。
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.rememberIsTv()
    val defaultIndication = androidx.compose.foundation.LocalIndication.current
    val tvIndication = remember(config) {
        com.github.tvbox.osc.mobile.ui.tv.TvFocusIndication(
            androidx.compose.ui.graphics.Color(0xFFFF2E88),
        )
    }
    KoreplayTheme(config) {
        androidx.compose.runtime.CompositionLocalProvider(
            com.github.tvbox.osc.mobile.ui.tv.LocalTvMode provides tvMode,
            androidx.compose.foundation.LocalIndication provides
                if (tvMode) tvIndication else defaultIndication,
        ) {
        // Internal build: splash, then straight to login.
        SplashGate {
        InternalLoginGate {
            MobileRoot()
            if (activity != null && pluginManagerVisible) {
                activity.PluginToolsContent()
            }
        }
        }
        }
    }
}
