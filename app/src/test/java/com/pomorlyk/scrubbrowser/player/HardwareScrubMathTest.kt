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

    // -------------------------------------------------------------------------
    // ScrubMath.coalesceFastScrubTargetMs — v2.0.0 long-video seek coalescing
    // -------------------------------------------------------------------------

    @Test
    fun coalesceFastScrubTargetMs_returnsExactWhenSlowBufferedOrShortVideo() {
        val longDuration = 7_200_000L // 2 hours
        val shortDuration = 120_000L  // 2 min (<= 180s)

        // Slow drag in uncached region of long video -> exact target
        assertEquals(
            123_456L,
            ScrubMath.coalesceFastScrubTargetMs(123_456L, 12_000f, false, longDuration)
        )
        assertEquals(
            123_456L,
            ScrubMath.coalesceFastScrubTargetMs(123_456L, -15_000f, false, longDuration)
        )

        // Ultra-fast drag inside buffered region -> exact target
        assertEquals(
            123_456L,
            ScrubMath.coalesceFastScrubTargetMs(123_456L, 90_000f, true, longDuration)
        )

        // Ultra-fast drag on short video (<= 180s) -> exact target
        assertEquals(
            54_321L,
            ScrubMath.coalesceFastScrubTargetMs(54_321L, 80_000f, false, shortDuration)
        )
    }

    @Test
    fun coalesceFastScrubTargetMs_quantizesUncachedLongVideoTo2sAnd4sGrids() {
        val longDuration = 5_400_000L // 90 min

        // Fast (> 15s/s, <= 45s/s) forward & reverse -> 2000ms grid
        assertEquals(
            124_000L,
            ScrubMath.coalesceFastScrubTargetMs(123_456L, 25_000f, false, longDuration)
        )
        assertEquals(
            122_000L,
            ScrubMath.coalesceFastScrubTargetMs(122_400L, -30_000f, false, longDuration)
        )

        // Ultra-fast (> 45s/s) forward & reverse -> 4000ms grid
        assertEquals(
            124_000L,
            ScrubMath.coalesceFastScrubTargetMs(123_456L, 60_000f, false, longDuration)
        )
        assertEquals(
            120_000L,
            ScrubMath.coalesceFastScrubTargetMs(121_500L, -55_000f, false, longDuration)
        )

        // Clamps safely to duration even when rounded 4000ms grid point exceeds duration
        val oddDuration = 303_000L
        assertEquals(
            oddDuration,
            ScrubMath.coalesceFastScrubTargetMs(302_500L, 60_000f, false, oddDuration)
        )
        assertEquals(
            0L,
            ScrubMath.coalesceFastScrubTargetMs(-5_000L, -60_000f, false, oddDuration)
        )
    }

    // -------------------------------------------------------------------------
    // buildSmartPrefetchOrder — v2.0.0 3-phase long-video prefetch ordering
    // -------------------------------------------------------------------------

    @Test
    fun buildSmartPrefetchOrder_edgeCasesAndZeroDuplicates() {
        assertEquals(emptyList<Int>(), buildSmartPrefetchOrder(0, 0, 16))
        assertEquals(listOf(0), buildSmartPrefetchOrder(1, 0, 16))

        for (size in listOf(10, 35, 120, 400)) {
            val order = buildSmartPrefetchOrder(totalItems = size, priorityIndex = size / 2, anchorCount = 16)
            assertEquals(size, order.size)
            assertEquals(size, order.toSet().size)
            assertTrue(order.all { it in 0 until size })
        }
    }

    @Test
    fun buildSmartPrefetchOrder_enforcesPhase0AnchorsThenPhase1WindowThenPhase2Fill() {
        val total = 300
        val priority = 120
        val anchors = 16

        val order = buildSmartPrefetchOrder(totalItems = total, priorityIndex = priority, anchorCount = anchors)
        assertEquals(total, order.size)
        assertEquals(total, order.toSet().size)

        // Phase 0: First 16 items are evenly spaced coarse anchors spanning 0..299
        val phase0 = order.take(anchors)
        assertEquals(0, phase0.first())
        assertEquals(total - 1, phase0.last())
        assertTrue(phase0.zipWithNext().all { (a, b) -> b > a })
        val anchorSet = phase0.toSet()

        // Phase 1: Immediately after anchors come ALL non-anchor items in [priority - 6 .. priority + 45]
        val expectedWindowRange = (priority - 6)..(priority + 45)
        val expectedWindowItems = expectedWindowRange.filterNot { it in anchorSet }.toSet()
        val afterAnchors = order.drop(anchors)
        val phase1Actual = afterAnchors.take(expectedWindowItems.size)
        assertEquals(expectedWindowItems, phase1Actual.toSet())

        // Inside Phase 1, forward neighbors from priority appear before backward neighbors
        val firstNonAnchorForward = (priority..(priority + 45)).first { it !in anchorSet }
        val firstNonAnchorBackward = ((priority - 1) downTo (priority - 6)).first { it !in anchorSet }
        assertTrue(phase1Actual.indexOf(firstNonAnchorForward) < phase1Actual.indexOf(firstNonAnchorBackward))

        // Phase 2: Remaining non-anchor, non-window items complete full coverage
        val phase2Actual = afterAnchors.drop(expectedWindowItems.size)
        assertTrue(phase2Actual.none { it in anchorSet || it in expectedWindowRange })
        assertEquals(total - anchors - expectedWindowItems.size, phase2Actual.size)
    }

    @Test
    fun buildSmartPrefetchOrder_zeroAnchorsStartsAtPriorityAndClampsOutOfBounds() {
        val order = buildSmartPrefetchOrder(totalItems = 25, priorityIndex = 10, anchorCount = 0)
        assertEquals(25, order.size)
        assertEquals(25, order.toSet().size)
        assertEquals(10, order.first())

        val clampedNeg = buildSmartPrefetchOrder(totalItems = 50, priorityIndex = -20, anchorCount = 0)
        assertEquals(0, clampedNeg.first())

        val clampedHigh = buildSmartPrefetchOrder(totalItems = 50, priorityIndex = 999, anchorCount = 0)
        assertEquals(49, clampedHigh.first())
    }

    @Test
    fun buildProgressiveFrameTimestampsMs_coversFullDurationWithCoarseAnchorsFirst() {
        val durationMs = 7_200_000L // 2 hours
        val timestamps = buildProgressiveFrameTimestampsMs(durationMs, frameCount = 96)

        assertEquals(96, timestamps.size)
        assertEquals(96, timestamps.toSet().size)
        assertTrue(timestamps.all { it in 0L..durationMs })

        // First 16 frames span start to end of the 2-hour movie immediately
        val coarseFirst16 = timestamps.take(16)
        assertEquals(0L, coarseFirst16.first())
        assertEquals(durationMs - 1L, coarseFirst16.last())
    }

    // -------------------------------------------------------------------------
    // ScrubMath.computeRelativeBarTargetMs — v2.1.0 Apple-style relative scrub bar
    // -------------------------------------------------------------------------

    @Test
    fun computeRelativeBarTargetMs_zeroDragNeverJumpsFromStartPosition() {
        val durationMs = 600_000L // 10 min
        assertEquals(
            120_000L,
            ScrubMath.computeRelativeBarTargetMs(
                startPositionMs = 120_000L,
                dxPx = 0f,
                trackWidthPx = 400f,
                durationMs = durationMs
            )
        )
        assertEquals(
            120_000L,
            ScrubMath.computeRelativeBarTargetMs(
                startPositionMs = 120_000L,
                dxPx = Float.NaN,
                trackWidthPx = 400f,
                durationMs = durationMs
            )
        )
        assertEquals(
            0L,
            ScrubMath.computeRelativeBarTargetMs(
                startPositionMs = 120_000L,
                dxPx = 100f,
                trackWidthPx = 400f,
                durationMs = 0L
            )
        )
    }

    @Test
    fun computeRelativeBarTargetMs_proportionalDeltaAndClampedBounds() {
        val durationMs = 1_000_000L
        val trackWidthPx = 500f

        // Dragging +100px on 500px track (+20%) from 300s -> 500s
        assertEquals(
            500_000L,
            ScrubMath.computeRelativeBarTargetMs(300_000L, 100f, trackWidthPx, durationMs)
        )
        // Dragging -125px (-25%) from 300s -> 50s
        assertEquals(
            50_000L,
            ScrubMath.computeRelativeBarTargetMs(300_000L, -125f, trackWidthPx, durationMs)
        )
        // Clamps cleanly at 0 and durationMs
        assertEquals(
            durationMs,
            ScrubMath.computeRelativeBarTargetMs(800_000L, 250f, trackWidthPx, durationMs)
        )
        assertEquals(
            0L,
            ScrubMath.computeRelativeBarTargetMs(100_000L, -200f, trackWidthPx, durationMs)
        )
    }
}
