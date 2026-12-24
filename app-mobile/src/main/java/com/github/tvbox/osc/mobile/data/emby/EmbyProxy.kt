package com.github.tvbox.osc.mobile.data.emby

import android.os.Build
import android.util.Base64
import com.github.tvbox.osc.util.ApiLinkCrypto
import com.orhanobut.hawk.Hawk
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import org.conscrypt.Conscrypt
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.util.concurrent.ConcurrentHashMap

/**
 * Emby 专用节点代理：自定义订阅链接解析节点，选中的节点只对 Emby 流量生效
 * （API / 海报 / 播放流都经本地中继转发），不影响站源、直播、AI 等其他网络。
 * 支持节点：Shadowsocks(AEAD)、Trojan、AnyTLS、VLESS(TCP/TLS/WS，含 ECH)、SOCKS5、HTTP 代理。
 * ECH：打包 Conscrypt 做真 ECH（不靠系统 API），配置取节点自带 base64，
 * 没有则经 DoH 查 query-server-name 的 HTTPS 记录；ECH 失败回退明文 SNI 重连一次。
 * VMess / Hysteria2 / TUIC 等暂不支持，列表里标注。
 */
object EmbyProxy {

    data class Node(
        val name: String,
        val type: String,
        val server: String,
        val port: Int,
        val password: String = "",
        val uuid: String = "",
        val cipher: String = "",
        val tls: Boolean = false,
        val sni: String = "",
        val network: String = "tcp",
        val wsPath: String = "",
        val wsHost: String = "",
        val raw: String = "",
        val echEnable: Boolean = false,
        val echConfig: String = "",
        val echQueryName: String = "",
    ) {
        val supported: Boolean get() = type in SUPPORTED
        val id: String get() = "$type|$server|$port|$name"
        fun toJson(): JSONObject = JSONObject().apply {
            put("name", name); put("type", type); put("server", server); put("port", port)
            put("password", password); put("uuid", uuid); put("cipher", cipher); put("tls", tls)
            put("sni", sni); put("network", network); put("wsPath", wsPath); put("wsHost", wsHost)
            put("raw", raw); put("echEnable", echEnable); put("echConfig", echConfig)
            put("echQueryName", echQueryName)
        }
        companion object {
            fun fromJson(o: JSONObject) = Node(
                o.optString("name"), o.optString("type"), o.optString("server"), o.optInt("port"),
                o.optString("password"), o.optString("uuid"), o.optString("cipher"), o.optBoolean("tls"),
                o.optString("sni"), o.optString("network", "tcp"), o.optString("wsPath"),
                o.optString("wsHost"), o.optString("raw"), o.optBoolean("echEnable"),
                o.optString("echConfig"), o.optString("echQueryName"),
            )
        }
    }

    private val SUPPORTED = setOf("ss", "trojan", "anytls", "vless", "socks5", "http")
    private const val KEY_SUB_URL = "emby_sub_url"
    private const val KEY_NODES = "emby_nodes"
    private const val KEY_SELECTED = "emby_node_selected"

    fun subscriptionUrl(): String =
        ApiLinkCrypto.decryptSecret(Hawk.get<String>(KEY_SUB_URL, "") ?: "")
    fun saveSubscriptionUrl(url: String) {
        if (url.isBlank()) Hawk.delete(KEY_SUB_URL)
        else Hawk.put(KEY_SUB_URL, ApiLinkCrypto.encryptSecret(url.trim()))
    }

    fun nodes(): List<Node> = runCatching {
        val arr = JSONArray(Hawk.get<String>(KEY_NODES, "[]") ?: "[]")
        (0 until arr.length()).map { Node.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun saveNodes(list: List<Node>) {
        val arr = JSONArray(); list.forEach { arr.put(it.toJson()) }
        Hawk.put(KEY_NODES, arr.toString())
    }

    fun selectedId(): String = Hawk.get<String>(KEY_SELECTED, "") ?: ""
    fun select(id: String) { Hawk.put(KEY_SELECTED, id) }
    fun selectedNode(): Node? = nodes().firstOrNull { it.id == selectedId() && it.supported }
    val enabled: Boolean get() = selectedNode() != null

    fun fetchSubscription(url: String): List<Node> {
        // 直接粘贴节点内容（分享链接多行/Clash YAML）也认，不必先托管成订阅链接
        if (url.contains("://") && !url.trim().startsWith("http")) {
            val parsed = parseSubscription(url)
            if (parsed.isEmpty()) throw IOException("粘贴内容里没解析到节点")
            saveNodes(parsed)
            if (selectedId().isNotEmpty() && parsed.none { it.id == selectedId() }) select("")
            return parsed
        }
        val conn = URL(url.trim()).openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 10000; conn.readTimeout = 15000
        conn.setRequestProperty("User-Agent", "clash.meta")
        val body = conn.inputStream.bufferedReader().readText()
        val parsed = parseSubscription(body)
        if (parsed.isEmpty()) throw IOException("订阅里没解析到节点")
        saveSubscriptionUrl(url); saveNodes(parsed)
        if (selectedId().isNotEmpty() && parsed.none { it.id == selectedId() }) select("")
        return parsed
    }

    fun parseSubscription(body: String): List<Node> {
        val text = body.trim()
        if (text.contains("proxies:")) return parseClashYaml(text)
        val decoded = runCatching {
            val clean = text.replace("\\s".toRegex(), "")
            String(Base64.decode(clean, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull()
        val lines = (if (decoded != null && decoded.contains("://")) decoded else text)
            .lines().map { it.trim() }.filter { it.contains("://") }
        return lines.mapNotNull { parseLink(it) }
    }

    private fun parseLink(link: String): Node? = runCatching {
        val scheme = link.substringBefore("://").lowercase()
        val rest = link.substringAfter("://")
        val name = URLDecoder.decode(rest.substringAfter("#", ""), "UTF-8")
        val main = rest.substringBefore("#")
        when (scheme) {
            "ss" -> {
                val at = main.lastIndexOf('@')
                if (at < 0) {
                    val dec = String(Base64.decode(main, Base64.DEFAULT), Charsets.UTF_8)
                    val mp = dec.substringBefore("@"); val hp = dec.substringAfter("@")
                    Node(name.ifBlank { hp }, "ss", hp.substringBeforeLast(":"),
                        hp.substringAfterLast(":").substringBefore("/").toInt(),
                        password = mp.substringAfter(":"), cipher = mp.substringBefore(":"), raw = link)
                } else {
                    val userInfo = main.substring(0, at)
                    val hp = main.substring(at + 1).substringBefore("/").substringBefore("?")
                    val mp = if (userInfo.contains(":")) URLDecoder.decode(userInfo, "UTF-8")
                    else String(Base64.decode(userInfo, Base64.DEFAULT), Charsets.UTF_8)
                    Node(name.ifBlank { hp }, "ss", hp.substringBeforeLast(":"),
                        hp.substringAfterLast(":").toInt(),
                        password = mp.substringAfter(":"), cipher = mp.substringBefore(":"), raw = link)
                }
            }
            "trojan", "anytls", "vless", "vmess", "hysteria2", "hy2", "tuic", "socks5", "socks", "http", "https" -> {
                val type = when (scheme) { "hy2" -> "hysteria2"; "socks" -> "socks5"; "https" -> "http"; else -> scheme }
                if (type == "vmess") {
                    val dec = String(Base64.decode(main, Base64.DEFAULT), Charsets.UTF_8)
                    val o = JSONObject(dec)
                    return@runCatching Node(
                        o.optString("ps").ifBlank { name }, "vmess", o.optString("add"), o.optInt("port"),
                        uuid = o.optString("id"), tls = o.optString("tls") == "tls",
                        sni = o.optString("sni"), network = o.optString("net", "tcp"),
                        wsPath = o.optString("path"), wsHost = o.optString("host"), raw = link,
                    )
                }
                val at = main.lastIndexOf('@')
                val userInfo = if (at >= 0) URLDecoder.decode(main.substring(0, at), "UTF-8") else ""
                val afterAt = if (at >= 0) main.substring(at + 1) else main
                val hp = afterAt.substringBefore("/").substringBefore("?")
                val query = afterAt.substringAfter("?", "")
                val q = query.split("&").mapNotNull {
                    val kv = it.split("=", limit = 2)
                    if (kv.size == 2) kv[0] to URLDecoder.decode(kv[1], "UTF-8") else null
                }.toMap()
                val ech = echFromQuery(q)
                Node(
                    name.ifBlank { hp }, type, hp.substringBeforeLast(":"),
                    hp.substringAfterLast(":").toIntOrNull() ?: 443,
                    password = if (type == "vless") "" else userInfo.substringAfter(":", userInfo),
                    uuid = if (type == "vless") userInfo else "",
                    tls = q["security"] in setOf("tls", "reality") || type == "trojan" || type == "anytls" || type == "hysteria2" || ech.first,
                    sni = q["sni"] ?: q["peer"] ?: "",
                    network = q["type"] ?: "tcp",
                    wsPath = q["path"] ?: "",
                    wsHost = q["host"] ?: "",
                    raw = link,
                    echEnable = ech.first, echConfig = ech.second, echQueryName = ech.third,
                )
            }
            else -> null
        }
    }.getOrNull()

    /** 分享链接 ECH 参数：ech=域名→query-server-name，ech=base64→config，ech=true/yes→开。 */
    private fun echFromQuery(q: Map<String, String>): Triple<Boolean, String, String> {
        var enable = false; var config = ""; var query = ""
        val raw = (q["ech"] ?: q["ech-config"] ?: q["echConfigList"] ?: q["ech_config"] ?: "").trim()
        when {
            raw.lowercase() in setOf("true", "yes", "1", "on") -> enable = true
            raw.matches(Regex("[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")) -> { enable = true; query = raw }
            raw.isNotBlank() -> { enable = true; config = raw }
        }
        (q["ech-query-server-name"] ?: q["query-server-name"] ?: q["echQueryServerName"])
            ?.takeIf { it.isNotBlank() }?.let { enable = true; query = it }
        if ((q["ech-enable"] ?: q["echEnable"])?.lowercase() in setOf("true", "yes", "1")) enable = true
        return Triple(enable, config, query)
    }

    private fun parseClashYaml(text: String): List<Node> {
        val result = mutableListOf<Node>()
        var inProxies = false
        var cur: MutableMap<String, String>? = null
        var section = ""
        fun flush() {
            val m = cur ?: return
            val type = (m["type"] ?: "").lowercase().let {
                when (it) { "shadowsocks" -> "ss"; "hy2" -> "hysteria2"; else -> it }
            }
            val server = m["server"] ?: ""
            val port = m["port"]?.toIntOrNull() ?: 0
            if (server.isNotBlank() && port > 0) result.add(
                Node(
                    m["name"] ?: server, type, server, port,
                    password = m["password"] ?: "", uuid = m["uuid"] ?: "",
                    cipher = m["cipher"] ?: "",
                    tls = m["tls"] == "true" || type == "trojan" || type == "anytls" || m["ech-enable"] == "true",
                    sni = m["sni"] ?: m["servername"] ?: "",
                    network = m["network"] ?: "tcp",
                    wsPath = m["ws-path"] ?: "",
                    wsHost = m["ws-host"] ?: "",
                    echEnable = m["ech-enable"] == "true" || !m["ech-config"].isNullOrBlank() ||
                        !m["ech-query"].isNullOrBlank(),
                    echConfig = m["ech-config"] ?: "",
                    echQueryName = m["ech-query"] ?: "",
                )
            )
            cur = null
        }
        for (rawLine in text.lines()) {
            val line = rawLine.trimEnd()
            if (line.startsWith("proxies:")) { inProxies = true; continue }
            if (!inProxies) continue
            if (line.isNotBlank() && !line.startsWith(" ") && !line.startsWith("-")) break
            val t = line.trim()
            if (t.startsWith("- name:") || (t.startsWith("- ") && t.contains("name:"))) {
                flush(); cur = mutableMapOf(); section = ""
                val kv = t.removePrefix("-").trim()
                if (kv.contains(":")) cur!![kv.substringBefore(":").trim()] = unquote(kv.substringAfter(":").trim())
                continue
            }
            if (t == "-") { flush(); cur = mutableMapOf(); continue }
            val m = cur ?: continue
            when {
                t.startsWith("ech-opts:") -> {
                    section = "ech"
                    parseInlineOpts(t.substringAfter("ech-opts:")) { k, v ->
                        when (k) {
                            "enable" -> m["ech-enable"] = v
                            "config" -> m["ech-config"] = v
                            "query-server-name" -> m["ech-query"] = v
                        }
                    }
                }
                t.startsWith("ws-opts:") -> {
                    section = "ws"
                    parseInlineOpts(t.substringAfter("ws-opts:")) { k, v ->
                        if (k == "path") m["ws-path"] = v
                    }
                }
                t.startsWith("headers:") -> if (section == "ws") section = "ws-headers"
                t.contains(":") -> {
                    val k = t.substringBefore(":").trim()
                    val v = unquote(t.substringAfter(":").trim())
                    when {
                        section == "ech" && k == "enable" -> m["ech-enable"] = v
                        section == "ech" && k == "config" -> m["ech-config"] = v
                        section == "ech" && k == "query-server-name" -> m["ech-query"] = v
                        section == "ws" && k == "path" -> m["ws-path"] = v
                        section == "ws-headers" && k.equals("Host", true) -> m["ws-host"] = v
                        k in setOf("name", "type", "server", "port", "password", "uuid", "cipher", "tls", "sni", "servername", "network") -> {
                            if (k == "name" && m.containsKey("name")) { flush(); cur = mutableMapOf(); cur!![k] = v }
                            else m[k] = v
                            if (k != "network") section = ""
                        }
                    }
                }
            }
        }
        flush()
        return result
    }

    /** 解析 YAML flow 写法 {enable: true, query-server-name: x}，块写法返回空。 */
    private fun parseInlineOpts(text: String, put: (String, String) -> Unit) {
        val body = text.trim().removeSurrounding("{", "}")
        if (!body.contains(":")) return
        for (part in body.split(",")) {
            val kv = part.split(":", limit = 2)
            if (kv.size == 2) put(kv[0].trim(), unquote(kv[1].trim()))
        }
    }

    private fun unquote(v: String): String =
        v.removeSurrounding("\"").removeSurrounding("'").trim()

    @Volatile private var relayPort = 0
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "emby-relay").apply { isDaemon = true } }

    @Synchronized
    fun relayBase(): String {
        if (relayPort == 0) {
            val server = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
            relayPort = server.localPort
            pool.execute {
                while (true) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    pool.execute { runCatching { handleRelay(client) } }
                }
            }
        }
        return "http://127.0.0.1:$relayPort"
    }

    fun wrap(url: String): String =
        if (!enabled) url else relayBase() + "/r?u=" + URLEncoder.encode(url, "UTF-8")

    private fun handleRelay(client: Socket) {
        client.soTimeout = 60000
        val input = BufferedInputStream(client.getInputStream())
        val headerBytes = readUntilDoubleCrlf(input) ?: run { client.close(); return }
        val headerText = String(headerBytes, Charsets.ISO_8859_1)
        val lines = headerText.lines()
        val first = lines.firstOrNull() ?: run { client.close(); return }
        val parts = first.split(" ")
        if (parts.size < 2) { client.close(); return }
        val method = parts[0]; val path = parts[1]
        val target = URLDecoder.decode(path.substringAfter("u=", ""), "UTF-8")
        if (!target.startsWith("http")) { client.close(); return }
        val url = URL(target)
        val isTls = url.protocol == "https"
        val host = url.host
        val port = if (url.port > 0) url.port else if (isTls) 443 else 80
        val headers = lines.drop(1).mapNotNull {
            val i = it.indexOf(':'); if (i > 0) it.substring(0, i).trim() to it.substring(i + 1).trim() else null
        }.toMutableList()
        val contentLength = headers.firstOrNull { it.first.equals("Content-Length", true) }?.second?.toIntOrNull() ?: 0
        val body = if (contentLength > 0) ByteArray(contentLength).also { readFully(input, it) } else ByteArray(0)

        val node = selectedNode()
        var upstream: Socket = if (node != null) dial(node, host, port) else Socket().apply {
            connect(InetSocketAddress(host, port), 15000)
        }
        upstream.soTimeout = 60000
        if (isTls) upstream = wrapTls(upstream, host)
        val out = upstream.getOutputStream()
        val reqPath = (url.path.ifEmpty { "/" }) + if (url.query != null) "?" + url.query else ""
        val sb = StringBuilder()
        sb.append("$method $reqPath HTTP/1.1\r\n")
        sb.append("Host: ${url.host}${if (url.port > 0) ":${url.port}" else ""}\r\n")
        for ((k, v) in headers) {
            if (k.equals("Host", true) || k.equals("Proxy-Connection", true) ||
                k.equals("Connection", true) || k.equals("Accept-Encoding", true)) continue
            sb.append("$k: $v\r\n")
        }
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (body.isNotEmpty()) out.write(body)
        out.flush()
        val upIn = upstream.getInputStream()
        val clientOut = client.getOutputStream()
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = upIn.read(buf); if (n < 0) break
            clientOut.write(buf, 0, n); clientOut.flush()
        }
        runCatching { upstream.close() }; runCatching { client.close() }
    }

    private fun readUntilDoubleCrlf(input: InputStream): ByteArray? {
        val buf = ByteArrayOutputStream()
        var matched = 0
        val end = byteArrayOf(13, 10, 13, 10)
        while (buf.size() < 65536) {
            val b = input.read(); if (b < 0) return null
            buf.write(b)
            matched = if (b.toByte() == end[matched]) matched + 1 else if (b == 13) 1 else 0
            if (matched == 4) return buf.toByteArray()
        }
        return null
    }

    private fun readFully(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off); if (n < 0) break; off += n
        }
    }

    private fun wrapTls(socket: Socket, host: String, alpnHttp11: Boolean = false): Socket {
        val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
        val ssl = factory.createSocket(socket, host, socket.port, true) as SSLSocket
        ssl.sslParameters = SSLParameters().apply {
            serverNames = listOf(SNIHostName(host))
            if (alpnHttp11 && Build.VERSION.SDK_INT >= 29) applicationProtocols = arrayOf("http/1.1")
        }
        remainingTestMs()?.let { ssl.soTimeout = it }
        ssl.startHandshake()
        return ssl
    }

    /**
     * 连节点并完成 TLS：节点带 ECH 时用打包的 Conscrypt 加密 ClientHello
     * （内层 SNI 仍是节点 sni，外层只露 query-server-name 的公开名）；
     * ECH 配置拉不到或握手被拒时回退明文 SNI 重连一次，不直接判死。
     */
    private fun connectTlsNode(node: Node): Socket {
        val host = node.sni.ifBlank { node.server }
        val alpn = node.network == "ws"
        if (!node.echEnable) return wrapTls(connectNode(node), host, alpn)
        try {
            val config = echConfigList(node)
            val ctx = SSLContext.getInstance("TLS", Conscrypt.newProvider())
            ctx.init(null, null, null)
            val raw = connectNode(node)
            val ssl = ctx.socketFactory.createSocket(raw, host, raw.port, true) as SSLSocket
            ssl.sslParameters = SSLParameters().apply {
                serverNames = listOf(SNIHostName(host))
                if (alpn && Build.VERSION.SDK_INT >= 29) applicationProtocols = arrayOf("http/1.1")
            }
            Conscrypt.setEchConfigList(ssl, config)
            remainingTestMs()?.let { ssl.soTimeout = it }
            ssl.startHandshake()
            return ssl
        } catch (e: Exception) {
            // 测速预算快耗尽时不再回退重连，避免单节点耗时成倍叠加拖住整轮
            val remain = runCatching { remainingTestMs() }.getOrNull()
            if (testDeadlineMs.get() != null && (remain == null || remain < 800)) throw e
            return wrapTls(connectNode(node), host, alpn)
        }
    }

    private val echCache = ConcurrentHashMap<String, ByteArray>()
    @Volatile private var echFailAt = 0L

    private fun echConfigList(node: Node): ByteArray {
        if (node.echConfig.isNotBlank()) {
            val clean = node.echConfig.replace('-', '+').replace('_', '/')
            val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
            return Base64.decode(padded, Base64.DEFAULT)
        }
        val queryName = node.echQueryName.ifBlank { node.sni.ifBlank { node.server } }
        echCache[queryName]?.let { return it }
        if (System.currentTimeMillis() - echFailAt < 60_000) throw IOException("ECH 配置暂不可用")
        val query = dnsQuery(queryName, 65)
        // 阿里 DoH 优先（订阅 customDNS 常用它），再腾讯、UDP 直查、Cloudflare/Google
        val attempts: List<() -> ByteArray?> = listOf(
            { dohQuery("https://dns.alidns.com/dns-query", query) },
            { dohQuery("https://doh.pub/dns-query", query) },
            { udpDnsQuery("223.5.5.5", query) },
            { dohQuery("https://cloudflare-dns.com/dns-query", query) },
            { dohQuery("https://dns.google/dns-query", query) },
        )
        for (attempt in attempts) {
            val resp = runCatching { attempt() }.getOrNull() ?: continue
            val config = runCatching { parseEchFromHttpsRecord(resp) }.getOrNull()
            if (config != null && config.isNotEmpty()) {
                echCache[queryName] = config
                return config
            }
        }
        echFailAt = System.currentTimeMillis()
        throw IOException("没查到 $queryName 的 ECH 配置")
    }

    private fun dnsQuery(name: String, type: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x12, 0x34, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in name.trimEnd('.').split(".")) {
            val b = label.toByteArray(Charsets.US_ASCII)
            out.write(b.size); out.write(b)
        }
        out.write(0)
        out.write(byteArrayOf((type shr 8).toByte(), type.toByte(), 0, 1))
        return out.toByteArray()
    }

    private fun dohQuery(url: String, query: ByteArray): ByteArray? {
        val conn = URL(url).openConnection() as java.net.HttpURLConnection
        // 测速时单次 DoH 最多占 1.5 秒预算，避免 5 个尝试串行吃光整轮
        val dt = remainingTestMs()?.coerceAtMost(1500) ?: 6000
        if (dt < 300) return null
        conn.connectTimeout = dt; conn.readTimeout = dt
        conn.requestMethod = "POST"
        conn.setRequestProperty("Content-Type", "application/dns-message")
        conn.setRequestProperty("Accept", "application/dns-message")
        conn.doOutput = true
        conn.outputStream.use { it.write(query) }
        if (conn.responseCode != 200) return null
        return conn.inputStream.readBytes()
    }

    private fun udpDnsQuery(server: String, query: ByteArray): ByteArray? {
        DatagramSocket().use { sock ->
            sock.soTimeout = remainingTestMs()?.coerceAtMost(1000) ?: 4000
            sock.send(DatagramPacket(query, query.size, InetAddress.getByName(server), 53))
            val buf = ByteArray(4096)
            val packet = DatagramPacket(buf, buf.size)
            sock.receive(packet)
            return buf.copyOf(packet.length)
        }
    }

    /** 从 DNS 响应里取 HTTPS(65) 记录 SvcParams 中 key=5 的 ECHConfigList。 */
    private fun parseEchFromHttpsRecord(msg: ByteArray): ByteArray? {
        if (msg.size < 12) return null
        fun u16(off: Int) = ((msg[off].toInt() and 0xFF) shl 8) or (msg[off + 1].toInt() and 0xFF)
        fun skipName(off: Int): Int {
            var i = off
            while (i < msg.size) {
                val len = msg[i].toInt() and 0xFF
                if (len == 0) return i + 1
                if (len and 0xC0 == 0xC0) return i + 2
                i += 1 + len
            }
            return i
        }
        var off = 12
        repeat(u16(4)) { off = skipName(off) + 4 }
        repeat(u16(6)) {
            off = skipName(off)
            if (off + 10 > msg.size) return null
            val type = u16(off); val rdLen = u16(off + 8)
            val rdata = off + 10
            if (type == 65 && rdata + rdLen <= msg.size) {
                var p = rdata + 2 // SvcPriority
                p = skipName(p) // TargetName
                val end = rdata + rdLen
                while (p + 4 <= end) {
                    val key = u16(p); val len = u16(p + 2); p += 4
                    if (p + len > end) break
                    if (key == 5) return msg.copyOfRange(p, p + len)
                    p += len
                }
            }
            off = rdata + rdLen
        }
        return null
    }

    fun dial(node: Node, host: String, port: Int): Socket = when (node.type) {
        "socks5" -> dialSocks5(node, host, port)
        "http" -> dialHttpProxy(node, host, port)
        "ss" -> dialShadowsocks(node, host, port)
        "trojan" -> dialTrojan(node, host, port)
        "anytls" -> dialAnyTls(node, host, port)
        "vless" -> dialVless(node, host, port)
        else -> throw IOException("不支持的节点类型 ${node.type}")
    }

    // 测速总预算截止时间：testNode 在拨号线程上设置，各步（连接/TLS 握手/
    // ECH 的 DoH/回退重连）都只用剩余预算，不再每步各占一份超时叠加。
    private val testDeadlineMs = ThreadLocal<Long>()

    /** 测速剩余预算毫秒；非测速返回 null，预算耗尽抛异常直接判不通。 */
    private fun remainingTestMs(): Int? {
        val deadline = testDeadlineMs.get() ?: return null
        val remain = deadline - System.currentTimeMillis()
        if (remain <= 0) throw IOException("测速超时")
        return remain.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    // 测速专用线程池，与中继 pool 分开，卡住的测速线程不占中继
    private val testPool = Executors.newCachedThreadPool { r ->
        Thread(r, "emby-test-dial").apply { isDaemon = true }
    }

    fun testNode(node: Node, host: String, port: Int, timeoutMs: Int = 3000): Long {
        val start = System.currentTimeMillis()
        val future = testPool.submit<Long> {
            testDeadlineMs.set(start + timeoutMs)
            try {
                runCatching {
                    dial(node, host, port).use { System.currentTimeMillis() - start }
                }.getOrDefault(-1)
            } finally { testDeadlineMs.remove() }
        }
        // 硬超时：到点直接判不通返回，不等阻塞 IO（DNS/握手）自然结束；
        // 守护线程各步受剩余预算约束，最多再滞留一小段时间自行消亡
        return runCatching {
            future.get(timeoutMs + 500L, java.util.concurrent.TimeUnit.MILLISECONDS)
        }.getOrElse { future.cancel(true); -1 }
    }

    private fun connectNode(node: Node): Socket = Socket().apply {
        connect(InetSocketAddress(node.server, node.port), remainingTestMs() ?: 12000)
        soTimeout = remainingTestMs() ?: 30000
    }

    private fun addrBytes(host: String): Pair<Int, ByteArray> {
        val ip = runCatching { InetAddress.getByName(host) }.getOrNull()
        return if (ip != null && host.matches(Regex("[0-9.]+"))) 1 to ip.address
        else 3 to (byteArrayOf(host.toByteArray().size.toByte()) + host.toByteArray())
    }

    private fun dialSocks5(node: Node, host: String, port: Int): Socket {
        val s = connectNode(node)
        val out = s.getOutputStream(); val inp = DataInputStream(s.getInputStream())
        if (node.password.isNotEmpty()) {
            out.write(byteArrayOf(5, 2, 0, 2)); out.flush()
            val ver = inp.read(); val method = inp.read()
            if (ver != 5 || method != 2) throw IOException("SOCKS5 认证方式不支持")
            val user = node.uuid.toByteArray()
            val pass = node.password.toByteArray()
            out.write(byteArrayOf(1, user.size.toByte()) + user + byteArrayOf(pass.size.toByte()) + pass); out.flush()
            inp.read(); if (inp.read() != 0) throw IOException("SOCKS5 认证失败")
        } else {
            out.write(byteArrayOf(5, 1, 0)); out.flush()
            inp.read(); if (inp.read() != 0) throw IOException("SOCKS5 无可用认证")
        }
        val (atyp, addr) = addrBytes(host)
        out.write(byteArrayOf(5, 1, 0, atyp.toByte()) + addr +
            byteArrayOf((port shr 8).toByte(), port.toByte())); out.flush()
        val head = ByteArray(4); inp.readFully(head)
        if (head[1].toInt() != 0) throw IOException("SOCKS5 连接失败 ${head[1]}")
        val skip = when (head[3].toInt()) {
            1 -> 4; 4 -> 16
            3 -> inp.read()
            else -> 0
        }
        inp.skipBytes(skip + 2)
        return s
    }

    private fun dialHttpProxy(node: Node, host: String, port: Int): Socket {
        val s = connectNode(node)
        val out = s.getOutputStream()
        val sb = StringBuilder("CONNECT $host:$port HTTP/1.1\r\nHost: $host:$port\r\n")
        if (node.password.isNotEmpty()) {
            val auth = Base64.encodeToString("${node.uuid}:${node.password}".toByteArray(), Base64.NO_WRAP)
            sb.append("Proxy-Authorization: Basic $auth\r\n")
        }
        sb.append("\r\n"); out.write(sb.toString().toByteArray()); out.flush()
        val resp = readUntilDoubleCrlf(BufferedInputStream(s.getInputStream()))
            ?: throw IOException("HTTP 代理无响应")
        if (!String(resp).contains(" 200")) throw IOException("HTTP 代理 CONNECT 失败")
        return s
    }

    private fun dialTrojan(node: Node, host: String, port: Int): Socket {
        val s = connectTlsNode(node)
        val hash = sha224Hex(node.password)
        val (atyp, addr) = addrBytes(host)
        val out = s.getOutputStream()
        out.write(hash.toByteArray())
        out.write("\r\n".toByteArray())
        out.write(byteArrayOf(1, atyp.toByte()) + addr + byteArrayOf((port shr 8).toByte(), port.toByte()))
        out.write("\r\n".toByteArray()); out.flush()
        return s
    }

    private fun anyTlsFrame(cmd: Int, sid: Int, data: ByteArray): ByteArray =
        byteArrayOf(cmd.toByte(), (sid shr 24).toByte(), (sid shr 16).toByte(),
            (sid shr 8).toByte(), sid.toByte(), (data.size shr 8).toByte(), data.size.toByte()) + data

    private fun dialAnyTls(node: Node, host: String, port: Int): Socket {
        val s = connectTlsNode(node)
        val auth = MessageDigest.getInstance("SHA-256").digest(node.password.toByteArray())
        val (atyp, addr) = addrBytes(host)
        val dest = byteArrayOf(atyp.toByte()) + addr + byteArrayOf((port shr 8).toByte(), port.toByte())
        val settings = "v=2\nclient=koreplay".toByteArray()
        val out = s.getOutputStream()
        // 认证+设置+SYN+目标地址一次写出，避免服务端把首个 TLS 记录当认证包时读不全
        out.write(auth + byteArrayOf(0, 0) +
            anyTlsFrame(4, 0, settings) + anyTlsFrame(1, 1, ByteArray(0)) + anyTlsFrame(2, 1, dest))
        out.flush()
        return AnyTlsSocket(s)
    }

    /** AnyTLS 单流套接字：写走 PSH 帧，读拆帧（丢弃 waste/settings，FIN 为 EOF，心跳自动回应）。 */
    private class AnyTlsSocket(private val inner: Socket) : Socket() {
        private val rawIn = DataInputStream(BufferedInputStream(inner.getInputStream()))
        private val rawOut = inner.getOutputStream()
        private var buf = ByteArray(0); private var pos = 0
        @Volatile private var closedFlag = false
        private val input = object : InputStream() {
            override fun read(): Int {
                val b = ByteArray(1); val n = read(b, 0, 1); return if (n < 0) -1 else b[0].toInt() and 0xFF
            }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (pos >= buf.size && !nextFrame()) return -1
                val n = minOf(len, buf.size - pos)
                System.arraycopy(buf, pos, b, off, n); pos += n; return n
            }
            private fun nextFrame(): Boolean {
                while (true) {
                    val head = ByteArray(7)
                    try { rawIn.readFully(head) } catch (e: Exception) { return false }
                    val cmd = head[0].toInt() and 0xFF
                    val length = ((head[5].toInt() and 0xFF) shl 8) or (head[6].toInt() and 0xFF)
                    val data = ByteArray(length)
                    try { rawIn.readFully(data) } catch (e: Exception) { return false }
                    when (cmd) {
                        2 -> if (data.isNotEmpty()) { buf = data; pos = 0; return true }
                        3, 5 -> return false
                        8 -> runCatching {
                            synchronized(rawOut) {
                                rawOut.write(byteArrayOf(9, 0, 0, 0, 0, 0, 0)); rawOut.flush()
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
        private val output = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()))
            override fun write(b: ByteArray, off: Int, len: Int) {
                var p = off; var remain = len
                synchronized(rawOut) {
                    while (remain > 0) {
                        val chunk = minOf(remain, 16384)
                        rawOut.write(byteArrayOf(2, 0, 0, 0, 1, (chunk shr 8).toByte(), chunk.toByte()))
                        rawOut.write(b, p, chunk)
                        p += chunk; remain -= chunk
                    }
                    rawOut.flush()
                }
            }
        }
        override fun getInputStream(): InputStream = input
        override fun getOutputStream(): OutputStream = output
        override fun close() {
            if (closedFlag) return; closedFlag = true
            runCatching {
                synchronized(rawOut) {
                    rawOut.write(byteArrayOf(3, 0, 0, 0, 1, 0, 0)); rawOut.flush()
                }
            }
            runCatching { inner.close() }
        }
        override fun isClosed(): Boolean = closedFlag || inner.isClosed
        override fun setSoTimeout(timeout: Int) { inner.soTimeout = timeout }
        override fun getSoTimeout(): Int = inner.soTimeout
    }

    private fun sha224Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-224")
        return digest.digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun dialVless(node: Node, host: String, port: Int): Socket {
        var s = if (node.tls) connectTlsNode(node) else connectNode(node)
        if (node.network == "ws") s = wsHandshake(s, node)
        val uuid = UUID.fromString(node.uuid)
        val uuidBytes = ByteArray(16)
        var msb = uuid.mostSignificantBits; var lsb = uuid.leastSignificantBits
        for (i in 7 downTo 0) { uuidBytes[i] = (msb and 0xFF).toByte(); msb = msb shr 8 }
        for (i in 15 downTo 8) { uuidBytes[i] = (lsb and 0xFF).toByte(); lsb = lsb shr 8 }
        val (atyp, addr) = addrBytes(host)
        val atypVless = if (atyp == 3) 2 else atyp
        val header = byteArrayOf(0) + uuidBytes + byteArrayOf(0, 1,
            (port shr 8).toByte(), port.toByte(), atypVless.toByte()) + addr
        if (node.network == "ws") {
            val wrapped = WsSocket(s)
            wrapped.getOutputStream().write(header); wrapped.getOutputStream().flush()
            val inp = wrapped.getInputStream()
            inp.read(); val addon = inp.read(); if (addon > 0) inp.skip(addon.toLong())
            return wrapped
        }
        val out = s.getOutputStream(); out.write(header); out.flush()
        val inp = s.getInputStream()
        inp.read(); val addon = inp.read(); if (addon > 0) inp.skip(addon.toLong())
        return s
    }

    private fun wsHandshake(s: Socket, node: Node): Socket {
        val key = Base64.encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP)
        val host = node.wsHost.ifBlank { node.sni.ifBlank { node.server } }
        val path = node.wsPath.ifBlank { "/" }
        val req = "GET $path HTTP/1.1\r\nHost: $host\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
            "Sec-WebSocket-Key: $key\r\nSec-WebSocket-Version: 13\r\n\r\n"
        s.getOutputStream().write(req.toByteArray()); s.getOutputStream().flush()
        val resp = readUntilDoubleCrlf(BufferedInputStream(s.getInputStream()))
            ?: throw IOException("WS 握手无响应")
        if (!String(resp).contains("101")) throw IOException("WS 握手失败")
        return s
    }

    private class WsSocket(private val inner: Socket) : Socket() {
        private val rawIn = BufferedInputStream(inner.getInputStream())
        private val rawOut = inner.getOutputStream()
        private var frameBuf = ByteArray(0); private var framePos = 0
        private val input = object : InputStream() {
            override fun read(): Int {
                val b = ByteArray(1); val n = read(b, 0, 1); return if (n < 0) -1 else b[0].toInt() and 0xFF
            }
            override fun read(buf: ByteArray, off: Int, len: Int): Int {
                if (framePos >= frameBuf.size) {
                    if (!nextFrame()) return -1
                }
                val n = minOf(len, frameBuf.size - framePos)
                System.arraycopy(frameBuf, framePos, buf, off, n); framePos += n; return n
            }
            private fun nextFrame(): Boolean {
                while (true) {
                    val b0 = rawIn.read(); if (b0 < 0) return false
                    val b1 = rawIn.read(); if (b1 < 0) return false
                    var length = (b1 and 0x7F).toLong()
                    if (length == 126L) length = ((rawIn.read() shl 8) or rawIn.read()).toLong()
                    else if (length == 127L) { length = 0; repeat(8) { length = (length shl 8) or rawIn.read().toLong() } }
                    val masked = b1 and 0x80 != 0
                    val mask = if (masked) ByteArray(4).also { readFullyStatic(rawIn, it) } else null
                    val payload = ByteArray(length.toInt()); readFullyStatic(rawIn, payload)
                    if (mask != null) for (i in payload.indices) payload[i] = (payload[i].toInt() xor mask[i % 4].toInt()).toByte()
                    val opcode = b0 and 0x0F
                    if (opcode == 8) return false
                    if (opcode == 9 || opcode == 10) continue
                    frameBuf = payload; framePos = 0
                    if (payload.isNotEmpty()) return true
                }
            }
        }
        private val output = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()))
            override fun write(buf: ByteArray, off: Int, len: Int) {
                var pos = off; var remain = len
                while (remain > 0) {
                    val chunk = minOf(remain, 16384)
                    val mask = ByteArray(4).also { SecureRandom().nextBytes(it) }
                    val head = ByteArrayOutputStream()
                    head.write(0x82)
                    when {
                        chunk < 126 -> head.write(0x80 or chunk)
                        chunk <= 0xFFFF -> { head.write(0x80 or 126); head.write(chunk shr 8); head.write(chunk) }
                        else -> { head.write(0x80 or 127); repeat(4) { head.write(0) }
                            head.write(chunk shr 24); head.write(chunk shr 16); head.write(chunk shr 8); head.write(chunk) }
                    }
                    head.write(mask)
                    val masked = ByteArray(chunk) { i -> (buf[pos + i].toInt() xor mask[i % 4].toInt()).toByte() }
                    synchronized(rawOut) { rawOut.write(head.toByteArray()); rawOut.write(masked); rawOut.flush() }
                    pos += chunk; remain -= chunk
                }
            }
            override fun flush() { rawOut.flush() }
        }
        override fun getInputStream(): InputStream = input
        override fun getOutputStream(): OutputStream = output
        override fun close() { runCatching { inner.close() } }
        override fun setSoTimeout(timeout: Int) { inner.soTimeout = timeout }
    }

    private fun readFullyStatic(input: InputStream, buf: ByteArray) {
        var off = 0
        while (off < buf.size) { val n = input.read(buf, off, buf.size - off); if (n < 0) break; off += n }
    }

    private fun dialShadowsocks(node: Node, host: String, port: Int): Socket {
        val cipherName = node.cipher.lowercase()
        val keyLen = when (cipherName) {
            "aes-128-gcm" -> 16; "aes-256-gcm", "chacha20-ietf-poly1305" -> 32
            else -> throw IOException("SS 加密方式不支持：${node.cipher}")
        }
        val masterKey = evpBytesToKey(node.password.toByteArray(), keyLen)
        val salt = ByteArray(keyLen).also { SecureRandom().nextBytes(it) }
        val subKey = hkdfSha1(masterKey, salt, keyLen)
        val s = connectNode(node)
        val rawOut = s.getOutputStream()
        rawOut.write(salt)
        val (atyp, addr) = addrBytes(host)
        val target = byteArrayOf(atyp.toByte()) + addr + byteArrayOf((port shr 8).toByte(), port.toByte())
        val enc = SsCipher(cipherName, subKey)
        rawOut.write(enc.encryptChunk(target)); rawOut.flush()
        return SsSocket(s, cipherName, masterKey, enc)
    }

    private fun evpBytesToKey(password: ByteArray, keyLen: Int): ByteArray {
        val out = ByteArrayOutputStream(); var prev = ByteArray(0)
        while (out.size() < keyLen) {
            val md = MessageDigest.getInstance("MD5")
            md.update(prev); md.update(password); prev = md.digest(); out.write(prev)
        }
        return out.toByteArray().copyOf(keyLen)
    }

    private fun hkdfSha1(ikm: ByteArray, salt: ByteArray, len: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(salt, "HmacSHA1"))
        val prk = mac.doFinal(ikm)
        val out = ByteArrayOutputStream(); var prev = ByteArray(0); var counter = 1
        while (out.size() < len) {
            mac.init(SecretKeySpec(prk, "HmacSHA1"))
            mac.update(prev); mac.update("ss-subkey".toByteArray()); mac.update(counter.toByte())
            prev = mac.doFinal(); out.write(prev); counter++
        }
        return out.toByteArray().copyOf(len)
    }

    private class SsCipher(private val name: String, private val key: ByteArray) {
        private var nonce = ByteArray(12)
        private fun nextNonce(): ByteArray {
            val cur = nonce.copyOf()
            for (i in nonce.indices) { nonce[i] = (nonce[i] + 1).toByte(); if (nonce[i].toInt() != 0) break }
            return cur
        }
        private fun cipher(mode: Int, nonce: ByteArray): Cipher = when (name) {
            "chacha20-ietf-poly1305" -> Cipher.getInstance("ChaCha20-Poly1305").apply {
                init(mode, SecretKeySpec(key, "ChaCha20"), IvParameterSpec(nonce))
            }
            else -> Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            }
        }
        fun encryptChunk(data: ByteArray): ByteArray {
            val lenBytes = byteArrayOf((data.size shr 8).toByte(), data.size.toByte())
            val encLen = cipher(Cipher.ENCRYPT_MODE, nextNonce()).doFinal(lenBytes)
            val encData = cipher(Cipher.ENCRYPT_MODE, nextNonce()).doFinal(data)
            return encLen + encData
        }
        fun decryptWithNonce(data: ByteArray): ByteArray =
            cipher(Cipher.DECRYPT_MODE, nextNonce()).doFinal(data)
    }

    private class SsSocket(
        private val inner: Socket, private val cipherName: String,
        private val masterKey: ByteArray, private val enc: SsCipher,
    ) : Socket() {
        private val rawIn = DataInputStream(BufferedInputStream(inner.getInputStream()))
        private val rawOut = inner.getOutputStream()
        private var dec: SsCipher? = null
        private var plain = ByteArray(0); private var plainPos = 0
        private val input = object : InputStream() {
            override fun read(): Int {
                val b = ByteArray(1); val n = read(b, 0, 1); return if (n < 0) -1 else b[0].toInt() and 0xFF
            }
            override fun read(buf: ByteArray, off: Int, len: Int): Int {
                if (plainPos >= plain.size) { if (!nextChunk()) return -1 }
                val n = minOf(len, plain.size - plainPos)
                System.arraycopy(plain, plainPos, buf, off, n); plainPos += n; return n
            }
            private fun nextChunk(): Boolean {
                if (dec == null) {
                    val salt = ByteArray(masterKey.size)
                    try { rawIn.readFully(salt) } catch (_: Exception) { return false }
                    dec = SsCipher(cipherName, hkdfStatic(masterKey, salt))
                }
                val d = dec!!
                val encLen = ByteArray(2 + 16)
                try { rawIn.readFully(encLen) } catch (_: Exception) { return false }
                val lenBytes = d.decryptWithNonce(encLen)
                val length = ((lenBytes[0].toInt() and 0xFF) shl 8) or (lenBytes[1].toInt() and 0xFF)
                val encData = ByteArray(length + 16)
                rawIn.readFully(encData)
                plain = d.decryptWithNonce(encData); plainPos = 0
                return plain.isNotEmpty()
            }
        }
        private val output = object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()))
            override fun write(buf: ByteArray, off: Int, len: Int) {
                var pos = off; var remain = len
                synchronized(rawOut) {
                    while (remain > 0) {
                        val chunk = minOf(remain, 16383)
                        rawOut.write(enc.encryptChunk(buf.copyOfRange(pos, pos + chunk)))
                        pos += chunk; remain -= chunk
                    }
                    rawOut.flush()
                }
            }
            override fun flush() { rawOut.flush() }
        }
        override fun getInputStream(): InputStream = input
        override fun getOutputStream(): OutputStream = output
        override fun close() { runCatching { inner.close() } }
        override fun setSoTimeout(timeout: Int) { inner.soTimeout = timeout }
        companion object {
            fun hkdfStatic(ikm: ByteArray, salt: ByteArray): ByteArray {
                val mac = Mac.getInstance("HmacSHA1")
                mac.init(SecretKeySpec(salt, "HmacSHA1"))
                val prk = mac.doFinal(ikm)
                val out = ByteArrayOutputStream(); var prev = ByteArray(0); var counter = 1
                while (out.size() < ikm.size) {
                    mac.init(SecretKeySpec(prk, "HmacSHA1"))
                    mac.update(prev); mac.update("ss-subkey".toByteArray()); mac.update(counter.toByte())
                    prev = mac.doFinal(); out.write(prev); counter++
                }
                return out.toByteArray().copyOf(ikm.size)
            }
        }
    }
}
