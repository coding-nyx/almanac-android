package app.almanac.journal.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

val LocalAlmanacExtras = staticCompositionLocalOf { LightAlmanacExtras }

@Composable
fun AlmanacTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    oledTheme: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        oledTheme -> OledAlmanacColors
        darkTheme -> DarkAlmanacColors
        else -> LightAlmanacColors
    }
    val extras = when {
        oledTheme -> OledAlmanacExtras
        darkTheme -> DarkAlmanacExtras
        else -> LightAlmanacExtras
    }

    CompositionLocalProvider(LocalAlmanacExtras provides extras) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AlmanacTypography,
            content = content,
        )
    }
}
