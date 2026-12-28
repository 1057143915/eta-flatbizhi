package io.github.mangi.eta.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 工作过程时间线专用轻盈细线轮廓图标库（统一 `24×24` 视口、`1.8` 圆角描边）。
 *
 * 思考节点采用「几何沙漏」造型，零 `MiuixIcons.Symbol` 依赖，在 `13–15dp` 时间线尺度下保持通透清晰。
 */
internal object WorkProcessIcons {
    private val StrokeInk = SolidColor(Color.Black)

    val Thinking: ImageVector by lazy {
        outlineIcon("WorkThinkingHourglass") {
            stroke {
                moveTo(6.5f, 3.5f)
                horizontalLineTo(17.5f)
                moveTo(6.5f, 20.5f)
                horizontalLineTo(17.5f)
                moveTo(8f, 3.5f)
                verticalLineTo(5.8f)
                arcToRelative(4f, 4f, 0f, false, false, 1.8f, 3.35f)
                lineTo(12f, 10.6f)
                lineTo(14.2f, 9.15f)
                arcToRelative(4f, 4f, 0f, false, false, 1.8f, -3.35f)
                verticalLineTo(3.5f)
                moveTo(8f, 20.5f)
                verticalLineTo(18.2f)
                arcToRelative(4f, 4f, 0f, false, true, 1.8f, -3.35f)
                lineTo(12f, 13.4f)
                lineTo(14.2f, 14.85f)
                arcToRelative(4f, 4f, 0f, false, true, 1.8f, 3.35f)
                verticalLineTo(20.5f)
            }
        }
    }

    val Summary: ImageVector by lazy {
        outlineIcon("WorkSummaryLines") {
            stroke {
                moveTo(4f, 6.5f)
                horizontalLineTo(20f)
                moveTo(4f, 12f)
                horizontalLineTo(16.5f)
                moveTo(4f, 17.5f)
                horizontalLineTo(12.5f)
            }
        }
    }

    val FileEdit: ImageVector by lazy {
        outlineIcon("WorkFileEdit") {
            stroke {
                moveTo(12f, 20f)
                horizontalLineTo(21f)
                moveTo(16.5f, 3.5f)
                arcToRelative(2.12f, 2.12f, 0f, false, true, 3f, 3f)
                lineTo(7f, 19f)
                lineTo(3f, 20f)
                lineTo(4f, 16f)
                close()
            }
        }
    }

    val FileRead: ImageVector by lazy {
        outlineIcon("WorkFileRead") {
            stroke {
                moveTo(14f, 3.5f)
                horizontalLineTo(7f)
                arcToRelative(2f, 2f, 0f, false, false, -2f, 2f)
                verticalLineTo(18.5f)
                arcToRelative(2f, 2f, 0f, false, false, 2f, 2f)
                horizontalLineTo(17f)
                arcToRelative(2f, 2f, 0f, false, false, 2f, -2f)
                verticalLineTo(8.5f)
                close()
                moveTo(14f, 3.5f)
                verticalLineTo(8.5f)
                horizontalLineTo(19f)
                moveTo(9f, 13f)
                horizontalLineTo(15f)
                moveTo(9f, 16.5f)
                horizontalLineTo(13f)
            }
        }
    }

    val Folder: ImageVector by lazy {
        outlineIcon("WorkFolder") {
            stroke {
                moveTo(3.5f, 7f)
                arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
                horizontalLineTo(9.2f)
                lineTo(11f, 7.5f)
                horizontalLineTo(18.5f)
                arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
                verticalLineTo(17f)
                arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
                horizontalLineTo(5.5f)
                arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
                close()
            }
        }
    }

    val Terminal: ImageVector by lazy {
        outlineIcon("WorkTerminal") {
            stroke {
                moveTo(6f, 4.5f)
                horizontalLineTo(18f)
                arcToRelative(3f, 3f, 0f, false, true, 3f, 3f)
                verticalLineTo(16.5f)
                arcToRelative(3f, 3f, 0f, false, true, -3f, 3f)
                horizontalLineTo(6f)
                arcToRelative(3f, 3f, 0f, false, true, -3f, -3f)
                verticalLineTo(7.5f)
                arcToRelative(3f, 3f, 0f, false, true, 3f, -3f)
                close()
                moveTo(7.5f, 10f)
                lineTo(10f, 12f)
                lineTo(7.5f, 14f)
                moveTo(12.5f, 14f)
                horizontalLineTo(16.5f)
            }
        }
    }

    val Browser: ImageVector by lazy {
        outlineIcon("WorkBrowserGlobe") {
            stroke {
                moveTo(20.5f, 12f)
                arcToRelative(8.5f, 8.5f, 0f, true, true, -17f, 0f)
                arcToRelative(8.5f, 8.5f, 0f, true, true, 17f, 0f)
                close()
                moveTo(3.8f, 9.5f)
                horizontalLineTo(20.2f)
                moveTo(3.8f, 14.5f)
                horizontalLineTo(20.2f)
                moveTo(12f, 3.5f)
                arcToRelative(13f, 13f, 0f, false, true, 0f, 17f)
                moveTo(12f, 3.5f)
                arcToRelative(13f, 13f, 0f, false, false, 0f, 17f)
            }
        }
    }

    val Search: ImageVector by lazy {
        outlineIcon("WorkSearch") {
            stroke {
                moveTo(17.5f, 11f)
                arcToRelative(6.5f, 6.5f, 0f, true, true, -13f, 0f)
                arcToRelative(6.5f, 6.5f, 0f, true, true, 13f, 0f)
                close()
                moveTo(15.8f, 15.8f)
                lineTo(20f, 20f)
            }
        }
    }

    val Retry: ImageVector by lazy {
        outlineIcon("WorkRetry") {
            stroke {
                moveTo(19.5f, 12f)
                arcToRelative(7.5f, 7.5f, 0f, true, true, -2.2f, -5.3f)
                lineTo(19.5f, 8.9f)
                moveTo(19.5f, 4.5f)
                verticalLineTo(8.9f)
                horizontalLineTo(15.1f)
            }
        }
    }

    val Tool: ImageVector by lazy {
        outlineIcon("WorkToolWrench") {
            stroke {
                moveTo(14.7f, 6.3f)
                arcToRelative(4.2f, 4.2f, 0f, false, false, 5.1f, 5.1f)
                lineTo(11.3f, 19.9f)
                arcToRelative(2.1f, 2.1f, 0f, false, true, -3f, -3f)
                lineTo(16.8f, 8.4f)
                moveTo(14.7f, 6.3f)
                lineTo(17.5f, 3.5f)
                arcToRelative(4.2f, 4.2f, 0f, false, false, -4.9f, 5.7f)
            }
        }
    }

    private inline fun outlineIcon(
        name: String,
        crossinline content: ImageVector.Builder.() -> Unit,
    ): ImageVector = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply(content).build()

    private inline fun ImageVector.Builder.stroke(
        strokeWidth: Float = 1.8f,
        crossinline pathBuilder: PathBuilder.() -> Unit,
    ) {
        path(
            fill = null,
            stroke = StrokeInk,
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = pathBuilder,
        )
    }
}

internal fun workTimelineIconForTool(toolId: String): ImageVector = when (toolId) {
    "write_file", "edit_file" -> WorkProcessIcons.FileEdit
    "read_file", "stat_file", "get_logcat" -> WorkProcessIcons.FileRead
    "list_directory", "glob_files", "grep_files", "search_files" -> WorkProcessIcons.Folder
    "terminal", "terminal_job", "terminal_daemon", "run_command",
    "code_interpreter", "code_interpreter_call",
    -> WorkProcessIcons.Terminal
    "browser_use", "browser_read", "browser_interact", "browser_screenshot", "fetch_url",
    "网页浏览", "網頁瀏覽", "Web browsing", "Browse web",
    -> WorkProcessIcons.Browser
    "web_search", "web_search_call", "file_search", "file_search_call",
    "personal_search", "search_apps",
    "网页搜索", "網頁搜尋", "Web search", "文件搜索", "檔案搜尋", "File search",
    -> WorkProcessIcons.Search
    else -> iconForTool(toolId)
}
