package com.appgrouplab.firstlast.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

private val LightColorScheme = lightColorScheme(
    primary   = GreenFistLast,
    onPrimary = Color.White,
    secondary = GreenFistLast,
    tertiary  = GreenFistLast
)

private val DarkColorScheme = darkColorScheme(
    primary          = GreenFistLastDark,
    onPrimary        = Color(0xFF00390A),
    secondary        = GreenFistLastDark,
    tertiary         = GreenFistLastDark,
    background       = Color(0xFF121212),
    surface          = Color(0xFF1E1F1E),
    surfaceVariant   = Color(0xFF2C2F2C),
    onSurfaceVariant = Color(0xFFC2C8C0)
)

/** Colores propios de FirstLast que no están en el esquema de Material. */
@Immutable
data class FirstLastColors(
    val header: Color,
    val topContainer: Color,
    val topContent: Color,
    val bottomContainer: Color,
    val bottomContent: Color,
)

private val LightExtra = FirstLastColors(
    header          = HeaderGreen,
    topContainer    = TopTeamContainer,
    topContent      = TopTeamContent,
    bottomContainer = BottomTeamContainer,
    bottomContent   = BottomTeamContent,
)

private val DarkExtra = FirstLastColors(
    header          = HeaderGreenDark,
    topContainer    = Color(0xFF1B3D21),
    topContent      = Color(0xFF8FDB98),
    bottomContainer = Color(0xFF4A1F1C),
    bottomContent   = Color(0xFFFFB4AB),
)

val LocalFirstLastColors = staticCompositionLocalOf { LightExtra }

@Composable
fun FirstLastTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(LocalFirstLastColors provides if (darkTheme) DarkExtra else LightExtra) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
            typography  = Typography,
            content     = content
        )
    }
}
