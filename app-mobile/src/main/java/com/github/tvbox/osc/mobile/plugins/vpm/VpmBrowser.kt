package com.github.tvbox.osc.mobile.plugins.vpm

import com.fongmi.vodplus.module.BrowserProvider
import com.fongmi.vodplus.module.BrowserSession

/**
 * VPM 浏览器会话管理（第三批，SDK 6 BrowserProvider）。
 *
 * 浏览器运行时（页面会话、Cookie 存储、验证窗口）归已安装的
 * browser 类模块所有，宿主只做会话登记与生命周期收尾：
 * - 按调用方 owner 建立独立会话，同一模块会话数不超过其 tabLimit；
 * - 会话的 Cookie 隔离由模块引擎（如 Gecko 独立 profile）保证，
 *   宿主不把会话接入宿主 WebView 的 CookieManager，两者不串话；
 * - 模块停用、卸载或换包时关闭其全部会话；调用方关闭会话后注销。
 *
 * 没有已启用的 browser 模块时返回 null，宿主保持原有 WebView 嗅探
 * 链路，不伪造隔离会话。supports() 无浏览器能力名（kind 驱动），
 * 故不新增声明。
 */
internal object VpmBrowser {

    private val lock = Any()
    private val sessions = LinkedHashMap<BrowserSession, String>()
    private val providers = HashMap<String, BrowserProvider>()

    /** 当前可用的浏览器提供方模块 id（已启用且 kind 含 browser）。 */
    fun providerModuleId(): String? = VpmRuntime.enabledRecords()
        .firstOrNull { VpmRuntime.kindTokens(it.manifest).contains("browser") }
        ?.id

    fun showVerificationWindow(): Boolean {
        val provider = provider() ?: return false
        return runCatching { provider.showVerificationWindow() }
            .onFailure { VpmRuntime.log("browser", "showVerificationWindow 异常：${it.javaClass.simpleName}") }
            .getOrDefault(false)
    }

    /**
     * 为调用方建立独立浏览器会话。owner 为调用方标识（站源 key、
     * 模块 id 等），会话归属提供方模块，超 tabLimit 时拒绝新建。
     */
    fun createSession(owner: String): BrowserSession? {
        val moduleId = providerModuleId() ?: return null
        val provider = provider(moduleId) ?: return null
        val limit = runCatching { provider.tabLimit() }.getOrDefault(0)
        synchronized(lock) {
            val open = sessions.values.count { it == moduleId }
            if (limit > 0 && open >= limit) {
                VpmRuntime.log(moduleId, "浏览器会话已达上限 $limit，拒绝新建")
                return null
            }
        }
        val session = runCatching {
            val loader = VpmRuntime.loaderOf(moduleId)
            if (loader != null) ModuleCalls.call(loader) { provider.create(owner) }
            else provider.create(owner)
        }.onFailure {
            VpmRuntime.log(moduleId, "浏览器会话创建失败：${it.javaClass.simpleName}")
        }.getOrNull() ?: return null
        synchronized(lock) { sessions[session] = moduleId }
        return TrackedSession(session)
    }

    /** 模块停用/卸载/换包：关闭其全部浏览器会话并丢弃提供方缓存。 */
    fun onModuleStopped(moduleId: String) {
        val targets: List<BrowserSession>
        synchronized(lock) {
            providers.remove(moduleId)
            targets = sessions.entries.filter { it.value == moduleId }.map { it.key }
            targets.forEach { sessions.remove(it) }
        }
        for (session in targets) {
            runCatching { session.close() }
                .onFailure { VpmRuntime.log(moduleId, "浏览器会话关闭异常：${it.javaClass.simpleName}") }
        }
    }

    private fun provider(): BrowserProvider? = providerModuleId()?.let { provider(it) }

    private fun provider(moduleId: String): BrowserProvider? {
        synchronized(lock) { providers[moduleId]?.let { return it } }
        val entry = VpmRuntime.entryFor(moduleId) ?: return null
        val created = runCatching {
            val loader = VpmRuntime.loaderOf(moduleId)
            if (loader != null) ModuleCalls.call(loader) { entry.browser() }
            else entry.browser()
        }.onFailure {
            VpmRuntime.log(moduleId, "browser() 异常：${it.javaClass.simpleName}")
        }.getOrNull() ?: return null
        synchronized(lock) { providers[moduleId] = created }
        return created
    }

    /** 注销包装：close 后从登记表移除，重复 close 幂等。 */
    private class TrackedSession(
        private val delegate: BrowserSession,
    ) : BrowserSession by delegate {
        @Volatile
        private var closed = false

        override fun close() {
            if (closed) return
            closed = true
            synchronized(lock) { sessions.remove(delegate) }
            delegate.close()
        }
    }
}
