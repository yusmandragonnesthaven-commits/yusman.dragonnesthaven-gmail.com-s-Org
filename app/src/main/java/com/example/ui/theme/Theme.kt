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
import com.example.data.model.DarkModePreference
import java.util.Calendar

private val JelajahLightColors = lightColorScheme(
    primary = DeepTeal,
    onPrimary = Color.White,
    primaryContainer = MintMist,
    onPrimaryContainer = DeepTeal,
    secondary = Terracotta,
    onSecondary = Color.White,
    secondaryContainer = TerracottaSoft,
    onSecondaryContainer = Color(0xFF5D2212),
    tertiary = GoldenAmber,
    onTertiary = InkDark,
    tertiaryContainer = AmberSoft,
    onTertiaryContainer = Color(0xFF4A3706),
    background = SandCream,
    onBackground = InkDark,
    surface = WarmPaper,
    onSurface = InkDark,
    surfaceVariant = SandSurfaceVariant,
    onSurfaceVariant = InkMuted,
    error = AlertRed,
    onError = Color.White,
    errorContainer = AlertRedContainer,
    onErrorContainer = Color(0xFF6B1414),
    outline = Color(0xFFD5CEC2)
)

private val JelajahDarkColors = darkColorScheme(
    primary = DarkMint,
    onPrimary = Color(0xFF042624),
    primaryContainer = Color(0xFF14423E),
    onPrimaryContainer = MintMist,
    secondary = TerracottaDark,
    onSecondary = Color(0xFF3E1308),
    secondaryContainer = Color(0xFF5C281A),
    onSecondaryContainer = TerracottaSoft,
    tertiary = GoldenAmber,
    onTertiary = InkDark,
    tertiaryContainer = Color(0xFF473712),
    onTertiaryContainer = AmberSoft,
    background = NightSlate,
    onBackground = CreamText,
    surface = NightCard,
    onSurface = CreamText,
    surfaceVariant = NightSurfaceVariant,
    onSurfaceVariant = MutedNightText,
    error = Color(0xFFFF8A8A),
    onError = Color(0xFF470C0C),
    errorContainer = Color(0xFF5E1B1B),
    onErrorContainer = Color(0xFFFFDADA),
    outline = Color(0xFF2D423F)
)

val JelajahShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

fun isNightHoursNow(): Boolean {
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    return hour >= 18 || hour < 6
}

@Composable
fun JelajahTheme(
    darkModePreference: DarkModePreference = DarkModePreference.AUTO,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (darkModePreference) {
        DarkModePreference.DARK -> true
        DarkModePreference.LIGHT -> false
        DarkModePreference.AUTO -> systemDark || isNightHoursNow()
    }

    MaterialTheme(
        colorScheme = if (useDark) JelajahDarkColors else JelajahLightColors,
        typography = JelajahTypography,
        shapes = JelajahShapes,
        content = content
    )
}
