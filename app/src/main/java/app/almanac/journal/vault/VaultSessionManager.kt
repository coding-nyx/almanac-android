package app.almanac.journal.vault

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class VaultSessionState(
    val isUnlocked: Boolean = false,
    val biometricEnrolled: Boolean = false,
    val unlockedAtMs: Long? = null,
)

class VaultSessionManager(
    context: Context? = null,
    private val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val prefs: SharedPreferences? =
        context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var vmk: ByteArray? = null

    @Volatile
    private var lastActivityMs: Long = 0L

    private val _state = MutableStateFlow(
        VaultSessionState(
            isUnlocked = false,
            biometricEnrolled = hasBiometricWrappedVmk(),
        ),
    )
    val state: StateFlow<VaultSessionState> = _state.asStateFlow()

    @Synchronized
    fun setUnlockedVmk(rawVmk: ByteArray) {
        clearVmkLocked()
        vmk = rawVmk.copyOf()
        val now = clockMs()
        lastActivityMs = now
        _state.value = _state.value.copy(
            isUnlocked = true,
            unlockedAtMs = now,
        )
    }

    @Synchronized
    fun currentVmk(): ByteArray? {
        val active = vmk ?: return null
        val now = clockMs()
        if (now - lastActivityMs > idleTimeoutMs) {
            lock()
            return null
        }
        lastActivityMs = now
        return active.copyOf()
    }

    @Synchronized
    fun touchActivity() {
        if (vmk != null) {
            val now = clockMs()
            if (now - lastActivityMs > idleTimeoutMs) {
                lock()
            } else {
                lastActivityMs = now
            }
        }
    }

    @Synchronized
    fun lock() {
        clearVmkLocked()
        _state.value = _state.value.copy(
            isUnlocked = false,
            unlockedAtMs = null,
        )
    }

    private fun clearVmkLocked() {
        vmk?.let { Arrays.fill(it, 0) }
        vmk = null
        lastActivityMs = 0L
    }

    fun hasBiometricWrappedVmk(): Boolean {
        val p = prefs ?: return false
        return !p.getString(KEY_BIO_VMK_CT, null).isNullOrBlank() &&
            !p.getString(KEY_BIO_VMK_IV, null).isNullOrBlank()
    }

    fun createBiometricEncryptCipher(): Cipher? = runCatching {
        val key = getOrCreateBiometricKey()
        Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key)
        }
    }.getOrNull()

    fun createBiometricDecryptCipher(): Cipher? = runCatching {
        val p = prefs ?: return null
        val ivB64 = p.getString(KEY_BIO_VMK_IV, null) ?: return null
        val iv = VaultCrypto.fromBase64(ivB64)
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = ks.getKey(BIOMETRIC_KEY_ALIAS, null) as? SecretKey ?: return null
        Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        }
    }.getOrNull()

    @Synchronized
    fun persistBiometricWrappedVmk(authedEncryptCipher: Cipher): Boolean {
        val active = vmk ?: return false
        val p = prefs ?: return false
        return runCatching {
            val ct = authedEncryptCipher.doFinal(active)
            val iv = authedEncryptCipher.iv
            p.edit()
                .putString(KEY_BIO_VMK_CT, VaultCrypto.toBase64(ct))
                .putString(KEY_BIO_VMK_IV, VaultCrypto.toBase64(iv))
                .commit()
            _state.value = _state.value.copy(biometricEnrolled = true)
            true
        }.getOrDefault(false)
    }

    @Synchronized
    fun unlockWithBiometricCipher(authedDecryptCipher: Cipher): Boolean {
        val p = prefs ?: return false
        val ctB64 = p.getString(KEY_BIO_VMK_CT, null) ?: return false
        return runCatching {
            val plain = authedDecryptCipher.doFinal(VaultCrypto.fromBase64(ctB64))
            try {
                setUnlockedVmk(plain)
            } finally {
                Arrays.fill(plain, 0)
            }
            true
        }.getOrDefault(false)
    }

    fun clearBiometricEnrollment() {
        prefs?.edit()
            ?.remove(KEY_BIO_VMK_CT)
            ?.remove(KEY_BIO_VMK_IV)
            ?.commit()
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(BIOMETRIC_KEY_ALIAS)) ks.deleteEntry(BIOMETRIC_KEY_ALIAS)
        }
        _state.value = _state.value.copy(biometricEnrolled = false)
    }

    private fun getOrCreateBiometricKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(BIOMETRIC_KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                BIOMETRIC_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
                .build(),
        )
        return gen.generateKey()
    }

    companion object {
        const val DEFAULT_IDLE_TIMEOUT_MS = 5 * 60 * 1000L
        private const val PREFS_NAME = "almanac_vault_bio_v1"
        private const val KEY_BIO_VMK_CT = "bio_vmk_ct"
        private const val KEY_BIO_VMK_IV = "bio_vmk_iv"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val BIOMETRIC_KEY_ALIAS = "almanac_vault_vmk_bio_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
