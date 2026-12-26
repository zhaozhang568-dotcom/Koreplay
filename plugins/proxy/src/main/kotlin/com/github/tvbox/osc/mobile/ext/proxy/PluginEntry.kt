package com.github.tvbox.osc.mobile.ext.proxy

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.github.tvbox.osc.mobile.extension.ExtensionPage
import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension
import com.github.tvbox.osc.mobile.extension.SettingsEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

/**
 * 代理插件（影视车自有，自己选择装不装）。
 * 配置 HTTP / SOCKS5 代理、测连通、启用切换：启用时写本进程系统属性
 * （http/https/socks proxyHost/proxyPort），走默认 ProxySelector 的请求生效；
 * 站源脚本（Python/Node）与播放器内核各自的网络栈不保证走此代理，页面里明说。
 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
        registry.settingsEntry(SettingsEntry(id = "proxy.settings", group = "服务与存储", title = "代理",
            icon = Icons.Rounded.Public, iconColor = Color(0xff5b7fb8), order = 36,
            value = { ProxyStore.summary() }, onClick = { it.openPage("proxy.page") }))
        registry.page(ExtensionPage("proxy.page") { back -> ProxyScreen(back) })
    }
}

private object ProxyStore {
    @Volatile var enabled: Boolean = false
    @Volatile var type: String = "http" // http | socks5
    @Volatile var host: String = ""
    @Volatile var port: String = ""
    @Volatile var user: String = ""
    @Volatile var pass: String = ""
    private var loaded = false

    fun load(context: Context) {
        if (loaded) return; loaded = true
        val p = context.getSharedPreferences("proxy_plugin", Context.MODE_PRIVATE)
        enabled = p.getBoolean("enabled", false); type = p.getString("type", "http") ?: "http"
        host = p.getString("host", "") ?: ""; port = p.getString("port", "") ?: ""
        user = p.getString("user", "") ?: ""; pass = p.getString("pass", "") ?: ""
        if (enabled) apply()
    }
    fun save(context: Context) {
        context.getSharedPreferences("proxy_plugin", Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", enabled).putString("type", type).putString("host", host)
            .putString("port", port).putString("user", user).putString("pass", pass).apply()
        if (enabled) apply() else clear()
    }
    fun summary(): String = if (enabled && host.isNotBlank()) "${type.uppercase()} $host:$port" else "未启用"
    private fun apply() {
        clear()
        if (host.isBlank() || port.toIntOrNull() == null) return
        if (type == "socks5") {
            System.setProperty("socksProxyHost", host); System.setProperty("socksProxyPort", port)
            if (user.isNotBlank()) System.setProperty("java.net.socks.username", user)
            if (pass.isNotBlank()) System.setProperty("java.net.socks.password", pass)
        } else {
            for (scheme in listOf("http", "https")) {
                System.setProperty("$scheme.proxyHost", host); System.setProperty("$scheme.proxyPort", port)
            }
        }
    }
    private fun clear() {
        for (k in listOf("http.proxyHost", "http.proxyPort", "https.proxyHost", "https.proxyPort",
            "socksProxyHost", "socksProxyPort", "java.net.socks.username", "java.net.socks.password"))
            System.clearProperty(k)
    }
}

@Composable
private fun ProxyScreen(back: () -> Unit) {
    val context = LocalContext.current
    remember { ProxyStore.load(context.applicationContext) }
    var enabled by remember { mutableStateOf(ProxyStore.enabled) }
    var type by remember { mutableStateOf(ProxyStore.type) }
    var host by remember { mutableStateOf(ProxyStore.host) }
    var port by remember { mutableStateOf(ProxyStore.port) }
    var user by remember { mutableStateOf(ProxyStore.user) }
    var pass by remember { mutableStateOf(ProxyStore.pass) }
    var status by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun persist() {
        ProxyStore.enabled = enabled; ProxyStore.type = type; ProxyStore.host = host.trim()
        ProxyStore.port = port.trim(); ProxyStore.user = user.trim(); ProxyStore.pass = pass
        ProxyStore.save(context.applicationContext)
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()
        .verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("代理", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = back) { Text("返回") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("启用代理", style = MaterialTheme.typography.titleMedium)
                Text("走默认网络代理选择的请求生效；站源脚本与播放器内核不保证走此代理",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = enabled, onCheckedChange = { enabled = it; persist() })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(selected = type == "http", onClick = { type = "http" }, label = { Text("HTTP") })
            FilterChip(selected = type == "socks5", onClick = { type = "socks5" }, label = { Text("SOCKS5") })
        }
        OutlinedTextField(host, { host = it }, label = { Text("服务器地址") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(port, { port = it.filter(Char::isDigit) }, label = { Text("端口") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(user, { user = it }, label = { Text("用户名（可空）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pass, { pass = it }, label = { Text("密码（可空）") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { persist(); status = "已保存" + if (enabled) "并启用" else "" }) { Text("保存") }
            OutlinedButton(enabled = !testing && host.isNotBlank() && port.toIntOrNull() != null, onClick = {
                testing = true; status = "测试中…"
                scope.launch {
                    status = withContext(Dispatchers.IO) { testProxy(type, host.trim(), port.toInt(), user.trim(), pass) }
                    testing = false
                }
            }) { Text(if (testing) "测试中" else "测连通") }
        }
        if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun testProxy(type: String, host: String, port: Int, user: String, pass: String): String {
    val start = System.currentTimeMillis()
    return try {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 8000); s.soTimeout = 8000
            if (type == "socks5") {
                val out = s.getOutputStream(); val inp = s.getInputStream()
                out.write(byteArrayOf(5, 2, 0, 2)); out.flush()
                val r = ByteArray(2); if (inp.read(r) < 2 || r[0] != 5.toByte()) return "SOCKS5 握手失败"
                if (r[1] == 2.toByte()) {
                    if (user.isBlank()) return "代理要求用户名密码"
                    val u = user.toByteArray(); val p = pass.toByteArray()
                    out.write(byteArrayOf(1, u.size.toByte())); out.write(u); out.write(byteArrayOf(p.size.toByte())); out.write(p); out.flush()
                    val a = ByteArray(2); if (inp.read(a) < 2 || a[1] != 0.toByte()) return "SOCKS5 认证失败"
                }
            } else {
                val out = s.getOutputStream(); val inp = s.getInputStream()
                val auth = if (user.isNotBlank()) "Proxy-Authorization: Basic " +
                    android.util.Base64.encodeToString("$user:$pass".toByteArray(), android.util.Base64.NO_WRAP) + "\r\n" else ""
                out.write("CONNECT example.com:80 HTTP/1.1\r\nHost: example.com:80\r\n$auth\r\n".toByteArray()); out.flush()
                val line = inp.bufferedReader().readLine() ?: return "HTTP 代理无响应"
                if (!line.contains(" 200")) return "HTTP 代理返回：$line"
            }
        }
        "连通正常，耗时 ${System.currentTimeMillis() - start}ms"
    } catch (e: Exception) { "连不上：${e.message ?: e.javaClass.simpleName}" }
}
