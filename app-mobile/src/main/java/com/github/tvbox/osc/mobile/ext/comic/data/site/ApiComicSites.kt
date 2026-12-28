package com.github.tvbox.osc.mobile.ext.comic.data.site

import com.github.tvbox.osc.mobile.ext.comic.data.ComicSource
import com.github.tvbox.osc.mobile.reading.data.site.ReadingSites
import com.github.tvbox.osc.mobile.reading.data.site.SpecialKind

object ApiComicSites {
    fun all(): List<ComicSource> = ReadingSites.all(SpecialKind.Comic).map {
        ComicSource(it.key, it.name, it.api, it.header, TvBoxApiSite.EXT)
    }
}
