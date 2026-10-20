package app.papertrail.journal

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import app.papertrail.journal.data.JournalRepository
import app.papertrail.journal.ui.InkView
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Exercises native views and lifecycle on Robolectric, not an emulator or physical device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class ActivityRuntimeTest {
    @Before fun setup() { RuntimeEnvironment.getApplication().deleteDatabase("papertrail.db") }

    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
    private fun views(activity: MainActivity) = descendants(activity.findViewById(android.R.id.content))
    private fun click(activity: MainActivity, text: String) {
        val button = views(activity).filterIsInstance<Button>().single { it.text.toString() == text }
        assertTrue(button.performClick())
    }
    private fun hasText(activity: MainActivity, text: String) = views(activity).filterIsInstance<TextView>().any { it.text.toString() == text }
    private fun fillEditor(activity: MainActivity) {
        val edits = views(activity).filterIsInstance<EditText>()
        assertEquals(2, edits.size)
        edits[0].setText("A remembered day")
        edits[1].setText("Text survives leaving and restoring this page.")
    }

    @Test fun launchCalendarNavigationAndTodayWork() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            assertTrue(hasText(activity, "Papertrail"))
            click(activity, "‹")
            assertTrue(hasText(activity, YearMonth.now().minusMonths(1).format(DateTimeFormatter.ofPattern("MMMM yyyy"))))
            click(activity, "Today")
            assertTrue(hasText(activity, YearMonth.now().format(DateTimeFormatter.ofPattern("MMMM yyyy"))))
            assertTrue(activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.contains(Manifest.permission.INTERNET))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun creatingEditingSwitchingTabsAndBackPersistsPage() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        try {
            click(activity, "+  New entry")
            fillEditor(activity)
            click(activity, "Pen & paper")
            assertEquals(1, views(activity).filterIsInstance<InkView>().size)
            click(activity, "Write text")
            assertTrue(hasText(activity, "Text survives leaving and restoring this page."))
            click(activity, "‹ Back")
            assertTrue(hasText(activity, "A remembered day"))
            JournalRepository(activity).use { repository ->
                val page = repository.listPages().single()
                assertEquals("A remembered day", page.title)
                assertEquals("Text survives leaving and restoring this page.", page.text)
            }
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun savedStateRecreationRestoresEditedPageFromDurableStorage() {
        val first = Robolectric.buildActivity(MainActivity::class.java).setup()
        click(first.get(), "+  New entry")
        fillEditor(first.get())
        val state = Bundle()
        first.pause().saveInstanceState(state).stop().destroy()
        val second = Robolectric.buildActivity(MainActivity::class.java).create(state).start().restoreInstanceState(state).resume().visible()
        try {
            assertTrue(hasText(second.get(), "A remembered day"))
            assertTrue(hasText(second.get(), "Text survives leaving and restoring this page."))
            assertTrue(hasText(second.get(), "Saved on this device"))
        } finally { second.pause().stop().destroy() }
    }

    @Test fun configurationRecreationRetainsEditedText() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            click(controller.get(), "+  New entry")
            fillEditor(controller.get())
            controller.recreate()
            assertTrue(hasText(controller.get(), "A remembered day"))
            assertTrue(hasText(controller.get(), "Text survives leaving and restoring this page."))
        } finally { controller.pause().stop().destroy() }
    }
}
