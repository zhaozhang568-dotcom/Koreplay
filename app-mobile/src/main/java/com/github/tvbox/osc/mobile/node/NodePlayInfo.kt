package com.github.tvbox.osc.mobile.node

import com.github.tvbox.osc.bean.VodInfo
import com.google.gson.JsonObject

/** getPlayInfo 的返回值：Node 源用它给自动弹幕匹配查剧名和集名 */
internal fun buildNodePlayInfo(info: VodInfo?): JsonObject {
    val episodes = info?.seriesMap?.get(info.playFlag)
    val series = episodes?.getOrNull(info.playIndex)
        ?: episodes?.firstOrNull { it.selected }
        ?: info?.seriesMap?.values?.firstOrNull()?.firstOrNull()
    return JsonObject().apply {
        addProperty("title", info?.name.orEmpty())
        addProperty("episodeName", series?.name.orEmpty())
        addProperty("fileName", series?.name.orEmpty())
        addProperty("flag", "")
    }
}
