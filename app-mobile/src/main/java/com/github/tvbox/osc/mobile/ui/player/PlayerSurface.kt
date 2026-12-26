package com.github.tvbox.osc.mobile.ui.player

import android.graphics.Outline
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * The player host is a single Android view. It can move between the detail
 * player and the in-app mini window, so the new container must take ownership
 * before the old one is removed. A plain AndroidView(factory = { session.host })
 * cannot do that: adding a view that still has a parent throws.
 *
 * [active] prevents a page that is animating out inside AnimatedContent from
 * stealing [PlayerSession.host] back out of the newly mounted mini window on a
 * tick recomposition.
 */
@Composable
internal fun PlayerSurface(
    session: PlayerSession,
    modifier: Modifier = Modifier,
    active: Boolean = true,
    clipCornerRadius: Dp = 0.dp,
    surfaceSyncKey: Any? = null,
) {
    val cornerRadiusPx = with(LocalDensity.current) { clipCornerRadius.toPx() }
    AndroidView(
        modifier = modifier,
        factory = { context ->
            FrameLayout(context).also { container ->
                applyCornerOutline(container, cornerRadiusPx)
                if (active) attachPlayerHost(container, session.host)
            }
        },
        update = { container ->
            applyCornerOutline(container, cornerRadiusPx)
            if (active) {
                attachPlayerHost(container, session.host)
                if (surfaceSyncKey != null) {
                    syncSurfacePosition(container, session)
                }
            }
        },
        onRelease = { container ->
            if (session.host.parent === container) {
                container.removeView(session.host)
            }
        },
    )
}

private fun syncSurfacePosition(container: FrameLayout, session: PlayerSession) {
    // Compose's absoluteOffset moves AndroidViewHolder without forcing an inner
    // SurfaceView layout traversal on some API 31-33 devices; trigger one so
    // SurfaceFlinger commits the updated window coordinates immediately.
    container.requestLayout()
    session.host.requestLayout()
    session.videoView.surfaceView?.requestLayout()
    container.invalidate()
}

private fun applyCornerOutline(container: FrameLayout, radiusPx: Float) {
    val tag = container.tag as? Float
    if (tag == radiusPx) return
    container.tag = radiusPx
    if (radiusPx > 0f) {
        container.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        container.clipToOutline = true
    } else {
        container.outlineProvider = ViewOutlineProvider.BACKGROUND
        container.clipToOutline = false
    }
}

private fun attachPlayerHost(container: FrameLayout, host: View) {
    if (host.parent === container) return
    (host.parent as? ViewGroup)?.removeView(host)
    container.removeAllViews()
    container.addView(
        host,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )
}
