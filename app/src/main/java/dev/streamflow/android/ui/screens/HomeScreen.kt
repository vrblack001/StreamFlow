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
import dev.streamflow.android.ui.components.*
import dev.streamflow.android.ui.navigation.Screen
import dev.streamflow.android.ui.theme.IslamicGold
import dev.streamflow.android.ui.viewmodel.HomeViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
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
                            color = IslamicGold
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
            // Category Tabs with horizontal scroll
            ScrollableTabRow(
                selectedTabIndex = pagerState.currentPage,
                edgePadding = 12.dp
            ) {
                categories.forEachIndexed { index, (label, _) ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(index) }
                        },
                        text = {
                            Text(
                                text = label,
                                color = if (pagerState.currentPage == index) IslamicGold else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    )
                }
            }

            // Swipeable HorizontalPager for smooth gesture navigation between categories
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                val categoryQuery = categories[page].second
                LaunchedEffect(page) {
                    if (categoryQuery.isNotBlank()) {
                        viewModel.loadCategory(categoryQuery)
                    } else {
                        viewModel.loadTrending()
                    }
                }

                when {
                    uiState.isLoading -> LoadingIndicator()
                    uiState.error != null -> ErrorView(
                        message = uiState.error!!,
                        onRetry = {
                            if (categoryQuery.isNotBlank()) viewModel.loadCategory(categoryQuery)
                            else viewModel.loadTrending()
                        }
                    )
                    else -> {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                            contentPadding = PaddingValues(bottom = 12.dp)
                        ) {
                            items(uiState.videos, key = { it.videoId + it.url }) { video ->
                                VideoCard(
                                    item = video,
                                    onClick = { navController.navigate(Screen.Player.createRoute(video.videoId)) },
                                    onChannelClick = {
                                        val channelId = video.uploaderUrl.substringAfterLast("/")
                                        navController.navigate(Screen.Channel.createRoute(channelId))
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
