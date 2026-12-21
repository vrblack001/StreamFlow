package dev.streamflow.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import coil.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import android.content.Context
import dev.streamflow.android.R
import dev.streamflow.android.data.local.dao.DownloadDao
import dev.streamflow.android.data.local.dao.LocalPlaylistDao
import dev.streamflow.android.data.local.dao.SubscriptionDao
import dev.streamflow.android.data.local.dao.WatchHistoryDao
import dev.streamflow.android.data.local.entity.DownloadEntity
import dev.streamflow.android.data.local.entity.LocalPlaylistEntity
import dev.streamflow.android.data.local.entity.LocalPlaylistVideoEntity
import dev.streamflow.android.data.local.entity.LocalSubscriptionEntity
import dev.streamflow.android.data.model.Channel
import dev.streamflow.android.data.model.StreamItem
import dev.streamflow.android.data.repository.ContentBlockedException
import dev.streamflow.android.data.repository.VideoRepository
import dev.streamflow.android.ui.components.*
import dev.streamflow.android.ui.navigation.Screen
import dev.streamflow.android.ui.theme.IslamicEmeraldLight
import dev.streamflow.android.ui.theme.IslamicGold
import dev.streamflow.android.ui.viewmodel.TrendingViewModel
import dev.streamflow.android.utils.ContentModeration
import dev.streamflow.android.utils.DownloadManager
import dev.streamflow.android.utils.DownloadStatus
import dev.streamflow.android.utils.PreferencesManager
import dev.streamflow.android.utils.UrlSecurityValidator
import dev.streamflow.android.utils.formatCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
            TopAppBar(
                title = { Text(stringResource(R.string.nav_trending)) },
                actions = {
                    IconButton(onClick = { viewModel.load() }) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                    }
                }
            )
        },
        bottomBar = {
            StreamFlowBottomBar(navController = navController, selectedRoute = Screen.Trending.route)
        }
    ) { padding ->
        when {
            uiState.isLoading -> LoadingIndicator()
            uiState.error != null -> ErrorView(uiState.error!!, onRetry = { viewModel.load() })
            uiState.videos.isEmpty() -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    stringResource(R.string.error_load_content_generic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding)
            ) {
                items(uiState.videos, key = { it.videoId + it.url }) { video ->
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

    private val _isLoading = MutableStateFlow(true)
    val isLoading = _isLoading.asStateFlow()

    private val _loadError = MutableStateFlow(false)
    val loadError = _loadError.asStateFlow()

    private var feedJob: Job? = null

    /** Loads the latest uploads from every locally subscribed channel (bounded concurrency). */
    fun refresh(subs: List<LocalSubscriptionEntity> = subscriptions.value) {
        feedJob?.cancel()
        if (subs.isEmpty()) {
            _feedVideos.value = emptyList()
            _isLoading.value = false
            _loadError.value = false
            return
        }
        feedJob = viewModelScope.launch {
            _isLoading.value = true
            _loadError.value = false
            val semaphore = Semaphore(4)
            val results: List<Result<Channel>> = coroutineScope {
                subs.map { sub ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit { repository.getChannel(sub.channelId) }
                    }
                }.awaitAll()
            }
            val failed = results.count {
                it.isFailure && it.exceptionOrNull() !is ContentBlockedException
            }
            val videos = results.mapNotNull { it.getOrNull() }
                .flatMap { ch ->
                    ch.relatedStreams
                        .filter { it.videoId.isNotBlank() }
                        .sortedByDescending { it.uploaded }
                        .take(8)
                }
                .distinctBy { it.videoId }
                .sortedByDescending { it.uploaded }
            _feedVideos.value = videos
            _loadError.value = failed > 0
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
    val loadError by viewModel.loadError.collectAsState()

    LaunchedEffect(subscriptions.map { it.channelId }) {
        viewModel.refresh(subscriptions)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_subscriptions)) },
                actions = {
                    if (subscriptions.isNotEmpty()) {
                        IconButton(onClick = { viewModel.refresh(subscriptions) }) {
                            Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                        }
                    }
                }
            )
        },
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
                    LazyRow(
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

                item {
                    Text(
                        stringResource(R.string.latest_from_subs),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        color = IslamicGold
                    )
                }

                when {
                    isLoading && feedVideos.isEmpty() -> item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                stringResource(R.string.subs_feed_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    feedVideos.isEmpty() && loadError -> item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                stringResource(R.string.subs_feed_error),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(Modifier.height(12.dp))
                            OutlinedButton(onClick = { viewModel.refresh(subscriptions) }) {
                                Text(stringResource(R.string.retry))
                            }
                        }
                    }
                    feedVideos.isEmpty() -> item {
                        Text(
                            stringResource(R.string.subs_feed_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                    else -> {
                        items(feedVideos, key = { it.videoId + it.url }) { video ->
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
                        if (loadError) {
                            item {
                                Text(
                                    stringResource(R.string.subs_feed_error),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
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
    private val downloadDao: DownloadDao,
    private val prefs: PreferencesManager
) : ViewModel() {
    val history = combine(
        historyDao.getAllHistory(),
        prefs.blockWomenContent,
        prefs.blockMusicContent
    ) { list, blockWomen, blockMusic ->
        list.filterNot {
            ContentModeration.isBlockedText("${it.title} ${it.uploaderName}", blockWomen, blockMusic)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists = playlistDao.getAllPlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads = combine(
        downloadDao.getAllDownloads(),
        prefs.blockWomenContent,
        prefs.blockMusicContent
    ) { list, blockWomen, blockMusic ->
        list.filterNot { ContentModeration.isBlockedText(it.title, blockWomen, blockMusic) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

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
                                    .clip(RoundedCornerShape(4.dp))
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
@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val downloadDao: DownloadDao,
    private val downloadManager: DownloadManager,
    private val prefs: PreferencesManager
) : ViewModel() {
    val downloads = combine(
        downloadDao.getAllDownloads(),
        prefs.blockWomenContent,
        prefs.blockMusicContent
    ) { list, blockWomen, blockMusic ->
        list.filterNot {
            ContentModeration.isBlockedText("${it.title} ${it.quality}", blockWomen, blockMusic)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val progress: StateFlow<Map<String, dev.streamflow.android.utils.DownloadProgress>> =
        downloadManager.progress

    fun deleteDownload(videoId: String) = downloadManager.deleteDownload(videoId)
    fun dismissStatus(videoId: String) = downloadManager.clearFinishedStatus(videoId)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    navController: NavController,
    viewModel: DownloadsViewModel = hiltViewModel()
) {
    val downloads by viewModel.downloads.collectAsState()
    val progress by viewModel.progress.collectAsState()
    var pendingDelete by remember { mutableStateOf<DownloadEntity?>(null) }

    val completedIds = downloads.map { it.videoId }.toSet()
    val activeDownloads = progress.values
        .filter { it.videoId !in completedIds && it.status != DownloadStatus.COMPLETED }
        .sortedBy { it.videoId }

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
        if (downloads.isEmpty() && activeDownloads.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Text(stringResource(R.string.no_downloads), style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.downloads_header_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(
                            stringResource(R.string.downloads_count, downloads.size),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            stringResource(R.string.downloads_header_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider()
                }

                // In-progress / failed downloads are read live from the app-scoped manager.
                items(activeDownloads, key = { "active_${it.videoId}" }) { item ->
                    ListItem(
                        headlineContent = {
                            Text(item.title.ifBlank { item.videoId }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            Column {
                                if (item.status == DownloadStatus.FAILED) {
                                    Text(
                                        item.error ?: stringResource(R.string.download_failed_notice),
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                } else {
                                    Text(
                                        "${stringResource(R.string.download_in_progress)} ${item.percent}%",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    LinearProgressIndicator(
                                        progress = { item.percent / 100f },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        },
                        leadingContent = { Icon(Icons.Default.Downloading, contentDescription = null) },
                        trailingContent = {
                            if (item.status == DownloadStatus.FAILED) {
                                IconButton(onClick = { viewModel.dismissStatus(item.videoId) }) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.close))
                                }
                            }
                        }
                    )
                    HorizontalDivider()
                }

                items(downloads, key = { it.videoId }) { entry ->
                    ListItem(
                        headlineContent = {
                            Text(entry.title.ifBlank { entry.videoId }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = {
                            Text(
                                buildString {
                                    append(entry.quality.ifBlank { "MP4" })
                                    if (entry.fileSize > 0) {
                                        append(" • ")
                                        append(formatFileSize(entry.fileSize))
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        leadingContent = {
                            AsyncImage(
                                model = entry.thumbnail,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(80.dp, 45.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        },
                        trailingContent = {
                            IconButton(onClick = { pendingDelete = entry }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.download_delete),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        },
                        modifier = Modifier.clickable {
                            UrlSecurityValidator.sanitizeVideoId(entry.videoId)?.let { id ->
                                navController.navigate(Screen.Player.createRoute(id))
                            }
                        }
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.download_delete)) },
            text = { Text(stringResource(R.string.delete_download_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteDownload(entry.videoId)
                    pendingDelete = null
                }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) "${"%.1f".format(mb)} MB" else "${bytes / 1024} KB"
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

    private val _hasError = MutableStateFlow(false)
    val hasError = _hasError.asStateFlow()

    private val _isBlocked = MutableStateFlow(false)
    val isBlocked = _isBlocked.asStateFlow()

    fun load(channelId: String) {
        viewModelScope.launch {
            _channel.value = null
            _isLoading.value = true
            _hasError.value = false
            _isBlocked.value = false
            repository.getChannel(channelId)
                .onSuccess { _channel.value = it }
                .onFailure { e ->
                    if (e is ContentBlockedException) _isBlocked.value = true else _hasError.value = true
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
    val hasError by viewModel.hasError.collectAsState()
    val isBlocked by viewModel.isBlocked.collectAsState()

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
        when {
            isLoading -> LoadingIndicator(Modifier.padding(padding))
            isBlocked -> Box(
                Modifier.fillMaxSize().padding(padding).padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        Icons.Default.Block,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        stringResource(R.string.content_blocked_notice),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    OutlinedButton(onClick = { navController.popBackStack() }) {
                        Text(stringResource(R.string.back))
                    }
                }
            }
            hasError -> ErrorView(
                message = stringResource(R.string.error_load_content_generic),
                onRetry = { viewModel.load(channelId) },
                modifier = Modifier.padding(padding)
            )
            channel == null -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.error_load_content_generic))
            }
            else -> channel?.let { ch ->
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
                                Text(
                                    stringResource(R.string.channel_subscribers, ch.subscriberCount.formatCount()),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (ch.description.isNotBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(ch.description, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            HorizontalDivider(Modifier.padding(vertical = 12.dp))
                        }
                    }

                    if (ch.relatedStreams.isEmpty()) {
                        item {
                            Text(
                                stringResource(R.string.channel_no_videos),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(24.dp)
                            )
                        }
                    } else {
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
}

// ── 7. Playlist Screen ───────────────────────────────────────────────
@HiltViewModel
class PlaylistViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val playlistDao: LocalPlaylistDao,
    private val prefs: PreferencesManager
) : ViewModel() {
    private val playlistId: Long = (savedStateHandle.get<String>("playlistId") ?: "")
        .toLongOrNull() ?: -1L

    val playlist: Flow<LocalPlaylistEntity?> =
        if (playlistId > 0) playlistDao.getPlaylistById(playlistId) else flowOf(null)

    val videos: Flow<List<LocalPlaylistVideoEntity>> =
        if (playlistId > 0) {
            combine(
                playlistDao.getVideosForPlaylist(playlistId),
                prefs.blockWomenContent,
                prefs.blockMusicContent
            ) { list, blockWomen, blockMusic ->
                list.filterNot {
                    ContentModeration.isBlockedText("${it.title} ${it.uploaderName}", blockWomen, blockMusic)
                }
            }
        } else flowOf(emptyList())

    fun removeVideo(videoId: String) {
        if (playlistId <= 0) return
        viewModelScope.launch { playlistDao.removeVideoFromPlaylist(playlistId, videoId) }
    }

    fun deletePlaylist(onDeleted: () -> Unit) {
        if (playlistId <= 0) {
            onDeleted()
            return
        }
        viewModelScope.launch {
            playlistDao.deleteVideosOfPlaylist(playlistId)
            playlistDao.deletePlaylistById(playlistId)
            onDeleted()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(
    navController: NavController,
    playlistId: String,
    viewModel: PlaylistViewModel = hiltViewModel()
) {
    val playlist by viewModel.playlist.collectAsState(initial = null)
    val videos by viewModel.videos.collectAsState(initial = emptyList())
    var confirmDelete by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = {
                    Text(
                        playlist?.name ?: stringResource(R.string.playlists),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    if (playlist != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = stringResource(R.string.delete_playlist),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (videos.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(if (playlist == null) R.string.no_playlist_found else R.string.playlist_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize().padding(padding)) {
                item {
                    Text(
                        stringResource(R.string.playlist_video_count, videos.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
                items(videos, key = { it.videoId }) { video ->
                    ListItem(
                        headlineContent = {
                            Text(video.title.ifBlank { video.videoId }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        },
                        supportingContent = { Text(video.uploaderName) },
                        leadingContent = {
                            AsyncImage(
                                model = video.thumbnail,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(80.dp, 45.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        },
                        trailingContent = {
                            IconButton(onClick = { viewModel.removeVideo(video.videoId) }) {
                                Icon(
                                    Icons.Default.RemoveCircleOutline,
                                    contentDescription = stringResource(R.string.remove_from_playlist),
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        },
                        modifier = Modifier.clickable {
                            UrlSecurityValidator.sanitizeVideoId(video.videoId)?.let { id ->
                                navController.navigate(Screen.Player.createRoute(id))
                            }
                        }
                    )
                    HorizontalDivider()
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_playlist)) },
            text = { Text(stringResource(R.string.delete_playlist_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.deletePlaylist { navController.popBackStack() }
                }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

// ── 8. Login Screen (Piped Account) ──────────────────────────────────
data class LoginUiState(
    val username: String? = null,
    val pipedUrl: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: VideoRepository,
    private val prefs: PreferencesManager
) : ViewModel() {
    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                prefs.username,
                prefs.pipedInstanceUrl,
                prefs.pipedTokenInstance
            ) { user, url, tokenInstance ->
                // A stored profile only counts as logged in when its token was
                // issued by the instance currently selected.
                val loggedInUser = user?.takeIf {
                    it.isNotBlank() && tokenInstance.isNotBlank() && tokenInstance == url
                }
                loggedInUser to url
            }.collect { (user, url) ->
                _uiState.update { it.copy(username = user, pipedUrl = url) }
            }
        }
    }

    fun login(username: String, password: String) {
        if (_uiState.value.isLoading) return
        val user = username.trim().take(64)
        if (user.isBlank() || password.isBlank()) {
            _uiState.update {
                it.copy(error = context.getString(R.string.login_failed), message = null)
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, message = null) }
            repository.login(user, password)
                .onSuccess { session ->
                    prefs.savePipedSession(session.token, user, session.instanceUrl)
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            error = null,
                            message = context.getString(R.string.login_success)
                        )
                    }
                }
                .onFailure { e ->
                    val msg = if (e.message?.contains("Invalid Piped instance", ignoreCase = true) == true) {
                        context.getString(R.string.login_requires_instance)
                    } else {
                        context.getString(R.string.login_failed)
                    }
                    _uiState.update { it.copy(isLoading = false, error = msg, message = null) }
                }
        }
    }

    fun logout() {
        viewModelScope.launch {
            prefs.logout()
            _uiState.update {
                it.copy(error = null, message = context.getString(R.string.login_logged_out))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    navController: NavController,
    viewModel: LoginViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                title = { Text(stringResource(R.string.login_title)) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                stringResource(R.string.login_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (state.pipedUrl.isNotBlank()) {
                Text(
                    text = state.pipedUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (state.username != null) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AccountCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                stringResource(R.string.login_logged_in_as, state.username.orEmpty()),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        OutlinedButton(
                            onClick = { viewModel.logout() },
                            enabled = !state.isLoading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Logout, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.login_logout))
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it.take(64) },
                    label = { Text(stringResource(R.string.login_username)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next)
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.login_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { viewModel.login(username, password) }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { viewModel.login(username, password) },
                    enabled = !state.isLoading && username.isNotBlank() && password.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (state.isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(stringResource(R.string.login_submit))
                }
            }

            state.error?.let { msg ->
                Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            state.message?.let { msg ->
                Text(msg, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
