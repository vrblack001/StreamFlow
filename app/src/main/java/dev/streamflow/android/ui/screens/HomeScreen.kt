package dev.streamflow.android.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import dev.streamflow.android.R
import dev.streamflow.android.data.model.AppUpdateState
import dev.streamflow.android.ui.components.*
import dev.streamflow.android.ui.navigation.Screen
import dev.streamflow.android.ui.viewmodel.HomeViewModel
import dev.streamflow.android.ui.viewmodel.TabFeedState
import dev.streamflow.android.utils.UrlSecurityValidator
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val tabsState by viewModel.tabs.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val scope = rememberCoroutineScope()

    val categories = listOf(
        Pair(stringResource(R.string.cat_all), ""),
        Pair(stringResource(R.string.cat_quran), "تلاوة القرآن الكريم"),
        Pair(stringResource(R.string.cat_lectures), "دروس دينية ومحاضرات"),
        Pair(stringResource(R.string.cat_nasheed), "أناشيد إسلامية بدون موسيقى"),
        Pair(stringResource(R.string.cat_seerah), "السيرة النبوية والتاريخ الإسلامي"),
        Pair(stringResource(R.string.cat_podcast), "بودكاست إسلامي"),
        Pair(stringResource(R.string.cat_tech), "علوم وتقنية نافعة"),
        Pair(stringResource(R.string.cat_docs), "وثائقيات هادفة")
    )

    val pagerState = rememberPagerState(pageCount = { categories.size })

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.app_tagline),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { navController.navigate(Screen.Search.createRoute()) }) {
                            Icon(Icons.Default.Search, contentDescription = stringResource(R.string.search))
                        }
                        IconButton(onClick = { navController.navigate(Screen.Settings.route) }) {
                            Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
                        }
                    }
                )
                IslamicGeometricHeaderAccent()
            }
        },
        bottomBar = {
            StreamFlowBottomBar(navController = navController, selectedRoute = Screen.Home.route)
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
        ) {
            // In-App Update Banner (when newer release is available on GitHub)
            when (val uState = updateState) {
                is AppUpdateState.Available -> {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.update_available_title, uState.info.versionName),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = stringResource(R.string.update_available_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                            Row {
                                TextButton(onClick = { viewModel.dismissUpdateBanner() }) {
                                    Text(stringResource(R.string.cancel))
                                }
                                Button(onClick = { viewModel.startUpdateDownload(uState.info) }) {
                                    Text(stringResource(R.string.update_now))
                                }
                            }
                        }
                    }
                }
                is AppUpdateState.Downloading -> {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                text = stringResource(R.string.update_downloading, uState.progressPercent),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { uState.progressPercent / 100f },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
                is AppUpdateState.NeedsInstallPermission -> {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                stringResource(R.string.update_permission_needed),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Button(onClick = { viewModel.retryInstall() }) {
                                Text(stringResource(R.string.update_grant_install))
                            }
                        }
                    }
                }
                is AppUpdateState.ReadyToInstall -> {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                stringResource(R.string.update_ready_to_install, uState.info.versionName),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Button(onClick = { viewModel.retryInstall() }) {
                                Text(stringResource(R.string.update_install_now))
                            }
                        }
                    }
                }
                else -> Unit
            }

            ScrollableTabRow(
                selectedTabIndex = pagerState.currentPage,
                edgePadding = 12.dp
            ) {
                categories.forEachIndexed { index, (label, _) ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = {
                            Text(
                                text = label,
                                color = if (pagerState.currentPage == index)
                                    MaterialTheme.colorScheme.secondary
                                else
                                    MaterialTheme.colorScheme.onSurface
                            )
                        }
                    )
                }
            }

            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val categoryQuery = categories[page].second
                val pageState = tabsState[page] ?: TabFeedState(isLoading = true)

                LaunchedEffect(page) {
                    viewModel.loadTab(page, categoryQuery)
                }

                when {
                    pageState.isLoading -> LoadingIndicator()
                    pageState.error != null -> ErrorView(
                        message = pageState.error,
                        onRetry = { viewModel.loadTab(page, categoryQuery, forceRefresh = true) }
                    )
                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 12.dp)
                        ) {
                            items(pageState.videos, key = { "${it.videoId}_${it.url}" }) { video ->
                                VideoCard(
                                    item = video,
                                    onClick = {
                                        if (video.videoId.isNotBlank()) {
                                            navController.navigate(Screen.Player.createRoute(video.videoId))
                                        }
                                    },
                                    onChannelClick = {
                                        UrlSecurityValidator.sanitizeChannelId(video.uploaderUrl)?.let { chId ->
                                            navController.navigate(Screen.Channel.createRoute(chId))
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
