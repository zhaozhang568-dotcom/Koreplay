package com.github.tvbox.osc.mobile.ui.tv

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.ImageReader
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Handler
import android.os.HandlerThread
import android.util.Base64
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.github.tvbox.osc.mobile.data.live.LiveConfigStore
import com.github.tvbox.osc.mobile.tmdb.TmdbStore
import com.github.tvbox.osc.util.HistoryHelper
import com.github.tvbox.osc.mobile.ui.settings.InternalAuth
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 手机 -> 电视扫码同步密钥。
 *
 * 安全设计：二维码里只有一次性配对信息（电视局域网地址、端口、随机令牌、过期时间），
 * 不含任何密钥。手机扫码确认后，把密钥用令牌派生的 AES-256-GCM 密钥加密，
 * 只在同一局域网内直连电视发送，不经过任何服务器；令牌 3 分钟过期、成功一次即失效。
 */
private const val PAIR_TTL_MS = 3 * 60_000L
private const val MAX_BODY = 64 * 1024
private const val FILE_CHUNK_BYTES = 256 * 1024
private const val MAX_PUSH_FILE_BYTES = 2L * 1024 * 1024 * 1024
private val PUSH_FILE_EXTENSIONS = setOf("apk", "zip", "rar", "7z", "tar", "gz", "bz2", "xz")


/**
 * Trakt 在可选扩展里，UI 不能直接引用扩展类（能力封包会拒绝），
 * 这里用反射调用扩展的同步接口；扩展不在时静默跳过 Trakt 字段。
 */
private object TraktSyncBridge {
    private fun instance(className: String): Any? = runCatching {
        Class.forName(className).getField("INSTANCE").get(null)
    }.getOrNull()

    private val auth: Any? get() = instance("com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktAuth")
    private val config: Any? get() = instance("com.github.tvbox.osc.mobile.ext.zhuiju.trakt.TraktConfig")

    fun configString(getter: String): String = runCatching {
        val target = config ?: return ""
        target.javaClass.getMethod(getter).invoke(target) as? String ?: ""
    }.getOrDefault("")

    fun setConfig(setter: String, value: String) {
        runCatching {
            val target = config ?: return
            target.javaClass.getMethod(setter, String::class.java).invoke(target, value)
        }
    }

    fun export(): JSONObject? = runCatching {
        val target = auth ?: return null
        target.javaClass.getMethod("exportForSync").invoke(target) as? JSONObject
    }.getOrNull()

    fun import(json: JSONObject) {
        runCatching {
            val target = auth ?: return
            target.javaClass.getMethod("importFromSync", JSONObject::class.java).invoke(target, json)
        }
    }
}

/** 同步字段：手机端收集（只收非空），电视端只覆盖收到的字段，空值不会清掉电视已有配置。 */
private object KeySync {
    fun collect(): JSONObject {
        val json = JSONObject()
        fun put(key: String, value: String) {
            if (value.isNotBlank()) json.put(key, value.trim())
        }
        put("tmdbAccessToken", TmdbStore.accessToken)
        put("tmdbMdbListApiKey", TmdbStore.mdbListKey)
        put("tmdbApiProxy", TmdbStore.apiProxy)
        put("tmdbImageProxy", TmdbStore.imageProxy)
        put("traktClientId", TraktSyncBridge.configString("getCustomClientId"))
        put("traktApiProxy", TraktSyncBridge.configString("getApiProxy"))
        TraktSyncBridge.export()?.let { json.put("trakt", it) }
        return json
    }

    fun labels(json: JSONObject): List<String> {
        val out = mutableListOf<String>()
        if (json.has("tmdbAccessToken")) out += "TMDB Access Token"
        if (json.has("tmdbMdbListApiKey")) out += "MDBList API Key"
        if (json.has("tmdbApiProxy")) out += "TMDB API 代理"
        if (json.has("tmdbImageProxy")) out += "TMDB 图片代理"
        if (json.has("traktClientId")) out += "Trakt Client ID"
        if (json.has("traktApiProxy")) out += "Trakt API 中转"
        if (json.has("trakt")) out += "Trakt 登录令牌"
        return out
    }

    fun apply(json: JSONObject): List<String> {
        json.optString("tmdbAccessToken").takeIf { it.isNotBlank() }?.let { TmdbStore.accessToken = it }
        json.optString("tmdbMdbListApiKey").takeIf { it.isNotBlank() }?.let { TmdbStore.mdbListKey = it }
        json.optString("tmdbApiProxy").takeIf { it.isNotBlank() }?.let { TmdbStore.apiProxy = it }
        json.optString("tmdbImageProxy").takeIf { it.isNotBlank() }?.let { TmdbStore.imageProxy = it }
        json.optString("traktClientId").takeIf { it.isNotBlank() }?.let { TraktSyncBridge.setConfig("setCustomClientId", it) }
        json.optString("traktApiProxy").takeIf { it.isNotBlank() }?.let { TraktSyncBridge.setConfig("setApiProxy", it) }
        json.optJSONObject("trakt")?.let { TraktSyncBridge.import(it) }
        return labels(json)
    }
}

/** 扫码推送请求：电视收到后交给主界面处理（接口应用/直播登记/视频播放）。 */
object TvPushBus {
    data class Request(val id: Long, val type: String, val name: String, val content: String)

    private val sequence = AtomicLong(0)
    private val _pending = MutableStateFlow<Request?>(null)
    val pending: StateFlow<Request?> = _pending.asStateFlow()

    fun enqueue(type: String, name: String, content: String) {
        _pending.value = Request(sequence.incrementAndGet(), type, name, content)
    }

    fun consume(request: Request) {
        _pending.compareAndSet(request, null)
    }
}

private fun pushLabel(type: String): String = when (type) {
    "api" -> "接口配置"
    "live" -> "直播源"
    "danmaku", "danmaku_shell" -> "壳子弹幕地址"
    "danmaku_logvar" -> "LogVar地址"
    else -> "视频链接"
}

/** 推送内容校验：接口/直播只收 http(s) 地址，视频收播放链接或分享内容，长度封顶。 */
private fun acceptPush(json: JSONObject): List<String> {
    val type = json.optString("pushType").trim()
    val content = json.optString("pushContent").trim()
    val name = json.optString("pushName").trim().take(60)
    if (type !in setOf("api", "live", "video", "danmaku", "danmaku_shell", "danmaku_logvar") || content.isEmpty() || content.length > 8000) return emptyList()
    if ((type == "api" || type == "live" || type.startsWith("danmaku")) &&
        !content.startsWith("http://") && !content.startsWith("https://")
    ) return emptyList()
    TvPushBus.enqueue(type, name, content)
    return listOf(pushLabel(type))
}

private fun aesKey(token: String): SecretKeySpec =
    SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)), "AES")

private fun encrypt(token: String, plain: String): JSONObject {
    val iv = ByteArray(12).also(SecureRandom()::nextBytes)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, aesKey(token), GCMParameterSpec(128, iv))
    val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    return JSONObject()
        .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
        .put("data", Base64.encodeToString(data, Base64.NO_WRAP))
}

private fun decrypt(token: String, json: JSONObject): String {
    val iv = Base64.decode(json.getString("iv"), Base64.NO_WRAP)
    val data = Base64.decode(json.getString("data"), Base64.NO_WRAP)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, aesKey(token), GCMParameterSpec(128, iv))
    return String(cipher.doFinal(data), Charsets.UTF_8)
}

private fun lanIpv4(): String? {
    val interfaces = runCatching { NetworkInterface.getNetworkInterfaces().toList() }.getOrDefault(emptyList())
    val candidates = interfaces
        .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
        .sortedByDescending { it.name.startsWith("wlan") || it.name.startsWith("eth") }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .filter { it.isSiteLocalAddress }
    return candidates.firstOrNull()?.hostAddress
}

private data class Pairing(val host: String, val port: Int, val token: String, val expiresAt: Long, val mode: String)

private fun parsePairing(text: String): Pairing? {
    if (!text.startsWith("ysctv://sync?")) return null
    val params = text.substringAfter('?').split('&').mapNotNull {
        val parts = it.split('=', limit = 2)
        if (parts.size == 2) parts[0] to URLDecoder.decode(parts[1], "UTF-8") else null
    }.toMap()
    val host = params["h"]?.takeIf { it.isNotBlank() } ?: return null
    val port = params["p"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    val token = params["t"]?.takeIf { it.length >= 32 } ?: return null
    val expiresAt = params["e"]?.toLongOrNull() ?: return null
    if (System.currentTimeMillis() > expiresAt) return null
    val mode = params["m"] ?: "keys"
    if (mode !in setOf("keys", "login", "push", "danmaku", "danmaku_shell", "danmaku_logvar")) return null
    return Pairing(host, port, token, expiresAt, mode)
}

/** 电视端一次性接收服务：只接受局域网来源、令牌正确的一次加密提交，成功或过期即关闭。 */
private class TvSyncReceiver(
    private val mode: String = "keys",
    private val onPayload: (JSONObject) -> List<String> = { KeySync.apply(it) },
    private val onDone: (List<String>) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val token: String = ByteArray(32).also(SecureRandom()::nextBytes)
        .let { Base64.encodeToString(it, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP) }
    private val expiresAt = System.currentTimeMillis() + PAIR_TTL_MS
    @Volatile private var server: ServerSocket? = null
    @Volatile private var stopped = false

    fun qrText(): String? {
        val host = lanIpv4() ?: return null
        val port = server?.localPort ?: return null
        fun enc(value: String) = URLEncoder.encode(value, "UTF-8")
        return "ysctv://sync?v=1&m=$mode&h=${enc(host)}&p=$port&t=${enc(token)}&e=$expiresAt"
    }

    fun start() {
        Thread {
            try {
                val socket = ServerSocket(0)
                server = socket
                socket.soTimeout = 5_000
                while (!stopped && System.currentTimeMillis() < expiresAt) {
                    val client = try {
                        socket.accept()
                    } catch (_: Exception) {
                        continue
                    }
                    if (handle(client)) break
                }
                if (!stopped && System.currentTimeMillis() >= expiresAt) onError("二维码已过期，关掉重开再扫")
            } catch (e: Exception) {
                if (!stopped) onError("接收服务启动失败：${e.message ?: "未知错误"}")
            } finally {
                stop()
            }
        }.apply { isDaemon = true }.start()
    }

    /** 返回 true 表示已成功同步，服务可以关闭。 */
    private fun handle(client: Socket): Boolean {
        client.use { socket ->
            try {
                if (!socket.inetAddress.isSiteLocalAddress && !socket.inetAddress.isLoopbackAddress) {
                    respond(socket, 403, "forbidden")
                    return false
                }
                socket.soTimeout = 10_000
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine() ?: return false
                if (!requestLine.startsWith("POST /sync")) {
                    respond(socket, 404, "not found")
                    return false
                }
                var contentLength = 0
                var sentToken = ""
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    val lower = line.lowercase()
                    if (lower.startsWith("content-length:")) {
                        contentLength = line.substringAfter(':').trim().toIntOrNull() ?: 0
                    }
                    if (lower.startsWith("x-pair-token:")) sentToken = line.substringAfter(':').trim()
                }
                val tokenOk = MessageDigest.isEqual(
                    sentToken.toByteArray(Charsets.UTF_8),
                    token.toByteArray(Charsets.UTF_8),
                )
                if (!tokenOk || contentLength !in 1..MAX_BODY) {
                    respond(socket, 403, "bad token")
                    return false
                }
                val body = CharArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = reader.read(body, read, contentLength - read)
                    if (n < 0) break
                    read += n
                }
                val plain = decrypt(token, JSONObject(String(body, 0, read)))
                val applied = onPayload(JSONObject(plain))
                if (applied.isEmpty()) {
                    respond(socket, 400, "empty")
                    return false
                }
                respond(socket, 200, "ok")
                stopped = true
                onDone(applied)
                return true
            } catch (_: Exception) {
                runCatching { respond(socket, 400, "bad request") }
                return false
            }
        }
    }

    private fun respond(socket: Socket, code: Int, text: String) {
        val body = text.toByteArray(Charsets.UTF_8)
        socket.getOutputStream().apply {
            write("HTTP/1.1 $code OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
            write(body)
            flush()
        }
    }

    fun stop() {
        stopped = true
        runCatching { server?.close() }
        server = null
    }
}

private fun qrBitmap(text: String, sizePx: Int = 720): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx)
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    for (x in 0 until sizePx) {
        for (y in 0 until sizePx) {
            bitmap.setPixel(x, y, if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt())
        }
    }
    return bitmap
}

@Composable
private fun PushChip(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) Button(onClick = onClick) { Text(label) }
    else OutlinedButton(onClick = onClick) { Text(label) }
}

@Composable
fun TvQrSyncDialog(isTv: Boolean, onDismiss: () -> Unit, initialMode: String = "keys") {
    var tvMode by remember { mutableStateOf(initialMode) }
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    AlertDialog(
        modifier = if (isTv) Modifier.widthIn(max = 760.dp).heightIn(max = (screenHeightDp * 0.9f).dp) else Modifier,
        onDismissRequest = onDismiss,
        title = { Text(if (isTv) "扫码同步 / 推送" else "扫一扫") },
        text = {
            if (isTv) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.heightIn(max = (screenHeightDp * 0.72f).dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PushChip("同步密钥", tvMode == "keys") { tvMode = "keys" }
                        PushChip("扫码推送", tvMode == "push" || tvMode.startsWith("danmaku")) { tvMode = "push" }
                    }
                    Spacer(Modifier.height(12.dp))
                    key(tvMode) { TvQrContent(tvMode) }
                }
            } else PhoneScanContent()
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

/** TV 登录页扫码输入：手机扫码把移动端用户名/密码加密发过来自动填充，imei 不传、电视上自己填。 */
@Composable
fun TvLoginQrDialog(onFilled: (user: String, pass: String) -> Unit, onDismiss: () -> Unit) {
    var status by remember { mutableStateOf("用手机影视车顶部机器人旁边的「扫一扫」扫这个码，账号密码会自动填好") }
    var qrText by remember { mutableStateOf<String?>(null) }
    var filled by remember { mutableStateOf<Pair<String, String>?>(null) }
    val receiver = remember {
        TvSyncReceiver(
            mode = "login",
            onPayload = { json ->
                val user = json.optString("loginUser").trim()
                val pass = json.optString("loginPass")
                if (user.isBlank() || pass.isBlank()) emptyList()
                else {
                    filled = user to pass
                    listOf("用户名", "密码")
                }
            },
            onDone = { status = "已收到账号密码，填一下 imei 就能登录" },
            onError = { status = it },
        )
    }
    DisposableEffect(receiver) {
        receiver.start()
        onDispose { receiver.stop() }
    }
    LaunchedEffect(receiver) {
        repeat(20) {
            qrText = receiver.qrText()
            if (qrText != null) return@LaunchedEffect
            kotlinx.coroutines.delay(150)
        }
        if (qrText == null) status = "没拿到电视局域网地址，确认电视已连 Wi-Fi/网线再重试"
    }
    LaunchedEffect(filled) {
        filled?.let { (user, pass) ->
            onFilled(user, pass)
            onDismiss()
        }
    }
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val qrSize = (screenHeightDp * 0.52f).coerceIn(180f, 260f).dp
    AlertDialog(
        modifier = Modifier.widthIn(max = 760.dp).heightIn(max = (screenHeightDp * 0.9f).dp),
        onDismissRequest = onDismiss,
        title = { Text("扫码输入账号") },
        text = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.heightIn(max = (screenHeightDp * 0.72f).dp),
            ) {
                val text = qrText
                if (text != null) {
                    val bitmap = remember(text) { qrBitmap(text) }
                    Image(bitmap.asImageBitmap(), contentDescription = "登录同步二维码", modifier = Modifier.size(qrSize))
                    Spacer(Modifier.width(20.dp))
                }
                Column(
                    modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                ) {
                    Text(status)
                    Spacer(Modifier.height(8.dp))
                    Text("只同步用户名和密码，imei 不传、要在电视上自己填。二维码不含账号信息，3 分钟内有效，同一局域网加密直连发送。")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}

@Composable
private fun TvQrContent(mode: String = "keys") {
    val isPush = mode == "push" || mode.startsWith("danmaku")
    var status by remember {
        mutableStateOf(
            when (mode) {
                "danmaku", "danmaku_shell" -> "用手机影视车顶部机器人旁边的「扫一扫」扫这个码，填好壳子弹幕地址推过来"
                "danmaku_logvar" -> "用手机影视车顶部机器人旁边的「扫一扫」扫这个码，填好 LogVar 地址推过来"
                "push" -> "用手机影视车顶部机器人旁边的「扫一扫」扫这个码，选推送接口、直播、视频、壳子弹幕或 LogVar"
                else -> "用手机影视车顶部机器人旁边的「扫一扫」扫这个码"
            },
        )
    }
    var qrText by remember { mutableStateOf<String?>(null) }
    val receiver = remember {
        TvSyncReceiver(
            mode = mode,
            onPayload = { json -> if (isPush) acceptPush(json) else KeySync.apply(json) },
            onDone = { applied ->
                status = if (isPush) "已收到推送：${applied.joinToString("、")}" + if (mode.startsWith("danmaku")) "，已保存" else "，正在打开…"
                else "同步成功：${applied.joinToString("、")}"
            },
            onError = { status = it },
        )
    }
    DisposableEffect(receiver) {
        receiver.start()
        onDispose { receiver.stop() }
    }
    LaunchedEffect(receiver) {
        // 服务端口就绪后再生成二维码（局域网地址拿不到时提示连同一 Wi-Fi）
        repeat(20) {
            qrText = receiver.qrText()
            if (qrText != null) return@LaunchedEffect
            kotlinx.coroutines.delay(150)
        }
        if (qrText == null) status = "没拿到电视局域网地址，确认电视已连 Wi-Fi/网线再重试"
    }
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val qrSize = (screenHeightDp * 0.52f).coerceIn(180f, 260f).dp
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(max = (screenHeightDp * 0.62f).dp),
    ) {
        val text = qrText
        if (text != null) {
            val bitmap = remember(text) { qrBitmap(text) }
            Image(bitmap.asImageBitmap(), contentDescription = if (isPush) "推送二维码" else "同步二维码", modifier = Modifier.size(qrSize))
            Spacer(Modifier.width(20.dp))
        }
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        ) {
            Text(status)
            Spacer(Modifier.height(8.dp))
            Text(
                if (isPush) "二维码只含一次性配对信息，不含推送内容；3 分钟内有效，推送一次即失效。手机和电视要在同一局域网，推送前手机上会让你确认内容。"
                else "二维码只含一次性配对信息，不含密钥；3 分钟内有效，同步一次即失效。手机和电视要在同一局域网。",
            )
        }
    }
}

@Composable
private fun PhoneScanContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasPermission = granted }
    LaunchedEffect(Unit) {
        if (!hasPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    var pairing by remember { mutableStateOf<Pairing?>(null) }
    var status by remember { mutableStateOf("对准电视上的二维码") }
    var sending by remember { mutableStateOf(false) }
    var fileProgress by remember { mutableStateOf(0) }
    val keyPayload = remember { KeySync.collect() }
    val keyLabels = remember { KeySync.labels(keyPayload) }
    // 登录同步只发用户名/密码，imei 不传，电视上自己填
    val loginPayload = remember {
        InternalAuth.saved()?.let {
            JSONObject().put("loginUser", it.user).put("loginPass", it.pass)
        } ?: JSONObject()
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val current = pairing
        if (current == null) {
            if (hasPermission) {
                QrScannerView(
                    modifier = Modifier.fillMaxWidth().height(280.dp),
                    onResult = { text ->
                        val parsed = parsePairing(text)
                        if (parsed != null) {
                            pairing = parsed
                            status = when (parsed.mode) {
                                "login" -> "已扫到电视登录码，确认后把账号密码同步过去"
                                "push" -> "已扫到电视推送码，选好推送类型填好内容再确认"
                                "danmaku", "danmaku_shell" -> "已扫到电视壳子弹幕码，填好壳子弹幕地址再确认"
                                "danmaku_logvar" -> "已扫到电视 LogVar 码，填好 LogVar 地址再确认"
                                else -> "已扫到电视，确认后把密钥同步过去"
                            }
                        } else {
                            status = "这个码不是电视同步码，或已过期"
                        }
                    },
                )
            } else {
                Text("需要相机权限才能扫码")
                TextButton(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("开启相机权限")
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(status)
        } else if (current.mode == "push" || current.mode.startsWith("danmaku")) {
            PhonePushForm(
                initialType = when (current.mode) {
                    "danmaku", "danmaku_shell" -> "danmaku_shell"
                    "danmaku_logvar" -> "danmaku_logvar"
                    else -> "video"
                },
                sending = sending,
                status = status,
                fileProgress = fileProgress,
                onSendFile = { uri, fileName ->
                    sending = true
                    fileProgress = 0
                    status = "正在准备推送文件…"
                    scope.launch {
                        val error = withContext(Dispatchers.IO) {
                            sendFileToTv(context, current, uri, fileName) { percent ->
                                fileProgress = percent
                                status = "正在推送文件… $percent%"
                            }
                        }
                        sending = false
                        status = error ?: "文件推送成功，电视上应该已经收到"
                        if (error == null) pairing = null
                    }
                },
                onSend = { type, name, content ->
                    sending = true
                    status = "正在推送…"
                    scope.launch {
                        val payload = JSONObject()
                            .put("pushType", type)
                            .put("pushName", name)
                            .put("pushContent", content)
                        val error = withContext(Dispatchers.IO) { sendToTv(current, payload) }
                        sending = false
                        status = error ?: if (type.startsWith("danmaku")) "推送成功，电视上弹幕地址已保存" else "推送成功，电视上应该已经打开"
                        if (error == null) pairing = null
                    }
                },
            )
        } else {
            val isLogin = current.mode == "login"
            val payload = if (isLogin) loginPayload else keyPayload
            val labels = if (isLogin) listOf("用户名", "密码") else keyLabels
            if (payload.length() == 0) {
                Text(
                    if (isLogin) "手机上还没登录影视车，先在手机登录好再扫码同步账号。"
                    else "手机上还没配置 TMDB / MDBList / Trakt 密钥，先在手机填好再扫码同步。",
                )
                return@Column
            }
            Text("将同步到电视：${labels.joinToString("、")}")
            Spacer(Modifier.height(8.dp))
            Text(
                if (isLogin) "只在同一局域网内加密直连发送，不经过服务器。imei 不会同步，电视上自己填。"
                else "只在同一局域网内加密直连发送，不经过服务器。Trakt 令牌两台共用，刷新后另一台可能需要重新同步。",
            )
            Spacer(Modifier.height(12.dp))
            Text(status)
            Spacer(Modifier.height(8.dp))
            TextButton(
                enabled = !sending,
                onClick = {
                    sending = true
                    status = "正在同步…"
                    scope.launch {
                        val error = withContext(Dispatchers.IO) { sendToTv(current, payload) }
                        sending = false
                        status = error ?: "同步成功，电视上应该已经收到"
                        if (error == null) pairing = null
                    }
                },
            ) { Text(if (sending) "同步中…" else "确认同步到电视") }
        }
    }
}

@Composable
private fun PhonePushForm(
    initialType: String = "video",
    sending: Boolean,
    status: String,
    fileProgress: Int = 0,
    onSendFile: (uri: Uri, fileName: String) -> Unit = { _, _ -> },
    onSend: (type: String, name: String, content: String) -> Unit,
) {
    val context = LocalContext.current
    var type by remember { mutableStateOf(initialType) }
    var name by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var hint by remember { mutableStateOf("") }
    var pickedFile by remember { mutableStateOf<PickedPushFile?>(null) }
    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val picked = queryPickedPushFile(context, uri)
        when {
            picked == null -> {
                pickedFile = null
                hint = "读不到这个文件，换一个再选"
            }
            picked.name.substringAfterLast('.', "").lowercase() !in PUSH_FILE_EXTENSIONS -> {
                pickedFile = null
                hint = "只能推送 apk、zip、rar、7z、tar、gz、bz2、xz 文件"
            }
            picked.size == 0L -> {
                pickedFile = null
                hint = "文件是空的，不能推送"
            }
            picked.size > MAX_PUSH_FILE_BYTES -> {
                pickedFile = null
                hint = "文件超过 2GB，不能推送"
            }
            else -> {
                pickedFile = picked
                hint = ""
            }
        }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PushChip("推送接口", type == "api") { type = "api" }
            PushChip("推送直播", type == "live") { type = "live" }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PushChip("推送视频", type == "video") { type = "video" }
            PushChip("壳子弹幕", type == "danmaku_shell") { type = "danmaku_shell" }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PushChip("LogVar弹幕", type == "danmaku_logvar") { type = "danmaku_logvar" }
            if (initialType == "video") {
                PushChip("推送文件", type == "file") { type = "file" }
            }
        }
        Spacer(Modifier.height(10.dp))
        if (type == "file") {
            val picked = pickedFile
            Text(
                if (picked == null) "选一个 APK 或压缩包推到电视（apk、zip、rar、7z、tar、gz、bz2、xz，最大 2GB）。"
                else "${picked.name}\n大小：${if (picked.size >= 0) formatPushFileSize(picked.size) else "未知，推送时计算"}",
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                enabled = !sending,
                onClick = { filePicker.launch(arrayOf("*/*")) },
            ) { Text(if (picked == null) "选择文件" else "重新选择文件") }
            Spacer(Modifier.height(6.dp))
            Text("确认后只在同一局域网内加密直连发送到电视，不经过服务器。")
            if (sending) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { fileProgress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text("推送进度：$fileProgress%")
            }
        } else {
        if (type != "video") {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("名称（可不填）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
        }
        OutlinedTextField(
            value = content,
            onValueChange = { content = it },
            label = {
                Text(
                    when (type) {
                        "api" -> "接口配置地址"
                        "live" -> "直播源地址"
                        "danmaku_shell" -> "壳子弹幕地址"
                        "danmaku_logvar" -> "LogVar地址"
                        else -> "视频 / 播放链接"
                    },
                )
            },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                    as? android.content.ClipboardManager
                val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                if (text.isNotBlank()) content = text.trim() else hint = "剪贴板是空的"
            }) { Text("粘贴") }
            if (type == "api") {
                TextButton(onClick = {
                    val url = HistoryHelper.getApiUrl().trim()
                    if (url.isNotBlank()) content = url else hint = "手机还没配置接口"
                }) { Text("用手机当前接口") }
            }
            if (type == "live") {
                TextButton(onClick = {
                    val url = LiveConfigStore.current?.url?.trim().orEmpty()
                    if (url.isNotBlank()) content = url else hint = "手机还没配置直播源"
                }) { Text("用手机当前直播") }
            }
            if (type == "danmaku_shell") {
                TextButton(onClick = {
                    val url = com.github.tvbox.osc.mobile.ui.settings.DanmakuServiceConfig
                        .danmakuShellBaseFilled.trim()
                    if (url.isNotBlank()) content = url else hint = "手机还没配置壳子弹幕地址"
                }) { Text("用手机当前壳子弹幕") }
            }
            if (type == "danmaku_logvar") {
                TextButton(onClick = {
                    val url = com.github.tvbox.osc.mobile.ui.settings.DanmakuServiceConfig
                        .logvarFirstUrl.trim()
                    if (url.isNotBlank()) content = url else hint = "手机还没配置 LogVar 地址"
                }) { Text("用手机当前LogVar") }
            }
        }
        Text(
            when (type) {
                "api" -> "确认后电视会切换到这个接口并刷新首页。只在同一局域网内加密直连发送。"
                "live" -> "确认后电视会登记这个直播源并打开频道。只在同一局域网内加密直连发送。"
                "danmaku_shell" -> "确认后电视会把这个地址保存到壳子弹幕地址框。只在同一局域网内加密直连发送。"
                "danmaku_logvar" -> "确认后电视会把这个地址保存到 LogVar 列表第一个。只在同一局域网内加密直连发送。"
                else -> "确认后电视会直接打开播放这个链接。只在同一局域网内加密直连发送。"
            },
        )
        }
        if (hint.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(hint)
        }
        Spacer(Modifier.height(8.dp))
        Text(status)
        Spacer(Modifier.height(8.dp))
        TextButton(
            enabled = !sending && (if (type == "file") pickedFile != null else content.isNotBlank()),
            onClick = {
                if (type == "file") {
                    pickedFile?.let { onSendFile(it.uri, it.name) }
                } else {
                    val value = content.trim()
                    hint = when {
                        (type == "api" || type == "live" || type.startsWith("danmaku")) &&
                            !value.startsWith("http://") && !value.startsWith("https://") ->
                            "地址要以 http:// 或 https:// 开头"
                        value.length > 8000 -> "内容太长了"
                        else -> ""
                    }
                    if (hint.isEmpty()) onSend(type, name.trim(), value)
                }
            },
        ) { Text(if (sending) "推送中…" else "确认推送到电视") }
    }
}


private data class PickedPushFile(val uri: Uri, val name: String, val size: Long)

private fun queryPickedPushFile(context: Context, uri: Uri): PickedPushFile? {
    var name = ""
    var size = -1L
    runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex >= 0) name = cursor.getString(nameIndex).orEmpty()
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
    }
    if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: return null
    return PickedPushFile(uri, name, size)
}

private fun formatPushFileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / (1024.0 * 1024))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024 * 1024))
}

/** 读满一块（或到文件尾），返回实际字节数。 */
private fun readChunk(input: InputStream, buffer: ByteArray): Int {
    var total = 0
    while (total < buffer.size) {
        val n = input.read(buffer, total, buffer.size - total)
        if (n < 0) break
        total += n
    }
    return total
}

private fun writeIntBigEndian(out: BufferedOutputStream, value: Int) {
    out.write(value ushr 24)
    out.write(value ushr 16)
    out.write(value ushr 8)
    out.write(value)
}

/**
 * 推送文件到电视：先流式算 SHA-256 和大小（大小未知也靠这遍），再第二遍分帧加密发送。
 * 协议：POST /file，头带令牌、文件名、明文大小和 SHA-256；正文每块明文 256KB 一帧，
 * 帧 = [4 字节大端密文长度][12 字节随机 IV][AES/GCM 密文含 tag]，
 * 密钥 = SHA256(令牌)，AAD = 8 字节大端块序号（从 0）。
 */
private fun sendFileToTv(
    context: Context,
    pairing: Pairing,
    uri: Uri,
    fileName: String,
    onProgress: (Int) -> Unit,
): String? {
    if (fileName.substringAfterLast('.', "").lowercase() !in PUSH_FILE_EXTENSIONS) {
        return "只能推送 apk、zip、rar、7z、tar、gz、bz2、xz 文件"
    }
    return try {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        val first = context.contentResolver.openInputStream(uri)
            ?: return "读不到这个文件，换一个再选"
        first.use { input ->
            val buffer = ByteArray(FILE_CHUNK_BYTES)
            while (true) {
                val n = readChunk(input, buffer)
                if (n == 0) break
                size += n
                if (size > MAX_PUSH_FILE_BYTES) return "文件超过 2GB，不能推送"
                digest.update(buffer, 0, n)
                if (n < buffer.size) break
            }
        }
        if (size == 0L) return "文件是空的，不能推送"
        val sha256 = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val chunkCount = (size + FILE_CHUNK_BYTES - 1) / FILE_CHUNK_BYTES
        // 每帧开销：4 长度 + 12 IV + 16 GCM tag
        val totalLength = size + chunkCount * 32

        val second = context.contentResolver.openInputStream(uri)
            ?: return "读不到这个文件，换一个再选"
        val connection = URL("http://${pairing.host}:${pairing.port}/file").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 5_000
            connection.readTimeout = 120_000
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(totalLength)
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.setRequestProperty("X-Pair-Token", pairing.token)
            connection.setRequestProperty("X-File-Name", URLEncoder.encode(fileName, "UTF-8"))
            connection.setRequestProperty("X-File-Size", size.toString())
            connection.setRequestProperty("X-File-Sha256", sha256)
            val key = aesKey(pairing.token)
            val random = SecureRandom()
            var sent = 0L
            var chunkIndex = 0L
            onProgress(0)
            second.use { input ->
                BufferedOutputStream(connection.outputStream, FILE_CHUNK_BYTES).use { out ->
                    val buffer = ByteArray(FILE_CHUNK_BYTES)
                    while (true) {
                        val n = readChunk(input, buffer)
                        if (n == 0) break
                        val iv = ByteArray(12).also(random::nextBytes)
                        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
                        val aad = ByteArray(8)
                        var rest = chunkIndex
                        for (i in 7 downTo 0) {
                            aad[i] = (rest and 0xFF).toByte()
                            rest = rest ushr 8
                        }
                        cipher.updateAAD(aad)
                        val encrypted = cipher.doFinal(buffer, 0, n)
                        writeIntBigEndian(out, encrypted.size)
                        out.write(iv)
                        out.write(encrypted)
                        sent += n
                        chunkIndex++
                        onProgress(((sent * 100) / size).toInt().coerceIn(0, 100))
                        if (n < buffer.size) break
                    }
                    out.flush()
                }
            }
            if (sent != size) return "文件读取不完整，重新选择再推送"
            val code = connection.responseCode
            if (code == 200) {
                onProgress(100)
                null
            } else {
                "电视拒绝了文件推送（$code），二维码可能已过期，重新扫"
            }
        } finally {
            connection.disconnect()
        }
    } catch (e: Exception) {
        "文件推送失败：确认手机和电视同一 Wi-Fi，二维码没过期（${e.message ?: "未知错误"}）"
    }
}

private fun sendToTv(pairing: Pairing, payload: JSONObject): String? {
    return try {
        val connection = URL("http://${pairing.host}:${pairing.port}/sync").openConnection() as HttpURLConnection
        connection.requestMethod = "POST"
        connection.connectTimeout = 5_000
        connection.readTimeout = 10_000
        connection.doOutput = true
        connection.setRequestProperty("Content-Type", "application/json")
        connection.setRequestProperty("X-Pair-Token", pairing.token)
        val body = encrypt(pairing.token, payload.toString()).toString().toByteArray(Charsets.UTF_8)
        connection.outputStream.use { it.write(body) }
        if (connection.responseCode == 200) null else "电视拒绝了同步（${connection.responseCode}），二维码可能已过期，重新扫"
    } catch (e: Exception) {
        "连不上电视：确认手机和电视同一 Wi-Fi，二维码没过期（${e.message ?: "未知错误"}）"
    }
}

/** Camera2 预览 + ZXing 识别，只认影视车电视同步码。 */
@Composable
private fun QrScannerView(modifier: Modifier, onResult: (String) -> Unit) {
    val context = LocalContext.current
    val holder = remember { ScannerHolder(context, onResult) }
    DisposableEffect(holder) {
        onDispose { holder.close() }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        holder.open(surface)
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        holder.close()
                        return true
                    }

                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
            }
        },
    )
}

private class ScannerHolder(
    private val context: Context,
    private val onResult: (String) -> Unit,
) {
    private val thread = HandlerThread("qr-scanner").apply { start() }
    private val handler = Handler(thread.looper)
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    @Volatile private var delivered = false
    @Volatile private var lastDecodeAt = 0L

    fun open(texture: SurfaceTexture) {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val cameraId = manager.cameraIdList.firstOrNull { id ->
            manager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: manager.cameraIdList.firstOrNull() ?: return
        texture.setDefaultBufferSize(1280, 720)
        val imageReader = ImageReader.newInstance(1280, 720, ImageFormat.YUV_420_888, 2)
        reader = imageReader
        imageReader.setOnImageAvailableListener({ r ->
            val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (!delivered && now - lastDecodeAt > 250) {
                    lastDecodeAt = now
                    decode(image.width, image.height, image.planes[0])?.let { text ->
                        delivered = true
                        Handler(context.mainLooper).post { onResult(text) }
                    }
                }
            } catch (_: Exception) {
                // 单帧识别失败继续下一帧
            } finally {
                image.close()
            }
        }, handler)
        try {
            @Suppress("MissingPermission")
            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    camera = device
                    val previewSurface = Surface(texture)
                    device.createCaptureSession(
                        listOf(previewSurface, imageReader.surface),
                        object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                session = s
                                val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                    addTarget(previewSurface)
                                    addTarget(imageReader.surface)
                                }
                                runCatching { s.setRepeatingRequest(request.build(), null, handler) }
                            }

                            override fun onConfigureFailed(s: CameraCaptureSession) = Unit
                        },
                        handler,
                    )
                }

                override fun onDisconnected(device: CameraDevice) = device.close()
                override fun onError(device: CameraDevice, error: Int) = device.close()
            }, handler)
        } catch (_: Exception) {
            // 无相机权限/相机被占用时预览为空，界面已有权限提示
        }
    }

    private fun decode(width: Int, height: Int, plane: android.media.Image.Plane): String? {
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val luminance = ByteArray(width * height)
        if (pixelStride == 1 && rowStride == width) {
            buffer.get(luminance, 0, minOf(luminance.size, buffer.remaining()))
        } else {
            val row = ByteArray(rowStride)
            for (y in 0 until height) {
                buffer.position(y * rowStride)
                buffer.get(row, 0, minOf(rowStride, buffer.remaining()))
                for (x in 0 until width) {
                    luminance[y * width + x] = row[x * pixelStride]
                }
            }
        }
        val source = PlanarYUVLuminanceSource(luminance, width, height, 0, 0, width, height, false)
        val reader = MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true,
                ),
            )
        }
        return runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source))).text }.getOrNull()
    }

    fun close() {
        runCatching { session?.close() }
        runCatching { camera?.close() }
        runCatching { reader?.close() }
        session = null
        camera = null
        reader = null
        thread.quitSafely()
    }
}
