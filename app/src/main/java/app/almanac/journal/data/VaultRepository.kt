package app.almanac.journal.data

import android.content.Context
import androidx.room.withTransaction
import app.almanac.journal.data.db.AlmanacDatabase
import app.almanac.journal.data.db.EntryEntity
import app.almanac.journal.data.db.SyncOutboxEntity
import app.almanac.journal.data.db.VaultBlobEntity
import app.almanac.journal.data.db.VaultItemEntity
import app.almanac.journal.data.db.VaultKeyringEntity
import app.almanac.journal.sync.SyncJson
import app.almanac.journal.vault.VaultAttachmentRef
import app.almanac.journal.vault.VaultCrypto
import app.almanac.journal.vault.VaultEncryptedEnvelope
import app.almanac.journal.vault.VaultItemPlaintext
import app.almanac.journal.vault.VaultJson
import app.almanac.journal.vault.VaultKeyringData
import app.almanac.journal.vault.VaultSessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.Arrays
import java.util.UUID

object VaultCategories {
    val ALL = listOf(
        "gov_id",
        "financial",
        "insurance",
        "medical",
        "emergency",
        "credential",
        "document",
        "note",
    )

    fun label(cat: String): String = when (cat) {
        "gov_id" -> "Gov IDs"
        "financial" -> "Financial"
        "insurance" -> "Insurance"
        "medical" -> "Medical"
        "emergency" -> "Emergency"
        "credential" -> "Credentials"
        "document" -> "Documents"
        "note" -> "Secure Notes"
        else -> cat
    }
}

data class DecryptedVaultRecord(
    val entity: VaultItemEntity,
    val plaintext: VaultItemPlaintext?,
    val error: String? = null,
)

class VaultRepository(
    private val context: Context,
    private val db: AlmanacDatabase,
    private val session: VaultSessionManager,
) {
    private val blobsDir: File
        get() = File(context.applicationContext.filesDir, "vault_blobs").apply { mkdirs() }

    fun observeKeyring(): Flow<VaultKeyringEntity?> = db.vaultDao().observeKeyring()

    fun observeActiveItems(): Flow<List<VaultItemEntity>> = db.vaultDao().observeActiveItems()

    suspend fun getKeyring(): VaultKeyringEntity? = db.vaultDao().getKeyring()

    suspend fun setupVault(passphrase: String): String = withContext(Dispatchers.Default) {
        require(passphrase.length >= 10) { "Passphrase must be at least 10 characters." }
        val existing = db.vaultDao().getKeyring()
        require(existing == null) { "Vault keyring already exists." }
        val created = VaultCrypto.createVaultKeyring(passphrase)
        val now = System.currentTimeMillis()
        val entity = created.keyring.toEntity(revision = 0, createdAt = now, updatedAt = now)
        try {
            db.withTransaction {
                db.vaultDao().upsertKeyring(entity)
                enqueueOutbox("vault_keyring", "keyring", now)
            }
            session.setUnlockedVmk(created.vmk)
            created.recoveryKey
        } finally {
            Arrays.fill(created.vmk, 0)
        }
    }

    suspend fun unlockWithPassphrase(passphrase: String): Boolean = withContext(Dispatchers.Default) {
        val kr = db.vaultDao().getKeyring() ?: return@withContext false
        runCatching {
            val vmk = VaultCrypto.unlockVaultKeyring(passphrase, kr.toData())
            try {
                session.setUnlockedVmk(vmk)
            } finally {
                Arrays.fill(vmk, 0)
            }
            true
        }.getOrDefault(false)
    }

    suspend fun unlockWithRecoveryKey(recoveryKey: String): Boolean = withContext(Dispatchers.Default) {
        val kr = db.vaultDao().getKeyring() ?: return@withContext false
        runCatching {
            val vmk = VaultCrypto.unlockWithRecoveryKey(recoveryKey, kr.toData())
            try {
                session.setUnlockedVmk(vmk)
            } finally {
                Arrays.fill(vmk, 0)
            }
            true
        }.getOrDefault(false)
    }

    suspend fun rotatePassphrase(
        newPassphrase: String,
        rotateRecoveryKey: Boolean = false,
    ): String? = withContext(Dispatchers.Default) {
        require(newPassphrase.length >= 10) { "Passphrase must be at least 10 characters." }
        val vmk = session.currentVmk() ?: error("Vault is locked")
        val kr = db.vaultDao().getKeyring() ?: error("Vault keyring missing")
        try {
            val (nextData, newRecKey) = VaultCrypto.rotatePassphrase(
                vmk = vmk,
                current = kr.toData(),
                newPassphrase = newPassphrase,
                rotateRecoveryKey = rotateRecoveryKey,
            )
            val now = System.currentTimeMillis()
            val updated = nextData.toEntity(
                revision = kr.revision,
                createdAt = kr.createdAt,
                updatedAt = now,
            )
            db.withTransaction {
                db.vaultDao().upsertKeyring(updated)
                enqueueOutbox("vault_keyring", "keyring", now)
            }
            newRecKey
        } finally {
            Arrays.fill(vmk, 0)
        }
    }

    suspend fun decryptItems(items: List<VaultItemEntity>): List<DecryptedVaultRecord> =
        withContext(Dispatchers.Default) {
            val vmk = session.currentVmk() ?: return@withContext emptyList()
            try {
                items.map { entity ->
                    runCatching {
                        val env = VaultJson.decodeFromString<VaultEncryptedEnvelope>(entity.encryptedEnvelopeJson)
                        val aadId = entity.conflictOfId ?: entity.id
                        val plain = VaultCrypto.decryptVaultItem(vmk, aadId, env)
                        DecryptedVaultRecord(entity = entity, plaintext = plain)
                    }.getOrElse { err ->
                        DecryptedVaultRecord(entity = entity, plaintext = null, error = err.message ?: "Decrypt failed")
                    }
                }
            } finally {
                Arrays.fill(vmk, 0)
            }
        }

    suspend fun saveItem(
        id: String? = null,
        category: String,
        scope: String = "personal",
        starred: Boolean = false,
        expiresOn: String? = null,
        plaintext: VaultItemPlaintext,
    ): VaultItemEntity = withContext(Dispatchers.Default) {
        val vmk = session.currentVmk() ?: error("Vault is locked")
        try {
            val existing = id?.let { db.vaultDao().getItem(it) }
            val itemId = existing?.id ?: (id ?: UUID.randomUUID().toString())
            val now = System.currentTimeMillis()
            val envelope = VaultCrypto.encryptVaultItem(vmk, itemId, plaintext)
            val envJson = VaultJson.encodeToString(envelope)
            val fps = plaintext.attachments.map { it.sha256 }.distinct()
            val entity = VaultItemEntity(
                id = itemId,
                category = category,
                scope = scope,
                starred = starred,
                expiresOn = expiresOn?.takeIf { it.isNotBlank() },
                encryptedEnvelopeJson = envJson,
                attachmentFingerprintsJson = SyncJson.encodeToString(fps),
                conflictOfId = null,
                revision = existing?.revision ?: 0L,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                deletedAt = null,
                syncState = EntryEntity.SYNC_PENDING_UPSERT,
            )
            db.withTransaction {
                db.vaultDao().upsertItem(entity)
                enqueueOutbox("vault_item", itemId, now)
            }
            entity
        } finally {
            Arrays.fill(vmk, 0)
        }
    }

    suspend fun archiveItem(id: String) {
        val existing = db.vaultDao().getItem(id) ?: return
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.vaultDao().upsertItem(
                existing.copy(
                    deletedAt = now,
                    updatedAt = now,
                    syncState = EntryEntity.SYNC_PENDING_DELETE,
                ),
            )
            enqueueOutbox("vault_item", id, now)
        }
    }

    suspend fun storeEncryptedAttachment(
        filename: String,
        mimeType: String,
        plainBytes: ByteArray,
    ): VaultAttachmentRef = withContext(Dispatchers.IO) {
        val enc = VaultCrypto.encryptVaultBlob(plainBytes)
        val outFile = File(blobsDir, "${enc.sha256}.enc")
        outFile.writeBytes(enc.ciphertext)
        val blobEntity = VaultBlobEntity(
            sha256 = enc.sha256,
            localPath = outFile.absolutePath,
            byteSize = enc.ciphertext.size,
            syncedToServer = false,
            createdAt = System.currentTimeMillis(),
        )
        db.vaultDao().insertBlobIgnore(blobEntity)
        VaultAttachmentRef(
            sha256 = enc.sha256,
            filename = filename,
            mimeType = mimeType,
            byteSize = plainBytes.size,
            keyB64 = enc.keyB64,
            nonceB64 = enc.nonceB64,
        )
    }

    suspend fun readDecryptedAttachment(
        ref: VaultAttachmentRef,
        fetchRemote: (suspend (String) -> ByteArray?)? = null,
    ): ByteArray = withContext(Dispatchers.IO) {
        val local = db.vaultDao().getBlob(ref.sha256)
        val cipherBytes = if (local != null && File(local.localPath).exists()) {
            File(local.localPath).readBytes()
        } else {
            val downloaded = fetchRemote?.invoke(ref.sha256)
                ?: error("Encrypted attachment not available offline.")
            val outFile = File(blobsDir, "${ref.sha256}.enc")
            outFile.writeBytes(downloaded)
            db.vaultDao().upsertBlob(
                VaultBlobEntity(
                    sha256 = ref.sha256,
                    localPath = outFile.absolutePath,
                    byteSize = downloaded.size,
                    syncedToServer = true,
                    createdAt = System.currentTimeMillis(),
                ),
            )
            downloaded
        }
        VaultCrypto.decryptVaultBlob(cipherBytes, ref.keyB64, ref.nonceB64, ref.sha256)
    }

    fun blobFile(sha256: String): File = File(blobsDir, "$sha256.enc")

    private suspend fun enqueueOutbox(entityType: String, entityId: String, nowMs: Long) {
        val existing = db.syncDao().findOutbox(entityType, entityId)
        if (existing != null) {
            db.syncDao().deleteOutboxByMutationId(existing.mutationId)
        }
        db.syncDao().upsertOutbox(
            SyncOutboxEntity(
                mutationId = UUID.randomUUID().toString(),
                entityType = entityType,
                entityId = entityId,
                changedChannels = "",
                payloadJson = "{}",
                createdAt = existing?.createdAt ?: nowMs,
            ),
        )
    }
}

fun VaultKeyringEntity.toData(): VaultKeyringData = VaultKeyringData(
    version = version,
    kdf = kdf,
    kdfIterations = kdfIterations,
    saltB64 = saltB64,
    wrappedVmkB64 = wrappedVmkB64,
    vmkNonceB64 = vmkNonceB64,
    keyCheckB64 = keyCheckB64,
    keyCheckNonceB64 = keyCheckNonceB64,
    recoverySaltB64 = recoverySaltB64,
    recoveryWrappedVmkB64 = recoveryWrappedVmkB64,
    recoveryNonceB64 = recoveryNonceB64,
)

fun VaultKeyringData.toEntity(
    revision: Long,
    createdAt: Long,
    updatedAt: Long,
    syncState: String = EntryEntity.SYNC_PENDING_UPSERT,
): VaultKeyringEntity = VaultKeyringEntity(
    id = 1,
    version = version,
    kdf = kdf,
    kdfIterations = kdfIterations,
    saltB64 = saltB64,
    wrappedVmkB64 = wrappedVmkB64,
    vmkNonceB64 = vmkNonceB64,
    keyCheckB64 = keyCheckB64,
    keyCheckNonceB64 = keyCheckNonceB64,
    recoverySaltB64 = recoverySaltB64,
    recoveryWrappedVmkB64 = recoveryWrappedVmkB64,
    recoveryNonceB64 = recoveryNonceB64,
    revision = revision,
    createdAt = createdAt,
    updatedAt = updatedAt,
    syncState = syncState,
)
