package com.expressive.files.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

private val ExpressiveLightColorScheme = lightColorScheme(
    primary = Color(0xFF3355E8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDDE2FF),
    onPrimaryContainer = Color(0xFF001458),
    secondary = Color(0xFF565E7D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDBE2FF),
    onSecondaryContainer = Color(0xFF131B38),
    tertiary = Color(0xFF944186),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFD6F4),
    onTertiaryContainer = Color(0xFF390633),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF8F9FF),
    onBackground = Color(0xFF1A1B23),
    surface = Color(0xFFF8F9FF),
    onSurface = Color(0xFF1A1B23),
    surfaceVariant = Color(0xFFE3E1EC),
    onSurfaceVariant = Color(0xFF45464F),
    outline = Color(0xFF767680),
    outlineVariant = Color(0xFFC6C5D0),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F2FA),
    surfaceContainer = Color(0xFFECECF5),
    surfaceContainerHigh = Color(0xFFE6E6EF),
    surfaceContainerHighest = Color(0xFFE0E0E9)
)

private val ExpressiveDarkColorScheme = darkColorScheme(
    primary = Color(0xFFB8C4FF),
    onPrimary = Color(0xFF002388),
    primaryContainer = Color(0xFF1C3AB9),
    onPrimaryContainer = Color(0xFFDDE1FF),
    secondary = Color(0xFFBEC6EB),
    onSecondary = Color(0xFF28304C),
    secondaryContainer = Color(0xFF3E4664),
    onSecondaryContainer = Color(0xFFDAE2FF),
    tertiary = Color(0xFFECB5EE),
    onTertiary = Color(0xFF48204E),
    tertiaryContainer = Color(0xFF613666),
    onTertiaryContainer = Color(0xFFFFD6FE),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF11131A),
    onBackground = Color(0xFFE3E2EC),
    surface = Color(0xFF11131A),
    onSurface = Color(0xFFE3E2EC),
    surfaceVariant = Color(0xFF45464F),
    onSurfaceVariant = Color(0xFFC6C5D0),
    outline = Color(0xFF90909A),
    outlineVariant = Color(0xFF45464F),
    surfaceContainerLowest = Color(0xFF0C0E14),
    surfaceContainerLow = Color(0xFF191B23),
    surfaceContainer = Color(0xFF1E2029),
    surfaceContainerHigh = Color(0xFF282A33),
    surfaceContainerHighest = Color(0xFF33353F)
)

object ExpressiveRadius {
    val Card = 26.dp
    val Sheet = 28.dp
    val InnerContainer = 16.dp
    val Pill = 50.dp
    val MorphPressed = 14.dp
    val MorphActive = 16.dp
}

val LocalExpressiveCornerRadius = compositionLocalOf { 26.dp }

@Composable
fun BouncyFileManagerTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    amoledBlack: Boolean = false,
    dynamicColor: Boolean = true,
    cornerRadiusDp: Float = 26f,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val context = LocalContext.current
    val baseScheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> ExpressiveDarkColorScheme
        else -> ExpressiveLightColorScheme
    }

    val finalScheme = if (darkTheme && amoledBlack) {
        baseScheme.copy(
            background = Color(0xFF000000),
            surface = Color(0xFF000000),
            surfaceContainerLowest = Color(0xFF000000),
            surfaceContainerLow = Color(0xFF121212),
            surfaceContainer = Color(0xFF19191C),
            surfaceContainerHigh = Color(0xFF222228),
            surfaceContainerHighest = Color(0xFF2B2B33)
        )
    } else {
        baseScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    val userRadius = cornerRadiusDp.coerceIn(14f, 32f).dp
    val expressiveShapes = Shapes(
        extraSmall = RoundedCornerShape((userRadius * 0.45f).coerceAtLeast(8.dp)),
        small = CircleShape,
        medium = RoundedCornerShape((userRadius * 0.65f).coerceAtLeast(12.dp)),
        large = RoundedCornerShape(userRadius),
        extraLarge = RoundedCornerShape(28.dp)
    )

    CompositionLocalProvider(LocalExpressiveCornerRadius provides userRadius) {
        MaterialTheme(
            colorScheme = finalScheme,
            shapes = expressiveShapes,
            typography = ExpressiveTypography,
            content = content
        )
    }
}
