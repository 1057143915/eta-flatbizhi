package io.github.mangi.eta.data.provider

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** 网关 `/v1/models` 里一个模型的最小可用信息。 */
internal data class MagpieModel(
    val modelId: String,
    val displayName: String,
    val ownedBy: String?,
    val contextWindow: Int?,
    val inputModalities: List<String>,
    val reasoning: Boolean?,
    val toolCall: Boolean?,
    /** 网关 supported_reasoning_levels 里的 effort 值（none/low/medium/high/xhigh/max）。 */
    val reasoningEfforts: List<String>,
)

/**
 * Magpie 网关目录读取与分组。
 *
 * 网关是 OpenAI 兼容形态：`GET <baseUrl>/models`，返回 `{ "data": [ { "id": "auto/gpt-5.6-luna", ... } ] }`。
 * 模型 id 的第一段就是供应商前缀，因此「按供应商拆 provider」= 按 id 前缀分组。
 *
 * 这里只负责拉取与解析，落库在 [MagpieGroupImporter] 里做，方便单测。
 */
internal object MagpieGroupCatalog {

    /** 本机 Magpie 网关的默认根地址。 */
    const val DEFAULT_BASE_URL = "http://127.0.0.1:3425/v1"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    /** 拉取整份目录；失败用 [Result.failure] 返回，调用侧决定重试与降级。 */
    suspend fun fetchModels(apiKey: String, baseUrl: String): Result<List<MagpieModel>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = baseUrl.trimEnd('/') + "/models"
                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $apiKey")
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        error("magpie models HTTP ${response.code}")
                    }
                    parseModels(response.body.string())
                }
            }
        }

    /** 解析目录 JSON；结构不认识或字段缺失时逐条跳过，不整体失败。 */
    fun parseModels(body: String): List<MagpieModel> {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return emptyList()
        val array = (root["data"] as? JsonArray) ?: (root["models"] as? JsonArray) ?: JsonArray(emptyList())
        return array.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val id = obj.string("id")?.trim().orEmpty()
            if (id.isEmpty()) return@mapNotNull null
            MagpieModel(
                modelId = id,
                displayName = obj.string("display_name")?.takeIf { it.isNotBlank() } ?: id,
                ownedBy = obj.string("owned_by")?.takeIf { it.isNotBlank() },
                contextWindow = obj.int("context_window")
                    ?: obj.int("context_length")
                    ?: obj.int("max_input_tokens"),
                inputModalities = obj.stringList("modalities", "input"),
                reasoning = obj.bool("reasoning"),
                toolCall = obj.bool("tool_call"),
                reasoningEfforts = obj.reasoningEfforts(),
            )
        }
    }

    /** 供应商分组键：模型 id 的第一段，没有前缀时退回 `owned_by`。 */
    fun groupOf(model: MagpieModel): String {
        val prefix = model.modelId.substringBefore('/', missingDelimiterValue = "")
        if (prefix.isNotBlank()) return prefix
        return model.ownedBy?.takeIf { it.isNotBlank() } ?: "default"
    }

    /** provider id 规范：`magpie-<group>`，只保留 `a-z0-9._-`。 */
    fun providerIdFor(group: String): String {
        val normalized = group.lowercase()
            .map { ch -> if (ch.isLetterOrDigit() && ch.code < 128 || ch == '.' || ch == '_' || ch == '-') ch else '-' }
            .joinToString("")
            .trim('-')
            .ifBlank { "group" }
        return "magpie-$normalized"
    }

    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.intOrNull

    private fun JsonObject.bool(key: String): Boolean? = this[key]?.jsonPrimitive?.booleanOrNull

    private fun JsonObject.stringList(parent: String, child: String): List<String> {
        val nested = this[parent] as? JsonObject ?: return emptyList()
        val array = nested[child] as? JsonArray ?: return emptyList()
        return runCatching { array.mapNotNull { it.jsonPrimitive.contentOrNull } }
            .getOrDefault(emptyList())
    }

    /** 解析 supported_reasoning_levels[].effort；兼容直接是字符串数组的形态。 */
    private fun JsonObject.reasoningEfforts(): List<String> {
        val array = (this["supported_reasoning_levels"] as? JsonArray)
            ?: (this["reasoning_levels"] as? JsonArray)
            ?: return emptyList()
        return runCatching {
            array.mapNotNull { element ->
                when (element) {
                    is JsonObject -> element.string("effort")
                    else -> element.jsonPrimitive.contentOrNull
                }
            }
        }.getOrDefault(emptyList())
    }
}
