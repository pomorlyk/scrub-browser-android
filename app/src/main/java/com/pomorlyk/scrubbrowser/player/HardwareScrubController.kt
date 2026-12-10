package com.pomorlyk.scrubbrowser.player

import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import com.pomorlyk.scrubbrowser.data.BarPosition
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToLong

enum class GestureDecision {
    PENDING,
    HORIZONTAL,
    CANCELLED
}

/**
 * Pure JVM math helpers for high-tolerance horizontal scrubbing,
 * high-velocity long-video seek coalescing, and anti-clip floating bar positioning.
 */
object ScrubMath {
    const val DEADZONE_DP = 18f
    const val HORIZONTAL_RATIO = 1.8f
    const val MIN_THUMB_REF_WIDTH_DP = 320f
    const val MAX_THUMB_REF_WIDTH_DP = 480f
    const val WIDE_SCREEN_BREAKPOINT_DP = 580f
    const val LONG_VIDEO_COALESCE_DURATION_MS = 180_000L
    const val FAST_SCRUB_VELOCITY_MS_PER_SEC = 15_000f
    const val ULTRA_FAST_SCRUB_VELOCITY_MS_PER_SEC = 45_000f
    const val FAST_SCRUB_GRID_MS = 2_000L
    const val ULTRA_FAST_SCRUB_GRID_MS = 4_000L
    const val BAR_DRAG_SLOP_DP = 6f
    private const val EDGE_MARGIN_DP = 8f

    /**
     * Classifies a pointer displacement into PENDING (within 18dp deadzone),
     * HORIZONTAL (strong horizontal intent, ignoring slight diagonal wobble),
     * or CANCELLED (vertical / steep diagonal gesture).
     */
    fun classifyGesture(dxDp: Float, dyDp: Float): GestureDecision {
        val absDx = abs(dxDp)
        val absDy = abs(dyDp)
        val distance = hypot(absDx, absDy)
        if (distance < DEADZONE_DP) {
            return GestureDecision.PENDING
        }
        return if (absDx >= DEADZONE_DP && absDx >= absDy * HORIZONTAL_RATIO) {
            GestureDecision.HORIZONTAL
        } else {
            GestureDecision.CANCELLED
        }
    }

    /**
     * Computes timeline delta (in ms) from horizontal finger movement only.
     * Caps thumb reference width to [320dp, 480dp] so unfolded large screens
     * (e.g. Samsung Galaxy Z Fold 8) feel identically responsive to cover screens.
     * Vertical finger wobble is intentionally ignored.
     */
    fun computeSwipeDeltaMs(
        dxDp: Float,
        viewportWidthDp: Float,
        durationMs: Long,
        secondsPerScreen: Int
    ): Long {
        if (durationMs <= 0L || !dxDp.isFinite() || !viewportWidthDp.isFinite()) {
            return 0L
        }
        val refWidthDp = viewportWidthDp.coerceIn(MIN_THUMB_REF_WIDTH_DP, MAX_THUMB_REF_WIDTH_DP)
        val safeSeconds = secondsPerScreen.coerceAtLeast(1)
        val rawDeltaMs = ((dxDp.toDouble() / refWidthDp.toDouble()) * safeSeconds * 1000.0).roundToLong()
        return rawDeltaMs.coerceIn(-durationMs, durationMs)
    }

    /**
     * Quantizes high-velocity scrub targets into uncached regions of long videos (> 3 min)
     * onto a 2000ms (or 4000ms at > 45s/s) keyframe/segment grid so ExoPlayer does not spawn
     * dozens of competing uncached HLS .ts / range downloads.
     * Returns exact clamped targetMs whenever slow, buffered, or short video.
     */
    fun coalesceFastScrubTargetMs(
        targetMs: Long,
        velocityMsPerSec: Float,
        isBufferedAtTarget: Boolean,
        durationMs: Long
    ): Long {
        val clamped = if (durationMs > 0L) {
            targetMs.coerceIn(0L, durationMs)
        } else {
            targetMs.coerceAtLeast(0L)
        }
        if (isBufferedAtTarget || durationMs <= LONG_VIDEO_COALESCE_DURATION_MS || !velocityMsPerSec.isFinite()) {
            return clamped
        }
        val absVel = abs(velocityMsPerSec)
        val gridMs = when {
            absVel > ULTRA_FAST_SCRUB_VELOCITY_MS_PER_SEC -> ULTRA_FAST_SCRUB_GRID_MS
            absVel > FAST_SCRUB_VELOCITY_MS_PER_SEC -> FAST_SCRUB_GRID_MS
            else -> return clamped
        }
        val quantized = ((clamped.toDouble() / gridMs.toDouble()).roundToLong() * gridMs)
        return quantized.coerceIn(0L, durationMs)
    }

    /**
     * Computes the Apple AVPlayer-style relative target position when dragging horizontally
     * along a progress track of width [trackWidthPx] starting from [startPositionMs].
     * Zero displacement (`dxPx == 0f`) always returns the exact clamped [startPositionMs]
     * (never jumps to the touch point).
     */
    fun computeRelativeBarTargetMs(
        startPositionMs: Long,
        dxPx: Float,
        trackWidthPx: Float,
        durationMs: Long
    ): Long {
        if (durationMs <= 0L) return 0L
        val safeStart = startPositionMs.coerceIn(0L, durationMs)
        if (!dxPx.isFinite() || !trackWidthPx.isFinite() || trackWidthPx <= 0f || dxPx == 0f) {
            return safeStart
        }
        val deltaMs = ((dxPx.toDouble() / trackWidthPx.toDouble()) * durationMs.toDouble()).roundToLong()
        return (safeStart + deltaMs).coerceIn(0L, durationMs)
    }

    /**
     * Clamps the floating bar's center coordinates (xPct, yPct in 0..100)
     * so neither horizontal nor vertical edges clip off-screen at any bar width or scale.
     */
    fun clampBarCenterPct(
        xPct: Float,
        yPct: Float,
        barWidthDp: Float,
        scale: Float,
        viewportWidthDp: Float
    ): BarPosition {
        val safeX = if (xPct.isFinite()) xPct else 50f
        val safeY = if (yPct.isFinite()) yPct else 86f
        val safeScale = if (scale.isFinite()) scale.coerceIn(0.5f, 2.0f) else 1.0f
        val safeViewportW = if (viewportWidthDp.isFinite()) viewportWidthDp.coerceAtLeast(1f) else 360f
        val effectiveWidthDp = (if (barWidthDp.isFinite()) barWidthDp else 340f).coerceAtLeast(1f) * safeScale

        val halfWidthPct = ((effectiveWidthDp * 0.5f + EDGE_MARGIN_DP) / safeViewportW) * 100f
        val clampedX = if (halfWidthPct >= 50f) {
            50f
        } else {
            safeX.coerceIn(halfWidthPct, 100f - halfWidthPct)
        }

        val yMarginPct = (8f * safeScale).coerceIn(8f, 16f)
        val clampedY = safeY.coerceIn(yMarginPct, 100f - yMarginPct)

        return BarPosition(xPct = clampedX, yPct = clampedY)
    }

    fun formatDurationMs(ms: Long): String {
        val totalSec = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSec / 3600L
        val minutes = (totalSec % 3600L) / 60L
        val seconds = totalSec % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDeltaMs(deltaMs: Long): String {
        val sign = if (deltaMs >= 0L) "+" else "-"
        val absSec = abs(deltaMs) / 1000L
        val mins = absSec / 60L
        val secs = absSec % 60L
        return if (mins > 0L) {
            String.format(Locale.US, "%s%dm %02ds", sign, mins, secs)
        } else {
            "$sign${secs}s"
        }
    }
}

/**
 * Hardware-accelerated Media3 ExoPlayer scrubbing engine (v2.0.0).
 *
 * - Uses `VideoFrameMetadataListener` to detect every real decoded MediaCodec output frame
 *   immediately (50–100fps cached/local keyframe scrubbing with zero artificial delay) while
 *   keeping a 550ms stall fallback so uncached long-video seeks are never cancelled prematurely.
 * - Never calls `player.pause()` while scrubbing (mutes audio instead) to keep SurfaceView warm.
 * - Uses continuous variable-rate hardware shuttle up to 16× (within 25s buffered ahead)
 *   for both screen drags and smooth forward bar drags.
 * - Coalesces high-velocity uncached long-video seeks onto a 2s/4s grid to prevent segment storming.
 */
@OptIn(UnstableApi::class)
class HardwareScrubController(
    private val player: ExoPlayer,
    private val isTargetLocallyAvailable: (Long) -> Boolean = { false },
    private val onScrubState: (isScrubbing: Boolean, targetMs: Long, deltaMs: Long) -> Unit
) {
    companion object {
        private const val CONTINUOUS_MIN_ERR_MS = 50L
        private const val CONTINUOUS_MAX_ERR_MS = 25_000L
        private const val CONTINUOUS_MIN_RATE = 0.15f
        private const val CONTINUOUS_MAX_RATE = 16.0f
        private const val HOLD_DRIFT_SPEED = 0.05f
        private const val MAX_IN_FLIGHT_MS = 550L
        private const val MIN_SEEK_STEP_MS = 16L
        private const val EXACT_LANDING_THRESHOLD_MS = 120L
        private const val SPEED_UPDATE_EPSILON = 0.04f
        private const val FRAME_MATCH_TOLERANCE_US = 15_000_000L
        private const val MIN_STALE_FRAME_FILTER_NS = 8_000_000L
    }

    @Volatile
    var isScrubbing: Boolean = false
        private set

    private val mainHandler = Handler(Looper.getMainLooper())
    private val frameSettledPosted = AtomicBoolean(false)

    private var wasPlaying: Boolean = false
    private var origSpeed: Float = 1.0f
    private var origVolume: Float = 1.0f

    private var scrubStartMs: Long = 0L
    private var currentTargetMs: Long = 0L
    private var lastTargetMs: Long = 0L
    private var lastUpdateRealtimeMs: Long = 0L
    private var smoothedFingerVelMsPerSec: Float = 0f

    @Volatile
    private var inContinuousPlaybackMode: Boolean = false
    private var lastAppliedSpeed: Float = 1.0f

    @Volatile
    private var seekInFlight: Boolean = false

    @Volatile
    private var seekDiscontinuitySeen: Boolean = false

    @Volatile
    private var inFlightTargetUs: Long = C.TIME_UNSET

    @Volatile
    private var seekDispatchedElapsedNs: Long = 0L

    private var pendingSeekTargetMs: Long = C.TIME_UNSET
    private var lastSeekDispatchedMs: Long = C.TIME_UNSET
    private var lastSeekDispatchRealtimeMs: Long = 0L

    private val frameSettledRunnable = Runnable {
        frameSettledPosted.set(false)
        onSeekFrameSettled()
    }

    private val videoFrameMetadataListener = VideoFrameMetadataListener {
            presentationTimeUs: Long,
            _: Long,
            _: Format,
            _: MediaFormat? ->
        if (!isScrubbing || inContinuousPlaybackMode || !seekInFlight) return@VideoFrameMetadataListener

        val targetUs = inFlightTargetUs
        val elapsedNs = SystemClock.elapsedRealtimeNanos() - seekDispatchedElapsedNs
        val isExpectedPostSeekFrame = seekDiscontinuitySeen ||
            (targetUs != C.TIME_UNSET && abs(presentationTimeUs - targetUs) <= FRAME_MATCH_TOLERANCE_US) ||
            elapsedNs >= MIN_STALE_FRAME_FILTER_NS

        if (isExpectedPostSeekFrame && frameSettledPosted.compareAndSet(false, true)) {
            mainHandler.post(frameSettledRunnable)
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (isScrubbing && seekInFlight && reason == Player.DISCONTINUITY_REASON_SEEK) {
                seekDiscontinuitySeen = true
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY && isScrubbing && seekInFlight && seekDiscontinuitySeen) {
                onSeekFrameSettled()
            }
        }
    }

    init {
        player.addListener(playerListener)
        player.setVideoFrameMetadataListener(videoFrameMetadataListener)
    }

    fun beginScrub(initialMs: Long? = null) {
        if (isScrubbing) return

        val durationMs = validDurationMs()
        val rawStart = initialMs ?: player.currentPosition
        val startPos = clampToDuration(rawStart, durationMs)

        wasPlaying = player.playWhenReady
        origSpeed = player.playbackParameters.speed.takeIf { it > 0f } ?: 1.0f
        origVolume = player.volume
        lastAppliedSpeed = origSpeed

        scrubStartMs = startPos
        currentTargetMs = startPos
        lastTargetMs = startPos
        lastUpdateRealtimeMs = SystemClock.elapsedRealtime()
        smoothedFingerVelMsPerSec = 0f

        inContinuousPlaybackMode = false
        seekInFlight = false
        seekDiscontinuitySeen = false
        inFlightTargetUs = C.TIME_UNSET
        pendingSeekTargetMs = C.TIME_UNSET
        lastSeekDispatchedMs = C.TIME_UNSET
        lastSeekDispatchRealtimeMs = 0L
        frameSettledPosted.set(false)
        isScrubbing = true

        // Mute audio while scrubbing; never pause so hardware MediaCodec stays warm
        player.volume = 0f
        onScrubState(true, startPos, 0L)
    }

    fun updateScrub(targetMs: Long, isBarDirectDrag: Boolean = false) {
        if (!isScrubbing) {
            beginScrub(targetMs)
        }

        val durationMs = validDurationMs()
        val clampedTarget = clampToDuration(targetMs, durationMs)
        val now = SystemClock.elapsedRealtime()
        val dtMs = (now - lastUpdateRealtimeMs).coerceAtLeast(1L)

        val instVelMsPerSec = ((clampedTarget - lastTargetMs).toFloat() / dtMs.toFloat()) * 1000f
        smoothedFingerVelMsPerSec = (smoothedFingerVelMsPerSec * 0.65f) + (instVelMsPerSec * 0.35f)

        currentTargetMs = clampedTarget
        lastTargetMs = clampedTarget
        lastUpdateRealtimeMs = now

        onScrubState(true, clampedTarget, clampedTarget - scrubStartMs)

        val actualPos = player.currentPosition.coerceAtLeast(0L)
        val errMs = clampedTarget - actualPos
        val bufferedPos = player.bufferedPosition
        val isBufferedAhead = bufferedPos >= clampedTarget + 400L ||
            (durationMs > 0L && bufferedPos >= durationMs - 500L) ||
            isTargetLocallyAvailable(clampedTarget)

        // Allow continuous 0.15x..16x hardware playback for BOTH screen drags and smooth forward bar drags
        val isSmoothBarForwardDrag = !isBarDirectDrag ||
            (smoothedFingerVelMsPerSec >= 0f && abs(errMs) <= CONTINUOUS_MAX_ERR_MS)

        val canUseContinuousPlayback = isSmoothBarForwardDrag &&
            wasPlaying &&
            player.playbackState == Player.STATE_READY &&
            errMs in CONTINUOUS_MIN_ERR_MS..CONTINUOUS_MAX_ERR_MS &&
            isBufferedAhead

        if (canUseContinuousPlayback) {
            inContinuousPlaybackMode = true
            seekInFlight = false
            seekDiscontinuitySeen = false
            inFlightTargetUs = C.TIME_UNSET
            pendingSeekTargetMs = C.TIME_UNSET

            val catchupRate = errMs.toFloat() / 240f
            val feedForwardRate = (smoothedFingerVelMsPerSec / 1000f).coerceAtLeast(0f) * 0.55f
            val desiredRate = (catchupRate + feedForwardRate)
                .coerceIn(CONTINUOUS_MIN_RATE, CONTINUOUS_MAX_RATE)

            applyPlaybackSpeedIfChanged(desiredRate)
            if (!player.playWhenReady) {
                player.playWhenReady = true
            }
            return
        }

        // Smooth micro-hold when finger momentarily pauses during continuous forward drag
        if (wasPlaying && inContinuousPlaybackMode && errMs in -40L until CONTINUOUS_MIN_ERR_MS) {
            applyPlaybackSpeedIfChanged(CONTINUOUS_MIN_RATE)
            return
        }

        // Fast-forward / reverse / direct jump: hardware I-frame coalesced fast-seek
        inContinuousPlaybackMode = false
        player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        if (wasPlaying) {
            applyPlaybackSpeedIfChanged(HOLD_DRIFT_SPEED)
        }

        val isBufferedAtTarget = (clampedTarget in actualPos..bufferedPos) ||
            isTargetLocallyAvailable(clampedTarget)
        val coalescedSeekTargetMs = ScrubMath.coalesceFastScrubTargetMs(
            targetMs = clampedTarget,
            velocityMsPerSec = smoothedFingerVelMsPerSec,
            isBufferedAtTarget = isBufferedAtTarget,
            durationMs = durationMs
        )

        dispatchCoalescedSeek(coalescedSeekTargetMs, now)
    }

    fun endScrub() {
        if (!isScrubbing) return

        val finalTargetMs = currentTargetMs
        isScrubbing = false
        inContinuousPlaybackMode = false
        seekInFlight = false
        seekDiscontinuitySeen = false
        inFlightTargetUs = C.TIME_UNSET
        pendingSeekTargetMs = C.TIME_UNSET
        lastSeekDispatchedMs = C.TIME_UNSET
        frameSettledPosted.set(false)
        mainHandler.removeCallbacks(frameSettledRunnable)

        player.setSeekParameters(SeekParameters.EXACT)
        if (abs(player.currentPosition - finalTargetMs) > EXACT_LANDING_THRESHOLD_MS) {
            player.seekTo(finalTargetMs)
        }

        player.setPlaybackSpeed(origSpeed)
        lastAppliedSpeed = origSpeed
        player.volume = origVolume
        player.playWhenReady = wasPlaying

        onScrubState(false, finalTargetMs, 0L)
    }

    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        frameSettledPosted.set(false)
        if (isScrubbing) {
            isScrubbing = false
            seekInFlight = false
            player.setSeekParameters(SeekParameters.EXACT)
            player.setPlaybackSpeed(origSpeed)
            player.volume = origVolume
            player.playWhenReady = wasPlaying
        }
        player.clearVideoFrameMetadataListener(videoFrameMetadataListener)
        player.removeListener(playerListener)
    }

    private fun dispatchCoalescedSeek(targetMs: Long, nowMs: Long) {
        if (lastSeekDispatchedMs != C.TIME_UNSET && abs(targetMs - lastSeekDispatchedMs) < MIN_SEEK_STEP_MS) {
            return
        }

        if (seekInFlight && (nowMs - lastSeekDispatchRealtimeMs) < MAX_IN_FLIGHT_MS) {
            pendingSeekTargetMs = targetMs
            return
        }

        executeFastSeek(targetMs, nowMs)
    }

    private fun executeFastSeek(targetMs: Long, nowMs: Long) {
        seekInFlight = true
        seekDiscontinuitySeen = false
        inFlightTargetUs = targetMs * 1000L
        seekDispatchedElapsedNs = SystemClock.elapsedRealtimeNanos()
        pendingSeekTargetMs = C.TIME_UNSET
        lastSeekDispatchedMs = targetMs
        lastSeekDispatchRealtimeMs = nowMs
        player.seekTo(targetMs)
    }

    private fun onSeekFrameSettled() {
        if (!isScrubbing || inContinuousPlaybackMode) return
        seekInFlight = false
        seekDiscontinuitySeen = false
        val pending = pendingSeekTargetMs
        if (pending != C.TIME_UNSET) {
            pendingSeekTargetMs = C.TIME_UNSET
            if (lastSeekDispatchedMs == C.TIME_UNSET || abs(pending - lastSeekDispatchedMs) >= MIN_SEEK_STEP_MS) {
                executeFastSeek(pending, SystemClock.elapsedRealtime())
            }
        }
    }

    private fun applyPlaybackSpeedIfChanged(speed: Float) {
        if (abs(speed - lastAppliedSpeed) >= SPEED_UPDATE_EPSILON) {
            player.setPlaybackSpeed(speed)
            lastAppliedSpeed = speed
        }
    }

    private fun validDurationMs(): Long {
        val dur = player.duration
        return if (dur != C.TIME_UNSET && dur > 0L) dur else 0L
    }

    private fun clampToDuration(targetMs: Long, durationMs: Long): Long {
        return if (durationMs > 0L) {
            targetMs.coerceIn(0L, durationMs)
        } else {
            targetMs.coerceAtLeast(0L)
        }
    }
}
