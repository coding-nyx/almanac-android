package app.almanac.journal.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class HubConfig(
    val hubBaseUrl: String = "",
    val bearerToken: String? = null,
    val syncEnabled: Boolean = false,
) {
    val isConfigured: Boolean
        get() = syncEnabled && hubBaseUrl.isNotBlank()
}

interface SecretCipher {
    fun encrypt(plaintext: String): String
    fun decrypt(ciphertext: String): String?
}

class KeystoreSecretCipher(
    private val alias: String = "almanac_hub_config_v1",
) : SecretCipher {
    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    override fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    override fun decrypt(ciphertext: String): String? = runCatching {
        val raw = Base64.decode(ciphertext, Base64.NO_WRAP)
        if (raw.size < 2) return null
        val ivLen = raw[0].toInt() and 0xFF
        if (raw.size < 1 + ivLen) return null
        val iv = raw.copyOfRange(1, 1 + ivLen)
        val encrypted = raw.copyOfRange(1 + ivLen, raw.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }.getOrNull()

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

class NoOpTestCipher : SecretCipher {
    override fun encrypt(plaintext: String): String =
        Base64.encodeToString(plaintext.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

    override fun decrypt(ciphertext: String): String? = runCatching {
        String(Base64.decode(ciphertext, Base64.NO_WRAP), Charsets.UTF_8)
    }.getOrNull()
}

class SecureConfigStore private constructor(
    private val prefs: SharedPreferences?,
    private val cipher: SecretCipher,
    initialConfig: HubConfig,
    initialDeviceId: String,
) {
    private val _config = MutableStateFlow(initialConfig)
    val config: StateFlow<HubConfig> = _config.asStateFlow()

    private var cachedDeviceId: String = initialDeviceId

    constructor(
        context: Context,
        cipher: SecretCipher = KeystoreSecretCipher(),
    ) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        cipher = cipher,
        initialConfig = HubConfig(),
        initialDeviceId = "",
    ) {
        val p = prefs!!
        cachedDeviceId = runCatching { p.getString(KEY_DEVICE_ID, null) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: UUID.randomUUID().toString().also { generated ->
                p.edit().putString(KEY_DEVICE_ID, generated).commit()
            }
        val url = runCatching { p.getString(KEY_HUB_URL, "") }.getOrNull().orEmpty()
        val enabled = runCatching { p.getBoolean(KEY_SYNC_ENABLED, false) }.getOrDefault(false)
        val encToken = runCatching { p.getString(KEY_BEARER_ENC, null) }.getOrNull()
        val token = encToken?.let { cipher.decrypt(it) }
        _config.value = HubConfig(
            hubBaseUrl = normalizeUrl(url),
            bearerToken = token?.takeIf { it.isNotBlank() },
            syncEnabled = enabled,
        )
    }

    fun save(hubBaseUrl: String, bearerToken: String?, syncEnabled: Boolean) {
        val normalizedUrl = normalizeUrl(hubBaseUrl)
        val cleanToken = bearerToken?.trim()?.takeIf { it.isNotEmpty() }
        prefs?.edit()?.apply {
            putString(KEY_HUB_URL, normalizedUrl)
            putBoolean(KEY_SYNC_ENABLED, syncEnabled)
            if (cleanToken != null) {
                putString(KEY_BEARER_ENC, cipher.encrypt(cleanToken))
            } else {
                remove(KEY_BEARER_ENC)
            }
            commit()
        }
        _config.value = HubConfig(
            hubBaseUrl = normalizedUrl,
            bearerToken = cleanToken,
            syncEnabled = syncEnabled,
        )
    }

    fun deviceId(): String = cachedDeviceId

    fun clearCredentials() {
        prefs?.edit()?.apply {
            remove(KEY_BEARER_ENC)
            putBoolean(KEY_SYNC_ENABLED, false)
            commit()
        }
        _config.value = _config.value.copy(bearerToken = null, syncEnabled = false)
    }

    companion object {
        private const val PREFS_NAME = "almanac_secure_hub_config"
        private const val KEY_HUB_URL = "hub_base_url"
        private const val KEY_BEARER_ENC = "bearer_token_enc"
        private const val KEY_SYNC_ENABLED = "sync_enabled"
        private const val KEY_DEVICE_ID = "device_id"

        fun normalizeUrl(raw: String): String = raw.trim().trimEnd('/')

        fun inMemory(
            hubBaseUrl: String = "",
            bearerToken: String? = null,
            syncEnabled: Boolean = false,
            deviceId: String = "test-device-1",
        ): SecureConfigStore = SecureConfigStore(
            prefs = null,
            cipher = NoOpTestCipher(),
            initialConfig = HubConfig(
                hubBaseUrl = normalizeUrl(hubBaseUrl),
                bearerToken = bearerToken?.trim()?.takeIf { it.isNotEmpty() },
                syncEnabled = syncEnabled,
            ),
            initialDeviceId = deviceId,
        )
    }
}
