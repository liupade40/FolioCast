package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.prefs.ThemeMode

private val PaperLightColorScheme = lightColorScheme(
    primary = TerracottaPrimary,
    onPrimary = Color.White,
    primaryContainer = TerracottaContainer,
    onPrimaryContainer = OnTerracottaContainer,
    secondary = SageSecondary,
    onSecondary = Color.White,
    secondaryContainer = SageContainer,
    onSecondaryContainer = OnSageContainer,
    tertiary = OchreTertiary,
    onTertiary = Color.White,
    tertiaryContainer = OchreContainer,
    onTertiaryContainer = SepiaInk,
    background = PaperBackground,
    onBackground = SepiaInk,
    surface = ParchmentSurface,
    onSurface = SepiaInk,
    surfaceVariant = ParchmentElevated,
    onSurfaceVariant = WarmMutedInk,
    outline = WarmDivider,
    outlineVariant = WarmDivider,
    error = ErrorCrimson,
    onError = Color.White
)

private val InkDarkColorScheme = darkColorScheme(
    primary = AmberPrimary,
    onPrimary = Color(0xFF281006),
    primaryContainer = AmberContainer,
    onPrimaryContainer = OnAmberContainer,
    secondary = SageDarkSecondary,
    onSecondary = Color(0xFF0E2316),
    secondaryContainer = SageDarkContainer,
    onSecondaryContainer = OnSageDarkContainer,
    tertiary = Color(0xFFD1A47D),
    onTertiary = Color(0xFF291A0D),
    background = InkBackground,
    onBackground = CreamInk,
    surface = CharcoalSurface,
    onSurface = CreamInk,
    surfaceVariant = CharcoalElevated,
    onSurfaceVariant = WarmGrayInk,
    outline = InkDivider,
    outlineVariant = InkDivider,
    error = ErrorCrimsonDark,
    onError = Color(0xFF2B0B0B)
)

private val EditorialShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun FolioCastTheme(
    themeMode: ThemeMode = ThemeMode.PAPER_LIGHT,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.PAPER_LIGHT -> false
        ThemeMode.INK_DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (isDark) InkDarkColorScheme else PaperLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = FolioCastTypography,
        shapes = EditorialShapes,
        content = content
    )
}
