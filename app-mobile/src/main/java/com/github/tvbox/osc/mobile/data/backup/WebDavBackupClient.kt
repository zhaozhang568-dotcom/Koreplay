package com.github.tvbox.osc.mobile.data.backup

import java.io.File
import java.io.IOException
import java.io.StringReader
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler

internal class WebDavBackupClient(private val maxBytes: Long = 192L * 1024 * 1024) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** Keep credentials out of the URL and do not send them to a redirected server. */
    internal class Connection(address: String, val username: String, val password: String) {
        val directory: HttpUrl
        val backup: HttpUrl
        val legacyBackup: HttpUrl
        init {
            val parsed = HttpUrl.parse(address.trim())
                ?: throw IllegalArgumentException("请输入有效的 HTTP 或 HTTPS WebDAV 目录地址")
            require(parsed.username().isEmpty() && parsed.password().isEmpty() &&
                parsed.query() == null && parsed.fragment() == null) {
                "请填写不含账号、查询参数或锚点的 WebDAV 目录地址"
            }
            require(!username.contains(':') && username.none { it.isISOControl() }) { "用户名格式无效" }
            directory = if (parsed.encodedPath().endsWith('/')) parsed else parsed.newBuilder().addPathSegment("").build()
            backup = directory.newBuilder().addPathSegment(FILE_NAME).build()
            legacyBackup = directory.newBuilder().addPathSegment(LEGACY_FILE_NAME).build()
        }
    }

    suspend fun test(connection: Connection) {
        val xml = "<?xml version=\"1.0\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>"
        val request = request(connection, connection.directory).header("Depth", "0")
            .method("PROPFIND", RequestBody.create(MediaType.parse("application/xml; charset=utf-8"), xml)).build()
        execute(request) {
            checkResponse(it)
            if (it.code() != 207) throw IOException("服务器未返回 WebDAV 目录，请检查目录地址")
            checkDirectoryResponse(it, connection.directory)
        }
    }

    private fun checkDirectoryResponse(response: Response, directory: HttpUrl) {
        val body = response.body() ?: throw IOException("WebDAV 目录响应为空")
        val source = body.source()
        if (body.contentLength() > MAX_DIRECTORY_XML_BYTES || source.request(MAX_DIRECTORY_XML_BYTES + 1)) {
            throw IOException("WebDAV 目录响应过大")
        }
        val xml = body.string()
        // Check decoded characters and parse the same Reader, including UTF-16 responses.
        // Rejecting DTDs also prevents internal entity expansion on Android's XML parser.
        if (xml.contains("<!DOCTYPE", ignoreCase = true)) throw IOException("WebDAV 目录响应不允许包含 DTD")
        val document = try {
            val builder = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
            }.newDocumentBuilder()
            builder.setEntityResolver { _, _ -> throw SAXException("External entities are not allowed") }
            builder.setErrorHandler(object : DefaultHandler() {
                override fun error(error: SAXParseException) { throw error }
                override fun fatalError(error: SAXParseException) { throw error }
            })
            builder.parse(InputSource(StringReader(xml)))
        } catch (error: Exception) {
            throw IOException("WebDAV 目录响应不是有效的 XML", error)
        }
        val root = document.documentElement
        val valid = root.namespaceURI == "DAV:" && root.localName == "multistatus" &&
            root.davChildren("response").any { resource ->
                val href = resource.davChildren("href").singleOrNull()?.textContent?.trim()
                val target = href?.let(directory::resolve)
                target != null && sameDirectory(target, directory) &&
                    resource.davChildren("status").all { successStatus(it.textContent) } &&
                    resource.davChildren("propstat").any { property ->
                        property.davChildren("status").singleOrNull()?.let { successStatus(it.textContent) } == true &&
                            property.davChildren("prop").any { props ->
                                props.davChildren("resourcetype").any { type -> type.davChildren("collection").isNotEmpty() }
                            }
                    }
            }
        if (!valid) throw IOException("WebDAV 未确认该地址是可访问的目录，请检查目录地址和权限")
    }

    private fun sameDirectory(actual: HttpUrl, expected: HttpUrl): Boolean {
        fun path(url: HttpUrl) = url.pathSegments().let { if (it.lastOrNull() == "") it.dropLast(1) else it }
        return actual.scheme() == expected.scheme() && actual.host() == expected.host() &&
            actual.port() == expected.port() && actual.username().isEmpty() && actual.password().isEmpty() &&
            actual.query() == null && actual.fragment() == null && path(actual) == path(expected)
    }

    private fun successStatus(value: String): Boolean =
        HTTP_STATUS.matchEntire(value.trim())?.groupValues?.get(1)?.toIntOrNull()?.let { it in 200..299 } == true

    private fun Element.davChildren(name: String): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
            .filter { it.namespaceURI == "DAV:" && it.localName == name }

    suspend fun upload(connection: Connection, archive: File) {
        require(archive.isFile && archive.length() > 0) { "备份文件不存在或为空" }
        if (archive.length() > maxBytes) throw IOException("备份文件超过大小上限（192 MB）")
        execute(request(connection, connection.backup)
            .put(RequestBody.create(MediaType.parse("application/vnd.yingshiche.backup"), archive)).build()) {
            checkResponse(it)
        }
    }

    suspend fun download(connection: Connection, directory: File): File =
        try {
            downloadFrom(connection, directory, connection.backup)
        } catch (_: BackupNotFound) {
            // 云端只有旧版备份时回退旧文件名恢复；新备份已存在但损坏时不静默退回旧备份。
            downloadFrom(connection, directory, connection.legacyBackup)
        }

    private suspend fun downloadFrom(connection: Connection, directory: File, url: HttpUrl): File {
        check(directory.isDirectory || directory.mkdirs()) { "无法创建备份临时目录" }
        val temporary = File.createTempFile("webdav-", ".yingshichebackup", directory)
        try {
            execute(request(connection, url).get().build()) { response ->
                checkResponse(response, missingBackup = true)
                val body = response.body() ?: throw IOException("服务器返回的备份为空")
                if (body.contentType()?.subtype()?.contains("html", ignoreCase = true) == true) {
                    throw IOException("服务器返回了网页，请检查 WebDAV 目录和账号")
                }
                val expected = body.contentLength()
                if (expected > maxBytes) throw IOException("备份文件超过大小上限（192 MB）")
                var received = 0L
                body.byteStream().use { input ->
                    temporary.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            if (received > maxBytes) throw IOException("备份文件超过大小上限（192 MB）")
                            output.write(buffer, 0, count)
                        }
                    }
                }
                if (received == 0L || (expected >= 0 && received != expected)) throw IOException("备份下载不完整，请重试")
            }
            return temporary
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        }
    }

    private fun request(connection: Connection, url: HttpUrl): Request.Builder = Request.Builder().url(url).apply {
        if (connection.username.isNotEmpty() || connection.password.isNotEmpty()) {
            header("Authorization", Credentials.basic(connection.username, connection.password, Charsets.UTF_8))
        }
    }

    private class BackupNotFound : IOException("WebDAV 目录或云端备份不存在，请检查目录地址；首次使用请先上传")

    private fun checkResponse(response: Response, missingBackup: Boolean = false) {
        if (response.isSuccessful) return
        if (missingBackup && response.code() == 404) throw BackupNotFound()
        throw IOException(when (response.code()) {
            401, 403 -> "WebDAV 认证失败或没有访问权限（HTTP ${response.code()}）"
            404 -> "WebDAV 目录或云端备份不存在，请检查目录地址；首次使用请先上传"
            in 300..399 -> "WebDAV 地址发生重定向，请填写服务器最终的目录地址"
            else -> "WebDAV 请求失败（HTTP ${response.code()}）"
        })
    }

    private suspend fun <T> execute(request: Request, read: (Response) -> T): T {
        val finished = CompletableDeferred<Unit>()
        try {
            return suspendCancellableCoroutine { continuation ->
                val call = client.newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, error: IOException) {
                        finished.complete(Unit)
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        try {
                            response.use {
                                if (!continuation.isActive) return
                                val result = read(it)
                                if (continuation.isActive) continuation.resume(result)
                            }
                        } catch (error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        } finally {
                            finished.complete(Unit)
                        }
                    }
                })
            }
        } catch (error: CancellationException) {
            // Wait until the socket callback closes its file before removing a partial download.
            withContext(NonCancellable) { finished.await() }
            throw error
        }
    }

    companion object {
        const val FILE_NAME = "Yingshiche.yingshichebackup"
        // 旧版云端备份文件名，仅下载恢复时回退兼容，上传不再使用。
        private const val LEGACY_FILE_NAME = "Koreplay.korebackup"
        private const val MAX_DIRECTORY_XML_BYTES = 256L * 1024
        private val HTTP_STATUS = Regex("HTTP/\\d+(?:\\.\\d+)?\\s+(\\d{3})(?:\\s.*)?")
    }
}
