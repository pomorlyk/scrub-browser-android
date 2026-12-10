package com.pomorlyk.scrubbrowser.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareScrubMathTest {

    // -------------------------------------------------------------------------
    // ScrubMath.classifyGesture — 18dp deadzone & diagonal rejection
    // -------------------------------------------------------------------------

    @Test
    fun classifyGesture_within18dpDeadzone_returnsPending() {
        assertEquals(GestureDecision.PENDING, ScrubMath.classifyGesture(0f, 0f))
        assertEquals(GestureDecision.PENDING, ScrubMath.classifyGesture(10f, 0f))
        assertEquals(GestureDecision.PENDING, ScrubMath.classifyGesture(-17.9f, 0f))
        assertEquals(GestureDecision.PENDING, ScrubMath.classifyGesture(0f, 17.5f))
        assertEquals(GestureDecision.PENDING, ScrubMath.classifyGesture(12f, 10f)) // hypot = 15.62 < 18
    }

    @Test
    fun classifyGesture_horizontalWithTolerance_returnsHorizontal() {
        // Exactly at 18dp horizontal threshold
        assertEquals(GestureDecision.HORIZONTAL, ScrubMath.classifyGesture(18f, 0f))
        assertEquals(GestureDecision.HORIZONTAL, ScrubMath.classifyGesture(-18f, 0f))
        // Slight vertical wobble within 1.8x ratio tolerance
        assertEquals(GestureDecision.HORIZONTAL, ScrubMath.classifyGesture(20f, 10f))
        assertEquals(GestureDecision.HORIZONTAL, ScrubMath.classifyGesture(-36f, -20f)) // ratio = 1.8 exactly
    }

    @Test
    fun classifyGesture_diagonalOrVertical_returnsCancelled() {
        // Steep diagonals below 1.8 horizontal-to-vertical ratio
        assertEquals(GestureDecision.CANCELLED, ScrubMath.classifyGesture(20f, 12f)) // ratio = 1.67 < 1.8
        assertEquals(GestureDecision.CANCELLED, ScrubMath.classifyGesture(18f, 18f)) // 45-degree diagonal
        assertEquals(GestureDecision.CANCELLED, ScrubMath.classifyGesture(-15f, 15f))
        // Pure vertical scrolls
        assertEquals(GestureDecision.CANCELLED, ScrubMath.classifyGesture(0f, 20f))
        assertEquals(GestureDecision.CANCELLED, ScrubMath.classifyGesture(3f, -28f))
    }

    // -------------------------------------------------------------------------
    // ScrubMath.computeSwipeDeltaMs — thumb width cap & wobble invariance
    // -------------------------------------------------------------------------

    @Test
    fun computeSwipeDeltaMs_zFoldUnfoldedWidthCappedAt480dp() {
        val durationMs = 1_800_000L // 30 min
        val secondsPerScreen = 90

        // Unfolded Z Fold 8 (~760dp and ~840dp) both cap ref width to 480dp
        val deltaAt480 = ScrubMath.computeSwipeDeltaMs(240f, 480f, durationMs, secondsPerScreen)
        val deltaAt760 = ScrubMath.computeSwipeDeltaMs(240f, 760f, durationMs, secondsPerScreen)
        val deltaAt840 = ScrubMath.computeSwipeDeltaMs(240f, 840f, durationMs, secondsPerScreen)

        assertEquals(45_000L, deltaAt480)
        assertEquals(deltaAt480, deltaAt760)
        assertEquals(deltaAt480, deltaAt840)

        // Full 480dp swipe on unfolded screen == full secondsPerScreen (90s)
        assertEquals(90_000L, ScrubMath.computeSwipeDeltaMs(480f, 820f, durationMs, secondsPerScreen))
    }

    @Test
    fun computeSwipeDeltaMs_narrowScreenFlooredAt320dp_andSymmetrical() {
        val durationMs = 600_000L
        val secondsPerScreen = 60

        val narrowDelta = ScrubMath.computeSwipeDeltaMs(160f, 240f, durationMs, secondsPerScreen)
        val floorDelta = ScrubMath.computeSwipeDeltaMs(160f, 320f, durationMs, secondsPerScreen)
        assertEquals(30_000L, floorDelta)
        assertEquals(floorDelta, narrowDelta)

        // Backward drag is exact negative mirror
        val backwardDelta = ScrubMath.computeSwipeDeltaMs(-160f, 320f, durationMs, secondsPerScreen)
        assertEquals(-30_000L, backwardDelta)
    }

    @Test
    fun computeSwipeDeltaMs_clampsToDurationAndHandlesZeroDuration() {
        assertEquals(0L, ScrubMath.computeSwipeDeltaMs(200f, 400f, 0L, 90))
        assertEquals(0L, ScrubMath.computeSwipeDeltaMs(200f, 400f, -500L, 90))
        // Short 20s video shouldn't exceed ±20s delta
        assertEquals(20_000L, ScrubMath.computeSwipeDeltaMs(400f, 400f, 20_000L, 90))
        assertEquals(-20_000L, ScrubMath.computeSwipeDeltaMs(-400f, 400f, 20_000L, 90))
    }

    @Test
    fun computeSwipeDeltaMs_verticalWobbleDoesNotAffectHorizontalDelta() {
        // Horizontal gesture with different vertical wobble classifies HORIZONTAL,
        // and timeline delta depends solely on horizontal dxDp
        assertEquals(GestureDecision.HORIZONTAL, ScrubMath.classifyGesture(40f, 0f))
        assertEquals(GestureDecision.HORIZONTAL, ScrubMath.classifyGesture(40f, 18f))
        val deltaClean = ScrubMath.computeSwipeDeltaMs(100f, 400f, 600_000L, 90)
        val deltaRepeated = ScrubMath.computeSwipeDeltaMs(100f, 400f, 600_000L, 90)
        assertEquals(22_500L, deltaClean)
        assertEquals(deltaClean, deltaRepeated)
    }

    // -------------------------------------------------------------------------
    // ScrubMath.clampBarCenterPct — anti-clip clamping
    // -------------------------------------------------------------------------

    @Test
    fun clampBarCenterPct_preventsLeftRightTopBottomClipping() {
        // Wide Z Fold 8 unfolded viewport (820dp), bar 340dp @ scale 1.0 -> halfWidthPct = (170+8)/820*100 = 21.707%
        val leftClamped = ScrubMath.clampBarCenterPct(0f, 0f, 340f, 1.0f, 820f)
        val rightClamped = ScrubMath.clampBarCenterPct(100f, 100f, 340f, 1.0f, 820f)

        val expectedHalfPct = ((340f * 0.5f + 8f) / 820f) * 100f
        assertEquals(expectedHalfPct, leftClamped.xPct, 0.01f)
        assertEquals(100f - expectedHalfPct, rightClamped.xPct, 0.01f)
        assertTrue(leftClamped.yPct >= 8f)
        assertTrue(rightClamped.yPct <= 92f)
    }

    @Test
    fun clampBarCenterPct_oversizedBarCentersSafelyAt50Pct() {
        // Bar width * scale (420 * 1.2 = 504dp) > cover viewport (360dp)
        val clamped = ScrubMath.clampBarCenterPct(5f, 86f, 420f, 1.2f, 360f)
        assertEquals(50f, clamped.xPct, 0.001f)
        assertEquals(86f, clamped.yPct, 0.001f)
    }

    @Test
    fun clampBarCenterPct_preservesDefaultCoverAndWidePositions() {
        val cover = ScrubMath.clampBarCenterPct(50f, 86f, 340f, 1.0f, 400f)
        assertEquals(50f, cover.xPct, 0.01f)
        assertEquals(86f, cover.yPct, 0.01f)

        val wide = ScrubMath.clampBarCenterPct(76f, 86f, 340f, 1.0f, 820f)
        assertEquals(76f, wide.xPct, 0.01f)
        assertEquals(86f, wide.yPct, 0.01f)
    }

    @Test
    fun formatHelpers_formatTimesAndDeltasCleanly() {
        assertEquals("04:12", ScrubMath.formatDurationMs(252_000L))
        assertEquals("1:04:12", ScrubMath.formatDurationMs(3_852_000L))
        assertEquals("+12s", ScrubMath.formatDeltaMs(12_000L))
        assertEquals("-8s", ScrubMath.formatDeltaMs(-8_000L))
        assertEquals("+1m 15s", ScrubMath.formatDeltaMs(75_000L))
        assertEquals("-2m 05s", ScrubMath.formatDeltaMs(-125_000L))
    }

    // -------------------------------------------------------------------------
    // HlsPlaylistParser — master variant selection & segment resolution
    // -------------------------------------------------------------------------

    @Test
    fun hlsParser_masterPlaylist_selectsHighestBandwidthVariant() {
        val masterM3u8 = """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-STREAM-INF:BANDWIDTH=1280000,RESOLUTION=640x360,CODECS="avc1.4d401e,mp4a.40.2"
            360p/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5800000,RESOLUTION=1920x1080,CODECS="avc1.640028,mp4a.40.2"
            1080p/playlist.m3u8?quality=high
            #EXT-X-STREAM-INF:BANDWIDTH=2800000,RESOLUTION=1280x720
            /streams/720p/index.m3u8
        """.trimIndent()

        val baseUrl = "https://cdn.example.com/videos/demo/master.m3u8?token=abc"
        assertTrue(HlsPlaylistParser.isMasterPlaylist(masterM3u8))

        val parsed = HlsPlaylistParser.parse(masterM3u8, baseUrl)
        assertTrue(parsed is HlsPlaylistResult.Master)
        val master = parsed as HlsPlaylistResult.Master

        assertEquals(3, master.variants.size)
        assertNotNull(master.bestVariant)
        assertEquals(5_800_000L, master.bestVariant!!.bandwidth)
        assertEquals("1920x1080", master.bestVariant!!.resolution)
        assertEquals(
            "https://cdn.example.com/videos/demo/1080p/playlist.m3u8?quality=high",
            master.bestVariant!!.url
        )
        assertEquals(
            "https://cdn.example.com/streams/720p/index.m3u8",
            master.variants[2].url
        )
    }

    @Test
    fun hlsParser_mediaPlaylist_resolvesRelativeRootRelativeSchemeRelativeAndAbsoluteUris() {
        val mediaM3u8 = """
            #EXTM3U
            #EXT-X-VERSION:7
            #EXT-X-TARGETDURATION:6
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6.000,
            seg_000.ts
            #EXTINF:5.500,
            chunks/seg_001.ts?part=1
            #EXTINF:6.000,
            ../shared/seg_002.ts
            #EXTINF:4.000,
            /root-cdn/seg_003.ts
            #EXTINF:6.000,
            //edge.othercdn.net/hls/seg_004.ts
            #EXTINF:6.000,
            https://abs.cdn.org/media/seg_005.ts?sig=999
            #EXT-X-ENDLIST
        """.trimIndent()

        val baseUrl = "https://video.example.com/vod/1080p/index.m3u8?auth=xyz"
        assertFalse(HlsPlaylistParser.isMasterPlaylist(mediaM3u8))

        val parsed = HlsPlaylistParser.parse(mediaM3u8, baseUrl)
        assertTrue(parsed is HlsPlaylistResult.Media)
        val media = parsed as HlsPlaylistResult.Media

        assertEquals(listOf("https://video.example.com/vod/1080p/init.mp4"), media.initSegmentUrls)
        assertEquals(6, media.segments.size)
        assertEquals("https://video.example.com/vod/1080p/seg_000.ts", media.segments[0].url)
        assertEquals("https://video.example.com/vod/1080p/chunks/seg_001.ts?part=1", media.segments[1].url)
        assertEquals("https://video.example.com/vod/shared/seg_002.ts", media.segments[2].url)
        assertEquals("https://video.example.com/root-cdn/seg_003.ts", media.segments[3].url)
        assertEquals("https://edge.othercdn.net/hls/seg_004.ts", media.segments[4].url)
        assertEquals("https://abs.cdn.org/media/seg_005.ts?sig=999", media.segments[5].url)
        assertEquals(33.5, media.totalDurationSec, 0.001)
    }

    @Test
    fun hlsParser_mediaPlaylist_parsesByteRanges() {
        val byteRangeM3u8 = """
            #EXTM3U
            #EXT-X-VERSION:4
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:1000@0
            main.mp4
            #EXTINF:4.0,
            #EXT-X-BYTERANGE:1500
            main.mp4
        """.trimIndent()

        val segments = HlsPlaylistParser.parseMediaSegments(
            byteRangeM3u8,
            "https://cdn.example.com/stream/index.m3u8"
        )
        assertEquals(2, segments.size)
        assertEquals(0L, segments[0].byteRangeOffset)
        assertEquals(1000L, segments[0].byteRangeLength)
        assertEquals(1000L, segments[1].byteRangeOffset)
        assertEquals(1500L, segments[1].byteRangeLength)
    }

    @Test
    fun cacheManager_localUriDetectionAndHeaderSanitization() {
        assertTrue(CacheManager.isLocalUri("content://media/external/video/media/42"))
        assertTrue(CacheManager.isLocalUri("file:///sdcard/Download/clip.mp4"))
        assertTrue(CacheManager.isLocalUri("/storage/emulated/0/Movies/test.mp4"))
        assertFalse(CacheManager.isLocalUri("https://cdn.example.com/video.mp4"))
        assertFalse(CacheManager.isLocalUri("http://192.168.1.5:8080/live.m3u8"))

        val (ua, sanitized) = CacheManager.sanitizeHeaders(
            mapOf(
                "Cookie" to "sid=123",
                "Referer" to "https://site.example.com/watch",
                "User-Agent" to "CustomUA/1.0",
                " " to "ignored"
            )
        )
        assertEquals("CustomUA/1.0", ua)
        assertEquals("sid=123", sanitized["Cookie"])
        assertEquals("https://site.example.com/watch", sanitized["Referer"])
        assertEquals("CustomUA/1.0", sanitized["User-Agent"])
        assertEquals(3, sanitized.size)
    }
}
