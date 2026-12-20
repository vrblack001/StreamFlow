package dev.streamflow.android.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.os.LocaleListCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dagger.hilt.android.AndroidEntryPoint
import dev.streamflow.android.ui.navigation.StreamFlowNavGraph
import dev.streamflow.android.ui.theme.StreamFlowTheme
import dev.streamflow.android.utils.PreferencesManager
import dev.streamflow.android.utils.UrlSecurityValidator
import java.util.Locale
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var prefsManager: PreferencesManager

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val initialVideoId = handleIntent(intent)

        setContent {
            val themeMode by prefsManager.themeMode.collectAsState(initial = PreferencesManager.DEFAULT_THEME_MODE)
            val dynamicColor by prefsManager.dynamicColor.collectAsState(initial = false)
            val language by prefsManager.language.collectAsState(initial = "system")

            // Apply runtime locale without Activity restart when user switches language
            LaunchedEffect(language) {
                val targetLocales = when (language) {
                    "ar" -> LocaleListCompat.forLanguageTags("ar")
                    "en" -> LocaleListCompat.forLanguageTags("en")
                    else -> LocaleListCompat.getEmptyLocaleList()
                }
                if (AppCompatDelegate.getApplicationLocales() != targetLocales) {
                    AppCompatDelegate.setApplicationLocales(targetLocales)
                }
            }

            val isDark = when (themeMode) {
                "dark"  -> true
                "light" -> false
                else    -> isSystemInDarkTheme()
            }

            val layoutDir = when (language) {
                "ar" -> LayoutDirection.Rtl
                "en" -> LayoutDirection.Ltr
                else -> if (Locale.getDefault().language == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
            }

            CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                StreamFlowTheme(darkTheme = isDark, dynamicColor = dynamicColor) {
                    StreamFlowNavGraph(startVideoId = initialVideoId)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun handleIntent(intent: Intent?): String? {
        if (intent == null) return null
        val action = intent.action
        val data = intent.data

        return when {
            Intent.ACTION_SEND == action && "text/plain" == intent.type ->
                UrlSecurityValidator.sanitizeVideoId(intent.getStringExtra(Intent.EXTRA_TEXT))
            Intent.ACTION_VIEW == action && data != null ->
                UrlSecurityValidator.sanitizeVideoId(data.toString())
            else -> null
        }
    }
}
