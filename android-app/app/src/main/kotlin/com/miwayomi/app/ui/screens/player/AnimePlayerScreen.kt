package com.miwayomi.app.ui.screens.player

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.miwayomi.app.data.model.EpisodeDto
import com.miwayomi.app.data.model.TimestampDto
import com.miwayomi.app.data.model.VideoDto
import com.miwayomi.app.data.model.WatchReqDto
import com.miwayomi.app.data.network.UnauthorizedException
import com.miwayomi.app.ui.MainViewModel
import com.miwayomi.app.ui.components.ErrorState
import com.miwayomi.app.ui.theme.MiwayomiColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

@OptIn(UnstableApi::class)
@Composable
fun AnimePlayerScreen(
    viewModel: MainViewModel,
    sourceId: String,
    animeUrl: String,
    animeTitle: String,
    thumb: String?,
    initialEpUrl: String,
    initialEpName: String,
    initialEpNum: Int?,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    val prefs by viewModel.prefs.collectAsState()
    val scope = rememberCoroutineScope()

    var currentEpUrl by remember { mutableStateOf(initialEpUrl) }
    var currentEpName by remember { mutableStateOf(initialEpName) }
    var currentEpNum by remember { mutableStateOf(initialEpNum) }
    var episodes by remember { mutableStateOf<List<EpisodeDto>>(emptyList()) }

    var videos by remember { mutableStateOf<List<VideoDto>>(emptyList()) }
    var selectedVideoIdx by remember { mutableIntStateOf(0) }
    var selectedSubIdx by remember { mutableIntStateOf(0) } // -1 = Off
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var controlsLocked by remember { mutableStateOf(false) }

    var loadingVideos by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSubDialog by remember { mutableStateOf(false) }
    var resumePositionMs by remember { mutableLongStateOf(0L) }
    var isBuffering by remember { mutableStateOf(false) }
    var activeTimestamp by remember { mutableStateOf<TimestampDto?>(null) }

    var seekIndicatorText by remember { mutableStateOf<String?>(null) }
    var overlayIconText by remember { mutableStateOf<Pair<String, String>?>(null) } // ("vol"|"bri", "72%")

    val exoPlayer = remember {
        val dataSourceFactory = OkHttpDataSource.Factory(viewModel.api.okHttpClient)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply { playWhenReady = true }
    }

    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    fun saveProgressNow(completedOverride: Boolean = false) {
        val posSec = (exoPlayer.currentPosition / 1000.0).coerceAtLeast(0.0)
        val durSec = if (exoPlayer.duration > 0L && exoPlayer.duration != C.TIME_UNSET) {
            exoPlayer.duration / 1000.0
        } else 0.0
        if (durSec <= 0.0 && posSec < 2.0 && !completedOverride) return
        val completed = completedOverride || (durSec > 0.0 && posSec / durSec >= 0.92)
        viewModel.viewModelScope.launch {
            runCatching {
                viewModel.api.watchSave(
                    WatchReqDto(
                        sourceId = sourceId,
                        animeUrl = animeUrl,
                        epUrl = currentEpUrl,
                        animeTitle = animeTitle,
                        epName = currentEpName,
                        thumb = thumb,
                        timeSeconds = posSec,
                        durationSeconds = durSec,
                        completed = completed,
                        episodeNumber = currentEpNum,
                    ),
                )
            }
            viewModel.notifyDataChanged()
        }
    }

    fun pickBestVideoIndex(list: List<VideoDto>): Int {
        if (list.isEmpty()) return 0
        if (prefs.preferHighestQuality) {
            val idx = list.indices.maxByOrNull { i ->
                val v = list[i]
                (v.resolution ?: 0) * 10 + (if (v.preferred) 5 else 0) + (v.bitrate ?: 0) / 100000
            }
            if (idx != null) return idx
        }
        val prefIdx = list.indexOfFirst { it.preferred }
        return if (prefIdx >= 0) prefIdx else 0
    }

    fun playVideoAt(idx: Int, seekMs: Long, subIndex: Int = 0) {
        val video = videos.getOrNull(idx) ?: return
        selectedVideoIdx = idx
        selectedSubIdx = if (video.subtitleTracks.isEmpty()) -1 else subIndex.coerceIn(-1, video.subtitleTracks.lastIndex)
        val streamUrl = viewModel.api.streamUrlFor(sourceId, video)
        val mime = when {
            viewModel.api.isHlsUrl(video.videoUrl) -> MimeTypes.APPLICATION_M3U8
            viewModel.api.isDashUrl(video.videoUrl) -> MimeTypes.APPLICATION_MPD
            else -> null
        }

        val subtitles = if (selectedSubIdx >= 0) {
            video.subtitleTracks.mapIndexed { sIdx, tr ->
                val subUrl = viewModel.api.proxyUrl(sourceId, tr.url, video.headers) ?: tr.url
                val subMime = when {
                    tr.url.contains(".ass", ignoreCase = true) || tr.url.contains(".ssa", ignoreCase = true) -> MimeTypes.TEXT_SSA
                    tr.url.contains(".srt", ignoreCase = true) -> MimeTypes.APPLICATION_SUBRIP
                    else -> MimeTypes.TEXT_VTT
                }
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(subUrl))
                    .setMimeType(subMime)
                    .setLanguage(tr.lang.ifBlank { "und" })
                    .setLabel(tr.lang.ifBlank { "Sub ${sIdx + 1}" })
                    .setSelectionFlags(if (sIdx == selectedSubIdx) C.SELECTION_FLAG_DEFAULT else 0)
                    .build()
            }
        } else {
            emptyList()
        }

        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(streamUrl))
            .apply {
                if (mime != null) setMimeType(mime)
                if (subtitles.isNotEmpty()) setSubtitleConfigurations(subtitles)
            }
            .build()

        error = null
        exoPlayer.setMediaItem(mediaItem, seekMs.coerceAtLeast(0L))
        exoPlayer.setPlaybackSpeed(playbackSpeed)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    fun loadEpisode(epUrl: String, epName: String, epNum: Int?) {
        scope.launch {
            saveProgressNow()
            loadingVideos = true
            error = null
            activeTimestamp = null
            currentEpUrl = epUrl
            currentEpName = epName
            currentEpNum = epNum
            exoPlayer.stop()
            try {
                val saved = runCatching { viewModel.api.watchHistory() }.getOrDefault(emptyList())
                    .firstOrNull { it.sourceId == sourceId && it.animeUrl == animeUrl && it.epUrl == epUrl }
                resumePositionMs = if (saved != null && !saved.completed && saved.timeSeconds > 5.0) {
                    (saved.timeSeconds * 1000.0).toLong()
                } else 0L

                val res = viewModel.api.animeVideos(sourceId, epUrl)
                if (res.videos.isEmpty()) {
                    error = "No playable video sources returned for this episode."
                    videos = emptyList()
                } else {
                    videos = res.videos
                    playVideoAt(pickBestVideoIndex(res.videos), resumePositionMs, 0)
                }
            } catch (_: UnauthorizedException) {
                viewModel.handleUnauthorized()
            } catch (e: Exception) {
                error = e.message ?: "Failed to extract videos"
            } finally {
                loadingVideos = false
            }
        }
    }

    fun flashSeek(deltaMs: Long) {
        val target = (exoPlayer.currentPosition + deltaMs).coerceAtLeast(0L)
        val dur = exoPlayer.duration
        exoPlayer.seekTo(if (dur > 0L && dur != C.TIME_UNSET) target.coerceAtMost(dur) else target)
        seekIndicatorText = if (deltaMs > 0) "+${deltaMs / 1000}s" else "${deltaMs / 1000}s"
    }

    LaunchedEffect(seekIndicatorText) {
        if (seekIndicatorText != null) {
            delay(750L)
            seekIndicatorText = null
        }
    }

    LaunchedEffect(overlayIconText) {
        if (overlayIconText != null) {
            delay(900L)
            overlayIconText = null
        }
    }

    // Lock to landscape & immersive fullscreen while playing
    DisposableEffect(activity) {
        val originalOrientation = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insets = activity?.window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        insets?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets?.hide(WindowInsetsCompat.Type.systemBars())

        onDispose {
            saveProgressNow()
            exoPlayer.release()
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            insets?.show(WindowInsetsCompat.Type.systemBars())
            activity?.requestedOrientation = originalOrientation
        }
    }

    LaunchedEffect(sourceId, animeUrl) {
        runCatching { viewModel.api.animeEpisodes(sourceId, animeUrl) }.onSuccess {
            episodes = it.episodes
        }
    }

    val epIndex = episodes.indexOfFirst { it.url == currentEpUrl }
    val nextEpisode = if (epIndex > 0) episodes[epIndex - 1] else null

    DisposableEffect(exoPlayer, nextEpisode, prefs.autoPlayNext) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_ENDED) {
                    saveProgressNow(completedOverride = true)
                    if (prefs.autoPlayNext && nextEpisode != null) {
                        loadEpisode(
                            nextEpisode.url,
                            nextEpisode.name,
                            nextEpisode.episode_number.takeIf { it > 0f }?.toInt(),
                        )
                    }
                }
            }

            override fun onPlayerError(playbackError: PlaybackException) {
                error = "Playback error: ${playbackError.localizedMessage ?: playbackError.errorCodeName}"
            }
        }
        exoPlayer.addListener(listener)
        onDispose { exoPlayer.removeListener(listener) }
    }

    LaunchedEffect(initialEpUrl) {
        loadEpisode(initialEpUrl, initialEpName, initialEpNum)
    }

    // Periodic progress save + timestamp detection (OP/ED skip button)
    LaunchedEffect(exoPlayer, currentEpUrl, selectedVideoIdx, videos) {
        var tick = 0
        while (true) {
            delay(1_000L)
            tick++
            if (exoPlayer.isPlaying) {
                val sec = exoPlayer.currentPosition / 1000.0
                val ts = videos.getOrNull(selectedVideoIdx)?.timestamps.orEmpty()
                activeTimestamp = ts.firstOrNull { sec >= it.start && sec < it.end - 1.0 && it.end > it.start }
                if (tick % 10 == 0) saveProgressNow()
            }
        }
    }

    val currentVideo = videos.getOrNull(selectedVideoIdx)
    val resizeLabel = when (resizeMode) {
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
        else -> "Fit"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = !controlsLocked
                    this.resizeMode = resizeMode
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    playerViewRef = this
                }
            },
            update = { view ->
                view.useController = !controlsLocked
                view.resizeMode = resizeMode
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Left / right gesture strips (double-tap ±10s + vertical brightness/volume drag)
        if (!controlsLocked && !loadingVideos && error == null) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(0.28f)
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = { flashSeek(-10_000L) },
                                onTap = {
                                    playerViewRef?.let { pv ->
                                        if (pv.isControllerFullyVisible) pv.hideController() else pv.showController()
                                    }
                                },
                            )
                        }
                        .pointerInput(activity) {
                            detectVerticalDragGestures { _, dragAmount ->
                                val win = activity?.window ?: return@detectVerticalDragGestures
                                val lp = win.attributes
                                val cur = if (lp.screenBrightness < 0f) 0.5f else lp.screenBrightness
                                val next = (cur - dragAmount / 500f).coerceIn(0.05f, 1f)
                                lp.screenBrightness = next
                                win.attributes = lp
                                overlayIconText = "bri" to "${(next * 100).toInt()}%"
                            }
                        },
                )
                Spacer(Modifier.weight(0.44f))
                Box(
                    modifier = Modifier
                        .weight(0.28f)
                        .fillMaxHeight()
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = { flashSeek(10_000L) },
                                onTap = {
                                    playerViewRef?.let { pv ->
                                        if (pv.isControllerFullyVisible) pv.hideController() else pv.showController()
                                    }
                                },
                            )
                        }
                        .pointerInput(audioManager) {
                            var accum = 0f
                            detectVerticalDragGestures(
                                onDragStart = { accum = 0f },
                            ) { _, dragAmount ->
                                accum -= dragAmount
                                if (kotlin.math.abs(accum) > 28f) {
                                    val step = if (accum > 0) 1 else -1
                                    accum = 0f
                                    val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val next = (cur + step).coerceIn(0, maxVolume)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                    overlayIconText = "vol" to "${(next * 100 / maxVolume)}%"
                                }
                            }
                        },
                )
            }
        }

        // Seek / Volume / Brightness feedback badge
        AnimatedVisibility(
            visible = seekIndicatorText != null || overlayIconText != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            val seek = seekIndicatorText
            val ov = overlayIconText
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (seek != null) {
                    Icon(
                        if (seek.startsWith("+")) Icons.Rounded.FastForward else Icons.Rounded.FastRewind,
                        contentDescription = null,
                        tint = MiwayomiColors.AccentHi,
                    )
                    Text(seek, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                } else if (ov != null) {
                    Icon(
                        when (ov.first) {
                            "vol" -> Icons.AutoMirrored.Rounded.VolumeUp
                            "bri" -> Icons.Rounded.BrightnessMedium
                            else -> Icons.Rounded.AspectRatio
                        },
                        contentDescription = null,
                        tint = MiwayomiColors.AccentHi,
                    )
                    Text(ov.second, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Skip OP / ED / Recap floating button
        AnimatedVisibility(
            visible = activeTimestamp != null && !controlsLocked,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 78.dp),
        ) {
            activeTimestamp?.let { ts ->
                Button(
                    onClick = {
                        exoPlayer.seekTo((ts.end * 1000.0).toLong())
                        activeTimestamp = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Accent),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = null, tint = Color(0xFF140900))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "Skip ${ts.name.ifBlank { ts.type.ifBlank { "Segment" } }}",
                        color = Color(0xFF140900),
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        if (loadingVideos || isBuffering) {
            Box(modifier = Modifier.align(Alignment.Center), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MiwayomiColors.Accent)
                    if (loadingVideos) {
                        Spacer(Modifier.height(10.dp))
                        Text("Extracting video streams…", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }

        if (error != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    ErrorState(
                        message = error!!,
                        onRetry = { loadEpisode(currentEpUrl, currentEpName, currentEpNum) },
                    )
                    if (videos.size > 1) {
                        Button(
                            onClick = { showQualityDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MiwayomiColors.Panel2),
                        ) { Text("Try another stream (${videos.size})") }
                    }
                }
            }
        }

        // Top overlay bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = if (controlsLocked) 0.25f else 0.55f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!controlsLocked) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        animeTitle,
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        currentEpName,
                        color = MiwayomiColors.AccentHi,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = {
                    resizeMode = when (resizeMode) {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    val nextLabel = when (resizeMode) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
                        AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Fill"
                        else -> "Fit"
                    }
                    overlayIconText = "fit" to nextLabel
                }) {
                    Icon(Icons.Rounded.AspectRatio, contentDescription = "Aspect ratio", tint = Color.White)
                }
                IconButton(onClick = { showSpeedDialog = true }) {
                    Icon(Icons.Rounded.Speed, contentDescription = "Speed", tint = if (playbackSpeed != 1f) MiwayomiColors.AccentHi else Color.White)
                }
                if (currentVideo?.subtitleTracks?.isNotEmpty() == true) {
                    IconButton(onClick = { showSubDialog = true }) {
                        Icon(
                            Icons.Rounded.Subtitles,
                            contentDescription = "Subtitles",
                            tint = if (selectedSubIdx >= 0) MiwayomiColors.AccentHi else Color.White,
                        )
                    }
                }
                if (videos.size > 1) {
                    IconButton(onClick = { showQualityDialog = true }) {
                        Icon(Icons.Rounded.HighQuality, contentDescription = "Switch stream", tint = Color.White)
                    }
                }
                if (nextEpisode != null) {
                    IconButton(
                        onClick = {
                            loadEpisode(
                                nextEpisode.url,
                                nextEpisode.name,
                                nextEpisode.episode_number.takeIf { it > 0f }?.toInt(),
                            )
                        },
                    ) {
                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next episode", tint = Color.White)
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            IconButton(onClick = { controlsLocked = !controlsLocked }) {
                Icon(
                    if (controlsLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = if (controlsLocked) "Unlock controls" else "Lock controls",
                    tint = if (controlsLocked) MiwayomiColors.AccentHi else Color.White,
                )
            }
        }
    }

    if (showQualityDialog) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            containerColor = MiwayomiColors.Panel,
            title = { Text("Select Stream / Quality", color = MiwayomiColors.Text) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(videos) { idx, v ->
                        val selected = idx == selectedVideoIdx
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) MiwayomiColors.AccentDim else MiwayomiColors.Panel2)
                                .clickable {
                                    showQualityDialog = false
                                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                                    playVideoAt(idx, pos, selectedSubIdx)
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    v.videoTitle.ifBlank { "Stream ${idx + 1}" },
                                    color = if (selected) MiwayomiColors.AccentHi else MiwayomiColors.Text,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                val meta = buildString {
                                    v.resolution?.let { append("${it}p") }
                                    if (viewModel.api.isHlsUrl(v.videoUrl)) {
                                        if (isNotEmpty()) append(" · ")
                                        append("HLS")
                                    } else if (viewModel.api.isDashUrl(v.videoUrl)) {
                                        if (isNotEmpty()) append(" · ")
                                        append("DASH")
                                    }
                                    if (v.subtitleTracks.isNotEmpty()) {
                                        if (isNotEmpty()) append(" · ")
                                        append("${v.subtitleTracks.size} sub(s)")
                                    }
                                }
                                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelSmall)
                            }
                            if (selected) {
                                Spacer(Modifier.width(8.dp))
                                Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = MiwayomiColors.AccentHi)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) { Text("Close", color = MiwayomiColors.Muted) }
            },
        )
    }

    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            containerColor = MiwayomiColors.Panel,
            title = { Text("Playback Speed", color = MiwayomiColors.Text) },
            text = {
                Column {
                    SPEED_OPTIONS.forEach { sp ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playbackSpeed = sp
                                    exoPlayer.setPlaybackSpeed(sp)
                                    showSpeedDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = playbackSpeed == sp,
                                onClick = {
                                    playbackSpeed = sp
                                    exoPlayer.setPlaybackSpeed(sp)
                                    showSpeedDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = MiwayomiColors.Accent),
                            )
                            Text("${sp}x", color = MiwayomiColors.Text)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text("Close", color = MiwayomiColors.Muted) }
            },
        )
    }

    if (showSubDialog && currentVideo != null) {
        AlertDialog(
            onDismissRequest = { showSubDialog = false },
            containerColor = MiwayomiColors.Panel,
            title = { Text("Subtitles", color = MiwayomiColors.Text) },
            text = {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showSubDialog = false
                                playVideoAt(selectedVideoIdx, exoPlayer.currentPosition.coerceAtLeast(0L), -1)
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selectedSubIdx == -1,
                            onClick = {
                                showSubDialog = false
                                playVideoAt(selectedVideoIdx, exoPlayer.currentPosition.coerceAtLeast(0L), -1)
                            },
                            colors = RadioButtonDefaults.colors(selectedColor = MiwayomiColors.Accent),
                        )
                        Text("Off", color = MiwayomiColors.Text)
                    }
                    currentVideo.subtitleTracks.forEachIndexed { idx, tr ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showSubDialog = false
                                    playVideoAt(selectedVideoIdx, exoPlayer.currentPosition.coerceAtLeast(0L), idx)
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedSubIdx == idx,
                                onClick = {
                                    showSubDialog = false
                                    playVideoAt(selectedVideoIdx, exoPlayer.currentPosition.coerceAtLeast(0L), idx)
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = MiwayomiColors.Accent),
                            )
                            Text(tr.lang.ifBlank { "Track ${idx + 1}" }, color = MiwayomiColors.Text)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSubDialog = false }) { Text("Close", color = MiwayomiColors.Muted) }
            },
        )
    }
}
