package app.almanac.journal.security

import android.content.Context
import androidx.fragment.app.FragmentActivity
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLockManagerTest {
    private fun mockFragmentActivity(): FragmentActivity =
        Robolectric.buildActivity(FragmentActivity::class.java).create().get()

    private class FakeBiometricDriver(
        private val onAuth: (BiometricDriverCallback) -> Unit,
    ) : BiometricDriver {
        override fun unavailableReason(allowDeviceCredential: Boolean): String? = null

        override fun authenticate(
            activity: FragmentActivity,
            title: String,
            allowDeviceCredential: Boolean,
            callback: BiometricDriverCallback,
        ): () -> Unit {
            onAuth(callback)
            return {}
        }
    }

    @Test
    fun startsLockedWhenEnabledRelocksOnPauseAndRequiresAuthToDisable() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("app_lock_test", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("enabled", true).commit()

        var authSuccessNext = false
        val fakeAuth = FakeBiometricDriver { callback ->
            if (authSuccessNext) callback.onSuccess() else callback.onError("Cancelled")
        }
        val manager = AppLockManager(prefs, fakeAuth)
        assertTrue(manager.state.value.enabled)
        assertTrue(manager.state.value.isLocked)

        authSuccessNext = true
        manager.unlock(mockFragmentActivity()) { _, _ -> }
        assertFalse(manager.state.value.isLocked)

        manager.lock()
        assertTrue(manager.state.value.isLocked)

        authSuccessNext = false
        manager.disable(mockFragmentActivity()) { _, _ -> }
        assertTrue(manager.state.value.enabled)

        authSuccessNext = true
        manager.disable(mockFragmentActivity()) { _, _ -> }
        assertFalse(manager.state.value.enabled)
        assertFalse(manager.state.value.isLocked)
    }

    @Test
    fun corruptedPreferenceFailsClosed() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("app_lock_corrupt", Context.MODE_PRIVATE)
        prefs.edit().putString("enabled", "not-a-boolean").commit()

        val manager = AppLockManager(prefs, FakeBiometricDriver {})
        assertTrue(manager.state.value.enabled)
        assertTrue(manager.state.value.isLocked)
    }
}
