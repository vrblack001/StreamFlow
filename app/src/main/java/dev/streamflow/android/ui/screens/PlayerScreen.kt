package dev.streamflow.android.ui.screens

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Rational
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import coil.compose.AsyncImage
import dev.streamflow.android.R
import dev.streamflow.android.data.model.AudioTrackMode
import dev.streamflow.android.data.model.DubbingStage
import dev.streamflow.android.ui.components.*
import dev.streamflow.android.ui.navigation.Screen
import dev.streamflow.android.ui.theme.IslamicEmeraldAccessible
import dev.streamflow.android.ui.viewmodel.PlayerViewModel
import dev.streamflow.android.utils.DownloadStatus
import dev.streamflow.android.utils.UrlSecurityValidator
import dev.streamflow.android.utils.formatCount

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    navController: NavController,
    videoId: String,
    viewModel: PlayerViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current

    val uiState by viewModel.uiState.collectAsState()
    val downloadStatuses by viewModel.downloadStatus.collectAsState()
    val safeVideoId = UrlSecurityValidator.sanitizeVideoId(videoId) ?: videoId
    val currentDownload = downloadStatuses[safeVideoId]

    var isFullscreen by remember { mutableStateOf(false) }
    var showDescription by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var wasDownloading by remember(safeVideoId) { mutableStateOf(false) }

    LaunchedEffect(videoId) {
        viewModel.loadVideo(videoId)
    }

    // Pause when leaving the app unless background playback or PiP is active.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) viewModel.onAppBackgrounded()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(currentDownload?.status) {
        when (currentDownload?.status) {
            DownloadStatus.DOWNLOADING -> wasDownloading = true
            DownloadStatus.COMPLETED -> if (wasDownloading) {
                wasDownloading = false
                Toast.makeText(context, context.getString(R.string.download_complete_notice), Toast.LENGTH_SHORT).show()
            }
            DownloadStatus.FAILED -> if (wasDownloading) {
                wasDownloading = false
                Toast.makeText(context, context.getString(R.string.download_failed_notice), Toast.LENGTH_SHORT).show()
            }
            else -> Unit
        }
    }

    LaunchedEffect(uiState.statusNotice) {
        uiState.statusNotice?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearStatusNotice()
            if (uiState.channelBlocked) navController.popBackStack()
        }
    }

    LaunchedEffect(isFullscreen) {
        activity?.requestedOrientation = if (isFullscreen)
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        else
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    val immersive = isFullscreen || uiState.isInPipMode

    Scaffold(
        topBar = {
            if (!immersive) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                        }
                    },
                    title = {
                        Text(
                            text = uiState.displayTitle ?: uiState.stream?.title ?: "",
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        IconButton(onClick = { viewModel.shareVideo(context, videoId) }) {
                            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.share))
                        }
                    }
                )
            }
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(if (immersive) PaddingValues(0.dp) else paddingValues)
        ) {
            StreamFlowPlayer(
                player = viewModel.player,
                isFullscreen = immersive,
                gesturesEnabled = uiState.gesturesEnabled,
                dubbingState = uiState.dubbingState,
                hasSubtitles = uiState.subtitles.isNotEmpty(),
                onFullscreenToggle = { isFullscreen = !isFullscreen },
                onPip = { enterPip(context, activity, uiState.pipEnabled) },
                onQualityClick = { viewModel.showQualityDialog(true) },
                onSubtitlesClick = { viewModel.showSubtitleDialog(true) },
                onDubbingClick = { viewModel.showDubbingDialog(true) },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (immersive) Modifier.fillMaxSize()
                        else Modifier.aspectRatio(16f / 9f)
                    )
            )

            if (!immersive) {
                when {
                    uiState.isLoading -> LoadingIndicator()
                    uiState.error != null -> ErrorView(
                        message = uiState.error!!,
                        onRetry = { viewModel.loadVideo(videoId) }
                    )
                    uiState.stream != null -> {
                        val stream = uiState.stream!!
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            item {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    if (uiState.showSponsorSkipBanner) {
                                        SponsorSkipBanner(
                                            category = uiState.currentSponsorCategory,
                                            onSkip = { viewModel.skipCurrentSegment() }
                                        )
                                    }

                                    if (uiState.isLocalPlayback) {
                                        Text(
                                            text = stringResource(R.string.playing_offline),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                        Spacer(Modifier.height(4.dp))
                                    }

                                    Text(
                                        text = uiState.displayTitle ?: stream.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = if (showDescription) Int.MAX_VALUE else 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.clickable { showDescription = !showDescription }
                                    )
                                    Spacer(Modifier.height(4.dp))

                                    Text(
                                        text = "${stream.views.formatCount()} ${stringResource(R.string.views)} • ${stream.uploadDate}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(10.dp))

                                    VideoActionsRow(
                                        likes = stream.likes,
                                        dislikes = uiState.dislikes ?: stream.dislikes,
                                        downloadStatus = currentDownload,
                                        onDubbing = { viewModel.showDubbingDialog(true) },
                                        onDownload = { viewModel.showDownloadDialog(true) },
                                        onShare = { viewModel.shareVideo(context, videoId) },
                                        onSave = { viewModel.showPlaylistDialog(true) },
                                        onBlockChannel = { viewModel.showReportDialog(true) }
                                    )

                                    HorizontalDivider(Modifier.padding(vertical = 10.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable {
                                                    UrlSecurityValidator.sanitizeChannelId(stream.uploaderUrl)?.let { chId ->
                                                        navController.navigate(Screen.Channel.createRoute(chId))
                                                    }
                                                }
                                        ) {
                                            AsyncImage(
                                                model = stream.uploaderAvatar,
                                                contentDescription = null,
                                                modifier = Modifier.size(42.dp).clip(CircleShape)
                                            )
                                            Spacer(Modifier.width(12.dp))
                                            Column {
                                                Text(text = stream.uploader, style = MaterialTheme.typography.titleSmall)
                                            }
                                        }

                                        Button(
                                            onClick = { viewModel.toggleSubscription() },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = if (uiState.isSubscribed)
                                                    MaterialTheme.colorScheme.surfaceVariant
                                                else
                                                    IslamicEmeraldAccessible
                                            )
                                        ) {
                                            Text(
                                                if (uiState.isSubscribed) stringResource(R.string.subscribed)
                                                else stringResource(R.string.subscribe),
                                                color = if (uiState.isSubscribed)
                                                    MaterialTheme.colorScheme.onSurfaceVariant else Color.White
                                            )
                                        }
                                    }

                                    AnimatedVisibility(visible = showDescription) {
                                        Text(
                                            text = stream.description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(top = 10.dp)
                                        )
                                    }

                                    HorizontalDivider(Modifier.padding(vertical = 10.dp))
                                }
                            }

                            item {
                                TabRow(selectedTabIndex = selectedTab) {
                                    Tab(
                                        selected = selectedTab == 0,
                                        onClick = { selectedTab = 0 },
                                        text = { Text(stringResource(R.string.related)) }
                                    )
                                    Tab(
                                        selected = selectedTab == 1,
                                        onClick = {
                                            selectedTab = 1
                                            if (uiState.comments.isEmpty()) viewModel.loadComments(videoId)
                                        },
                                        text = { Text(stringResource(R.string.comments)) }
                                    )
                                    Tab(
                                        selected = selectedTab == 2,
                                        onClick = { selectedTab = 2 },
                                        text = { Text(stringResource(R.string.chapters)) }
                                    )
                                }
                            }

                            when (selectedTab) {
                                0 -> items(stream.relatedStreams, key = { it.videoId + it.url }) { related ->
                                    VideoCardCompact(
                                        item = related,
                                        onClick = {
                                            if (related.videoId.isNotBlank()) {
                                                navController.navigate(Screen.Player.createRoute(related.videoId))
                                            }
                                        }
                                    )
                                }
                                1 -> {
                                    if (uiState.isLoadingComments) {
                                        item { LoadingIndicator() }
                                    } else if (uiState.comments.isEmpty()) {
                                        item {
                                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                                Text(stringResource(R.string.no_comments), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    } else {
                                        items(uiState.comments) { comment -> CommentItem(comment = comment) }
                                        if (uiState.commentsNextPage != null) {
                                            item {
                                                Box(
                                                    Modifier.fillMaxWidth().padding(16.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (uiState.isLoadingMoreComments) {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            CircularProgressIndicator(
                                                                modifier = Modifier.size(20.dp),
                                                                strokeWidth = 2.dp
                                                            )
                                                            Spacer(Modifier.width(8.dp))
                                                            Text(
                                                                stringResource(R.string.comments_loading_more),
                                                                style = MaterialTheme.typography.bodySmall
                                                            )
                                                        }
                                                    } else {
                                                        OutlinedButton(onClick = { viewModel.loadMoreComments() }) {
                                                            Text(stringResource(R.string.comments_load_more))
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                2 -> {
                                    if (stream.chapters.isEmpty()) {
                                        item {
                                            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                                Text(stringResource(R.string.no_chapters), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    } else {
                                        items(stream.chapters) { chapter ->
                                            ChapterItem(chapter = chapter, onClick = { viewModel.seekToChapter(chapter.start) })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Quality Selection Dialog
    if (uiState.showQualityDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.showQualityDialog(false) },
            title = { Text(stringResource(R.string.choose_quality)) },
            text = {
                LazyColumn {
                    items(uiState.availableQualities) { quality ->
                        ListItem(
                            headlineContent = { Text(quality) },
                            leadingContent = {
                                RadioButton(
                                    selected = uiState.currentQuality == quality,
                                    onClick = { viewModel.selectQuality(quality) }
                                )
                            },
                            modifier = Modifier.clickable { viewModel.selectQuality(quality) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.showQualityDialog(false) }) { Text(stringResource(R.string.close)) }
            }
        )
    }

    // Subtitles Selection Dialog
    if (uiState.showSubtitleDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.showSubtitleDialog(false) },
            title = { Text(stringResource(R.string.subtitles)) },
            text = {
                LazyColumn {
                    item {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.subtitles_off)) },
                            leadingContent = {
                                RadioButton(
                                    selected = uiState.selectedSubtitleIndex == -1,
                                    onClick = { viewModel.selectSubtitleTrack(-1) }
                                )
                            },
                            modifier = Modifier.clickable { viewModel.selectSubtitleTrack(-1) }
                        )
                    }
                    itemsIndexed(uiState.subtitles) { idx, sub ->
                        ListItem(
                            headlineContent = { Text(sub.name.ifBlank { sub.code }) },
                            leadingContent = {
                                RadioButton(
                                    selected = uiState.selectedSubtitleIndex == idx,
                                    onClick = { viewModel.selectSubtitleTrack(idx) }
                                )
                            },
                            modifier = Modifier.clickable { viewModel.selectSubtitleTrack(idx) }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.showSubtitleDialog(false) }) { Text(stringResource(R.string.close)) }
            }
        )
    }

    // Download Dialog
    if (uiState.showDownloadDialog) {
        val stream = uiState.stream
        val muxedQualities = stream?.videoStreams
            .orEmpty()
            .filter { !it.videoOnly && UrlSecurityValidator.isSafeHttpsSyntax(it.url) }
            .map { it.quality }
            .filter { it.isNotBlank() }
            .distinct()
        val hasAudio = stream?.audioStreams
            .orEmpty()
            .any { UrlSecurityValidator.isSafeHttpsSyntax(it.url) }

        AlertDialog(
            onDismissRequest = { viewModel.showDownloadDialog(false) },
            title = { Text(stringResource(R.string.download_dialog_title)) },
            text = {
                Column {
                    if (stream == null) {
                        Text(stringResource(R.string.error_load_content_generic))
                    } else {
                        Text(
                            stringResource(R.string.download_dialog_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyColumn {
                            items(muxedQualities) { quality ->
                                ListItem(
                                    headlineContent = { Text(quality) },
                                    leadingContent = { Icon(Icons.Default.VideoFile, contentDescription = null) },
                                    modifier = Modifier.clickable { viewModel.startDownload(quality) }
                                )
                            }
                            if (hasAudio) {
                                item {
                                    ListItem(
                                        headlineContent = { Text(stringResource(R.string.audio_only)) },
                                        leadingContent = { Icon(Icons.Default.AudioFile, contentDescription = null) },
                                        modifier = Modifier.clickable {
                                            viewModel.startDownload(PlayerViewModel.DOWNLOAD_AUDIO)
                                        }
                                    )
                                }
                            }
                        }
                        if (muxedQualities.isEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(
                                    if (hasAudio) R.string.download_no_muxed_stream else R.string.download_no_stream
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (currentDownload?.status == DownloadStatus.FAILED) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                currentDownload.error ?: stringResource(R.string.download_failed_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.showDownloadDialog(false) }) { Text(stringResource(R.string.close)) }
            }
        )
    }

    // Dubbing & Audio Mixing Dialog
    if (uiState.showDubbingDialog) {
        val dub = uiState.dubbingState
        AlertDialog(
            onDismissRequest = { viewModel.showDubbingDialog(false) },
            title = { Text(stringResource(R.string.dubbing_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val stageLabel = when (dub.stage) {
                        DubbingStage.IDLE           -> stringResource(R.string.dubbing_stage_idle)
                        DubbingStage.NOT_CONFIGURED -> stringResource(R.string.dubbing_server_required)
                        DubbingStage.QUEUED         -> stringResource(R.string.dubbing_stage_queued)
                        DubbingStage.TRANSCRIBING   -> stringResource(R.string.dubbing_stage_transcribing)
                        DubbingStage.TRANSLATING    -> stringResource(R.string.dubbing_stage_translating)
                        DubbingStage.SYNTHESIZING   -> stringResource(R.string.dubbing_stage_synthesizing)
                        DubbingStage.MIXING         -> stringResource(R.string.dubbing_stage_mixing)
                        DubbingStage.READY          -> stringResource(R.string.dubbing_stage_ready)
                        DubbingStage.FAILED         -> dub.error ?: stringResource(R.string.dubbing_failed_generic)
                    }
                    Text(stageLabel, style = MaterialTheme.typography.bodyMedium)

                    if (dub.stage in setOf(
                            DubbingStage.QUEUED,
                            DubbingStage.TRANSCRIBING,
                            DubbingStage.TRANSLATING,
                            DubbingStage.SYNTHESIZING,
                            DubbingStage.MIXING
                        )
                    ) {
                        LinearProgressIndicator(
                            progress = { (dub.progress / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedButton(onClick = { viewModel.cancelDubbing() }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.cancel))
                        }
                    } else if (dub.stage != DubbingStage.READY) {
                        Button(onClick = { viewModel.startDubbing() }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.dubbing_start))
                        }
                    }

                    if (dub.stage == DubbingStage.NOT_CONFIGURED) {
                        OutlinedButton(
                            onClick = {
                                viewModel.showDubbingDialog(false)
                                navController.navigate(Screen.Settings.route)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.settings))
                        }
                    }

                    if (dub.stage == DubbingStage.READY) {
                        HorizontalDivider()
                        Text(stringResource(R.string.dubbing_audio_mode), style = MaterialTheme.typography.titleSmall)
                        listOf(
                            AudioTrackMode.ORIGINAL to R.string.audio_mode_original,
                            AudioTrackMode.DUBBED_MIXED to R.string.audio_mode_dubbed_mixed,
                            AudioTrackMode.DUBBED_ONLY to R.string.audio_mode_dubbed_only
                        ).forEach { (mode, labelRes) ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { viewModel.setAudioTrackMode(mode) }
                            ) {
                                RadioButton(
                                    selected = dub.activeAudioMode == mode,
                                    onClick = { viewModel.setAudioTrackMode(mode) }
                                )
                                Text(stringResource(labelRes))
                            }
                        }

                        Text("${stringResource(R.string.dubbing_voice_level)}: ${(uiState.dubbingVolume * 100).toInt()}%")
                        Slider(value = uiState.dubbingVolume, onValueChange = { viewModel.setDubbingVolume(it) })

                        Text("${stringResource(R.string.original_bg_level)}: ${(uiState.originalDuckVolume * 100).toInt()}%")
                        Slider(value = uiState.originalDuckVolume, onValueChange = { viewModel.setOriginalDuckVolume(it) })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.showDubbingDialog(false) }) { Text(stringResource(R.string.close)) }
            }
        )
    }

    // Block Channel / Moderation Dialog
    if (uiState.showReportDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.showReportDialog(false) },
            title = { Text(stringResource(R.string.moderation_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.moderation_dialog_desc), style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(
                        onClick = { viewModel.blockCurrentChannel() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Block, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.hide_channel))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.showReportDialog(false) }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    // Playlist Selection Dialog
    if (uiState.showPlaylistDialog) {
        var newPlaylistName by remember { mutableStateOf("") }
        var isCreatingNew by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { viewModel.showPlaylistDialog(false) },
            title = { Text(stringResource(R.string.add_to_playlist)) },
            text = {
                Column {
                    if (isCreatingNew) {
                        OutlinedTextField(
                            value = newPlaylistName,
                            onValueChange = { newPlaylistName = it },
                            label = { Text(stringResource(R.string.playlist_name)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                if (newPlaylistName.isNotBlank()) viewModel.createPlaylistAndAdd(newPlaylistName)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(stringResource(R.string.create)) }
                    } else {
                        LazyColumn {
                            items(uiState.playlists) { pl ->
                                ListItem(
                                    headlineContent = { Text(pl.name) },
                                    leadingContent = {
                                        Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null)
                                    },
                                    modifier = Modifier.clickable { viewModel.addVideoToExistingPlaylist(pl.id) }
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { isCreatingNew = true }, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.new_playlist))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.showPlaylistDialog(false) }) { Text(stringResource(R.string.close)) }
            }
        )
    }
}

private fun enterPip(context: Context, activity: Activity?, pipEnabled: Boolean) {
    if (!pipEnabled) {
        Toast.makeText(context, context.getString(R.string.pip_disabled), Toast.LENGTH_SHORT).show()
        return
    }
    val canPip = activity != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    if (!canPip) {
        Toast.makeText(context, context.getString(R.string.pip_unavailable), Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        activity!!.enterPictureInPictureMode(
            PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
        )
    }.onFailure {
        Toast.makeText(context, context.getString(R.string.pip_unavailable), Toast.LENGTH_SHORT).show()
    }
}
