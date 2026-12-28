package com.github.tvbox.osc.mobile.ui.music

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.view.ViewGroup
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.Deflater
import java.util.zip.Inflater
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 通用 LX 音源运行时：隐藏 WebView 里注入 lx 全局（EVENT_NAMES/request/on/send/
 * utils.crypto/buffer/zlib），再执行用户导入的音源脚本。原生桥提供 http/md5/
 * aes/rsa/zlib。脚本本身不内置、不预置，用户自己导入。
 */
internal class LxRuntime(context: Context, private val script: String) {
    private val appContext = context.applicationContext
    // 优先用 Activity 上下文并把隐藏 WebView 挂到窗口上：未挂载的 WebView
    // 页面处于 hidden 状态，JS 定时器/异步初始化可能被节流，音源迟迟不 inited
    private val activity: Activity? = context as? Activity
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newCachedThreadPool()
    private val seq = AtomicLong(0)
    private val pending = ConcurrentHashMap<String, (Result<String>) -> Unit>()

    @Volatile var inited: Boolean = false; private set
    @Volatile var platforms: List<String> = emptyList(); private set
    @Volatile var platformQualitys: Map<String, List<String>> = emptyMap(); private set
    @Volatile var initError: String? = null; private set
    @Volatile var lastJsError: String? = null; private set
    private var initWaiters = mutableListOf<(Result<List<String>>) -> Unit>()

    private var webView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    fun start() {
        main.post {
            if (webView != null) return@post
            val wv = WebView(activity ?: appContext)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.addJavascriptInterface(Bridge(), "__lxBridge")
            wv.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    val header = parseScriptHeader(script)
                    val info = JSONObject()
                        .put("name", header["name"] ?: "")
                        .put("description", header["description"] ?: "")
                        .put("version", header["version"] ?: "")
                        .put("author", header["author"] ?: "")
                        .put("homepage", header["homepage"] ?: "")
                        .put("rawScript", script)
                    val boot = BOOT_JS.replace("__SCRIPT_INFO__", JSONObject.quote(info.toString()))
                    view.evaluateJavascript(boot) {
                        // 包 try/catch 把脚本同步异常透传出来，别只报超时
                        val wrapped = "try{\n" + script +
                            "\n}catch(e){__lxBridge.onJsError(String(e&&e.stack||e))}"
                        view.evaluateJavascript(wrapped) { }
                        // 给脚本 20 秒完成 inited（有些音源初始化要先发请求拿配置）
                        main.postDelayed({
                            if (!inited) failInit(
                                "音源未完成初始化（20 秒内没 send inited）" +
                                    (lastJsError?.let { "，脚本报错：$it" } ?: "")
                            )
                        }, 20000)
                    }
                }
            }
            // 挂到窗口（1x1 透明），让页面处于 visible，JS 定时器正常跑
            activity?.let { act ->
                runCatching {
                    val decor = act.window.decorView as ViewGroup
                    decor.addView(wv, ViewGroup.LayoutParams(1, 1))
                    wv.alpha = 0f
                }
            }
            wv.loadDataWithBaseURL("https://localhost/", "<html><body></body></html>", "text/html", "utf-8", null)
            webView = wv
        }
    }

    fun close() {
        main.post {
            webView?.let { wv ->
                runCatching { (wv.parent as? ViewGroup)?.removeView(wv) }
                wv.destroy()
            }
            webView = null
        }
        io.shutdownNow()
        pending.values.forEach { it(Result.failure(IllegalStateException("音源已关闭"))) }
        pending.clear()
    }

    private fun failInit(message: String) {
        if (inited) return
        initError = message
        val waiters = synchronized(this) { initWaiters.also { initWaiters = mutableListOf() } }
        waiters.forEach { it(Result.failure(IllegalStateException(message))) }
    }

    suspend fun awaitInited(timeoutMs: Long = 25000): List<String> {
        if (inited) return platforms
        initError?.let { throw IllegalStateException(it) }
        return suspendCancellableCoroutine { cont ->
            val waiter: (Result<List<String>>) -> Unit = { r ->
                if (cont.isActive) r.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
            }
            synchronized(this) { initWaiters.add(waiter) }
            main.postDelayed({
                synchronized(this) { initWaiters.remove(waiter) }
                if (cont.isActive && !inited) {
                    cont.resumeWithException(IllegalStateException(initError ?: "音源初始化超时"))
                }
            }, timeoutMs)
        }
    }

    /** 解析播放链接，返回 URL（或带 headers 的 JSON 时取 url 字段）。 */
    suspend fun musicUrl(song: Song, quality: String, timeoutMs: Long = 30000): String {
        awaitInited()
        val id = "call_${seq.incrementAndGet()}"
        val infoJson = song.toMusicInfo().toString()
        return suspendCancellableCoroutine { cont ->
            pending[id] = { r ->
                if (cont.isActive) r.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
            }
            main.postDelayed({
                pending.remove(id)?.invoke(Result.failure(IllegalStateException("音源解析超时（${timeoutMs / 1000} 秒）")))
            }, timeoutMs)
            main.post {
                val js = "window.__lxCall(${JSONObject.quote(id)},${JSONObject.quote(song.source)}," +
                    "${JSONObject.quote(quality)},${JSONObject.quote(infoJson)})"
                val wv = webView
                if (wv == null) {
                    pending.remove(id)?.invoke(Result.failure(IllegalStateException("音源未启动")))
                } else {
                    wv.evaluateJavascript(js) { }
                }
            }
        }
    }

    /** 按同平台逻辑取歌词：用歌曲所在平台 ID 调音源 lyric 接口，不跨平台猜配。 */
    suspend fun lyric(song: Song, timeoutMs: Long = 15000): String {
        awaitInited()
        val id = "call_${seq.incrementAndGet()}"
        val infoJson = song.toMusicInfo().toString()
        return suspendCancellableCoroutine { cont ->
            pending[id] = { r ->
                if (cont.isActive) r.fold({ cont.resume(it) }, { cont.resumeWithException(it) })
            }
            main.postDelayed({
                pending.remove(id)?.invoke(Result.failure(IllegalStateException("音源歌词超时")))
            }, timeoutMs)
            main.post {
                val js = "window.__lxCallLyric(${JSONObject.quote(id)},${JSONObject.quote(song.source)}," +
                    "${JSONObject.quote(infoJson)})"
                val wv = webView
                if (wv == null) {
                    pending.remove(id)?.invoke(Result.failure(IllegalStateException("音源未启动")))
                } else {
                    wv.evaluateJavascript(js) { }
                }
            }
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun onInited(json: String) {
            try {
                val root = JSONObject(json)
                val sources = root.optJSONObject("sources")
                val list = mutableListOf<String>()
                val qualitys = mutableMapOf<String, List<String>>()
                sources?.keys()?.forEach { key ->
                    list.add(key)
                    val arr = sources.optJSONObject(key)?.optJSONArray("qualitys")
                    if (arr != null) qualitys[key] = (0 until arr.length()).map { arr.optString(it) }
                }
                platforms = list
                platformQualitys = qualitys
            } catch (e: Exception) {
                platforms = emptyList()
                platformQualitys = emptyMap()
            }
            inited = true
            val waiters = synchronized(this@LxRuntime) {
                initWaiters.also { initWaiters = mutableListOf() }
            }
            waiters.forEach { it(Result.success(platforms)) }
        }

        @JavascriptInterface
        fun onResult(id: String, url: String, error: String) {
            val cb = pending.remove(id) ?: return
            if (url.isNotBlank()) cb(Result.success(url))
            else cb(Result.failure(IllegalStateException(error.ifBlank { "音源没返回链接" })))
        }

        @JavascriptInterface
        fun onJsError(message: String) {
            if (message.isNotBlank()) lastJsError = message.take(300)
        }

        @JavascriptInterface
        fun log(message: String) {
            // 音源日志不外显，避免刷屏；需要排查时看状态提示即可
        }

        @JavascriptInterface
        fun http(id: String, url: String, method: String, headersJson: String, body: String, timeoutMs: Int) {
            io.execute {
                try {
                    val headers = mutableMapOf<String, String>()
                    val ho = JSONObject(headersJson.ifBlank { "{}" })
                    ho.keys().forEach { k -> headers[k] = ho.optString(k) }
                    val payload = if (body.isEmpty()) null else body.toByteArray(Charsets.UTF_8)
                    val result = Http.request(url, method, headers, payload, timeoutMs.coerceIn(1000, 60000))
                    val resp = JSONObject()
                        .put("statusCode", result.status)
                        .put("headers", JSONObject(result.headers))
                        .put("body", result.text)
                    callJs("window.__lxHttpCb(${JSONObject.quote(id)},null,${JSONObject.quote(resp.toString())})")
                } catch (e: Exception) {
                    callJs(
                        "window.__lxHttpCb(${JSONObject.quote(id)}," +
                            "${JSONObject.quote(e.message ?: "请求失败")},null)"
                    )
                }
            }
        }

        private fun callJs(js: String) {
            main.post { webView?.evaluateJavascript(js) { } }
        }

        @JavascriptInterface
        fun md5(str: String): String =
            MessageDigest.getInstance("MD5").digest(str.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }

        @JavascriptInterface
        fun aesEncrypt(dataB64: String, mode: String, keyB64: String, ivB64: String): String {
            val data = Base64.decode(dataB64, Base64.DEFAULT)
            val key = Base64.decode(keyB64, Base64.DEFAULT)
            val iv = if (ivB64.isEmpty()) ByteArray(0) else Base64.decode(ivB64, Base64.DEFAULT)
            val m = mode.lowercase()
            val transformation = when {
                m.contains("ecb") -> "AES/ECB/PKCS5Padding"
                m.contains("cfb") -> "AES/CFB/NoPadding"
                m.contains("ofb") -> "AES/OFB/NoPadding"
                else -> "AES/CBC/PKCS5Padding"
            }
            val cipher = Cipher.getInstance(transformation)
            val keySpec = SecretKeySpec(key, "AES")
            if (transformation.contains("ECB")) cipher.init(Cipher.ENCRYPT_MODE, keySpec)
            else cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(iv.copyOf(16)))
            return Base64.encodeToString(cipher.doFinal(data), Base64.NO_WRAP)
        }

        @JavascriptInterface
        fun aesDecrypt(dataB64: String, mode: String, keyB64: String, ivB64: String): String {
            val data = Base64.decode(dataB64, Base64.DEFAULT)
            val key = Base64.decode(keyB64, Base64.DEFAULT)
            val iv = if (ivB64.isEmpty()) ByteArray(0) else Base64.decode(ivB64, Base64.DEFAULT)
            val m = mode.lowercase()
            val transformation = when {
                m.contains("ecb") -> "AES/ECB/PKCS5Padding"
                m.contains("cfb") -> "AES/CFB/NoPadding"
                m.contains("ofb") -> "AES/OFB/NoPadding"
                else -> "AES/CBC/PKCS5Padding"
            }
            val cipher = Cipher.getInstance(transformation)
            val keySpec = SecretKeySpec(key, "AES")
            if (transformation.contains("ECB")) cipher.init(Cipher.DECRYPT_MODE, keySpec)
            else cipher.init(Cipher.DECRYPT_MODE, keySpec, IvParameterSpec(iv.copyOf(16)))
            return Base64.encodeToString(cipher.doFinal(data), Base64.NO_WRAP)
        }

        @JavascriptInterface
        fun rsaEncrypt(dataB64: String, pem: String): String {
            val data = Base64.decode(dataB64, Base64.DEFAULT)
            val clean = pem.replace(Regex("-----BEGIN [^-]+-----"), "")
                .replace(Regex("-----END [^-]+-----"), "")
                .replace(Regex("\\s"), "")
            val keyBytes = Base64.decode(clean, Base64.DEFAULT)
            val publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(keyBytes))
            val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
            cipher.init(Cipher.ENCRYPT_MODE, publicKey)
            // 按密钥长度分块
            val keySize = (publicKey as? java.security.interfaces.RSAPublicKey)
                ?.modulus?.bitLength()?.div(8) ?: 128
            val block = keySize - 11
            val out = ByteArrayOutputStream()
            var offset = 0
            if (data.isEmpty()) {
                out.write(cipher.doFinal(data))
            }
            while (offset < data.size) {
                val len = minOf(block, data.size - offset)
                out.write(cipher.doFinal(data, offset, len))
                offset += len
            }
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        @JavascriptInterface
        fun zlib(dataB64: String, inflate: Boolean): String {
            val data = Base64.decode(dataB64, Base64.DEFAULT)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            if (inflate) {
                var inflater = Inflater()
                inflater.setInput(data)
                try {
                    while (!inflater.finished()) {
                        val n = inflater.inflate(buf)
                        if (n == 0) break
                        out.write(buf, 0, n)
                    }
                } catch (e: Exception) {
                    // 试 raw deflate
                    out.reset()
                    inflater = Inflater(true)
                    inflater.setInput(data)
                    while (!inflater.finished()) {
                        val n = inflater.inflate(buf)
                        if (n == 0) break
                        out.write(buf, 0, n)
                    }
                } finally {
                    inflater.end()
                }
            } else {
                val deflater = Deflater()
                deflater.setInput(data)
                deflater.finish()
                while (!deflater.finished()) {
                    val n = deflater.deflate(buf)
                    out.write(buf, 0, n)
                }
                deflater.end()
            }
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }
    }

    companion object {
        // lx 全局注入脚本（自己写的通用实现，不含任何音源逻辑）
        private val BOOT_JS = """
(function(){
  window.addEventListener('error', function(e){
    try { __lxBridge.onJsError(String((e.error && e.error.stack) || e.message || e)); } catch(_){}
  });
  window.addEventListener('unhandledrejection', function(e){
    try { __lxBridge.onJsError(String((e.reason && e.reason.stack) || e.reason)); } catch(_){}
  });
  var handlers = {};
  var httpCbs = {};
  var httpSeq = 0;
  function b64ToBytes(b64){
    var bin = atob(b64); var out = new Uint8Array(bin.length);
    for (var i=0;i<bin.length;i++) out[i]=bin.charCodeAt(i);
    return out;
  }
  function bytesToB64(bytes){
    var u8 = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
    var bin=''; for (var i=0;i<u8.length;i+=8192){
      bin += String.fromCharCode.apply(null, u8.subarray(i, i+8192));
    }
    return btoa(bin);
  }
  function strToBytes(str, enc){
    if (enc==='hex'){ var out=new Uint8Array(str.length/2);
      for(var i=0;i<out.length;i++) out[i]=parseInt(str.substr(i*2,2),16); return out; }
    if (enc==='base64') return b64ToBytes(str);
    return new TextEncoder().encode(String(str));
  }
  function bytesToStr(bytes, enc){
    var u8 = bytes instanceof Uint8Array ? bytes : new Uint8Array(bytes);
    if (enc==='hex'){ var s=''; for(var i=0;i<u8.length;i++) s+=('0'+u8[i].toString(16)).slice(-2); return s; }
    if (enc==='base64') return bytesToB64(u8);
    return new TextDecoder().decode(u8);
  }
  function toBytes(data, enc){
    if (data instanceof Uint8Array) return data;
    if (data instanceof ArrayBuffer) return new Uint8Array(data);
    if (Array.isArray(data)) return new Uint8Array(data);
    return strToBytes(String(data), enc);
  }
  function mkBuf(u8){
    // LX 脚本常对 buffer 调 toString('hex'/'base64')，Uint8Array 原生不支持带编码
    try { u8.toString = function(enc){ return bytesToStr(this, enc); }; } catch(e) {}
    return u8;
  }
  var bufferUtils = {
    from: function(data, enc){ return mkBuf(toBytes(data, enc)); },
    bufToString: function(buf, enc){ return bytesToStr(toBytes(buf), enc); }
  };
  globalThis.Buffer = {
    from: bufferUtils.from,
    concat: function(list){ var len=0,i; for(i=0;i<list.length;i++) len+=list[i].length;
      var out=new Uint8Array(len),off=0; for(i=0;i<list.length;i++){out.set(list[i],off);off+=list[i].length;} return mkBuf(out); },
    isBuffer: function(x){ return x instanceof Uint8Array; },
    byteLength: function(s){ return new TextEncoder().encode(String(s)).length; }
  };
  var lx = {
    EVENT_NAMES: { request:'request', inited:'inited', updateAlert:'updateAlert' },
    env: 'mobile',
    version: '2.0.0',
    currentScriptInfo: JSON.parse(__SCRIPT_INFO__),
    on: function(event, handler){ handlers[event]=handler; },
    send: function(event, data){
      if (event==='inited') __lxBridge.onInited(JSON.stringify(data||{}));
    },
    request: function(url, options, callback){
      if (typeof options==='function'){ callback=options; options={}; }
      options = options || {};
      var id = 'http_' + (++httpSeq);
      httpCbs[id] = callback;
      var method = (options.method||'get').toUpperCase();
      var headers = options.headers || {};
      var body = '';
      if (options.form){
        var parts=[];
        for (var k in options.form) parts.push(encodeURIComponent(k)+'='+encodeURIComponent(options.form[k]));
        body = parts.join('&');
        if (!headers['Content-Type'] && !headers['content-type'])
          headers['Content-Type']='application/x-www-form-urlencoded';
      } else if (options.body != null){
        if (typeof options.body==='string') body=options.body;
        else { body=JSON.stringify(options.body);
          if (!headers['Content-Type'] && !headers['content-type'])
            headers['Content-Type']='application/json'; }
      }
      __lxBridge.http(id, String(url), method, JSON.stringify(headers), body,
        options.timeout || 15000);
    },
    utils: {
      crypto: {
        md5: function(str){ return __lxBridge.md5(String(str)); },
        aesEncrypt: function(data, mode, key, iv){
          var out = __lxBridge.aesEncrypt(bytesToB64(toBytes(data)), String(mode||'aes-128-cbc'),
            bytesToB64(toBytes(key)), iv ? bytesToB64(toBytes(iv)) : '');
          return mkBuf(b64ToBytes(out));
        },
        aesDecrypt: function(data, mode, key, iv){
          var out = __lxBridge.aesDecrypt(bytesToB64(toBytes(data)), String(mode||'aes-128-cbc'),
            bytesToB64(toBytes(key)), iv ? bytesToB64(toBytes(iv)) : '');
          return mkBuf(b64ToBytes(out));
        },
        rsaEncrypt: function(data, key){
          var out = __lxBridge.rsaEncrypt(bytesToB64(toBytes(data)), String(key));
          return mkBuf(b64ToBytes(out));
        },
        randomBytes: function(size){
          var out=new Uint8Array(size);
          if (crypto && crypto.getRandomValues) crypto.getRandomValues(out);
          else for(var i=0;i<size;i++) out[i]=Math.floor(Math.random()*256);
          return mkBuf(out);
        }
      },
      buffer: bufferUtils,
      zlib: {
        inflate: function(data){ return Promise.resolve(mkBuf(b64ToBytes(
          __lxBridge.zlib(bytesToB64(toBytes(data)), true)))); },
        deflate: function(data){ return Promise.resolve(mkBuf(b64ToBytes(
          __lxBridge.zlib(bytesToB64(toBytes(data)), false)))); }
      }
    }
  };
  globalThis.lx = lx;
  window.__lxHttpCb = function(id, err, respJson){
    var cb = httpCbs[id]; delete httpCbs[id];
    if (!cb) return;
    if (err){ cb(new Error(err)); return; }
    var resp = JSON.parse(respJson);
    var body = resp.body;
    try { body = JSON.parse(resp.body); } catch(e) {}
    cb(null, { statusCode: resp.statusCode, headers: resp.headers, body: body }, body);
  };
  window.__lxCall = function(id, source, quality, musicInfoJson){
    var fn = handlers['request'];
    if (!fn){ __lxBridge.onResult(id, '', '音源没有注册 request 处理器'); return; }
    try {
      var result = fn({ source: source, action: 'musicUrl',
        info: { type: quality, musicInfo: JSON.parse(musicInfoJson) } });
      Promise.resolve(result).then(function(url){
        if (url && typeof url==='object') url = url.url || '';
        __lxBridge.onResult(id, url ? String(url) : '', url ? '' : '音源返回空链接');
      }).catch(function(e){
        __lxBridge.onResult(id, '', e && e.message ? String(e.message) : String(e));
      });
    } catch(e) {
      __lxBridge.onResult(id, '', e && e.message ? String(e.message) : String(e));
    }
  };
  window.__lxCallLyric = function(id, source, musicInfoJson){
    var fn = handlers['request'];
    if (!fn){ __lxBridge.onResult(id, '', '音源没有注册 request 处理器'); return; }
    try {
      var result = fn({ source: source, action: 'lyric',
        info: { musicInfo: JSON.parse(musicInfoJson) } });
      Promise.resolve(result).then(function(r){
        var text = '';
        if (typeof r === 'string') text = r;
        else if (r && typeof r === 'object') text = r.lyric || r.lrc || '';
        __lxBridge.onResult(id, text ? String(text) : '', text ? '' : '音源没返回歌词');
      }).catch(function(e){
        __lxBridge.onResult(id, '', e && e.message ? String(e.message) : String(e));
      });
    } catch(e) {
      __lxBridge.onResult(id, '', e && e.message ? String(e.message) : String(e));
    }
  };
})();
""".trimIndent()
    }
}
