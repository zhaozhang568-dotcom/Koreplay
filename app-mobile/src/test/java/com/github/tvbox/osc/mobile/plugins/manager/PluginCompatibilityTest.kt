package com.github.tvbox.osc.mobile.plugins.manager

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PluginCompatibilityTest {
    private fun symbols(vararg values: String): String {
        val bytes = ByteArrayOutputStream()
        GZIPOutputStream(bytes).use { it.write(values.joinToString("\n").toByteArray()) }
        return Base64.getEncoder().encodeToString(bytes.toByteArray())
    }

    private fun plugin() = JSONObject().put("schema", 2).put("pluginId", "python").put("pluginVersion", "1.0.0")
        .put("builtWithHostVersion", 10).put("compatibility", JSONObject()
            .put("hostApiMin", 1).put("hostApiMax", 1).put("pluginApi", 1).put("keyId", "a".repeat(64))
            .put("exports", symbols("eval()V")).put("imports", JSONObject().put("host", symbols("request()V")))
            .put("resources", symbols("string/title=0x7f010001")))

    private fun catalog() = JSONObject().put("versionCode", 900).put("plugins", org.json.JSONArray())
        .put("pluginSystem", JSONObject().put("schema", 2).put("hostApi", 1).put("keyId", "a".repeat(64))
            .put("apis", JSONObject().put("python", 1)).put("exports", symbols("request()V"))
            .put("imports", JSONObject().put("python", symbols("eval()V")))
            .put("resources", symbols("string/title=0x7f010001")))

    @Test fun differentHostBuildAndCatalogStillLoadInstalledPlugin() {
        PluginCompatibility.check(plugin(), catalog())
    }

    @Test fun oldUiAndExtensionAcceptAddedInterfacesButRejectRemovedOnes() {
        val type = "C|LExample;|17|Ljava/lang/Object;|"
        val required = symbols(type + "LA;")
        val expanded = symbols(type + "LA;,LB;")
        val ui = plugin().put("pluginId", "ui")
        ui.getJSONObject("compatibility").put("exports", expanded).getJSONObject("imports").put("host", required)
        val host = catalog()
        host.getJSONObject("pluginSystem").getJSONObject("apis").put("ui", 1)
        host.getJSONObject("pluginSystem").put("exports", expanded)
        PluginCompatibility.check(ui, host)
        val extension = plugin().put("pluginId", "zhuiju")
        extension.getJSONObject("compatibility").getJSONObject("imports").put("ui", required)
        PluginCompatibility.checkPair(extension, ui)
        ui.getJSONObject("compatibility").put("exports", symbols(type + "LB;"))
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.checkPair(extension, ui) }
    }

    @Test fun addingHostMethodsAndResourcesIsCompatible() {
        val host = catalog()
        host.getJSONObject("pluginSystem").put("exports", symbols("request()V", "newSetting()V"))
            .put("resources", symbols("string/title=0x7f010001", "string/new_setting=0x7f010002"))
        PluginCompatibility.check(plugin(), host)
    }

    @Test fun missingRequiredHostMethodIsRejected() {
        val host = catalog()
        host.getJSONObject("pluginSystem").put("exports", symbols("different()V"))
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.check(plugin(), host) }
    }

    @Test fun missingRequiredPluginMethodIsRejected() {
        val candidate = plugin()
        candidate.getJSONObject("compatibility").put("exports", symbols("different()V"))
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.check(candidate, catalog()) }
    }

    @Test fun changedResourceIdIsRejected() {
        val host = catalog()
        host.getJSONObject("pluginSystem").put("resources", symbols("string/title=0x7f010002"))
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.check(plugin(), host) }
    }

    @Test fun incompatibleHostApiPluginApiAndKeyAreRejected() {
        listOf("hostApi" to 2, "apis" to JSONObject().put("python", 2), "keyId" to "b".repeat(64)).forEach { (key, value) ->
            val host = catalog()
            host.getJSONObject("pluginSystem").put(key, value)
            assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.check(plugin(), host) }
        }
    }

    @Test fun independentlyUpdatedPluginIsCompatibleWithExistingConsumer() {
        val consumer = JSONObject().put("pluginId", "ui").put("compatibility", JSONObject()
            .put("imports", JSONObject().put("python", symbols("eval()V"))))
        val provider = plugin()
        PluginCompatibility.checkPair(consumer, provider)
        provider.put("pluginVersion", "1.0.1").put("builtWithHostVersion", 999)
        PluginCompatibility.checkPair(consumer, provider)
        provider.getJSONObject("compatibility").put("exports", symbols("different()V"))
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.checkPair(consumer, provider) }
    }

    @Test fun absentOptionalRuntimeDoesNotBlockUi() {
        val candidate = plugin()
        candidate.getJSONObject("compatibility").getJSONObject("imports").put("node", symbols("nodeStart()V"))
        PluginCompatibility.check(candidate, catalog())
    }

    @Test fun legacyBuildLockedFormatRequiresMigration() {
        assertThrows(IllegalArgumentException::class.java) { PluginCompatibility.check(plugin().put("schema", 1), catalog()) }
    }

    @Test fun onlyTheSameSignedInputsCanReuseContractChecks() {
        val plugins = linkedMapOf("ui" to "first", "python" to "second")
        fun fingerprint(host: String = "host", abi: String = "arm64-v8a", files: Map<String, String> = plugins) =
            PluginCompatibility.contractFingerprint(host, abi, files)
        val expected = fingerprint()
        assertEquals(expected, fingerprint(files = plugins.entries.reversed().associate { it.toPair() }))
        assertNotEquals(expected, fingerprint(host = "updated"))
        assertNotEquals(expected, fingerprint(abi = "armeabi-v7a"))
        assertNotEquals(expected, fingerprint(files = plugins + ("ui" to "replacement")))
        assertNotEquals(expected, fingerprint(files = plugins - "ui"))
        assertNotEquals(expected, fingerprint(files = plugins + ("extra" to "third")))
    }

    @Test fun batchChecksRejectOnlyAffectedPluginsAndRespectOptionalProviders() {
        val host = catalog()
        host.getJSONObject("pluginSystem").getJSONObject("apis").put("ui", 1)
        val consumer = plugin().put("pluginId", "ui")
        val provider = plugin()
        val candidates = linkedMapOf("ui" to consumer, "python" to provider)
        val imports = consumer.getJSONObject("compatibility").getJSONObject("imports")
        imports.put("python", symbols("eval()V"))
        assertEquals(emptyMap<String, String>(), PluginCompatibility.checkInstalled(candidates, host))
        imports.put("python", symbols("unavailable()V"))
        assertEquals(setOf("ui"), PluginCompatibility.checkInstalled(candidates, host).keys)
        provider.put("schema", 1)
        assertEquals(setOf("python"), PluginCompatibility.checkInstalled(candidates, host).keys)
        assertEquals(emptyMap<String, String>(), PluginCompatibility.checkInstalled(mapOf("ui" to consumer), host))
    }
}
