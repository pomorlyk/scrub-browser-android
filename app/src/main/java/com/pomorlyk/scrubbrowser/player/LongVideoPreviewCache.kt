package com.pomorlyk.scrubbrowser.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Process
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Generates [frameCount] evenly-spaced timestamps across [0, durationMs] ordered
 * progressively (16 coarse anchors across 0%..100% first, then dense fill) so
 * immediate timeline-wide previews appear within <1 second on long local videos.
 */
fun buildProgressiveFrameTimestampsMs(
    durationMs: Long,
    frameCount: Int = 96
): List<Long> {
    if (durationMs <= 0L || frameCount <= 0) return emptyList()
    if (frameCount == 1) return listOf(0L)

    val allSlots = LongArray(frameCount) { idx ->
        val frac = idx.toDouble() / (frameCount - 1).toDouble()
        (frac * (durationMs - 1L).coerceAtLeast(0L).toDouble()).roundToLong()
            .coerceIn(0L, durationMs)
    }

    val order = buildSmartPrefetchOrder(
        totalItems = frameCount,
        priorityIndex = 0,
        anchorCount = minOf(16, frameCount)
    )
    return order.map { allSlots[it] }.distinct()
}

/**
 * Hardware-decoded keyframe preview ring for long local videos (>= 60 seconds).
 *
 * Extracts up to 96 scaled I-frames (480×270 RGB_565, ~24 MB RAM total, strictly
 * capped under 32 MB) via `MediaMetadataRetriever.getScaledFrameAtTime(..., OPTION_CLOSEST_SYNC)`
 * on a single low-priority background coroutine. Yields cleanly whenever active scrubbing
 * runs so ExoPlayer gets full hardware codec bandwidth.
 */
class LongVideoPreviewCache(context: Context) {

    companion object {
        const val MIN_DURATION_MS = 60_000L
        const val TARGET_FRAME_COUNT = 96
        private const val PREVIEW_MAX_WIDTH = 480
        private const val PREVIEW_MAX_HEIGHT = 270
        private const val MAX_CACHE_BYTES = 32 * 1024 * 1024 // ~32 MB RAM cap
        private const val DEFAULT_MAX_DISTANCE_MS = 15_000L
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val cacheLock = Any()
    private val frameMap = TreeMap<Long, Bitmap>()
    private var totalCacheBytes: Int = 0

    @Volatile
    private var released: Boolean = false

    @Volatile
    private var activeSourceKey: String? = null

    private val pausedForScrub = MutableStateFlow(false)
    private val _cachedFrameCount = MutableStateFlow(0)
    val cachedFrameCount: StateFlow<Int> = _cachedFrameCount.asStateFlow()

    private var extractJob: Job? = null

    fun pauseForActiveScrub(paused: Boolean) {
        pausedForScrub.value = paused
    }

    /**
     * Starts low-priority background keyframe extraction for local videos >= 60s.
     * Safe to call multiple times as duration becomes known; deduplicates per (url, duration).
     */
    fun startForLocalVideo(videoUrl: String, durationMs: Long) {
        if (released) return
        if (!CacheManager.isLocalUri(videoUrl) || durationMs < MIN_DURATION_MS) return

        val key = "$videoUrl#$durationMs"
        if (activeSourceKey == key && extractJob?.isActive == true) return

        activeSourceKey = key
        extractJob?.cancel()

        extractJob = scope.launch {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            } catch (_: Throwable) {
                // Ignore thread priority failure on JVM/restricted environments
            }

            val timestampsMs = buildProgressiveFrameTimestampsMs(durationMs, TARGET_FRAME_COUNT)
            if (timestampsMs.isEmpty()) return@launch

            val retriever = MediaMetadataRetriever()
            try {
                if (!bindRetrieverDataSource(retriever, videoUrl)) {
                    return@launch
                }

                for (timeMs in timestampsMs) {
                    if (!isActive || released) break
                    if (pausedForScrub.value) {
                        pausedForScrub.first { !it }
                    }
                    if (!isActive || released) break

                    val alreadyPresent = synchronized(cacheLock) {
                        frameMap.containsKey(timeMs) || totalCacheBytes >= MAX_CACHE_BYTES
                    }
                    if (alreadyPresent) continue

                    val rawFrame = try {
                        retriever.getScaledFrameAtTime(
                            timeMs * 1000L,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            PREVIEW_MAX_WIDTH,
                            PREVIEW_MAX_HEIGHT
                        )
                    } catch (_: Throwable) {
                        null
                    }

                    if (rawFrame != null) {
                        val compact = compactToRgb565(rawFrame)
                        storeFrame(timeMs, compact)
                    }

                    // Cooperative yield so MediaCodec / IO threads stay responsive
                    yield()
                }
            } catch (_: CancellationException) {
                // Expected on release/video switch
            } catch (_: Throwable) {
                // Never disrupt live playback if MediaMetadataRetriever rejects an exotic container
            } finally {
                try {
                    retriever.release()
                } catch (_: Throwable) {
                    // Ignore release errors
                }
            }
        }
    }

    /**
     * Stores an opportunistic live frame snapshot if memory budget permits.
     */
    fun putLiveSnapshot(timeMs: Long, bitmap: Bitmap) {
        if (released || bitmap.isRecycled || timeMs < 0L) return
        val compact = compactToRgb565(bitmap, recycleSource = false)
        storeFrame(timeMs, compact)
    }

    /**
     * Returns the nearest cached non-recycled preview Bitmap within [maxDistanceMs],
     * or `null` if no suitable frame is cached yet. Never returns a recycled or blank bitmap.
     */
    fun getNearestPreview(
        targetMs: Long,
        maxDistanceMs: Long = DEFAULT_MAX_DISTANCE_MS
    ): Bitmap? {
        if (released || targetMs < 0L) return null
        val limit = maxDistanceMs.coerceAtLeast(1_000L)

        synchronized(cacheLock) {
            if (released || frameMap.isEmpty()) return null

            val floor = frameMap.floorEntry(targetMs)
            val ceil = frameMap.ceilingEntry(targetMs)

            val bestEntry = when {
                floor == null -> ceil
                ceil == null -> floor
                abs(targetMs - floor.key) <= abs(ceil.key - targetMs) -> floor
                else -> ceil
            } ?: return null

            if (abs(bestEntry.key - targetMs) > limit) return null
            val bmp = bestEntry.value
            return if (!bmp.isRecycled) bmp else null
        }
    }

    fun release() {
        released = true
        extractJob?.cancel()
        extractJob = null
        scope.cancel()

        val bitmapsToRecycle = synchronized(cacheLock) {
            val snapshot = frameMap.values.toList()
            frameMap.clear()
            totalCacheBytes = 0
            _cachedFrameCount.value = 0
            snapshot
        }
        for (bmp in bitmapsToRecycle) {
            try {
                if (!bmp.isRecycled) {
                    bmp.recycle()
                }
            } catch (_: Throwable) {
                // Ignore recycle errors
            }
        }
    }

    private fun storeFrame(timeMs: Long, bitmap: Bitmap) {
        val bytes = bitmap.allocationByteCount.coerceAtLeast(bitmap.byteCount)
        synchronized(cacheLock) {
            if (released) {
                if (!bitmap.isRecycled) bitmap.recycle()
                return
            }
            if (totalCacheBytes + bytes > MAX_CACHE_BYTES) {
                if (!bitmap.isRecycled) bitmap.recycle()
                return
            }
            val existing = frameMap[timeMs]
            if (existing != null) {
                if (!bitmap.isRecycled) bitmap.recycle()
                return
            }
            frameMap[timeMs] = bitmap
            totalCacheBytes += bytes
            _cachedFrameCount.value = frameMap.size
        }
    }

    private fun compactToRgb565(source: Bitmap, recycleSource: Boolean = true): Bitmap {
        if (source.config == Bitmap.Config.RGB_565) return source
        return try {
            val copy = source.copy(Bitmap.Config.RGB_565, false)
            if (copy != null) {
                if (recycleSource && copy !== source && !source.isRecycled) {
                    source.recycle()
                }
                copy
            } else {
                source
            }
        } catch (_: Throwable) {
            source
        }
    }

    private fun bindRetrieverDataSource(retriever: MediaMetadataRetriever, url: String): Boolean {
        val trimmed = url.trim()
        return try {
            when {
                trimmed.startsWith("content://", ignoreCase = true) -> {
                    retriever.setDataSource(appContext, Uri.parse(trimmed))
                    true
                }

                trimmed.startsWith("file://", ignoreCase = true) -> {
                    val path = Uri.parse(trimmed).path
                    if (!path.isNullOrBlank()) {
                        retriever.setDataSource(path)
                    } else {
                        retriever.setDataSource(appContext, Uri.parse(trimmed))
                    }
                    true
                }

                trimmed.startsWith("/") -> {
                    retriever.setDataSource(trimmed)
                    true
                }

                else -> false
            }
        } catch (_: Throwable) {
            try {
                retriever.setDataSource(appContext, Uri.parse(trimmed))
                true
            } catch (_: Throwable) {
                false
            }
        }
    }
}
