package dev.streamflow.android.utils

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Centralized DataStore preferences manager.
 * Tokens are stored separately in [SecureTokenStore] (Android Keystore AES-256-GCM).
 * All URLs written here are validated by [UrlSecurityValidator].
 */
@Singleton
class PreferencesManager @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val secureTokenStore: SecureTokenStore
) {
    companion object {
        // Source Mode: "direct" | "auto" | "piped"
        val SOURCE_MODE          = stringPreferencesKey("source_mode")

        // Network
        val PIPED_INSTANCE_URL   = stringPreferencesKey("piped_instance_url")
        val DISABLE_PIPED_PROXY  = booleanPreferencesKey("disable_piped_proxy")

        // Playback & Gestures
        val DEFAULT_QUALITY      = stringPreferencesKey("default_quality")
        val PLAYBACK_SPEED       = floatPreferencesKey("playback_speed")
        val AUTO_PLAY            = booleanPreferencesKey("auto_play")
        val BACKGROUND_PLAY      = booleanPreferencesKey("background_play")
        val PIP_ENABLED          = booleanPreferencesKey("pip_enabled")
        val GESTURES_ENABLED     = booleanPreferencesKey("gestures_enabled")

        // Enhancements
        val SPONSOR_BLOCK_ENABLED = booleanPreferencesKey("sponsor_block_enabled")
        val RYD_ENABLED           = booleanPreferencesKey("ryd_enabled")
        val DEARROW_ENABLED       = booleanPreferencesKey("dearrow_enabled")

        // Dubbing & Subtitles
        val DUBBING_SERVER_URL    = stringPreferencesKey("dubbing_server_url")
        val DUBBING_TARGET_LANG   = stringPreferencesKey("dubbing_target_lang")
        val DUBBING_VOLUME        = floatPreferencesKey("dubbing_volume")
        val ORIGINAL_DUCK_VOLUME  = floatPreferencesKey("original_duck_volume")

        // Islamic Content Moderation
        val HIDE_SHORTS           = booleanPreferencesKey("hide_shorts")
        val SAFE_CONTENT_FILTER   = booleanPreferencesKey("safe_content_filter")
        val BLOCKED_KEYWORDS      = stringPreferencesKey("blocked_keywords")

        // UI & i18n
        val THEME_MODE            = stringPreferencesKey("theme_mode")          // dark | light | system
        val DYNAMIC_COLOR         = booleanPreferencesKey("dynamic_color")
        val LANGUAGE              = stringPreferencesKey("language")            // system | ar | en
        val TRENDING_REGION       = stringPreferencesKey("trending_region")
        val AUTO_CHECK_UPDATES    = booleanPreferencesKey("auto_check_updates")

        // Profile display name (non-secret)
        val PIPED_USERNAME        = stringPreferencesKey("piped_username")

        // Defaults (Islamic dark emerald theme active by default)
        const val DEFAULT_SOURCE_MODE = "direct"
        const val DEFAULT_PIPED_URL   = "https://pipedapi.kavin.rocks/"
        const val DEFAULT_THEME_MODE  = "dark"
    }

    val sourceMode: Flow<String> = dataStore.data.map {
        it[SOURCE_MODE] ?: DEFAULT_SOURCE_MODE
    }
    val pipedInstanceUrl: Flow<String> = dataStore.data.map {
        UrlSecurityValidator.normalizeSafeBaseUrl(it[PIPED_INSTANCE_URL]) ?: DEFAULT_PIPED_URL
    }
    val disablePipedProxy: Flow<Boolean> = dataStore.data.map {
        it[DISABLE_PIPED_PROXY] ?: false
    }
    val defaultQuality: Flow<String> = dataStore.data.map {
        it[DEFAULT_QUALITY] ?: "auto"
    }
    val playbackSpeed: Flow<Float> = dataStore.data.map {
        (it[PLAYBACK_SPEED] ?: 1.0f).coerceIn(0.25f, 2.5f)
    }
    val autoPlay: Flow<Boolean> = dataStore.data.map {
        it[AUTO_PLAY] ?: true
    }
    val backgroundPlay: Flow<Boolean> = dataStore.data.map {
        it[BACKGROUND_PLAY] ?: true
    }
    val pipEnabled: Flow<Boolean> = dataStore.data.map {
        it[PIP_ENABLED] ?: true
    }
    val gesturesEnabled: Flow<Boolean> = dataStore.data.map {
        it[GESTURES_ENABLED] ?: true
    }
    val sponsorBlockEnabled: Flow<Boolean> = dataStore.data.map {
        it[SPONSOR_BLOCK_ENABLED] ?: false
    }
    val rydEnabled: Flow<Boolean> = dataStore.data.map {
        it[RYD_ENABLED] ?: true
    }
    val deArrowEnabled: Flow<Boolean> = dataStore.data.map {
        it[DEARROW_ENABLED] ?: false
    }
    val dubbingServerUrl: Flow<String> = dataStore.data.map {
        UrlSecurityValidator.normalizeSafeBaseUrl(it[DUBBING_SERVER_URL]) ?: ""
    }
    val dubbingTargetLang: Flow<String> = dataStore.data.map {
        it[DUBBING_TARGET_LANG] ?: "ar"
    }
    val dubbingVolume: Flow<Float> = dataStore.data.map {
        (it[DUBBING_VOLUME] ?: 1.0f).coerceIn(0f, 1f)
    }
    val originalDuckVolume: Flow<Float> = dataStore.data.map {
        (it[ORIGINAL_DUCK_VOLUME] ?: 0.2f).coerceIn(0f, 1f)
    }
    val hideShorts: Flow<Boolean> = dataStore.data.map {
        it[HIDE_SHORTS] ?: true
    }
    val safeContentFilter: Flow<Boolean> = dataStore.data.map {
        it[SAFE_CONTENT_FILTER] ?: true
    }
    val blockedKeywords: Flow<String> = dataStore.data.map {
        it[BLOCKED_KEYWORDS] ?: ""
    }
    val themeMode: Flow<String> = dataStore.data.map {
        it[THEME_MODE] ?: DEFAULT_THEME_MODE
    }
    val dynamicColor: Flow<Boolean> = dataStore.data.map {
        it[DYNAMIC_COLOR] ?: false
    }
    val language: Flow<String> = dataStore.data.map {
        it[LANGUAGE] ?: "system"
    }
    val trendingRegion: Flow<String> = dataStore.data.map {
        it[TRENDING_REGION] ?: "SA"
    }
    val autoCheckUpdates: Flow<Boolean> = dataStore.data.map {
        it[AUTO_CHECK_UPDATES] ?: true
    }
    val username: Flow<String?> = dataStore.data.map {
        it[PIPED_USERNAME]
    }

    fun getPipedToken(): String? = secureTokenStore.getPipedToken()
    fun setPipedToken(token: String?) = secureTokenStore.savePipedToken(token)

    fun getDubbingToken(): String? = secureTokenStore.getDubbingToken()
    fun setDubbingToken(token: String?) = secureTokenStore.saveDubbingToken(token)

    suspend fun setSourceMode(mode: String) {
        val safe = if (mode in setOf("direct", "auto", "piped")) mode else DEFAULT_SOURCE_MODE
        dataStore.edit { it[SOURCE_MODE] = safe }
    }

    /** Validates and stores an HTTPS Piped instance URL. Returns false if rejected. */
    suspend fun setPipedInstanceUrl(url: String): Boolean {
        val normalized = UrlSecurityValidator.normalizeSafeBaseUrl(url) ?: return false
        dataStore.edit { it[PIPED_INSTANCE_URL] = normalized }
        return true
    }

    suspend fun setDisablePipedProxy(value: Boolean) = dataStore.edit { it[DISABLE_PIPED_PROXY] = value }
    suspend fun setDefaultQuality(value: String) = dataStore.edit { it[DEFAULT_QUALITY] = value }
    suspend fun setPlaybackSpeed(value: Float) = dataStore.edit {
        it[PLAYBACK_SPEED] = value.coerceIn(0.25f, 2.5f)
    }
    suspend fun setAutoPlay(value: Boolean) = dataStore.edit { it[AUTO_PLAY] = value }
    suspend fun setBackgroundPlay(value: Boolean) = dataStore.edit { it[BACKGROUND_PLAY] = value }
    suspend fun setPipEnabled(value: Boolean) = dataStore.edit { it[PIP_ENABLED] = value }
    suspend fun setGesturesEnabled(value: Boolean) = dataStore.edit { it[GESTURES_ENABLED] = value }
    suspend fun setSponsorBlockEnabled(value: Boolean) = dataStore.edit { it[SPONSOR_BLOCK_ENABLED] = value }
    suspend fun setRydEnabled(value: Boolean) = dataStore.edit { it[RYD_ENABLED] = value }
    suspend fun setDeArrowEnabled(value: Boolean) = dataStore.edit { it[DEARROW_ENABLED] = value }

    suspend fun setDubbingServerUrl(url: String): Boolean {
        if (url.isBlank()) {
            dataStore.edit { it[DUBBING_SERVER_URL] = "" }
            return true
        }
        val normalized = UrlSecurityValidator.normalizeSafeBaseUrl(url) ?: return false
        dataStore.edit { it[DUBBING_SERVER_URL] = normalized }
        return true
    }

    suspend fun setDubbingTargetLang(lang: String) = dataStore.edit {
        it[DUBBING_TARGET_LANG] = if (lang in setOf("ar", "en", "fr", "id", "tr", "ur")) lang else "ar"
    }
    suspend fun setDubbingVolume(value: Float) = dataStore.edit {
        it[DUBBING_VOLUME] = value.coerceIn(0f, 1f)
    }
    suspend fun setOriginalDuckVolume(value: Float) = dataStore.edit {
        it[ORIGINAL_DUCK_VOLUME] = value.coerceIn(0f, 1f)
    }
    suspend fun setHideShorts(value: Boolean) = dataStore.edit { it[HIDE_SHORTS] = value }
    suspend fun setSafeContentFilter(value: Boolean) = dataStore.edit { it[SAFE_CONTENT_FILTER] = value }
    suspend fun setBlockedKeywords(keywords: String) = dataStore.edit {
        it[BLOCKED_KEYWORDS] = keywords.take(500)
    }
    suspend fun setThemeMode(value: String) = dataStore.edit {
        it[THEME_MODE] = if (value in setOf("dark", "light", "system")) value else DEFAULT_THEME_MODE
    }
    suspend fun setDynamicColor(value: Boolean) = dataStore.edit { it[DYNAMIC_COLOR] = value }
    suspend fun setLanguage(value: String) = dataStore.edit {
        it[LANGUAGE] = if (value in setOf("system", "ar", "en")) value else "system"
    }
    suspend fun setTrendingRegion(value: String) = dataStore.edit {
        val clean = value.uppercase().filter { c -> c.isLetter() }.take(2).ifBlank { "SA" }
        it[TRENDING_REGION] = clean
    }
    suspend fun setAutoCheckUpdates(value: Boolean) = dataStore.edit {
        it[AUTO_CHECK_UPDATES] = value
    }
    suspend fun setUsername(name: String?) = dataStore.edit {
        if (name != null) it[PIPED_USERNAME] = name.take(64) else it.remove(PIPED_USERNAME)
    }
    suspend fun logout() {
        secureTokenStore.savePipedToken(null)
        dataStore.edit { it.remove(PIPED_USERNAME) }
    }
}
