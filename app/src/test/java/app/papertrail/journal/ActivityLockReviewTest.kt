package app.papertrail.journal

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import app.papertrail.journal.data.JournalPage
import app.papertrail.journal.data.JournalRepository
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/** Independent activity integration review. Simulated lifecycle, not device/sensor testing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class ActivityLockReviewTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun prefs() = context.getSharedPreferences(AppLock.PREFERENCE_FILE, Context.MODE_PRIVATE)
    @Before fun setup() {
        context.deleteDatabase("papertrail.db")
        prefs().edit().clear().commit()
        context.getSharedPreferences(CheckInReminders.PREFERENCES, Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun cleanup() { prefs().edit().clear().commit() }
    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
    private fun views(activity: MainActivity) = descendants(activity.findViewById(android.R.id.content))
    private fun hasText(activity: MainActivity, text: String) = views(activity).filterIsInstance<TextView>().any { it.text.toString() == text }
    private fun click(activity: MainActivity, text: String) = views(activity).filterIsInstance<Button>().single { it.text.toString() == text }.performClick()
    private fun enablePreference() { prefs().edit().putBoolean(AppLock.PREFERENCE_KEY, true).commit() }
    private class ControlledAuthenticator : AppLock.Authenticator {
        var callback: ((AppLock.Result) -> Unit)? = null
        override fun unavailableReason(): String? = null
        override fun authenticate(title: String, callback: (AppLock.Result) -> Unit): CancellationSignal {
            this.callback = callback
            return CancellationSignal()
        }
    }
    private fun injectLock(activity: MainActivity, lock: AppLock) {
        MainActivity::class.java.getDeclaredField("appLock").apply { isAccessible = true }.set(activity, lock)
    }
    @Test fun coldStartAndSavedEditorRestoreNeverRenderPrivateTextBeforeAuthentication() {
        JournalRepository(context).use { it.savePage(JournalPage("secret-id", "2026-10-20", "Private title", "Private text", emptyList(), 1, 1)) }
        enablePreference()
        val state = Bundle().apply { putString("page", "secret-id") }
        val controller = Robolectric.buildActivity(MainActivity::class.java).create(state).start().resume().visible()
        try {
            assertTrue(hasText(controller.get(), "Unlock journal"))
            assertFalse(hasText(controller.get(), "Private title"))
            assertFalse(hasText(controller.get(), "Private text"))
            assertTrue(views(controller.get()).filterIsInstance<EditText>().isEmpty())
            assertTrue(controller.get().window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun pausingUnlockedEditorHidesContentAndPreservesDurableDraft() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            click(activity, "+  New entry")
            val edits = views(activity).filterIsInstance<EditText>()
            edits[0].setText("Private title")
            edits[1].setText("Unsaved draft survives lock")
            enablePreference()
            val auth = ControlledAuthenticator()
            val lock = AppLock(activity, auth)
            lock.unlock { _, _ -> }
            auth.callback!!(AppLock.Result(true))
            injectLock(activity, lock)
            controller.pause()
            assertTrue(lock.isLocked)
            assertTrue(hasText(activity, "Unlock journal"))
            assertFalse(hasText(activity, "Private title"))
            assertTrue(views(activity).filterIsInstance<EditText>().isEmpty())
            JournalRepository(activity).use { assertEquals("Unsaved draft survives lock", it.listPages().single().text) }
            controller.resume()
            assertTrue(hasText(activity, "Unlock journal"))
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun lockedFilePickerResultIsDeferredAndSurvivesRecreationWithoutExporting() {
        enablePreference()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val result = Intent().setData(Uri.parse("content://review.invalid/journal.json"))
            MainActivity::class.java.getDeclaredMethod("onActivityResult", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java)
                .apply { isAccessible = true }.invoke(activity, 103, Activity.RESULT_OK, result)
            val state = Bundle()
            controller.saveInstanceState(state)
            assertEquals(103, state.getInt("pendingCode"))
            assertEquals(Activity.RESULT_OK, state.getInt("pendingStatus"))
            assertEquals(result.data, state.getParcelable<Intent>("pendingIntent")!!.data)
            assertTrue(hasText(activity, "Unlock journal"))
            controller.recreate()
            assertTrue(hasText(controller.get(), "Unlock journal"))
            assertTrue(views(controller.get()).filterIsInstance<EditText>().isEmpty())
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun lateAuthenticationSuccessAfterPauseCannotRestorePrivateViews() {
        enablePreference()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val auth = ControlledAuthenticator()
            val lock = AppLock(activity, auth)
            injectLock(activity, lock)
            click(activity, "Unlock journal")
            assertNotNull(auth.callback)
            controller.pause()
            auth.callback!!(AppLock.Result(true))
            controller.resume()
            assertTrue(lock.isLocked)
            assertTrue(hasText(activity, "Unlock journal"))
            assertFalse(hasText(activity, "+  New entry"))
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun enabledLockProtectsDialogWindowsAndDismissesThemOnPause() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            enablePreference()
            val auth = ControlledAuthenticator()
            val lock = AppLock(activity, auth)
            lock.unlock { _, _ -> }
            auth.callback!!(AppLock.Result(true))
            injectLock(activity, lock)
            click(activity, "Settings")
            val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
            assertTrue(dialog.isShowing)
            assertTrue(dialog.window!!.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
            controller.pause()
            assertFalse(dialog.isShowing)
            assertTrue(hasText(activity, "Unlock journal"))
            controller.resume()
        } finally { controller.pause().stop().destroy() }
    }

}
