package org.readera.openreadera.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

import org.readera.openreadera.data.model.AppThemeMode

private val LightColorScheme = lightColorScheme(
    primary = PrimaryLight,
    surfaceTint = PrimaryLight,
    onPrimary = OnPrimaryLight,
    primaryContainer = PrimaryContainerLight,
    onPrimaryContainer = OnPrimaryContainerLight,
    secondary = SecondaryLight,
    onSecondary = OnSecondaryLight,
    secondaryContainer = SecondaryContainerLight,
    onSecondaryContainer = OnSecondaryContainerLight,
    tertiary = TertiaryLight,
    onTertiary = OnTertiaryLight,
    tertiaryContainer = TertiaryContainerLight,
    onTertiaryContainer = OnTertiaryContainerLight,
    background = BackgroundLight,
    onBackground = OnBackgroundLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    surfaceContainerLowest = SurfaceContainerLowestLight,
    surfaceContainerLow = SurfaceContainerLowLight,
    surfaceContainer = SurfaceContainerLight,
    surfaceContainerHigh = SurfaceContainerHighLight,
    surfaceContainerHighest = SurfaceContainerHighestLight,
    surfaceDim = SurfaceDimLight,
    surfaceBright = SurfaceBrightLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
    inverseSurface = InverseSurfaceLight,
    inverseOnSurface = InverseOnSurfaceLight,
    inversePrimary = InversePrimaryLight,
    scrim = ScrimLight
)

private val DarkColorScheme = darkColorScheme(
    primary = PrimaryDark,
    surfaceTint = PrimaryDark,
    onPrimary = OnPrimaryDark,
    primaryContainer = PrimaryContainerDark,
    onPrimaryContainer = OnPrimaryContainerDark,
    secondary = SecondaryDark,
    onSecondary = OnSecondaryDark,
    secondaryContainer = SecondaryContainerDark,
    onSecondaryContainer = OnSecondaryContainerDark,
    tertiary = TertiaryDark,
    onTertiary = OnTertiaryDark,
    tertiaryContainer = TertiaryContainerDark,
    onTertiaryContainer = OnTertiaryContainerDark,
    background = BackgroundDark,
    onBackground = OnBackgroundDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    surfaceContainerLowest = SurfaceContainerLowestDark,
    surfaceContainerLow = SurfaceContainerLowDark,
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = SurfaceContainerHighDark,
    surfaceContainerHighest = SurfaceContainerHighestDark,
    surfaceDim = SurfaceDimDark,
    surfaceBright = SurfaceBrightDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
    inverseSurface = InverseSurfaceDark,
    inverseOnSurface = InverseOnSurfaceDark,
    inversePrimary = InversePrimaryDark,
    scrim = ScrimDark
)

private val OledColorScheme = darkColorScheme(
    primary = PrimaryDark,
    surfaceTint = PrimaryDark,
    onPrimary = OnPrimaryDark,
    primaryContainer = Color(0xFF003C36),
    onPrimaryContainer = Color(0xFFF0F0F0),
    secondary = SecondaryDark,
    onSecondary = OnSecondaryDark,
    secondaryContainer = Color(0xFF22383D),
    onSecondaryContainer = Color(0xFFF0F0F0),
    tertiary = TertiaryOled,
    onTertiary = OnTertiaryOled,
    tertiaryContainer = TertiaryContainerOled,
    onTertiaryContainer = OnTertiaryContainerOled,
    background = BackgroundOled,
    onBackground = OnBackgroundOled,
    surface = SurfaceOled,
    onSurface = OnSurfaceOled,
    surfaceVariant = SurfaceVariantOled,
    onSurfaceVariant = OnSurfaceVariantOled,
    surfaceContainerLowest = SurfaceContainerLowestOled,
    surfaceContainerLow = SurfaceContainerLowOled,
    surfaceContainer = SurfaceContainerOled,
    surfaceContainerHigh = SurfaceContainerHighOled,
    surfaceContainerHighest = SurfaceContainerHighestOled,
    surfaceDim = BackgroundOled,
    surfaceBright = SurfaceContainerHighestOled,
    outline = OutlineOled,
    outlineVariant = OutlineVariantOled,
    error = ErrorOled,
    onError = OnErrorOled,
    errorContainer = ErrorContainerOled,
    onErrorContainer = OnErrorContainerOled,
    inverseSurface = InverseSurfaceOled,
    inverseOnSurface = InverseOnSurfaceOled,
    inversePrimary = InversePrimaryOled,
    scrim = ScrimOled
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OpenReadEraTheme(
    appThemeMode: AppThemeMode = AppThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val isSystemDark = isSystemInDarkTheme()
    val isDark = when (appThemeMode) {
        AppThemeMode.SYSTEM -> isSystemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.OLED -> true
    }

    val colorScheme = when {
        appThemeMode == AppThemeMode.OLED -> OledColorScheme
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        isDark -> DarkColorScheme
        else -> LightColorScheme
    }

    // Keep large reading surfaces neutral even with vivid Android wallpaper colors.
    val neutral = if (isDark) DarkColorScheme else LightColorScheme
    val scheme = if (dynamicColor && appThemeMode != AppThemeMode.OLED && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        colorScheme.copy(
            background = neutral.background, onBackground = neutral.onBackground,
            surface = neutral.surface, onSurface = neutral.onSurface,
            surfaceContainerLowest = neutral.surfaceContainerLowest,
            surfaceContainerLow = neutral.surfaceContainerLow,
            surfaceContainer = neutral.surfaceContainer,
            surfaceContainerHigh = neutral.surfaceContainerHigh,
            surfaceContainerHighest = neutral.surfaceContainerHighest,
            surfaceVariant = neutral.surfaceVariant, onSurfaceVariant = neutral.onSurfaceVariant,
            surfaceDim = neutral.surfaceDim, surfaceBright = neutral.surfaceBright,
            outlineVariant = neutral.outlineVariant
        )
    } else colorScheme
    MaterialExpressiveTheme(
        colorScheme = scheme,
        typography = Typography,
        shapes = AxiomShapes,
        content = content
    )
}

// Shape roles are shared across light, dark, dynamic and OLED palettes.
private val AxiomShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp)
)
