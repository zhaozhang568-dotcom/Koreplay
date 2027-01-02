package com.github.tvbox.osc.mobile

import com.thegrizzlylabs.sardineandroid.Sardine
import com.thegrizzlylabs.sardineandroid.impl.OkHttpSardine
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class WebDavHostTest {
    @Test fun listParsesPropertiesAndExplicitStatusWithHostOkHttp() {
        // A status inside propstat alone does not exercise DavResource's status line parser.
        val xml = """
            <D:multistatus xmlns:D="DAV:">
              <D:response>
                <D:href>/dir/movie.mp4</D:href>
                <D:propstat>
                  <D:prop><D:resourcetype/><D:getcontentlength>1234</D:getcontentlength></D:prop>
                  <D:status>HTTP/1.1 200 OK</D:status>
                </D:propstat>
              </D:response>
              <D:response>
                <D:href>/dir/missing.mp4</D:href>
                <D:status>HTTP/1.1 404 Not Found</D:status>
              </D:response>
            </D:multistatus>
        """.trimIndent()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("PROPFIND", request.method())
            assertEquals("1", request.header("Depth"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(207).message("Multi-Status")
                .body(ResponseBody.create(MediaType.parse("application/xml"), xml)).build()
        }.build()
        val dav: Sardine = OkHttpSardine(client)
        dav.setCredentials("user", "test")
        val entries = dav.list("https://example.invalid/dir/", 1)
        assertEquals(2, entries.size)
        assertEquals("movie.mp4", entries[0].name)
        assertEquals(1234L, entries[0].contentLength.toLong())
        assertEquals(404, entries[1].statusCode)
    }
}
