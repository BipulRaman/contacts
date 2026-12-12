package `in`.bipul.contacts.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import `in`.bipul.contacts.data.Preferences
import `in`.bipul.contacts.data.ThemeMode

// Google's Material 3 palette (the one Google Contacts uses) for phones without dynamic colour.
private val LightColors = lightColorScheme(
    primary = Color(0xFF0B57D0), onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E3FD), onPrimaryContainer = Color(0xFF041E49),
    secondary = Color(0xFF00639B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFC2E7FF), onSecondaryContainer = Color(0xFF001D35),
    tertiary = Color(0xFF146C2E), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC4EED0), onTertiaryContainer = Color(0xFF072711),
    background = Color.White, onBackground = Color(0xFF1F1F1F),
    surface = Color.White, onSurface = Color(0xFF1F1F1F),
    surfaceVariant = Color(0xFFE1E3E1), onSurfaceVariant = Color(0xFF444746),
    outline = Color(0xFF747775), outlineVariant = Color(0xFFC4C7C5),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF8FAFD),
    surfaceContainer = Color(0xFFF0F4F9), surfaceContainerHigh = Color(0xFFE9EEF6),
    surfaceContainerHighest = Color(0xFFDDE3EA),
    error = Color(0xFFB3261E), onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA8C7FA), onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF0842A0), onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFF7FCFFF), onSecondary = Color(0xFF003355),
    secondaryContainer = Color(0xFF004A77), onSecondaryContainer = Color(0xFFC2E7FF),
    tertiary = Color(0xFF6DD58C), onTertiary = Color(0xFF0A3818),
    tertiaryContainer = Color(0xFF0F5223), onTertiaryContainer = Color(0xFFC4EED0),
    background = Color(0xFF131314), onBackground = Color(0xFFE3E3E3),
    surface = Color(0xFF131314), onSurface = Color(0xFFE3E3E3),
    surfaceVariant = Color(0xFF444746), onSurfaceVariant = Color(0xFFC4C7C5),
    outline = Color(0xFF8E918F), outlineVariant = Color(0xFF444746),
    surfaceContainerLowest = Color(0xFF0E0E0E), surfaceContainerLow = Color(0xFF1B1B1B),
    surfaceContainer = Color(0xFF1E1F20), surfaceContainerHigh = Color(0xFF282A2C),
    surfaceContainerHighest = Color(0xFF333537),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
)

/** Whether the app is currently dark (it can differ from the system with the Theme setting). */
val LocalDarkTheme = staticCompositionLocalOf { false }

@Composable
fun ContactsTheme(prefs: Preferences, content: @Composable () -> Unit) {
    val dark = when (prefs.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val colors = when {
        prefs.dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkColors
        else -> LightColors
    }
    CompositionLocalProvider(LocalDarkTheme provides dark) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}

/** Soft, dimensional fills in the spirit of the app icon: lighter towards the top-left, deeper below. */
object Depth {
    private val avatarColors = listOf(
        0xFF1E88E5, 0xFF43A047, 0xFFE53935, 0xFFFB8C00, 0xFF8E24AA, 0xFF00897B,
        0xFF3949AB, 0xFFD81B60, 0xFF6D4C41, 0xFF546E7A, 0xFF0097A7, 0xFF7CB342,
    ).map(::Color)

    /** Each contact keeps the same avatar colour. */
    fun avatarColor(key: String): Color = avatarColors[(key.hashCode() and Int.MAX_VALUE) % avatarColors.size]

    fun gradient(base: Color): Brush = Brush.linearGradient(
        listOf(lerp(base, Color.White, 0.30f), base, lerp(base, Color.Black, 0.14f)),
    )

    /** A glassy top highlight to lay over a gradient fill. */
    val gloss: Brush = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.32f), 0.55f to Color.Transparent)

    val Call = Color(0xFF1E9E4A)
    val WhatsApp = Color(0xFF1FAF58)
    val Message = Color(0xFF1A73E8)
    val Email = Color(0xFFE8453C)
    val Star = Color(0xFFF4B400)

    /** Backup status: done, or needs the user's attention. */
    val Success = Color(0xFF1E9E4A)
    val Warning = Color(0xFFE37400)

    /** Hidden contacts: kept out of the phone's address book, away from other apps. */
    val Hidden = Color(0xFF3949AB)

    /** Calls: answered (incoming), made, and missed or declined. */
    val Incoming = Color(0xFF1A73E8)
    val Missed = Color(0xFFD93025)
}
