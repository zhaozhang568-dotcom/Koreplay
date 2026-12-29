package com.github.tvbox.osc.api

import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ApiConfigSiteCategoryTest {
    private fun site(block: JsonObject.() -> Unit) = JsonObject().apply(block)

    @Test fun standardCategoryWinsOverChineseTypeKey() {
        val json = site {
            addProperty("category", "短剧")
            addProperty("类型", "电影")
        }
        assertEquals("短剧", ApiConfig.parseSiteCategory(json))
    }

    @Test fun chineseTypeKeyIsUsedWhenCategoryIsMissingOrBlank() {
        assertEquals("短剧", ApiConfig.parseSiteCategory(site { addProperty("类型", "短剧") }))
        assertEquals("短剧", ApiConfig.parseSiteCategory(site {
            addProperty("category", " ")
            addProperty("类型", "短剧")
        }))
    }

    @Test fun missingOrBlankKeysProduceEmptyCategory() {
        assertEquals("", ApiConfig.parseSiteCategory(site {}))
        assertEquals("", ApiConfig.parseSiteCategory(site {
            addProperty("category", "")
            addProperty("类型", " ")
        }))
    }
}
