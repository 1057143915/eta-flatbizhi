package io.github.mangi.eta.ui.markdown.rich

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * 富 Markdown 围栏块解析器：对 JSON 容错、对流式/非法输入安全降级。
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
        "eta-ui", "eta-form",
        "eta-doc", "eta-writing", "eta-document",
        -> true
        else -> false
    }

    fun isMermaidFence(language: String?): Boolean =
        normalizeLanguage(language) == "mermaid"

    fun placeholderLabelFor(language: String?): String = when (normalizeLanguage(language)) {
        "eta-chart", "chart" -> "Chart"
        "eta-gallery", "eta-images" -> "Gallery"
        "eta-task", "eta-status" -> "Task"
        "eta-ui", "eta-form" -> "Form"
        "eta-doc", "eta-writing", "eta-document" -> "Document"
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
        val rawSlices = if (dto.slices.isNotEmpty()) dto.slices else dto.data
        val seriesScalarSlices = dto.series.mapNotNull { s ->
            val label = s.name.trim()
            val scalar = (s.data as? JsonPrimitive)?.contentOrNull?.toFloatOrNull()
            if (label.isEmpty() || scalar == null || !scalar.isFinite() || scalar < 0f) return@mapNotNull null
            ChartDataPoint(
                label = label,
                value = scalar,
                colorHex = (s.colorHex ?: s.color)?.takeIf { it.isNotBlank() },
            )
        }
        val kind = when (dto.type?.trim()?.lowercase()) {
            "bar" -> ChartKind.Bar
            "line" -> ChartKind.Line
            "donut", "pie" -> ChartKind.Donut
            else -> when {
                rawSlices.isNotEmpty() || seriesScalarSlices.isNotEmpty() -> ChartKind.Donut
                dto.series.isNotEmpty() -> ChartKind.Bar
                else -> return null
            }
        }

        val cleanSeries = dto.series
            .mapNotNull { s ->
                val arrayData = (s.data as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.toFloatOrNull() }
                    .orEmpty()
                val resolvedValues = if (s.values.isNotEmpty()) s.values else arrayData
                if (resolvedValues.isEmpty() || !resolvedValues.all(Float::isFinite)) return@mapNotNull null
                val resolvedColor = (s.colorHex ?: s.color)?.takeIf { it.isNotBlank() }
                ChartSeries(
                    name = s.name.ifBlank { "Series" },
                    values = resolvedValues,
                    colorHex = resolvedColor,
                )
            }
        val cleanSlices = if (rawSlices.isNotEmpty()) {
            rawSlices.mapNotNull { p ->
                val resolvedLabel = p.label.ifBlank { p.name }.trim()
                val resolvedValue = p.value ?: p.data
                if (resolvedLabel.isEmpty() || resolvedValue == null || !resolvedValue.isFinite() || resolvedValue < 0f) {
                    return@mapNotNull null
                }
                val resolvedColor = (p.colorHex ?: p.color)?.takeIf { it.isNotBlank() }
                ChartDataPoint(
                    label = resolvedLabel,
                    value = resolvedValue,
                    colorHex = resolvedColor,
                )
            }
        } else {
            seriesScalarSlices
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
        val trimmed = rawBody.trim()
        val (title, rawItems) = if (trimmed.startsWith("[")) {
            val arrayItems = runCatching { json.decodeFromString<List<ImageGridItemDto>>(trimmed) }.getOrNull()
                ?: return null
            null to arrayItems
        } else {
            val dto = runCatching { json.decodeFromString<ImageGridPayloadDto>(trimmed) }.getOrNull()
                ?: return null
            dto.title to dto.items
        }
        val items = rawItems
            .mapNotNull { item ->
                val url = listOf(item.url, item.src, item.path)
                    .firstOrNull { it.isNotBlank() }
                    ?.trim()
                    .orEmpty()
                if (url.isEmpty()) return@mapNotNull null
                val caption = (item.caption ?: item.alt ?: item.title)
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                ImageGridItemSpec(
                    url = url,
                    caption = caption,
                    aspectRatio = item.aspectRatio?.takeIf { it.isFinite() && it > 0.1f && it < 10f },
                )
            }
            .take(4)
        if (items.isEmpty()) return null
        return ImageGridSpec(
            title = title?.trim()?.takeIf { it.isNotEmpty() },
            items = items,
        )
    }

    fun parseTaskStatus(rawBody: String): TaskStatusSpec? {
        val dto = runCatching { json.decodeFromString<TaskStatusPayloadDto>(rawBody.trim()) }.getOrNull()
            ?: return null
        val title = dto.title?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val steps = dto.steps.mapNotNull { step ->
            val stepTitle = (step.title ?: step.name ?: step.label)?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val stepDetail = (step.detail ?: step.description)?.trim()?.takeIf { it.isNotEmpty() }
            TaskStepSpec(
                title = stepTitle,
                detail = stepDetail,
                state = parseTaskState(step.state ?: step.status, fallback = TaskStepState.Pending),
            )
        }
        val status = parseTaskState(dto.status, fallback = TaskStepState.Running)
        val progress = dto.progress
            ?.takeIf { it.isFinite() }
            ?.let { if (it > 1f && it <= 100f) it / 100f else it }
            ?.coerceIn(0f, 1f)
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

    fun parseInteractiveUi(rawBody: String): InteractiveUiSpec? {
        val dto = runCatching { json.decodeFromString<InteractiveUiPayloadDto>(rawBody.trim()) }.getOrNull()
            ?: return null
        val controls = dto.controls.mapIndexedNotNull { index, item ->
            val kind = parseUiControlKind(item.kind ?: item.type) ?: return@mapIndexedNotNull null
            val label = item.label?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapIndexedNotNull null
            val id = item.id?.trim()?.takeIf { it.isNotEmpty() } ?: "field_${index + 1}"
            val options = parseUiOptions(item.options)
            when (kind) {
                UiControlKind.Radio, UiControlKind.Checkbox, UiControlKind.Segmented ->
                    if (options.isEmpty()) return@mapIndexedNotNull null
                UiControlKind.Slider, UiControlKind.TextInput -> Unit
            }
            val safeMin = item.min.takeIf { it.isFinite() } ?: 0f
            val safeMax = item.max.takeIf { it.isFinite() && it > safeMin } ?: (safeMin + 100f)
            val safeStep = item.step.takeIf { it.isFinite() && it > 0f } ?: 1f
            UiControlSpec(
                id = id,
                kind = kind,
                label = label,
                description = item.description?.trim()?.takeIf { it.isNotEmpty() },
                required = item.required,
                options = options,
                defaultValue = item.defaultValue?.trim()?.takeIf { it.isNotEmpty() },
                defaultValues = item.defaultValues.map { it.trim() }.filter { it.isNotEmpty() },
                min = safeMin,
                max = safeMax,
                step = safeStep,
                unit = item.unit?.trim()?.takeIf { it.isNotEmpty() },
                placeholder = item.placeholder?.trim()?.takeIf { it.isNotEmpty() },
                multiline = item.multiline,
            )
        }
        if (controls.isEmpty()) return null
        return InteractiveUiSpec(
            id = dto.id?.trim()?.takeIf { it.isNotEmpty() },
            title = dto.title?.trim()?.takeIf { it.isNotEmpty() },
            description = dto.description?.trim()?.takeIf { it.isNotEmpty() },
            submitLabel = dto.submitLabel?.trim()?.takeIf { it.isNotEmpty() },
            controls = controls,
        )
    }

    private fun parseUiControlKind(raw: String?): UiControlKind? =
        when (raw?.trim()?.lowercase()) {
            "radio", "single", "single_select", "select" -> UiControlKind.Radio
            "checkbox", "multi", "multi_select", "multiselect" -> UiControlKind.Checkbox
            "segmented", "segment", "toggle", "tabs" -> UiControlKind.Segmented
            "slider", "range", "number" -> UiControlKind.Slider
            "input", "text", "text_input", "textinput", "textarea" -> UiControlKind.TextInput
            else -> null
        }

    private fun parseUiOptions(raw: JsonElement?): List<UiOptionSpec> {
        val array = raw as? JsonArray ?: return emptyList()
        return array.mapNotNull { elem ->
            when (elem) {
                is JsonPrimitive -> {
                    val text = elem.contentOrNull?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                    UiOptionSpec(value = text, label = text)
                }
                is JsonObject -> {
                    val label = (elem["label"] as? JsonPrimitive)?.contentOrNull?.trim()
                    val value = (elem["value"] as? JsonPrimitive)?.contentOrNull?.trim()
                    val resolvedLabel = label?.takeIf { it.isNotEmpty() }
                        ?: value?.takeIf { it.isNotEmpty() }
                        ?: return@mapNotNull null
                    val resolvedValue = value?.takeIf { it.isNotEmpty() } ?: resolvedLabel
                    val desc = (elem["description"] as? JsonPrimitive)?.contentOrNull?.trim()
                        ?.takeIf { it.isNotEmpty() }
                    UiOptionSpec(value = resolvedValue, label = resolvedLabel, description = desc)
                }
                else -> null
            }
        }
    }

    fun parseDocumentBlock(rawBody: String): DocumentBlockSpec? {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) return null

        val dto = runCatching { json.decodeFromString<DocumentPayloadDto>(trimmed) }.getOrNull()
        if (dto != null) {
            val content = (dto.content ?: dto.body)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            val title = dto.title?.trim()?.takeIf { it.isNotEmpty() }
                ?: extractFirstHeading(content)
                ?: "Untitled"
            return DocumentBlockSpec(
                id = dto.id?.trim()?.takeIf { it.isNotEmpty() },
                title = title,
                kind = parseDocumentKind(dto.kind ?: dto.type),
                content = content,
                summary = dto.summary?.trim()?.takeIf { it.isNotEmpty() },
                editable = dto.editable,
            )
        }

        // Front-matter 容错格式：`title: ... \n kind: ... \n --- \n 正文`
        val separatorMatch = Regex("""(?m)^\s*---\s*$""").find(trimmed)
        if (separatorMatch != null) {
            val headerPart = trimmed.substring(0, separatorMatch.range.first)
            val bodyPart = trimmed.substring(separatorMatch.range.last + 1).trim()
            if (bodyPart.isNotEmpty()) {
                var fmTitle: String? = null
                var fmKind: String? = null
                var fmSummary: String? = null
                var fmEditable = true
                headerPart.lineSequence().forEach { line ->
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        val key = line.substring(0, colon).trim().lowercase()
                        val value = line.substring(colon + 1).trim().trim('"', '\'')
                        when (key) {
                            "title" -> if (value.isNotEmpty()) fmTitle = value
                            "kind", "type" -> if (value.isNotEmpty()) fmKind = value
                            "summary" -> if (value.isNotEmpty()) fmSummary = value
                            "editable" -> fmEditable = value.lowercase() != "false"
                        }
                    }
                }
                val resolvedTitle = fmTitle ?: extractFirstHeading(bodyPart) ?: "Untitled"
                return DocumentBlockSpec(
                    title = resolvedTitle,
                    kind = parseDocumentKind(fmKind),
                    content = bodyPart,
                    summary = fmSummary,
                    editable = fmEditable,
                )
            }
        }
        return null
    }

    private fun extractFirstHeading(content: String): String? =
        content.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("#") }
            ?.trimStart('#')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun parseDocumentKind(raw: String?): DocumentBlockKind =
        when (raw?.trim()?.lowercase()) {
            "article", "post", "essay", "blog" -> DocumentBlockKind.Article
            "email", "mail", "letter" -> DocumentBlockKind.Email
            "outline", "plan", "structure" -> DocumentBlockKind.Outline
            "notes", "note", "memo" -> DocumentBlockKind.Notes
            "code", "codedoc", "code_doc", "spec", "rfc" -> DocumentBlockKind.CodeDoc
            else -> DocumentBlockKind.Generic
        }

    @Serializable
    private data class InteractiveUiPayloadDto(
        val id: String? = null,
        val title: String? = null,
        val description: String? = null,
        val submitLabel: String? = null,
        val controls: List<UiControlDto> = emptyList(),
    )

    @Serializable
    private data class UiControlDto(
        val id: String? = null,
        val kind: String? = null,
        val type: String? = null,
        val label: String? = null,
        val description: String? = null,
        val required: Boolean = false,
        val options: JsonElement? = null,
        val defaultValue: String? = null,
        val defaultValues: List<String> = emptyList(),
        val min: Float = 0f,
        val max: Float = 100f,
        val step: Float = 1f,
        val unit: String? = null,
        val placeholder: String? = null,
        val multiline: Boolean = false,
    )

    @Serializable
    private data class DocumentPayloadDto(
        val id: String? = null,
        val title: String? = null,
        val kind: String? = null,
        val type: String? = null,
        val content: String? = null,
        val body: String? = null,
        val summary: String? = null,
        val editable: Boolean = true,
    )

    @Serializable
    private data class ChartPayloadDto(
        val type: String? = null,
        val title: String? = null,
        val subtitle: String? = null,
        val unit: String? = null,
        val labels: List<String> = emptyList(),
        val series: List<ChartSeriesDto> = emptyList(),
        val slices: List<ChartSliceDto> = emptyList(),
        val data: List<ChartSliceDto> = emptyList(),
    )

    @Serializable
    private data class ChartSeriesDto(
        val name: String = "",
        val values: List<Float> = emptyList(),
        val data: JsonElement? = null,
        val colorHex: String? = null,
        val color: String? = null,
    )

    @Serializable
    private data class ChartSliceDto(
        val label: String = "",
        val name: String = "",
        val value: Float? = null,
        val data: Float? = null,
        val colorHex: String? = null,
        val color: String? = null,
    )

    @Serializable
    private data class ImageGridPayloadDto(
        val title: String? = null,
        val items: List<ImageGridItemDto> = emptyList(),
    )

    @Serializable
    private data class ImageGridItemDto(
        val url: String = "",
        val src: String = "",
        val path: String = "",
        val caption: String? = null,
        val alt: String? = null,
        val title: String? = null,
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
        val name: String? = null,
        val label: String? = null,
        val detail: String? = null,
        val description: String? = null,
        val state: String? = null,
        val status: String? = null,
    )
}
