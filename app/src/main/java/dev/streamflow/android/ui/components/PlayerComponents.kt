package dev.streamflow.android.ui.components

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import dev.streamflow.android.R
import dev.streamflow.android.data.model.AudioTrackMode
import dev.streamflow.android.data.model.DubbingStage
import dev.streamflow.android.data.model.DubbingState
import dev.streamflow.android.ui.theme.IslamicEmerald
import dev.streamflow.android.ui.theme.IslamicEmeraldAccessible
import dev.streamflow.android.ui.theme.IslamicGold
import dev.streamflow.android.utils.DownloadProgress
import dev.streamflow.android.utils.DownloadStatus
import dev.streamflow.android.utils.formatDuration
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * MuslimTube / StreamFlow Video Player with configurable gestures,
 * subtitle rendering, and instant Original/Dubbed track indicator.
 */
@OptIn(UnstableApi::class)
@Composable
fun StreamFlowPlayer(
    player: Player,
    isFullscreen: Boolean,
    gesturesEnabled: Boolean,
    dubbingState: DubbingState,
    hasSubtitles: Boolean,
    onFullscreenToggle: () -> Unit,
    onPip: () -> Unit,
    onQualityClick: () -> Unit = {},
    onSubtitlesClick: () -> Unit = {},
    onDubbingClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    var showControls by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var currentPositionMs by remember { mutableLongStateOf(player.currentPosition) }
    var durationMs by remember { mutableLongStateOf(player.duration.coerceAtLeast(1L)) }

    var gestureOverlayText by remember { mutableStateOf<String?>(null) }
    var gestureIcon by remember { mutableStateOf(Icons.AutoMirrored.Filled.VolumeUp) }
    var gestureProgress by remember { mutableFloatStateOf(0f) }
    var showGestureOverlay by remember { mutableStateOf(false) }
    var showDoubleTapFeedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(showControls) {
        if (showControls) {
            delay(4000)
            showControls = false
        }
    }

    LaunchedEffect(showGestureOverlay) {
        if (showGestureOverlay) {
            delay(1500)
            showGestureOverlay = false
        }
    }

    LaunchedEffect(showDoubleTapFeedback) {
        if (showDoubleTapFeedback != null) {
            delay(800)
            showDoubleTapFeedback = null
        }
    }

    LaunchedEffect(player) {
        while (true) {
            currentPositionMs = player.currentPosition
            durationMs = player.duration.coerceAtLeast(1L)
            delay(500)
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
            override fun onPlaybackStateChanged(state: Int) {
                durationMs = player.duration.coerceAtLeast(1L)
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    Box(modifier = modifier.background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                }
            },
            update = { view -> view.player = player },
            modifier = Modifier.fillMaxSize()
        )

        // Gesture Detection Surface
        var totalDragX by remember { mutableFloatStateOf(0f) }
        var totalDragY by remember { mutableFloatStateOf(0f) }
        var isHorizontalDrag by remember { mutableStateOf(false) }
        var seekTargetMs by remember { mutableLongStateOf(0L) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(gesturesEnabled) {
                    detectTapGestures(
                        onTap = { showControls = !showControls },
                        onDoubleTap = { offset ->
                            if (!gesturesEnabled) return@detectTapGestures
                            val isLeft = offset.x < size.width / 2f
                            if (isLeft) {
                                val target = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                                player.seekTo(target)
                                showDoubleTapFeedback = "-10s"
                            } else {
                                val target = (player.currentPosition + 10_000L)
                                    .coerceAtMost(player.duration.coerceAtLeast(0L))
                                player.seekTo(target)
                                showDoubleTapFeedback = "+10s"
                            }
                        }
                    )
                }
                .pointerInput(gesturesEnabled) {
                    if (!gesturesEnabled) return@pointerInput
                    detectDragGestures(
                        onDragStart = {
                            totalDragX = 0f
                            totalDragY = 0f
                            isHorizontalDrag = false
                            seekTargetMs = player.currentPosition
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            totalDragX += dragAmount.x
                            totalDragY += dragAmount.y

                            val absX = abs(totalDragX)
                            val absY = abs(totalDragY)

                            if (!isHorizontalDrag && absX > 30f && absX > absY) {
                                isHorizontalDrag = true
                            }

                            if (isHorizontalDrag) {
                                val seekDeltaMs = (dragAmount.x * 150).toLong()
                                seekTargetMs = (seekTargetMs + seekDeltaMs)
                                    .coerceIn(0L, player.duration.coerceAtLeast(0L))
                                gestureOverlayText =
                                    "${seekTargetMs.formatDuration()} / ${player.duration.formatDuration()}"
                                gestureIcon = if (dragAmount.x >= 0) Icons.Default.FastForward else Icons.Default.FastRewind
                                gestureProgress = (seekTargetMs.toFloat() / player.duration.coerceAtLeast(1L))
                                    .coerceIn(0f, 1f)
                                showGestureOverlay = true
                            } else if (absY > 15f) {
                                val isLeftSide = change.position.x < size.width / 2f
                                if (isLeftSide) {
                                    activity?.let { act ->
                                        val lp = act.window.attributes
                                        val currentBrightness = if (lp.screenBrightness < 0) 0.5f else lp.screenBrightness
                                        val newBrightness = (currentBrightness - (dragAmount.y / size.height))
                                            .coerceIn(0.01f, 1.0f)
                                        lp.screenBrightness = newBrightness
                                        act.window.attributes = lp

                                        gestureIcon = Icons.Default.BrightnessMedium
                                        gestureProgress = newBrightness
                                        gestureOverlayText = "${(newBrightness * 100).toInt()}%"
                                        showGestureOverlay = true
                                    }
                                } else {
                                    audioManager?.let { am ->
                                        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                        val currentVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                                        val delta = -(dragAmount.y / (size.height / maxVol)).toInt()
                                        if (delta != 0) {
                                            val newVol = (currentVol + delta).coerceIn(0, maxVol)
                                            am.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                                            gestureIcon = if (newVol == 0)
                                                Icons.AutoMirrored.Filled.VolumeMute
                                            else Icons.AutoMirrored.Filled.VolumeUp
                                            gestureProgress = newVol.toFloat() / maxVol
                                            gestureOverlayText = "${(gestureProgress * 100).toInt()}%"
                                            showGestureOverlay = true
                                        }
                                    }
                                }
                            }
                        },
                        onDragEnd = {
                            if (isHorizontalDrag) player.seekTo(seekTargetMs)
                            isHorizontalDrag = false
                        }
                    )
                }
        )

        // Gesture Feedback Overlay
        AnimatedVisibility(
            visible = showGestureOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(gestureIcon, contentDescription = null, tint = IslamicGold, modifier = Modifier.size(36.dp))
                    Text(text = gestureOverlayText ?: "", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    LinearProgressIndicator(
                        progress = { gestureProgress },
                        modifier = Modifier.width(100.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = IslamicGold,
                        trackColor = Color.White.copy(alpha = 0.3f)
                    )
                }
            }
        }

        // Double tap feedback
        showDoubleTapFeedback?.let { feedback ->
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = CircleShape,
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = feedback,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                )
            }
        }

        // Player Controls Overlay
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.48f))
            ) {
                // Top controls: Dubbing, Subtitles, Quality, PiP, Fullscreen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Dubbing status chip
                    AssistChip(
                        onClick = onDubbingClick,
                        leadingIcon = {
                            Icon(
                                Icons.Default.RecordVoiceOver,
                                contentDescription = null,
                                tint = IslamicGold,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            val badge = when {
                                dubbingState.stage == DubbingStage.READY &&
                                    dubbingState.activeAudioMode != AudioTrackMode.ORIGINAL ->
                                    stringResource(R.string.dubbing_active_badge)
                                dubbingState.stage in setOf(
                                    DubbingStage.QUEUED,
                                    DubbingStage.TRANSCRIBING,
                                    DubbingStage.TRANSLATING,
                                    DubbingStage.SYNTHESIZING,
                                    DubbingStage.MIXING
                                ) -> "${dubbingState.progress}%"
                                else -> stringResource(R.string.dubbing_button)
                            }
                            Text(badge, color = Color.White, style = MaterialTheme.typography.labelSmall)
                        },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = Color.Black.copy(alpha = 0.55f)
                        )
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (hasSubtitles) {
                            IconButton(onClick = onSubtitlesClick) {
                                Icon(
                                    Icons.Default.Subtitles,
                                    contentDescription = stringResource(R.string.subtitles),
                                    tint = Color.White
                                )
                            }
                        }
                        IconButton(onClick = onQualityClick) {
                            Icon(
                                Icons.Default.HighQuality,
                                contentDescription = stringResource(R.string.quality),
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = onPip) {
                            Icon(
                                Icons.Default.PictureInPicture,
                                contentDescription = stringResource(R.string.settings_pip),
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = onFullscreenToggle) {
                            Icon(
                                if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                                contentDescription = null,
                                tint = Color.White
                            )
                        }
                    }
                }

                // Center playback controls
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) }
                    ) {
                        Icon(Icons.Default.Replay10, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                    }

                    IconButton(
                        onClick = { if (isPlaying) player.pause() else player.play() },
                        modifier = Modifier
                            .size(64.dp)
                            .background(IslamicEmeraldAccessible.copy(alpha = 0.92f), CircleShape)
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(42.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            player.seekTo(
                                (player.currentPosition + 10_000L).coerceAtMost(player.duration.coerceAtLeast(0L))
                            )
                        }
                    ) {
                        Icon(Icons.Default.Forward10, contentDescription = null, tint = Color.White, modifier = Modifier.size(40.dp))
                    }
                }

                // Bottom progress bar
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(currentPositionMs.formatDuration(), style = MaterialTheme.typography.labelSmall, color = Color.White)
                        Text(durationMs.formatDuration(), style = MaterialTheme.typography.labelSmall, color = Color.White)
                    }

                    val progressFraction = (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    Slider(
                        value = progressFraction,
                        onValueChange = { frac -> player.seekTo((frac * durationMs).toLong()) },
                        colors = SliderDefaults.colors(
                            thumbColor = IslamicGold,
                            activeTrackColor = IslamicEmerald,
                            inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** High-contrast SponsorBlock skip banner (WCAG AA+) */
@Composable
fun SponsorSkipBanner(category: String, onSkip: () -> Unit) {
    Surface(
        color = IslamicEmeraldAccessible,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = category.replaceFirstChar { it.uppercase() },
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium
            )
            TextButton(
                onClick = onSkip,
                colors = ButtonDefaults.textButtonColors(contentColor = IslamicGold)
            ) {
                Text(stringResource(R.string.skip))
            }
        }
    }
}

/**
 * Video stats (read-only likes / dislikes from Return YouTube Dislike) plus
 * working action buttons: Dubbing, Download, Share, Save, Block channel.
 */
@Composable
fun VideoActionsRow(
    likes: Long,
    dislikes: Long,
    downloadStatus: DownloadProgress? = null,
    onDubbing: () -> Unit,
    onDownload: () -> Unit,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onBlockChannel: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Top
    ) {
        VideoStats(
            likes = likes,
            dislikes = dislikes
        )
        VideoActionButton(
            icon = Icons.Default.RecordVoiceOver,
            label = stringResource(R.string.dubbing_button),
            onClick = onDubbing
        )
        VideoActionButton(
            icon = if (downloadStatus?.status == DownloadStatus.DOWNLOADING)
                Icons.Default.Downloading else Icons.Default.Download,
            label = when (downloadStatus?.status) {
                DownloadStatus.DOWNLOADING -> "${downloadStatus.percent}%"
                DownloadStatus.COMPLETED -> stringResource(R.string.downloaded)
                else -> stringResource(R.string.download)
            },
            onClick = onDownload
        )
        VideoActionButton(
            icon = Icons.Default.Share,
            label = stringResource(R.string.share),
            onClick = onShare
        )
        VideoActionButton(
            icon = Icons.AutoMirrored.Filled.PlaylistAdd,
            label = stringResource(R.string.save_to_playlist),
            onClick = onSave
        )
        VideoActionButton(
            icon = Icons.Default.Block,
            label = stringResource(R.string.block_channel),
            onClick = onBlockChannel
        )
    }
}

@Composable
private fun VideoStats(likes: Long, dislikes: Long) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 2.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(
                Icons.Default.ThumbUp,
                contentDescription = stringResource(R.string.like),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(likes.formatCompact(), style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Icon(
                Icons.Default.ThumbDown,
                contentDescription = stringResource(R.string.dislike),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(dislikes.formatCompact(), style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun VideoActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(horizontal = 4.dp)
    ) {
        IconButton(onClick = onClick) {
            Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary)
        }
        Text(text = label, style = MaterialTheme.typography.labelSmall)
    }
}

private fun Long.formatCompact(): String = when {
    this >= 1_000_000 -> "${"%.1f".format(this / 1_000_000.0)}M"
    this >= 1_000     -> "${"%.1f".format(this / 1_000.0)}K"
    else              -> this.coerceAtLeast(0L).toString()
}
