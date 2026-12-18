package dev.caraalink.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

/**
 * Dashboard palette in navy, cyan and orange (after the M-DAQ colors): always dark for night
 * driving, cyan when things are fine, orange when something needs you. Names kept from the
 * earlier teal/amber palette so every screen follows without changes.
 */
object Dash {
    val Background = Color(0xFF0B1422)
    val Tile = Color(0xFF122136)
    val TileBorder = Color(0xFF1F3350)
    val Track = Color(0xFF172A44)
    val Teal = Color(0xFF35AFC8)
    val Cyan = Color(0xFF3898EC)
    val Amber = Color(0xFFF7941D)
    val Orange = Color(0xFFF26B1D)
    val Text = Color(0xFFEAF0F8)
    val Muted = Color(0xFF8FA3BF)
    val GlowTeal = Color(0xFF0E2A3C)
    val GlowAmber = Color(0xFF2E1C08)
    val GlowIdle = Color(0xFF0E1B2E)
}

private val Scheme = darkColorScheme(
    primary = Dash.Teal, onPrimary = Color(0xFF04222B),
    primaryContainer = Dash.GlowTeal, onPrimaryContainer = Color(0xFFA5E6F2),
    secondary = Dash.Cyan, onSecondary = Color(0xFF001E36),
    tertiary = Dash.Amber, onTertiary = Color(0xFF1A0F02),
    tertiaryContainer = Dash.GlowAmber, onTertiaryContainer = Color(0xFFFFD39A),
    error = Dash.Amber, onError = Color(0xFF1A0F02),
    background = Dash.Background, onBackground = Dash.Text,
    surface = Dash.Background, onSurface = Dash.Text,
    surfaceVariant = Dash.Track, onSurfaceVariant = Dash.Muted,
    surfaceContainerLowest = Color(0xFF0C1526), surfaceContainerLow = Color(0xFF0F1A2C),
    surfaceContainer = Dash.Tile, surfaceContainerHigh = Color(0xFF172840), surfaceContainerHighest = Color(0xFF1B2E48),
    outline = Dash.TileBorder, outlineVariant = Dash.Track,
)

private val Base = Typography()
private val Type = Base.copy(
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.Bold),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.Bold),
)

@Composable
fun AaBridgeTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Type, content = content)
}
