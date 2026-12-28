package com.github.tvbox.osc.mobile.plugins.vpm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.github.tvbox.osc.mobile.extension.MobileExtensions
import com.github.tvbox.osc.mobile.ui.theme.KoreplayTheme
import com.github.tvbox.osc.mobile.ui.theme.ThemeState
import com.github.tvbox.osc.mobile.ui.theme.SystemBarIconApplier
import com.github.tvbox.osc.mobile.ui.theme.isDark
import androidx.core.view.WindowCompat

/** 由对应阅读扩展绘制 VPM 推送内容，保持正式包扩展边界和横竖屏重建。 */
class VpmReaderActivity : ComponentActivity(), me.jessyan.autosize.internal.CancelAdapt {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val moduleId = intent.getStringExtra(EXTRA_MODULE).orEmpty()
        val mediaId = intent.getStringExtra(EXTRA_MEDIA).orEmpty()
        val kind = intent.getStringExtra(EXTRA_KIND).orEmpty()
        val chapter = intent.getStringExtra(EXTRA_CHAPTER).orEmpty()
        val position = intent.getIntExtra(EXTRA_POSITION, 0)
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        setContent {
            val config by ThemeState.config.collectAsState()
            SystemBarIconApplier(config.isDark()) { lightStatus, lightNavigation ->
                bars.isAppearanceLightStatusBars = !lightStatus
                bars.isAppearanceLightNavigationBars = !lightNavigation
            }
            KoreplayTheme(config) {
                val source = VpmReadingMedia.pushedSource(moduleId, kind)
                val reader = MobileExtensions.registry.reader(kind)
                if (source == null || reader == null) {
                    BackHandler { finish() }
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("未安装对应的阅读扩展", color = MaterialTheme.colorScheme.onSurface)
                    }
                } else {
                    reader(source, mediaId, chapter, position) { finish() }
                }
            }
        }
    }

    companion object {
        const val EXTRA_MODULE = "vpm_reading_module"
        const val EXTRA_MEDIA = "vpm_reading_media"
        const val EXTRA_KIND = "vpm_reading_kind"
        const val EXTRA_CHAPTER = "vpm_reading_chapter"
        const val EXTRA_POSITION = "vpm_reading_position"
    }
}
