package com.github.tvbox.osc.mobile.ui.player

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.github.tvbox.osc.mobile.ui.adaptive.releaseOrientation
import com.github.tvbox.osc.mobile.ui.theme.HideSystemBars

internal enum class FullscreenOrientation(val label: String) {
    AUTO("自动"), LANDSCAPE("横屏"), PORTRAIT("竖屏");

    fun requestedOrientation(videoAspect: Float): Int = when (this) {
        LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        AUTO -> if (videoAspect > 0f && videoAspect < 1f) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
}

/** 进入全屏时读取偏好；旋转按钮只覆盖本次全屏，退出后把方向交还给系统。 */
@Composable
internal fun rememberFullscreenRotation(fullscreen: Boolean, videoAspect: Float): () -> Unit {
    val activity = LocalActivity.current
    if (!fullscreen || activity == null) return {}

    var orientation by remember { mutableStateOf(PlaybackPrefs.fullscreenOrientation) }
    // TV 版：全屏恒横屏，竖屏视频也横屏播（两侧黑边），不跟随竖屏偏好/自动竖屏
    val tvMode = com.github.tvbox.osc.mobile.ui.tv.TvMode.isTv(activity)
    val requested = if (tvMode) {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    } else {
        orientation.requestedOrientation(videoAspect)
    }
    HideSystemBars()
    DisposableEffect(activity) {
        onDispose {
            activity.releaseOrientation()
        }
    }
    LaunchedEffect(activity, requested) { activity.requestedOrientation = requested }
    return {
        // TV 下旋转按钮不切竖屏
        if (!tvMode) {
            orientation = if (activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
                FullscreenOrientation.LANDSCAPE
            } else {
                FullscreenOrientation.PORTRAIT
            }
        }
    }
}
