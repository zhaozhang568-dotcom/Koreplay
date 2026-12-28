package com.github.tvbox.osc.mobile.plugins.vpm

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.github.tvbox.osc.mobile.plugins.PluginGlyph
import com.github.tvbox.osc.mobile.plugins.pluginAccent
import com.github.tvbox.osc.mobile.ui.theme.themedShape
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 模块卡片图标：优先模块自带图标（本地文件随签名落盘，HTTP(S) 由宿主加载），
 * 无图标或加载失败回退默认拼图。与 PluginGlyph 同尺寸（42dp / 圆角 12）。
 */
@Composable
internal fun VpmModuleIcon(module: VpmModuleInfo) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, module.id, module.icon, module.iconFile) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    module.iconFile.isNotEmpty() -> decodeSampledIcon(File(module.iconFile))
                    module.icon.startsWith("https://") || module.icon.startsWith("http://") -> {
                        val result = SingletonImageLoader.get(context).execute(
                            ImageRequest.Builder(context).data(module.icon).size(256).build()
                        ) as? SuccessResult
                        result?.image?.toBitmap()
                    }
                    else -> null
                }
            }.getOrNull()
        }
    }
    val loaded = bitmap
    if (loaded != null) {
        Image(
            loaded.asImageBitmap(),
            null,
            Modifier.size(42.dp).clip(themedShape(12.dp)),
            contentScale = ContentScale.Crop,
        )
    } else {
        PluginGlyph(
            Icons.Rounded.Extension,
            pluginAccent(module.id),
            size = 42.dp,
            radius = 12.dp,
        )
    }
}

/** 采样解码图标，边长压到 [maxPx] 以内防大图 OOM。失败返回 null。 */
internal fun decodeSampledIcon(file: File, maxPx: Int = 256): Bitmap? {
    if (!file.isFile) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= maxPx && bounds.outHeight / (sample * 2) >= maxPx) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(
        file.absolutePath,
        BitmapFactory.Options().apply { inSampleSize = sample },
    )
}
