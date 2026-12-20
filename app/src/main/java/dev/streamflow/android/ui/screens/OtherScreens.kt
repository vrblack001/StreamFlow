package dev.streamflow.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.streamflow.android.R
import dev.streamflow.android.data.local.dao.DownloadDao
import dev.streamflow.android.data.local.dao.LocalPlaylistDao
import dev.streamflow.android.data.local.dao.SubscriptionDao
import dev.streamflow.android.data.local.dao.WatchHistoryDao
import dev.streamflow.android.data.local.entity.DownloadEntity
import dev.streamflow.android.data.local.entity.LocalPlaylistEntity
import dev.streamflow.android.data.local.entity.LocalSubscriptionEntity
import dev.streamflow.android.data.local.entity.WatchHistoryEntity
import dev.streamflow.android.data.model.Channel
import dev.streamflow.android.data.model.PlaylistResponse
import dev.streamflow.android.data.model.StreamItem
import dev.streamflow.android.data.repository.VideoRepository
import dev.streamflow.android.ui.components.*
import dev.streamflow.android.ui.navigation.Screen
import dev.streamflow.android.ui.theme.IslamicEmeraldLight
import dev.streamflow.android.ui.theme.IslamicGold
import dev.streamflow.android.ui.viewmodel.TrendingViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

// ── 1. Trending Screen ───────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrendingScreen(
    navController: NavController,
    viewModel: TrendingViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.nav_trending)) })
        },
        bottomBar = {
            StreamFlowBottomBar(navController = navController, selectedRoute = Screen.Trending.route)
        }
    ) { padding ->
        when {
            uiState.isLoading -> LoadingIndicator()
            uiState.error != null -> ErrorView(uiState.error!!, onRetry = { viewModel.load() })
            else -> LazyColumn(contentPadding = padding) {
                items(uiState.videos, key = { it.videoId + it.url }) { video ->
                    VideoCard(
                        item = video,
                        onClick = {
                            if (video.videoId.isNotBlank()) {
                                navController.navigate(Screen.Player.createRoute(video.videoId))
                            }
                        },
                        onChannelClick = {
                            dev.streamflow.android.utils.UrlSecurityValidator.sanitizeChannelId(video.uploaderUrl)?.let { chId ->
                                navController.navigate(Screen.Channel.createRoute(chId))
                            }
                        }
                    )
                }
            }
        }
    }
}

// ── 2. Subscriptions Screen ──────────────────────────────────────────
@HiltViewModel
class SubscriptionsViewModel @Inject constructor(
    private val subscriptionDao: SubscriptionDao,
    private val repository: VideoRepository
) : ViewModel() {
    val subscriptions = subscriptionDao.getAllSubscriptions()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _feedVideos = MutableStateFlow<List<StreamItem>>(emptyList())
    val feedVideos = _feedVideos.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading = _isLoading.asStateFlow()

    fun loadChannelFeed(channelId: String) {
        viewModelScope.launch {
            _isLoading.value = true
            repository.getChannel(channelId).onSuccess { ch ->
                _feedVideos.value = ch.relatedStreams
            }
            _isLoading.value = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    navController: NavController,
    viewModel: SubscriptionsViewModel = hiltViewModel()
) {
    val subscriptions by viewModel.subscriptions.collectAsState()
    val feedVideos by viewModel.feedVideos.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_subscriptions)) }) },
        bottomBar = { StreamFlowBottomBar(navController, Screen.Subscriptions.route) }
    ) { padding ->
        if (subscriptions.isEmpty()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.no_subscriptions),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                // Horizontal subscribed channels list
                item {
                    Text(
                        stringResource(R.string.subscribed_channels),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(16.dp),
                        color = IslamicGold
                    )
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(subscriptions, key = { it.channelId }) { sub ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(72.dp)
                                    .clickable {
                                        navController.navigate(Screen.Channel.createRoute(sub.channelId))
                                    }
                            ) {
                                AsyncImage(
                                    model = sub.avatarUrl,
                                    contentDescription = sub.name,
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(CircleShape)
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = sub.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 12.dp))
                }

                // Channel videos or placeholder
                if (isLoading) {
                    item { LoadingIndicator() }
                } else if (feedVideos.isNotEmpty()) {
                    items(feedVideos, key = { it.videoId + it.url }) { video ->
                        VideoCard(
                            item = video,
                            onClick = { navController.navigate(Screen.Player.createRoute(video.videoId)) },
                            onChannelClick = {
                                navController.navigate(Screen.Channel.createRoute(video.uploaderUrl.substringAfterLast("/")))
                            }
                        )
                    }
                }
            }
        }
    }
}

// ── 3. Library Screen ────────────────────────────────────────────────
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val historyDao: WatchHistoryDao,
    private val playlistDao: LocalPlaylistDao,
    private val downloadDao: DownloadDao
) : ViewModel() {
    val history = historyDao.getAllHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists = playlistDao.getAllPlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads = downloadDao.getAllDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun clearHistory() = viewModelScope.launch { historyDao.clearAll() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    navController: NavController,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val history by viewModel.history.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val downloads by viewModel.downloads.collectAsState()

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_library)) }) },
        bottomBar = { StreamFlowBottomBar(navController, Screen.Library.route) }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Quick Navigation Cards
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ElevatedCard(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { navController.navigate(Screen.History.route) }
                    ) {
                        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.History, contentDescription = null, tint = IslamicEmeraldLight)
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.watch_history), style = MaterialTheme.typography.titleSmall)
                            Text("${history.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    ElevatedCard(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { navController.navigate(Screen.Downloads.route) }
                    ) {
                        Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Download, contentDescription = null, tint = IslamicGold)
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.downloads), style = MaterialTheme.typography.titleSmall)
                            Text("${downloads.size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Playlists Section
            item {
                Text(
                    stringResource(R.string.playlists),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (playlists.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.no_playlists),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(playlists, key = { it.id }) { pl ->
                    ListItem(
                        headlineContent = { Text(pl.name) },
                        leadingContent = { Icon(Icons.Default.PlaylistPlay, contentDescription = null) },
                        modifier = Modifier.clickable {
                            navController.navigate(Screen.Playlist.createRoute(pl.id.toString()))
                        }
                    )
                }
            }
        }
    }
}

// ── 4. History Screen ────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    navController: NavController,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val history by viewModel.history.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = { Text(stringResource(R.string.watch_history)) },
                actions = {
                    if (history.isNotEmpty()) {
                        IconButton(onClick = { viewModel.clearHistory() }) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = stringResource(R.string.clear))
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (history.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.no_history))
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                items(history, key = { it.videoId }) { item ->
                    ListItem(
                        headlineContent = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(item.uploaderName) },
                        leadingContent = {
                            AsyncImage(
                                model = item.thumbnail,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(80.dp, 45.dp)
                                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                            )
                        },
                        modifier = Modifier.clickable {
                            navController.navigate(Screen.Player.createRoute(item.videoId))
                        }
                    )
                }
            }
        }
    }
}

// ── 5. Downloads Screen ──────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(navController: NavController) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = { Text(stringResource(R.string.downloads)) }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.no_downloads))
        }
    }
}

// ── 6. Channel Screen ────────────────────────────────────────────────
@HiltViewModel
class ChannelViewModel @Inject constructor(
    private val repository: VideoRepository
) : ViewModel() {
    private val _channel = MutableStateFlow<Channel?>(null)
    val channel = _channel.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading = _isLoading.asStateFlow()

    fun load(channelId: String) {
        viewModelScope.launch {
            _isLoading.value = true
            repository.getChannel(channelId).onSuccess {
                _channel.value = it
            }
            _isLoading.value = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(
    navController: NavController,
    channelId: String,
    viewModel: ChannelViewModel = hiltViewModel()
) {
    val channel by viewModel.channel.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()

    LaunchedEffect(channelId) {
        viewModel.load(channelId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = { Text(channel?.name ?: "") }
            )
        }
    ) { padding ->
        if (isLoading) {
            LoadingIndicator()
        } else {
            channel?.let { ch ->
                LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            AsyncImage(
                                model = ch.avatarUrl,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(80.dp)
                                    .clip(CircleShape)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(ch.name, style = MaterialTheme.typography.titleLarge)
                            if (ch.subscriberCount > 0) {
                                Text("${ch.subscriberCount} مشترك", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (ch.description.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(ch.description, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            HorizontalDivider(Modifier.padding(vertical = 12.dp))
                        }
                    }

                    items(ch.relatedStreams, key = { it.videoId + it.url }) { video ->
                        VideoCard(
                            item = video,
                            onClick = {
                                if (video.videoId.isNotBlank()) {
                                    navController.navigate(Screen.Player.createRoute(video.videoId))
                                }
                            },
                            onChannelClick = {}
                        )
                    }
                }
            }
        }
    }
}

// ── 7. Playlist Screen ───────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(navController: NavController, playlistId: String) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = { Text(stringResource(R.string.playlists)) }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text("قائمة التشغيل رقم $playlistId")
        }
    }
}

// ── 8. Login Screen ──────────────────────────────────────────────────
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(navController: NavController) {
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = { Text("Piped Login") }
            )
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            Text("تسجيل الدخول إلى حساب Piped")
        }
    }
}
