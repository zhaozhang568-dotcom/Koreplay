package com.github.tvbox.osc.mobile.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.orhanobut.hawk.Hawk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/**
 * 收藏 / 历史的手动封面覆盖（「换海报」）。
 *
 * 只在本机存一份「sourceKey + vodId → 封面地址」的映射，不动 VodCollect.pic 和
 * VodInfo.pic 里的原始数据：原 pic 为空时还能退回文字封面，用户也能一键恢复默认。
 * 地址是应用私有目录里的本地图片，或用户贴的 http(s) / data:image 链接。
 */
object PosterOverrideStore {
    private const val KEY = "libraryPosterOverrides"
    private const val DIR = "poster_overrides"
    private const val MAX_SIDE = 1440
    private const val MAX_INPUT_BYTES = 32 * 1024 * 1024
    private val gson = Gson()

    @Volatile
    private var cache: Map<String, String>? = null

    private fun keyOf(sourceKey: String?, vodId: String?): String =
        sourceKey.orEmpty().trim() + "\u0000" + vodId.orEmpty().trim()

    @Synchronized
    private fun load(): Map<String, String> {
        cache?.let { return it }
        val stored = runCatching { Hawk.get<String>(KEY) }.getOrNull()
        val parsed: Map<String, String> = runCatching {
            if (stored.isNullOrBlank()) emptyMap()
            else gson.fromJson<Map<String, String>>(stored, object : TypeToken<Map<String, String>>() {}.type)
        }.getOrNull().orEmpty()
        val safe = parsed.filter { it.key.isNotBlank() && it.value.isNotBlank() }
        cache = safe
        return safe
    }

    @Synchronized
    private fun write(map: Map<String, String>) {
        cache = map.toMap()
        Hawk.put(KEY, gson.toJson(map))
    }

    /** 取用户设置的封面地址；本地文件已经不存在时当没设置过。 */
    fun get(sourceKey: String?, vodId: String?): String? {
        if (vodId.isNullOrBlank()) return null
        val value = load()[keyOf(sourceKey, vodId)].orEmpty()
        if (value.isBlank()) return null
        if (value.startsWith("file:", ignoreCase = true)) {
            val file = localFileOf(value) ?: return null
            if (!file.isFile) return null
        }
        return value
    }

    fun has(sourceKey: String?, vodId: String?): Boolean = get(sourceKey, vodId) != null

    /** 支持 http(s) 图片链接和 data:image 内联图。 */
    internal fun isSupportedImageValue(raw: String): Boolean {
        val value = raw.trim()
        return value.startsWith("http://", ignoreCase = true) ||
            value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("data:image/", ignoreCase = true)
    }

    @Synchronized
    fun setUrl(sourceKey: String?, vodId: String?, raw: String): Boolean {
        if (vodId.isNullOrBlank() || !isSupportedImageValue(raw)) return false
        val map = load().toMutableMap()
        val key = keyOf(sourceKey, vodId)
        val old = map.put(key, raw.trim())
        deleteLocal(old, keep = null)
        write(map)
        return true
    }

    /** 相册选图：压缩到最长边 1440，存到 filesDir/poster_overrides，映射里记 file URI。 */
    suspend fun saveLocal(context: Context, sourceKey: String?, vodId: String?, uri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull() ?: return@withContext false
            if (bytes.isEmpty() || bytes.size > MAX_INPUT_BYTES) return@withContext false
            val jpeg = runCatching { toPosterJpeg(bytes) }.getOrNull() ?: return@withContext false
            val dir = File(context.filesDir, DIR).apply { if (!exists()) mkdirs() }
            val name = sha256(keyOf(sourceKey, vodId).toByteArray()).take(24) + "-" + sha256(jpeg).take(12) + ".jpg"
            val file = File(dir, name)
            runCatching { if (!file.exists()) file.writeBytes(jpeg) }.onFailure { return@withContext false }
            val value = Uri.fromFile(file).toString()
            synchronized(this@PosterOverrideStore) {
                val map = load().toMutableMap()
                val old = map.put(keyOf(sourceKey, vodId), value)
                deleteLocal(old, keep = file)
                write(map)
            }
            true
        }

    @Synchronized
    fun clear(sourceKey: String?, vodId: String?): Boolean {
        if (vodId.isNullOrBlank()) return false
        val map = load().toMutableMap()
        val old = map.remove(keyOf(sourceKey, vodId)) ?: return false
        deleteLocal(old, keep = null)
        write(map)
        return true
    }

    private fun localFileOf(value: String): File? = runCatching {
        val uri = Uri.parse(value)
        if (!uri.scheme.equals("file", ignoreCase = true)) null else uri.path?.let(::File)
    }.getOrNull()

    private fun deleteLocal(value: String?, keep: File?) {
        if (value.isNullOrBlank() || !value.startsWith("file:", ignoreCase = true)) return
        val file = localFileOf(value) ?: return
        if (file != keep && file.isFile) runCatching { file.delete() }
    }

    /** 先按目标尺寸取样再解码，避免相册原图整张进内存；统一转 JPEG 88。 */
    private fun toPosterJpeg(bytes: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null
        val longest = maxOf(decoded.width, decoded.height)
        val scaled = if (longest > MAX_SIDE) {
            val scale = MAX_SIDE.toFloat() / longest
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else decoded
        val out = ByteArrayOutputStream()
        val ok = runCatching { scaled.compress(Bitmap.CompressFormat.JPEG, 88, out) }.getOrDefault(false)
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        return if (ok) out.toByteArray() else null
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
