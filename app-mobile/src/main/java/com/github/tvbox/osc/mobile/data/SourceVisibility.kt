package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.bean.SourceBean

/** 接口给源配的 hide:1：首页源列表、搜索页都不显示 */
internal fun List<SourceBean>?.visibleSources(): List<SourceBean> = orEmpty().filter { it.hide != 1 }

/**
 * 只有推荐、没有播放资源的源（如「豆瓣｜荐片」）：详情无选集。
 * 全局搜索/快搜/推荐绑定搜索都排除它，避免搜回自身进无数据详情死循环。
 */
internal fun SourceBean.isRecommendOnlySource(): Boolean {
    val text = listOf(name, key, category, genre).joinToString(" ")
    if ("荐片" in text) return true
    if ("豆瓣" in text && ("推荐" in text || "荐" in text)) return true
    val tag = category.ifBlank { genre }.trim().lowercase()
    return tag in setOf("推荐", "荐片", "recommend", "recommendation")
}
