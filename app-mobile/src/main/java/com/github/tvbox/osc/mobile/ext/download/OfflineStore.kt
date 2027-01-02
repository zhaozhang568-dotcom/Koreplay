package com.github.tvbox.osc.mobile.ext.download

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import org.json.JSONObject

internal enum class DownloadStatus(val label: String) {
    QUEUED("等待中"), RESOLVING("解析中"), DOWNLOADING("下载中"), PAUSED("已暂停"), FAILED("下载失败"), DONE("已完成");

    val active get() = this == QUEUED || this == RESOLVING || this == DOWNLOADING
}

internal data class EpisodeKey(
    val api: String,
    val source: String,
    val vod: String,
    val flag: String,
    val episode: String,
    val quality: String,
)

internal data class DownloadItem(
    val key: EpisodeKey,
    val title: String,
    val episodeName: String,
    val qualityIndex: Int,
    val storage: DownloadStorage = DownloadStorage.PRIVATE,
    val id: String = UUID.randomUUID().toString(),
    val created: Long = System.currentTimeMillis(),
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val progress: DownloadProgress = DownloadProgress(),
    val entry: String = "",
    val error: String = "",
    val packing: Boolean = false,
    val pic: String = "",
) {
    val label get() = if (title == episodeName) title else "$title · $episodeName"
}

/** 只持久化重新向站源请求所需的剧集标识。解析结果、Cookie 和临时请求头不进入任务记录。 */
internal class OfflineStore(private val root: File) {
    fun directory(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(root, id)
    }

    fun save(item: DownloadItem) {
        val dir = directory(item.id)
        dir.mkdirs()
        val json = JSONObject().apply {
            put("api", item.key.api)
            put("source", item.key.source)
            put("vod", item.key.vod)
            put("flag", item.key.flag)
            put("episode", item.key.episode)
            put("quality", item.key.quality)
            put("qualityIndex", item.qualityIndex)
            put("storage", item.storage.name)
            put("title", item.title)
            put("episodeName", item.episodeName)
            put("created", item.created)
            put("status", item.status.name)
            put("bytes", item.progress.bytes)
            put("totalBytes", item.progress.totalBytes)
            put("fraction", item.progress.fraction)
            put("entry", item.entry)
            put("error", item.error)
            put("pic", item.pic)
        }
        val temp = File(dir, "task.tmp")
        temp.writeText(json.toString())
        Files.move(temp.toPath(), File(dir, "task.json").toPath(),
            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }

    fun load(mediaDirectory: (DownloadItem) -> File = { directory(it.id) }): List<DownloadItem> = root.listFiles().orEmpty().mapNotNull { dir ->
        runCatching {
            val json = JSONObject(File(directory(dir.name), "task.json").readText())
            val key = EpisodeKey(
                json.getString("api"), json.getString("source"), json.getString("vod"),
                json.getString("flag"), json.getString("episode"), json.getString("quality"),
            )
            val status = DownloadStatus.valueOf(json.getString("status"))
            val storage = runCatching {
                DownloadStorage.valueOf(json.optString("storage", DownloadStorage.PRIVATE.name))
            }.getOrDefault(DownloadStorage.PRIVATE)
            val item = DownloadItem(
                key, json.getString("title"), json.getString("episodeName"), json.getInt("qualityIndex"),
                storage = storage,
                id = dir.name, created = json.getLong("created"),
                status = status,
                progress = DownloadProgress(
                    maxOf(json.optLong("bytes"), 0L),
                    if (json.has("fraction") && !json.isNull("fraction")) json.optDouble("fraction").toFloat() else null,
                    totalBytes = maxOf(json.optLong("totalBytes", 0L), 0L),
                ),
                entry = json.optString("entry"),
                error = json.optString("error"),
                pic = json.optString("pic"),
            )
            val entry = item.entry
            val missing = status == DownloadStatus.DONE &&
                (!entry.matches(Regex("""index\.m3u8|video\.[a-z0-9]+""")) || File(mediaDirectory(item), entry).length() <= 0)
            item.copy(
                status = when {
                    missing -> DownloadStatus.FAILED
                    status.active -> DownloadStatus.PAUSED
                    else -> status
                },
                progress = DownloadProgress(
                    maxOf(item.progress.bytes, File(mediaDirectory(item), "video.part").length()),
                    item.progress.fraction,
                    totalBytes = item.progress.totalBytes,
                ),
                entry = if (missing) "" else entry,
                error = if (missing) "文件已丢失，请重新下载" else item.error,
            )
        }.getOrNull()
    }.sortedBy { it.created }
}
