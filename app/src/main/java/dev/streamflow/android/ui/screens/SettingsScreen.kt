package dev.streamflow.android.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import dev.streamflow.android.BuildConfig
import dev.streamflow.android.R
import dev.streamflow.android.ui.components.IslamicGeometricHeaderAccent
import dev.streamflow.android.ui.navigation.Screen
import dev.streamflow.android.ui.viewmodel.SettingsViewModel
import dev.streamflow.android.utils.UpdateStatus
import dev.streamflow.android.utils.UrlSecurityValidator

private val DUBBING_LANGUAGES = listOf(
    "ar" to "العربية",
    "en" to "English",
    "fr" to "Français",
    "id" to "Bahasa Indonesia",
    "tr" to "Türkçe",
    "ur" to "اردو"
)

private val QUALITY_OPTIONS = listOf(
    "auto" to R.string.quality_auto,
    "1080p" to R.string.quality_1080p,
    "720p" to R.string.quality_720p,
    "480p" to R.string.quality_480p,
    "360p" to R.string.quality_360p,
    "240p" to R.string.quality_240p
)

private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

private val REGION_OPTIONS = listOf(
    "SA" to R.string.region_sa,
    "EG" to R.string.region_eg,
    "AE" to R.string.region_ae,
    "KW" to R.string.region_kw,
    "QA" to R.string.region_qa,
    "MA" to R.string.region_ma,
    "US" to R.string.region_us,
    "GB" to R.string.region_gb
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val prefs by viewModel.prefs.collectAsState()
    val urlError by viewModel.urlValidationError.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val blockedChannels by viewModel.blockedChannels.collectAsState()
    val regionLookup by viewModel.regionLookup.collectAsState()
    val remoteModerationStatus by viewModel.remoteModerationStatus.collectAsState()
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    var pipedUrl by remember(prefs.pipedUrl) { mutableStateOf(prefs.pipedUrl) }
    var dubbingUrl by remember(prefs.dubbingServerUrl) { mutableStateOf(prefs.dubbingServerUrl) }
    var blockedKeywords by remember(prefs.blockedKeywords) { mutableStateOf(prefs.blockedKeywords) }
    var womenRemoteListUrl by remember(prefs.womenRemoteListUrl) { mutableStateOf(prefs.womenRemoteListUrl) }
    var musicRemoteListUrl by remember(prefs.musicRemoteListUrl) { mutableStateOf(prefs.musicRemoteListUrl) }
    var showBlockedChannelsDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                    title = { Text(stringResource(R.string.settings)) },
                    actions = {
                        TextButton(
                            onClick = {
                                viewModel.saveAllSettings(
                                    pipedUrl,
                                    dubbingUrl,
                                    blockedKeywords,
                                    womenRemoteListUrl,
                                    musicRemoteListUrl
                                ) { ok ->
                                    val msgRes = if (ok) R.string.settings_saved else R.string.error_unsafe_https_url
                                    Toast.makeText(context, context.getString(msgRes), Toast.LENGTH_SHORT).show()
                                    if (ok) navController.popBackStack()
                                }
                            }
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.save), color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                )
                IslamicGeometricHeaderAccent()
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // ── 1. Video Extraction Source ───────────────────────────────
            item { SectionHeader(stringResource(R.string.settings_source)) }
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.settings_source_mode), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))

                        listOf(
                            Triple("direct", R.string.source_direct, R.string.source_direct_desc),
                            Triple("piped", R.string.source_piped, R.string.source_piped_desc)
                        ).forEach { (mode, titleRes, descRes) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.setSourceMode(mode) }
                                    .padding(vertical = 4.dp)
                            ) {
                                RadioButton(selected = prefs.sourceMode == mode, onClick = { viewModel.setSourceMode(mode) })
                                Column(Modifier.padding(start = 8.dp)) {
                                    Text(stringResource(titleRes), style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        stringResource(descRes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
            item { HorizontalDivider() }

            // ── 2. Piped Network & Failover Presets ──────────────────────
            item { SectionHeader(stringResource(R.string.settings_network)) }
            item {
                OutlinedTextField(
                    value = pipedUrl,
                    onValueChange = { pipedUrl = it; viewModel.clearUrlError() },
                    label = { Text(stringResource(R.string.settings_piped_instance)) },
                    placeholder = { Text(stringResource(R.string.settings_piped_hint)) },
                    isError = urlError,
                    supportingText = if (urlError) {
                        { Text(stringResource(R.string.error_unsafe_https_url)) }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = {
                            viewModel.savePipedUrl(pipedUrl) { ok ->
                                val msgRes = if (ok) R.string.settings_saved else R.string.error_unsafe_https_url
                                Toast.makeText(context, context.getString(msgRes), Toast.LENGTH_SHORT).show()
                            }
                        }) {
                            Icon(Icons.Default.Save, contentDescription = stringResource(R.string.save))
                        }
                    }
                )
            }
            item {
                Text(stringResource(R.string.settings_piped_presets), style = MaterialTheme.typography.labelMedium)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    items(UrlSecurityValidator.TRUSTED_PIPED_PRESETS) { preset ->
                        FilterChip(
                            selected = pipedUrl == preset,
                            onClick = {
                                pipedUrl = preset
                                viewModel.savePipedUrl(preset)
                            },
                            label = { Text(preset.removePrefix("https://").trimEnd('/')) }
                        )
                    }
                }
            }
            // ── 3. Dubbing & Translation Server ──────────────────────────
            item { SectionHeader(stringResource(R.string.settings_dubbing)) }
            item {
                OutlinedTextField(
                    value = dubbingUrl,
                    onValueChange = { dubbingUrl = it; viewModel.clearUrlError() },
                    label = { Text(stringResource(R.string.settings_dubbing_server)) },
                    placeholder = { Text("https://dub.example.com/") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
            }
            item {
                Text(stringResource(R.string.settings_dubbing_lang), style = MaterialTheme.typography.labelMedium)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    items(DUBBING_LANGUAGES) { (code, label) ->
                        FilterChip(
                            selected = prefs.dubbingTargetLang == code,
                            onClick = { viewModel.setDubbingTargetLang(code) },
                            label = { Text(label) }
                        )
                    }
                }
            }
            item { HorizontalDivider() }

            // ── 4. Islamic Content Moderation & Etiquette ────────────────
            item { SectionHeader(stringResource(R.string.settings_moderation)) }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_hide_shorts),
                    subtitle = stringResource(R.string.settings_hide_shorts_desc),
                    checked = prefs.hideShorts,
                    onCheckedChange = { viewModel.setHideShorts(it) }
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_safe_filter),
                    subtitle = stringResource(R.string.settings_safe_filter_desc),
                    checked = prefs.safeContentFilter,
                    onCheckedChange = { viewModel.setSafeContentFilter(it) }
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_block_women),
                    subtitle = stringResource(R.string.settings_block_women_desc),
                    checked = prefs.blockWomenContent,
                    onCheckedChange = { viewModel.setBlockWomenContent(it) }
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_block_music),
                    subtitle = stringResource(R.string.settings_block_music_desc),
                    checked = prefs.blockMusicContent,
                    onCheckedChange = { viewModel.setBlockMusicContent(it) }
                )
            }
            item {
                Text(
                    text = stringResource(R.string.moderation_metadata_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            stringResource(R.string.remote_moderation_lists_title),
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            stringResource(R.string.remote_moderation_lists_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SwitchPreference(
                            title = stringResource(R.string.remote_women_list_enabled),
                            subtitle = stringResource(R.string.remote_list_enabled_desc),
                            checked = prefs.womenRemoteListEnabled,
                            onCheckedChange = { viewModel.setWomenRemoteListEnabled(it) }
                        )
                        OutlinedTextField(
                            value = womenRemoteListUrl,
                            onValueChange = { womenRemoteListUrl = it },
                            label = { Text(stringResource(R.string.remote_women_list_url)) },
                            placeholder = { Text("https://example.org/women.txt") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2,
                            singleLine = false
                        )
                        Text(
                            stringResource(R.string.remote_list_entries, remoteModerationStatus.women.entryCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SwitchPreference(
                            title = stringResource(R.string.remote_music_list_enabled),
                            subtitle = stringResource(R.string.remote_list_enabled_desc),
                            checked = prefs.musicRemoteListEnabled,
                            onCheckedChange = { viewModel.setMusicRemoteListEnabled(it) }
                        )
                        OutlinedTextField(
                            value = musicRemoteListUrl,
                            onValueChange = { musicRemoteListUrl = it },
                            label = { Text(stringResource(R.string.remote_music_list_url)) },
                            placeholder = { Text("https://example.org/music.txt") },
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2,
                            singleLine = false
                        )
                        Text(
                            stringResource(R.string.remote_list_entries, remoteModerationStatus.music.entryCount),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (remoteModerationStatus.women.hasError || remoteModerationStatus.music.hasError) {
                            Text(
                                stringResource(R.string.remote_list_sync_error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.refreshRemoteModerationLists() },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !remoteModerationStatus.isRefreshing
                        ) {
                            if (remoteModerationStatus.isRefreshing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(stringResource(R.string.remote_list_refresh))
                        }
                    }
                }
            }
            item {
                OutlinedTextField(
                    value = blockedKeywords,
                    onValueChange = { blockedKeywords = it },
                    label = { Text(stringResource(R.string.settings_blocked_keywords)) },
                    placeholder = { Text(stringResource(R.string.settings_blocked_keywords_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.blocked_channels_title)) },
                    supportingContent = {
                        Text(
                            if (blockedChannels.isEmpty()) stringResource(R.string.no_blocked_channels)
                            else stringResource(R.string.blocked_channels_desc),
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    leadingContent = {
                        Icon(Icons.Default.Block, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                    },
                    trailingContent = {
                        Icon(Icons.Default.ChevronRight, contentDescription = null)
                    },
                    modifier = Modifier.clickable { showBlockedChannelsDialog = true }
                )
            }
            item { HorizontalDivider() }

            // ── 5. Playback & Gestures ───────────────────────────────────
            item { SectionHeader(stringResource(R.string.settings_playback)) }
            item {
                Text(stringResource(R.string.settings_quality), style = MaterialTheme.typography.labelMedium)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    items(QUALITY_OPTIONS) { (value, labelRes) ->
                        FilterChip(
                            selected = prefs.defaultQuality == value,
                            onClick = { viewModel.setDefaultQuality(value) },
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }
            }
            item {
                Text(stringResource(R.string.settings_playback_speed), style = MaterialTheme.typography.labelMedium)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    items(SPEED_OPTIONS) { speed ->
                        val label = speed.toString().removeSuffix(".0")
                        FilterChip(
                            selected = prefs.playbackSpeed == speed,
                            onClick = { viewModel.setPlaybackSpeed(speed) },
                            label = { Text(stringResource(R.string.speed_value, label)) }
                        )
                    }
                }
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_gestures),
                    subtitle = stringResource(R.string.settings_gestures_desc),
                    checked = prefs.gesturesEnabled,
                    onCheckedChange = { viewModel.setGesturesEnabled(it) }
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_background),
                    subtitle = stringResource(R.string.settings_background_desc),
                    checked = prefs.backgroundPlay,
                    onCheckedChange = { viewModel.setBackgroundPlay(it) }
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_pip),
                    subtitle = stringResource(R.string.settings_pip_desc),
                    checked = prefs.pip,
                    onCheckedChange = { viewModel.setPip(it) }
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_autoplay),
                    subtitle = stringResource(R.string.settings_autoplay_desc),
                    checked = prefs.autoPlay,
                    onCheckedChange = { viewModel.setAutoPlay(it) }
                )
            }
            item { HorizontalDivider() }

            // ── 6. Enhancements ──────────────────────────────────────────
            item { SectionHeader(stringResource(R.string.settings_enhancements)) }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_sponsorblock),
                    subtitle = stringResource(R.string.settings_sponsorblock_desc),
                    checked = prefs.sponsorBlock,
                    onCheckedChange = { viewModel.setSponsorBlock(it) }
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_sponsor_autoskip),
                    subtitle = stringResource(R.string.settings_sponsor_autoskip_desc),
                    checked = prefs.sponsorAutoSkip,
                    onCheckedChange = { viewModel.setSponsorAutoSkip(it) }
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_ryd),
                    subtitle = stringResource(R.string.settings_ryd_desc),
                    checked = prefs.ryd,
                    onCheckedChange = { viewModel.setRyd(it) }
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_dearrow),
                    subtitle = stringResource(R.string.settings_dearrow_desc),
                    checked = prefs.deArrow,
                    onCheckedChange = { viewModel.setDeArrow(it) }
                )
            }
            item { HorizontalDivider() }

            // ── 7. Appearance & Live Language (i18n RTL/LTR) ─────────────
            item { SectionHeader(stringResource(R.string.settings_appearance)) }
            item {
                Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.labelMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    listOf(
                        "dark" to R.string.theme_dark,
                        "light" to R.string.theme_light,
                        "system" to R.string.theme_system
                    ).forEach { (mode, labelRes) ->
                        FilterChip(
                            selected = prefs.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }
            }
            item {
                Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.labelMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    listOf(
                        "system" to R.string.lang_system,
                        "ar" to R.string.lang_ar,
                        "en" to R.string.lang_en
                    ).forEach { (lang, labelRes) ->
                        FilterChip(
                            selected = prefs.language == lang,
                            onClick = { viewModel.setLanguage(lang) },
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }
            }
            item {
                Text(stringResource(R.string.settings_region), style = MaterialTheme.typography.labelMedium)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    items(REGION_OPTIONS) { (code, labelRes) ->
                        FilterChip(
                            selected = prefs.trendingRegion.equals(code, ignoreCase = true),
                            onClick = { viewModel.setTrendingRegion(code) },
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.region_ip_title),
                    subtitle = stringResource(R.string.region_ip_privacy),
                    checked = prefs.autoRegionFromIp,
                    onCheckedChange = { viewModel.setAutoRegionFromIp(it) }
                )
                if (prefs.autoRegionFromIp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = regionLookup.countryCode?.let {
                                stringResource(R.string.region_ip_detected, it)
                            } ?: stringResource(R.string.region_ip_current, prefs.trendingRegion),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (regionLookup.isLoading) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                        regionLookup.errorResId?.let { errorResId ->
                            Text(
                                text = stringResource(errorResId),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.detectCountryByIp() },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !regionLookup.isLoading
                        ) {
                            Text(stringResource(R.string.region_ip_refresh))
                        }
                    }
                }
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_dynamic_color),
                    subtitle = stringResource(R.string.settings_dynamic_color_desc),
                    checked = prefs.dynamicColor,
                    onCheckedChange = { viewModel.setDynamicColor(it) }
                )
            }
            item { HorizontalDivider() }

            // ── 8. Storage & Sources Transparency ────────────────────────
            item { SectionHeader(stringResource(R.string.settings_storage)) }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_account)) },
                    supportingContent = {
                        Text(
                            prefs.username?.let { stringResource(R.string.login_logged_in_as, it) }
                                ?: stringResource(R.string.settings_account_signed_out)
                        )
                    },
                    leadingContent = { Icon(Icons.Default.AccountCircle, contentDescription = null) },
                    trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
                    modifier = Modifier.clickable { navController.navigate(Screen.Login.route) }
                )
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            viewModel.clearWatchHistory()
                            Toast.makeText(context, context.getString(R.string.history_cleared), Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.clear_watch_history))
                    }
                    OutlinedButton(
                        onClick = {
                            viewModel.clearSearchHistory()
                            Toast.makeText(context, context.getString(R.string.history_cleared), Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.clear_search_history))
                    }
                }
            }
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.settings_updates_title), style = MaterialTheme.typography.titleSmall)
                        Text(
                            "${stringResource(R.string.settings_current_version)}: v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SwitchPreference(
                            title = stringResource(R.string.settings_auto_update),
                            subtitle = stringResource(R.string.settings_auto_update_desc),
                            checked = prefs.autoCheckUpdates,
                            onCheckedChange = { viewModel.setAutoCheckUpdates(it) }
                        )
                        when (updateState.status) {
                            UpdateStatus.CHECKING -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            UpdateStatus.UP_TO_DATE -> Text(
                                stringResource(R.string.update_up_to_date),
                                color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.bodySmall
                            )
                            UpdateStatus.AVAILABLE -> {
                                val ver = updateState.availableUpdate?.versionName.orEmpty()
                                Button(
                                    onClick = { viewModel.downloadAndInstallUpdate() },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("${stringResource(R.string.update_download_install)} (v$ver)")
                                }
                            }
                            UpdateStatus.DOWNLOADING -> {
                                Text("${stringResource(R.string.update_downloading)} ${updateState.downloadProgress}%")
                                LinearProgressIndicator(
                                    progress = { updateState.downloadProgress / 100f },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                            UpdateStatus.READY_TO_INSTALL, UpdateStatus.NEEDS_PERMISSION -> {
                                Button(
                                    onClick = { viewModel.retryInstallUpdate() },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(stringResource(R.string.update_install_now))
                                }
                            }
                            UpdateStatus.ERROR -> Text(
                                stringResource(updateState.errorResId ?: R.string.update_check_failed),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                            UpdateStatus.IDLE -> Unit
                        }
                        if (updateState.status != UpdateStatus.DOWNLOADING) {
                            OutlinedButton(
                                onClick = { viewModel.checkForUpdatesNow() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.SystemUpdate, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_check_updates))
                            }
                        }
                    }
                }
            }
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.settings_about_sources), style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(R.string.settings_about_sources_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            item { SectionHeader(stringResource(R.string.about_app_title)) }
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.about_developer)) },
                            supportingContent = { Text(stringResource(R.string.about_developer_name)) },
                            leadingContent = {
                                Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            }
                        )
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.about_github_account)) },
                            supportingContent = { Text("github.com/vrblack001") },
                            leadingContent = {
                                Icon(Icons.Default.Code, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            },
                            modifier = Modifier.clickable {
                                uriHandler.openUri("https://github.com/vrblack001")
                            }
                        )
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.about_repository)) },
                            supportingContent = { Text("vrblack001/StreamFlow") },
                            leadingContent = {
                                Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            },
                            modifier = Modifier.clickable {
                                uriHandler.openUri("https://github.com/vrblack001/StreamFlow")
                            }
                        )
                    }
                }
            }
            item {
                Button(
                    onClick = {
                        viewModel.saveAllSettings(
                            pipedUrl,
                            dubbingUrl,
                            blockedKeywords,
                            womenRemoteListUrl,
                            musicRemoteListUrl
                        ) { ok ->
                            val msgRes = if (ok) R.string.settings_saved else R.string.error_unsafe_https_url
                            Toast.makeText(context, context.getString(msgRes), Toast.LENGTH_SHORT).show()
                            if (ok) navController.popBackStack()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 24.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Save, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.save_settings))
                }
            }
        }
    }

    if (showBlockedChannelsDialog) {
        AlertDialog(
            onDismissRequest = { showBlockedChannelsDialog = false },
            title = { Text(stringResource(R.string.blocked_channels_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.blocked_channels_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (blockedChannels.isEmpty()) {
                        Text(
                            stringResource(R.string.no_blocked_channels),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 12.dp)
                        )
                    } else {
                        LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                            items(blockedChannels, key = { it.channelId }) { channel ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            channel.channelName.ifBlank { channel.channelId },
                                            style = MaterialTheme.typography.bodyLarge,
                                            maxLines = 1
                                        )
                                        Text(
                                            channel.channelId,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                    TextButton(onClick = {
                                        viewModel.unblockChannel(channel.channelId)
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.unblocked_notice),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }) {
                                        Text(stringResource(R.string.unblock))
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBlockedChannelsDialog = false }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
fun SwitchPreference(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = subtitle?.let { { Text(it) } },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    )
}
