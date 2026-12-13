package dev.voicevox.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** VOICEVOX のイメージカラー（緑系）に寄せた配色。 */
private val VoicevoxGreen = Color(0xFF3EBE8B)
private val VoicevoxGreenDark = Color(0xFF2A8F68)
private val VoicevoxAccent = Color(0xFFFF7F9E)

private val LightColors =
    lightColorScheme(
        primary = VoicevoxGreenDark,
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD3F5E6),
        onPrimaryContainer = Color(0xFF062B1E),
        secondary = VoicevoxAccent,
        onSecondary = Color.White,
        surface = Color(0xFFFBFDFB),
        background = Color(0xFFF6FAF8),
    )

private val DarkColors =
    darkColorScheme(
        primary = VoicevoxGreen,
        onPrimary = Color(0xFF04231A),
        primaryContainer = Color(0xFF1D4B3A),
        onPrimaryContainer = Color(0xFFC9F3E0),
        secondary = VoicevoxAccent,
        onSecondary = Color(0xFF3A0E1B),
        surface = Color(0xFF15201C),
        background = Color(0xFF101815),
    )

@Composable
fun VoicevoxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
