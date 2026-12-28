package com.github.tvbox.osc.mobile.plugins.vpm

import android.app.Activity
import android.view.ViewGroup
import com.fongmi.vodplus.module.detail.DetailHost
import com.fongmi.vodplus.module.slot.SlotHost
import com.fongmi.vodplus.module.slot.SlotInfo
import org.json.JSONObject

/** selection 白名单：只传展示字段与显式 slotData，不传播放地址/凭据。 */
internal fun vpmSanitizeSelection(media: JSONObject?, detail: Boolean): JSONObject {
    val copy = JSONObject()
    if (media != null) {
        for (key in listOf(
            "site", "id", "title", "poster", "year", "type",
            "director", "actors", "doubanId", "description", "slotData",
        )) {
            if (media.has(key)) copy.put(key, media.opt(key))
        }
    }
    copy.put("detail", detail)
    if (copy.toString().length > 65536) {
        // 超限时先丢 slotData 与简介，仍超限只保留标识字段。
        copy.remove("slotData")
        copy.remove("description")
        if (copy.toString().length > 65536) {
            val minimal = JSONObject()
                .put("site", copy.optString("site"))
                .put("id", copy.optString("id"))
                .put("title", copy.optString("title").take(512))
                .put("detail", detail)
            return minimal
        }
    }
    return copy
}

/**
 * 跨模块插槽会话（SDK 12 slots）。
 *
 * list 只读清单索引不加载提供方；open/mount 才创建页面。
 * 防递归：path 含祖先模块 id，层级上限 3（path 达 3 不再提供子插槽）。
 * 挂载 View 随容器 attach/detach 与模块启停刷新。
 */
internal class VpmSlotSession(
    private val activity: Activity,
    private val path: Set<String>,
    media: JSONObject?,
    private val detail: DetailHost?,
    private val parentVisible: () -> Boolean,
    private val onClosed: (VpmSlotSession) -> Unit,
) : SlotHost {

    private val site: String = media?.optString("site").orEmpty()
    private val selection: JSONObject = vpmSanitizeSelection(media, detail != null)
    private val mounts = mutableListOf<Mount>()
    private val listeners = mutableListOf<Runnable>()
    private var items: List<SlotInfo> = VpmRuntime.slotInfos(site, path)
    private var closed = false
    private var moduleRegistration: AutoCloseable? = null

    init {
        moduleRegistration = VpmRuntime.addModuleListener { refresh() }
    }

    private fun alive(): Boolean = !closed && !activity.isDestroyed

    override fun list(position: String): List<SlotInfo> {
        if (!alive()) return emptyList()
        return items.filter { position.isEmpty() || it.position == position }
    }

    override fun open(item: SlotInfo, presentation: String): Boolean {
        if (!alive() || !parentVisible()) return false
        val current = items.firstOrNull {
            it.moduleId == item.moduleId && it.position == item.position && it.route == item.route
        } ?: return false
        if (!current.supports(presentation)) return false
        return when (presentation) {
            SlotInfo.SHEET -> {
                VpmRuntime.openModulePage(
                    activity, current.moduleId, current.route, instanceId(), selection,
                    sheet = true, slotPath = path + current.moduleId, detail = detail,
                )
                true
            }
            SlotInfo.PAGE -> {
                VpmRuntime.openModulePage(
                    activity, current.moduleId, current.route, instanceId(), selection,
                    sheet = false, slotPath = path + current.moduleId, detail = detail,
                )
                true
            }
            else -> false
        }
    }

    override fun mount(item: SlotInfo, container: ViewGroup): SlotHost.Binding {
        if (!alive() || !item.supports(SlotInfo.INLINE)) return NoopBinding
        return bind(Mount(item.position, item, container))
    }

    override fun mount(position: String, container: ViewGroup): SlotHost.Binding {
        if (!alive() || position.isEmpty()) return NoopBinding
        return bind(Mount(position, null, container))
    }

    override fun onChanged(listener: Runnable): SlotHost.Binding {
        if (!closed) synchronized(listeners) { listeners.add(listener) }
        return object : SlotHost.Binding {
            override fun close() {
                synchronized(listeners) { listeners.remove(listener) }
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        moduleRegistration?.let { runCatching { it.close() } }
        moduleRegistration = null
        val current = synchronized(mounts) {
            val copy = mounts.toList()
            mounts.clear()
            copy
        }
        for (mount in current) mount.clear()
        synchronized(listeners) { listeners.clear() }
        items = emptyList()
        onClosed(this)
    }

    internal fun onParentVisibilityChanged() {
        val current = synchronized(mounts) { mounts.toList() }
        for (mount in current) mount.rebuildIfNeeded()
    }

    private fun instanceId(): String = VpmRuntime.instanceIdForSite(site)

    private fun bind(mount: Mount): SlotHost.Binding {
        synchronized(mounts) {
            val duplicates = mounts.filter { existing ->
                val existingSingle = existing.single
                val newSingle = mount.single
                existing.container === mount.container &&
                    existing.position == mount.position &&
                    (existingSingle == null || newSingle == null ||
                        (existingSingle.moduleId == newSingle.moduleId &&
                            existingSingle.route == newSingle.route))
            }
            mounts.removeAll(duplicates)
            mounts.add(mount)
            duplicates.forEach { it.clear() }
        }
        mount.rebuild()
        return mount
    }

    private fun refresh() {
        if (!alive()) return
        val next = VpmRuntime.slotInfos(site, path)
        val same = items.size == next.size && items.zip(next).all { (a, b) ->
            a.moduleId == b.moduleId && a.position == b.position && a.route == b.route &&
                a.presentations == b.presentations
        }
        if (same) return
        items = next
        val current = synchronized(mounts) { mounts.toList() }
        for (mount in current) mount.rebuild()
        val callbacks = synchronized(listeners) { listeners.toList() }
        for (callback in callbacks) {
            runCatching { callback.run() }
                .onFailure { VpmRuntime.log("host", "插槽刷新回调异常：${it.javaClass.simpleName}") }
        }
    }

    private object NoopBinding : SlotHost.Binding {
        override fun close() {}
    }

    private inner class Mount(
        val position: String,
        val single: SlotInfo?,
        val container: ViewGroup,
    ) : SlotHost.Binding {
        private val children = mutableListOf<VpmEmbeddedPageView>()
        private var mountClosed = false

        fun rebuildIfNeeded() {
            // 父页面重新可见时补建此前因不可见未建的挂载。
            if (!mountClosed && children.isEmpty()) rebuild()
        }

        fun rebuild() {
            clear()
            if (mountClosed || !alive()) return
            for (info in items) {
                if (info.position != position || !info.supports(SlotInfo.INLINE)) continue
                if (single != null &&
                    (single.moduleId != info.moduleId || single.route != info.route)
                ) continue
                val view = VpmRuntime.createSlotView(info, selection, detail, activity, path)
                    ?: continue
                container.addView(
                    view,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
                if (view is VpmEmbeddedPageView) children.add(view)
            }
        }

        fun clear() {
            for (child in children.toList()) child.close()
            children.clear()
            container.removeAllViews()
        }

        override fun close() {
            mountClosed = true
            synchronized(mounts) { mounts.remove(this) }
            clear()
        }
    }
}
