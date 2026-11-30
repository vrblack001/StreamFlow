package dev.streamflow.android.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import dev.streamflow.android.R
import dev.streamflow.android.ui.theme.IslamicGold
import dev.streamflow.android.ui.viewmodel.SettingsViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    navController: NavController,
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val prefs by viewModel.prefs.collectAsState()
    val context = LocalContext.current
    var pipedUrl by remember(prefs.pipedUrl) { mutableStateOf(prefs.pipedUrl) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                },
                title = { Text(stringResource(R.string.settings)) },
                actions = {
                    TextButton(
                        onClick = {
                            viewModel.saveAllSettings(pipedUrl)
                            Toast.makeText(context, context.getString(R.string.settings_saved), Toast.LENGTH_SHORT).show()
                            navController.popBackStack()
                        }
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, tint = IslamicGold)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.save), color = IslamicGold)
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // ── 1. Video Extraction Engine (New Feature) ─────────────────
            item {
                Text(
                    stringResource(R.string.settings_source),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(stringResource(R.string.settings_source_mode), style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(8.dp))

                        // Option 1: Direct YouTube
                        Row(
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            RadioButton(
                                selected = prefs.sourceMode == "direct",
                                onClick = { viewModel.setSourceMode("direct") }
                            )
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(stringResource(R.string.source_direct), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(R.string.source_direct_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        // Option 2: Auto (Direct + Piped fallback)
                        Row(
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        ) {
                            RadioButton(
                                selected = prefs.sourceMode == "auto",
                                onClick = { viewModel.setSourceMode("auto") }
                            )
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(stringResource(R.string.source_auto), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(R.string.source_auto_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        // Option 3: Piped Only
                        Row(
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        ) {
                            RadioButton(
                                selected = prefs.sourceMode == "piped",
                                onClick = { viewModel.setSourceMode("piped") }
                            )
                            Column(Modifier.padding(start = 8.dp)) {
                                Text(stringResource(R.string.source_piped), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(R.string.source_piped_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            item { HorizontalDivider() }

            // ── 2. Piped Server Settings ──────────────────────────────────
            item {
                Text(
                    stringResource(R.string.settings_network),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            item {
                OutlinedTextField(
                    value = pipedUrl,
                    onValueChange = { pipedUrl = it },
                    label = { Text(stringResource(R.string.settings_piped_instance)) },
                    placeholder = { Text(stringResource(R.string.settings_piped_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    trailingIcon = {
                        IconButton(onClick = {
                            viewModel.savePipedUrl(pipedUrl)
                            Toast.makeText(context, context.getString(R.string.settings_saved), Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Default.Save, contentDescription = stringResource(R.string.save))
                        }
                    }
                )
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

            // ── 3. Playback & Gesture Settings ───────────────────────────
            item {
                Text(
                    stringResource(R.string.settings_playback),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_gestures),
                    subtitle = stringResource(R.string.settings_gestures_desc),
                    checked = true,
                    onCheckedChange = {}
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

            // ── 4. Smart Enhancements ────────────────────────────────────
            item {
                Text(
                    stringResource(R.string.settings_enhancements),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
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

            // ── 5. Appearance & Theme ────────────────────────────────────
            item {
                Text(
                    stringResource(R.string.settings_appearance),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            item {
                SwitchPreference(
                    title = stringResource(R.string.settings_dynamic_color),
                    subtitle = stringResource(R.string.settings_dynamic_color_desc),
                    checked = prefs.dynamicColor,
                    onCheckedChange = { viewModel.setDynamicColor(it) }
                )
            }
            item {
                Button(
                    onClick = {
                        viewModel.saveAllSettings(pipedUrl)
                        Toast.makeText(context, context.getString(R.string.settings_saved), Toast.LENGTH_SHORT).show()
                        navController.popBackStack()
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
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
