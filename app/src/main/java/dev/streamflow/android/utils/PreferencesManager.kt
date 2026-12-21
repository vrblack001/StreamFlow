package dev.streamflow.android.utils

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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
        // Source Mode: "direct" (NewPipe + Piped failover) | "piped"
        val SOURCE_MODE          = stringPreferencesKey("source_mode")

        // Network
        val PIPED_INSTANCE_URL   = stringPreferencesKey("piped_instance_url")

        // Playback & Gestures
        val DEFAULT_QUALITY      = stringPreferencesKey("default_quality")
        val PLAYBACK_SPEED       = floatPreferencesKey("playback_speed")
        val AUTO_PLAY            = booleanPreferencesKey("auto_play")
        val BACKGROUND_PLAY      = booleanPreferencesKey("background_play")
        val PIP_ENABLED          = booleanPreferencesKey("pip_enabled")
        val GESTURES_ENABLED     = booleanPreferencesKey("gestures_enabled")

        // Enhancements
        val SPONSOR_BLOCK_ENABLED = booleanPreferencesKey("sponsor_block_enabled")
        val SPONSOR_AUTO_SKIP     = booleanPreferencesKey("sponsor_auto_skip")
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
        val BLOCK_WOMEN_CONTENT   = booleanPreferencesKey("block_women_content")
        val BLOCK_MUSIC_CONTENT   = booleanPreferencesKey("block_music_content")
        val BLOCKED_KEYWORDS      = stringPreferencesKey("blocked_keywords")
        val WOMEN_REMOTE_LIST_URL = stringPreferencesKey("women_remote_list_url")
        val MUSIC_REMOTE_LIST_URL = stringPreferencesKey("music_remote_list_url")
        val WOMEN_REMOTE_LIST_ENABLED = booleanPreferencesKey("women_remote_list_enabled")
        val MUSIC_REMOTE_LIST_ENABLED = booleanPreferencesKey("music_remote_list_enabled")

        // UI & i18n
        val THEME_MODE            = stringPreferencesKey("theme_mode")          // dark | light | system
        val DYNAMIC_COLOR         = booleanPreferencesKey("dynamic_color")
        val LANGUAGE              = stringPreferencesKey("language")            // system | ar | en
        val TRENDING_REGION       = stringPreferencesKey("trending_region")
        val AUTO_REGION_FROM_IP   = booleanPreferencesKey("auto_region_from_ip")
        val AUTO_CHECK_UPDATES    = booleanPreferencesKey("auto_check_updates")

        // Profile display name (non-secret) and the instance that issued the token
        val PIPED_USERNAME        = stringPreferencesKey("piped_username")
        val PIPED_TOKEN_INSTANCE  = stringPreferencesKey("piped_token_instance")

        // Defaults (Islamic dark emerald theme active by default)
        const val DEFAULT_SOURCE_MODE = "direct"
        const val DEFAULT_PIPED_URL   = "https://pipedapi.ducks.party/"
        const val DEFAULT_THEME_MODE  = "dark"
    }

    /**
     * Only two source modes exist. "direct" already performs automatic Piped
     * failover, so legacy stored "auto" is treated as "direct".
     */
    val sourceMode: Flow<String> = dataStore.data.map {
        if (it[SOURCE_MODE] == "piped") "piped" else "direct"
    }
    val pipedInstanceUrl: Flow<String> = dataStore.data.map {
        UrlSecurityValidator.normalizeSafeBaseUrl(it[PIPED_INSTANCE_URL]) ?: DEFAULT_PIPED_URL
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
    val sponsorAutoSkip: Flow<Boolean> = dataStore.data.map {
        it[SPONSOR_AUTO_SKIP] ?: true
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
    val blockWomenContent: Flow<Boolean> = dataStore.data.map {
        it[BLOCK_WOMEN_CONTENT] ?: false
    }
    val blockMusicContent: Flow<Boolean> = dataStore.data.map {
        it[BLOCK_MUSIC_CONTENT] ?: false
    }
    val blockedKeywords: Flow<String> = dataStore.data.map {
        it[BLOCKED_KEYWORDS] ?: ""
    }
    val remoteWomenListUrl: Flow<String> = dataStore.data.map {
        it[WOMEN_REMOTE_LIST_URL] ?: ""
    }
    val remoteMusicListUrl: Flow<String> = dataStore.data.map {
        it[MUSIC_REMOTE_LIST_URL] ?: ""
    }
    val remoteWomenListEnabled: Flow<Boolean> = dataStore.data.map {
        it[WOMEN_REMOTE_LIST_ENABLED] ?: false
    }
    val remoteMusicListEnabled: Flow<Boolean> = dataStore.data.map {
        it[MUSIC_REMOTE_LIST_ENABLED] ?: false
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
    val autoRegionFromIp: Flow<Boolean> = dataStore.data.map {
        it[AUTO_REGION_FROM_IP] ?: false
    }
    val autoCheckUpdates: Flow<Boolean> = dataStore.data.map {
        it[AUTO_CHECK_UPDATES] ?: true
    }
    val username: Flow<String?> = dataStore.data.map {
        it[PIPED_USERNAME]
    }

    /** Normalized instance URL that issued the currently stored Piped token ("" if none). */
    val pipedTokenInstance: Flow<String> = dataStore.data.map {
        UrlSecurityValidator.normalizeSafeBaseUrl(it[PIPED_TOKEN_INSTANCE]).orEmpty()
    }

    /**
     * Returns the Piped token only when it belongs to the currently selected
     * Piped instance, so switching instances never leaks credentials.
     */
    suspend fun getPipedToken(): String? {
        val token = secureTokenStore.getPipedToken() ?: return null
        val snapshot = dataStore.data.first()
        val active = UrlSecurityValidator.normalizeSafeBaseUrl(snapshot[PIPED_INSTANCE_URL])
            ?: DEFAULT_PIPED_URL
        val bound = snapshot[PIPED_TOKEN_INSTANCE].orEmpty()
        return token.takeIf { bound.isNotBlank() && bound == active }
    }

    suspend fun savePipedSession(token: String, username: String, instanceUrl: String) {
        val normalized = UrlSecurityValidator.normalizeSafeBaseUrl(instanceUrl) ?: return
        if (token.isBlank()) return
        secureTokenStore.savePipedToken(token)
        dataStore.edit {
            it[PIPED_USERNAME] = username.take(64)
            it[PIPED_TOKEN_INSTANCE] = normalized
        }
    }

    fun getDubbingToken(): String? = secureTokenStore.getDubbingToken()
    fun setDubbingToken(token: String?) = secureTokenStore.saveDubbingToken(token)

    suspend fun setSourceMode(mode: String) {
        val safe = if (mode == "piped") "piped" else DEFAULT_SOURCE_MODE
        dataStore.edit { it[SOURCE_MODE] = safe }
    }

    /** Validates and stores an HTTPS Piped instance URL. Returns false if rejected. */
    suspend fun setPipedInstanceUrl(url: String): Boolean {
        val normalized = UrlSecurityValidator.normalizeSafeBaseUrl(url) ?: return false
        dataStore.edit { it[PIPED_INSTANCE_URL] = normalized }
        return true
    }

    suspend fun setDefaultQuality(value: String) = dataStore.edit { it[DEFAULT_QUALITY] = value }
    suspend fun setPlaybackSpeed(value: Float) = dataStore.edit {
        it[PLAYBACK_SPEED] = value.coerceIn(0.25f, 2.5f)
    }
    suspend fun setAutoPlay(value: Boolean) = dataStore.edit { it[AUTO_PLAY] = value }
    suspend fun setBackgroundPlay(value: Boolean) = dataStore.edit { it[BACKGROUND_PLAY] = value }
    suspend fun setPipEnabled(value: Boolean) = dataStore.edit { it[PIP_ENABLED] = value }
    suspend fun setGesturesEnabled(value: Boolean) = dataStore.edit { it[GESTURES_ENABLED] = value }
    suspend fun setSponsorBlockEnabled(value: Boolean) = dataStore.edit { it[SPONSOR_BLOCK_ENABLED] = value }
    suspend fun setSponsorAutoSkip(value: Boolean) = dataStore.edit { it[SPONSOR_AUTO_SKIP] = value }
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
    suspend fun setBlockWomenContent(value: Boolean) = dataStore.edit { it[BLOCK_WOMEN_CONTENT] = value }
    suspend fun setBlockMusicContent(value: Boolean) = dataStore.edit { it[BLOCK_MUSIC_CONTENT] = value }
    suspend fun setBlockedKeywords(keywords: String) = dataStore.edit {
        it[BLOCKED_KEYWORDS] = keywords.take(500)
    }
    suspend fun setRemoteWomenListUrl(url: String): Boolean =
        saveRemoteListUrl(url, WOMEN_REMOTE_LIST_URL)
    suspend fun setRemoteMusicListUrl(url: String): Boolean =
        saveRemoteListUrl(url, MUSIC_REMOTE_LIST_URL)
    private suspend fun saveRemoteListUrl(
        rawUrl: String,
        key: Preferences.Key<String>
    ): Boolean {
        val url = rawUrl.trim()
        if (url.isBlank()) {
            dataStore.edit { it[key] = "" }
            return true
        }
        val parsed = url.takeIf { it.length <= 2048 }?.toHttpUrlOrNull() ?: return false
        if (!UrlSecurityValidator.isSafeHttpUrlSyntax(parsed) ||
            parsed.query != null ||
            parsed.fragment != null
        ) return false
        dataStore.edit { it[key] = parsed.toString() }
        return true
    }
    suspend fun setRemoteWomenListEnabled(enabled: Boolean) = dataStore.edit {
        it[WOMEN_REMOTE_LIST_ENABLED] = enabled
    }
    suspend fun setRemoteMusicListEnabled(enabled: Boolean) = dataStore.edit {
        it[MUSIC_REMOTE_LIST_ENABLED] = enabled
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
    suspend fun setManualTrendingRegion(value: String) = dataStore.edit {
        val clean = value.uppercase().filter { c -> c.isLetter() }.take(2).ifBlank { "SA" }
        it[TRENDING_REGION] = clean
        it[AUTO_REGION_FROM_IP] = false
    }
    suspend fun setAutoRegionFromIp(value: Boolean) = dataStore.edit {
        it[AUTO_REGION_FROM_IP] = value
    }
    suspend fun setAutoCheckUpdates(value: Boolean) = dataStore.edit {
        it[AUTO_CHECK_UPDATES] = value
    }
    suspend fun logout() {
        secureTokenStore.savePipedToken(null)
        dataStore.edit {
            it.remove(PIPED_USERNAME)
            it.remove(PIPED_TOKEN_INSTANCE)
        }
    }
}
