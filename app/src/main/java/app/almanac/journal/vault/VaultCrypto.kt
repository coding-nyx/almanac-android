package app.almanac.journal.vault

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Arrays
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

val VaultJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Serializable
data class VaultEncryptedEnvelope(
    val version: Int = 1,
    val cipher: String = "aes-256-gcm",
    val kdf: String = "pbkdf2-sha256",
    @SerialName("aad_version") val aadVersion: String = "almanac-vault-item-v1",
    @SerialName("wrapped_dek_b64") val wrappedDekB64: String,
    @SerialName("dek_nonce_b64") val dekNonceB64: String,
    @SerialName("nonce_b64") val nonceB64: String,
    @SerialName("ciphertext_b64") val ciphertextB64: String,
)

@Serializable
data class VaultKeyringData(
    val version: Int = 1,
    val kdf: String = "pbkdf2-sha256",
    val kdfIterations: Int = VaultCrypto.KDF_ITERATIONS,
    val saltB64: String,
    val wrappedVmkB64: String,
    val vmkNonceB64: String,
    val keyCheckB64: String,
    val keyCheckNonceB64: String,
    val recoverySaltB64: String,
    val recoveryWrappedVmkB64: String,
    val recoveryNonceB64: String,
)

@Serializable
data class VaultField(
    val label: String,
    val value: String,
    val sensitive: Boolean = true,
)

@Serializable
data class VaultAttachmentRef(
    val sha256: String,
    val filename: String,
    val mimeType: String,
    val byteSize: Int,
    val keyB64: String,
    val nonceB64: String,
)

@Serializable
data class VaultItemPlaintext(
    val title: String,
    val issuer: String? = null,
    val identifier: String? = null,
    val fields: List<VaultField> = emptyList(),
    val notesMarkdown: String = "",
    val tags: List<String> = emptyList(),
    val attachments: List<VaultAttachmentRef> = emptyList(),
)

data class CreatedKeyring(
    val keyring: VaultKeyringData,
    val vmk: ByteArray,
    val recoveryKey: String,
)

data class EncryptedVaultBlob(
    val ciphertext: ByteArray,
    val sha256: String,
    val keyB64: String,
    val nonceB64: String,
)

object VaultCrypto {
    const val KDF_ITERATIONS = 310_000
    const val BLOB_MAX_BYTES = 10_485_760
    const val VMK_AAD = "almanac-vault-vmk-v1"
    const val RECOVERY_AAD = "almanac-vault-recovery-v1"
    const val KEYCHECK_AAD = "almanac-vault-keycheck-v1"
    const val KEYCHECK_SENTINEL = "ALMANAC_VAULT_OK_V1"
    const val DEK_AAD_PREFIX = "almanac-vault-dek-v1:"
    const val ITEM_AAD_PREFIX = "almanac-vault-item-v1:"
    const val BLOB_AAD_PREFIX = "almanac-vault-blob-v1:"

    private const val RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val rng = SecureRandom()

    fun randomBytes(len: Int): ByteArray = ByteArray(len).also { rng.nextBytes(it) }

    fun toBase64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    fun fromBase64(b64: String): ByteArray = Base64.getDecoder().decode(b64)

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun generateRecoveryKey(): String {
        val raw = randomBytes(32)
        val chars = CharArray(32) { i -> RECOVERY_ALPHABET[raw[i].toInt() and 31] }
        return (0 until 32 step 4).joinToString("-") { start -> String(chars, start, 4) }
    }

    fun normalizeRecoveryKey(raw: String): String =
        raw.uppercase().filter { it in 'A'..'Z' || it in '2'..'9' }

    fun deriveKekBytes(
        secret: String,
        salt: ByteArray,
        iterations: Int = KDF_ITERATIONS,
    ): ByteArray {
        val normalized = Normalizer.normalize(secret, Normalizer.Form.NFC)
        val chars = normalized.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            Arrays.fill(chars, '\u0000')
        }
    }

    fun aesGcmEncrypt(
        rawKey: ByteArray,
        nonce: ByteArray,
        plaintext: ByteArray,
        aad: String,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(plaintext)
    }

    fun aesGcmDecrypt(
        rawKey: ByteArray,
        nonce: ByteArray,
        ciphertext: ByteArray,
        aad: String,
    ): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(rawKey, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
        return cipher.doFinal(ciphertext)
    }

    fun createVaultKeyring(
        passphrase: String,
        iterations: Int = KDF_ITERATIONS,
        vmkBytes: ByteArray? = null,
        salt: ByteArray? = null,
        vmkNonce: ByteArray? = null,
        keyCheckNonce: ByteArray? = null,
        recoveryKey: String? = null,
        recoverySalt: ByteArray? = null,
        recoveryNonce: ByteArray? = null,
    ): CreatedKeyring {
        val vmk = vmkBytes?.copyOf() ?: randomBytes(32)
        val s = salt ?: randomBytes(16)
        val vn = vmkNonce ?: randomBytes(12)
        val kcn = keyCheckNonce ?: randomBytes(12)
        val recKey = recoveryKey ?: generateRecoveryKey()
        val rs = recoverySalt ?: randomBytes(16)
        val rn = recoveryNonce ?: randomBytes(12)

        val kek = deriveKekBytes(passphrase, s, iterations)
        val wrappedVmk = try {
            aesGcmEncrypt(kek, vn, vmk, VMK_AAD)
        } finally {
            Arrays.fill(kek, 0)
        }

        val recKek = deriveKekBytes(normalizeRecoveryKey(recKey), rs, iterations)
        val recWrappedVmk = try {
            aesGcmEncrypt(recKek, rn, vmk, RECOVERY_AAD)
        } finally {
            Arrays.fill(recKek, 0)
        }

        val keyCheck = aesGcmEncrypt(
            vmk,
            kcn,
            KEYCHECK_SENTINEL.toByteArray(Charsets.UTF_8),
            KEYCHECK_AAD,
        )

        return CreatedKeyring(
            keyring = VaultKeyringData(
                version = 1,
                kdf = "pbkdf2-sha256",
                kdfIterations = iterations,
                saltB64 = toBase64(s),
                wrappedVmkB64 = toBase64(wrappedVmk),
                vmkNonceB64 = toBase64(vn),
                keyCheckB64 = toBase64(keyCheck),
                keyCheckNonceB64 = toBase64(kcn),
                recoverySaltB64 = toBase64(rs),
                recoveryWrappedVmkB64 = toBase64(recWrappedVmk),
                recoveryNonceB64 = toBase64(rn),
            ),
            vmk = vmk,
            recoveryKey = recKey,
        )
    }

    fun verifyVmk(vmk: ByteArray, keyring: VaultKeyringData): Boolean = runCatching {
        val check = aesGcmDecrypt(
            vmk,
            fromBase64(keyring.keyCheckNonceB64),
            fromBase64(keyring.keyCheckB64),
            KEYCHECK_AAD,
        )
        check.toString(Charsets.UTF_8) == KEYCHECK_SENTINEL
    }.getOrDefault(false)

    fun unlockVaultKeyring(passphrase: String, keyring: VaultKeyringData): ByteArray {
        val kek = deriveKekBytes(passphrase, fromBase64(keyring.saltB64), keyring.kdfIterations)
        return try {
            val vmk = aesGcmDecrypt(
                kek,
                fromBase64(keyring.vmkNonceB64),
                fromBase64(keyring.wrappedVmkB64),
                VMK_AAD,
            )
            if (!verifyVmk(vmk, keyring)) {
                Arrays.fill(vmk, 0)
                throw IllegalArgumentException("Invalid vault passphrase")
            }
            vmk
        } finally {
            Arrays.fill(kek, 0)
        }
    }

    fun unlockWithRecoveryKey(recoveryKey: String, keyring: VaultKeyringData): ByteArray {
        val recKek = deriveKekBytes(
            normalizeRecoveryKey(recoveryKey),
            fromBase64(keyring.recoverySaltB64),
            keyring.kdfIterations,
        )
        return try {
            val vmk = aesGcmDecrypt(
                recKek,
                fromBase64(keyring.recoveryNonceB64),
                fromBase64(keyring.recoveryWrappedVmkB64),
                RECOVERY_AAD,
            )
            if (!verifyVmk(vmk, keyring)) {
                Arrays.fill(vmk, 0)
                throw IllegalArgumentException("Invalid recovery key")
            }
            vmk
        } finally {
            Arrays.fill(recKek, 0)
        }
    }

    fun rotatePassphrase(
        vmk: ByteArray,
        current: VaultKeyringData,
        newPassphrase: String,
        rotateRecoveryKey: Boolean = false,
    ): Pair<VaultKeyringData, String?> {
        val s = randomBytes(16)
        val vn = randomBytes(12)
        val kek = deriveKekBytes(newPassphrase, s, current.kdfIterations)
        val wrappedVmk = try {
            aesGcmEncrypt(kek, vn, vmk, VMK_AAD)
        } finally {
            Arrays.fill(kek, 0)
        }

        var recSaltB64 = current.recoverySaltB64
        var recWrappedB64 = current.recoveryWrappedVmkB64
        var recNonceB64 = current.recoveryNonceB64
        var newRecKey: String? = null

        if (rotateRecoveryKey) {
            newRecKey = generateRecoveryKey()
            val rs = randomBytes(16)
            val rn = randomBytes(12)
            val rKek = deriveKekBytes(normalizeRecoveryKey(newRecKey), rs, current.kdfIterations)
            val rWrapped = try {
                aesGcmEncrypt(rKek, rn, vmk, RECOVERY_AAD)
            } finally {
                Arrays.fill(rKek, 0)
            }
            recSaltB64 = toBase64(rs)
            recWrappedB64 = toBase64(rWrapped)
            recNonceB64 = toBase64(rn)
        }

        return current.copy(
            saltB64 = toBase64(s),
            wrappedVmkB64 = toBase64(wrappedVmk),
            vmkNonceB64 = toBase64(vn),
            recoverySaltB64 = recSaltB64,
            recoveryWrappedVmkB64 = recWrappedB64,
            recoveryNonceB64 = recNonceB64,
        ) to newRecKey
    }

    fun encryptVaultItem(
        vmk: ByteArray,
        itemId: String,
        plaintext: VaultItemPlaintext,
        dek: ByteArray? = null,
        dekNonce: ByteArray? = null,
        itemNonce: ByteArray? = null,
    ): VaultEncryptedEnvelope {
        val itemDek = dek?.copyOf() ?: randomBytes(32)
        val dn = dekNonce ?: randomBytes(12)
        val inonce = itemNonce ?: randomBytes(12)
        return try {
            val wrappedDek = aesGcmEncrypt(vmk, dn, itemDek, "$DEK_AAD_PREFIX$itemId")
            val payloadBytes = VaultJson.encodeToString(plaintext).toByteArray(Charsets.UTF_8)
            val ciphertext = aesGcmEncrypt(itemDek, inonce, payloadBytes, "$ITEM_AAD_PREFIX$itemId")
            VaultEncryptedEnvelope(
                version = 1,
                cipher = "aes-256-gcm",
                kdf = "pbkdf2-sha256",
                aadVersion = "almanac-vault-item-v1",
                wrappedDekB64 = toBase64(wrappedDek),
                dekNonceB64 = toBase64(dn),
                nonceB64 = toBase64(inonce),
                ciphertextB64 = toBase64(ciphertext),
            )
        } finally {
            Arrays.fill(itemDek, 0)
        }
    }

    fun decryptVaultItem(
        vmk: ByteArray,
        itemId: String,
        envelope: VaultEncryptedEnvelope,
    ): VaultItemPlaintext {
        val itemDek = aesGcmDecrypt(
            vmk,
            fromBase64(envelope.dekNonceB64),
            fromBase64(envelope.wrappedDekB64),
            "$DEK_AAD_PREFIX$itemId",
        )
        return try {
            val plainBytes = aesGcmDecrypt(
                itemDek,
                fromBase64(envelope.nonceB64),
                fromBase64(envelope.ciphertextB64),
                "$ITEM_AAD_PREFIX$itemId",
            )
            VaultJson.decodeFromString<VaultItemPlaintext>(plainBytes.toString(Charsets.UTF_8))
        } finally {
            Arrays.fill(itemDek, 0)
        }
    }

    fun encryptVaultBlob(plainBytes: ByteArray): EncryptedVaultBlob {
        require(plainBytes.size <= BLOB_MAX_BYTES - 1024) { "Attachment exceeds 10 MiB limit" }
        val key = randomBytes(32)
        val nonce = randomBytes(12)
        return try {
            val ciphertext = aesGcmEncrypt(key, nonce, plainBytes, BLOB_AAD_PREFIX)
            EncryptedVaultBlob(
                ciphertext = ciphertext,
                sha256 = sha256Hex(ciphertext),
                keyB64 = toBase64(key),
                nonceB64 = toBase64(nonce),
            )
        } finally {
            Arrays.fill(key, 0)
        }
    }

    fun decryptVaultBlob(
        ciphertext: ByteArray,
        keyB64: String,
        nonceB64: String,
        expectedSha256: String? = null,
    ): ByteArray {
        if (expectedSha256 != null) {
            val actual = sha256Hex(ciphertext)
            require(actual == expectedSha256) {
                "Vault blob SHA-256 mismatch: expected $expectedSha256, got $actual"
            }
        }
        val key = fromBase64(keyB64)
        return try {
            aesGcmDecrypt(key, fromBase64(nonceB64), ciphertext, BLOB_AAD_PREFIX)
        } finally {
            Arrays.fill(key, 0)
        }
    }
}
