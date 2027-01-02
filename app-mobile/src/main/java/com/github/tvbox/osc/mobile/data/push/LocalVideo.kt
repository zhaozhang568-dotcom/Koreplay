package com.github.tvbox.osc.mobile.data.push

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.WorkerThread
import com.github.tvbox.osc.mobile.data.VodItem
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** 保留文件选择器授予的 URI；播放器直接打开它，不转换路径或复制整段视频。 */
@WorkerThread
fun localVideoItem(context: Context, uri: Uri): VodItem = localVideoItem(context, uri, null)

@WorkerThread
fun localVideoItem(context: Context, uri: Uri, titleOverride: String?): VodItem {
    val isContent = uri.scheme == ContentResolver.SCHEME_CONTENT
    val isFile = uri.scheme == ContentResolver.SCHEME_FILE
    if ((!isContent && !isFile) || (isContent && uri.authority.isNullOrBlank()) ||
        (isFile && uri.path.isNullOrBlank())
    ) {
        throw IOException("请选择本地视频文件")
    }

    val resolver = context.contentResolver
    try {
        val descriptor = resolver.openAssetFileDescriptor(uri, "r")
            ?: throw IOException("文件提供方没有返回可读取的视频")
        descriptor.use { /* 只检查描述符，不读取或缓存视频内容。 */ }
    } catch (error: CancellationException) {
        throw error
    } catch (error: SecurityException) {
        throw IOException("没有读取该视频的权限，请重新选择", error)
    } catch (error: Exception) {
        throw IOException("无法读取视频文件，请重新选择", error)
    }

    if (isContent) {
        // 有的提供方仅支持临时授权；持久授权失败不影响本次播放。
        try {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
        }
    }

    val displayName = if (isContent) {
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    } else null
    val title = (titleOverride?.takeIf { it.isNotBlank() } ?: displayName?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/').orEmpty())
        .map { character ->
            when {
                character == '$' -> '＄'
                character == '#' -> '＃'
                character.isISOControl() || character.isWhitespace() -> ' '
                else -> character
            }
        }
        .joinToString("")
        .replace(Regex(" +"), " ")
        .trim()
        .ifBlank { "本地视频" }
    return VodItem(
        id = "$title\$$uri",
        name = title,
        pic = "",
        note = "",
        year = 0,
        type = "本地视频",
        area = "",
        sourceKey = "push_fallback",
        tag = "",
    )
}
