package app.almanac.journal.ui.settings

import android.content.Context
import android.net.Uri
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.MarkdownExporter
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.SyncStateEntity
import app.almanac.journal.ink.TranscriptionController
import app.almanac.journal.ink.TranscriptionUiState
import app.almanac.journal.reminders.CheckInReminders
import app.almanac.journal.security.AppLockManager
import app.almanac.journal.security.LockState
import app.almanac.journal.security.SecureConfigStore
import app.almanac.journal.sync.AlmanacApiClient
import app.almanac.journal.sync.ApiHttpException
import app.almanac.journal.sync.SyncEngine
import app.almanac.journal.sync.SyncOutcome
import app.almanac.journal.ui.theme.AppearancePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ConnectionStatus {
    Idle,
    Testing,
    Connected,
    AuthFailed,
    Failed,
}

data class SettingsUiState(
    val hubBaseUrl: String = "",
    val bearerToken: String = "",
    val syncEnabled: Boolean = false,
    val connectionStatus: ConnectionStatus = ConnectionStatus.Idle,
    val connectionDetail: String? = null,
    val isSyncing: Boolean = false,
    val syncState: SyncStateEntity? = null,
    val outboxCount: Int = 0,
    val appearanceMode: AppearancePrefs.Mode = AppearancePrefs.Mode.SYSTEM,
    val lockState: LockState = LockState(enabled = false, isLocked = false),
    val reminderSettings: CheckInReminders.Settings = CheckInReminders.Settings(),
    val transcriptionConsent: Boolean = false,
    val statusBanner: String? = null,
)

class SettingsViewModel(
    private val context: Context,
    private val repo: JournalRepository,
    private val db: AlmanacDatabase,
    private val api: AlmanacApiClient,
    private val engine: SyncEngine,
    private val configStore: SecureConfigStore,
    private val appLockManager: AppLockManager = AppLockManager(context),
    private val transcriptionController: TranscriptionController? = null,
    private val onAppearanceChanged: (AppearancePrefs.Mode) -> Unit = {},
) : ViewModel() {

    private val hubUrlInput = MutableStateFlow(configStore.config.value.hubBaseUrl)
    private val tokenInput = MutableStateFlow(configStore.config.value.bearerToken.orEmpty())
    private val syncEnabledInput = MutableStateFlow(configStore.config.value.syncEnabled)
    private val connectionStatus = MutableStateFlow(ConnectionStatus.Idle)
    private val connectionDetail = MutableStateFlow<String?>(null)
    private val isSyncing = MutableStateFlow(false)
    private val appearanceMode = MutableStateFlow(AppearancePrefs.mode(context))
    private val reminderSettings = MutableStateFlow(CheckInReminders.settings(context))
    private val statusBanner = MutableStateFlow<String?>(null)

    private val transcriptionFlow: StateFlow<TranscriptionUiState> =
        transcriptionController?.state ?: MutableStateFlow(TranscriptionUiState())

    val uiState: StateFlow<SettingsUiState> = combine(
        hubUrlInput,
        tokenInput,
        syncEnabledInput,
        connectionStatus,
        connectionDetail,
    ) { url, token, enabled, status, detail ->
        SettingsUiState(
            hubBaseUrl = url,
            bearerToken = token,
            syncEnabled = enabled,
            connectionStatus = status,
            connectionDetail = detail,
        )
    }.combine(isSyncing) { s, syncing ->
        s.copy(isSyncing = syncing)
    }.combine(db.syncDao().observeSyncState().onStart { emit(null) }) { s, syncState ->
        s.copy(syncState = syncState)
    }.combine(db.syncDao().observeOutboxCount().onStart { emit(0) }) { s, outbox ->
        s.copy(outboxCount = outbox)
    }.combine(appearanceMode) { s, mode ->
        s.copy(appearanceMode = mode)
    }.combine(appLockManager.state) { s, lock ->
        s.copy(lockState = lock)
    }.combine(reminderSettings) { s, rem ->
        s.copy(reminderSettings = rem)
    }.combine(transcriptionFlow) { s, tr ->
        s.copy(transcriptionConsent = tr.hasConsent)
    }.combine(statusBanner) { s, banner ->
        s.copy(statusBanner = banner)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = SettingsUiState(
            hubBaseUrl = hubUrlInput.value,
            bearerToken = tokenInput.value,
            syncEnabled = syncEnabledInput.value,
            appearanceMode = appearanceMode.value,
            lockState = appLockManager.state.value,
            reminderSettings = reminderSettings.value,
            transcriptionConsent = transcriptionFlow.value.hasConsent,
        ),
    )

    fun updateHubUrl(url: String) {
        hubUrlInput.value = url
    }

    fun updateBearerToken(token: String) {
        tokenInput.value = token
    }

    fun updateSyncEnabled(enabled: Boolean) {
        syncEnabledInput.value = enabled
        saveHubConfig()
    }

    fun saveHubConfig() {
        configStore.save(
            hubBaseUrl = hubUrlInput.value,
            bearerToken = tokenInput.value,
            syncEnabled = syncEnabledInput.value,
        )
    }

    fun testConnection() {
        saveHubConfig()
        viewModelScope.launch {
            connectionStatus.value = ConnectionStatus.Testing
            connectionDetail.value = null
            val health = api.health()
            if (health.isFailure) {
                val err = health.exceptionOrNull()
                if (err is ApiHttpException && (err.statusCode == 401 || err.statusCode == 403)) {
                    connectionStatus.value = ConnectionStatus.AuthFailed
                    connectionDetail.value = err.message
                } else {
                    connectionStatus.value = ConnectionStatus.Failed
                    connectionDetail.value = err?.message ?: "Health check failed"
                }
                return@launch
            }
            val authStatus = api.status()
            authStatus.fold(
                onSuccess = { dto ->
                    connectionStatus.value = ConnectionStatus.Connected
                    connectionDetail.value = "Hub ready (v${dto.version}, watermark ${dto.syncWatermark})"
                },
                onFailure = { err ->
                    if (err is ApiHttpException && (err.statusCode == 401 || err.statusCode == 403)) {
                        connectionStatus.value = ConnectionStatus.AuthFailed
                        connectionDetail.value = "Authentication failed (${err.statusCode})"
                    } else {
                        connectionStatus.value = ConnectionStatus.Failed
                        connectionDetail.value = err.message ?: "Status check failed"
                    }
                },
            )
        }
    }

    fun syncNow() {
        saveHubConfig()
        viewModelScope.launch {
            isSyncing.value = true
            when (val outcome = engine.syncNow()) {
                is SyncOutcome.Synced -> {
                    val parts = buildList {
                        add("${outcome.pushed} pushed")
                        add("${outcome.pulled} pulled")
                        if (outcome.merged > 0) add("${outcome.merged} auto-merged")
                        if (outcome.conflicts > 0) add("${outcome.conflicts} conflict copy")
                        if (outcome.rejected > 0) add("${outcome.rejected} item warning")
                    }
                    statusBanner.value = "Synced: ${parts.joinToString(", ")}" +
                        (outcome.warningMessage?.let { " — $it" } ?: "")
                }
                SyncOutcome.Unconfigured -> {
                    statusBanner.value = "Enable sync and enter a hub URL first."
                }
                SyncOutcome.AuthFailed -> {
                    statusBanner.value = "Authentication failed (401). Check your bearer token."
                }
                is SyncOutcome.TransientError -> {
                    statusBanner.value = "Sync error: ${outcome.message}"
                }
            }
            isSyncing.value = false
        }
    }

    fun setAppearanceMode(mode: AppearancePrefs.Mode) {
        if (AppearancePrefs.save(context, mode)) {
            appearanceMode.value = mode
            onAppearanceChanged(mode)
        }
    }

    fun toggleBiometricLock(activity: FragmentActivity, enable: Boolean) {
        if (enable) {
            appLockManager.enable(activity) { ok, msg ->
                if (!ok && msg != null) statusBanner.value = msg
            }
        } else {
            appLockManager.disable(activity) { ok, msg ->
                if (!ok && msg != null) statusBanner.value = msg
            }
        }
    }

    fun setAllowDeviceCredential(allow: Boolean) {
        appLockManager.setAllowDeviceCredential(allow)
    }

    fun saveReminder(enabled: Boolean, hour: Int, minute: Int) {
        CheckInReminders.save(context, enabled, hour, minute)
        reminderSettings.value = CheckInReminders.settings(context)
    }

    fun revokeTranscriptionConsent() {
        transcriptionController?.revokeConsent()
        statusBanner.value = "Handwriting recognition consent revoked."
    }

    fun exportMarkdownToUri(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                val entries = db.entryDao().getAllActive()
                val markdown = MarkdownExporter.export(entries)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(markdown.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open export file")
                }
            }.fold(
                onSuccess = { statusBanner.value = "Exported Almanac journal to Markdown." },
                onFailure = { statusBanner.value = "Export failed: ${it.message}" },
            )
        }
    }

    fun clearBanner() {
        statusBanner.value = null
    }
}
