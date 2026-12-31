package com.github.tvbox.osc.mobile.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.github.tvbox.osc.mobile.bootstrap.StartupFailure
import com.github.tvbox.osc.mobile.BuildConfig
import org.json.JSONObject
import java.security.MessageDigest
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Future
import java.util.zip.ZipFile

/** Authenticates the running issuer and the exact capability files sealed by the release build. */
object ReleaseIntegrity {
    private lateinit var context: Context
    @Volatile internal var manifest: JSONObject? = null
        private set
    @Volatile internal var startupFailure: StartupFailure? = null
        private set
    val failure: String? get() = startupFailure?.message

    class Catalog internal constructor(
        val payload: ByteArray,
        val signature: ByteArray,
        val descriptor: JSONObject,
        private val application: Context,
        private val checks: List<Future<*>>,
    ) {
        fun finishVerification(): Boolean {
            try {
                for (check in checks) check.get()
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw error
            } catch (error: ExecutionException) {
                val cause = error.cause ?: error
                if (cause is Error) throw cause
                recordFailure("校验本体完整性", "软件完整性校验失败，请安装官方原版。", cause)
                return false
            }
            context = application
            manifest = descriptor
            return true
        }
    }

    /** Called with the Application itself during attachBaseContext, before applicationContext is available. */
    @JvmStatic
    fun prepare(application: Context, apk: ZipFile, workers: ExecutorService): Catalog? = try {
        readCatalog(application, apk, workers)
    } catch (error: Exception) {
        recordFailure("校验本体完整性", "软件完整性校验失败，请安装官方原版。", error)
        null
    }

    private fun readCatalog(application: Context, apk: ZipFile, workers: ExecutorService): Catalog {
        require(application.packageName == BuildConfig.APPLICATION_ID) { "应用身份不匹配" }
        require(application.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) { "发行包状态不匹配" }
        require(NativeIdentity.verify(application)) { "发行签名校验失败" }
        val certificate = currentCertificate(application)
        require(hex(MessageDigest.getInstance("SHA-256").digest(certificate.encoded)) == BuildConfig.RELEASE_CERTIFICATE_SHA256) { "发行证书不匹配" }
        val entry = apk.getEntry(MANIFEST) ?: error("缺少能力包清单")
        require(entry.size in 1..4L * 1024 * 1024) { "能力包清单过大" }
        val payload = apk.getInputStream(entry).use { it.readBytes() }
        require(payload.size <= 4 * 1024 * 1024) { "能力包清单过大" }
        val signature = apk.getInputStream(apk.getEntry(SIGNATURE) ?: error("缺少能力包签名")).use { it.readBytes() }
        val verifier = Signature.getInstance(if (certificate.publicKey.algorithm == "EC") "SHA256withECDSA" else "SHA256withRSA")
        verifier.initVerify(certificate)
        verifier.update(payload)
        require(verifier.verify(signature)) { "能力包签名无效" }
        val parsed = JSONObject(String(payload, Charsets.UTF_8))
        require(parsed.getInt("schema") == 1 && parsed.getString("applicationId") == BuildConfig.APPLICATION_ID &&
            parsed.getLong("versionCode") == BuildConfig.VERSION_CODE.toLong() &&
            parsed.getString("signerSha256") == BuildConfig.RELEASE_CERTIFICATE_SHA256) { "能力包版本不匹配" }
        require(android.util.Base64.decode(parsed.getString("signingCertificate"), android.util.Base64.DEFAULT)
            .contentEquals(certificate.encoded)) { "清单签发者不匹配" }

        // Split the large compressed DEX files across two workers, leaving two for plugins.
        // Each owns a ZipFile and digest. Neither may enter the synchronized bootstrap while it waits.
        val groups = hostEntries(apk, parsed)
        val checks = groups.map { group ->
            workers.submit {
                val start = android.os.SystemClock.elapsedRealtime()
                ZipFile(application.applicationInfo.sourceDir).use { verifyEntries(it, group) }
                android.util.Log.i("ReleaseIntegrity", "Verified host batch in ${android.os.SystemClock.elapsedRealtime() - start} ms")
            }
        }
        return Catalog(payload, signature, parsed, application, checks)
    }

    internal fun hostEntries(zip: ZipFile, descriptor: JSONObject): List<List<JSONObject>> {
        val listed = HashSet<String>()
        val files = descriptor.getJSONArray("files")
        for (index in 0 until files.length()) require(listed.add(files.getJSONObject(index).getString("path"))) { "能力包清单重复" }
        val actual = HashSet<String>()
        zip.entries().asSequence().filterNot { it.isDirectory || isSignature(it.name) || it.name == MANIFEST || it.name == SIGNATURE }.forEach {
            require(actual.add(it.name)) { "安装包条目重复" }
        }
        require(actual == listed) { "安装包文件已改变" }

        val groups = listOf(mutableListOf<JSONObject>(), mutableListOf<JSONObject>())
        val sizes = LongArray(groups.size)
        for (index in 0 until files.length()) {
            val file = files.getJSONObject(index)
            if (file.getString("capability") != "host") continue
            val group = if (sizes[0] <= sizes[1]) 0 else 1
            groups[group].add(file)
            sizes[group] += file.getLong("size")
        }
        return groups
    }

    internal fun verifyEntries(zip: ZipFile, entries: List<JSONObject>) {
        val buffer = ByteArray(65536)
        val digest = MessageDigest.getInstance("SHA-256")
        for (file in entries) {
            val entry = zip.getEntry(file.getString("path")) ?: error("本体文件缺失")
            check(entry.size == file.getLong("size")) { "本体文件大小不匹配" }
            zip.getInputStream(entry).use { stream ->
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            // digest() also resets the state for the next entry.
            check(hex(digest.digest()) == file.getString("sha256")) { "本体文件完整性校验失败" }
        }
    }

    @JvmStatic
    fun requireCapability(capability: String) {
        if (BuildConfig.DEBUG) return
        check(failure == null && manifest != null) { failure ?: "发行身份无效" }
        check(NativeIdentity.verify(context)) { "发行签名校验失败" }
        require(com.github.tvbox.osc.mobile.bootstrap.CapabilityBootstrap.hasCapability(capability)) {
            "尚未安装 $capability 插件"
        }
    }

    fun uiEntry(): String {
        requireCapability("ui")
        return if (BuildConfig.DEBUG) "com.github.tvbox.osc.mobile.plugins.BuiltinMobileUiPlugin"
        else NativeIdentity.uiEntry(context) ?: manifest!!.getString("uiEntry")
    }

    fun releaseVersion(): String = if (BuildConfig.DEBUG) BuildConfig.VERSION_NAME
        else manifest?.optString("releaseVersion")?.takeIf { it.isNotBlank() } ?: "unknown"

    fun rejectUi(error: Throwable) = recordFailure("加载界面插件", "界面组件加载失败", error)

    internal fun recordFailure(stage: String, message: String, error: Throwable) {
        android.util.Log.e("ReleaseIntegrity", stage, error)
        startupFailure = StartupFailure(stage, message, error)
    }

    internal fun currentCertificate(context: Context): X509Certificate {
        val manager = context.packageManager
        @Suppress("DEPRECATION")
        val signatures = if (Build.VERSION.SDK_INT >= 28) {
            manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo!!.apkContentsSigners
        } else manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures!!
        require(signatures.size == 1) { "不支持的发行签名数量" }
        return CertificateFactory.getInstance("X.509").generateCertificate(signatures[0].toByteArray().inputStream()) as X509Certificate
    }

    @JvmStatic
    fun hex(bytes: ByteArray): String {
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val value = bytes[i].toInt() and 0xff
            chars[i * 2] = HEX[value ushr 4]
            chars[i * 2 + 1] = HEX[value and 15]
        }
        return String(chars)
    }

    private const val HEX = "0123456789abcdef"
    private val signaturePattern = Regex(".*\\.(SF|RSA|DSA|EC)", RegexOption.IGNORE_CASE)
    private fun isSignature(path: String) = path == "META-INF/MANIFEST.MF" ||
        (path.startsWith("META-INF/") && signaturePattern.matches(path))
    private const val MANIFEST = "assets/koreplay/protection.json"
    private const val SIGNATURE = "assets/koreplay/protection.sig"
}
