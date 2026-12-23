package com.github.tvbox.osc.mobile.extension

import com.github.tvbox.osc.mobile.BuildConfig
import com.github.tvbox.osc.mobile.bootstrap.CapabilityBootstrap
import com.github.tvbox.osc.mobile.security.ReleaseIntegrity

/**
 * 加载已安装的扩展插件。正式包里扩展 id 来自启动时验证通过的插件文件，本体和界面插件
 * 都不写死任何扩展的名字；debug 包没有插件拆分，按 BuildConfig.DEBUG_EXTENSIONS 加载源码里的扩展。
 */
object MobileExtensions {
    private const val ENTRY_PACKAGE = "com.github.tvbox.osc.mobile.ext."
    private const val ENTRY_CLASS = ".PluginEntry"

    private val failureMap = LinkedHashMap<String, String>()

    /** 加载失败的扩展：id → 原因 */
    val failures: Map<String, String> @Synchronized get() = LinkedHashMap(failureMap)

    val registry: ExtensionRegistry by lazy { load() }

    private fun installedIds(): List<String> =
        if (BuildConfig.DEBUG) (BuildConfig.DEBUG_EXTENSIONS.split(',').map { it.trim() }.filter { it.isNotEmpty() } +
            CapabilityBootstrap.extensionIds()).distinct().sorted()
        else CapabilityBootstrap.extensionIds().sorted()

    @Synchronized
    private fun load(): ExtensionRegistry {
        val result = ExtensionRegistry()
        for (id in installedIds()) {
            // 一个扩展坏了只丢它自己的入口，不连累界面和其它扩展
            val own = ExtensionRegistry()
            try {
                ReleaseIntegrity.requireCapability(id)
                val extension = Class.forName(ENTRY_PACKAGE + id + ENTRY_CLASS, true, MobileExtensions::class.java.classLoader)
                    .getDeclaredConstructor().newInstance() as MobileExtension
                extension.register(own)
                result.addAll(own)
            } catch (error: Throwable) {
                // ART 拒绝加载插件包时抛的是 InternalError，按这个扩展坏掉处理
                if (error is VirtualMachineError && error !is InternalError) throw error
                android.util.Log.e("MobileExtensions", "Extension $id failed to load", error)
                failureMap[id] = "扩展加载失败，请更新此插件或本体"
            }
        }
        return result
    }
}
