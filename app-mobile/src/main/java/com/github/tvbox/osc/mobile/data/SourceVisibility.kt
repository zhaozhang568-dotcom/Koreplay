package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.bean.SourceBean

/** 接口给源配的 hide:1：首页源列表、搜索页都不显示 */
internal fun List<SourceBean>?.visibleSources(): List<SourceBean> = orEmpty().filter { it.hide != 1 }

/**
 * 只有推荐、没有播放资源的源（如「豆瓣｜荐片」）：详情无选集。
 * 全局搜索/快搜/推荐绑定搜索都排除它，避免搜回自身进无数据详情死循环。
 */
/**
 * 豆瓣荐片伪条目：荐片源/豆瓣图床/tag 带 douban，且备注是评分。
 * 子分类卡（榜单/筛选/开关/共N个分类）排除，照常下钻或执行开关。
 */
internal fun VodItem.isDoubanRecommendItem(source: SourceBean?): Boolean {
    if ("开关" in name || "筛选" in name || "榜单" in name || "个分类" in note) return false
    if (name in setOf("热门电影", "热播剧集", "热门剧集", "热门综艺", "热门动漫")) return false
    val sourceText = listOf(source?.name.orEmpty(), source?.key.orEmpty(), sourceKey).joinToString(" ")
    val fromDouban = source?.isRecommendOnlySource() == true ||
        "豆瓣" in sourceText || "荐片" in sourceText || sourceText.contains("douban", ignoreCase = true) ||
        pic.contains("douban", ignoreCase = true) ||
        tag.split(Regex("[^A-Za-z0-9]+")).any { it.equals("douban", ignoreCase = true) }
    if (!fromDouban) return false
    return "评分" in note || pic.contains("douban", ignoreCase = true) ||
        tag.split(Regex("[^A-Za-z0-9]+")).any { it.equals("douban", ignoreCase = true) }
}

internal fun SourceBean.isRecommendOnlySource(): Boolean {
    val text = listOf(name, key, category, genre).joinToString(" ")
    if ("荐片" in text) return true
    if ("豆瓣" in text && ("推荐" in text || "荐" in text)) return true
    val tag = category.ifBlank { genre }.trim().lowercase()
    return tag in setOf("推荐", "荐片", "recommend", "recommendation")
}
