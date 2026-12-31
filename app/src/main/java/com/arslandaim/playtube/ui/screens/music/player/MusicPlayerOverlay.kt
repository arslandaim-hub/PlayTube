/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.ui.screens.music.player

import android.content.Intent
import android.graphics.Bitmap
import android.media.audiofx.AudioEffect
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.arslandaim.playtube.R
import com.arslandaim.playtube.data.local.music.MusicDownloadEntity
import com.arslandaim.playtube.data.local.music.MusicDownloadStatus
import com.arslandaim.playtube.data.repository.MusicDownloadManager
import com.arslandaim.playtube.domain.model.music.MusicAudioQuality
import com.arslandaim.playtube.domain.model.music.MusicLikeStatus
import com.arslandaim.playtube.domain.model.music.MusicRepeatMode
import com.arslandaim.playtube.domain.model.music.MusicTrack
import com.arslandaim.playtube.domain.repository.MusicRepository
import com.arslandaim.playtube.ui.screens.music.MusicAccentRed
import com.arslandaim.playtube.ui.screens.music.MusicArtwork
import com.arslandaim.playtube.ui.screens.music.MusicCollectionCard
import com.arslandaim.playtube.ui.screens.music.MusicCreatePlaylistDialog
import com.arslandaim.playtube.ui.screens.music.MusicSaveToPlaylistSheet
import com.arslandaim.playtube.ui.screens.music.SheetActionItem
import com.arslandaim.playtube.ui.screens.music.formatMusicDuration
import com.arslandaim.playtube.ui.screens.music.shareMusicUrl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class NowPlayingPanelTab {
    UP_NEXT,
    LYRICS,
    RELATED
}

private enum class MusicSettingsSheetMode {
    MAIN,
    SLEEP_TIMER,
    QUALITY,
    SPEED
}

/**
 * Persistent YouTube Music-style MiniPlayer + Full-Screen Artwork-Tinted Now Playing Overlay.
 * Completely independent from PlayTube's video PlayerOverlay.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPlayerOverlay(
    playbackManager: MusicPlaybackManager,
    downloadManager: MusicDownloadManager,
    musicRepository: MusicRepository,
    bottomBarHeight: Dp,
    isVideoPlayerExpanded: Boolean,
    isVideoMiniPlayerActive: Boolean,
    onWatchVideo: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val isVisible by playbackManager.isMiniPlayerVisible.collectAsState()
    val isExpanded by playbackManager.isPlayerExpanded.collectAsState()
    val currentTrack by playbackManager.queueManager.currentTrack.collectAsState()
    val queue by playbackManager.queueManager.queue.collectAsState()
    val currentIndex by playbackManager.queueManager.currentIndex.collectAsState()
    val isShuffled by playbackManager.queueManager.isShuffled.collectAsState()
    val repeatMode by playbackManager.queueManager.repeatMode.collectAsState()
    val isAutoplayEnabled by playbackManager.queueManager.isAutoplayEnabled.collectAsState()

    val isPlaying by playbackManager.isPlaying.collectAsState()
    val isBuffering by playbackManager.isBuffering.collectAsState()
    val positionMs by playbackManager.positionMs.collectAsState()
    val durationMs by playbackManager.durationMs.collectAsState()
    val likeStatus by playbackManager.currentLikeStatus.collectAsState()
    val playbackSpeed by playbackManager.playbackSpeed.collectAsState()
    val audioQuality by playbackManager.audioQuality.collectAsState()
    val lyrics by playbackManager.lyrics.collectAsState()
    val isLyricsLoading by playbackManager.isLyricsLoading.collectAsState()
    val relatedShelves by playbackManager.relatedShelves.collectAsState()
    val isRelatedLoading by playbackManager.isRelatedLoading.collectAsState()
    val errorMessage by playbackManager.errorMessage.collectAsState()
    val sleepTimerRemainingMs by playbackManager.sleepTimerRemainingMs.collectAsState()
    val sleepAtEndOfTrack by playbackManager.sleepAtEndOfTrack.collectAsState()
    val isAutoplayLoading by playbackManager.isAutoplayLoading.collectAsState()

    val downloads by downloadManager.observeDownloads().collectAsState(initial = emptyList())
    val playlists by musicRepository.observePlaylists().collectAsState(initial = emptyList())

    val track = currentTrack ?: return
    if (!isVisible) return

    val currentDownload: MusicDownloadEntity? = remember(downloads, track.videoId) {
        downloads.firstOrNull { it.videoId == track.videoId }
    }

    // Dynamic ambient color extracted from current artwork
    var extractedColor by remember { mutableStateOf(Color(0xFF3A1C28)) }
    LaunchedEffect(track.thumbnailUrl) {
        if (track.thumbnailUrl.isNotBlank()) {
            val sampled = extractDominantArtworkColor(context, track.thumbnailUrl)
            if (sampled != null) {
                extractedColor = sampled
            }
        } else {
            extractedColor = Color(0xFF3A1C28)
        }
    }
    val ambientColor by animateColorAsState(
        targetValue = extractedColor,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "music_ambient_color"
    )

    var activePanel by remember { mutableStateOf<NowPlayingPanelTab?>(null) }
    var settingsSheetMode by remember { mutableStateOf<MusicSettingsSheetMode?>(null) }
    var showSaveToPlaylistSheet by remember { mutableStateOf(false) }
    var showCreatePlaylistDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = isExpanded) {
        if (activePanel != null) {
            activePanel = null
        } else {
            playbackManager.minimizePlayer()
        }
    }

    // --- Minimized MiniPlayer ---
    val showMiniPlayer = !isExpanded && !isVideoPlayerExpanded
    Box(
        modifier = modifier
            .fillMaxSize()
            .zIndex(if (isExpanded) 180f else 120f)
    ) {
        AnimatedVisibility(
            visible = showMiniPlayer,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(
                    bottom = bottomBarHeight + if (isVideoMiniPlayerActive) 74.dp else 6.dp,
                    start = 8.dp,
                    end = 8.dp
                )
        ) {
            MusicMiniPlayerBar(
                track = track,
                ambientColor = ambientColor,
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f,
                onExpand = { playbackManager.expandPlayer() },
                onTogglePlayPause = { playbackManager.togglePlayPause() },
                onNext = { playbackManager.skipToNext() },
                onPrevious = { playbackManager.skipToPrevious() },
                onDismiss = { playbackManager.stopAndDismiss() }
            )
        }

        // --- Full-Screen YouTube Music Now Playing ---
        AnimatedVisibility(
            visible = isExpanded,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = tween(300, easing = FastOutSlowInEasing)
            ) + fadeIn(tween(220)),
            exit = slideOutVertically(
                targetOffsetY = { it },
                animationSpec = tween(260, easing = FastOutSlowInEasing)
            ) + fadeOut(tween(180))
        ) {
            val topBg = blendColor(ambientColor, Color(0xFF0A0A0D), 0.28f)
            val midBg = blendColor(ambientColor, Color(0xFF09090C), 0.68f)
            val bottomBg = Color(0xFF070709)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(topBg, midBg, bottomBg)))
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp)
                ) {
                    // Top bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(onClick = { playbackManager.minimizePlayer() }) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = stringResource(R.string.back),
                                tint = Color.White,
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        // Song / Video toggle pill (YouTube Music signature)
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.12f)
                        ) {
                            Row(
                                modifier = Modifier.padding(3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = Color.White.copy(alpha = 0.22f)
                                ) {
                                    Text(
                                        text = stringResource(R.string.music_song_pill),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.music_video_pill),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White.copy(alpha = 0.78f),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickable {
                                            playbackManager.pause()
                                            playbackManager.minimizePlayer()
                                            onWatchVideo(track.videoId)
                                        }
                                        .padding(horizontal = 14.dp, vertical = 5.dp)
                                )
                            }
                        }

                        IconButton(onClick = { settingsSheetMode = MusicSettingsSheetMode.MAIN }) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.music_more_options),
                                tint = Color.White
                            )
                        }
                    }

                    // Album Artwork (swipe left/right to skip)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        var dragAccumulated by remember(track.videoId) { mutableFloatStateOf(0f) }
                        MusicArtwork(
                            url = track.thumbnailUrl,
                            contentDescription = track.title,
                            cornerRadius = 16.dp,
                            modifier = Modifier
                                .fillMaxWidth(0.88f)
                                .aspectRatio(1f)
                                .shadow(24.dp, RoundedCornerShape(16.dp))
                                .pointerInput(track.videoId) {
                                    detectHorizontalDragGestures(
                                        onHorizontalDrag = { _, dragAmount ->
                                            dragAccumulated += dragAmount
                                        },
                                        onDragEnd = {
                                            if (dragAccumulated < -110f) {
                                                playbackManager.skipToNext()
                                            } else if (dragAccumulated > 110f) {
                                                playbackManager.skipToPrevious()
                                            }
                                            dragAccumulated = 0f
                                        },
                                        onDragCancel = { dragAccumulated = 0f }
                                    )
                                }
                        )
                    }

                    // Sleep timer badge if active
                    if (sleepTimerRemainingMs != null || sleepAtEndOfTrack) {
                        val timerLabel = if (sleepAtEndOfTrack) {
                            stringResource(R.string.music_sleep_end_of_track)
                        } else {
                            stringResource(
                                R.string.music_sleep_timer_active,
                                formatMusicDuration(sleepTimerRemainingMs ?: 0L)
                            )
                        }
                        Surface(
                            onClick = { playbackManager.cancelSleepTimer() },
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.14f),
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bedtime,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = timerLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.7f),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    // Error banner if playback failed
                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MusicAccentRed.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, MusicAccentRed.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { playbackManager.retryCurrent() }) {
                                    Icon(
                                        Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.retry), color = Color.White)
                                }
                            }
                        }
                    }

                    // Title & Artist
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 22.sp
                            ),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = buildString {
                                append(track.artist)
                                if (!track.album.isNullOrBlank()) {
                                    append(" • ")
                                    append(track.album)
                                }
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Action Pills Row (Like/Dislike, Save, Download, Radio, Share)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item(key = "like_dislike") {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = Color.White.copy(alpha = 0.12f)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { playbackManager.toggleLikeCurrent() },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (likeStatus == MusicLikeStatus.LIKED) {
                                                Icons.Rounded.Favorite
                                            } else {
                                                Icons.Rounded.FavoriteBorder
                                            },
                                            contentDescription = stringResource(R.string.music_add_to_liked),
                                            tint = if (likeStatus == MusicLikeStatus.LIKED) MusicAccentRed else Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .width(1.dp)
                                            .height(18.dp)
                                            .background(Color.White.copy(alpha = 0.18f))
                                    )
                                    IconButton(
                                        onClick = { playbackManager.toggleDislikeCurrent() },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (likeStatus == MusicLikeStatus.DISLIKED) {
                                                Icons.Rounded.ThumbDown
                                            } else {
                                                Icons.Rounded.ThumbDownOffAlt
                                            },
                                            contentDescription = stringResource(R.string.music_recommend_less),
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "save_pl") {
                            NowPlayingActionPill(
                                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                label = stringResource(R.string.save),
                                onClick = { showSaveToPlaylistSheet = true }
                            )
                        }

                        item(key = "download") {
                            val isDownloaded = currentDownload?.status == MusicDownloadStatus.COMPLETED
                            val isDownloading = currentDownload?.status == MusicDownloadStatus.DOWNLOADING ||
                                currentDownload?.status == MusicDownloadStatus.QUEUED
                            val dlLabel = when {
                                isDownloaded -> stringResource(R.string.saved)
                                isDownloading -> {
                                    val pct = if ((currentDownload?.totalBytes ?: 0L) > 0L) {
                                        ((currentDownload!!.downloadedBytes * 100L) / currentDownload.totalBytes).toInt()
                                    } else null
                                    if (pct != null) "$pct%" else "..."
                                }
                                else -> stringResource(R.string.music_download_short)
                            }
                            NowPlayingActionPill(
                                icon = if (isDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                label = dlLabel,
                                tint = if (isDownloaded) Color(0xFF69F0AE) else Color.White,
                                onClick = {
                                    scope.launch {
                                        if (isDownloaded || isDownloading) {
                                            downloadManager.cancelOrDeleteDownload(track.videoId)
                                        } else {
                                            downloadManager.downloadTrack(track, audioQuality)
                                        }
                                    }
                                }
                            )
                        }

                        item(key = "radio") {
                            NowPlayingActionPill(
                                icon = Icons.Rounded.Radio,
                                label = stringResource(R.string.music_radio),
                                onClick = { playbackManager.startRadioFromTrack(track, expandPlayer = true) }
                            )
                        }

                        item(key = "share") {
                            NowPlayingActionPill(
                                icon = Icons.Rounded.Share,
                                label = stringResource(R.string.share),
                                onClick = {
                                    shareMusicUrl(
                                        context,
                                        track.title,
                                        "https://music.youtube.com/watch?v=${track.videoId}"
                                    )
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Seekbar
                    var isDraggingSlider by remember { mutableStateOf(false) }
                    var sliderPosition by remember { mutableFloatStateOf(0f) }
                    val safeDuration = durationMs.coerceAtLeast(1L)
                    val displayedPosition = if (isDraggingSlider) {
                        (sliderPosition * safeDuration).toLong()
                    } else {
                        positionMs.coerceIn(0L, safeDuration)
                    }
                    val sliderValue = if (isDraggingSlider) {
                        sliderPosition
                    } else {
                        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
                    }

                    Slider(
                        value = sliderValue,
                        onValueChange = { value ->
                            isDraggingSlider = true
                            sliderPosition = value
                        },
                        onValueChangeFinished = {
                            playbackManager.seekTo((sliderPosition * safeDuration).toLong())
                            isDraggingSlider = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatMusicDuration(displayedPosition).ifEmpty { "0:00" },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f)
                        )
                        Text(
                            text = formatMusicDuration(durationMs).ifEmpty { "0:00" },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.72f)
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Transport Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(onClick = { playbackManager.toggleShuffle() }) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = stringResource(R.string.music_shuffle),
                                tint = if (isShuffled) Color.White else Color.White.copy(alpha = 0.45f),
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        IconButton(
                            onClick = { playbackManager.skipToPrevious() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = stringResource(R.string.music_previous),
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        Surface(
                            onClick = { playbackManager.togglePlayPause() },
                            shape = CircleShape,
                            color = Color.White,
                            modifier = Modifier.size(68.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (isBuffering && !isPlaying) {
                                    CircularProgressIndicator(
                                        color = Color.Black,
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(28.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(R.string.music_play),
                                        tint = Color.Black,
                                        modifier = Modifier.size(38.dp)
                                    )
                                }
                            }
                        }

                        IconButton(
                            onClick = { playbackManager.skipToNext() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = stringResource(R.string.music_next),
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }

                        IconButton(onClick = { playbackManager.cycleRepeatMode() }) {
                            val icon = if (repeatMode == MusicRepeatMode.ONE) {
                                Icons.Rounded.RepeatOne
                            } else {
                                Icons.Rounded.Repeat
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = stringResource(R.string.music_repeat),
                                tint = if (repeatMode == MusicRepeatMode.OFF) {
                                    Color.White.copy(alpha = 0.45f)
                                } else {
                                    Color.White
                                },
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // Bottom 3-Tab Bar: UP NEXT / LYRICS / RELATED
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        BottomPanelTabButton(
                            label = stringResource(R.string.music_tab_up_next),
                            selected = activePanel == NowPlayingPanelTab.UP_NEXT,
                            onClick = {
                                activePanel = if (activePanel == NowPlayingPanelTab.UP_NEXT) null else NowPlayingPanelTab.UP_NEXT
                            }
                        )
                        BottomPanelTabButton(
                            label = stringResource(R.string.music_tab_lyrics),
                            selected = activePanel == NowPlayingPanelTab.LYRICS,
                            onClick = {
                                activePanel = if (activePanel == NowPlayingPanelTab.LYRICS) null else NowPlayingPanelTab.LYRICS
                            }
                        )
                        BottomPanelTabButton(
                            label = stringResource(R.string.music_tab_related),
                            selected = activePanel == NowPlayingPanelTab.RELATED,
                            onClick = {
                                activePanel = if (activePanel == NowPlayingPanelTab.RELATED) null else NowPlayingPanelTab.RELATED
                            }
                        )
                    }
                }

                // --- Sliding Companion Drawer (UP NEXT / LYRICS / RELATED) ---
                AnimatedVisibility(
                    visible = activePanel != null,
                    enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                    exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.76f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                        color = blendColor(ambientColor, Color(0xFF101015), 0.78f),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Drag handle + tab strip
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { activePanel = null }
                                    .padding(top = 10.dp, bottom = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(40.dp)
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(Color.White.copy(alpha = 0.35f))
                                )
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                BottomPanelTabButton(
                                    label = stringResource(R.string.music_tab_up_next),
                                    selected = activePanel == NowPlayingPanelTab.UP_NEXT,
                                    onClick = { activePanel = NowPlayingPanelTab.UP_NEXT }
                                )
                                BottomPanelTabButton(
                                    label = stringResource(R.string.music_tab_lyrics),
                                    selected = activePanel == NowPlayingPanelTab.LYRICS,
                                    onClick = { activePanel = NowPlayingPanelTab.LYRICS }
                                )
                                BottomPanelTabButton(
                                    label = stringResource(R.string.music_tab_related),
                                    selected = activePanel == NowPlayingPanelTab.RELATED,
                                    onClick = { activePanel = NowPlayingPanelTab.RELATED }
                                )
                            }

                            HorizontalDivider(color = Color.White.copy(alpha = 0.12f))

                            when (activePanel) {
                                NowPlayingPanelTab.UP_NEXT -> {
                                    UpNextQueuePanel(
                                        queue = queue,
                                        currentIndex = currentIndex,
                                        isAutoplayEnabled = isAutoplayEnabled,
                                        isAutoplayLoading = isAutoplayLoading,
                                        onToggleAutoplay = { playbackManager.setAutoplayEnabled(it) },
                                        onJumpTo = { playbackManager.jumpToQueueIndex(it) },
                                        onMoveUp = { idx ->
                                            if (idx > 0) playbackManager.moveQueueItem(idx, idx - 1)
                                        },
                                        onMoveDown = { idx ->
                                            if (idx < queue.lastIndex) playbackManager.moveQueueItem(idx, idx + 1)
                                        },
                                        onRemove = { playbackManager.removeFromQueue(it) }
                                    )
                                }

                                NowPlayingPanelTab.LYRICS -> {
                                    LyricsPanel(
                                        lyricsText = lyrics?.text,
                                        source = lyrics?.source,
                                        isLoading = isLyricsLoading
                                    )
                                }

                                NowPlayingPanelTab.RELATED -> {
                                    RelatedPanel(
                                        shelves = relatedShelves,
                                        isLoading = isRelatedLoading,
                                        activeVideoId = track.videoId,
                                        onPlayTrack = { selected, list ->
                                            playbackManager.playTrack(
                                                track = selected,
                                                queue = list,
                                                startIndex = list.indexOfFirst { it.videoId == selected.videoId }.coerceAtLeast(0),
                                                startRadio = list.size <= 1,
                                                expandPlayer = true
                                            )
                                            activePanel = null
                                        }
                                    )
                                }

                                null -> Unit
                            }
                        }
                    }
                }
            }
        }
    }

    // --- More / Sleep Timer / Quality / Speed Bottom Sheet ---
    settingsSheetMode?.let { mode ->
        ModalBottomSheet(
            onDismissRequest = { settingsSheetMode = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 28.dp)
            ) {
                when (mode) {
                    MusicSettingsSheetMode.MAIN -> {
                        SheetActionItem(
                            icon = Icons.Rounded.Bedtime,
                            label = stringResource(R.string.music_sleep_timer),
                            onClick = { settingsSheetMode = MusicSettingsSheetMode.SLEEP_TIMER }
                        )
                        SheetActionItem(
                            icon = Icons.Rounded.HighQuality,
                            label = "${stringResource(R.string.music_audio_quality)} (${audioQuality.label})",
                            onClick = { settingsSheetMode = MusicSettingsSheetMode.QUALITY }
                        )
                        SheetActionItem(
                            icon = Icons.Rounded.Speed,
                            label = "${stringResource(R.string.music_playback_speed)} (${formatSpeed(playbackSpeed)})",
                            onClick = { settingsSheetMode = MusicSettingsSheetMode.SPEED }
                        )
                        SheetActionItem(
                            icon = Icons.Rounded.Equalizer,
                            label = stringResource(R.string.music_equalizer),
                            onClick = {
                                settingsSheetMode = null
                                openSystemEqualizer(context, playbackManager.getAudioSessionId())
                            }
                        )
                        SheetActionItem(
                            icon = Icons.Rounded.SmartDisplay,
                            label = stringResource(R.string.music_watch_video),
                            onClick = {
                                settingsSheetMode = null
                                playbackManager.pause()
                                playbackManager.minimizePlayer()
                                onWatchVideo(track.videoId)
                            }
                        )
                    }

                    MusicSettingsSheetMode.SLEEP_TIMER -> {
                        Text(
                            text = stringResource(R.string.music_sleep_timer),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                        )
                        listOf(10, 15, 30, 45, 60).forEach { minutes ->
                            SheetActionItem(
                                icon = Icons.Rounded.Bedtime,
                                label = "$minutes min",
                                onClick = {
                                    playbackManager.setSleepTimerMinutes(minutes)
                                    settingsSheetMode = null
                                }
                            )
                        }
                        SheetActionItem(
                            icon = Icons.Rounded.GraphicEq,
                            label = stringResource(R.string.music_sleep_end_of_track),
                            onClick = {
                                playbackManager.setSleepAtEndOfTrack(true)
                                settingsSheetMode = null
                            }
                        )
                        if (sleepTimerRemainingMs != null || sleepAtEndOfTrack) {
                            SheetActionItem(
                                icon = Icons.Rounded.Close,
                                label = stringResource(R.string.music_turn_off_timer),
                                onClick = {
                                    playbackManager.cancelSleepTimer()
                                    settingsSheetMode = null
                                }
                            )
                        }
                    }

                    MusicSettingsSheetMode.QUALITY -> {
                        Text(
                            text = stringResource(R.string.music_audio_quality),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                        )
                        MusicAudioQuality.entries.forEach { quality ->
                            SheetActionItem(
                                icon = if (quality == audioQuality) Icons.Rounded.Check else Icons.Rounded.HighQuality,
                                label = quality.label,
                                tint = if (quality == audioQuality) MusicAccentRed else MaterialTheme.colorScheme.onSurface,
                                onClick = {
                                    playbackManager.setAudioQuality(quality)
                                    settingsSheetMode = null
                                }
                            )
                        }
                    }

                    MusicSettingsSheetMode.SPEED -> {
                        Text(
                            text = stringResource(R.string.music_playback_speed),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                        )
                        listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { speed ->
                            val selected = kotlin.math.abs(speed - playbackSpeed) < 0.01f
                            SheetActionItem(
                                icon = if (selected) Icons.Rounded.Check else Icons.Rounded.Speed,
                                label = formatSpeed(speed),
                                tint = if (selected) MusicAccentRed else MaterialTheme.colorScheme.onSurface,
                                onClick = {
                                    playbackManager.setPlaybackSpeed(speed)
                                    settingsSheetMode = null
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showSaveToPlaylistSheet) {
        MusicSaveToPlaylistSheet(
            playlists = playlists,
            onDismiss = { showSaveToPlaylistSheet = false },
            onSelectPlaylist = { playlistId ->
                scope.launch {
                    musicRepository.addTrackToPlaylist(playlistId, track)
                }
            },
            onCreateNewPlaylist = { showCreatePlaylistDialog = true }
        )
    }

    if (showCreatePlaylistDialog) {
        MusicCreatePlaylistDialog(
            onDismiss = { showCreatePlaylistDialog = false },
            onCreate = { name, desc ->
                scope.launch {
                    val id = musicRepository.createPlaylist(name, desc)
                    musicRepository.addTrackToPlaylist(id, track)
                }
            }
        )
    }
}

@Composable
private fun MusicMiniPlayerBar(
    track: MusicTrack,
    ambientColor: Color,
    isPlaying: Boolean,
    isBuffering: Boolean,
    progress: Float,
    onExpand: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onDismiss: () -> Unit
) {
    var dragAccumulated by remember(track.videoId) { mutableFloatStateOf(0f) }
    val barColor = blendColor(ambientColor, Color(0xFF1A1A20), 0.62f)

    Surface(
        onClick = onExpand,
        shape = RoundedCornerShape(14.dp),
        color = barColor,
        shadowElevation = 10.dp,
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(track.videoId) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, dragAmount ->
                        dragAccumulated += dragAmount
                    },
                    onDragEnd = {
                        if (dragAccumulated < -90f) {
                            onNext()
                        } else if (dragAccumulated > 90f) {
                            onPrevious()
                        }
                        dragAccumulated = 0f
                    },
                    onDragCancel = { dragAccumulated = 0f }
                )
            }
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            LinearProgressIndicator(
                progress = { progress },
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.2f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MusicArtwork(
                    url = track.thumbnailUrl,
                    contentDescription = track.title,
                    cornerRadius = 8.dp,
                    modifier = Modifier.size(44.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onTogglePlayPause,
                    modifier = Modifier.size(38.dp)
                ) {
                    if (isBuffering && !isPlaying) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.music_play),
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.music_next),
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.close),
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlayingActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = Color.White
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = Color.White.copy(alpha = 0.12f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun BottomPanelTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) {
        Text(
            text = label.uppercase(androidx.compose.ui.text.intl.Locale.current.platformLocale),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.65f)
        )
        Spacer(modifier = Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(32.dp)
                .height(2.5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) Color.White else Color.Transparent)
        )
    }
}

@Composable
private fun UpNextQueuePanel(
    queue: List<MusicTrack>,
    currentIndex: Int,
    isAutoplayEnabled: Boolean,
    isAutoplayLoading: Boolean,
    onToggleAutoplay: (Boolean) -> Unit,
    onJumpTo: (Int) -> Unit,
    onMoveUp: (Int) -> Unit,
    onMoveDown: (Int) -> Unit,
    onRemove: (Int) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item(key = "autoplay_row") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.music_autoplay),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                    Text(
                        text = stringResource(R.string.music_autoplay_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                }
                Switch(
                    checked = isAutoplayEnabled,
                    onCheckedChange = onToggleAutoplay,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = Color.White
                    )
                )
            }
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
        }

        itemsIndexed(queue, key = { idx, t -> "${t.videoId}_$idx" }) { index, item ->
            val isCurrent = index == currentIndex
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isCurrent) Color.White.copy(alpha = 0.12f) else Color.Transparent)
                    .clickable { onJumpTo(index) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MusicArtwork(
                    url = item.thumbnailUrl,
                    contentDescription = item.title,
                    cornerRadius = 6.dp,
                    modifier = Modifier.size(46.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        color = if (isCurrent) MusicAccentRed else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.68f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (index > 0) {
                    IconButton(onClick = { onMoveUp(index) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.ArrowUpward,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (index < queue.lastIndex) {
                    IconButton(onClick = { onMoveDown(index) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.ArrowDownward,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (queue.size > 1) {
                    IconButton(onClick = { onRemove(index) }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.delete),
                            tint = Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        if (isAutoplayLoading) {
            item(key = "autoplay_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsPanel(
    lyricsText: String?,
    source: String?,
    isLoading: Boolean
) {
    when {
        isLoading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }
        lyricsText.isNullOrBlank() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.music_lyrics_unavailable),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center
                )
            }
        }
        else -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp)
            ) {
                Text(
                    text = lyricsText,
                    style = MaterialTheme.typography.titleLarge.copy(
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = Color.White.copy(alpha = 0.94f)
                )
                if (!source.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(20.dp))
                    Text(
                        text = source,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.55f)
                    )
                }
            }
        }
    }
}

@Composable
private fun RelatedPanel(
    shelves: List<com.arslandaim.playtube.domain.model.music.MusicShelf>,
    isLoading: Boolean,
    activeVideoId: String,
    onPlayTrack: (MusicTrack, List<MusicTrack>) -> Unit
) {
    when {
        isLoading && shelves.isEmpty() -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }
        shelves.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.music_related_unavailable),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center
                )
            }
        }
        else -> {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                items(shelves, key = { it.id }) { shelf ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = shelf.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                        )
                        if (shelf.tracks.isNotEmpty()) {
                            shelf.tracks.take(8).forEach { item ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onPlayTrack(item, shelf.tracks) }
                                        .padding(horizontal = 16.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MusicArtwork(
                                        url = item.thumbnailUrl,
                                        contentDescription = item.title,
                                        cornerRadius = 6.dp,
                                        modifier = Modifier.size(46.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (item.videoId == activeVideoId) MusicAccentRed else Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = item.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.68f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        } else if (shelf.collections.isNotEmpty()) {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(shelf.collections, key = { "rel_c_${it.id}" }) { col ->
                                    MusicCollectionCard(
                                        item = col,
                                        width = 132.dp,
                                        onClick = {
                                            col.tracks.firstOrNull()?.let { first ->
                                                onPlayTrack(first, col.tracks)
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
}

private fun formatSpeed(speed: Float): String =
    if (speed == 1.0f) "1.0x" else String.format(Locale.US, "%.2gx", speed)

private fun openSystemEqualizer(context: android.content.Context, audioSessionId: Int) {
    val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
        putExtra(AudioEffect.EXTRA_AUDIO_SESSION, audioSessionId)
        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(
            context,
            context.getString(R.string.music_equalizer_unavailable),
            Toast.LENGTH_SHORT
        ).show()
    }
}

private fun blendColor(a: Color, b: Color, ratio: Float): Color {
    val inv = 1f - ratio
    return Color(
        red = a.red * inv + b.red * ratio,
        green = a.green * inv + b.green * ratio,
        blue = a.blue * inv + b.blue * ratio,
        alpha = 1f
    )
}

private suspend fun extractDominantArtworkColor(
    context: android.content.Context,
    url: String
): Color? = withContext(Dispatchers.Default) {
    runCatching {
        val loader = SingletonImageLoader.get(context)
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(64)
            .allowHardware(false)
            .build()
        val result = loader.execute(request) as? SuccessResult ?: return@runCatching null
        val bitmap = result.image.toBitmap()
        sampleRichColor(bitmap)
    }.getOrNull()
}

private fun sampleRichColor(bitmap: Bitmap): Color? {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return null

    var sumR = 0.0
    var sumG = 0.0
    var sumB = 0.0
    var totalWeight = 0.0

    val stepX = (width / 12).coerceAtLeast(1)
    val stepY = (height / 12).coerceAtLeast(1)
    val hsv = FloatArray(3)

    var y = 0
    while (y < height) {
        var x = 0
        while (x < width) {
            val pixel = bitmap.getPixel(x, y)
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            android.graphics.Color.RGBToHSV(r, g, b, hsv)
            val sat = hsv[1]
            val value = hsv[2]
            if (value in 0.14f..0.92f) {
                val weight = (0.35 + sat * 2.2)
                sumR += r * weight
                sumG += g * weight
                sumB += b * weight
                totalWeight += weight
            }
            x += stepX
        }
        y += stepY
    }

    if (totalWeight <= 0.0) return null
    val avgR = (sumR / totalWeight).toInt().coerceIn(20, 210)
    val avgG = (sumG / totalWeight).toInt().coerceIn(20, 210)
    val avgB = (sumB / totalWeight).toInt().coerceIn(20, 210)
    return Color(avgR, avgG, avgB)
}
