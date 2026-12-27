package com.jarvis.assistant.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

@Immutable
data class JarvisPalette(
    val background: Color,
    val foreground: Color,
    val secondary: Color,
    val hairline: Color,
    val isDark: Boolean
)

val LocalJarvisPalette = staticCompositionLocalOf {
    JarvisPalette(
        background = PureBlack,
        foreground = PureWhite,
        secondary = MidGray,
        hairline = DarkHairline,
        isDark = true
    )
}

private val MonochromeDarkScheme = darkColorScheme(
    primary = PureWhite,
    onPrimary = PureBlack,
    secondary = MidGray,
    onSecondary = PureBlack,
    background = PureBlack,
    onBackground = PureWhite,
    surface = PureBlack,
    onSurface = PureWhite,
    surfaceVariant = PureBlack,
    onSurfaceVariant = MidGray,
    outline = DarkHairline,
    outlineVariant = DarkHairline
)

private val MonochromeLightScheme = lightColorScheme(
    primary = PureBlack,
    onPrimary = PureWhite,
    secondary = MidGray,
    onSecondary = PureWhite,
    background = PureWhite,
    onBackground = PureBlack,
    surface = PureWhite,
    onSurface = PureBlack,
    surfaceVariant = PureWhite,
    onSurfaceVariant = MidGray,
    outline = LightHairline,
    outlineVariant = LightHairline
)

@Composable
fun JarvisTheme(
    darkTheme: Boolean,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) {
        JarvisPalette(PureBlack, PureWhite, MidGray, DarkHairline, isDark = true)
    } else {
        JarvisPalette(PureWhite, PureBlack, MidGray, LightHairline, isDark = false)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalJarvisPalette provides palette) {
        MaterialTheme(
            colorScheme = if (darkTheme) MonochromeDarkScheme else MonochromeLightScheme,
            typography = JarvisTypography,
            content = content
        )
    }
}
