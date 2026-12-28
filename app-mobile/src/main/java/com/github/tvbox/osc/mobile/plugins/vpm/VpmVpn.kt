package com.github.tvbox.osc.mobile.plugins.vpm

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.fongmi.vodplus.module.ModuleEntry
import com.fongmi.vodplus.module.VpnControl
import com.fongmi.vodplus.module.VpnHost
import com.fongmi.vodplus.module.VpnRestore
import com.fongmi.vodplus.module.VpnSession
import java.io.IOException
import java.net.DatagramSocket
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer

/**
 * VPM 设备 VPN（第三批，移植接入包 porting/vpn 并适配宿主）。
 *
 * 宿主注册受 BIND_VPN_SERVICE 保护的 [VpmVpnService]，模块只实现
 * 协议与数据转发（VpnSession），不注册 Service、不装伴生 APK。
 * 系统授权仅在用户于可见页面主动点击连接时申请；安装、启用、
 * 后台恢复都不弹授权。同一宿主同时只有一个 VPN 会话。
 * SDK 12 恢复仅限用户显式许可且上次成功建立 TUN 的同一发布者，
 * 且宿主在前台、已有系统授权、无其它 VPN 占用时才受理。
 */
internal object VpmVpnPolicy {
    private const val LAST = "connected"

    private fun prefs() = VpmRuntime.appContext()
        .getSharedPreferences("module_vpn_restore", Context.MODE_PRIVATE)

    fun allow(id: String, signer: String, value: Boolean) {
        prefs().edit().putString("allow.$id", if (value) signer else "").apply()
    }

    fun allowed(id: String, signer: String): Boolean =
        signer.isNotEmpty() && signer == prefs().getString("allow.$id", "")

    @Synchronized
    fun connected(id: String, signer: String) {
        prefs().edit().putString(LAST, "$id/$signer").apply()
    }

    @Synchronized
    fun clear(id: String) {
        if (prefs().getString(LAST, "")?.startsWith("$id/") == true) {
            prefs().edit().remove(LAST).apply()
        }
    }

    fun forget(id: String) {
        clear(id)
        prefs().edit().remove("allow.$id").apply()
    }

    fun check(id: String, signer: String): VpnRestore.Result {
        if (!allowed(id, signer) || "$id/$signer" != prefs().getString(LAST, "")) {
            return VpnRestore.Result.DISABLED
        }
        if (!VpmRuntime.isForeground()) return VpnRestore.Result.NOT_FOREGROUND
        if (VpnService.prepare(VpmRuntime.appContext()) != null) {
            clear(id)
            return VpnRestore.Result.NOT_AUTHORIZED
        }
        val manager = VpmRuntime.appContext()
            .getSystemService(ConnectivityManager::class.java)
        if (manager != null) {
            for (net in manager.allNetworks) {
                val caps = manager.getNetworkCapabilities(net)
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return VpnRestore.Result.BUSY
                }
            }
        }
        return VpnRestore.Result.ACCEPTED
    }
}

/** 页面 VPN 操作入口：启动前由宿主发起 Android 系统授权。 */
internal class VpmVpnControl(
    private val moduleId: String,
    private val alive: () -> Boolean,
    private val visible: () -> Boolean,
    private val launch: (Intent, Consumer<com.fongmi.vodplus.module.ExternalResult>) -> Unit,
    private val message: (String) -> Unit,
) : VpnControl {

    private var requesting = false

    override fun start(options: Bundle?, accepted: Consumer<Boolean>) {
        if (!alive() || requesting) {
            runCatching { accepted.accept(false) }
            return
        }
        try {
            VpmRuntime.requireVpnModule(moduleId)
            val arguments = if (options == null) Bundle() else Bundle(options)
            val consent = VpnService.prepare(VpmRuntime.appContext())
            if (consent == null) {
                connect(arguments, accepted)
                return
            }
            requesting = true
            launch(consent) { result ->
                requesting = false
                if (result.resultCode == Activity.RESULT_OK) connect(arguments, accepted)
                else runCatching { accepted.accept(false) }
            }
        } catch (error: Exception) {
            requesting = false
            message("无法启动 VPN：${error.message ?: error.javaClass.simpleName}")
            runCatching { accepted.accept(false) }
        }
    }

    private fun connect(options: Bundle, accepted: Consumer<Boolean>) {
        var started = false
        try {
            if (alive()) {
                VpmVpnService.start(VpmRuntime.appContext(), moduleId, options)
                started = true
            }
        } catch (error: Exception) {
            message("无法启动 VPN：${error.message ?: error.javaClass.simpleName}")
        }
        runCatching { accepted.accept(started) }
    }

    override fun allowRestore(allow: Boolean): Boolean {
        // 仅由可见页面响应用户操作时记录恢复许可。
        if (!visible() || !alive()) return false
        val record = runCatching { VpmRuntime.requireVpnModule(moduleId) }.getOrNull()
            ?: return false
        if (record.manifest.sdk < 12) return false
        VpmVpnPolicy.allow(moduleId, record.signer, allow)
        return true
    }

    override fun stop() = VpmVpnService.stop(moduleId)

    override fun isRunning(): Boolean = VpmVpnService.isRunning(moduleId)
}

/** 非页面 VPN 恢复入口（env.vpn()）：只为仍启用的同一版本提供。 */
internal class VpmVpnRestore(private val record: VpmRuntime.Record) : VpnRestore {

    private val id: String get() = record.id

    private fun current(): Boolean =
        VpmRuntime.isCurrentRecord(record) && record.manifest.lifecycle &&
            VpmRuntime.kindTokens(record.manifest).contains("vpn")

    override fun isAllowed(): Boolean = current() && VpmVpnPolicy.allowed(id, record.signer)

    override fun isRunning(): Boolean = current() && VpmVpnService.isRunning(id)

    override fun isAuthorized(): Boolean = try {
        current() && VpnService.prepare(VpmRuntime.appContext()) == null
    } catch (error: RuntimeException) {
        false
    }

    override fun restore(options: Bundle?): VpnRestore.Result {
        if (!current()) return VpnRestore.Result.DISABLED
        return VpmVpnService.restore(
            id, record.signer, if (options == null) Bundle() else Bundle(options),
        )
    }

    override fun stop() {
        if (current()) VpmVpnService.stop(id)
    }
}

/** 单次模块 VPN 连接：后台初始化与释放，停止后拒绝再次建立 TUN。 */
internal class VpmVpnConnection(
    private val service: VpmVpnService,
    val id: String,
    val name: String,
    private val signer: String,
) : VpnHost, AutoCloseable {

    private val closed = AtomicBoolean()
    private val worker: ExecutorService =
        Executors.newSingleThreadExecutor { task -> Thread(task, "module-vpn") }
    private var startup: Future<*>? = null
    @Volatile
    private var session: VpnSession? = null
    private var tunnel: ParcelFileDescriptor? = null

    fun start(options: Bundle) {
        startup = worker.submit {
            try {
                if (closed.get()) return@submit
                VpmRuntime.requireVpnModule(id)
                val entry: ModuleEntry = VpmRuntime.entryFor(id)
                    ?: throw IllegalStateException("VPN 模块未启用")
                Thread.currentThread().contextClassLoader = entry.javaClass.classLoader
                options.classLoader = entry.javaClass.classLoader
                val created = entry.createVpn()
                    ?: throw IllegalStateException("模块未提供 VPN 会话")
                session = created
                if (!closed.get()) created.start(this, options)
            } catch (error: Throwable) {
                if (!closed.get()) service.failed(this, error)
            }
        }
    }

    fun isClosed(): Boolean = closed.get()

    override fun builder(): VpnService.Builder {
        if (closed.get()) throw IllegalStateException("VPN 会话已停止")
        return service.Builder().setSession(name)
    }

    @Synchronized
    override fun establish(builder: VpnService.Builder): ParcelFileDescriptor {
        if (closed.get()) throw IOException("VPN 会话已停止")
        val next = builder.establish() ?: throw IOException("系统 VPN 授权已失效")
        closeTunnelLocked()
        tunnel = next
        // 仅实际成功建立 TUN 后记住模块与发布者，供 SDK 12 恢复校验。
        VpmVpnPolicy.connected(id, signer)
        status("已连接")
        return next
    }

    override fun protect(socket: Int): Boolean = !closed.get() && service.protect(socket)

    override fun protect(socket: Socket): Boolean = !closed.get() && service.protect(socket)

    override fun protect(socket: DatagramSocket): Boolean =
        !closed.get() && service.protect(socket)

    override fun setUnderlyingNetworks(networks: Array<Network>?): Boolean =
        !closed.get() && service.setUnderlyingNetworks(networks)

    override fun status(text: String?) {
        if (!closed.get()) service.status(this, text ?: "")
    }

    override fun stop() = service.stop(this)

    fun closeByUser() = close(user = true)

    override fun close() = close(user = false)

    private fun close(user: Boolean) {
        if (!closed.compareAndSet(false, true)) return
        // 先关闭 TUN 唤醒读取，再中断初始化；模块资源在后台线程释放。
        synchronized(this) { closeTunnelLocked() }
        startup?.cancel(true)
        worker.execute {
            try {
                val current = session
                if (current != null) {
                    try {
                        if (user) current.onDisconnected()
                    } finally {
                        current.close()
                    }
                }
            } catch (error: Throwable) {
                VpmRuntime.log(id, "VPN 清理：${error.javaClass.simpleName}")
            } finally {
                session = null
            }
        }
        worker.shutdown()
    }

    private fun closeTunnelLocked() {
        val current = tunnel ?: return
        try {
            current.close()
        } catch (error: IOException) {
            VpmRuntime.log(id, "VPN 接口关闭：${error.javaClass.simpleName}")
        } finally {
            tunnel = null
        }
    }
}

/** VPN 前台通知：显示正在使用的模块，并提供通知栏断开入口。 */
internal class VpmVpnNotification(private val context: Context) {

    private val manager: NotificationManager =
        context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "扩展模块 VPN", NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun build(name: String, status: String): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val open = PendingIntent.getActivity(
            context,
            ID,
            Intent(context, com.github.tvbox.osc.mobile.MainActivity::class.java),
            flags,
        )
        val stop = PendingIntent.getService(
            context,
            ID,
            Intent(context, VpmVpnService::class.java).setAction(VpmVpnService.STOP),
            flags,
        )
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("$name · VPN")
            .setContentText(status)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(0, "断开", stop)
            .build()
    }

    fun update(name: String, status: String) {
        manager.notify(ID, build(name, status))
    }

    companion object {
        const val ID = 43720
        private const val CHANNEL = "module_vpn"
    }
}

/**
 * 模块共用 VPN 服务：系统授权、前台生命周期与停止操作由宿主管理。
 * Android 14+ 使用 systemExempted 前台类型（前提是已获 VPN 授权），
 * 低版本走普通 startForeground；targetSdk 28 下通知权限不强制运行时申请。
 */
class VpmVpnService : VpnService() {

    @Volatile
    private var connection: VpmVpnConnection? = null
    private lateinit var notification: VpmVpnNotification
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        running = this
        notification = VpmVpnNotification(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || STOP == intent.action) {
            userDisconnected()
            return Service.START_NOT_STICKY
        }
        val restoring = intent.getBooleanExtra("restore", false)
        if (restoring && connection != null) return Service.START_NOT_STICKY
        // 先履行前台启动约定，随后再校验及加载模块。
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    VpmVpnNotification.ID,
                    notification.build("VPN", "正在连接"),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
                )
            } else {
                startForeground(
                    VpmVpnNotification.ID,
                    notification.build("VPN", "正在连接"),
                )
            }
            if (prepare(this) != null) throw IllegalStateException("系统 VPN 授权已撤销")
            val id = intent.getStringExtra("module")
                ?: throw IllegalStateException("缺少 VPN 模块")
            val record = VpmRuntime.requireVpnModule(id)
            if (restoring &&
                VpmVpnPolicy.check(id, record.signer) != VpnRestore.Result.ACCEPTED
            ) {
                disconnect()
                return Service.START_NOT_STICKY
            }
            connection?.close()
            val created = VpmVpnConnection(this, id, record.manifest.name, record.signer)
            connection = created
            notification.update(record.manifest.name, "正在连接")
            created.start(intent.getBundleExtra("options") ?: Bundle())
        } catch (error: Exception) {
            VpmRuntime.log("vpn", "启动失败：${error.javaClass.simpleName}")
            if (!restoring) {
                Toast.makeText(
                    this,
                    "VPN 启动失败：${error.message ?: error.javaClass.simpleName}",
                    Toast.LENGTH_SHORT,
                ).show()
            }
            disconnect()
        }
        return Service.START_NOT_STICKY
    }

    internal fun status(source: VpmVpnConnection, text: String) {
        mainHandler.post {
            if (connection === source && !source.isClosed()) {
                notification.update(source.name, text)
            }
        }
    }

    internal fun failed(source: VpmVpnConnection, error: Throwable) {
        mainHandler.post {
            if (connection !== source || source.isClosed()) return@post
            VpmRuntime.log(source.id, "VPN 失败：${error.javaClass.simpleName}")
            Toast.makeText(
                this,
                "VPN 连接失败：${error.message ?: error.javaClass.simpleName}",
                Toast.LENGTH_SHORT,
            ).show()
            disconnect()
        }
    }

    internal fun stop(source: VpmVpnConnection) {
        mainHandler.post {
            if (connection === source) disconnect()
        }
    }

    private fun disconnect() {
        connection?.close()
        connection = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun userDisconnected() {
        val current = connection
        if (current != null) {
            // 通知栏断开/系统撤销：先撤销重连意愿，再释放会话。
            current.closeByUser()
            VpmVpnPolicy.clear(current.id)
        }
        disconnect()
    }

    override fun onRevoke() {
        mainHandler.post { userDisconnected() }
    }

    override fun onDestroy() {
        connection?.close()
        connection = null
        if (running === this) running = null
        super.onDestroy()
    }

    companion object {
        const val STOP = "com.fongmi.vodplus.module.VPN_STOP"

        @Volatile
        private var running: VpmVpnService? = null

        fun start(context: Context, id: String, options: Bundle) {
            VpmRuntime.requireVpnModule(id)
            if (prepare(context) != null) {
                throw IllegalStateException("尚未取得系统 VPN 授权")
            }
            context.startForegroundService(
                Intent(context, VpmVpnService::class.java)
                    .putExtra("module", id)
                    .putExtra("options", options),
            )
        }

        /** 自动恢复不得覆盖当前会话，排队期间用户仍可能切换 VPN。 */
        fun restore(id: String, signer: String, options: Bundle): VpnRestore.Result {
            return try {
                val service = running
                if (service != null && service.connection != null) {
                    return VpnRestore.Result.BUSY
                }
                val check = VpmVpnPolicy.check(id, signer)
                if (check != VpnRestore.Result.ACCEPTED) return check
                val record = VpmRuntime.requireVpnModule(id)
                if (record.manifest.sdk < 12 || record.signer != signer) {
                    return VpnRestore.Result.DISABLED
                }
                val context = VpmRuntime.appContext()
                context.startForegroundService(
                    Intent(context, VpmVpnService::class.java)
                        .putExtra("restore", true)
                        .putExtra("module", id)
                        .putExtra("options", options),
                )
                VpnRestore.Result.ACCEPTED
            } catch (error: RuntimeException) {
                VpmRuntime.log(id, "VPN 恢复失败 ${error.javaClass.simpleName}")
                VpnRestore.Result.UNAVAILABLE
            }
        }

        fun isRunning(id: String): Boolean {
            val active = running?.connection ?: return false
            return active.id == id && !active.isClosed()
        }

        /** 停用/卸载/页面 stop：结束该模块连接并取消本轮恢复意愿。 */
        fun stop(id: String) = stop(id, clearRestore = true)

        fun stop(id: String, clearRestore: Boolean) {
            if (clearRestore) VpmVpnPolicy.clear(id)
            val service = running ?: return
            service.mainHandler.post {
                val active = service.connection
                if (active != null && active.id == id) service.disconnect()
            }
        }
    }
}
