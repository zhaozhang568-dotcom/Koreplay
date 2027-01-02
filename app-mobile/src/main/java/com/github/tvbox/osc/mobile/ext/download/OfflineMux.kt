package com.github.tvbox.osc.mobile.ext.download

import android.media.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.CancellationException

/** Lossless, optional conversion. Never remove the original HLS until the MP4 has been verified. */
internal object OfflineMux {
    suspend fun convert(directory: File, plan: OfflineHls, original: SavedMedia): SavedMedia {
        if (plan.playlist.contains("#EXT-X-DISCONTINUITY") ||
            plan.parts.count { it.file.startsWith("init") } > 1 ||
            directory.usableSpace < original.bytes * 2 + 16_777_216) return original
        val input = File(directory, "mux-input.part")
        val tmp = File(directory, "mux-output.part")
        try {
            val context = currentCoroutineContext()
            input.outputStream().buffered().use { out ->
                plan.parts.forEach { part ->
                    context.ensureActive()
                    File(directory, part.file).inputStream().use { it.copyTo(out) }
                }
            }
            val mp4 = try {
                remux(input, tmp, plan)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { false }
            if (!mp4 && (plan.parts.any { !it.file.endsWith(".ts") } || !transportStream(input))) return original
            context.ensureActive()
            val source = if (mp4) tmp else input
            val target = File(directory, if (mp4) "video.mp4" else "video.ts")
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return SavedMedia(target.name, target.length())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return original
        } finally {
            input.delete()
            tmp.delete()
        }
    }

    // Some devices omit HEVC tracks from the framework extractor. In this case
    // keep every original TS packet instead of exporting an audio-only MP4.
    private suspend fun transportStream(input: File): Boolean {
        if (input.length() == 0L || input.length() % 188L != 0L) return false
        val context = currentCoroutineContext()
        val packet = ByteArray(188)
        var video = false
        input.inputStream().buffered(188 * 512).use { stream ->
            while (true) {
                context.ensureActive()
                val n = stream.read(packet)
                if (n < 0) break
                if (n != 188 || packet[0].toInt() != 0x47 || packet[1].toInt() and 0x80 != 0) return false
                if (packet[1].toInt() and 0x40 == 0) continue
                val offset = when (packet[3].toInt() and 0x30) {
                    0x10 -> 4
                    0x30 -> 5 + (packet[4].toInt() and 255)
                    else -> continue
                }
                if (offset <= 184 && packet[offset].toInt() == 0 && packet[offset + 1].toInt() == 0 &&
                    packet[offset + 2].toInt() == 1 && (packet[offset + 3].toInt() and 0xf0) == 0xe0) video = true
            }
        }
        return video
    }

    private suspend fun remux(input: File, tmp: File, plan: OfflineHls): Boolean {
        val context = currentCoroutineContext()
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(input.path)
            val mux = MediaMuxer(tmp.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val tracks = IntArray(extractor.trackCount)
                var hasVideo = false
                for (i in tracks.indices) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (!mime.startsWith("video/") && !mime.startsWith("audio/")) return false
                    if (mime.startsWith("video/")) hasVideo = true
                    tracks[i] = mux.addTrack(fmt)
                    extractor.selectTrack(i)
                }
                if (!hasVideo) return false
                mux.start()
                val buffer = ByteBuffer.allocateDirect(4 * 1024 * 1024)
                val info = MediaCodec.BufferInfo()
                val first = extractor.sampleTime
                val previous = LongArray(tracks.size) { -1L }
                while (extractor.sampleTrackIndex >= 0) {
                    context.ensureActive()
                    val index = extractor.sampleTrackIndex
                    val time = extractor.sampleTime - first
                    // MPEG-4 permits out-of-order video PTS for B-frames on API 25+.
                    if (time < 0 || previous[index] - time > 1_000_000L) return false
                    previous[index] = time
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size <= 0 || size >= buffer.capacity()) return false
                    val flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                        MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    info.set(0, size, time, flags)
                    mux.writeSampleData(tracks[index], buffer, info)
                    if (!extractor.advance()) break
                }
                if (previous.any { it < 0 }) return false
                mux.stop()
            } finally { mux.release() }
        } finally { extractor.release() }
        val metadata = MediaMetadataRetriever()
        try {
            metadata.setDataSource(tmp.path)
            val duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return false
            val expected = plan.playlist.lineSequence().filter { it.startsWith("#EXTINF:") }
                .sumOf { it.substringAfter(':').substringBefore(',').toDouble() } * 1000
            if (duration <= 0 || kotlin.math.abs(duration - expected) > maxOf(1000.0, expected * .02)) return false
        } finally { metadata.release() }
        return true
    }
}
