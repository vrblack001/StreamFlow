package dev.streamflow.android.ui

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import dagger.hilt.android.AndroidEntryPoint
import dev.streamflow.android.ui.navigation.StreamFlowNavGraph
import dev.streamflow.android.ui.theme.StreamFlowTheme
import dev.streamflow.android.utils.PlaybackSession
import dev.streamflow.android.utils.PreferencesManager
import dev.streamflow.android.utils.UrlSecurityValidator
import java.util.Locale
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject lateinit var prefsManager: PreferencesManager
    @Inject lateinit var playbackSession: PlaybackSession

    // Shared / deep-link video waiting to be opened by the Compose NavHost.
    private val pendingVideoId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        pendingVideoId.value = handleIntent(intent)
        requestNotificationPermissionIfNeeded()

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

            val systemLang = LocalConfiguration.current.locales[0].language
            val layoutDir = when (language) {
                "ar" -> LayoutDirection.Rtl
                "en" -> LayoutDirection.Ltr
                else -> if (systemLang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr
            }

            val incomingVideo by pendingVideoId

            CompositionLocalProvider(LocalLayoutDirection provides layoutDir) {
                StreamFlowTheme(darkTheme = isDark, dynamicColor = dynamicColor) {
                    StreamFlowNavGraph(
                        incomingVideoId = incomingVideo,
                        onIncomingVideoConsumed = { pendingVideoId.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Works while the app is already running (singleTask launch mode).
        pendingVideoId.value = handleIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Respect the PiP preference and only auto-enter PiP while a video is playing.
        if (playbackSession.pipEnabled &&
            playbackSession.isPlaying &&
            !isInPictureInPictureMode &&
            packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
        ) {
            runCatching {
                enterPictureInPictureMode(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .build()
                )
            }
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        playbackSession.setInPipMode(isInPictureInPictureMode)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    REQUEST_NOTIFICATIONS
                )
            }
        }
    }

    private fun handleIntent(intent: Intent?): String? {
        if (intent == null) return null
        val action = intent.action
        val data = intent.data

        return when {
            Intent.ACTION_SEND == action && "text/plain" == intent.type ->
                UrlSecurityValidator.sanitizeVideoId(intent.getStringExtra(Intent.EXTRA_TEXT))
            Intent.ACTION_VIEW == action && data != null -> {
                if (data.scheme.equals("streamflow", ignoreCase = true)) {
                    UrlSecurityValidator.sanitizeStreamFlowVideoLink(data.toString())
                } else {
                    UrlSecurityValidator.sanitizeVideoId(data.toString())
                }
            }
            else -> null
        }
    }

    companion object {
        private const val REQUEST_NOTIFICATIONS = 1001
    }
}
