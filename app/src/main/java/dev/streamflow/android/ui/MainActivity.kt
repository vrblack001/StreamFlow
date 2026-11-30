package dev.streamflow.android.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dagger.hilt.android.AndroidEntryPoint
import dev.streamflow.android.ui.navigation.StreamFlowNavGraph
import dev.streamflow.android.ui.theme.StreamFlowTheme
import dev.streamflow.android.utils.PreferencesManager
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var prefsManager: PreferencesManager

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Handle shared YouTube URL or deep-link
        val initialVideoId = handleIntent(intent)

        setContent {
            val themeMode by prefsManager.themeMode.collectAsState(initial = "dark")
            val dynamicColor by prefsManager.dynamicColor.collectAsState(initial = false)

            val isDark = when (themeMode) {
                "dark"  -> true
                "light" -> false
                else    -> isSystemInDarkTheme()
            }

            StreamFlowTheme(darkTheme = isDark, dynamicColor = dynamicColor) {
                StreamFlowNavGraph(startVideoId = initialVideoId)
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

        if (Intent.ACTION_SEND == action && "text/plain" == intent.type) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
            return extractVideoId(text)
        } else if (Intent.ACTION_VIEW == action && data != null) {
            val urlString = data.toString()
            return extractVideoId(urlString)
        }
        return null
    }

    private fun extractVideoId(url: String): String? {
        val patterns = listOf(
            Regex("youtu\\.be/([A-Za-z0-9_-]{11})"),
            Regex("[?&]v=([A-Za-z0-9_-]{11})"),
            Regex("shorts/([A-Za-z0-9_-]{11})"),
            Regex("embed/([A-Za-z0-9_-]{11})")
        )
        return patterns.firstNotNullOfOrNull { it.find(url)?.groupValues?.get(1) }
    }
}
