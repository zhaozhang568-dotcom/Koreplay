package com.github.tvbox.osc.mobile.data

import com.github.tvbox.osc.bean.SourceBean
import org.junit.Assert.assertEquals
import org.junit.Test

class SpiderApiTest {
    @Test fun remoteApiRemainsRemoteRegardlessOfScriptName() {
        val source = SourceBean().apply { type = 4; key = "py_example" }
        for (url in listOf("https://example.org/config.php?src=test.py&key=123",
            "https://example.org/config.php?src=test.js", "https://example.org/test.py")) {
            source.api = url
            assertEquals("", source.spiderApi)
            assertEquals(url, source.api)
        }
    }

    @Test fun typeThreeKeepsItsOriginalSpiderApi() {
        val source = SourceBean().apply { type = 3 }
        for (api in listOf("https://example.org/test.py", "test.js?version=2", "csp_Example")) {
            source.api = api
            assertEquals(api, source.spiderApi)
        }
    }
}
