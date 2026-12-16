package app.almanac.journal

import android.app.Application
import android.content.Context
import app.almanac.journal.data.JournalRepository
import app.almanac.journal.data.SoulRepository
import app.almanac.journal.data.VaultRepository
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.ink.MlKitInkTranscriber
import app.almanac.journal.ink.SharedPreferencesConsentStore
import app.almanac.journal.ink.TranscriptionController
import app.almanac.journal.security.AppLockManager
import app.almanac.journal.security.SecureConfigStore
import app.almanac.journal.sync.AlmanacApiClient
import app.almanac.journal.sync.SyncEngine
import app.almanac.journal.sync.SyncScheduler
import app.almanac.journal.ui.editor.EditorViewModel
import app.almanac.journal.ui.home.HomeViewModel
import app.almanac.journal.ui.reviews.ReviewsViewModel
import app.almanac.journal.ui.search.SearchViewModel
import app.almanac.journal.ui.settings.SettingsViewModel
import app.almanac.journal.ui.soul.SoulViewModel
import app.almanac.journal.ui.theme.AppearancePrefs
import app.almanac.journal.ui.vault.VaultViewModel
import app.almanac.journal.vault.VaultSessionManager

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AlmanacDatabase by lazy { AlmanacDatabase.build(appContext) }
    val repository: JournalRepository by lazy { JournalRepository(database) }
    val soulRepository: SoulRepository by lazy { SoulRepository(database) }
    val vaultSessionManager: VaultSessionManager by lazy { VaultSessionManager(appContext) }
    val vaultRepository: VaultRepository by lazy { VaultRepository(appContext, database, vaultSessionManager) }
    val configStore: SecureConfigStore by lazy { SecureConfigStore(appContext) }
    val apiClient: AlmanacApiClient by lazy { AlmanacApiClient(configStore) }
    val syncEngine: SyncEngine by lazy { SyncEngine(database, repository, apiClient, configStore) }
    val appLockManager: AppLockManager by lazy { AppLockManager(appContext) }
    val transcriptionController: TranscriptionController by lazy {
        TranscriptionController(
            consentStore = SharedPreferencesConsentStore(appContext),
            factory = { MlKitInkTranscriber(appContext) },
        )
    }

    fun scheduleSyncSoon() {
        if (configStore.config.value.isConfigured) {
            SyncScheduler.scheduleSoon(appContext)
        }
    }

    fun createHomeViewModel(): HomeViewModel =
        HomeViewModel(repository, database, syncEngine = syncEngine, onSyncRequested = ::scheduleSyncSoon)

    fun createSearchViewModel(): SearchViewModel =
        SearchViewModel(repository)

    fun createEditorViewModel(entryId: String?, initialDate: String): EditorViewModel =
        EditorViewModel(
            repo = repository,
            entryId = entryId,
            initialDate = initialDate,
            transcriptionController = transcriptionController,
            onSaved = ::scheduleSyncSoon,
        )

    fun createReviewsViewModel(): ReviewsViewModel =
        ReviewsViewModel(
            repo = repository,
            db = database,
            api = apiClient,
            engine = syncEngine,
            configStore = configStore,
            onSyncRequested = ::scheduleSyncSoon,
        )

    fun createSettingsViewModel(onAppearanceChanged: (AppearancePrefs.Mode) -> Unit): SettingsViewModel =
        SettingsViewModel(
            context = appContext,
            repo = repository,
            db = database,
            api = apiClient,
            engine = syncEngine,
            configStore = configStore,
            appLockManager = appLockManager,
            transcriptionController = transcriptionController,
            onAppearanceChanged = onAppearanceChanged,
        )

    fun createSoulViewModel(): SoulViewModel =
        SoulViewModel(
            repo = soulRepository,
            api = apiClient,
            syncEngine = syncEngine,
            onSyncRequested = ::scheduleSyncSoon,
        )

    fun createVaultViewModel(): VaultViewModel =
        VaultViewModel(
            repo = vaultRepository,
            session = vaultSessionManager,
            api = apiClient,
            onSyncRequested = ::scheduleSyncSoon,
        )
}

open class AlmanacApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    open fun syncEngine(): SyncEngine? = container.syncEngine
}
