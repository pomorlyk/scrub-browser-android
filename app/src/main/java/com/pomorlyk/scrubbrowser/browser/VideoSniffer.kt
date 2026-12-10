package com.pomorlyk.scrubbrowser.browser

import com.pomorlyk.scrubbrowser.data.SniffedVideo
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * Pure, JVM-testable video sniffing, popup/hijack filtering, URL normalization,
 * and stream ranking utilities.
 */
object VideoSniffer {

    const val MAX_STREAMS: Int = 12

    private const val SEARCH_BASE_URL = "https://www.bing.com/search?q="

    private val AD_OR_TRACKER_HOSTS = listOf(
        "doubleclick.net",
        "doubleclick.com",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google",
        "google-analytics.com",
        "googletagmanager.com",
        "adsrvr.org",
        "adnxs.com",
        "taboola.com",
        "outbrain.com",
        "criteo.com",
        "criteo.net",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "amazon-adsystem.com",
        "moatads.com",
        "scorecardresearch.com",
        "quantserve.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "exoclick.com",
        "exosrv.com",
        "juicyads.com",
        "trafficjunky.net",
        "trafficstars.com",
        "adsterra.com",
        "highperformanceformat.com",
        "topcreativeformat.com",
        "hilltopads.net",
        "clickadu.com",
        "onclkds.com",
        "onclickalgo.com",
        "onclickmax.com",
        "pushame.com",
        "tsyndicate.com",
        "realsrv.com",
        "mgid.com",
        "revcontent.com",
        "smartadserver.com",
        "adcolony.com",
        "applovin.com",
        "vungle.com",
        "unityads.unity3d.com",
        "ironsrc.com",
        "chartboost.com",
        "pangle-global.com",
        "pangolin-sdk",
        "pos.baidu.com",
        "cpro.baidu.com",
        "eclick.baidu.com",
        "union.baidu.com",
        "tanx.com",
        "mmstat.com",
        "umeng.com",
        "cnzz.com",
        "51.la",
        "trackvoluum.com"
    )

    private val AD_HOST_PREFIXES = listOf(
        "ads.",
        "ad.",
        "adserver.",
        "adservice.",
        "adsystem.",
        "adtrack.",
        "analytics.",
        "pixel.",
        "tracker.",
        "tracking.",
        "telemetry.",
        "beacon.",
        "metrics.",
        "pop.",
        "popup.",
        "popads.",
        "clk.",
        "trk."
    )

    private val AD_PATH_MARKERS = listOf(
        "/ads/",
        "/ad/",
        "/adview/",
        "/adserver/",
        "/adservice/",
        "/pagead/",
        "/simgad/",
        "/preroll",
        "/pre-roll",
        "/midroll",
        "/postroll",
        "/vast/",
        "/vpaid/",
        "/ima3/",
        "/pixel/",
        "/pixel.",
        "/1x1",
        "/beacon/",
        "/telemetry/"
    )

    private val TINY_PIXEL_FILENAMES = setOf(
        "1x1.mp4",
        "1x1.webm",
        "pixel.mp4",
        "pixel.webm",
        "blank.mp4",
        "empty.mp4",
        "dummy.mp4",
        "spacer.mp4"
    )

    private val REJECTED_EXTENSIONS = setOf(
        "ts",
        "m4s",
        "m4a",
        "mp3",
        "aac",
        "ogg",
        "flac",
        "wav",
        "vtt",
        "srt",
        "ass",
        "ssa",
        "key",
        "jpg",
        "jpeg",
        "png",
        "gif",
        "webp",
        "bmp",
        "svg",
        "ico",
        "css",
        "js",
        "mjs",
        "json",
        "xml",
        "html",
        "htm",
        "xhtml",
        "txt",
        "woff",
        "woff2",
        "ttf",
        "otf",
        "eot",
        "map",
        "pdf",
        "apk",
        "zip"
    )

    private val REJECTED_CONTENT_TYPES = listOf(
        "video/mp2t",
        "image/",
        "text/html",
        "text/css",
        "javascript",
        "font/",
        "application/json",
        "application/xml",
        "text/xml"
    )

    private val DOMAIN_HOST_REGEX =
        Regex("^[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?(\\.[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?)*\\.[a-zA-Z]{2,}$")

    private val IPV4_REGEX =
        Regex("^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$")

    private val MASTER_HLS_MARKERS = listOf(
        "master",
        "playlist",
        "manifest",
        "main"
    )

    private val SUB_PLAYLIST_MARKERS = listOf(
        "chunklist",
        "media_",
        "sub_",
        "audio_",
        "subtitle",
        "240p",
        "360p",
        "480p"
    )

    private val PREVIEW_CLIP_MARKERS = listOf(
        "preview",
        "thumb",
        "teaser",
        "hover",
        "poster",
        "sample",
        "intro"
    )

    /**
     * Lightweight JS injected on page finish to inspect DOM <video> / <source> elements
     * and report valid http(s) URLs to window.ScrubSniffer.onVideoFound(url, title)
     * without interfering with normal page playback.
     */
    const val VIDEO_HOOK_JS: String = """
(function() {
  try {
    if (!window.ScrubSniffer || typeof window.ScrubSniffer.onVideoFound !== 'function') {
      return;
    }
    var reported = window.__scrubReportedUrls || (window.__scrubReportedUrls = Object.create(null));
    function reportUrl(raw) {
      if (!raw || typeof raw !== 'string') return;
      var trimmed = raw.trim();
      if (!trimmed || /^blob:|^data:|^javascript:/i.test(trimmed)) return;
      var resolved = trimmed;
      try {
        resolved = new URL(trimmed, window.location.href).href;
      } catch (e) {
        return;
      }
      if (!/^https?:\/\//i.test(resolved)) return;
      if (reported[resolved]) return;
      reported[resolved] = true;
      try {
        window.ScrubSniffer.onVideoFound(resolved, document.title || '');
      } catch (e) {}
    }
    function inspectVideo(v) {
      if (!v) return;
      try {
        reportUrl(v.currentSrc);
        reportUrl(v.src);
        reportUrl(v.getAttribute && v.getAttribute('src'));
        var sources = v.querySelectorAll ? v.querySelectorAll('source') : [];
        for (var i = 0; i < sources.length; i++) {
          reportUrl(sources[i].src);
          reportUrl(sources[i].getAttribute && sources[i].getAttribute('src'));
        }
      } catch (e) {}
    }
    function scanAll() {
      try {
        var videos = document.querySelectorAll('video');
        for (var i = 0; i < videos.length; i++) {
          inspectVideo(videos[i]);
        }
      } catch (e) {}
    }
    scanAll();
    if (!window.__scrubHookInstalled) {
      window.__scrubHookInstalled = true;
      var onMediaEvent = function(ev) {
        if (ev && ev.target && ev.target.tagName === 'VIDEO') {
          inspectVideo(ev.target);
        }
      };
      document.addEventListener('loadedmetadata', onMediaEvent, true);
      document.addEventListener('play', onMediaEvent, true);
      document.addEventListener('canplay', onMediaEvent, true);
      setTimeout(scanAll, 1200);
      setTimeout(scanAll, 3500);
    }
  } catch (e) {}
})();
"""

    /**
     * Classifies a candidate media URL (and optional HTTP Content-Type) into
     * "hls", "mp4", "webm", or null.
     *
     * Rejects non-http(s) URLs, individual HLS .ts/.m4s segments, static assets,
     * and obvious ad/tracker/tiny-pixel URLs.
     */
    fun classifyVideoUrl(url: String, contentType: String? = null): String? {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return null

        val lowerUrl = trimmed.lowercase(Locale.US)
        if (!lowerUrl.startsWith("http://") && !lowerUrl.startsWith("https://")) {
            return null
        }

        val parsed = parseUrlParts(trimmed) ?: return null
        val host = parsed.host
        val path = parsed.path
        val query = parsed.query

        if (isAdOrTrackerUrl(host, path, query)) {
            return null
        }

        val lowerContentType = contentType?.trim()?.lowercase(Locale.US).orEmpty()
        if (lowerContentType.isNotEmpty() && REJECTED_CONTENT_TYPES.any { lowerContentType.contains(it) }) {
            return null
        }

        val cleanPath = stripMatrixParams(path)
        val lastSegment = cleanPath.substringAfterLast('/')
        if (lastSegment in TINY_PIXEL_FILENAMES) {
            return null
        }

        val ext = extractExtension(lastSegment)
        if (ext != null && ext in REJECTED_EXTENSIONS) {
            return null
        }

        // 1. HLS detection (.m3u8 path or mpegurl content-type)
        if (ext == "m3u8" || lowerContentType.contains("mpegurl")) {
            return "hls"
        }

        // 2. MP4 detection (.mp4 path, video/mp4 content-type, or explicit mime query param)
        if (ext == "mp4" || lowerContentType.contains("video/mp4") || hasMimeQueryParam(query, "video/mp4")) {
            return "mp4"
        }

        // 3. WebM detection (.webm path, video/webm content-type, or explicit mime query param)
        if (ext == "webm" || lowerContentType.contains("video/webm") || hasMimeQueryParam(query, "video/webm")) {
            return "webm"
        }

        return null
    }

    /**
     * Returns true if navigating to [url] should be blocked.
     *
     * Always blocks non-http(s) external-app hijack schemes (intent://, market://,
     * baiduboxapp://, taobao://, alipays://, weixin://, tbopen://, snssdk*, etc.)
     * and cross-site drive-by .apk downloads.
     *
     * When [allowHttpPopups] is false (default), also blocks shady HTTP(S) popup/ad domains.
     * When [allowHttpPopups] is true (v2.0.0 multi-window popup tab mode), allows normal
     * HTTP(S) redirects inside the disposable child tab so ad-return loops complete cleanly.
     */
    fun isBlockedPopupOrHijack(
        url: String,
        currentHost: String?,
        allowHttpPopups: Boolean = false
    ): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return true

        val lower = trimmed.lowercase(Locale.US)
        if (lower == "about:blank") return false

        val colonIndex = lower.indexOf(':')
        if (colonIndex <= 0) {
            // No valid scheme; treat bare suspicious hijack prefixes like "snssdk..." as blocked
            return lower.startsWith("snssdk") || lower.startsWith("intent") || lower.startsWith("market")
        }

        val scheme = lower.substring(0, colonIndex)
        if (scheme != "http" && scheme != "https") {
            return true
        }

        val parsed = parseUrlParts(trimmed) ?: return true
        val host = parsed.host
        if (host.isEmpty()) return true

        val normalizedCurrent = currentHost?.trim()?.lowercase(Locale.US)?.removePrefix("www.").orEmpty()
        val isCrossSite = normalizedCurrent.isNotEmpty() && !isSameSite(host, normalizedCurrent)

        // Always block drive-by APK downloads triggered by fake play buttons
        val ext = extractExtension(stripMatrixParams(parsed.path).substringAfterLast('/'))
        if (ext == "apk" && (isCrossSite || normalizedCurrent.isEmpty())) {
            return true
        }

        if (allowHttpPopups) {
            return false
        }

        if (isShadyAdDomain(host)) {
            return true
        }

        // Block cross-site ad/popup redirect paths when popups are disallowed
        if (isCrossSite && AD_PATH_MARKERS.any { parsed.path.contains(it) }) {
            return true
        }

        return false
    }

    /**
     * Returns true if [input] looks like a direct URL, domain, localhost, or IPv4 address
     * rather than a search query.
     */
    fun looksLikeUrl(input: String): Boolean {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return false

        val lower = trimmed.lowercase(Locale.US)
        if (lower == "about:blank" || lower.startsWith("http://") || lower.startsWith("https://")) {
            return true
        }

        val authority = trimmed.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPart = authority.substringBefore(':').lowercase(Locale.US)
        val portPart = authority.substringAfter(':', "")
        val validPort = portPart.isEmpty() || (portPart.all { it.isDigit() } && portPart.toIntOrNull() in 1..65535)
        if (!validPort) return false

        return hostPart == "localhost" || IPV4_REGEX.matches(hostPart) || DOMAIN_HOST_REGEX.matches(hostPart)
    }

    /**
     * Normalizes user address-bar input:
     * - Trims whitespace
     * - Preserves existing http(s) URLs
     * - Prepends https:// (or http:// for localhost / raw IPv4) if input looks like a domain/URL
     * - Otherwise constructs a clean search URL (using [searchTemplate] if provided, else Bing)
     */
    fun normalizeInputUrl(input: String, searchTemplate: String? = null): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""

        val lower = trimmed.lowercase(Locale.US)
        if (lower == "about:blank") return "about:blank"
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            return trimmed
        }

        if (!trimmed.any { it.isWhitespace() }) {
            val authority = trimmed.substringBefore('/').substringBefore('?').substringBefore('#')
            val hostPart = authority.substringBefore(':').lowercase(Locale.US)
            val portPart = authority.substringAfter(':', "")
            val validPort = portPart.isEmpty() || (portPart.all { it.isDigit() } && portPart.toIntOrNull() in 1..65535)

            if (validPort) {
                if (hostPart == "localhost" || IPV4_REGEX.matches(hostPart)) {
                    return "http://$trimmed"
                }
                if (DOMAIN_HOST_REGEX.matches(hostPart)) {
                    return "https://$trimmed"
                }
            }
        }

        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val template = searchTemplate?.trim().orEmpty()
        if (template.isNotEmpty()) {
            return if (template.contains("%s")) {
                template.replace("%s", encoded)
            } else {
                "$template$encoded"
            }
        }
        return "$SEARCH_BASE_URL$encoded"
    }

    /**
     * Deduplicates [incoming] into [existing] by URL (merging non-blank title/mimeHint/headers),
     * ranks HLS master playlists above secondary HLS playlists and raw MP4/WebM clips,
     * and caps the resulting list at [MAX_STREAMS] (12) entries.
     */
    fun mergeStreams(existing: List<SniffedVideo>, incoming: SniffedVideo): List<SniffedVideo> {
        val normalizedUrl = incoming.url.trim()
        if (normalizedUrl.isEmpty()) return existing

        val cleanIncoming = incoming.copy(url = normalizedUrl)
        val mergedByUrl = LinkedHashMap<String, SniffedVideo>(existing.size + 1)

        for (item in existing) {
            val key = item.url.trim()
            if (key.isNotEmpty()) {
                val prev = mergedByUrl[key]
                mergedByUrl[key] = if (prev == null) item.copy(url = key) else combineStream(prev, item.copy(url = key))
            }
        }

        val existingMatch = mergedByUrl[normalizedUrl]
        mergedByUrl[normalizedUrl] = if (existingMatch == null) {
            cleanIncoming
        } else {
            combineStream(existingMatch, cleanIncoming)
        }

        return mergedByUrl.values
            .sortedWith(
                compareByDescending<SniffedVideo> { streamRank(it) }
                    .thenByDescending { it.detectedAtMs }
            )
            .take(MAX_STREAMS)
    }

    internal fun extractHost(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return parseUrlParts(url.trim())?.host?.takeIf { it.isNotEmpty() }
    }

    private fun combineStream(old: SniffedVideo, incoming: SniffedVideo): SniffedVideo {
        val mergedHeaders = LinkedHashMap<String, String>(old.headers.size + incoming.headers.size)
        mergedHeaders.putAll(old.headers)
        for ((k, v) in incoming.headers) {
            if (k.isNotBlank() && v.isNotBlank()) {
                mergedHeaders[k] = v
            }
        }
        return old.copy(
            title = incoming.title.ifBlank { old.title },
            mimeHint = incoming.mimeHint.ifBlank { old.mimeHint },
            headers = mergedHeaders,
            detectedAtMs = maxOf(old.detectedAtMs, incoming.detectedAtMs)
        )
    }

    private fun streamRank(video: SniffedVideo): Int {
        val lowerUrl = video.url.lowercase(Locale.US)
        val path = parseUrlParts(video.url)?.path ?: lowerUrl
        val hint = video.mimeHint.lowercase(Locale.US).ifBlank {
            classifyVideoUrl(video.url).orEmpty()
        }

        val isPreview = PREVIEW_CLIP_MARKERS.any { path.contains(it) }
        return when {
            hint == "hls" || path.endsWith(".m3u8") -> {
                val isSubPlaylist = SUB_PLAYLIST_MARKERS.any { path.contains(it) }
                val isMaster = !isSubPlaylist && MASTER_HLS_MARKERS.any { path.contains(it) }
                when {
                    isPreview -> 2
                    isMaster -> 4
                    else -> 3
                }
            }
            hint == "mp4" || hint == "webm" -> {
                if (isPreview) 1 else 2
            }
            else -> 1
        }
    }

    private data class UrlParts(
        val host: String,
        val path: String,
        val query: String
    )

    private fun parseUrlParts(url: String): UrlParts? {
        return try {
            val uri = URI(url)
            val host = (uri.host ?: extractHostFallback(url)).lowercase(Locale.US)
            val rawPath = (uri.rawPath ?: "").lowercase(Locale.US)
            val rawQuery = (uri.rawQuery ?: "").lowercase(Locale.US)
            UrlParts(host = host, path = rawPath, query = rawQuery)
        } catch (_: Exception) {
            parseUrlPartsFallback(url)
        }
    }

    private fun parseUrlPartsFallback(url: String): UrlParts? {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return null
        val afterScheme = url.substring(schemeEnd + 3)
        val authorityEnd = afterScheme.indexOfAny(charArrayOf('/', '?', '#')).let {
            if (it < 0) afterScheme.length else it
        }
        val authority = afterScheme.substring(0, authorityEnd)
        val host = authority.substringAfterLast('@').substringBefore(':').lowercase(Locale.US)
        val remainder = afterScheme.substring(authorityEnd).substringBefore('#')
        val path = remainder.substringBefore('?').lowercase(Locale.US)
        val query = remainder.substringAfter('?', "").lowercase(Locale.US)
        return UrlParts(host = host, path = path, query = query)
    }

    private fun extractHostFallback(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd < 0) return ""
        val afterScheme = url.substring(schemeEnd + 3)
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.substringAfterLast('@').substringBefore(':')
    }

    private fun stripMatrixParams(path: String): String {
        val lastSlash = path.lastIndexOf('/')
        val segment = if (lastSlash >= 0) path.substring(lastSlash + 1) else path
        val semi = segment.indexOf(';')
        return if (semi >= 0) {
            path.substring(0, lastSlash + 1) + segment.substring(0, semi)
        } else {
            path
        }
    }

    private fun extractExtension(filename: String): String? {
        val dot = filename.lastIndexOf('.')
        if (dot <= 0 || dot == filename.lastIndex) return null
        val ext = filename.substring(dot + 1)
        return if (ext.length in 1..6 && ext.all { it.isLetterOrDigit() }) ext else null
    }

    private fun hasMimeQueryParam(query: String, targetMime: String): Boolean {
        if (query.isEmpty()) return false
        if (query.contains("mime=$targetMime")) return true
        val decoded = try {
            URLDecoder.decode(query, "UTF-8").lowercase(Locale.US)
        } catch (_: Exception) {
            return false
        }
        return decoded.contains("mime=$targetMime")
    }

    private fun isAdOrTrackerUrl(host: String, path: String, query: String): Boolean {
        if (isShadyAdDomain(host)) return true
        if (AD_PATH_MARKERS.any { path.contains(it) }) return true
        if (query.contains("ad_type=") || query.contains("adurl=") || query.contains("vast_")) return true
        return false
    }

    private fun isShadyAdDomain(host: String): Boolean {
        if (host.isEmpty()) return false
        if (AD_HOST_PREFIXES.any { host.startsWith(it) }) return true
        return AD_OR_TRACKER_HOSTS.any { blocked ->
            host == blocked || host.endsWith(".$blocked") || host.contains(blocked)
        }
    }

    private fun isSameSite(hostA: String, hostB: String): Boolean {
        val a = hostA.removePrefix("www.")
        val b = hostB.removePrefix("www.")
        if (a == b) return true
        val rootA = registrableSuffix(a)
        val rootB = registrableSuffix(b)
        return rootA.isNotEmpty() && rootA == rootB
    }

    private fun registrableSuffix(host: String): String {
        val parts = host.split('.').filter { it.isNotEmpty() }
        return if (parts.size >= 2) "${parts[parts.size - 2]}.${parts[parts.size - 1]}" else host
    }
}
