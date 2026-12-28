package com.github.tvbox.osc.mobile.plugins.vpm

import android.content.Context
import com.fongmi.vodplus.module.ProxyHost
import com.github.tvbox.osc.util.OkGoHelper
import com.github.tvbox.osc.util.net.OkProxySelector
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

/**
 * VPM 内部代理接管（第三批，SDK 8 ProxyHost）。
 *
 * 模块内核在本机回环端口提供 HTTP 代理，内核确认可用后调用
 * [ProxyHost.connected]，宿主才把自有网络栈接过去：
 * - 爬虫/宿主请求（catvod OkHttp、OkGoHelper 客户端）：配置 proxy
 *   规则优先，未命中走模块代理，回环与局域网直连；
 * - 播放器（media3 OkHttp 数据源）：专用选择器只走模块代理，
 *   不叠加配置规则，避免改变既有播放网络行为；
 * - 图片（Coil/Ktor 系统引擎）不经模块代理，保持系统行为。
 *
 * 同一时间只有一个模块代理生效，后接入者替换先接入者。停用、卸载、
 * 更新换包或模块调用 disconnected() 时立即撤销路由。无模块代理时
 * 选择器行为与接入前一致（配置规则 + 系统选择器）。
 */
internal object VpmProxy {

    private val lock = Any()
    private var ownerId: String? = null
    private var ownerPort: Int = 0
    private var ownerVpnMode: Boolean = false
    private var playerSelector: OkProxySelector? = null
    private var playerInjected = false
    /** 接入代次：探活完成前断开/停用则作废本次接入。 */
    private var generation = 0
    private var pendingId: String? = null

    private val probeExecutor = Executors.newSingleThreadExecutor { action ->
        Thread(action, "VPM-ProxyProbe").apply { isDaemon = true }
    }

    private fun hostPrefs() =
        VpmRuntime.appContext().getSharedPreferences("vpm_host", Context.MODE_PRIVATE)

    /** 模块私有偏好（与 ModuleContext 的命名空间一致）。 */
    private fun modulePrefs(id: String) = VpmRuntime.appContext()
        .getSharedPreferences("module.$id.${ProxyHost.PREFERENCES}", Context.MODE_PRIVATE)

    fun hostFor(moduleId: String, signer: String): ProxyHost = Host(moduleId, signer)

    fun isConnected(moduleId: String): Boolean = synchronized(lock) { ownerId == moduleId }

    fun forget(moduleId: String) {
        hostPrefs().edit()
            .remove("proxy_resume.$moduleId")
            .remove("proxy_publisher.$moduleId")
            .remove("proxy_excluded.$moduleId")
            .apply()
    }

    /** 恢复意愿（resumeInternal 记录，暂停时由模块取消）。 */
    fun shouldResume(moduleId: String, signer: String): Boolean =
        signer.isNotEmpty() && hostPrefs().getString("proxy_publisher.$moduleId", null) == signer

    /**
     * 宿主就绪/模块重新启用后，仅恢复用户已选择的内部代理：
     * 通知入口 onProxySettingsChanged，由模块自行拉起内核并 connected()。
     * 宿主不在后台申请 VPN 授权，也不替模块启动内核。
     */
    fun notifyResumeIfWanted(record: VpmRuntime.Record) {
        if (!record.enabled || !shouldResume(record.id, record.signer)) return
        if (!VpmRuntime.kindTokens(record.manifest).contains("proxy")) return
        val entry = record.entry ?: return
        val loader = record.loader ?: return
        runCatching { ModuleCalls.call(loader) { entry.onProxySettingsChanged() } }
            .onFailure {
                VpmRuntime.log(record.id, "onProxySettingsChanged 异常：${it.javaClass.simpleName}")
            }
    }

    /** 模块停用/卸载/换包：撤销路由并通知入口停止代理。 */
    fun onModuleStopped(record: VpmRuntime.Record) {
        disconnect(record.id)
        val entry = record.entry ?: return
        val loader = record.loader ?: return
        if (!VpmRuntime.kindTokens(record.manifest).contains("proxy")) return
        runCatching { ModuleCalls.call(loader) { entry.stopProxy() } }
            .onFailure { VpmRuntime.log(record.id, "stopProxy 异常：${it.javaClass.simpleName}") }
    }

    /** 模块重新启用：通知入口恢复页面操作，并按恢复意愿拉起。 */
    fun onModuleEnabled(record: VpmRuntime.Record) {
        if (!VpmRuntime.kindTokens(record.manifest).contains("proxy")) return
        val entry = record.entry ?: return
        val loader = record.loader ?: return
        runCatching { ModuleCalls.call(loader) { entry.onProxyEnabled() } }
            .onFailure { VpmRuntime.log(record.id, "onProxyEnabled 异常：${it.javaClass.simpleName}") }
        notifyResumeIfWanted(record)
    }

    private fun connect(moduleId: String, port: Int, vpn: Boolean) {
        if (port !in 1..65535) {
            VpmRuntime.log(moduleId, "内部代理端口无效，已忽略")
            return
        }
        if (!VpmRuntime.isModuleEnabled(moduleId)) {
            VpmRuntime.log(moduleId, "内部代理接入被拒：模块未启用")
            return
        }
        val ticket = synchronized(lock) { pendingId = moduleId; ++generation }
        // 先探活回环端口再接管，避免把宿主流量送进未监听的端口。
        probeExecutor.execute {
            val reachable = runCatching {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("127.0.0.1", port), 500)
                }
                true
            }.getOrDefault(false)
            if (!reachable) {
                VpmRuntime.log(moduleId, "内部代理回环端口不可达，未接管")
                return@execute
            }
            if (!VpmRuntime.isModuleEnabled(moduleId)) return@execute
            synchronized(lock) {
                if (ticket != generation) return@execute
                val previous = ownerId
                ownerId = moduleId
                ownerPort = port
                ownerVpnMode = vpn
                applyRoutingLocked(moduleId, port)
                if (previous != null && previous != moduleId) {
                    VpmRuntime.log(previous, "内部代理已被模块 $moduleId 替换")
                }
            }
            VpmRuntime.log(moduleId, "内部代理已接入（${if (vpn) "VPN" else "内部"}模式）")
        }
    }

    private fun disconnect(moduleId: String) {
        synchronized(lock) {
            if (pendingId == moduleId) { pendingId = null; generation++ }
            if (ownerId != moduleId) return
            ownerId = null
            ownerPort = 0
            ownerVpnMode = false
            runCatching { OkGoHelper.proxySelector().clearModuleProxy() }
            playerSelector?.clearModuleProxy()
        }
    }

    private fun bypassOf(moduleId: String): Set<String> {
        val result = HashSet<String>()
        modulePrefs(moduleId).getString(ProxyHost.BYPASS, "")
            ?.split(',', ';', '\n')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.let { result.addAll(it) }
        hostPrefs().getStringSet("proxy_excluded.$moduleId", emptySet())
            ?.let { result.addAll(it) }
        return result
    }

    private fun applyRoutingLocked(moduleId: String, port: Int) {
        val bypass = bypassOf(moduleId)
        runCatching { OkGoHelper.proxySelector().setModuleProxy(port, bypass) }
            .onFailure { VpmRuntime.log(moduleId, "宿主代理接管失败：${it.javaClass.simpleName}") }
        val selector = playerSelector ?: OkProxySelector().also { playerSelector = it }
        selector.setModuleProxy(port, bypass)
        injectPlayerSelectorLocked(selector)
    }

    /**
     * 播放器在 media3 插件层，host 层不直接引用其类（插件可缺席），
     * 反射注入专用选择器；失败只记日志，播放保持系统默认行为。
     */
    private fun injectPlayerSelectorLocked(selector: OkProxySelector) {
        if (playerInjected) return
        runCatching {
            val helper = Class.forName("xyz.doikki.videoplayer.exo.ExoMediaSourceHelper")
            helper.getMethod("setProxySelector", java.net.ProxySelector::class.java)
                .invoke(null, selector)
            playerInjected = true
        }.onFailure {
            VpmRuntime.log("host", "播放器代理选择器注入失败：${it.javaClass.simpleName}")
        }
    }

    private class Host(private val moduleId: String, private val signer: String) : ProxyHost {

        @Deprecated("兼容旧版扩展读取端口")
        override fun port(): Int =
            modulePrefs(moduleId).getInt(ProxyHost.PORT, ProxyHost.DEFAULT_PORT)

        @Deprecated("兼容旧版扩展读取开关")
        override fun enabled(): Boolean = isConnected(moduleId)

        /**
         * 生效范围（宿主按请求判断）：spider/player 已接入，
         * image 固定不走模块代理。值为 "true"/"false"。
         */
        override fun scopes(): Map<String, String> = mapOf(
            "spider" to "true",
            "player" to "true",
            "image" to "false",
        )

        /** 绕过域名集合（与模块偏好 bypass 合并生效）。 */
        override fun excluded(): Set<String> =
            hostPrefs().getStringSet("proxy_excluded.$moduleId", emptySet()) ?: emptySet()

        override fun exclude(keys: Set<String>?) {
            if (VpmRuntime.signerOf(moduleId) != signer) return
            val values = keys?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
                ?: emptySet()
            hostPrefs().edit().putStringSet("proxy_excluded.$moduleId", values).apply()
            synchronized(lock) {
                if (ownerId == moduleId) applyRoutingLocked(moduleId, ownerPort)
            }
        }

        override fun resumeInternal(enabled: Boolean) {
            if (VpmRuntime.signerOf(moduleId) != signer) return
            hostPrefs().edit().remove("proxy_resume.$moduleId")
                .putString("proxy_publisher.$moduleId", signer.takeIf { enabled }).apply()
        }

        override fun connected(port: Int, vpn: Boolean) {
            if (VpmRuntime.signerOf(moduleId) == signer) connect(moduleId, port, vpn)
        }

        override fun disconnected() = disconnect(moduleId)
    }
}
