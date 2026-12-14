package app.almanac.journal.security

import android.content.Context
import android.content.SharedPreferences
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LockState(
    val enabled: Boolean,
    val isLocked: Boolean,
    val allowDeviceCredential: Boolean = false,
    val isAuthenticating: Boolean = false,
)

interface BiometricDriverCallback {
    fun onSuccess()
    fun onError(message: String)
}

interface BiometricDriver {
    fun unavailableReason(allowDeviceCredential: Boolean): String?
    fun authenticate(
        activity: FragmentActivity,
        title: String,
        allowDeviceCredential: Boolean,
        callback: BiometricDriverCallback,
    ): () -> Unit
}

class AndroidBiometricDriver(private val context: Context) : BiometricDriver {
    private val appContext = context.applicationContext

    private fun authenticators(allowDeviceCredential: Boolean): Int =
        if (allowDeviceCredential) {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
        }

    override fun unavailableReason(allowDeviceCredential: Boolean): String? {
        val manager = BiometricManager.from(appContext)
        return when (manager.canAuthenticate(authenticators(allowDeviceCredential))) {
            BiometricManager.BIOMETRIC_SUCCESS -> null
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ->
                "This device does not support biometric authentication."
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                "Biometric authentication is temporarily unavailable."
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
                "Enroll a fingerprint, face, or screen lock in Android Settings first."
            else -> "Biometric authentication is unavailable on this device."
        }
    }

    override fun authenticate(
        activity: FragmentActivity,
        title: String,
        allowDeviceCredential: Boolean,
        callback: BiometricDriverCallback,
    ): () -> Unit {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    callback.onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    callback.onError(errString.toString().ifBlank { "Authentication cancelled" })
                }

                override fun onAuthenticationFailed() {
                    // Prompt remains open for retry until user cancels or locks out.
                }
            },
        )
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle("Almanac")
            .setAllowedAuthenticators(authenticators(allowDeviceCredential))
        if (!allowDeviceCredential) {
            builder.setNegativeButtonText("Cancel")
        }
        prompt.authenticate(builder.build())
        return { prompt.cancelAuthentication() }
    }
}

class AppLockManager(
    private val prefs: SharedPreferences,
    private val driver: BiometricDriver,
) {
    constructor(context: Context) : this(
        prefs = context.applicationContext.getSharedPreferences(PREFERENCE_FILE, Context.MODE_PRIVATE),
        driver = AndroidBiometricDriver(context.applicationContext),
    )

    private var activeCancel: (() -> Unit)? = null
    private var activeToken: Any? = null

    private val _state = MutableStateFlow(readInitialState())
    val state: StateFlow<LockState> = _state.asStateFlow()

    private fun readInitialState(): LockState {
        // Fail closed: corrupted or unreadable boolean preference must lock the app.
        val enabled = runCatching { prefs.getBoolean(KEY_ENABLED, false) }.getOrDefault(true)
        val allowCred = runCatching { prefs.getBoolean(KEY_ALLOW_DEVICE_CREDENTIAL, false) }.getOrDefault(false)
        return LockState(
            enabled = enabled,
            isLocked = enabled,
            allowDeviceCredential = allowCred,
            isAuthenticating = false,
        )
    }

    fun unavailableReason(): String? = driver.unavailableReason(_state.value.allowDeviceCredential)

    fun setAllowDeviceCredential(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ALLOW_DEVICE_CREDENTIAL, enabled).commit()
        _state.value = _state.value.copy(allowDeviceCredential = enabled)
    }

    fun enable(activity: FragmentActivity, onResult: (Boolean, String?) -> Unit) {
        if (_state.value.enabled) {
            unlock(activity, onResult)
            return
        }
        authenticate(activity, "Turn on Almanac lock", onResult) {
            val saved = runCatching { prefs.edit().putBoolean(KEY_ENABLED, true).commit() }.getOrDefault(false)
            if (saved) {
                _state.value = _state.value.copy(enabled = true, isLocked = false, isAuthenticating = false)
                true to null
            } else {
                runCatching { prefs.edit().putBoolean(KEY_ENABLED, false).commit() }
                _state.value = _state.value.copy(enabled = false, isAuthenticating = false)
                false to "Could not save lock preference."
            }
        }
    }

    fun unlock(activity: FragmentActivity, onResult: (Boolean, String?) -> Unit) {
        val current = _state.value
        if (!current.enabled || !current.isLocked) {
            onResult(true, null)
            return
        }
        authenticate(activity, "Unlock Almanac", onResult) {
            _state.value = _state.value.copy(isLocked = false, isAuthenticating = false)
            true to null
        }
    }

    fun disable(activity: FragmentActivity, onResult: (Boolean, String?) -> Unit) {
        if (!_state.value.enabled) {
            onResult(true, null)
            return
        }
        authenticate(activity, "Turn off Almanac lock", onResult) {
            val saved = runCatching { prefs.edit().putBoolean(KEY_ENABLED, false).commit() }.getOrDefault(false)
            if (saved) {
                _state.value = _state.value.copy(enabled = false, isLocked = false, isAuthenticating = false)
                true to null
            } else {
                _state.value = _state.value.copy(isAuthenticating = false)
                false to "Could not update lock preference."
            }
        }
    }

    fun lock() {
        cancelAuthentication()
        _state.value = _state.value.copy(isLocked = _state.value.enabled, isAuthenticating = false)
    }

    fun cancelAuthentication() {
        val cancel = activeCancel
        activeCancel = null
        activeToken = null
        if (_state.value.isAuthenticating) {
            _state.value = _state.value.copy(isAuthenticating = false)
        }
        cancel?.invoke()
    }

    private fun authenticate(
        activity: FragmentActivity,
        title: String,
        onResult: (Boolean, String?) -> Unit,
        onSuccess: () -> Pair<Boolean, String?>,
    ) {
        if (activeToken != null) {
            onResult(false, "Authentication already in progress.")
            return
        }
        val allowCred = _state.value.allowDeviceCredential
        driver.unavailableReason(allowCred)?.let { reason ->
            onResult(false, reason)
            return
        }
        val token = Any()
        activeToken = token
        _state.value = _state.value.copy(isAuthenticating = true)
        try {
            val cancel = driver.authenticate(
                activity = activity,
                title = title,
                allowDeviceCredential = allowCred,
                callback = object : BiometricDriverCallback {
                    override fun onSuccess() {
                        if (activeToken !== token) return
                        activeToken = null
                        activeCancel = null
                        val (ok, msg) = onSuccess()
                        onResult(ok, msg)
                    }

                    override fun onError(message: String) {
                        if (activeToken !== token) return
                        activeToken = null
                        activeCancel = null
                        _state.value = _state.value.copy(isAuthenticating = false)
                        onResult(false, message)
                    }
                },
            )
            if (activeToken === token) {
                activeCancel = cancel
            } else {
                cancel()
            }
        } catch (t: Throwable) {
            if (activeToken === token) {
                activeToken = null
                activeCancel = null
                _state.value = _state.value.copy(isAuthenticating = false)
                onResult(false, t.message ?: "Biometric authentication failed.")
            }
        }
    }

    companion object {
        private const val PREFERENCE_FILE = "almanac_privacy_lock"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_ALLOW_DEVICE_CREDENTIAL = "allow_device_credential"
    }
}
