package pt.checkinoffline.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF163960),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD4E5FF),
    onPrimaryContainer = Color(0xFF001C38),
    secondary = Color(0xFF285DA1),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD5E4FF),
    onSecondaryContainer = Color(0xFF001B3D),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA6CAFF),
    onPrimary = Color(0xFF00315A),
    primaryContainer = Color(0xFF174974),
    onPrimaryContainer = Color(0xFFD4E5FF),
    secondary = Color(0xFFADC7FF),
    onSecondary = Color(0xFF003061),
    secondaryContainer = Color(0xFF17467E),
    onSecondaryContainer = Color(0xFFD5E4FF),
)

@Composable
fun CheckInOfflineTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
