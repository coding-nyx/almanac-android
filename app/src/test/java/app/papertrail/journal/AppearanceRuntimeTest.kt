package app.papertrail.journal

import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import app.papertrail.journal.data.JournalRepository
import app.papertrail.journal.ui.InkView
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowAlertDialog
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** Native Android theme/lifecycle coverage on a JVM, not a physical-device test. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@LooperMode(LooperMode.Mode.PAUSED)
class AppearanceRuntimeTest {
    private val app get() = RuntimeEnvironment.getApplication()
    @Before fun setup() {
        clearPreference()
        app.deleteDatabase("papertrail.db")
    }
    @After fun cleanup() { clearPreference() }
    private fun clearPreference() { app.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().clear().commit() }
    private fun descendants(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) } else emptyList()
    private fun views(activity: MainActivity) = descendants(activity.findViewById(android.R.id.content))
    private fun click(activity: MainActivity, text: String) {
        assertTrue(views(activity).filterIsInstance<Button>().single { it.text.toString() == text }.performClick())
    }
    private fun dialog(activity: MainActivity): AlertDialog {
        click(activity, "Theme")
        return ShadowAlertDialog.getLatestAlertDialog().also { assertTrue(it.isShowing) }
    }
    private fun choose(activity: MainActivity, mode: Appearance.Mode) {
        val dialog = dialog(activity)
        val list = dialog.listView
        list.performItemClick(list.getChildAt(mode.ordinal), mode.ordinal, list.adapter.getItemId(mode.ordinal))
        shadowOf(Looper.getMainLooper()).idle()
    }
    private fun assertPalette(activity: MainActivity, dark: Boolean) {
        val palette = Appearance.palette(dark)
        val root = (activity.findViewById<ViewGroup>(android.R.id.content)).getChildAt(0)
        assertEquals(palette.background, (root.background as ColorDrawable).color)
        assertEquals(palette.background, activity.window.statusBarColor)
        assertEquals(palette.background, activity.window.navigationBarColor)
        val flag = activity.window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        assertEquals(if (dark) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR, flag)
    }

    @Test fun systemFollowsDeviceNightConfigurationAndOverridesIgnoreIt() {
        for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
            val configuration = Configuration(app.resources.configuration).apply {
                uiMode = Configuration.UI_MODE_TYPE_NORMAL or night
            }
            val context = app.createConfigurationContext(configuration)
            assertTrue(Appearance.save(context, Appearance.Mode.SYSTEM))
            assertEquals(night == Configuration.UI_MODE_NIGHT_YES, Appearance.isDark(context))
            assertTrue(Appearance.save(context, Appearance.Mode.LIGHT))
            assertFalse(Appearance.isDark(context))
            assertTrue(Appearance.save(context, Appearance.Mode.DARK))
            assertTrue(Appearance.isDark(context))
        }
    }

    @Test fun lightAndDarkPersistAcrossActivityRecreationAndFreshContext() {
        for (mode in listOf(Appearance.Mode.LIGHT, Appearance.Mode.DARK)) {
            assertTrue(Appearance.save(app, mode))
            val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
            try {
                assertPalette(controller.get(), mode == Appearance.Mode.DARK)
                controller.recreate()
                assertPalette(controller.get(), mode == Appearance.Mode.DARK)
                val fresh = controller.get().createConfigurationContext(Configuration(app.resources.configuration))
                assertEquals(mode, Appearance.mode(fresh))
            } finally { controller.pause().stop().destroy() }
        }
    }

    @Test fun invalidStoredPreferenceSafelyFallsBackToSystem() {
        app.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("theme_mode", "future-mode").commit()
        assertEquals(Appearance.Mode.SYSTEM, Appearance.mode(app))
    }

    @Test fun nativeThemeDialogListsAllModesAndUsesDarkTheme() {
        Appearance.save(app, Appearance.Mode.DARK)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            assertPalette(activity, true)
            val heading = views(activity).filterIsInstance<TextView>().single { it.text.toString() == "Papertrail" }
            assertEquals(Appearance.palette(true).text, heading.currentTextColor)
            val dialog = dialog(activity)
            assertEquals(listOf("System · follow device", "Light", "Dark"),
                (0 until dialog.listView.adapter.count).map { dialog.listView.adapter.getItem(it).toString() })
            assertEquals(Appearance.Mode.DARK.ordinal, dialog.listView.checkedItemPosition)
            // isLightTheme became a public attribute in API 29; check actual API 28 colors.
            val attrs = dialog.context.obtainStyledAttributes(intArrayOf(
                android.R.attr.colorBackground, android.R.attr.textColorPrimary
            ))
            try {
                val background = attrs.getColor(0, Color.WHITE)
                val foreground = attrs.getColorStateList(1)!!.defaultColor
                assertTrue("Native dialog background must be dark", Color.luminance(background) < 0.1f)
                assertTrue("Native dialog text must be light", Color.luminance(foreground) > 0.5f)
                assertTrue("Native dialog text contrast must be at least 4.5:1",
                    (Color.luminance(foreground) + 0.05f) / (Color.luminance(background) + 0.05f) >= 4.5f)
            } finally { attrs.recycle() }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            assertEquals(Appearance.Mode.DARK, Appearance.mode(activity))
        } finally { controller.pause().stop().destroy() }
    }

    @Test fun selectingThemeSavesTextAndPreservesDateInkAndSelectedTab() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            var activity = controller.get()
            click(activity, "‹")
            click(activity, "1")
            val date = YearMonth.now().minusMonths(1).atDay(1)
            click(activity, "+  New entry")
            val editors = views(activity).filterIsInstance<EditText>()
            editors[0].setText("A remembered day")
            editors[1].setText("Keep this text through every theme change.")
            click(activity, "Pen & paper")
            val ink = views(activity).filterIsInstance<InkView>().single()
            ink.layout(0, 0, 500, 700)
            ink.stylusOnly = false
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP).forEachIndexed { index, action ->
                val event = MotionEvent.obtain(1L, 2L + index, action, 50f + index * 40f, 100f, 0)
                try { assertTrue(ink.onTouchEvent(event)) } finally { event.recycle() }
            }
            choose(activity, Appearance.Mode.DARK)
            activity = controller.get()
            assertEquals(Appearance.Mode.DARK, Appearance.mode(activity))
            assertPalette(activity, true)
            assertTrue(views(activity).filterIsInstance<InkView>().single().darkPaper)
            assertTrue(views(activity).filterIsInstance<TextView>().any {
                it.text.toString() == date.format(DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy"))
            })
            val saved = JournalRepository(activity).use { it.listPages().single() }
            assertEquals(date.toString(), saved.date)
            assertEquals("A remembered day", saved.title)
            assertEquals("Keep this text through every theme change.", saved.text)
            assertEquals(1, saved.strokes.size)
            click(activity, "Write text")
            val restored = views(activity).filterIsInstance<EditText>()
            assertEquals(saved.text, restored[1].text.toString())
            assertEquals(Appearance.palette(true).text, restored[1].currentTextColor)
            assertEquals(Appearance.palette(true).surface, (restored[1].background as GradientDrawable).color!!.defaultColor)
            choose(activity, Appearance.Mode.LIGHT)
            activity = controller.get()
            assertPalette(activity, false)
            assertEquals(saved.text, views(activity).filterIsInstance<EditText>()[1].text.toString())
            JournalRepository(activity).use { assertEquals(listOf(saved), it.listPages()) }
            click(activity, "‹ Back")
            assertTrue(views(activity).filterIsInstance<TextView>().any {
                it.text.toString() == date.format(DateTimeFormatter.ofPattern("MMM d · EEEE"))
            })
        } finally { controller.pause().stop().destroy() }
    }
}
