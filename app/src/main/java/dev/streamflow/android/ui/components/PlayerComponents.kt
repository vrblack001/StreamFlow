package dev.streamflow.android.ui.components

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import dev.streamflow.android.ui.theme.IslamicEmeraldLight
import dev.streamflow.android.ui.theme.IslamicGold
import dev.streamflow.android.utils.formatDuration
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * Modern StreamFlow / MuslimTube Player with complete gesture controls:
 * - Left vertical drag: Screen brightness adjustment
 * - Right vertical drag: System volume adjustment
 * - Horizontal drag: Video scrubbing / seek
 * - Double tap left: Rewind 10 seconds
 * - Double tap right: Forward 10 seconds
 * - Single tap: Toggle playback controls
 */
@OptIn(UnstableApi::class)
@Composable
fun StreamFlowPlayer(
    player: Player,
    isFullscreen: Boolean,
    onFullscreenToggle: () -> Unit,
    onPip: () -> Unit,
    onQualityClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    var showControls by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(player.isPlaying) }
    var currentPositionMs by remember { mutableLongStateOf(player.currentPosition) }
    var durationMs by remember { mutableLongStateOf(player.duration.coerceAtLeast(1L)) }

    // Gesture indicator states
    var gestureOverlayText by remember { mutableStateOf<String?>(null) }
    var gestureIcon by remember { mutableStateOf(Icons.Default.VolumeUp) }
    var gestureProgress by remember { mutableFloatStateOf(0f) }
    var showGestureOverlay by remember { mutableStateOf(false) }

    // Double tap feedback
    var showDoubleTapFeedback by remember { mutableStateOf<String?>(null) }

    // Auto-hide controls
    LaunchedEffect(showControls) {
        if (showControls) {
            delay(4000)
            showControls = false
        }
    }

    // Dismiss gesture overlay after user stops dragging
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

    // Periodic time tracker for progress bar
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
        // Native ExoPlayer Surface
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                }
            },
            update = { view ->
                view.player = player
            },
            modifier = Modifier.fillMaxSize()
        )

        // ── Gesture Detection Surface ─────────────────────────────────────
        var totalDragX by remember { mutableFloatStateOf(0f) }
        var totalDragY by remember { mutableFloatStateOf(0f) }
        var isHorizontalDrag by remember { mutableStateOf(false) }
        var seekTargetMs by remember { mutableLongStateOf(0L) }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            showControls = !showControls
                        },
                        onDoubleTap = { offset ->
                            val isLeft = offset.x < size.width / 2f
                            if (isLeft) {
                                val target = (player.currentPosition - 10_000L).coerceAtLeast(0L)
                                player.seekTo(target)
                                showDoubleTapFeedback = "-10s ⏪"
                            } else {
                                val target = (player.currentPosition + 10_000L).coerceAtMost(player.duration.coerceAtLeast(0L))
                                player.seekTo(target)
                                showDoubleTapFeedback = "⏩ +10s"
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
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
                                // Horizontal seek scrubbing
                                val seekDeltaMs = (dragAmount.x * 150).toLong()
                                seekTargetMs = (seekTargetMs + seekDeltaMs).coerceIn(0L, player.duration.coerceAtLeast(0L))
                                gestureOverlayText = "${seekTargetMs.formatDuration()} / ${player.duration.formatDuration()}"
                                gestureIcon = if (dragAmount.x >= 0) Icons.Default.FastForward else Icons.Default.FastRewind
                                gestureProgress = (seekTargetMs.toFloat() / player.duration.coerceAtLeast(1L)).coerceIn(0f, 1f)
                                showGestureOverlay = true
                            } else if (absY > 15f) {
                                val startX = change.position.x
                                val isLeftSide = startX < size.width / 2f

                                if (isLeftSide) {
                                    // Left side: Brightness
                                    activity?.let { act ->
                                        val lp = act.window.attributes
                                        val currentBrightness = if (lp.screenBrightness < 0) 0.5f else lp.screenBrightness
                                        val newBrightness = (currentBrightness - (dragAmount.y / size.height)).coerceIn(0.01f, 1.0f)
                                        lp.screenBrightness = newBrightness
                                        act.window.attributes = lp

                                        gestureIcon = Icons.Default.BrightnessMedium
                                        gestureProgress = newBrightness
                                        gestureOverlayText = "${(newBrightness * 100).toInt()}%"
                                        showGestureOverlay = true
                                    }
                                } else {
                                    // Right side: Volume
                                    audioManager?.let { am ->
                                        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                        val currentVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                                        val delta = -(dragAmount.y / (size.height / maxVol)).toInt()
                                        if (delta != 0) {
                                            val newVol = (currentVol + delta).coerceIn(0, maxVol)
                                            am.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                                            gestureIcon = if (newVol == 0) Icons.Default.VolumeMute else Icons.Default.VolumeUp
                                            gestureProgress = newVol.toFloat() / maxVol
                                            gestureOverlayText = "${(gestureProgress * 100).toInt()}%"
                                            showGestureOverlay = true
                                        }
                                    }
                                }
                            }
                        },
                        onDragEnd = {
                            if (isHorizontalDrag) {
                                player.seekTo(seekTargetMs)
                            }
                            isHorizontalDrag = false
                        }
                    )
                }
        )

        // ── Gesture Feedback Overlay ──────────────────────────────────────
        AnimatedVisibility(
            visible = showGestureOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.75f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        gestureIcon,
                        contentDescription = null,
                        tint = IslamicGold,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = gestureOverlayText ?: "",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White
                    )
                    LinearProgressIndicator(
                        progress = { gestureProgress },
                        modifier = Modifier
                            .width(100.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = IslamicGold,
                        trackColor = Color.White.copy(alpha = 0.3f)
                    )
                }
            }
        }

        // Double tap feedback animation
        showDoubleTapFeedback?.let { feedback ->
            Surface(
                color = Color.Black.copy(alpha = 0.7f),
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

        // ── Complete Player Controls Overlay ──────────────────────────────
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
            ) {
                // Top controls: Quality, PiP, Fullscreen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onQualityClick) {
                        Icon(
                            Icons.Default.HighQuality,
                            contentDescription = "Quality",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onPip) {
                        Icon(
                            Icons.Default.PictureInPicture,
                            contentDescription = "PiP",
                            tint = Color.White
                        )
                    }
                    IconButton(onClick = onFullscreenToggle) {
                        Icon(
                            if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                            contentDescription = "Fullscreen",
                            tint = Color.White
                        )
                    }
                }

                // Center playback controls: -10s • Play/Pause • +10s
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L))
                        }
                    ) {
                        Icon(
                            Icons.Default.Replay10,
                            contentDescription = "Rewind 10s",
                            tint = Color.White,
                            modifier = Modifier.size(40.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            if (isPlaying) player.pause() else player.play()
                        },
                        modifier = Modifier
                            .size(68.dp)
                            .background(IslamicEmeraldLight.copy(alpha = 0.85f), CircleShape)
                    ) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Play/Pause",
                            tint = Color.White,
                            modifier = Modifier.size(44.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            player.seekTo((player.currentPosition + 10_000L).coerceAtMost(player.duration.coerceAtLeast(0L)))
                        }
                    ) {
                        Icon(
                            Icons.Default.Forward10,
                            contentDescription = "Forward 10s",
                            tint = Color.White,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }

                // Bottom bar: current time • progress bar • duration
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
                        Text(
                            text = currentPositionMs.formatDuration(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                        Text(
                            text = durationMs.formatDuration(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }

                    val progressFraction = (currentPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    Slider(
                        value = progressFraction,
                        onValueChange = { frac ->
                            player.seekTo((frac * durationMs).toLong())
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = IslamicGold,
                            activeTrackColor = IslamicEmeraldLight,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** SponsorBlock skip banner */
@Composable
fun SponsorSkipBanner(category: String, onSkip: () -> Unit) {
    Surface(
        color = IslamicEmeraldLight.copy(alpha = 0.95f),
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
                text = "⏭ ${category.replaceFirstChar { it.uppercase() }}",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium
            )
            TextButton(
                onClick = onSkip,
                colors = ButtonDefaults.textButtonColors(contentColor = IslamicGold)
            ) {
                Text("تخطي / Skip")
            }
        }
    }
}

/** Video action buttons row: Like, Dislike, Share, Download, Save */
@Composable
fun VideoActionsRow(
    likes: Long,
    dislikes: Long,
    isSubscribed: Boolean,
    onLike: () -> Unit,
    onDislike: () -> Unit,
    onShare: () -> Unit,
    onDownload: () -> Unit,
    onSave: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        VideoActionButton(
            icon = Icons.Default.ThumbUp,
            label = likes.formatCompact(),
            onClick = onLike
        )
        VideoActionButton(
            icon = Icons.Default.ThumbDown,
            label = dislikes.formatCompact(),
            onClick = onDislike
        )
        VideoActionButton(
            icon = Icons.Default.Share,
            label = "مشاركة",
            onClick = onShare
        )
        VideoActionButton(
            icon = Icons.Default.Download,
            label = "تحميل",
            onClick = onDownload
        )
        VideoActionButton(
            icon = Icons.Default.PlaylistAdd,
            label = "حفظ",
            onClick = onSave
        )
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
    else              -> this.toString()
}
