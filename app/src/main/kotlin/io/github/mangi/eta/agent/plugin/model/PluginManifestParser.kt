package io.github.mangi.eta.agent.plugin.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * 解析并校验 `manifest.json`，拦截非法路径、超长字段和未知危险权限。
 */
internal object PluginManifestParser {
    const val MAX_MANIFEST_BYTES = 32 * 1024
    private const val MAX_ACTIONS_PER_SURFACE = 4
    private const val MAX_PANELS = 6
    private val ID_REGEX = Regex("^[a-z0-9][a-z0-9._-]{1,63}$")
    private val ACTION_ID_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._:-]{0,39}$")

    data class ParseResult(
        val manifest: PluginManifest? = null,
        val errors: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
    ) {
        val isSuccess: Boolean get() = manifest != null && errors.isEmpty()
    }

    fun parse(rawJson: String): ParseResult {
        val bytes = rawJson.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) {
            return ParseResult(errors = listOf("manifest.json 为空"))
        }
        if (bytes.size > MAX_MANIFEST_BYTES) {
            return ParseResult(errors = listOf("manifest.json 超过 32 KiB 大小上限"))
        }
        val root = runCatching { JSONObject(rawJson) }.getOrElse {
            return ParseResult(errors = listOf("manifest.json 不是合法 JSON 对象: ${it.message ?: "格式错误"}"))
        }
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        val schemaVersion = root.optInt("schema_version", 1)
        if (schemaVersion != 1) {
            errors += "不支持的 schema_version: $schemaVersion（当前仅支持 1）"
        }

        val id = root.optString("id", "").trim()
        if (!ID_REGEX.matches(id)) {
            errors += "插件 id 非法（需 2~64 位小写字母、数字、点、下划线或连字符，且以字母或数字开头）"
        }

        val name = root.optString("name", "").trim()
        if (name.isEmpty() || name.length > 48) {
            errors += "插件 name 必填且长度不能超过 48 字符"
        }

        val description = root.optString("description", "").trim().take(240)
        val version = root.optString("version", "").trim().ifEmpty { "0.1.0" }
        if (version.length > 32) {
            errors += "插件 version 长度不能超过 32 字符"
        }
        val author = root.optString("author", "").trim().take(64).ifEmpty { "未知作者" }

        val rawEntry = root.optString("entry", "").trim().takeIf { it.isNotEmpty() }
        val entry = rawEntry?.let { path ->
            if (!isSafeRelativePath(path) || !path.endsWith(".js", ignoreCase = true)) {
                errors += "entry 必须是插件目录内的相对 .js 路径（不能包含 .. 或前导 /）"
                null
            } else {
                path
            }
        }

        val permissions = linkedSetOf<PluginPermission>()
        val permArray = root.optJSONArray("permissions")
        if (permArray != null) {
            for (i in 0 until permArray.length()) {
                val rawKey = permArray.optString(i, "").trim()
                if (rawKey.isEmpty()) continue
                val perm = PluginPermission.fromKey(rawKey)
                if (perm == null) {
                    warnings += "忽略未识别权限: $rawKey"
                } else {
                    permissions += perm
                }
            }
        }

        if (root.has("prompt_file")) {
            warnings += "Eta Flat 插件系统不加载 prompt_file，提示词能力请使用 Skills 或工具 description"
        }

        val contributesObj = root.optJSONObject("contributes")
        val contributes = parseContributes(contributesObj, root, errors, warnings)

        if (entry == null && contributes.panels.all { it.viewPath == null } &&
            contributes.composerActions.all { it.effect == null } &&
            contributes.messageActions.all { it.effect == null }
        ) {
            warnings += "插件未声明 entry 脚本，也未声明静态面板或静态快捷效果"
        }

        if (errors.isNotEmpty()) {
            return ParseResult(errors = errors, warnings = warnings)
        }

        return ParseResult(
            manifest = PluginManifest(
                schemaVersion = schemaVersion,
                id = id,
                name = name,
                description = description,
                version = version,
                author = author,
                entry = entry,
                permissions = permissions,
                contributes = contributes,
            ),
            warnings = warnings,
        )
    }

    private fun parseContributes(
        contributesObj: JSONObject?,
        rootObj: JSONObject,
        errors: MutableList<String>,
        warnings: MutableList<String>,
    ): PluginContributes {
        val seenIds = mutableSetOf<String>()
        val composerActions = parseActions(
            arr = contributesObj?.optJSONArray("composer_actions")
                ?: contributesObj?.optJSONArray("composer.actions"),
            surfaceName = "composer_actions",
            seenIds = seenIds,
            warnings = warnings,
        )
        val messageActions = parseActions(
            arr = contributesObj?.optJSONArray("message_actions")
                ?: contributesObj?.optJSONArray("message.actions"),
            surfaceName = "message_actions",
            seenIds = seenIds,
            warnings = warnings,
        )

        val panels = mutableListOf<PluginPanelContribution>()
        val panelsArr = contributesObj?.optJSONArray("panels")
        if (panelsArr != null) {
            val count = minOf(panelsArr.length(), MAX_PANELS)
            if (panelsArr.length() > MAX_PANELS) {
                warnings += "panels 超过上限 $MAX_PANELS，已截断"
            }
            for (i in 0 until count) {
                val obj = panelsArr.optJSONObject(i) ?: continue
                val pid = obj.optString("id", "").trim()
                val title = obj.optString("title", "").trim().take(24)
                if (!ACTION_ID_REGEX.matches(pid) || title.isEmpty()) {
                    warnings += "panels[$i] 缺少合法 id 或 title，已跳过"
                    continue
                }
                if (!seenIds.add(pid)) {
                    warnings += "panels[$i] id 重复: $pid，已跳过"
                    continue
                }
                val viewPath = obj.optString("view", "").trim().takeIf { it.isNotEmpty() }?.also { vp ->
                    if (!isSafeRelativePath(vp) || !vp.endsWith(".json", ignoreCase = true)) {
                        errors += "面板 $pid 的 view 必须是合法的相对 .json 路径"
                    }
                }
                panels += PluginPanelContribution(
                    id = pid,
                    title = title,
                    icon = obj.optString("icon", "").trim().takeIf { it.isNotEmpty() },
                    viewPath = viewPath,
                )
            }
        } else {
            // 兼容顶级简写 `ui: { entry, title }`：自动映射为默认主面板
            val legacyUi = rootObj.optJSONObject("ui")
            if (legacyUi != null && seenIds.add("main")) {
                panels += PluginPanelContribution(
                    id = "main",
                    title = legacyUi.optString("title", "插件面板").trim().ifEmpty { "插件面板" }.take(24),
                    icon = "dashboard",
                )
            }
        }

        val overlayObj = contributesObj?.optJSONObject("overlay") ?: rootObj.optJSONObject("overlay")
        val overlay = overlayObj?.let {
            PluginOverlayContribution(
                enabled = it.optBoolean("enabled", false),
                width = it.optInt("width", 200).coerceIn(64, 360),
                height = it.optInt("height", 260).coerceIn(64, 480),
                draggable = it.optBoolean("draggable", true),
                clickThrough = it.optBoolean("click_through", false),
            )
        }

        return PluginContributes(
            composerActions = composerActions,
            messageActions = messageActions,
            panels = panels,
            overlay = overlay,
        )
    }

    private fun parseActions(
        arr: JSONArray?,
        surfaceName: String,
        seenIds: MutableSet<String>,
        warnings: MutableList<String>,
    ): List<PluginActionContribution> {
        if (arr == null) return emptyList()
        val result = mutableListOf<PluginActionContribution>()
        if (arr.length() > MAX_ACTIONS_PER_SURFACE) {
            warnings += "$surfaceName 超过上限 $MAX_ACTIONS_PER_SURFACE，已截断"
        }
        val count = minOf(arr.length(), MAX_ACTIONS_PER_SURFACE)
        for (i in 0 until count) {
            val obj = arr.optJSONObject(i) ?: continue
            val aid = obj.optString("id", "").trim()
            val label = obj.optString("label", "").trim().take(16)
            if (!ACTION_ID_REGEX.matches(aid) || label.isEmpty()) {
                warnings += "$surfaceName[$i] 缺少合法 id 或 label，已跳过"
                continue
            }
            if (!seenIds.add(aid)) {
                warnings += "$surfaceName[$i] id 重复: $aid，已跳过"
                continue
            }
            val effectObj = obj.optJSONObject("effect")
            val effect = effectObj?.let { parseStaticEffect(it) }
            result += PluginActionContribution(
                id = aid,
                label = label,
                icon = obj.optString("icon", "").trim().takeIf { it.isNotEmpty() },
                effect = effect,
            )
        }
        return result
    }

    private fun parseStaticEffect(obj: JSONObject): PluginStaticEffect? {
        val type = obj.optString("type", "").trim()
        if (type in setOf("insert", "copy", "toast", "open_panel")) {
            return PluginStaticEffect(
                type = type,
                text = obj.optString("text", "").take(2000),
                target = obj.optString("target", "").take(64),
            )
        }
        for (shorthand in listOf("insert", "copy", "toast", "open_panel")) {
            if (obj.has(shorthand)) {
                val value = obj.optString(shorthand, "").take(2000)
                return PluginStaticEffect(
                    type = shorthand,
                    text = if (shorthand == "open_panel") "" else value,
                    target = if (shorthand == "open_panel") value.take(64) else "",
                )
            }
        }
        return null
    }

    fun isSafeRelativePath(path: String): Boolean {
        if (path.isBlank()) return false
        if (path.startsWith("/") || path.startsWith("\\")) return false
        if (path.contains(':') || path.contains('\u0000')) return false
        val normalized = path.replace('\\', '/')
        return normalized.split('/').none { segment -> segment.isEmpty() || segment == "." || segment == ".." }
    }
}
