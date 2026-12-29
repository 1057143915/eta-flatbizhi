package io.github.mangi.eta.data.provider

import android.content.Context
import io.github.mangi.eta.data.model.Model
import io.github.mangi.eta.data.model.ModelReasoningCapabilities
import io.github.mangi.eta.data.model.ModelSource
import io.github.mangi.eta.data.model.ReasoningEffort
import io.github.mangi.eta.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.eta.data.model.OpenAiEndpointMode
import io.github.mangi.eta.data.model.ProviderSetting
import io.github.mangi.eta.data.repository.ProviderRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Magpie 网关目录 → 按供应商拆成多个 provider 的同步器。
 *
 * 策略（全量模式）：
 * - 网关里出现的**每个**前缀都建一条 provider `magpie-<group>`，不设白名单，
 *   以后网关加了供应商，下一次同步就自动出现；
 * - 只认领 `magpie-` 前缀的行，用户手建的 `mg` 与其它 provider 一概不碰；
 * - provider 的 `isEnabled` 是用户的「隐藏供应商」开关，同步只对**新出现的组**置 1，
 *   已存在组保留用户设置；整组消失时置 0，行与历史模型都不删；
 * - 模型按 modelId 增量合并：新增插入（启用），下线的置 `isEnabled = 0`，不 DELETE。
 *
 * 触发：设置页手动按钮 + 冷启动节流（6 小时），失败静默、按 2/5/15/30 秒退避重试。
 */
internal object MagpieGroupImporter {

    internal const val PREFIX = "magpie-"
    private const val SORT_BASE = 100
    private const val PREFS = "magpie_sync"
    private const val KEY_LAST_ATTEMPT = "last_attempt_at"
    private const val KEY_LAST_PROVIDERS = "last_providers"
    private const val KEY_LAST_ADDED = "last_added"
    private const val KEY_LAST_OFFLINE = "last_offline"
    private const val KEY_LAST_ERROR = "last_error"
    private const val THROTTLE_MS = 6L * 60L * 60L * 1000L
    private val retryDelays = longArrayOf(2_000L, 5_000L, 15_000L, 30_000L)

    data class Summary(
        val at: Long,
        val providers: Int,
        val added: Int,
        val offline: Int,
        val error: String?,
    )

    private val mutex = Mutex()

    /** 手动同步（设置页按钮）：总是真的打一次网关。 */
    suspend fun syncNow(context: Context): Result<Summary> = mutex.withLock {
        val appContext = context.applicationContext
        val providers = ProviderRepository.allProviders()
        val reference = providers.firstOrNull { provider ->
            !provider.id.startsWith(PREFIX) &&
                provider.apiKey.isNotBlank() &&
                (
                    provider.name.equals("mg", ignoreCase = true) ||
                        normalize(provider.baseUrl) == normalize(MagpieGroupCatalog.DEFAULT_BASE_URL)
                    )
        } ?: run {
            val failed = Summary(System.currentTimeMillis(), 0, 0, 0, "missing-mg")
            record(appContext, failed)
            return@withLock Result.failure(IllegalStateException("missing mg provider"))
        }

        val fetched = fetchWithRetry(reference.apiKey, reference.baseUrl)
        if (fetched == null) {
            val failed = Summary(
                at = System.currentTimeMillis(),
                providers = providers.count { it.id.startsWith(PREFIX) },
                added = 0,
                offline = 0,
                error = "fetch-failed",
            )
            record(appContext, failed)
            return@withLock Result.failure(IllegalStateException("magpie fetch failed"))
        }

        val groups = fetched.groupBy(MagpieGroupCatalog::groupOf).toSortedMap()
        val existing = providers.filter { it.id.startsWith(PREFIX) }.associateBy { it.id }
        val desiredIds = groups.keys.mapTo(mutableSetOf(), MagpieGroupCatalog::providerIdFor)
        var added = 0
        var offline = 0

        groups.entries.forEachIndexed { index, entry ->
            val group = entry.key
            val remoteModels = entry.value
            val providerId = MagpieGroupCatalog.providerIdFor(group)
            val current = existing[providerId]
            val merged = mergeModels(current, remoteModels)
            added += merged.added
            offline += merged.offline

            val built = OpenAiCompatibleProviderSetting(
                id = providerId,
                name = "mg·$group",
                baseUrl = reference.baseUrl,
                apiKey = reference.apiKey,
                isEnabled = current?.isEnabled ?: true,
                isBuiltIn = false,
                sortOrder = SORT_BASE + index,
                createdAt = current?.createdAt ?: System.currentTimeMillis(),
                endpointMode = OpenAiEndpointMode.CHAT_COMPLETIONS,
                models = merged.models,
            )
            if (current == null) {
                val created = ProviderRepository.addProvider(built)
                if (created.sortOrder != built.sortOrder) {
                    (created as? OpenAiCompatibleProviderSetting)
                        ?.let { ProviderRepository.updateProvider(it.copy(sortOrder = built.sortOrder)) }
                }
            } else {
                ProviderRepository.updateProvider(built)
                ProviderRepository.applyModelsIncremental(built, merged.models)
            }
        }

        // 网关整组消失：只隐藏，不删行
        existing.values.filter { it.id !in desiredIds }.forEach { stale ->
            val hidden = when (stale) {
                is OpenAiCompatibleProviderSetting -> stale.copy(isEnabled = false)
                else -> null
            }
            if (hidden != null) ProviderRepository.updateProvider(hidden)
        }

        ProviderRepository.repairSelection()

        val summary = Summary(
            at = System.currentTimeMillis(),
            providers = desiredIds.size,
            added = added,
            offline = offline,
            error = null,
        )
        record(appContext, summary)
        Result.success(summary)
    }

    /** 冷启动同步：距上次尝试不足 6 小时直接跳过；失败静默。 */
    suspend fun syncIfDue(context: Context) {
        val prefs = prefs(context.applicationContext)
        val lastAttempt = prefs.getLong(KEY_LAST_ATTEMPT, 0L)
        if (System.currentTimeMillis() - lastAttempt < THROTTLE_MS) return
        runCatching { syncNow(context) }
    }

    /** 最近一次同步结果，供设置页状态行展示。 */
    fun lastSummary(context: Context): Summary? {
        val prefs = prefs(context.applicationContext)
        val at = prefs.getLong(KEY_LAST_ATTEMPT, 0L)
        if (at <= 0L) return null
        return Summary(
            at = at,
            providers = prefs.getInt(KEY_LAST_PROVIDERS, 0),
            added = prefs.getInt(KEY_LAST_ADDED, 0),
            offline = prefs.getInt(KEY_LAST_OFFLINE, 0),
            error = prefs.getString(KEY_LAST_ERROR, null),
        )
    }

    private class Merged(val models: List<Model>, val added: Int, val offline: Int)

    private fun mergeModels(current: ProviderSetting?, remoteModels: List<MagpieModel>): Merged {
        val existingModels = current?.models.orEmpty()
        val existingByModelId = existingModels.associateBy { it.modelId }
        val remoteIds = remoteModels.mapTo(mutableSetOf()) { it.modelId }
        var added = 0

        val merged = remoteModels.mapIndexed { index, remote ->
            val previous = existingByModelId[remote.modelId]
            if (previous == null) {
                added += 1
                Model(
                    id = ProviderRepository.newId(),
                    modelId = remote.modelId,
                    displayName = remote.displayName,
                    ownedBy = remote.ownedBy,
                    isEnabled = true,
                    isBuiltIn = false,
                    sortOrder = index,
                    contextWindow = remote.contextWindow,
                    inputModalities = remote.inputModalities.ifEmpty { listOf(MODALITY_TEXT) },
                    outputModalities = listOf(MODALITY_TEXT),
                    attachment = remote.inputModalities.contains(MODALITY_IMAGE),
                    toolCall = remote.toolCall,
                    reasoning = remote.reasoning,
                    reasoningCapabilities = reasoningCapabilities(remote),
                    source = ModelSource.REMOTE,
                    createdAt = System.currentTimeMillis(),
                )
            } else {
                previous.copy(
                    displayName = remote.displayName,
                    ownedBy = remote.ownedBy,
                    contextWindow = remote.contextWindow,
                    inputModalities = remote.inputModalities.ifEmpty { listOf(MODALITY_TEXT) },
                    attachment = remote.inputModalities.contains(MODALITY_IMAGE),
                    toolCall = remote.toolCall,
                    reasoning = remote.reasoning,
                    reasoningCapabilities = reasoningCapabilities(remote),
                    sortOrder = index,
                )
            }
        }

        // 网关已经下线的模型：保留行、置为禁用，历史会话里的 model_id 仍然可解析
        val offlineModels = existingModels
            .filter { it.modelId !in remoteIds }
            .map { it.copy(isEnabled = false, sortOrder = merged.size + it.sortOrder) }

        return Merged(models = merged + offlineModels, added = added, offline = offlineModels.size)
    }

    /**
     * 把网关的 supported_reasoning_levels 映射成 App 的思考档位能力。
     *
     * 关键：Magpie 的模型 id 带前缀（如 auto/gpt-6.1-sol），匹配不上内置精确目录，
     * 若不落库 capabilities，ReasoningCapabilityResolver 会走兜底（只有 DEFAULT 一档），
     * 表现为输入框的思考强度胶囊点开没有高低档位可选。
     */
    private fun reasoningCapabilities(remote: MagpieModel): ModelReasoningCapabilities? {
        val efforts = remote.reasoningEfforts.mapNotNull(ReasoningEffort::fromWireValue)
        if (efforts.isEmpty()) {
            // 网关没给档位但标了 reasoning=true：至少给出 default + 可关闭两态
            return if (remote.reasoning == true) {
                ModelReasoningCapabilities(defaultEnabled = true, canDisable = true)
            } else {
                null
            }
        }
        val canDisable = ReasoningEffort.OFF in efforts
        val supported = efforts.filter { it != ReasoningEffort.OFF && it != ReasoningEffort.DEFAULT }
        return ModelReasoningCapabilities(
            supportedEfforts = supported,
            defaultEffort = ReasoningEffort.MEDIUM.takeIf { ReasoningEffort.MEDIUM in supported }
                ?: supported.firstOrNull(),
            canDisable = canDisable,
            defaultEnabled = true,
        )
    }

    private suspend fun fetchWithRetry(apiKey: String, baseUrl: String): List<MagpieModel>? {
        var attempt = 0
        while (true) {
            val result = MagpieGroupCatalog.fetchModels(apiKey, baseUrl)
            result.getOrNull()?.let { return it }
            if (attempt >= retryDelays.size) return null
            delay(retryDelays[attempt])
            attempt += 1
        }
    }

    private fun record(context: Context, summary: Summary) {
        prefs(context).edit()
            .putLong(KEY_LAST_ATTEMPT, summary.at)
            .putInt(KEY_LAST_PROVIDERS, summary.providers)
            .putInt(KEY_LAST_ADDED, summary.added)
            .putInt(KEY_LAST_OFFLINE, summary.offline)
            .putString(KEY_LAST_ERROR, summary.error)
            .apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun normalize(url: String): String = url.trim().trimEnd('/').lowercase()

    private const val MODALITY_TEXT = "text"
    private const val MODALITY_IMAGE = "image"
}
