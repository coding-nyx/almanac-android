package app.almanac.journal.theme

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import app.almanac.journal.ink.InkColorToken
import app.almanac.journal.ui.theme.AlmanacColors
import app.almanac.journal.ui.theme.AppearancePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AlmanacThemeTest {
    @Test
    fun allSemanticInkTokensMeetWcagAAOnPaperObsidianAndOledCanvas() {
        val paperCanvas = 0xFFFCF9F2.toInt()
        val obsidianCanvas = 0xFF131412.toInt()
        val oledCanvas = 0xFF050505.toInt()
        InkColorToken.entries.forEach { token ->
            val paperC = AlmanacColors.contrast(AlmanacColors.inkArgb(token, dark = false), paperCanvas)
            val obsidianC = AlmanacColors.contrast(AlmanacColors.inkArgb(token, dark = true), obsidianCanvas)
            val oledC = AlmanacColors.contrast(AlmanacColors.inkArgb(token, dark = true), oledCanvas)
            assertTrue("Paper contrast failed for $token: $paperC", paperC >= 4.5)
            assertTrue("Obsidian contrast failed for $token: $obsidianC", obsidianC >= 4.5)
            assertTrue("OLED contrast failed for $token: $oledC", oledC >= 4.5)
        }
    }

    @Test
    fun appearancePrefsPersistsAndResolvesDarkAndOledModes() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(AppearancePrefs.Mode.SYSTEM, AppearancePrefs.mode(ctx))
        assertTrue(AppearancePrefs.save(ctx, AppearancePrefs.Mode.DARK))
        assertEquals(AppearancePrefs.Mode.DARK, AppearancePrefs.mode(ctx))
        assertTrue(AppearancePrefs.isDark(AppearancePrefs.Mode.DARK, Configuration.UI_MODE_NIGHT_NO))
        assertFalse(AppearancePrefs.isDark(AppearancePrefs.Mode.LIGHT, Configuration.UI_MODE_NIGHT_YES))

        assertTrue(AppearancePrefs.save(ctx, AppearancePrefs.Mode.OLED))
        assertEquals(AppearancePrefs.Mode.OLED, AppearancePrefs.mode(ctx))
        assertTrue(AppearancePrefs.isDark(AppearancePrefs.Mode.OLED, Configuration.UI_MODE_NIGHT_NO))
        assertTrue(AppearancePrefs.isOled(AppearancePrefs.Mode.OLED))
        assertFalse(AppearancePrefs.isOled(AppearancePrefs.Mode.DARK))
    }
}
