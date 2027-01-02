package com.github.tvbox.osc.mobile.ext.download

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 媒体文件的保存位置。任务记录本身始终保存在应用私有目录。 */
internal enum class DownloadStorage {
    PRIVATE,
    PUBLIC,
}

/** 下载设置只保存一个轻量模式值，默认沿用旧版本的应用私有存储。 */
internal object OfflineDownloadPrefs {
    private const val PREFS = "offline-downloads"
    private const val KEY_STORAGE = "storage"
    private var preferences: SharedPreferences? = null
    private val storageState = MutableStateFlow(DownloadStorage.PRIVATE)

    private val parallel = MutableStateFlow(1)
    val threads = parallel.asStateFlow()
    private val concurrent = MutableStateFlow(2)
    val maxConcurrent = concurrent.asStateFlow()
    private val merge = MutableStateFlow(false)
    val mergeVideo = merge.asStateFlow()

    fun setThreads(value: Int) {
        require(value in listOf(1, 2, 4))
        parallel.value = value
        preferences?.edit()?.putInt("threads", value)?.apply()
    }

    fun setMaxConcurrent(value: Int) {
        require(value in listOf(1, 2, 3))
        concurrent.value = value
        preferences?.edit()?.putInt("maxConcurrent", value)?.apply()
        OfflineDownloads.onConcurrencyChanged()
    }

    fun setMerge(value: Boolean) {
        merge.value = value
        preferences?.edit()?.putBoolean("merge", value)?.apply()
    }

    private val wifi = MutableStateFlow(true)
    val wifiOnly = wifi.asStateFlow()

    fun setWifiOnly(value: Boolean) {
        wifi.value = value
        preferences?.edit()?.putBoolean("wifi", value)?.apply()
        OfflineDownloads.checkNetwork()
    }

    val storage = storageState.asStateFlow()

    fun load(context: Context) {
        if (preferences != null) return
        synchronized(this) {
            if (preferences != null) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            preferences = prefs
            wifi.value = prefs.getBoolean("wifi", true)
            parallel.value = prefs.getInt("threads", 1).takeIf { it == 2 || it == 4 } ?: 1
            concurrent.value = prefs.getInt("maxConcurrent", 2).coerceIn(1, 3)
            merge.value = prefs.getBoolean("merge", false)
            storageState.value = runCatching {
                DownloadStorage.valueOf(prefs.getString(KEY_STORAGE, DownloadStorage.PRIVATE.name).orEmpty())
            }.getOrDefault(DownloadStorage.PRIVATE)
        }
    }

    fun set(context: Context, value: DownloadStorage) {
        load(context)
        storageState.value = value
        preferences?.edit()?.putString(KEY_STORAGE, value.name)?.apply()
    }
}

/** 公共媒体根目录。每个任务使用独立子目录，删除时不会触碰其它下载或用户文件。 */
internal object OfflineMediaPaths {
    private const val PUBLIC_FOLDER = "Yingshiche"

    fun publicRoot(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
        PUBLIC_FOLDER,
    )

    fun publicDirectory(item: DownloadItem): File {
        val title = safeSegment(item.title).ifBlank { "视频" }
        val episode = safeSegment(item.episodeName).ifBlank { "剧集" }
        return File(publicRoot(), "$title - $episode [${item.id.take(8)}]")
    }

    private fun safeSegment(value: String): String = value
        .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .replace(Regex("\\s+"), " ")
        .trim('.', ' ')
        .take(96)
}
