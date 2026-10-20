package app.papertrail.journal

import android.annotation.TargetApi
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal

/**
 * Optional, device-local biometric privacy gate, not encryption of journal data or exports.
 *
 * Create one per Activity. A new instance always starts locked if the preference is enabled.
 * Call [lock] when the app leaves the foreground, including while authentication is pending,
 * and [cancelAuthentication] when destroying the Activity. Never save an unlocked session in
 * a Bundle. The Activity owns its lock screen, content visibility and FLAG_SECURE.
 *
 * All methods and callbacks run on the main thread. A lifecycle cancellation deliberately
 * does not call the result callback, so an obsolete Activity cannot redraw private content.
 */
class AppLock internal constructor(
    context: Context,
    private val authenticator: Authenticator
) {
    constructor(activity: Activity) : this(activity, PlatformAuthenticator(activity))

    data class Result(val success: Boolean, val message: String? = null)

    internal interface Authenticator {
        /** Null means authentication can be attempted, not that it has succeeded. */
        fun unavailableReason(): String?
        fun authenticate(title: String, callback: (Result) -> Unit): CancellationSignal
    }

    private val preferences = context.getSharedPreferences(PREFERENCE_FILE, Context.MODE_PRIVATE)

    var enabled: Boolean = runCatching { preferences.getBoolean(PREFERENCE_KEY, false) }.getOrDefault(true)
        private set
    var isLocked: Boolean = enabled
        private set
    val isAuthenticating: Boolean get() = pending != null

    private class Attempt(var cancellation: CancellationSignal? = null)
    private var pending: Attempt? = null

    fun unavailableReason(): String? = authenticator.unavailableReason()

    /** Only a successful platform biometric result can turn the persisted preference on. */
    fun enable(callback: (Boolean, String?) -> Unit) {
        if (enabled) {
            unlock(callback)
            return
        }
        authenticate("Turn on biometric lock", callback) {
            if (persistEnabled(true)) {
                isLocked = false
                Result(true)
            } else Result(false, "Could not save the lock setting. Biometric lock is still off.")
        }
    }

    fun unlock(callback: (Boolean, String?) -> Unit) {
        if (!enabled || !isLocked) {
            callback(true, null)
            return
        }
        authenticate("Unlock Papertrail", callback) {
            isLocked = false
            Result(true)
        }
    }

    /** Disabling the gate requires fresh authentication, even within an unlocked session. */
    fun disable(callback: (Boolean, String?) -> Unit) {
        if (!enabled) {
            callback(true, null)
            return
        }
        authenticate("Turn off biometric lock", callback) {
            if (persistEnabled(false)) {
                isLocked = false
                Result(true)
            } else Result(false, "Could not save the lock setting. Biometric lock is still on.")
        }
    }

    fun lock() {
        isLocked = enabled
        cancelAuthentication()
    }

    /** Invalidates callbacks first, including a success that arrives after cancellation. */
    fun cancelAuthentication() {
        val old = pending
        pending = null
        old?.cancellation?.cancel()
    }

    private fun authenticate(title: String, callback: (Boolean, String?) -> Unit, onSuccess: () -> Result) {
        if (pending != null) {
            callback(false, "Biometric authentication is already in progress.")
            return
        }
        unavailableReason()?.let {
            callback(false, it)
            return
        }
        val attempt = Attempt()
        pending = attempt
        try {
            val cancellation = authenticator.authenticate(title) { result ->
                if (pending === attempt) {
                    pending = null
                    val finalResult = if (result.success) onSuccess() else result
                    callback(finalResult.success, finalResult.message)
                }
            }
            attempt.cancellation = cancellation
            // Also handles a synchronous completion or lifecycle cancellation during setup.
            if (pending !== attempt) cancellation.cancel()
        } catch (_: SecurityException) {
            finishFailedAttempt(attempt, callback, "Biometric authentication is unavailable on this device.")
        } catch (_: RuntimeException) {
            finishFailedAttempt(attempt, callback, "Could not start biometric authentication. Please try again.")
        }
    }

    private fun finishFailedAttempt(attempt: Attempt, callback: (Boolean, String?) -> Unit, message: String) {
        if (pending === attempt) {
            pending = null
            callback(false, message)
        }
    }

    private fun persistEnabled(value: Boolean): Boolean {
        val saved = runCatching { preferences.edit().putBoolean(PREFERENCE_KEY, value).commit() }.getOrDefault(false)
        if (saved) {
            enabled = value
        } else {
            // SharedPreferences may update its memory cache even when the disk commit fails.
            // Restore the previous choice so a newly created Activity does not see a false success.
            runCatching { preferences.edit().putBoolean(PREFERENCE_KEY, enabled).commit() }
        }
        return saved
    }

    companion object {
        internal const val PREFERENCE_FILE = "privacy"
        internal const val PREFERENCE_KEY = "biometric_lock_enabled"
        internal fun unsupportedVersionReason(sdk: Int): String? = if (sdk < 28)
            "Biometric lock requires Android 9 or newer. You can still use Papertrail without it."
        else null
    }

    private class PlatformAuthenticator(private val activity: Activity) : Authenticator {
        override fun unavailableReason(): String? {
            unsupportedVersionReason(Build.VERSION.SDK_INT)?.let { return it }
            return try {
                val keyguard = activity.getSystemService(KeyguardManager::class.java)
                if (keyguard?.isDeviceSecure != true) {
                    "Set up a device screen lock and enroll a fingerprint or face in Android Settings first."
                } else if (Build.VERSION.SDK_INT >= 29) {
                    availabilityOnAndroid10()
                } else {
                    // API 28 has no BiometricManager. Let BiometricPrompt report hardware and
                    // enrollment errors rather than incorrectly assuming fingerprint-only hardware.
                    null
                }
            } catch (_: RuntimeException) {
                "Biometric authentication is unavailable on this device."
            }
        }

        @TargetApi(29)
        @Suppress("DEPRECATION")
        private fun availabilityOnAndroid10(): String? {
            val manager = activity.getSystemService(BiometricManager::class.java)
                ?: return "This device does not support biometric authentication."
            val status = if (Build.VERSION.SDK_INT >= 30)
                manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            else manager.canAuthenticate()
            return when (status) {
                BiometricManager.BIOMETRIC_SUCCESS -> null
                BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ->
                    "Enroll a fingerprint or face in Android Settings before turning on biometric lock."
                BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE ->
                    "This device does not support biometric authentication."
                BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE ->
                    "Biometric authentication is temporarily unavailable. Please try again later."
                else -> "Biometric authentication is unavailable. Check your device security settings and updates."
            }
        }

        @TargetApi(28)
        override fun authenticate(title: String, callback: (Result) -> Unit): CancellationSignal {
            check(Build.VERSION.SDK_INT >= 28)
            val cancellation = CancellationSignal()
            val builder = BiometricPrompt.Builder(activity)
                .setTitle(title)
                .setSubtitle("Use your enrolled fingerprint or face")
                .setNegativeButton("Cancel", activity.mainExecutor) { _, _ ->
                    callback(Result(false, "Authentication canceled."))
                }
            if (Build.VERSION.SDK_INT >= 30) {
                // Deliberately exclude DEVICE_CREDENTIAL: cancellation or a PIN must not unlock.
                builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            }
            // API 28–29 default to biometrics only; do not enable device credential fallback.
            builder.build().authenticate(cancellation, activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        callback(Result(true))
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        val message = when (errorCode) {
                            BiometricPrompt.BIOMETRIC_ERROR_CANCELED,
                            BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED -> "Authentication canceled."
                            BiometricPrompt.BIOMETRIC_ERROR_NO_BIOMETRICS ->
                                "Enroll a fingerprint or face in Android Settings, then try again."
                            BiometricPrompt.BIOMETRIC_ERROR_HW_NOT_PRESENT ->
                                "This device does not support biometric authentication."
                            BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT,
                            BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT_PERMANENT ->
                                "Biometrics are locked by Android. Unlock your device, then try again."
                            else -> errString.toString().ifBlank {
                                "Biometric authentication failed. Please try again."
                            }
                        }
                        callback(Result(false, message))
                    }
                    // A non-matching scan is not success or a terminal error. Android keeps its
                    // prompt open for another attempt while the journal remains locked.
                })
            return cancellation
        }
    }
}
