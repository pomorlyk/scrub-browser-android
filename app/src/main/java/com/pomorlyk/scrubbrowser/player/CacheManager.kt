package com.pomorlyk.scrubbrowser.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.pomorlyk.scrubbrowser.data.AppSettings
import com.pomorlyk.scrubbrowser.data.SniffedVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InterruptedIOException
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
object CacheManager {

    private const val CACHE_DIR_NAME = "video_cache"
    private const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 15; SM-F966B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val LOCAL_SCHEMES = setOf("content", "file", "asset", "android.resource", "rawresource")

    @Volatile
    private var simpleCache: SimpleCache? = null

    private var databaseProvider: StandaloneDatabaseProvider? = null

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    @Synchronized
    fun getCache(context: Context, maxCacheMb: Int = 4096): SimpleCache {
        simpleCache?.let { return it }
        val appContext = context.applicationContext
        val cacheDir = File(appContext.cacheDir, CACHE_DIR_NAME)
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }
        val dbProvider = databaseProvider ?: StandaloneDatabaseProvider(appContext).also {
            databaseProvider = it
        }
        val maxBytes = maxCacheMb.coerceAtLeast(128).toLong() * 1024L * 1024L
        val evictor = LeastRecentlyUsedCacheEvictor(maxBytes)
        return SimpleCache(cacheDir, evictor, dbProvider).also {
            simpleCache = it
        }
    }

    fun isLocalUri(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("/")) return true
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx <= 0) return false
        val scheme = trimmed.substring(0, colonIdx).lowercase()
        return scheme in LOCAL_SCHEMES
    }

    fun sanitizeHeaders(headers: Map<String, String>): Pair<String, Map<String, String>> {
        var userAgent = DEFAULT_USER_AGENT
        val clean = LinkedHashMap<String, String>()
        for ((rawKey, rawValue) in headers) {
            val key = rawKey.trim()
            val value = rawValue.trim()
            if (key.isEmpty() || value.isEmpty()) continue
            if (key.equals("User-Agent", ignoreCase = true)) {
                userAgent = value
            }
            clean[key] = value
        }
        if (clean.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
            clean["User-Agent"] = userAgent
        }
        return userAgent to clean
    }

    fun buildOkHttpDataSourceFactory(headers: Map<String, String>): OkHttpDataSource.Factory {
        val (userAgent, cleanHeaders) = sanitizeHeaders(headers)
        return OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(userAgent)
            .setDefaultRequestProperties(cleanHeaders)
    }

    fun buildCacheDataSourceFactory(
        context: Context,
        headers: Map<String, String>,
        maxCacheMb: Int = 4096
    ): CacheDataSource.Factory {
        val appContext = context.applicationContext
        val cache = getCache(appContext, maxCacheMb)
        val okHttpFactory = buildOkHttpDataSourceFactory(headers)
        val upstreamFactory = DefaultDataSource.Factory(appContext, okHttpFactory)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun buildPlaybackDataSourceFactory(
        context: Context,
        video: SniffedVideo,
        maxCacheMb: Int = 4096
    ): DataSource.Factory {
        val appContext = context.applicationContext
        return if (isLocalUri(video.url)) {
            DefaultDataSource.Factory(appContext)
        } else {
            buildCacheDataSourceFactory(appContext, video.headers, maxCacheMb)
        }
    }

    fun getCacheSizeBytes(context: Context, maxCacheMb: Int = 4096): Long {
        return try {
            getCache(context, maxCacheMb).cacheSpace
        } catch (_: Throwable) {
            0L
        }
    }

    @Synchronized
    fun clearCache(context: Context, maxCacheMb: Int = 4096) {
        try {
            val cache = getCache(context, maxCacheMb)
            val keys = cache.keys.toList()
            for (key in keys) {
                try {
                    cache.removeResource(key)
                } catch (_: Throwable) {
                    // Best-effort removal for individual locked spans
                }
            }
        } catch (_: Throwable) {
            // Ignore cache cleanup errors
        }
    }
}

data class HlsVariant(
    val url: String,
    val bandwidth: Long,
    val resolution: String? = null,
    val codecs: String? = null
)

data class HlsMediaSegment(
    val url: String,
    val durationSec: Double,
    val byteRangeLength: Long? = null,
    val byteRangeOffset: Long? = null
)

sealed class HlsPlaylistResult {
    data class Master(
        val variants: List<HlsVariant>,
        val bestVariant: HlsVariant?
    ) : HlsPlaylistResult()

    data class Media(
        val segments: List<HlsMediaSegment>,
        val initSegmentUrls: List<String> = emptyList(),
        val totalDurationSec: Double = segments.sumOf { it.durationSec }
    ) : HlsPlaylistResult()
}

/**
 * Pure JVM HLS (.m3u8) playlist parser supporting master variant selection
 * and media segment URI resolution (relative, root-relative, scheme-relative, absolute).
 */
object HlsPlaylistParser {

    private val BANDWIDTH_REGEX = Regex("""(?:^|,)BANDWIDTH=(\d+)""")
    private val AVG_BANDWIDTH_REGEX = Regex("""(?:^|,)AVERAGE-BANDWIDTH=(\d+)""")
    private val RESOLUTION_REGEX = Regex("""(?:^|,)RESOLUTION=([0-9]+x[0-9]+)""")
    private val CODECS_REGEX = Regex("""(?:^|,)CODECS="([^"]+)"""")
    private val MAP_URI_REGEX = Regex("""URI="([^"]+)"""")

    fun isMasterPlaylist(playlistText: String): Boolean {
        return playlistText.lineSequence().any { it.trim().startsWith("#EXT-X-STREAM-INF:") }
    }

    fun resolveUrl(baseUrl: String, reference: String): String {
        val ref = reference.trim()
        if (ref.isEmpty()) return baseUrl.trim()
        val lower = ref.lowercase()
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return ref
        }

        val cleanBase = baseUrl.trim()
        if (ref.startsWith("//")) {
            val scheme = cleanBase.substringBefore("://", missingDelimiterValue = "https")
            return "$scheme:$ref"
        }

        val encodedRef = ref.replace(" ", "%20")
        return try {
            URI(cleanBase).resolve(encodedRef).toString()
        } catch (_: Throwable) {
            fallbackResolve(cleanBase, encodedRef)
        }
    }

    private fun fallbackResolve(baseUrl: String, ref: String): String {
        val withoutQuery = baseUrl.substringBefore('#').substringBefore('?')
        if (ref.startsWith("/")) {
            val schemeEnd = withoutQuery.indexOf("://")
            if (schemeEnd > 0) {
                val hostEnd = withoutQuery.indexOf('/', schemeEnd + 3)
                val origin = if (hostEnd > 0) withoutQuery.substring(0, hostEnd) else withoutQuery
                return origin + ref
            }
        }
        val lastSlash = withoutQuery.lastIndexOf('/')
        val dir = if (lastSlash >= 0) withoutQuery.substring(0, lastSlash + 1) else "$withoutQuery/"
        return dir + ref
    }

    fun parseMasterVariants(playlistText: String, baseUrl: String): List<HlsVariant> {
        val variants = mutableListOf<HlsVariant>()
        val lines = playlistText.lines()
        var pendingAttrLine: String? = null

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                pendingAttrLine = line.removePrefix("#EXT-X-STREAM-INF:")
                continue
            }
            if (line.startsWith("#")) continue

            val attrs = pendingAttrLine
            if (attrs != null) {
                val bandwidth = BANDWIDTH_REGEX.find(attrs)?.groupValues?.get(1)?.toLongOrNull()
                    ?: AVG_BANDWIDTH_REGEX.find(attrs)?.groupValues?.get(1)?.toLongOrNull()
                    ?: 0L
                val resolution = RESOLUTION_REGEX.find(attrs)?.groupValues?.get(1)
                val codecs = CODECS_REGEX.find(attrs)?.groupValues?.get(1)
                variants += HlsVariant(
                    url = resolveUrl(baseUrl, line),
                    bandwidth = bandwidth,
                    resolution = resolution,
                    codecs = codecs
                )
                pendingAttrLine = null
            }
        }
        return variants
    }

    fun selectHighestBandwidthVariant(playlistText: String, baseUrl: String): HlsVariant? {
        return parseMasterVariants(playlistText, baseUrl).maxByOrNull { it.bandwidth }
    }

    fun parseInitSegments(playlistText: String, baseUrl: String): List<String> {
        val result = LinkedHashSet<String>()
        for (rawLine in playlistText.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("#EXT-X-MAP:")) {
                val uri = MAP_URI_REGEX.find(line)?.groupValues?.get(1)
                if (!uri.isNullOrBlank()) {
                    result += resolveUrl(baseUrl, uri)
                }
            }
        }
        return result.toList()
    }

    fun parseMediaSegments(playlistText: String, baseUrl: String): List<HlsMediaSegment> {
        val segments = mutableListOf<HlsMediaSegment>()
        val isMaster = isMasterPlaylist(playlistText)
        var pendingDuration = 0.0
        var hasPendingInf = false
        var pendingRangeLen: Long? = null
        var pendingRangeOffset: Long? = null
        var lastByteRangeEnd = 0L

        for (rawLine in playlistText.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTINF:") -> {
                    val value = line.removePrefix("#EXTINF:").substringBefore(',').trim()
                    pendingDuration = value.toDoubleOrNull() ?: 0.0
                    hasPendingInf = true
                }

                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val rangeStr = line.removePrefix("#EXT-X-BYTERANGE:").trim()
                    val parts = rangeStr.split('@')
                    val len = parts.getOrNull(0)?.toLongOrNull()
                    val offset = parts.getOrNull(1)?.toLongOrNull() ?: lastByteRangeEnd
                    if (len != null && len > 0L) {
                        pendingRangeLen = len
                        pendingRangeOffset = offset
                        lastByteRangeEnd = offset + len
                    }
                }

                line.startsWith("#") -> {
                    // Other tags ignored
                }

                else -> {
                    if (hasPendingInf || !isMaster) {
                        segments += HlsMediaSegment(
                            url = resolveUrl(baseUrl, line),
                            durationSec = pendingDuration,
                            byteRangeLength = pendingRangeLen,
                            byteRangeOffset = pendingRangeOffset
                        )
                        pendingDuration = 0.0
                        hasPendingInf = false
                        pendingRangeLen = null
                        pendingRangeOffset = null
                    }
                }
            }
        }
        return segments
    }

    fun parse(playlistText: String, baseUrl: String): HlsPlaylistResult {
        return if (isMasterPlaylist(playlistText)) {
            val variants = parseMasterVariants(playlistText, baseUrl)
            HlsPlaylistResult.Master(
                variants = variants,
                bestVariant = variants.maxByOrNull { it.bandwidth }
            )
        } else {
            val segments = parseMediaSegments(playlistText, baseUrl)
            val initSegments = parseInitSegments(playlistText, baseUrl)
            HlsPlaylistResult.Media(
                segments = segments,
                initSegmentUrls = initSegments
            )
        }
    }
}

/**
 * Pure JVM 3-phase smart prefetch order builder for long videos (HLS segments or MP4 chunks):
 * - Phase 0 (Coarse Timeline Anchors): `anchorCount` evenly-spaced indices spanning `0..totalItems-1`.
 * - Phase 1 (Dynamic Rolling Window): `[priorityIndex - 6 .. priorityIndex + 45]` around the user
 *   (prioritizing `priorityIndex` forward first, then immediate backward neighbors).
 * - Phase 2 (Full-Video Fill): all remaining indices from `windowEnd + 1` forward, wrapping around to `0`.
 *
 * Guarantees exact length `totalItems` with zero duplicates.
 */
fun buildSmartPrefetchOrder(
    totalItems: Int,
    priorityIndex: Int,
    anchorCount: Int = 16
): List<Int> {
    if (totalItems <= 0) return emptyList()
    if (totalItems == 1) return listOf(0)

    val safePriority = priorityIndex.coerceIn(0, totalItems - 1)
    val result = ArrayList<Int>(totalItems)
    val seen = BooleanArray(totalItems)

    fun addUnique(index: Int) {
        if (index in 0 until totalItems && !seen[index]) {
            seen[index] = true
            result.add(index)
        }
    }

    // Phase 0: Coarse timeline anchors evenly distributed across 0%..100%
    val effectiveAnchors = anchorCount.coerceIn(0, totalItems)
    if (effectiveAnchors == 1) {
        addUnique(0)
    } else if (effectiveAnchors > 1) {
        val last = totalItems - 1
        for (k in 0 until effectiveAnchors) {
            val idx = ((k.toDouble() * last.toDouble()) / (effectiveAnchors - 1).toDouble())
                .roundToInt()
                .coerceIn(0, last)
            addUnique(idx)
        }
    }

    // Phase 1: Dynamic rolling window around user [priorityIndex - 6 .. priorityIndex + 45]
    val windowStart = (safePriority - 6).coerceAtLeast(0)
    val windowEnd = (safePriority + 45).coerceAtMost(totalItems - 1)
    for (i in safePriority..windowEnd) {
        addUnique(i)
    }
    for (i in (safePriority - 1) downTo windowStart) {
        addUnique(i)
    }

    // Phase 2: Full-video fill for all remaining segments/chunks
    for (i in (windowEnd + 1) until totalItems) {
        addUnique(i)
    }
    for (i in 0 until windowStart) {
        addUnique(i)
    }

    return result
}

@OptIn(UnstableApi::class)
class AggressivePrefetchManager(
    context: Context,
    private val settingsProvider: () -> AppSettings
) {
    companion object {
        private const val WORKER_COUNT = 4
        private const val MP4_CHUNK_BYTES = 2L * 1024L * 1024L // 2 MB chunks
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private const val LONG_HLS_SEGMENT_THRESHOLD = 30
        private const val LONG_MP4_BYTES_THRESHOLD = 40L * 1024L * 1024L // 40 MB
        private const val COARSE_ANCHOR_COUNT = 16
        private const val RECENTER_JUMP_THRESHOLD = 0.05f
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _prefetchProgress = MutableStateFlow(0f)
    val prefetchProgress: StateFlow<Float> = _prefetchProgress.asStateFlow()

    private val _isPrefetching = MutableStateFlow(false)
    val isPrefetching: StateFlow<Boolean> = _isPrefetching.asStateFlow()

    private val scrubPaused = MutableStateFlow(false)

    @Volatile
    private var priorityFraction: Float = 0f

    @Volatile
    private var lastRecenterFraction: Float = -1f

    private var activeJob: Job? = null
    private val activeWritersLock = Any()
    private val activeWriters = LinkedHashMap<CacheWriter, Int>()
    private val recenterEpoch = AtomicInteger(0)

    fun setPriorityPosition(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        priorityFraction = clamped
        val prev = lastRecenterFraction
        if (prev < 0f || abs(clamped - prev) > RECENTER_JUMP_THRESHOLD) {
            lastRecenterFraction = clamped
            recenterEpoch.incrementAndGet()
            if (!scrubPaused.value && prev >= 0f) {
                cancelStaleWritersOutsideWindow(clamped)
            }
        }
    }

    fun pauseForActiveScrub(paused: Boolean) {
        val previous = scrubPaused.value
        scrubPaused.value = paused
        if (paused && !previous) {
            cancelActiveWriters()
        }
    }

    fun getCacheSizeBytes(): Long {
        return CacheManager.getCacheSizeBytes(appContext, settingsProvider().maxCacheMb)
    }

    fun clearCache() {
        stop()
        CacheManager.clearCache(appContext, settingsProvider().maxCacheMb)
        _prefetchProgress.value = 0f
    }

    fun isPrefetchAllowed(settings: AppSettings = settingsProvider()): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> settings.wifiFullPrefetch

            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> settings.cellularPrefetch
            else -> false
        }
    }

    fun start(video: SniffedVideo) {
        stop()
        if (CacheManager.isLocalUri(video.url)) {
            _prefetchProgress.value = 1f
            _isPrefetching.value = false
            return
        }
        val settings = settingsProvider()
        if (!isPrefetchAllowed(settings)) {
            _isPrefetching.value = false
            return
        }

        _prefetchProgress.value = 0f
        _isPrefetching.value = true
        lastRecenterFraction = priorityFraction

        activeJob = scope.launch {
            try {
                if (looksLikeHls(video)) {
                    prefetchHls(video, settings.maxCacheMb)
                } else {
                    prefetchProgressive(video, settings.maxCacheMb)
                }
            } catch (_: CancellationException) {
                // Expected on stop/release
            } catch (_: Throwable) {
                // Best-effort prefetch; never disrupt playback
            } finally {
                _isPrefetching.value = false
            }
        }
    }

    fun stop() {
        cancelActiveWriters()
        activeJob?.cancel()
        activeJob = null
        _isPrefetching.value = false
    }

    fun release() {
        stop()
        scope.cancel()
    }

    @Volatile
    private var currentTotalItems: Int = 0

    private fun cancelActiveWriters() {
        val snapshot = synchronized(activeWritersLock) { activeWriters.keys.toList() }
        for (writer in snapshot) {
            try {
                writer.cancel()
            } catch (_: Throwable) {
                // Ignore writer cancellation races
            }
        }
    }

    private fun cancelStaleWritersOutsideWindow(newFraction: Float) {
        val total = currentTotalItems
        if (total <= 1) return
        val newPriorityIdx = (newFraction * total).toInt().coerceIn(0, total - 1)
        val winStart = (newPriorityIdx - 6).coerceAtLeast(0)
        val winEnd = (newPriorityIdx + 45).coerceAtMost(total - 1)
        val stale = synchronized(activeWritersLock) {
            activeWriters.entries
                .filter { (_, idx) -> idx >= 0 && idx !in winStart..winEnd }
                .map { it.key }
        }
        for (writer in stale) {
            try {
                writer.cancel()
            } catch (_: Throwable) {
                // Ignore cancellation race
            }
        }
    }

    private fun looksLikeHls(video: SniffedVideo): Boolean {
        val pathOnly = video.url.substringBefore('#').substringBefore('?').lowercase()
        val mime = video.mimeHint.lowercase()
        return pathOnly.endsWith(".m3u8") ||
            pathOnly.contains(".m3u8/") ||
            mime.contains("mpegurl") ||
            mime.contains("hls")
    }

    private fun fetchText(url: String, headers: Map<String, String>): String? {
        val (_, cleanHeaders) = CacheManager.sanitizeHeaders(headers)
        val reqBuilder = Request.Builder().url(url).get()
        for ((k, v) in cleanHeaders) {
            reqBuilder.header(k, v)
        }
        return try {
            CacheManager.okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun probeContentLength(url: String, headers: Map<String, String>): Long {
        val (_, cleanHeaders) = CacheManager.sanitizeHeaders(headers)

        // 1. Try lightweight HEAD request
        try {
            val headBuilder = Request.Builder().url(url).head()
            for ((k, v) in cleanHeaders) {
                headBuilder.header(k, v)
            }
            CacheManager.okHttpClient.newCall(headBuilder.build()).execute().use { resp ->
                if (resp.isSuccessful) {
                    val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    if (len > 0L) return len
                }
            }
        } catch (_: Throwable) {
            // Fall through to 1-byte Range probe
        }

        // 2. Fallback: Range: bytes=0-0 probe to parse Content-Range total size
        try {
            val rangeBuilder = Request.Builder()
                .url(url)
                .get()
                .header("Range", "bytes=0-0")
            for ((k, v) in cleanHeaders) {
                if (!k.equals("Range", ignoreCase = true)) {
                    rangeBuilder.header(k, v)
                }
            }
            CacheManager.okHttpClient.newCall(rangeBuilder.build()).execute().use { resp ->
                val contentRange = resp.header("Content-Range")
                if (!contentRange.isNullOrBlank()) {
                    val total = contentRange.substringAfter('/').trim().toLongOrNull()
                    if (total != null && total > 0L) return total
                }
                val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                if (resp.code == 200 && contentLength > 0L) return contentLength
            }
        } catch (_: Throwable) {
            // Ignore probe failure
        }

        return -1L
    }

    private suspend fun prefetchHls(video: SniffedVideo, maxCacheMb: Int) {
        val initialText = fetchText(video.url, video.headers) ?: return
        var mediaUrl = video.url
        var parsed = HlsPlaylistParser.parse(initialText, mediaUrl)

        if (parsed is HlsPlaylistResult.Master) {
            val best = parsed.bestVariant ?: return
            mediaUrl = best.url
            val variantText = fetchText(mediaUrl, video.headers) ?: return
            parsed = HlsPlaylistParser.parse(variantText, mediaUrl)
        }

        val media = parsed as? HlsPlaylistResult.Media ?: return
        val initSpecs = media.initSegmentUrls.map { DataSpec.Builder().setUri(it).build() }
        val mediaSpecs = media.segments.map { seg ->
            val builder = DataSpec.Builder().setUri(seg.url)
            val rangeLen = seg.byteRangeLength
            val rangeOff = seg.byteRangeOffset
            if (rangeLen != null && rangeOff != null) {
                builder.setPosition(rangeOff).setLength(rangeLen)
            }
            builder.build()
        }

        if (initSpecs.isEmpty() && mediaSpecs.isEmpty()) return

        val anchorCount = if (mediaSpecs.size > LONG_HLS_SEGMENT_THRESHOLD) COARSE_ANCHOR_COUNT else 0
        runSmartPrefetchPool(
            initSpecs = initSpecs,
            mediaSpecs = mediaSpecs,
            headers = video.headers,
            maxCacheMb = maxCacheMb,
            anchorCount = anchorCount
        )
    }

    private suspend fun prefetchProgressive(video: SniffedVideo, maxCacheMb: Int) {
        val totalBytes = probeContentLength(video.url, video.headers)
        val maxAllowedBytes = (maxCacheMb.toLong() * 1024L * 1024L * 85L) / 100L

        if (totalBytes <= 0L) {
            val spec = DataSpec.Builder().setUri(video.url).build()
            runSmartPrefetchPool(
                initSpecs = emptyList(),
                mediaSpecs = listOf(spec),
                headers = video.headers,
                maxCacheMb = maxCacheMb,
                anchorCount = 0
            )
            return
        }

        val bytesToCache = totalBytes.coerceAtMost(maxAllowedBytes)
        val specs = mutableListOf<DataSpec>()
        var offset = 0L
        while (offset < bytesToCache) {
            val chunkLen = minOf(MP4_CHUNK_BYTES, bytesToCache - offset)
            specs += DataSpec.Builder()
                .setUri(video.url)
                .setPosition(offset)
                .setLength(chunkLen)
                .build()
            offset += chunkLen
        }

        if (specs.isEmpty()) return
        val anchorCount = if (totalBytes > LONG_MP4_BYTES_THRESHOLD && specs.size > 1) {
            COARSE_ANCHOR_COUNT
        } else {
            0
        }
        runSmartPrefetchPool(
            initSpecs = emptyList(),
            mediaSpecs = specs,
            headers = video.headers,
            maxCacheMb = maxCacheMb,
            anchorCount = anchorCount
        )
    }

    private suspend fun runSmartPrefetchPool(
        initSpecs: List<DataSpec>,
        mediaSpecs: List<DataSpec>,
        headers: Map<String, String>,
        maxCacheMb: Int,
        anchorCount: Int
    ) = coroutineScope {
        val cache = CacheManager.getCache(appContext, maxCacheMb)
        val factory = CacheManager.buildCacheDataSourceFactory(appContext, headers, maxCacheMb)

        // Phase 0a: Cache HLS init segments (#EXT-X-MAP) first so fMP4 jumps decode immediately
        val initBuffer = ByteArray(COPY_BUFFER_BYTES)
        for (initSpec in initSpecs) {
            if (!isActive || !isPrefetchAllowed()) return@coroutineScope
            if (scrubPaused.value) {
                scrubPaused.first { !it }
            }
            if (isSpecFullyCached(cache, initSpec)) continue
            val writer = CacheWriter(factory.createDataSourceForDownloading(), initSpec, initBuffer, null)
            synchronized(activeWritersLock) { activeWriters[writer] = -1 }
            try {
                if (!scrubPaused.value) {
                    writer.cache()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Best effort; proceed to media segments
            } finally {
                synchronized(activeWritersLock) { activeWriters.remove(writer) }
            }
        }

        val total = mediaSpecs.size
        currentTotalItems = total
        if (total == 0) {
            _prefetchProgress.value = 1f
            return@coroutineScope
        }

        // State per item: 0 = pending, 1 = in-flight, 2 = done, 3 = failed
        val itemStates = IntArray(total)
        val completedCount = AtomicInteger(0)

        for (i in 0 until total) {
            if (isSpecFullyCached(cache, mediaSpecs[i])) {
                itemStates[i] = 2
                completedCount.incrementAndGet()
            }
        }
        _prefetchProgress.value = (completedCount.get().toFloat() / total.toFloat()).coerceIn(0f, 1f)
        if (completedCount.get() >= total) return@coroutineScope

        val stateLock = Any()
        var orderedQueue: List<Int> = emptyList()
        var lastBuiltEpoch = -1

        fun pickNextIndex(): Int {
            synchronized(stateLock) {
                val epoch = recenterEpoch.get()
                if (orderedQueue.isEmpty() || epoch != lastBuiltEpoch) {
                    val priorityIdx = (priorityFraction * total).toInt().coerceIn(0, total - 1)
                    orderedQueue = buildSmartPrefetchOrder(
                        totalItems = total,
                        priorityIndex = priorityIdx,
                        anchorCount = anchorCount
                    )
                    lastBuiltEpoch = epoch
                }
                for (idx in orderedQueue) {
                    if (itemStates[idx] == 0) {
                        itemStates[idx] = 1
                        return idx
                    }
                }
                return -1
            }
        }

        val workers = minOf(WORKER_COUNT, total)
        repeat(workers) {
            launch(Dispatchers.IO) {
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                while (isActive) {
                    if (scrubPaused.value) {
                        scrubPaused.first { !it }
                    }
                    if (!isPrefetchAllowed()) {
                        break
                    }

                    val epochBeforePick = recenterEpoch.get()
                    val idx = pickNextIndex()
                    if (idx < 0) break

                    val spec = mediaSpecs[idx]
                    val dataSource = factory.createDataSourceForDownloading()
                    val writer = CacheWriter(dataSource, spec, buffer, null)
                    synchronized(activeWritersLock) { activeWriters[writer] = idx }
                    var requeueItem = false

                    try {
                        if (!scrubPaused.value) {
                            writer.cache()
                            synchronized(stateLock) {
                                itemStates[idx] = 2
                            }
                            val done = completedCount.incrementAndGet()
                            _prefetchProgress.value = (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                        } else {
                            requeueItem = true
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: InterruptedIOException) {
                        requeueItem = true
                    } catch (_: Throwable) {
                        if (scrubPaused.value || recenterEpoch.get() != epochBeforePick) {
                            requeueItem = true
                        } else {
                            synchronized(stateLock) {
                                itemStates[idx] = 3
                            }
                        }
                    } finally {
                        synchronized(activeWritersLock) { activeWriters.remove(writer) }
                        if (requeueItem) {
                            synchronized(stateLock) {
                                if (itemStates[idx] == 1) {
                                    itemStates[idx] = 0
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun isSpecFullyCached(cache: SimpleCache, spec: DataSpec): Boolean {
        val key = spec.key ?: spec.uri.toString()
        return try {
            if (spec.length != C.LENGTH_UNSET.toLong() && spec.length > 0L) {
                cache.getCachedBytes(key, spec.position, spec.length) >= spec.length
            } else {
                val contentLength = ContentMetadata.getContentLength(cache.getContentMetadata(key))
                contentLength != C.LENGTH_UNSET.toLong() &&
                    contentLength > 0L &&
                    cache.getCachedBytes(key, spec.position, contentLength) >= contentLength
            }
        } catch (_: Throwable) {
            false
        }
    }
}
