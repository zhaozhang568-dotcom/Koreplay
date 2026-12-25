package com.github.tvbox.osc.mobile.ext.demo

import com.github.tvbox.osc.mobile.extension.ExtensionRegistry
import com.github.tvbox.osc.mobile.extension.MobileExtension

/** 计算器插件已去掉，不再注册入口。 */
class PluginEntry : MobileExtension {
    override fun register(registry: ExtensionRegistry) {
    }
}
