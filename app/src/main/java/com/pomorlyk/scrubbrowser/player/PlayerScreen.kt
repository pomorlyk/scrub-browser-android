package com.pomorlyk.scrubbrowser.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.SystemClock
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.pomorlyk.scrubbrowser.data.AppSettings
import com.pomorlyk.scrubbrowser.data.AspectMode
import com.pomorlyk.scrubbrowser.data.SettingsStore
import com.pomorlyk.scrubbrowser.data.SniffedVideo
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private val SPEED_STEPS = listOf(1.0f, 1.25f, 1.5f, 2.0f)
private val HudAccentCyan = Color(0xFF4CC9F0)
private val HudAccentGreen = Color(0xFF34D399)
private val DialogSurfaceColor = Color(0xF5141720)
private val DialogBorderColor = Color(0x26FFFFFF)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun formatSpeedLabel(speed: Float): String {
    return when {
        kotlin.math.abs(speed - 1.0f) < 0.01f -> "1×"
        kotlin.math.abs(speed - 1.25f) < 0.01f -> "1.25×"
        kotlin.math.abs(speed - 1.5f) < 0.01f -> "1.5×"
        kotlin.math.abs(speed - 2.0f) < 0.01f -> "2×"
        else -> String.format(Locale.US, "%.2f×", speed)
    }
}

private fun buildMediaItem(video: SniffedVideo): MediaItem {
    val builder = MediaItem.Builder().setUri(Uri.parse(video.url))
    val pathOnly = video.url.substringBefore('#').substringBefore('?').lowercase()
    val hint = video.mimeHint.trim().lowercase()
    when {
        pathOnly.endsWith(".m3u8") ||
            pathOnly.contains(".m3u8/") ||
            hint.contains("mpegurl") ||
            hint.contains("hls") -> {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }

        hint.startsWith("video/") -> {
            builder.setMimeType(hint)
        }
    }
    return builder.build()
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    video: SniffedVideo,
    settingsStore: SettingsStore,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val activity = remember(context) { context.findActivity() }
    val density = LocalDensity.current

    val settings by settingsStore.settings.collectAsState()
    val latestSettings by rememberUpdatedState(settings)
    val isLocalVideo = remember(video.url) { CacheManager.isLocalUri(video.url) }

    // Playback & UI state
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var livePositionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var bufferedMs by remember { mutableLongStateOf(0L) }
    var playbackError by remember { mutableStateOf<String?>(null) }

    // Scrub HUD state
    var isScrubbing by remember { mutableStateOf(false) }
    var scrubTargetMs by remember { mutableLongStateOf(0L) }
    var scrubDeltaMs by remember { mutableLongStateOf(0L) }

    // Speed & overlay chrome state
    var currentSpeed by remember(video.url) {
        mutableFloatStateOf(settings.defaultSpeed.coerceIn(0.5f, 3.0f))
    }
    var isHolding2x by remember { mutableStateOf(false) }
    var showTopBar by remember { mutableStateOf(true) }
    var topBarTrigger by remember { mutableIntStateOf(0) }
    var barWakeTrigger by remember { mutableIntStateOf(0) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var orientationLockedLandscape by remember { mutableStateOf<Boolean?>(null) }

    // Prefetch manager (background 3-phase smart caching for online streams)
    val prefetchManager = remember(appContext, video.url, video.headers) {
        AggressivePrefetchManager(appContext) { latestSettings }
    }
    val prefetchProgress by prefetchManager.prefetchProgress.collectAsState()
    val latestPrefetchProgress by rememberUpdatedState(prefetchProgress)

    // 120fps hardware keyframe preview ring for long local videos (>= 60s)
    val previewCache = remember(appContext, video.url, video.headers) {
        LongVideoPreviewCache(appContext)
    }
    val cachedPreviewFrameCount by previewCache.cachedFrameCount.collectAsState()

    // ExoPlayer with instant-start LoadControl (150ms/250ms), 15-min back buffer + 3-min ahead buffer
    val exoPlayer = remember(video.url, video.headers) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                60_000,  // minBufferMs (1 min)
                180_000, // maxBufferMs (3 min ahead buffer)
                150,     // bufferForPlaybackMs (instant seek-to-play start)
                250      // bufferForPlaybackAfterRebufferMs (instant recovery)
            )
            .setBackBuffer(
                900_000, // 15 min back buffer retained from keyframe in RAM
                true
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val dataSourceFactory = CacheManager.buildPlaybackDataSourceFactory(
            context = appContext,
            video = video,
            maxCacheMb = latestSettings.maxCacheMb
        )
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)

        ExoPlayer.Builder(appContext)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                setMediaItem(buildMediaItem(video))
                setPlaybackSpeed(latestSettings.defaultSpeed.coerceIn(0.5f, 3.0f))
                playWhenReady = true
                prepare()
            }
    }

    // Hardware scrub engine (VideoFrameMetadataListener + 16x shuttle + uncached grid coalescing)
    val scrubController = remember(exoPlayer) {
        HardwareScrubController(
            player = exoPlayer,
            isTargetLocallyAvailable = { isLocalVideo || latestPrefetchProgress >= 0.99f }
        ) { scrubbing, targetMs, deltaMs ->
            isScrubbing = scrubbing
            scrubTargetMs = targetMs
            scrubDeltaMs = deltaMs
            prefetchManager.pauseForActiveScrub(scrubbing)
            previewCache.pauseForActiveScrub(scrubbing)
            if (!scrubbing) {
                livePositionMs = targetMs
                val dur = exoPlayer.duration
                if (dur != C.TIME_UNSET && dur > 0L && !isLocalVideo) {
                    prefetchManager.setPriorityPosition(targetMs.toFloat() / dur.toFloat())
                }
            }
        }
    }

    // Start / stop aggressive prefetch when video or network preference changes
    LaunchedEffect(video.url, settings.wifiFullPrefetch, settings.cellularPrefetch) {
        if (!isLocalVideo) {
            prefetchManager.start(video)
        }
    }

    // Populate 96-frame hardware keyframe preview ring for long local videos (>= 60s)
    LaunchedEffect(video.url, durationMs) {
        if (isLocalVideo && durationMs >= LongVideoPreviewCache.MIN_DURATION_MS) {
            previewCache.startForLocalVideo(video.url, durationMs)
        }
    }

    // Player listener & teardown
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                val dur = exoPlayer.duration
                if (dur != C.TIME_UNSET && dur > 0L) {
                    durationMs = dur
                }
                if (playbackState == Player.STATE_READY) {
                    playbackError = null
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                playbackError = error.localizedMessage ?: "视频加载失败 (${error.errorCodeName})"
            }
        }
        exoPlayer.addListener(listener)

        onDispose {
            exoPlayer.removeListener(listener)
            scrubController.release()
            prefetchManager.release()
            previewCache.release()
            exoPlayer.release()
        }
    }

    // Pause cleanly when app goes to background; restore on return
    DisposableEffect(activity, exoPlayer) {
        val lifecycle = (activity as? LifecycleOwner)?.lifecycle
        var resumeOnStart = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    resumeOnStart = exoPlayer.playWhenReady
                    if (scrubController.isScrubbing) {
                        scrubController.endScrub()
                    }
                    exoPlayer.playWhenReady = false
                }

                Lifecycle.Event.ON_START -> {
                    if (resumeOnStart) {
                        exoPlayer.playWhenReady = true
                        resumeOnStart = false
                    }
                }

                else -> Unit
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
        }
    }

    // Immersive edge-to-edge system bars & restore orientation on leave
    DisposableEffect(activity) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Poll live player position (40ms during scrub for crisp preview handoff, 120ms idle)
    // and re-center long-video prefetch priority every ~3 seconds during playback
    LaunchedEffect(exoPlayer) {
        var lastPrefetchSyncRealtimeMs = 0L
        while (true) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val buf = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration
            livePositionMs = pos
            bufferedMs = buf
            if (dur != C.TIME_UNSET && dur > 0L) {
                durationMs = dur
                if (!scrubController.isScrubbing && !isLocalVideo) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastPrefetchSyncRealtimeMs >= 3_000L) {
                        lastPrefetchSyncRealtimeMs = now
                        prefetchManager.setPriorityPosition(pos.toFloat() / dur.toFloat())
                    }
                }
            }
            delay(if (scrubController.isScrubbing) 40L else 120L)
        }
    }

    // Auto-hide minimal top bar after 3.2s
    LaunchedEffect(showTopBar, topBarTrigger, showSettingsDialog) {
        if (showTopBar && !showSettingsDialog) {
            delay(3_200L)
            showTopBar = false
        }
    }

    BackHandler {
        if (showSettingsDialog) {
            showSettingsDialog = false
        } else {
            onBack()
        }
    }

    val displayPositionMs = if (isScrubbing) scrubTargetMs else livePositionMs

    val togglePlayPause: () -> Unit = {
        if (exoPlayer.playbackState == Player.STATE_ENDED) {
            exoPlayer.seekTo(0L)
            exoPlayer.playWhenReady = true
        } else {
            exoPlayer.playWhenReady = !exoPlayer.playWhenReady
        }
    }

    val skipByMs: (Long) -> Unit = { delta ->
        val dur = durationMs.coerceAtLeast(0L)
        val basePos = if (isScrubbing) scrubTargetMs else exoPlayer.currentPosition.coerceAtLeast(0L)
        val target = if (dur > 0L) (basePos + delta).coerceIn(0L, dur) else (basePos + delta).coerceAtLeast(0L)
        exoPlayer.setSeekParameters(SeekParameters.EXACT)
        exoPlayer.seekTo(target)
        livePositionMs = target
        if (dur > 0L && !isLocalVideo) {
            prefetchManager.setPriorityPosition(target.toFloat() / dur.toFloat())
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val viewportWidthDp = maxWidth.value.coerceAtLeast(1f)
        val viewportHeightDp = maxHeight.value.coerceAtLeast(1f)
        val latestViewportWidthDp by rememberUpdatedState(viewportWidthDp)
        val latestDurationMs by rememberUpdatedState(durationMs)
        val latestGestureEnabled by rememberUpdatedState(settings.gestureEnabled)
        val latestSecondsPerScreen by rememberUpdatedState(settings.secondsPerScreen)

        // 1. Hardware SurfaceView via Media3 PlayerView (zero built-in controller chrome)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    setShutterBackgroundColor(AndroidColor.BLACK)
                    player = exoPlayer
                    resizeMode = when (latestSettings.aspectMode) {
                        AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    }
                    keepScreenOn = true
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                val desiredResize = when (settings.aspectMode) {
                    AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                }
                if (view.resizeMode != desiredResize) {
                    view.resizeMode = desiredResize
                }
                view.keepScreenOn = isPlaying || isScrubbing
            },
            modifier = Modifier.fillMaxSize()
        )

        // 1b. Instant 120fps Hardware Keyframe Preview Overlay for long local videos:
        // ONLY shown while scrubbing AND ExoPlayer is still settling (>450ms lag or buffering)
        // AND a real decoded non-recycled Bitmap exists — zero black-screen risk!
        val previewBitmap = if (
            isLocalVideo &&
            isScrubbing &&
            cachedPreviewFrameCount > 0 &&
            (isBuffering || abs(livePositionMs - scrubTargetMs) > 450L)
        ) {
            val maxDistMs = maxOf(
                15_000L,
                if (durationMs > 0L) {
                    durationMs / LongVideoPreviewCache.TARGET_FRAME_COUNT.toLong()
                } else {
                    15_000L
                }
            )
            previewCache.getNearestPreview(scrubTargetMs, maxDistMs)
        } else {
            null
        }
        if (previewBitmap != null && !previewBitmap.isRecycled) {
            Image(
                bitmap = previewBitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = if (settings.aspectMode == AspectMode.FILL) {
                    ContentScale.Crop
                } else {
                    ContentScale.Fit
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. Full-surface pure high-tolerance horizontal scrub & tap layer
        // (Strictly minimal: no edge brightness/volume swipes, no vertical precision tiers)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(exoPlayer) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = true)
                        val downPos = down.position
                        val downTime = SystemClock.elapsedRealtime()
                        var decision = GestureDecision.PENDING
                        var scrubStarted = false
                        var scrubAnchorX = downPos.x
                        var scrubAnchorPosMs = 0L
                        var maxTravelPx = 0f

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount > 1) {
                                    // Multi-touch cancels single-finger scrub cleanly
                                    break
                                }
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break

                                val totalDxPx = change.position.x - downPos.x
                                val totalDyPx = change.position.y - downPos.y
                                maxTravelPx = maxOf(maxTravelPx, hypot(totalDxPx, totalDyPx))

                                if (!change.pressed) {
                                    if (scrubStarted) {
                                        change.consume()
                                    } else if (
                                        decision == GestureDecision.PENDING &&
                                        maxTravelPx < 12f * density.density &&
                                        (SystemClock.elapsedRealtime() - downTime) < 350L
                                    ) {
                                        // Clean single tap toggles minimal top bar & wakes movable bar
                                        showTopBar = !showTopBar
                                        topBarTrigger++
                                        barWakeTrigger++
                                    }
                                    break
                                }

                                val dxDp = totalDxPx / density.density
                                val dyDp = totalDyPx / density.density

                                if (decision == GestureDecision.PENDING) {
                                    val dur = latestDurationMs
                                    if (latestGestureEnabled && dur > 0L) {
                                        val classified = ScrubMath.classifyGesture(dxDp, dyDp)
                                        decision = classified
                                        if (classified == GestureDecision.HORIZONTAL) {
                                            change.consume()
                                            scrubAnchorX = change.position.x
                                            scrubAnchorPosMs = exoPlayer.currentPosition.coerceIn(0L, dur)
                                            scrubController.beginScrub(scrubAnchorPosMs)
                                            scrubStarted = true
                                            barWakeTrigger++
                                        }
                                    } else if (hypot(dxDp, dyDp) >= ScrubMath.DEADZONE_DP) {
                                        decision = GestureDecision.CANCELLED
                                    }
                                } else if (decision == GestureDecision.HORIZONTAL && scrubStarted) {
                                    change.consume()
                                    val dur = latestDurationMs
                                    val activeDxDp = (change.position.x - scrubAnchorX) / density.density
                                    val deltaMs = ScrubMath.computeSwipeDeltaMs(
                                        dxDp = activeDxDp,
                                        viewportWidthDp = latestViewportWidthDp,
                                        durationMs = dur,
                                        secondsPerScreen = latestSecondsPerScreen
                                    )
                                    val targetMs = (scrubAnchorPosMs + deltaMs).coerceIn(0L, dur)
                                    scrubController.updateScrub(targetMs, isBarDirectDrag = false)
                                }
                            }
                        } finally {
                            if (scrubStarted) {
                                scrubController.endScrub()
                            }
                        }
                    }
                }
        )

        // 3. Minimal buffering indicator (only when not actively scrubbing)
        if (isBuffering && !isScrubbing && playbackError == null) {
            CircularProgressIndicator(
                color = HudAccentCyan,
                strokeWidth = 3.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(38.dp)
            )
        }

        // 4. Clean error overlay with retry button
        val errText = playbackError
        if (errText != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(DialogSurfaceColor)
                    .border(1.dp, DialogBorderColor, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = errText,
                    color = Color.White,
                    fontSize = 13.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onBack) {
                        Text("返回", color = Color.White)
                    }
                    Button(
                        onClick = {
                            playbackError = null
                            isBuffering = true
                            exoPlayer.prepare()
                            exoPlayer.playWhenReady = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = HudAccentCyan)
                    ) {
                        Text("重试", color = Color(0xFF0A0D14), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 5. Minimal Top Scrub HUD (`04:12 / 18:45 · +12s` + thin bar)
        AnimatedVisibility(
            visible = isScrubbing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp)
        ) {
            val hudProgress = if (durationMs > 0L) {
                (scrubTargetMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else {
                0f
            }
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xD612151E))
                    .border(1.dp, Color(0x2BFFFFFF), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = ScrubMath.formatDurationMs(scrubTargetMs),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "/ ${ScrubMath.formatDurationMs(durationMs)}",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 13.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Text(
                        text = "· ${ScrubMath.formatDeltaMs(scrubDeltaMs)}",
                        color = HudAccentCyan,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Box(
                    modifier = Modifier
                        .width(168.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.18f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(hudProgress)
                            .height(3.dp)
                            .background(HudAccentCyan)
                    )
                }
            }
        }

        // 6. Minimal Top Bar (auto-hides after 3.2s)
        AnimatedVisibility(
            visible = showTopBar && !isScrubbing,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xC80B0D14), Color.Transparent)
                        )
                    )
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Back
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(0x66161A24))
                        .clickable { onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Title (takes remaining flexible space)
                Text(
                    text = video.title.ifBlank { if (isLocalVideo) "本地视频" else "在线视频" },
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                // Cache badge (for online streams only)
                if (!isLocalVideo) {
                    val pct = (prefetchProgress * 100f).roundToInt().coerceIn(0, 100)
                    val badgeColor = if (pct >= 100) HudAccentGreen else HudAccentCyan
                    TopBarChip(
                        text = "已缓存 $pct%",
                        textColor = badgeColor,
                        onClick = {
                            topBarTrigger++
                            showSettingsDialog = true
                        }
                    )
                }

                // Speed cycle (1× / 1.25× / 1.5× / 2×)
                TopBarChip(
                    text = formatSpeedLabel(if (isHolding2x) 2.0f else currentSpeed),
                    textColor = if (isHolding2x || currentSpeed > 1.01f) HudAccentCyan else Color.White,
                    onClick = {
                        topBarTrigger++
                        val curIdx = SPEED_STEPS.indexOfFirst {
                            kotlin.math.abs(it - currentSpeed) < 0.05f
                        }
                        val nextSpeed = SPEED_STEPS[(curIdx + 1) % SPEED_STEPS.size]
                        currentSpeed = nextSpeed
                        if (!isHolding2x && !scrubController.isScrubbing) {
                            exoPlayer.setPlaybackSpeed(nextSpeed)
                        }
                        settingsStore.updateSettings { it.copy(defaultSpeed = nextSpeed) }
                    }
                )

                // Aspect Ratio toggle (原始适应 / 铺满裁剪)
                TopBarChip(
                    text = if (settings.aspectMode == AspectMode.FIT) "原始适应" else "铺满裁剪",
                    textColor = Color.White,
                    onClick = {
                        topBarTrigger++
                        val next = if (settings.aspectMode == AspectMode.FIT) {
                            AspectMode.FILL
                        } else {
                            AspectMode.FIT
                        }
                        settingsStore.updateSettings { it.copy(aspectMode = next) }
                    }
                )

                // Orientation Lock toggle (Portrait / Landscape)
                Box(
                    modifier = Modifier
                        .height(32.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x8A161A24))
                        .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(10.dp))
                        .clickable {
                            topBarTrigger++
                            val currentlyLandscape = viewportWidthDp > viewportHeightDp
                            val targetLandscape = !(orientationLockedLandscape ?: currentlyLandscape)
                            orientationLockedLandscape = targetLandscape
                            activity?.requestedOrientation = if (targetLandscape) {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            } else {
                                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                            }
                        }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ScreenRotation,
                            contentDescription = "横竖屏切换",
                            tint = if (orientationLockedLandscape != null) HudAccentCyan else Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                        if (viewportWidthDp >= 420f) {
                            val label = when (orientationLockedLandscape) {
                                true -> "横屏"
                                false -> "竖屏"
                                null -> "旋转"
                            }
                            Text(
                                text = label,
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }

        // 7. Single Unified Frosted-Glass Movable Progress Bar
        MovableScrubBar(
            settings = settings,
            viewportWidthDp = viewportWidthDp,
            viewportHeightDp = viewportHeightDp,
            isPlaying = isPlaying,
            positionMs = displayPositionMs,
            durationMs = durationMs,
            bufferedMs = bufferedMs,
            isExternalScrubbing = isScrubbing,
            wakeTrigger = barWakeTrigger,
            onTogglePlayPause = togglePlayPause,
            onSkipBackward10s = { skipByMs(-10_000L) },
            onSkipForward10s = { skipByMs(10_000L) },
            onHold2xChanged = { holding ->
                isHolding2x = holding
                if (!scrubController.isScrubbing) {
                    exoPlayer.setPlaybackSpeed(if (holding) 2.0f else currentSpeed)
                }
            },
            onDirectScrubStart = { targetMs ->
                if (latestSettings.barTapToSeek) {
                    scrubController.beginScrub()
                    scrubController.updateScrub(targetMs, isBarDirectDrag = true)
                } else {
                    // Apple-style relative drag starts from currentPositionMs without jumping
                    scrubController.beginScrub(targetMs)
                }
            },
            onDirectScrubMove = { targetMs ->
                scrubController.updateScrub(targetMs, isBarDirectDrag = true)
            },
            onDirectScrubEnd = {
                scrubController.endScrub()
            },
            onOpenSettings = {
                showSettingsDialog = true
            },
            onSaveBarPosition = { isWide, pos ->
                settingsStore.updateSettings { cur ->
                    if (isWide) cur.copy(barPosWide = pos) else cur.copy(barPosCover = pos)
                }
            }
        )

        // 8. Minimal Player Settings Dialog
        if (showSettingsDialog) {
            PlayerSettingsDialog(
                settings = settings,
                viewportWidthDp = viewportWidthDp,
                cacheSizeBytes = prefetchManager.getCacheSizeBytes(),
                onUpdateSettings = { transform -> settingsStore.updateSettings(transform) },
                onClearCache = { prefetchManager.clearCache() },
                onDismiss = { showSettingsDialog = false }
            )
        }
    }
}

@Composable
private fun TopBarChip(
    text: String,
    textColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x8A161A24))
            .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun PlayerSettingsDialog(
    settings: AppSettings,
    viewportWidthDp: Float,
    cacheSizeBytes: Long,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onClearCache: () -> Unit,
    onDismiss: () -> Unit
) {
    var displayedCacheBytes by remember(cacheSizeBytes) { mutableLongStateOf(cacheSizeBytes) }
    val isWide = viewportWidthDp >= ScrubMath.WIDE_SCREEN_BREAKPOINT_DP
    val currentBarPos = if (isWide) settings.barPosWide else settings.barPosCover

    fun applyQuickAlign(xPct: Float) {
        val aligned = ScrubMath.clampBarCenterPct(
            xPct = xPct,
            yPct = currentBarPos.yPct,
            barWidthDp = settings.barWidthDp.toFloat(),
            scale = settings.barScale,
            viewportWidthDp = viewportWidthDp
        )
        onUpdateSettings { cur ->
            if (isWide) cur.copy(barPosWide = aligned) else cur.copy(barPosCover = aligned)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(min = 300.dp, max = 420.dp)
                .border(1.dp, DialogBorderColor, RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            color = DialogSurfaceColor,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "播放与手势设置",
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = Color.White.copy(alpha = 0.72f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

                // 1. 任意横滑开关
                SettingToggleRow(
                    title = "任意横滑快进/快退",
                    subtitle = "画面任意位置左右滑动实时预览",
                    checked = settings.gestureEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(gestureEnabled = enabled) }
                    }
                )

                // 1b. 进度条允许点击跳转 (默认关闭：苹果式仅相对拖动，点后方不误跳)
                SettingToggleRow(
                    title = "进度条允许点击跳转",
                    subtitle = "关闭时像苹果播放器一样只能相对拖动，点后方不误跳",
                    checked = settings.barTapToSeek,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(barTapToSeek = enabled) }
                    }
                )

                // 2. 横滑灵敏度 (30~240s)
                SettingSliderRow(
                    title = "横滑灵敏度",
                    valueLabel = "${settings.secondsPerScreen} 秒 / 屏",
                    value = settings.secondsPerScreen.coerceIn(30, 240).toFloat(),
                    valueRange = 30f..240f,
                    onValueChange = { raw ->
                        val snapped = ((raw / 5f).roundToInt() * 5).coerceIn(30, 240)
                        onUpdateSettings { it.copy(secondsPerScreen = snapped) }
                    }
                )

                // 3. 进度条宽度 (220~520dp)
                SettingSliderRow(
                    title = "进度条宽度",
                    valueLabel = "${settings.barWidthDp} dp",
                    value = settings.barWidthDp.coerceIn(220, 520).toFloat(),
                    valueRange = 220f..520f,
                    onValueChange = { raw ->
                        val snapped = ((raw / 10f).roundToInt() * 10).coerceIn(220, 520)
                        onUpdateSettings { it.copy(barWidthDp = snapped) }
                    }
                )

                // 4. 进度条大小 (80%~135%)
                SettingSliderRow(
                    title = "进度条大小",
                    valueLabel = "${(settings.barScale * 100f).roundToInt()}%",
                    value = settings.barScale.coerceIn(0.8f, 1.35f),
                    valueRange = 0.8f..1.35f,
                    onValueChange = { raw ->
                        val snapped = ((raw * 20f).roundToInt() / 20f).coerceIn(0.8f, 1.35f)
                        onUpdateSettings { it.copy(barScale = snapped) }
                    }
                )

                // 5. 🔒 固定位置
                SettingToggleRow(
                    title = "🔒 固定位置",
                    subtitle = "隐藏拖动手柄防止误触移动",
                    checked = settings.barLocked,
                    onCheckedChange = { locked ->
                        onUpdateSettings { it.copy(barLocked = locked) }
                    }
                )

                // 6. 一键 靠左 / 居中 / 靠右
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "进度条一键对齐 (${if (isWide) "展开大屏" else "外屏"})",
                        color = Color.White.copy(alpha = 0.86f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickAlignButton(
                            label = "靠左",
                            onClick = { applyQuickAlign(12f) },
                            modifier = Modifier.weight(1f)
                        )
                        QuickAlignButton(
                            label = "居中",
                            onClick = { applyQuickAlign(50f) },
                            modifier = Modifier.weight(1f)
                        )
                        QuickAlignButton(
                            label = "靠右",
                            onClick = { applyQuickAlign(88f) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                HorizontalDivider(color = Color.White.copy(alpha = 0.1f))

                // 7. Wi-Fi 全片预缓存开关
                SettingToggleRow(
                    title = "Wi-Fi 自动全片预缓存",
                    subtitle = "后台并发缓存 HLS/MP4，滑动瞬间零卡顿",
                    checked = settings.wifiFullPrefetch,
                    onCheckedChange = { enabled ->
                        onUpdateSettings { it.copy(wifiFullPrefetch = enabled) }
                    }
                )

                // 8. 一键清空缓存 (showing current MB)
                val cacheMbStr = String.format(
                    Locale.US,
                    "%.1f MB",
                    displayedCacheBytes.toDouble() / (1024.0 * 1024.0)
                )
                OutlinedButton(
                    onClick = {
                        onClearCache()
                        displayedCacheBytes = 0L
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = Color(0xFFF87171),
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "一键清空视频缓存 ($cacheMbStr)",
                        color = Color(0xFFFCA5A5),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.56f),
                fontSize = 11.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF0A0D14),
                checkedTrackColor = HudAccentCyan,
                uncheckedThumbColor = Color.White.copy(alpha = 0.8f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f)
            )
        )
    }
}

@Composable
private fun SettingSliderRow(
    title: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = valueLabel,
                color = HudAccentCyan,
                fontSize = 12.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = HudAccentCyan,
                inactiveTrackColor = Color.White.copy(alpha = 0.16f)
            )
        )
    }
}

@Composable
private fun QuickAlignButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
