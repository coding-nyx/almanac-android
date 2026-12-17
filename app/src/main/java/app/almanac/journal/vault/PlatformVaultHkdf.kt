package app.almanac.journal.vault

import kotlinx.serialization.Serializable
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class PlatformVaultEnvelope(
    val v: Int = 2,
    val module: String,
    val iv: String,
    val ct: String,
)

/**
 * RFC 5869 HKDF-SHA256 domain-separated module key derivation + AES-256-GCM codec
 * matching Almanac Platform (`platform/src/vault-hkdf.ts`) byte-for-byte.
 */
object PlatformVaultHkdf {
    private val HKDF_SALT = "almanac-platform-vault-v1".toByteArray(Charsets.UTF_8)
    private val rng = SecureRandom()

    fun deriveModuleKey(rootVmk: ByteArray, moduleId: String): ByteArray {
        require(rootVmk.size == 32) { "Root VMK must be 32 bytes" }
        val info = "almanac:vault:v1:$moduleId".toByteArray(Charsets.UTF_8)
        val prk = hmacSha256(HKDF_SALT, rootVmk)
        val t1Input = ByteArray(info.size + 1)
        System.arraycopy(info, 0, t1Input, 0, info.size)
        t1Input[info.size] = 0x01
        return hmacSha256(prk, t1Input)
    }

    fun encrypt(
        rootVmk: ByteArray,
        moduleId: String,
        aad: String,
        plaintext: String,
        ivOverride: ByteArray? = null,
    ): PlatformVaultEnvelope {
        val moduleKey = deriveModuleKey(rootVmk, moduleId)
        val iv = ivOverride ?: ByteArray(12).also { rng.nextBytes(it) }
        require(iv.size == 12) { "AES-GCM IV must be 12 bytes" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(moduleKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD("$moduleId:$aad".toByteArray(Charsets.UTF_8))
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return PlatformVaultEnvelope(
            v = 2,
            module = moduleId,
            iv = Base64.getEncoder().encodeToString(iv),
            ct = Base64.getEncoder().encodeToString(ct),
        )
    }

    fun decrypt(
        rootVmk: ByteArray,
        moduleId: String,
        aad: String,
        envelope: PlatformVaultEnvelope,
    ): String {
        require(envelope.module == moduleId) {
            "Module mismatch: envelope=${envelope.module} expected=$moduleId"
        }
        val moduleKey = deriveModuleKey(rootVmk, moduleId)
        val iv = Base64.getDecoder().decode(envelope.iv)
        val ct = Base64.getDecoder().decode(envelope.ct)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(moduleKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD("$moduleId:$aad".toByteArray(Charsets.UTF_8))
        val plain = cipher.doFinal(ct)
        return String(plain, Charsets.UTF_8)
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }
}
