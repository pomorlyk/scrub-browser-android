package com.pomorlyk.scrubbrowser.player

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pomorlyk.scrubbrowser.data.AppSettings
import com.pomorlyk.scrubbrowser.data.BarPosition
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private val GlassSurfaceBrush = Brush.verticalGradient(
    colors = listOf(
        Color(0xDC1C202B),
        Color(0xE810131A)
    )
)
private val GlassBorderColor = Color(0x2BFFFFFF)
private val AccentCyan = Color(0xFF4CC9F0)
private val AccentAmber = Color(0xFFF59E0B)
private val TrackBgColor = Color(0x2EFFFFFF)
private val TrackBufferedColor = Color(0x52FFFFFF)

/**
 * Unified frosted-glass movable progress bar:
 * `[⋮⋮] [▶/❚❚] [-10] [real-time track + elapsed/total + buffered] [+10 / hold 320ms -> 2×] [⚙] [—]`
 *
 * - Automatically reads/saves separate cover (<580dp) vs wide (>=580dp) positions for Z Fold 8.
 * - Respects `barWidthDp` (220..520dp), `barScale` (0.8..1.35), and `barLocked` (hides `⋮⋮`).
 * - Auto-dims to ~48% opacity after 3 seconds idle and wakes immediately on touch.
 */
@Composable
fun MovableScrubBar(
    settings: AppSettings,
    viewportWidthDp: Float,
    viewportHeightDp: Float,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    isExternalScrubbing: Boolean,
    wakeTrigger: Int,
    onTogglePlayPause: () -> Unit,
    onSkipBackward10s: () -> Unit,
    onSkipForward10s: () -> Unit,
    onHold2xChanged: (Boolean) -> Unit,
    onDirectScrubStart: (Long) -> Unit,
    onDirectScrubMove: (Long) -> Unit,
    onDirectScrubEnd: () -> Unit,
    onOpenSettings: () -> Unit,
    onSaveBarPosition: (isWideViewport: Boolean, position: BarPosition) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    val isWideViewport = viewportWidthDp >= ScrubMath.WIDE_SCREEN_BREAKPOINT_DP
    val savedPos = if (isWideViewport) settings.barPosWide else settings.barPosCover

    var isCollapsed by remember { mutableStateOf(false) }
    var isDraggingBar by remember { mutableStateOf(false) }
    var isTrackScrubbing by remember { mutableStateOf(false) }
    var isHolding2x by remember { mutableStateOf(false) }
    var draggingPos by remember(isWideViewport) { mutableStateOf<BarPosition?>(null) }

    var barMeasuredSize by remember { mutableStateOf(IntSize.Zero) }
    var lastWakeRealtimeMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var isDimmed by remember { mutableStateOf(false) }

    val wakeBar: () -> Unit = {
        lastWakeRealtimeMs = SystemClock.elapsedRealtime()
        isDimmed = false
    }

    LaunchedEffect(wakeTrigger) {
        if (wakeTrigger > 0) {
            wakeBar()
        }
    }

    val isInteracting = isDraggingBar || isTrackScrubbing || isHolding2x || isExternalScrubbing
    LaunchedEffect(lastWakeRealtimeMs, isInteracting) {
        if (isInteracting) {
            isDimmed = false
        } else {
            isDimmed = false
            delay(3_000L)
            isDimmed = true
        }
    }

    val currentOnHold2xChanged by rememberUpdatedState(onHold2xChanged)
    DisposableEffect(Unit) {
        onDispose {
            if (isHolding2x) {
                currentOnHold2xChanged(false)
            }
        }
    }

    val barAlpha by animateFloatAsState(
        targetValue = if (isDimmed) 0.48f else 1.0f,
        animationSpec = tween(durationMillis = 280),
        label = "movableBarAlpha"
    )

    val scale = settings.barScale.coerceIn(0.8f, 1.35f)
    val configuredWidthDp = settings.barWidthDp.coerceIn(220, 520).toFloat()
    val effectiveBarWidthDp = (configuredWidthDp * scale)
        .coerceAtMost((viewportWidthDp - 16f).coerceAtLeast(180f))

    val rawPos = draggingPos ?: savedPos
    val clampedPos = ScrubMath.clampBarCenterPct(
        xPct = rawPos.xPct,
        yPct = rawPos.yPct,
        barWidthDp = if (isCollapsed) 128f else configuredWidthDp,
        scale = scale,
        viewportWidthDp = viewportWidthDp
    )

    val viewportWidthPx = with(density) { viewportWidthDp.dp.toPx() }.coerceAtLeast(1f)
    val viewportHeightPx = with(density) { viewportHeightDp.dp.toPx() }.coerceAtLeast(1f)
    val edgeMarginPx = with(density) { 8.dp.toPx() }

    val latestClampedPos by rememberUpdatedState(clampedPos)
    val latestOnSavePos by rememberUpdatedState(onSaveBarPosition)
    val latestIsWide by rememberUpdatedState(isWideViewport)
    val latestBarWidthDp by rememberUpdatedState(if (isCollapsed) 128f else configuredWidthDp)
    val latestScale by rememberUpdatedState(scale)
    val latestViewportWidthDp by rememberUpdatedState(viewportWidthDp)
    val latestPositionMs by rememberUpdatedState(positionMs)
    val latestDurationMs by rememberUpdatedState(durationMs)
    val latestBarTapToSeek by rememberUpdatedState(settings.barTapToSeek)
    val latestOnSkipForward by rememberUpdatedState(onSkipForward10s)
    val latestOnDirectStart by rememberUpdatedState(onDirectScrubStart)
    val latestOnDirectMove by rememberUpdatedState(onDirectScrubMove)
    val latestOnDirectEnd by rememberUpdatedState(onDirectScrubEnd)
    val trackDragSlopPx = with(density) { ScrubMath.BAR_DRAG_SLOP_DP.dp.toPx() }

    var handleCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    Box(modifier = modifier.fillMaxSize()) {
        val barOffsetProvider: () -> IntOffset = {
            val wPx = barMeasuredSize.width.toFloat()
            val hPx = barMeasuredSize.height.toFloat()
            val centerX = (clampedPos.xPct / 100f) * viewportWidthPx
            val centerY = (clampedPos.yPct / 100f) * viewportHeightPx
            val maxLeft = (viewportWidthPx - wPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            val maxTop = (viewportHeightPx - hPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
            val left = (centerX - wPx * 0.5f).coerceIn(edgeMarginPx, maxLeft)
            val top = (centerY - hPx * 0.5f).coerceIn(edgeMarginPx, maxTop)
            IntOffset(left.roundToInt(), top.roundToInt())
        }

        val shape = RoundedCornerShape((18f * scale).dp)

        val dragHandleModifier = if (!settings.barLocked) {
            Modifier
                .onGloballyPositioned { handleCoords = it }
                .pointerInput(settings.barLocked, viewportWidthPx, viewportHeightPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        wakeBar()
                        val coords = handleCoords ?: return@awaitEachGesture
                        val startRoot = coords.localToRoot(down.position)
                        val startPos = latestClampedPos
                        isDraggingBar = true
                        var current = startPos

                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                    ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                change.consume()
                                val liveCoords = handleCoords ?: coords
                                val currentRoot = liveCoords.localToRoot(change.position)
                                val dxPx = currentRoot.x - startRoot.x
                                val dyPx = currentRoot.y - startRoot.y
                                val nextXPct = startPos.xPct + (dxPx / viewportWidthPx) * 100f
                                val nextYPct = startPos.yPct + (dyPx / viewportHeightPx) * 100f
                                current = ScrubMath.clampBarCenterPct(
                                    xPct = nextXPct,
                                    yPct = nextYPct,
                                    barWidthDp = latestBarWidthDp,
                                    scale = latestScale,
                                    viewportWidthDp = latestViewportWidthDp
                                )
                                draggingPos = current
                            }
                        } finally {
                            isDraggingBar = false
                            draggingPos = null
                            latestOnSavePos(latestIsWide, current)
                        }
                    }
                }
        } else {
            Modifier
        }

        val barContainerModifier = Modifier
            .offset { barOffsetProvider() }
            .onSizeChanged { barMeasuredSize = it }
            .alpha(barAlpha)
            .shadow(
                elevation = (10f * scale).dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.55f),
                spotColor = Color.Black.copy(alpha = 0.65f)
            )
            .clip(shape)
            .background(GlassSurfaceBrush)
            .border(1.dp, GlassBorderColor, shape)
            // Absorb taps on bar background so they don't leak to the underlying video surface
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                wakeBar()
            }
            // Wake bar immediately on any touch without blocking child gestures
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        wakeBar()
                    }
                }
            }

        if (isCollapsed) {
            Row(
                modifier = barContainerModifier
                    .height((40f * scale).dp)
                    .padding(horizontal = (8f * scale).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy((4f * scale).dp)
            ) {
                if (!settings.barLocked) {
                    Box(
                        modifier = dragHandleModifier
                            .size((24f * scale).dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragIndicator,
                            contentDescription = "拖动进度条",
                            tint = Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size((16f * scale).dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size((28f * scale).dp)
                        .clip(CircleShape)
                        .clickable {
                            wakeBar()
                            onTogglePlayPause()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "暂停" else "播放",
                        tint = Color.White,
                        modifier = Modifier.size((18f * scale).dp)
                    )
                }

                Text(
                    text = ScrubMath.formatDurationMs(positionMs),
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = (11f * scale).sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1
                )

                Box(
                    modifier = Modifier
                        .size((28f * scale).dp)
                        .clip(CircleShape)
                        .clickable {
                            wakeBar()
                            isCollapsed = false
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = "展开进度条",
                        tint = AccentCyan,
                        modifier = Modifier.size((15f * scale).dp)
                    )
                }
            }
        } else {
            val compactMode = configuredWidthDp < 270f
            val btnSize = ((if (compactMode) 24f else 28f) * scale).dp
            val iconSize = ((if (compactMode) 16f else 19f) * scale).dp
            val textBtnFont = ((if (compactMode) 9.5f else 10.5f) * scale).sp
            val gapDp = ((if (compactMode) 2f else 4f) * scale).dp

            Row(
                modifier = barContainerModifier
                    .width(effectiveBarWidthDp.dp)
                    .height((52f * scale).dp)
                    .padding(horizontal = ((if (compactMode) 5f else 8f) * scale).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(gapDp)
            ) {
                // 1. [⋮⋮] Drag Handle (hidden when barLocked)
                if (!settings.barLocked) {
                    Box(
                        modifier = dragHandleModifier
                            .width(((if (compactMode) 18f else 22f) * scale).dp)
                            .height((36f * scale).dp)
                            .clip(RoundedCornerShape((8f * scale).dp))
                            .background(
                                if (isDraggingBar) Color.White.copy(alpha = 0.14f) else Color.Transparent
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DragIndicator,
                            contentDescription = "拖动进度条位置",
                            tint = if (isDraggingBar) AccentCyan else Color.White.copy(alpha = 0.62f),
                            modifier = Modifier.size((16f * scale).dp)
                        )
                    }
                }

                // 2. [▶/❚❚] Play / Pause
                Box(
                    modifier = Modifier
                        .size(btnSize)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            wakeBar()
                            onTogglePlayPause()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "暂停" else "播放",
                        tint = Color.White,
                        modifier = Modifier.size(iconSize)
                    )
                }

                // 3. [-10] Skip Backward 10s
                Box(
                    modifier = Modifier
                        .height(btnSize)
                        .width(((if (compactMode) 24f else 28f) * scale).dp)
                        .clip(RoundedCornerShape((8f * scale).dp))
                        .clickable {
                            wakeBar()
                            onSkipBackward10s()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "-10",
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = textBtnFont,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // 4. [Real-time Scrub Track + Elapsed/Total + Buffered]
                var trackWidthPx by remember { mutableIntStateOf(1) }
                val progressFraction = if (durationMs > 0L) {
                    (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                val bufferedFraction = if (durationMs > 0L) {
                    (bufferedMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = (2f * scale).dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = ScrubMath.formatDurationMs(positionMs),
                            color = Color.White.copy(alpha = 0.94f),
                            fontSize = ((if (compactMode) 9f else 10f) * scale).sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Clip
                        )
                        if (isHolding2x) {
                            Text(
                                text = "2×",
                                color = AccentAmber,
                                fontSize = (9.5f * scale).sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                        Text(
                            text = ScrubMath.formatDurationMs(durationMs),
                            color = Color.White.copy(alpha = 0.56f),
                            fontSize = ((if (compactMode) 9f else 10f) * scale).sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Clip
                        )
                    }

                    Spacer(modifier = Modifier.height((2f * scale).dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((22f * scale).dp)
                            .onSizeChanged { trackWidthPx = it.width.coerceAtLeast(1) }
                            .pointerInput(trackDragSlopPx) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val dur = latestDurationMs
                                    if (dur <= 0L) return@awaitEachGesture
                                    down.consume()
                                    wakeBar()

                                    if (latestBarTapToSeek) {
                                        // Direct tap-to-jump + drag mode
                                        isTrackScrubbing = true

                                        fun xToMs(x: Float): Long {
                                            val frac = (x / trackWidthPx.toFloat()).coerceIn(0f, 1f)
                                            return (frac * dur.toDouble()).roundToLong()
                                        }

                                        latestOnDirectStart(xToMs(down.position.x))
                                        try {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id }
                                                    ?: event.changes.firstOrNull()
                                                    ?: break
                                                if (!change.pressed) {
                                                    change.consume()
                                                    break
                                                }
                                                change.consume()
                                                latestOnDirectMove(xToMs(change.position.x))
                                            }
                                        } finally {
                                            isTrackScrubbing = false
                                            latestOnDirectEnd()
                                        }
                                    } else {
                                        // Apple AVPlayer-style relative drag-only mode (DEFAULT):
                                        // Touching down or tapping anywhere NEVER jumps time;
                                        // dragging horizontally > 6dp grabs current position and slides relatively.
                                        val downX = down.position.x
                                        var dragStarted = false
                                        var dragAnchorX = downX
                                        var scrubStartPositionMs = latestPositionMs.coerceIn(0L, dur)

                                        try {
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val change = event.changes.firstOrNull { it.id == down.id }
                                                    ?: event.changes.firstOrNull()
                                                    ?: break
                                                if (!change.pressed) {
                                                    change.consume()
                                                    break
                                                }
                                                change.consume()

                                                if (!dragStarted) {
                                                    val rawDx = change.position.x - downX
                                                    if (abs(rawDx) > trackDragSlopPx) {
                                                        dragStarted = true
                                                        isTrackScrubbing = true
                                                        dragAnchorX = downX + if (rawDx > 0f) trackDragSlopPx else -trackDragSlopPx
                                                        scrubStartPositionMs = latestPositionMs.coerceIn(0L, dur)
                                                        latestOnDirectStart(scrubStartPositionMs)
                                                        val initialRelativeMs = ScrubMath.computeRelativeBarTargetMs(
                                                            startPositionMs = scrubStartPositionMs,
                                                            dxPx = change.position.x - dragAnchorX,
                                                            trackWidthPx = trackWidthPx.toFloat(),
                                                            durationMs = dur
                                                        )
                                                        latestOnDirectMove(initialRelativeMs)
                                                    }
                                                } else {
                                                    val relativeMs = ScrubMath.computeRelativeBarTargetMs(
                                                        startPositionMs = scrubStartPositionMs,
                                                        dxPx = change.position.x - dragAnchorX,
                                                        trackWidthPx = trackWidthPx.toFloat(),
                                                        durationMs = dur
                                                    )
                                                    latestOnDirectMove(relativeMs)
                                                }
                                            }
                                        } finally {
                                            if (dragStarted) {
                                                isTrackScrubbing = false
                                                latestOnDirectEnd()
                                            }
                                        }
                                    }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height((14f * scale).dp)
                        ) {
                            val trackH = (3.5f * scale).dp.toPx()
                            val centerY = size.height * 0.5f
                            val topY = centerY - trackH * 0.5f
                            val radius = CornerRadius(trackH * 0.5f, trackH * 0.5f)

                            // Base track
                            drawRoundRect(
                                color = TrackBgColor,
                                topLeft = Offset(0f, topY),
                                size = Size(size.width, trackH),
                                cornerRadius = radius
                            )

                            // Buffered range
                            if (bufferedFraction > 0f) {
                                drawRoundRect(
                                    color = TrackBufferedColor,
                                    topLeft = Offset(0f, topY),
                                    size = Size(size.width * bufferedFraction, trackH),
                                    cornerRadius = radius
                                )
                            }

                            // Active played/scrubbed progress
                            val activeW = (size.width * progressFraction).coerceIn(0f, size.width)
                            if (activeW > 0f) {
                                drawRoundRect(
                                    color = if (isHolding2x) AccentAmber else AccentCyan,
                                    topLeft = Offset(0f, topY),
                                    size = Size(activeW, trackH),
                                    cornerRadius = radius
                                )
                            }

                            // Thumb indicator
                            val thumbRadius = ((if (isTrackScrubbing) 6.5f else 5f) * scale).dp.toPx()
                            val thumbX = activeW.coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius))
                            drawCircle(
                                color = Color.White,
                                radius = thumbRadius,
                                center = Offset(thumbX, centerY)
                            )
                        }
                    }
                }

                // 5. [+10] Tap -> +10s | Hold >= 320ms -> 2× speed while held
                Box(
                    modifier = Modifier
                        .height(btnSize)
                        .width(((if (compactMode) 26f else 30f) * scale).dp)
                        .clip(RoundedCornerShape((8f * scale).dp))
                        .background(
                            if (isHolding2x) AccentAmber.copy(alpha = 0.24f) else Color.Transparent
                        )
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                wakeBar()

                                var holdActivated = false
                                val holdJob: Job = coroutineScope.launch {
                                    delay(320L)
                                    holdActivated = true
                                    isHolding2x = true
                                    currentOnHold2xChanged(true)
                                }

                                var cancelled = false
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break
                                        if (!change.pressed) {
                                            change.consume()
                                            break
                                        }
                                        if (change.isConsumed) {
                                            cancelled = true
                                            break
                                        }
                                        change.consume()
                                    }
                                } finally {
                                    holdJob.cancel()
                                    if (holdActivated) {
                                        isHolding2x = false
                                        currentOnHold2xChanged(false)
                                    } else if (!cancelled) {
                                        latestOnSkipForward()
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isHolding2x) "2×" else "+10",
                        color = if (isHolding2x) AccentAmber else Color.White.copy(alpha = 0.92f),
                        fontSize = textBtnFont,
                        fontWeight = if (isHolding2x) FontWeight.Bold else FontWeight.SemiBold,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                // 6. [⚙] Minimal Settings Trigger
                Box(
                    modifier = Modifier
                        .size(btnSize)
                        .clip(CircleShape)
                        .clickable {
                            wakeBar()
                            onOpenSettings()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "播放器设置",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(((if (compactMode) 15f else 17f) * scale).dp)
                    )
                }

                // 7. [—] Collapse
                Box(
                    modifier = Modifier
                        .size(((if (compactMode) 22f else 25f) * scale).dp)
                        .clip(CircleShape)
                        .clickable {
                            wakeBar()
                            isCollapsed = true
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "收起进度条",
                        tint = Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(((if (compactMode) 15f else 17f) * scale).dp)
                    )
                }
            }
        }
    }
}
