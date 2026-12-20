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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import dev.streamflow.android.BuildConfig
import dev.streamflow.android.R
import dev.streamflow.android.data.model.AppUpdateState
import dev.streamflow.android.ui.components.IslamicGeometricHeaderAccent
import dev.streamflow.android.ui.viewmodel.SettingsViewModel
import dev.streamflow.android.utils.UrlSecurityValidator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val prefs by viewModel.prefs.collectAsState()
    val urlError by viewModel.urlValidationError.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val context = LocalContext.current

    var pipedUrl by remember(prefs.pipedUrl) { mutableStateOf(prefs.pipedUrl) }
    var dubbingUrl by remember(prefs.dubbingServerUrl) { mutableStateOf(prefs.dubbingServerUrl) }
    var blockedKeywords by remember(prefs.blockedKeywords) { mutableStateOf(prefs.blockedKeywords) }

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
                                viewModel.saveAllSettings(pipedUrl, dubbingUrl, blockedKeywords) { ok ->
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
                            Triple("auto", R.string.source_auto, R.string.source_auto_desc),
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
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_disable_proxy),
                    subtitle = stringResource(R.string.settings_disable_proxy_desc),
                    checked = prefs.disableProxy,
                    onCheckedChange = { viewModel.setDisableProxy(it) }
                )
            }
            item { HorizontalDivider() }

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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    listOf("ar" to "العربية", "en" to "English", "fr" to "Français").forEach { (code, label) ->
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
                OutlinedTextField(
                    value = blockedKeywords,
                    onValueChange = { blockedKeywords = it },
                    label = { Text(stringResource(R.string.settings_blocked_keywords)) },
                    placeholder = { Text(stringResource(R.string.settings_blocked_keywords_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2
                )
            }
            item { HorizontalDivider() }

            // ── 5. Playback & Gestures ───────────────────────────────────
            item { SectionHeader(stringResource(R.string.settings_playback)) }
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
                SwitchPreference(
                    title = stringResource(R.string.settings_dynamic_color),
                    subtitle = stringResource(R.string.settings_dynamic_color_desc),
                    checked = prefs.dynamicColor,
                    onCheckedChange = { viewModel.setDynamicColor(it) }
                )
            }
            item { HorizontalDivider() }

            // ── 8. In-App Updates, Storage & Sources ─────────────────────
            item { SectionHeader(stringResource(R.string.settings_updates)) }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_auto_updates),
                    subtitle = stringResource(R.string.settings_auto_updates_desc),
                    checked = prefs.autoCheckUpdates,
                    onCheckedChange = { viewModel.setAutoCheckUpdates(it) }
                )
            }
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.update_current_version, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.titleSmall
                        )
                        when (val uState = updateState) {
                            AppUpdateState.Idle -> Unit
                            AppUpdateState.Checking -> {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text(stringResource(R.string.update_checking), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            AppUpdateState.UpToDate -> {
                                Text(stringResource(R.string.update_up_to_date), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                            is AppUpdateState.Available -> {
                                Text(stringResource(R.string.update_available_title, uState.info.versionName), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
                                if (uState.info.releaseNotes.isNotBlank()) {
                                    Text(uState.info.releaseNotes, style = MaterialTheme.typography.bodySmall, maxLines = 4)
                                }
                                Button(onClick = { viewModel.startUpdateDownload(uState.info) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.update_now))
                                }
                            }
                            is AppUpdateState.Downloading -> {
                                Text(stringResource(R.string.update_downloading, uState.progressPercent), style = MaterialTheme.typography.bodySmall)
                                LinearProgressIndicator(progress = { uState.progressPercent / 100f }, modifier = Modifier.fillMaxWidth())
                            }
                            is AppUpdateState.NeedsInstallPermission -> {
                                Text(stringResource(R.string.update_permission_needed), style = MaterialTheme.typography.bodySmall)
                                Button(onClick = { viewModel.retryInstall() }, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.update_grant_install))
                                }
                            }
                            is AppUpdateState.ReadyToInstall -> {
                                Button(onClick = { viewModel.retryInstall() }, modifier = Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.update_install_now))
                                }
                            }
                            is AppUpdateState.Error -> {
                                Text(uState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        if (updateState !is AppUpdateState.Checking && updateState !is AppUpdateState.Downloading) {
                            OutlinedButton(
                                onClick = { viewModel.checkForUpdates() },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.SystemUpdate, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.update_check_now))
                            }
                        }
                    }
                }
            }
            item { HorizontalDivider() }

            // ── 9. Storage & Sources Transparency ────────────────────────
            item { SectionHeader(stringResource(R.string.settings_storage)) }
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
            item {
                Button(
                    onClick = {
                        viewModel.saveAllSettings(pipedUrl, dubbingUrl, blockedKeywords) { ok ->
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
