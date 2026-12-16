package app.almanac.journal.ink

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

interface TranscriptionConsentStore {
    fun hasConsent(): Boolean
    fun setConsent(granted: Boolean)
}

class InMemoryConsentStore(initial: Boolean = false) : TranscriptionConsentStore {
    private var granted: Boolean = initial
    override fun hasConsent(): Boolean = granted
    override fun setConsent(granted: Boolean) {
        this.granted = granted
    }
}

class SharedPreferencesConsentStore(context: Context) : TranscriptionConsentStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun hasConsent(): Boolean =
        runCatching { prefs.getBoolean(KEY_CONSENT, false) }.getOrDefault(false)

    override fun setConsent(granted: Boolean) {
        prefs.edit().putBoolean(KEY_CONSENT, granted).commit()
    }

    companion object {
        private const val PREFS_NAME = "almanac_transcription"
        private const val KEY_CONSENT = "mlkit_consent_granted"
    }
}

data class TranscriptionUiState(
    val hasConsent: Boolean = false,
    val isRunning: Boolean = false,
    val isDownloadingModel: Boolean = false,
    val activeEntryId: String? = null,
    val progressText: String? = null,
    val error: String? = null,
)

class TranscriptionController(
    private val consentStore: TranscriptionConsentStore,
    private val factory: () -> InkTranscriber,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val generation = AtomicLong(0L)
    private var activeJob: Job? = null
    private var transcriber: InkTranscriber? = null

    private val _state = MutableStateFlow(TranscriptionUiState(hasConsent = consentStore.hasConsent()))
    val state: StateFlow<TranscriptionUiState> = _state.asStateFlow()

    fun hasConsent(): Boolean = consentStore.hasConsent()

    fun grantConsent() {
        consentStore.setConsent(true)
        _state.value = _state.value.copy(hasConsent = true, error = null)
    }

    fun revokeConsent() {
        cancelInFlight()
        consentStore.setConsent(false)
        transcriber?.close()
        transcriber = null
        _state.value = _state.value.copy(hasConsent = false, error = null)
    }

    fun start(
        entryId: String,
        strokes: List<InkStroke>,
        lang: String = "en-US",
        onResult: suspend (InkTranscript) -> Unit,
    ) {
        if (!hasConsent()) {
            _state.value = _state.value.copy(error = "Handwriting recognition requires opt-in consent.")
            return
        }
        if (strokes.isEmpty()) return

        cancelInFlight()
        val myGen = generation.incrementAndGet()
        val snapshotStrokes = strokes.toList()

        activeJob = scope.launch {
            _state.value = _state.value.copy(
                isRunning = true,
                isDownloadingModel = false,
                activeEntryId = entryId,
                progressText = "Preparing ink…",
                error = null,
            )
            try {
                val targetFingerprint = withContext(workerDispatcher) {
                    InkFingerprint.compute(snapshotStrokes)
                }
                if (generation.get() != myGen) return@launch

                val client = transcriber ?: factory().also { transcriber = it }
                if (!client.isModelDownloaded(lang)) {
                    _state.value = _state.value.copy(
                        isDownloadingModel = true,
                        progressText = "Downloading model…",
                    )
                    client.downloadModel(lang)
                    _state.value = _state.value.copy(isDownloadingModel = false)
                }
                val text = withContext(workerDispatcher) {
                    client.recognize(snapshotStrokes, lang) { done, total ->
                        if (generation.get() == myGen) {
                            _state.value = _state.value.copy(
                                progressText = if (total > 1) "Line $done/$total…" else "Recognizing…",
                            )
                        }
                    }
                }
                if (generation.get() != myGen) return@launch
                val transcript = InkTranscript(
                    text = text,
                    engine = "mlkit-$lang",
                    language = lang,
                    editedByUser = false,
                    inkFingerprint = targetFingerprint,
                    updatedAt = System.currentTimeMillis(),
                )
                onResult(transcript)
                if (generation.get() == myGen) {
                    _state.value = _state.value.copy(
                        isRunning = false,
                        isDownloadingModel = false,
                        activeEntryId = null,
                        progressText = null,
                        error = null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (generation.get() == myGen) {
                    _state.value = _state.value.copy(
                        isRunning = false,
                        isDownloadingModel = false,
                        activeEntryId = null,
                        progressText = null,
                        error = t.message ?: "Transcription failed",
                    )
                }
            }
        }
    }

    fun cancelInFlight() {
        generation.incrementAndGet()
        activeJob?.cancel()
        activeJob = null
        _state.value = _state.value.copy(
            isRunning = false,
            isDownloadingModel = false,
            activeEntryId = null,
            progressText = null,
        )
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }
}
