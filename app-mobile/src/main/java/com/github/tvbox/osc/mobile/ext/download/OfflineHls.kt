package com.github.tvbox.osc.mobile.ext.download

import okhttp3.HttpUrl
import java.io.IOException

internal class DownloadError(message: String, val retrySeconds: Long? = null) : IOException(message)

internal data class HlsPart(val url: HttpUrl, val file: String, val range: LongRange? = null)
internal data class OfflineHls(val playlist: String, val parts: List<HlsPart>) {
    companion object {
        private val bandwidth = Regex("""(?:^|[:,])BANDWIDTH=(\d+)""")
        private val mapUri = Regex("""^#EXT-X-MAP:URI="([^"]+)"(?:,BYTERANGE="([0-9]+@[0-9]+)")?$""")

        fun lines(text: String): List<String> {
            val lines = text.removePrefix("\uFEFF").lineSequence().map(String::trim)
                .filter(String::isNotEmpty).toList()
            if (lines.firstOrNull() != "#EXTM3U") throw DownloadError("没有取得有效的 HLS 播放列表")
            if (lines.any { it.startsWith("#EXT-X-SESSION-KEY:") ||
                    it.startsWith("#EXT-X-KEY:") && it != "#EXT-X-KEY:METHOD=NONE" }) {
                throw DownloadError("不支持下载加密的 HLS")
            }
            return lines
        }

        /** 主列表只选择自带音轨的最高带宽版本。 */
        fun variant(base: HttpUrl, lines: List<String>): HttpUrl? {
            val variants = lines.indices.filter { lines[it].startsWith("#EXT-X-STREAM-INF:") }
            if (variants.isEmpty()) return null
            val index = variants.filter { !lines[it].contains("AUDIO=") }
                .maxByOrNull { bandwidth.find(lines[it])?.groupValues?.get(1)?.toLongOrNull() ?: 0L }
                ?: throw DownloadError("暂不支持分离音轨的 HLS")
            return resolve(base, lines.getOrNull(index + 1).orEmpty())
        }

        /** 仅输出必要标签和本地文件名，离线播放时不能回源加载任何 URI。 */
        fun media(base: HttpUrl, lines: List<String>): OfflineHls {
            if ("#EXT-X-ENDLIST" !in lines) throw DownloadError("不支持直播或尚未结束的 HLS")
            val parts = mutableListOf<HlsPart>()
            var fragmented = false
            var pending = false
            var segments = 0
            var rangeSpec: String? = null
            fun range(value: String, url: HttpUrl): LongRange {
                val length = value.substringBefore('@').toLongOrNull()
                val previous = parts.lastOrNull()
                val start = if ('@' in value) value.substringAfter('@').toLongOrNull()
                    else previous?.takeIf { it.url == url }?.range?.last?.plus(1)
                if (start == null || start < 0 || length == null || length <= 0 || start > Long.MAX_VALUE - length)
                    throw DownloadError("HLS 分片范围无效")
                return start until (start + length)
            }
            val local = buildString {
                appendLine("#EXTM3U")
                for (line in lines.drop(1)) {
                    val tag = line.substringBefore(':')
                    when (tag) {
                        "#EXT-X-VERSION", "#EXT-X-TARGETDURATION", "#EXT-X-MEDIA-SEQUENCE",
                        "#EXT-X-DISCONTINUITY", "#EXT-X-DISCONTINUITY-SEQUENCE",
                        "#EXT-X-INDEPENDENT-SEGMENTS", "#EXT-X-PLAYLIST-TYPE" -> appendLine(line)
                        "#EXT-X-BYTERANGE" -> {
                            if (rangeSpec != null) throw DownloadError("HLS 分片范围重复")
                            rangeSpec = line.substringAfter(':')
                        }
                        "#EXT-X-GAP", "#EXT-X-I-FRAMES-ONLY", "#EXT-X-DEFINE",
                        "#EXT-X-PART", "#EXT-X-SKIP" -> throw DownloadError("暂不支持此 HLS 分片格式（$tag）")
                        "#EXT-X-MAP" -> {
                            val match = mapUri.matchEntire(line)
                                ?: throw DownloadError("暂不支持此 HLS 初始化分片")
                            val file = "init${parts.size}.mp4"
                            val url = resolve(base, match.groupValues[1])
                            parts += HlsPart(url, file, match.groupValues[2].takeIf { it.isNotBlank() }?.let { range(it, url) })
                            appendLine("#EXT-X-MAP:URI=\"$file\"")
                            fragmented = true
                        }
                        "#EXTINF" -> {
                            val duration = line.substringAfter(':').substringBefore(',')
                            if (pending || duration.toDoubleOrNull()?.let { it.isFinite() && it >= 0 } != true) {
                                throw DownloadError("HLS 分片时长无效")
                            }
                            appendLine("#EXTINF:$duration,")
                            pending = true
                        }
                        else -> if (!line.startsWith('#')) {
                            if (!pending) throw DownloadError("HLS 分片信息不完整")
                            val file = "seg${segments++}." + if (fragmented) "m4s" else "ts"
                            val url = resolve(base, line)
                            parts += HlsPart(url, file, rangeSpec?.let { range(it, url) })
                            rangeSpec = null
                            appendLine(file)
                            pending = false
                        }
                    }
                }
                appendLine("#EXT-X-ENDLIST")
            }
            if (pending || rangeSpec != null || segments == 0) throw DownloadError("HLS 播放列表缺少分片")
            return OfflineHls(local, parts)
        }

        private fun resolve(base: HttpUrl, path: String): HttpUrl {
            if (path.isBlank() || path.startsWith('#')) throw DownloadError("HLS 分片地址为空")
            return base.resolve(path) ?: throw DownloadError("不支持该 HLS 地址")
        }
    }
}
