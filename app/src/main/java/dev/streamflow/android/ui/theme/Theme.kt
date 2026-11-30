package dev.streamflow.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// ── Islamic Emerald & Gold Color Palette ──────────────────────────────────────
val IslamicEmerald      = Color(0xFF0E7C5B)
val IslamicEmeraldDark  = Color(0xFF063A2A)
val IslamicEmeraldLight = Color(0xFF14A378)
val IslamicGold         = Color(0xFFD4AF37)
val IslamicGoldLight    = Color(0xFFF3D06B)
val IslamicDarkBg       = Color(0xFF06140F)
val IslamicDarkSurface  = Color(0xFF0C241B)
val IslamicDarkCard     = Color(0xFF133327)
val IslamicLightBg      = Color(0xFFF8FAF7)
val IslamicLightSurface = Color(0xFFFFFFFF)

private val IslamicDarkColorScheme = darkColorScheme(
    primary              = IslamicEmeraldLight,
    onPrimary            = Color.White,
    primaryContainer     = IslamicEmeraldDark,
    onPrimaryContainer   = IslamicGoldLight,
    secondary            = IslamicGold,
    onSecondary          = Color.Black,
    secondaryContainer   = Color(0xFF4A3D0B),
    onSecondaryContainer = IslamicGoldLight,
    background           = IslamicDarkBg,
    onBackground         = Color(0xFFEAF5EF),
    surface              = IslamicDarkSurface,
    onSurface            = Color(0xFFEAF5EF),
    surfaceVariant       = IslamicDarkCard,
    onSurfaceVariant     = Color(0xFFB8D5C7),
    outline              = Color(0xFF234F3D)
)

private val IslamicLightColorScheme = lightColorScheme(
    primary              = IslamicEmerald,
    onPrimary            = Color.White,
    primaryContainer     = Color(0xFFC7EBDD),
    onPrimaryContainer   = IslamicEmeraldDark,
    secondary            = IslamicGold,
    onSecondary          = Color.Black,
    secondaryContainer   = Color(0xFFFFF3CC),
    onSecondaryContainer = Color(0xFF5A4400),
    background           = IslamicLightBg,
    onBackground         = Color(0xFF0F261C),
    surface              = IslamicLightSurface,
    onSurface            = Color(0xFF0F261C),
    surfaceVariant       = Color(0xFFE5F0EA),
    onSurfaceVariant     = Color(0xFF335948),
    outline              = Color(0xFFADC7BA)
)

@Composable
fun StreamFlowTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> IslamicDarkColorScheme
        else      -> IslamicLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography  = StreamFlowTypography,
        content     = content
    )
}
