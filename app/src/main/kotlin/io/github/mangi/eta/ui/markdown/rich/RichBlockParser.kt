package io.github.mangi.eta.ui.markdown.rich

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 富 Markdown 围栏块解析器：对 JSON 容错、对流式/非法输入安全降级。
 *
 * 预留扩展标记（二期）：`eta-ui`、`eta-doc`。
 */
internal object RichBlockParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun normalizeLanguage(language: String?): String =
        language?.trim()?.lowercase().orEmpty()

    fun isRichJsonFence(language: String?): Boolean = when (normalizeLanguage(language)) {
        "eta-chart", "chart",
        "eta-gallery", "eta-images",
        "eta-task", "eta-status",
        -> true
        else -> false
    }

    fun isMermaidFence(language: String?): Boolean =
        normalizeLanguage(language) == "mermaid"

    fun placeholderLabelFor(language: String?): String = when (normalizeLanguage(language)) {
        "eta-chart", "chart" -> "Chart"
        "eta-gallery", "eta-images" -> "Gallery"
        "eta-task", "eta-status" -> "Task"
        else -> "RichBlock"
    }

    fun parseMermaid(rawBody: String): MermaidBlockSpec {
        val trimmed = rawBody.trim()
        val lines = trimmed.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        var title: String? = null
        var firstDirective: String? = null
        var statementCount = 0

        for (line in lines) {
            if (line.startsWith("%%")) {
                if (title == null && line.contains("title:", ignoreCase = true)) {
                    title = line.substringAfter("title:", "").trim().takeIf { it.isNotEmpty() }
                }
                continue
            }
            if (firstDirective == null) {
                firstDirective = line
            } else {
                statementCount += 1
                if (title == null && line.startsWith("title ", ignoreCase = true)) {
                    title = line.substringAfter("title ", "").trim().takeIf { it.isNotEmpty() }
                }
            }
        }

        val kind = detectMermaidKind(firstDirective.orEmpty())
        val nodeHint = when {
            statementCount > 0 -> statementCount
            lines.isNotEmpty() -> 1
            else -> 0
        }
        return MermaidBlockSpec(
            code = trimmed,
            kind = kind,
            title = title,
            nodeCountHint = nodeHint,
        )
    }

    private fun detectMermaidKind(firstLine: String): MermaidDiagramKind {
        val lower = firstLine.lowercase()
        return when {
            lower.startsWith("flowchart") || lower.startsWith("graph") -> MermaidDiagramKind.Flowchart
            lower.startsWith("sequencediagram") -> MermaidDiagramKind.Sequence
            lower.startsWith("classdiagram") -> MermaidDiagramKind.ClassDiagram
            lower.startsWith("statediagram") -> MermaidDiagramKind.StateDiagram
            lower.startsWith("erdiagram") -> MermaidDiagramKind.ErDiagram
            lower.startsWith("gantt") -> MermaidDiagramKind.Gantt
            lower.startsWith("pie") -> MermaidDiagramKind.Pie
            lower.startsWith("mindmap") -> MermaidDiagramKind.Mindmap
            else -> MermaidDiagramKind.Unknown
        }
    }

    fun parseChart(rawBody: String): ChartBlockSpec? {
        val dto = runCatching { json.decodeFromString<ChartPayloadDto>(rawBody.trim()) }.getOrNull()
            ?: return null
        val kind = when (dto.type?.trim()?.lowercase()) {
            "bar" -> ChartKind.Bar
            "line" -> ChartKind.Line
            "donut", "pie" -> ChartKind.Donut
            else -> when {
                dto.slices.isNotEmpty() -> ChartKind.Donut
                dto.series.isNotEmpty() -> ChartKind.Bar
                else -> return null
            }
        }

        val cleanSeries = dto.series
            .filter { it.values.isNotEmpty() && it.values.all(Float::isFinite) }
            .map { s ->
                ChartSeries(
                    name = s.name.ifBlank { "Series" },
                    values = s.values,
                    colorHex = s.colorHex?.takeIf { it.isNotBlank() },
                )
            }
        val cleanSlices = dto.slices
            .filter { it.label.isNotBlank() && it.value.isFinite() && it.value >= 0f }
            .map { p ->
                ChartDataPoint(
                    label = p.label.trim(),
                    value = p.value,
                    colorHex = p.colorHex?.takeIf { it.isNotBlank() },
                )
            }

        val valid = when (kind) {
            ChartKind.Donut -> cleanSlices.isNotEmpty()
            ChartKind.Bar, ChartKind.Line -> cleanSeries.isNotEmpty()
        }
        if (!valid) return null

        val maxLen = cleanSeries.maxOfOrNull { it.values.size } ?: 0
        val resolvedLabels = if (dto.labels.isNotEmpty()) {
            dto.labels
        } else if (maxLen > 0) {
            List(maxLen) { idx -> "${idx + 1}" }
        } else {
            emptyList()
        }

        return ChartBlockSpec(
            kind = kind,
            title = dto.title?.trim()?.takeIf { it.isNotEmpty() },
            subtitle = dto.subtitle?.trim()?.takeIf { it.isNotEmpty() },
            unit = dto.unit?.trim()?.takeIf { it.isNotEmpty() },
            labels = resolvedLabels,
            series = cleanSeries,
            slices = cleanSlices,
        )
    }

    fun parseImageGrid(rawBody: String): ImageGridSpec? {
        val dto = runCatching { json.decodeFromString<ImageGridPayloadDto>(rawBody.trim()) }.getOrNull()
            ?: return null
        val items = dto.items
            .mapNotNull { item ->
                val url = item.url.trim()
                if (url.isEmpty()) return@mapNotNull null
                ImageGridItemSpec(
                    url = url,
                    caption = item.caption?.trim()?.takeIf { it.isNotEmpty() },
                    aspectRatio = item.aspectRatio?.takeIf { it.isFinite() && it > 0.1f && it < 10f },
                )
            }
            .take(4)
        if (items.isEmpty()) return null
        return ImageGridSpec(
            title = dto.title?.trim()?.takeIf { it.isNotEmpty() },
            items = items,
        )
    }

    fun parseTaskStatus(rawBody: String): TaskStatusSpec? {
        val dto = runCatching { json.decodeFromString<TaskStatusPayloadDto>(rawBody.trim()) }.getOrNull()
            ?: return null
        val title = dto.title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val steps = dto.steps.mapNotNull { step ->
            val stepTitle = step.title?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            TaskStepSpec(
                title = stepTitle,
                detail = step.detail?.trim()?.takeIf { it.isNotEmpty() },
                state = parseTaskState(step.state, fallback = TaskStepState.Pending),
            )
        }
        val status = parseTaskState(dto.status, fallback = TaskStepState.Running)
        val progress = dto.progress?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
        return TaskStatusSpec(
            title = title,
            summary = dto.summary?.trim()?.takeIf { it.isNotEmpty() },
            status = status,
            progress = progress,
            steps = steps,
        )
    }

    private fun parseTaskState(raw: String?, fallback: TaskStepState): TaskStepState =
        when (raw?.trim()?.lowercase()) {
            "pending", "queued", "todo", "waiting" -> TaskStepState.Pending
            "running", "in_progress", "active", "working" -> TaskStepState.Running
            "completed", "done", "success", "succeeded", "finished" -> TaskStepState.Completed
            "failed", "error", "cancelled", "canceled" -> TaskStepState.Failed
            else -> fallback
        }

    @Serializable
    private data class ChartPayloadDto(
        val type: String? = null,
        val title: String? = null,
        val subtitle: String? = null,
        val unit: String? = null,
        val labels: List<String> = emptyList(),
        val series: List<ChartSeriesDto> = emptyList(),
        val slices: List<ChartSliceDto> = emptyList(),
    )

    @Serializable
    private data class ChartSeriesDto(
        val name: String = "",
        val values: List<Float> = emptyList(),
        val colorHex: String? = null,
    )

    @Serializable
    private data class ChartSliceDto(
        val label: String = "",
        val value: Float = 0f,
        val colorHex: String? = null,
    )

    @Serializable
    private data class ImageGridPayloadDto(
        val title: String? = null,
        val items: List<ImageGridItemDto> = emptyList(),
    )

    @Serializable
    private data class ImageGridItemDto(
        val url: String = "",
        val caption: String? = null,
        val aspectRatio: Float? = null,
    )

    @Serializable
    private data class TaskStatusPayloadDto(
        val title: String? = null,
        val summary: String? = null,
        val status: String? = null,
        val progress: Float? = null,
        val steps: List<TaskStepDto> = emptyList(),
    )

    @Serializable
    private data class TaskStepDto(
        val title: String? = null,
        val detail: String? = null,
        val state: String? = null,
    )
}
