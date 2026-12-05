package io.github.mangi.eta.ui.state

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.mangi.eta.agent.plugin.model.InstalledPluginRecord
import io.github.mangi.eta.agent.plugin.model.PendingPluginInstall
import io.github.mangi.eta.agent.plugin.model.PluginSurface
import io.github.mangi.eta.agent.plugin.model.PluginViewDocument
import io.github.mangi.eta.agent.plugin.runtime.PluginManager
import io.github.mangi.eta.agent.plugin.runtime.PluginPendingInstallStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
internal data class PluginNoticeUi(
    val title: String,
    val message: String,
    val isError: Boolean = false,
)

@Immutable
internal data class PluginMessageActionEntry(
    val pluginId: String,
    val pluginName: String,
    val actionId: String,
    val title: String,
)

@Immutable
internal data class AgentPluginsUiState(
    val plugins: List<InstalledPluginRecord> = emptyList(),
    val pendingInstalls: List<PendingPluginInstall> = emptyList(),
    val isImporting: Boolean = false,
    val busyPluginId: String? = null,
    val notice: PluginNoticeUi? = null,
)

@Immutable
internal data class PluginPanelUiState(
    val pluginId: String = "",
    val panelId: String = "",
    val title: String = "",
    val document: PluginViewDocument? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

internal class AgentPluginsStore(
    context: Context,
    private val scope: CoroutineScope,
) {
    private val appContext = context.applicationContext
    private val manager = PluginManager.get(appContext)

    var uiState by mutableStateOf(
        AgentPluginsUiState(
            plugins = manager.listPlugins(),
            pendingInstalls = PluginPendingInstallStore.pending.value,
        ),
    )
        private set

    var panelState by mutableStateOf(PluginPanelUiState())
        private set

    init {
        manager.plugins
            .onEach { list -> uiState = uiState.copy(plugins = list) }
            .launchIn(scope)
        PluginPendingInstallStore.pending
            .onEach { list -> uiState = uiState.copy(pendingInstalls = list) }
            .launchIn(scope)
    }

    fun refresh() {
        scope.launch {
            val list = withContext(Dispatchers.IO) { manager.refresh() }
            uiState = uiState.copy(
                plugins = list,
                pendingInstalls = PluginPendingInstallStore.pending.value,
            )
        }
    }

    fun pluginDir(pluginId: String): File = manager.pluginDir(pluginId)

    fun storageSizeBytes(pluginId: String): Long = manager.storageSizeBytes(pluginId)

    fun activeMessageActions(): List<PluginMessageActionEntry> =
        uiState.plugins.flatMap { rec ->
            if (!rec.enabled || rec.circuitBroken || PluginSurface.MESSAGE_ACTIONS.key in rec.disabledSurfaces) {
                emptyList()
            } else {
                rec.manifest.contributes.messageActions.map { action ->
                    PluginMessageActionEntry(
                        pluginId = rec.manifest.id,
                        pluginName = rec.manifest.name,
                        actionId = action.id,
                        title = action.label,
                    )
                }
            }
        }

    fun runMessageAction(
        entry: PluginMessageActionEntry,
        messageId: String,
        role: String,
        content: String,
        onPrefillDraft: (String) -> Unit,
        onOpenPanel: (pluginId: String, panelId: String) -> Unit,
        onToast: (String) -> Unit,
    ) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                manager.executeMessageAction(
                    pluginId = entry.pluginId,
                    actionId = entry.actionId,
                    messageId = messageId,
                    role = role,
                    content = content,
                )
            }
            result.fold(
                onSuccess = { out ->
                    out.prefill?.let(onPrefillDraft)
                    out.openPanel?.let { (pId, panelId) -> onOpenPanel(pId, panelId) }
                    out.toast?.let(onToast)
                },
                onFailure = { err ->
                    onToast(err.message ?: "插件执行失败")
                },
            )
        }
    }

    fun importArchive(rawUri: String) {
        if (uiState.isImporting) return
        uiState = uiState.copy(isImporting = true)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val uri = Uri.parse(rawUri)
                    val stream = appContext.contentResolver.openInputStream(uri)
                        ?: error("无法读取所选插件压缩包")
                    stream.use { manager.installFromZip(it, "本地导入") }
                }
            }
            uiState = result.fold(
                onSuccess = { rec ->
                    uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "已安装插件",
                            message = "${rec.manifest.name} (${rec.manifest.version}) 已启用，可直接使用。",
                        ),
                    )
                },
                onFailure = { err ->
                    uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "导入失败",
                            message = err.message ?: "插件格式或校验未通过",
                            isError = true,
                        ),
                    )
                },
            )
        }
    }

    fun confirmPendingInstall(stagingId: String) {
        if (uiState.isImporting) return
        uiState = uiState.copy(isImporting = true)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { manager.confirmPendingInstall(stagingId) }
            }
            uiState = result.fold(
                onSuccess = { rec ->
                    uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "安装完成",
                            message = "「${rec.manifest.name}」已安装并启用。",
                        ),
                    )
                },
                onFailure = { err ->
                    uiState.copy(
                        isImporting = false,
                        notice = PluginNoticeUi(
                            title = "安装失败",
                            message = err.message ?: "无法完成安装",
                            isError = true,
                        ),
                    )
                },
            )
        }
    }

    fun dismissPendingInstall(stagingId: String) {
        PluginPendingInstallStore.dismiss(stagingId)
    }

    fun togglePlugin(pluginId: String, enabled: Boolean) {
        uiState = uiState.copy(busyPluginId = pluginId)
        scope.launch {
            withContext(Dispatchers.IO) { manager.setEnabled(pluginId, enabled) }
            uiState = uiState.copy(busyPluginId = null)
        }
    }

    fun toggleSurface(pluginId: String, surface: PluginSurface, enabled: Boolean) {
        scope.launch {
            withContext(Dispatchers.IO) { manager.setSurfaceEnabled(pluginId, surface, enabled) }
        }
    }

    fun uninstallPlugin(pluginId: String) {
        uiState = uiState.copy(busyPluginId = pluginId)
        scope.launch {
            withContext(Dispatchers.IO) { manager.uninstall(pluginId) }
            uiState = uiState.copy(
                busyPluginId = null,
                notice = PluginNoticeUi(title = "已卸载", message = "插件及其私有数据已移除。"),
            )
        }
    }

    fun dismissNotice() {
        uiState = uiState.copy(notice = null)
    }

    fun openPanel(pluginId: String, panelId: String) {
        val plugin = manager.getPlugin(pluginId)
        val panelTitle = plugin?.manifest?.contributes?.panels
            ?.firstOrNull { it.id == panelId }?.title ?: "插件面板"
        panelState = PluginPanelUiState(
            pluginId = pluginId,
            panelId = panelId,
            title = panelTitle,
            loading = true,
        )
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                manager.loadPanelView(pluginId, panelId)
            }
            panelState = result.fold(
                onSuccess = { doc ->
                    panelState.copy(
                        title = doc.title ?: panelTitle,
                        document = doc,
                        loading = false,
                        error = null,
                    )
                },
                onFailure = { err ->
                    panelState.copy(
                        loading = false,
                        error = err.message ?: "面板加载失败",
                    )
                },
            )
        }
    }

    fun dispatchPanelAction(actionId: String, value: Any? = null) {
        val current = panelState
        if (current.pluginId.isEmpty() || current.panelId.isEmpty()) return
        panelState = current.copy(loading = true, error = null)
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                manager.loadPanelView(current.pluginId, current.panelId, actionId, value)
            }
            panelState = result.fold(
                onSuccess = { doc ->
                    panelState.copy(
                        title = doc.title ?: current.title,
                        document = doc,
                        loading = false,
                        error = null,
                    )
                },
                onFailure = { err ->
                    panelState.copy(
                        loading = false,
                        error = err.message ?: "动作执行失败",
                    )
                },
            )
        }
    }
}
