package dev.streamflow.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// ── Islamic Emerald, Muted Gold & Warm Ivory Palette (WCAG AA+ Verified) ─────
val IslamicEmerald           = Color(0xFF0E7C5B)
val IslamicEmeraldAccessible = Color(0xFF0A664A) // >= 6.7:1 contrast with white text
val IslamicEmeraldDark       = Color(0xFF063A2A)
val IslamicEmeraldLight      = Color(0xFF1CB888) // bright accent on dark surfaces only
val IslamicGold              = Color(0xFFD4AF37) // muted gold on dark surfaces (>= 8:1 on #06140F)
val IslamicGoldOnLight       = Color(0xFF7D600B) // >= 5.6:1 contrast on ivory/white light surfaces
val IslamicGoldLight         = Color(0xFFF3D06B)
val IslamicDarkBg            = Color(0xFF06140F)
val IslamicDarkSurface       = Color(0xFF0C241B)
val IslamicDarkCard          = Color(0xFF133327)
val IslamicLightBg           = Color(0xFFF7F8F4) // warm ivory
val IslamicLightSurface      = Color(0xFFFFFFFF)

private val IslamicDarkColorScheme = darkColorScheme(
    primary              = IslamicEmeraldLight,
    onPrimary            = Color(0xFF031F16),
    primaryContainer     = IslamicEmeraldDark,
    onPrimaryContainer   = IslamicGoldLight,
    secondary            = IslamicGold,
    onSecondary          = Color(0xFF1B1500),
    secondaryContainer   = Color(0xFF4A3D0B),
    onSecondaryContainer = IslamicGoldLight,
    background           = IslamicDarkBg,
    onBackground         = Color(0xFFECF6F0),
    surface              = IslamicDarkSurface,
    onSurface            = Color(0xFFECF6F0),
    surfaceVariant       = IslamicDarkCard,
    onSurfaceVariant     = Color(0xFFC2DDD0),
    outline              = Color(0xFF2B5E49)
)

private val IslamicLightColorScheme = lightColorScheme(
    primary              = IslamicEmeraldAccessible,
    onPrimary            = Color.White,
    primaryContainer     = Color(0xFFCBECE0),
    onPrimaryContainer   = IslamicEmeraldDark,
    secondary            = IslamicGoldOnLight,
    onSecondary          = Color.White,
    secondaryContainer   = Color(0xFFF5ECC8),
    onSecondaryContainer = Color(0xFF3E2E00),
    background           = IslamicLightBg,
    onBackground         = Color(0xFF0E241A),
    surface              = IslamicLightSurface,
    onSurface            = Color(0xFF0E241A),
    surfaceVariant       = Color(0xFFE9F0EC),
    onSurfaceVariant     = Color(0xFF2F5343),
    outline              = Color(0xFF9FBBAE)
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
