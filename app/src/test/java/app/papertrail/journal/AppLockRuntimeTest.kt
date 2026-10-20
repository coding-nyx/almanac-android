package app.papertrail.journal

import android.content.Context
import android.os.CancellationSignal
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Exercises privacy state transitions with controlled biometric results, not a real sensor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AppLockRuntimeTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val preferences get() = context.getSharedPreferences(AppLock.PREFERENCE_FILE, Context.MODE_PRIVATE)

    @Before fun before() { preferences.edit().clear().commit() }
    @After fun after() { preferences.edit().clear().commit() }

    private class FakeAuthenticator : AppLock.Authenticator {
        var reason: String? = null
        val callbacks = mutableListOf<(AppLock.Result) -> Unit>()
        val signals = mutableListOf<CancellationSignal>()
        override fun unavailableReason() = reason
        override fun authenticate(title: String, callback: (AppLock.Result) -> Unit): CancellationSignal {
            callbacks += callback
            return CancellationSignal().also { signals += it }
        }
        fun success(index: Int = callbacks.lastIndex) { callbacks[index](AppLock.Result(true)) }
        fun cancel(index: Int = callbacks.lastIndex) { callbacks[index](AppLock.Result(false, "Authentication canceled.")) }
    }

    @Test fun optInRemainsOffUntilSuccessfulAuthenticationAndPersistsLockedOnRelaunch() {
        val auth = FakeAuthenticator()
        val lock = AppLock(context, auth)
        assertFalse(lock.enabled)
        assertFalse(lock.isLocked)
        var result: AppLock.Result? = null
        lock.enable { success, message -> result = AppLock.Result(success, message) }
        assertTrue(lock.isAuthenticating)
        assertFalse(lock.enabled)
        assertFalse(preferences.getBoolean(AppLock.PREFERENCE_KEY, false))
        assertNull(result)
        auth.success()
        assertTrue(result!!.success)
        assertTrue(lock.enabled)
        assertFalse(lock.isLocked)
        assertFalse(lock.isAuthenticating)
        val relaunched = AppLock(context, FakeAuthenticator())
        assertTrue(relaunched.enabled)
        assertTrue(relaunched.isLocked)
    }

    @Test fun canceledOptInDoesNotEnableAndUnsupportedVersionIsExplained() {
        val auth = FakeAuthenticator()
        val lock = AppLock(context, auth)
        var result: AppLock.Result? = null
        lock.enable { success, message -> result = AppLock.Result(success, message) }
        auth.cancel()
        assertFalse(result!!.success)
        assertFalse(lock.enabled)
        assertFalse(AppLock(context, FakeAuthenticator()).enabled)
        assertTrue(AppLock.unsupportedVersionReason(26)!!.contains("Android 9"))
        assertTrue(AppLock.unsupportedVersionReason(27)!!.contains("Android 9"))
        assertNull(AppLock.unsupportedVersionReason(28))
    }

    @Test fun canceledUnlockStaysLockedAndUnavailableHardwareCannotDisableProtection() {
        preferences.edit().putBoolean(AppLock.PREFERENCE_KEY, true).commit()
        val auth = FakeAuthenticator()
        val lock = AppLock(context, auth)
        var result: AppLock.Result? = null
        lock.unlock { success, message -> result = AppLock.Result(success, message) }
        auth.cancel()
        assertFalse(result!!.success)
        assertTrue(lock.isLocked)
        assertTrue(lock.enabled)
        auth.reason = "No enrolled biometric."
        lock.disable { success, message -> result = AppLock.Result(success, message) }
        assertEquals("No enrolled biometric.", result!!.message)
        assertTrue(lock.enabled)
        assertTrue(lock.isLocked)
        assertEquals(1, auth.callbacks.size)
    }

    @Test fun backgroundingCancelsPendingUnlockAndIgnoresLateSuccess() {
        preferences.edit().putBoolean(AppLock.PREFERENCE_KEY, true).commit()
        val auth = FakeAuthenticator()
        val lock = AppLock(context, auth)
        var callbacks = 0
        lock.unlock { _, _ -> callbacks++ }
        lock.lock()
        assertTrue(auth.signals.single().isCanceled)
        assertFalse(lock.isAuthenticating)
        auth.success()
        assertTrue(lock.isLocked)
        assertEquals(0, callbacks)
        lock.unlock { _, _ -> callbacks++ }
        auth.success()
        assertFalse(lock.isLocked)
        assertEquals(1, callbacks)
        lock.lock()
        assertTrue(lock.isLocked)
    }

    @Test fun obsoleteEnableAndDisableResultsCannotChangePreference() {
        val auth = FakeAuthenticator()
        val lock = AppLock(context, auth)
        lock.enable { _, _ -> }
        lock.lock()
        auth.success()
        assertFalse(lock.enabled)
        lock.enable { _, _ -> }
        auth.success()
        assertTrue(lock.enabled)
        lock.disable { _, _ -> }
        lock.lock()
        auth.success()
        assertTrue(lock.enabled)
        assertTrue(lock.isLocked)
    }

    @Test fun disableNeedsFreshAuthenticationAndCanceledDisableKeepsProtection() {
        preferences.edit().putBoolean(AppLock.PREFERENCE_KEY, true).commit()
        val auth = FakeAuthenticator()
        val lock = AppLock(context, auth)
        lock.unlock { _, _ -> }
        auth.success()
        lock.disable { _, _ -> }
        assertTrue(lock.enabled)
        auth.cancel()
        assertTrue(lock.enabled)
        lock.disable { _, _ -> }
        auth.success()
        assertFalse(lock.enabled)
        assertFalse(lock.isLocked)
        assertFalse(AppLock(context, FakeAuthenticator()).enabled)
    }

    @Test fun duplicateCallbacksAndOverlappingRequestsDoNotChangeResolvedState() {
        val auth = FakeAuthenticator()
        val lock = AppLock(context, auth)
        var calls = 0
        var overlap: AppLock.Result? = null
        lock.enable { _, _ -> calls++ }
        lock.enable { success, message -> overlap = AppLock.Result(success, message) }
        assertFalse(overlap!!.success)
        assertEquals(1, auth.callbacks.size)
        auth.success()
        auth.success()
        auth.cancel()
        assertEquals(1, calls)
        assertTrue(lock.enabled)
        lock.lock()
        auth.success()
        assertTrue(lock.isLocked)
    }
}
