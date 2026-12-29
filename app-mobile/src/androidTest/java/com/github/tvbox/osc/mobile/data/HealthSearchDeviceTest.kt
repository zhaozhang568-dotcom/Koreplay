package com.github.tvbox.osc.mobile.data

import androidx.test.platform.app.InstrumentationRegistry
import com.github.tvbox.osc.api.ApiConfig
import com.github.tvbox.osc.bean.SourceBean
import com.github.tvbox.osc.util.HawkConfig
import com.orhanobut.hawk.Hawk
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthSearchDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun loopbackSearchHealthAndReplacement() {
        val table = "mobileSourceHealthTable"
        val history = Hawk.get<ArrayList<String>>(HawkConfig.SEARCH_HISTORY)
        val health = Hawk.get<String>(table)
        val config = ApiConfig.get()
        val field = ApiConfig::class.java.getDeclaredField("sourceBeanList").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val sources = field.get(config) as MutableMap<String, SourceBean>
        val key = "test_${System.nanoTime()}"
        val server = ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))
        val vm = SearchViewModel()
        fun search(word: String) {
            instrumentation.runOnMainSync { vm.search(word, key) }
        }
        fun done() = runBlocking {
            withTimeout(12000) { vm.state.first { !it.searching } }
        }
        fun rate() = JSONObject(Hawk.get<String>(table)).getJSONObject(key).getDouble("sr")
        try {
            sources[key] = SourceBean().apply {
                setKey(key)
                setName("Loopback")
                setSearchable(1)
                setType(1)
                setApi("http://127.0.0.1:${server.localPort}/")
            }
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    socket.use {
                        runCatching {
                            val reader = it.getInputStream().bufferedReader()
                            val request = reader.readLine() ?: return@runCatching
                            while (!reader.readLine().isNullOrEmpty()) Unit
                            val status = if ("wd=error" in request) "503 Error" else "200 OK"
                            val body = when {
                                "wd=bad" in request -> "invalid"
                                "wd=missing" in request -> "{}"
                                "wd=empty" in request -> """{"list":[]}"""
                                "wd=bulk" in request -> (1..1500).joinToString(",", """{"list":[""", "]}") { n ->
                                    """{"vod_id":"$n","vod_name":"bulk$n"}"""
                                }
                                else -> """{"list":[{"vod_id":"1","vod_name":"fresh"}]}"""
                            }
                            it.getOutputStream().write(("HTTP/1.1 $status\r\nContent-Type: application/json\r\n" +
                                "Content-Length: ${body.length}\r\nConnection: close\r\n\r\n$body").toByteArray())
                        }
                    }
                }
            }
            for (word in listOf("error", "bad", "missing")) {
                search(word)
                assertTrue(done().aggregated.isEmpty())
                assertEquals(0.0, rate(), 0.0001)
            }
            search("empty")
            assertTrue(done().aggregated.isEmpty())
            assertEquals(0.2, rate(), 0.0001)
            search("bulk")
            assertEquals(1500, done().aggregated.size)
            search("bulk")
            runBlocking { withTimeout(12000) { vm.state.first { it.results[key]?.items?.size == 1500 } } }
            search("fresh")
            assertEquals("fresh", done().aggregated.single().name)
            Thread.sleep(500)
            assertEquals("fresh", vm.state.value.aggregatedGroups.single().representative.name)
            instrumentation.runOnMainSync { vm.clearInput() }
            assertTrue(vm.state.value.aggregated.isEmpty())
        } finally {
            instrumentation.runOnMainSync { vm.reset() }
            sources.remove(key)
            server.close()
            if (history == null) Hawk.delete(HawkConfig.SEARCH_HISTORY) else Hawk.put(HawkConfig.SEARCH_HISTORY, history)
            if (health == null) Hawk.delete(table) else Hawk.put(table, health)
        }
    }
}
