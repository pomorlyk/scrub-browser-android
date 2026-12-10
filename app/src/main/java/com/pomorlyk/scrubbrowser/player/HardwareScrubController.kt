package com.pomorlyk.scrubbrowser.player

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import com.pomorlyk.scrubbrowser.data.BarPosition
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToLong

enum class GestureDecision {
    PENDING,
    HORIZONTAL,
    CANCELLED
}

/**
 * Pure JVM math helpers for high-tolerance horizontal scrubbing and
 * anti-clip floating progress bar positioning across foldable viewports.
 */
object ScrubMath {
    const val DEADZONE_DP = 18f
    const val HORIZONTAL_RATIO = 1.8f
    const val MIN_THUMB_REF_WIDTH_DP = 320f
    const val MAX_THUMB_REF_WIDTH_DP = 480f
    const val WIDE_SCREEN_BREAKPOINT_DP = 580f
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
 * Hardware-accelerated Media3 ExoPlayer scrubbing engine.
 *
 * - Never calls `player.pause()` while scrubbing (mutes audio instead) to keep hardware
 *   SurfaceView / MediaCodec pipelines warm with zero black frames.
 * - Uses continuous variable-rate playback (0.15x..8.0x) for forward slow/medium buffered
 *   screen drags to deliver native 60/120fps frames with zero seeks.
 * - Switches to hardware keyframe `SeekParameters.CLOSEST_SYNC` with single-in-flight
 *   seek coalescing for reverse drags, fast forward scrubs, and direct bar drags.
 * - Restores `SeekParameters.EXACT`, original speed/volume, and `playWhenReady` on release.
 */
@OptIn(UnstableApi::class)
class HardwareScrubController(
    private val player: ExoPlayer,
    private val onScrubState: (isScrubbing: Boolean, targetMs: Long, deltaMs: Long) -> Unit
) {
    companion object {
        private const val CONTINUOUS_MIN_ERR_MS = 50L
        private const val CONTINUOUS_MAX_ERR_MS = 12_000L
        private const val CONTINUOUS_MIN_RATE = 0.15f
        private const val CONTINUOUS_MAX_RATE = 8.0f
        private const val HOLD_DRIFT_SPEED = 0.05f
        private const val MAX_IN_FLIGHT_MS = 85L
        private const val MIN_SEEK_STEP_MS = 16L
        private const val EXACT_LANDING_THRESHOLD_MS = 120L
        private const val SPEED_UPDATE_EPSILON = 0.04f
    }

    var isScrubbing: Boolean = false
        private set

    private var wasPlaying: Boolean = false
    private var origSpeed: Float = 1.0f
    private var origVolume: Float = 1.0f

    private var scrubStartMs: Long = 0L
    private var currentTargetMs: Long = 0L
    private var lastTargetMs: Long = 0L
    private var lastUpdateRealtimeMs: Long = 0L
    private var smoothedFingerVelMsPerSec: Float = 0f

    private var inContinuousPlaybackMode: Boolean = false
    private var lastAppliedSpeed: Float = 1.0f

    private var seekInFlight: Boolean = false
    private var pendingSeekTargetMs: Long = C.TIME_UNSET
    private var lastSeekDispatchedMs: Long = C.TIME_UNSET
    private var lastSeekDispatchRealtimeMs: Long = 0L

    private val playerListener = object : Player.Listener {
        override fun onRenderedFirstFrame() {
            onSeekFrameSettled()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                onSeekFrameSettled()
            }
        }
    }

    init {
        player.addListener(playerListener)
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
        pendingSeekTargetMs = C.TIME_UNSET
        lastSeekDispatchedMs = C.TIME_UNSET
        lastSeekDispatchRealtimeMs = 0L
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
            (durationMs > 0L && bufferedPos >= durationMs - 500L)

        val canUseContinuousPlayback = !isBarDirectDrag &&
            wasPlaying &&
            player.playbackState == Player.STATE_READY &&
            errMs in CONTINUOUS_MIN_ERR_MS..CONTINUOUS_MAX_ERR_MS &&
            isBufferedAhead

        if (canUseContinuousPlayback) {
            inContinuousPlaybackMode = true
            seekInFlight = false
            pendingSeekTargetMs = C.TIME_UNSET

            val catchupRate = errMs.toFloat() / 260f
            val feedForwardRate = (smoothedFingerVelMsPerSec / 1000f).coerceAtLeast(0f) * 0.45f
            val desiredRate = (catchupRate + feedForwardRate)
                .coerceIn(CONTINUOUS_MIN_RATE, CONTINUOUS_MAX_RATE)

            applyPlaybackSpeedIfChanged(desiredRate)
            if (!player.playWhenReady) {
                player.playWhenReady = true
            }
            return
        }

        // Smooth micro-hold when finger momentarily pauses during continuous forward drag
        if (!isBarDirectDrag && wasPlaying && inContinuousPlaybackMode && errMs in -40L until CONTINUOUS_MIN_ERR_MS) {
            applyPlaybackSpeedIfChanged(CONTINUOUS_MIN_RATE)
            return
        }

        // Fast-forward / reverse / direct bar drag: hardware I-frame coalesced fast-seek
        inContinuousPlaybackMode = false
        player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
        if (wasPlaying) {
            // Keep decoder pipeline active at minimal crawl to prevent forward drift during backward seeks
            applyPlaybackSpeedIfChanged(HOLD_DRIFT_SPEED)
        }

        dispatchCoalescedSeek(clampedTarget, now)
    }

    fun endScrub() {
        if (!isScrubbing) return

        val finalTargetMs = currentTargetMs
        isScrubbing = false
        inContinuousPlaybackMode = false
        seekInFlight = false
        pendingSeekTargetMs = C.TIME_UNSET
        lastSeekDispatchedMs = C.TIME_UNSET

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
        if (isScrubbing) {
            isScrubbing = false
            player.setSeekParameters(SeekParameters.EXACT)
            player.setPlaybackSpeed(origSpeed)
            player.volume = origVolume
            player.playWhenReady = wasPlaying
        }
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
        pendingSeekTargetMs = C.TIME_UNSET
        lastSeekDispatchedMs = targetMs
        lastSeekDispatchRealtimeMs = nowMs
        player.seekTo(targetMs)
    }

    private fun onSeekFrameSettled() {
        if (!isScrubbing || inContinuousPlaybackMode) return
        seekInFlight = false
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
