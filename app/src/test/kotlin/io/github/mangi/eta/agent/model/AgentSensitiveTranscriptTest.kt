package io.github.mangi.eta.agent.model

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentSensitiveTranscriptTest {
    @Test
    fun memoryToolArgumentsAndResultsAreAlwaysSensitive() {
        assertTrue(AgentSensitiveToolPolicy.isSensitive("memory_get"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("memory_write"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_coloros_memories"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_notification_history"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("recent_app_activity"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("get_health_summary"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_personal_orders"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("search_bills"))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("mcp_server_search_deadbeef"))
    }

    @Test
    fun sensitiveToolArgumentsAndResultAreRemovedTogether() {
        val callId = "call_sensitive"
        val messages = JSONArray()
            .put(
                JSONObject()
                    .put("role", "assistant")
                    .put("content", JSONObject.NULL)
                    .put(
                        "tool_calls",
                        JSONArray().put(
                            JSONObject()
                                .put("id", callId)
                                .put("type", "function")
                                .put(
                                    "function",
                                    JSONObject()
                                        .put("name", "set_setting")
                                        .put(
                                            "arguments",
                                            """{"namespace":"global","key":"demo","value":"敏感值"}""",
                                        ),
                                ),
                        ),
                    ),
            )
            .put(
                JSONObject()
                    .put("role", "tool")
                    .put("tool_call_id", callId)
                    .put("content", """{"ok":true,"password":"secret-value"}"""),
            )

        val encoded = AgentConversationCodec.transcript(
            messages = messages,
            startIndex = 0,
            sensitiveToolCallIds = setOf(callId),
        ).joinToString { it.content + it.toolCallsJson }

        assertFalse(encoded.contains("敏感值"))
        assertFalse(encoded.contains("secret-value"))
        assertTrue(encoded.contains("redacted"))
        assertTrue(encoded.contains("未写入持久会话"))
    }

    @Test
    fun consolidatedToolsApplySensitivityPerActionAndRedactInTranscript() {
        assertTrue(AgentSensitiveToolPolicy.isSensitive("read_credentials", """{"kind":"sms_code"}"""))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("read_credentials", """{}"""))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("personal_search", """{"source":"messages","query":"账单"}"""))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("device_info", """{"target":"setting","namespace":"secure","key":"k"}"""))
        assertTrue(AgentSensitiveToolPolicy.isSensitive("device_info", """{}"""))
        assertFalse(AgentSensitiveToolPolicy.isSensitive("device_info", """{"target":"status"}"""))

        val messages = JSONArray()
            .put(
                JSONObject()
                    .put("role", "assistant")
                    .put("content", JSONObject.NULL)
                    .put(
                        "tool_calls",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("id", "c_cred")
                                    .put("type", "function")
                                    .put(
                                        "function",
                                        JSONObject()
                                            .put("name", "read_credentials")
                                            .put("arguments", """{"kind":"wifi"}"""),
                                    ),
                            )
                            .put(
                                JSONObject()
                                    .put("id", "c_setting")
                                    .put("type", "function")
                                    .put(
                                        "function",
                                        JSONObject()
                                            .put("name", "device_info")
                                            .put("arguments", """{"target":"setting","namespace":"global","key":"token_key"}"""),
                                    ),
                            )
                            .put(
                                JSONObject()
                                    .put("id", "c_status")
                                    .put("type", "function")
                                    .put(
                                        "function",
                                        JSONObject()
                                            .put("name", "device_info")
                                            .put("arguments", """{"target":"status"}"""),
                                    ),
                            ),
                    ),
            )
            .put(
                JSONObject()
                    .put("role", "tool")
                    .put("tool_call_id", "c_cred")
                    .put("content", """{"ok":true,"psk":"wifi-super-secret"}"""),
            )
            .put(
                JSONObject()
                    .put("role", "tool")
                    .put("tool_call_id", "c_setting")
                    .put("content", """{"ok":true,"value":"setting-secret-value"}"""),
            )
            .put(
                JSONObject()
                    .put("role", "tool")
                    .put("tool_call_id", "c_status")
                    .put("content", """{"ok":true,"battery":88}"""),
            )

        val encoded = AgentConversationCodec.transcript(
            messages = messages,
            startIndex = 0,
        ).joinToString("\n") { it.content + it.toolCallsJson }

        assertFalse(encoded.contains("wifi-super-secret"))
        assertFalse(encoded.contains("setting-secret-value"))
        assertFalse(encoded.contains("token_key"))
        assertTrue(encoded.contains("battery"))
        assertTrue(encoded.contains("88"))
    }
}
