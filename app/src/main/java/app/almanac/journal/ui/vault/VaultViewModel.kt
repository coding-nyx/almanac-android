package app.almanac.journal.ui.vault

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.almanac.journal.data.DecryptedVaultRecord
import app.almanac.journal.data.VaultRepository
import app.almanac.journal.sync.AlmanacApiClient
import app.almanac.journal.vault.VaultAttachmentRef
import app.almanac.journal.vault.VaultField
import app.almanac.journal.vault.VaultItemPlaintext
import app.almanac.journal.vault.VaultSessionManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.crypto.Cipher

data class VaultUiState(
    val isInitialized: Boolean = false,
    val isUnlocked: Boolean = false,
    val biometricEnrolled: Boolean = false,
    val selectedCategory: String = "all",
    val items: List<DecryptedVaultRecord> = emptyList(),
    val generatedRecoveryKey: String? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val statusMessage: String? = null,
)

class VaultViewModel(
    private val repo: VaultRepository,
    private val session: VaultSessionManager,
    private val api: AlmanacApiClient,
    private val onSyncRequested: () -> Unit,
) : ViewModel() {
    private val selectedCategory = MutableStateFlow("all")
    private val decryptedItems = MutableStateFlow<List<DecryptedVaultRecord>>(emptyList())
    private val generatedRecoveryKey = MutableStateFlow<String?>(null)
    private val busy = MutableStateFlow(false)
    private val error = MutableStateFlow<String?>(null)
    private val statusMessage = MutableStateFlow<String?>(null)

    private val localMeta = combine(selectedCategory, generatedRecoveryKey, busy, error, statusMessage) { c, rec, b, e, m ->
        Meta(c, rec, b, e, m)
    }

    val uiState: StateFlow<VaultUiState> = combine(
        repo.observeKeyring(),
        session.state,
        decryptedItems,
        localMeta,
    ) { keyring, sess, items, m ->
        val filtered = if (m.category == "all") {
            items
        } else {
            items.filter { it.entity.category == m.category }
        }
        VaultUiState(
            isInitialized = keyring != null,
            isUnlocked = sess.isUnlocked,
            biometricEnrolled = sess.biometricEnrolled,
            selectedCategory = m.category,
            items = if (sess.isUnlocked) filtered else emptyList(),
            generatedRecoveryKey = m.recoveryKey,
            busy = m.busy,
            error = m.error,
            statusMessage = m.statusMessage,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), VaultUiState())

    init {
        viewModelScope.launch {
            combine(session.state, repo.observeActiveItems()) { sess, raw ->
                sess.isUnlocked to raw
            }.collect { (unlocked, raw) ->
                if (!unlocked) {
                    decryptedItems.value = emptyList()
                } else {
                    decryptedItems.value = repo.decryptItems(raw)
                }
            }
        }
    }

    fun selectCategory(cat: String) {
        session.touchActivity()
        selectedCategory.value = cat
    }

    fun clearBanner() {
        error.value = null
        statusMessage.value = null
    }

    fun acknowledgeRecoveryKey() {
        generatedRecoveryKey.value = null
    }

    fun setupVault(passphrase: String) {
        viewModelScope.launch {
            busy.value = true
            error.value = null
            runCatching { repo.setupVault(passphrase) }
                .onSuccess { recKey ->
                    generatedRecoveryKey.value = recKey
                    statusMessage.value = "Zero-Knowledge Vault initialized"
                    onSyncRequested()
                }
                .onFailure { e -> error.value = e.message ?: "Setup failed" }
            busy.value = false
        }
    }

    fun unlockWithPassphrase(passphrase: String) {
        viewModelScope.launch {
            busy.value = true
            error.value = null
            val ok = repo.unlockWithPassphrase(passphrase)
            if (!ok) {
                error.value = "Incorrect Vault passphrase"
            }
            busy.value = false
        }
    }

    fun unlockWithRecoveryKey(recoveryKey: String) {
        viewModelScope.launch {
            busy.value = true
            error.value = null
            val ok = repo.unlockWithRecoveryKey(recoveryKey)
            if (!ok) {
                error.value = "Invalid Recovery Key"
            }
            busy.value = false
        }
    }

    fun createBiometricEncryptCipher(): Cipher? = session.createBiometricEncryptCipher()
    fun createBiometricDecryptCipher(): Cipher? = session.createBiometricDecryptCipher()

    fun completeBiometricEnrollment(cipher: Cipher) {
        val ok = session.persistBiometricWrappedVmk(cipher)
        statusMessage.value = if (ok) "Biometric Vault unlock enabled" else "Unable to enroll biometric unlock"
    }

    fun completeBiometricUnlock(cipher: Cipher) {
        val ok = session.unlockWithBiometricCipher(cipher)
        if (!ok) error.value = "Biometric unlock failed; enter passphrase."
    }

    fun disableBiometricUnlock() {
        session.clearBiometricEnrollment()
        statusMessage.value = "Biometric Vault unlock disabled"
    }

    fun lockVault() {
        session.lock()
        decryptedItems.value = emptyList()
    }

    fun rotatePassphrase(newPassphrase: String, rotateRecovery: Boolean) {
        viewModelScope.launch {
            busy.value = true
            error.value = null
            runCatching { repo.rotatePassphrase(newPassphrase, rotateRecovery) }
                .onSuccess { rec ->
                    if (rec != null) generatedRecoveryKey.value = rec
                    statusMessage.value = "Vault passphrase rotated"
                    onSyncRequested()
                }
                .onFailure { e -> error.value = e.message ?: "Passphrase rotation failed" }
            busy.value = false
        }
    }

    fun saveItem(
        existingId: String?,
        category: String,
        scope: String,
        starred: Boolean,
        expiresOn: String?,
        title: String,
        issuer: String?,
        identifier: String?,
        fields: List<VaultField>,
        notesMarkdown: String,
        attachments: List<VaultAttachmentRef>,
    ) {
        if (title.isBlank()) return
        viewModelScope.launch {
            busy.value = true
            error.value = null
            runCatching {
                repo.saveItem(
                    id = existingId,
                    category = category,
                    scope = scope,
                    starred = starred,
                    expiresOn = expiresOn,
                    plaintext = VaultItemPlaintext(
                        title = title.trim(),
                        issuer = issuer?.trim()?.takeIf { it.isNotEmpty() },
                        identifier = identifier?.trim()?.takeIf { it.isNotEmpty() },
                        fields = fields.filter { it.label.isNotBlank() && it.value.isNotBlank() },
                        notesMarkdown = notesMarkdown,
                        attachments = attachments,
                    ),
                )
            }.onSuccess {
                statusMessage.value = "Encrypted & saved Vault item"
                onSyncRequested()
            }.onFailure { e ->
                error.value = e.message ?: "Save failed"
            }
            busy.value = false
        }
    }

    fun archiveItem(id: String) {
        viewModelScope.launch {
            repo.archiveItem(id)
            statusMessage.value = "Archived Vault item"
            onSyncRequested()
        }
    }

    suspend fun encryptAndStoreAttachment(
        filename: String,
        mimeType: String,
        bytes: ByteArray,
    ): Result<VaultAttachmentRef> = runCatching {
        session.touchActivity()
        repo.storeEncryptedAttachment(filename, mimeType, bytes)
    }

    suspend fun decryptAttachment(ref: VaultAttachmentRef): Result<ByteArray> = runCatching {
        session.touchActivity()
        repo.readDecryptedAttachment(ref) { sha ->
            api.getVaultBlob(sha).getOrNull()
        }
    }

    private data class Meta(
        val category: String,
        val recoveryKey: String?,
        val busy: Boolean,
        val error: String?,
        val statusMessage: String?,
    )
}
