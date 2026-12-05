package io.github.mangi.eta.agent.plugin.runtime

import io.github.mangi.eta.agent.plugin.model.PluginManifest
import io.github.mangi.eta.agent.plugin.model.PluginPermission
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PluginHostBridgeTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun manifest(perms: Set<PluginPermission>) = PluginManifest(
        schemaVersion = 1,
        id = "com.eta.test.bridge",
        name = "BridgeTest",
        description = "",
        version = "1.0.0",
        author = "Test",
        entry = "main.js",
        permissions = perms,
    )

    @Test
    fun enforcesStorageAndFsPermissionsAndSandboxing() {
        val dir = tempFolder.newFolder("plugin_dir")
        val storage = File(tempFolder.root, "storage.json")

        val noPermBridge = PluginHostBridge(manifest(emptySet()), dir, storage, httpClient = OkHttpClient())
        val denied = JSONObject(noPermBridge.call("storage.set", JSONArray(listOf("k", "v")).toString()))
        assertFalse(denied.getBoolean("ok"))

        val bridge = PluginHostBridge(
            manifest(setOf(PluginPermission.STORAGE, PluginPermission.FS, PluginPermission.TOOLS_REGISTER)),
            dir,
            storage,
            httpClient = OkHttpClient(),
        )
        val setOk = JSONObject(bridge.call("storage.set", JSONArray(listOf("count", 3)).toString()))
        assertTrue(setOk.getBoolean("ok"))
        val getOk = JSONObject(bridge.call("storage.get", JSONArray(listOf("count")).toString()))
        assertEquals(3, getOk.getInt("value"))

        val writeOk = JSONObject(bridge.call("fs.write", JSONArray(listOf("notes/a.txt", "hello")).toString()))
        assertTrue(writeOk.getBoolean("ok"))
        val readOk = JSONObject(bridge.call("fs.read", JSONArray(listOf("notes/a.txt")).toString()))
        assertEquals("hello", readOk.getString("value"))

        val escape = JSONObject(bridge.call("fs.read", JSONArray(listOf("../escape.txt")).toString()))
        assertFalse(escape.getBoolean("ok"))

        val regTool = JSONObject(
            bridge.call(
                "tools.register",
                JSONArray().put(JSONObject().put("name", "my_tool").put("description", "desc")).toString(),
            ),
        )
        assertTrue(regTool.getBoolean("ok"))
        assertEquals(1, bridge.registeredTools().size)
    }

    @Test
    fun separatesPublicAndLocalNetworkPermissions() {
        assertTrue(PluginHostBridge.isLocalOrPrivateHost("127.0.0.1"))
        assertTrue(PluginHostBridge.isLocalOrPrivateHost("localhost"))
        assertTrue(PluginHostBridge.isLocalOrPrivateHost("192.168.1.10"))
        assertTrue(PluginHostBridge.isLocalOrPrivateHost("10.0.0.5"))
        assertFalse(PluginHostBridge.isLocalOrPrivateHost("8.8.8.8"))

        val dir = tempFolder.newFolder("net_dir")
        val storage = File(tempFolder.root, "net_storage.json")
        val publicOnlyBridge = PluginHostBridge(
            manifest(setOf(PluginPermission.NETWORK)),
            dir,
            storage,
            httpClient = OkHttpClient(),
        )
        val localBlocked = JSONObject(
            publicOnlyBridge.call(
                "http.request",
                JSONArray().put(JSONObject().put("url", "http://127.0.0.1:9999/test")).toString(),
            ),
        )
        assertFalse(localBlocked.getBoolean("ok"))
        assertTrue(localBlocked.getString("error").contains("network.local"))
    }
}
