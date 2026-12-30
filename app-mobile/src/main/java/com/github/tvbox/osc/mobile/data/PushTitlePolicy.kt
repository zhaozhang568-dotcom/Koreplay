package com.github.tvbox.osc.mobile.data

internal const val DEFAULT_PUSH_TITLE = "推送播放"

private val PushUriPrefixes = listOf(
    "http://",
    "https://",
    "push://",
    "magnet:",
    "ed2k://",
    "thunder://",
    "content://",
    "file://",
)

/** 推送条目的默认占位名或裸链接：不适合直接拿去自动搜索 TMDB，也可被用户自定义名或 TMDB 标题替代。 */
internal fun isGenericPushTitle(raw: String?): Boolean {
    val text = raw.orEmpty().trim()
    if (text.isEmpty() || text == DEFAULT_PUSH_TITLE || text == "推送") return true
    val lower = text.lowercase()
    return PushUriPrefixes.any(lower::startsWith)
}

/**
 * 推送源常在详情响应里返回「推送播放」或空标题；用户从推送弹窗或收藏改名传入有效片名时予以保留。
 */
internal fun resolveVodDisplayName(
    videoName: String?,
    fallbackName: String?,
    isPushSource: Boolean,
): String {
    val remote = videoName.orEmpty().trim()
    val preferred = fallbackName.orEmpty().trim()
    if (isPushSource && !isGenericPushTitle(preferred) && isGenericPushTitle(remote)) {
        return preferred
    }
    return remote.ifEmpty { preferred }
}

/**
 * 收藏条目绑定或修改 TMDB 匹配后，按需补全默认占位片名与缺失封面；
 * 不覆盖用户自定义片名、原始站源封面或手动「换海报」设置。
 */
internal fun mergeFavoriteTmdbMetadata(
    currentName: String?,
    currentPic: String?,
    tmdbTitle: String?,
    tmdbPosterUrl: String?,
    previousTmdbTitle: String? = null,
    previousTmdbPosterUrl: String? = null,
): Pair<String, String> {
    val existingName = currentName.orEmpty().trim()
    val existingPic = currentPic.orEmpty().trim()
    val candidateTitle = tmdbTitle.orEmpty().trim()
    val candidatePic = tmdbPosterUrl.orEmpty().trim()
    val prevTitle = previousTmdbTitle.orEmpty().trim()
    val prevPic = previousTmdbPosterUrl.orEmpty().trim()

    val mergedName = if (
        candidateTitle.isNotEmpty() &&
        (isGenericPushTitle(existingName) || (prevTitle.isNotEmpty() && existingName == prevTitle))
    ) {
        candidateTitle
    } else {
        existingName
    }

    val mergedPic = if (
        candidatePic.isNotEmpty() &&
        (existingPic.isEmpty() || (prevPic.isNotEmpty() && existingPic == prevPic))
    ) {
        candidatePic
    } else {
        existingPic
    }

    return mergedName to mergedPic
}
