package com.pomorlyk.scrubbrowser.browser

import com.pomorlyk.scrubbrowser.data.SniffedVideo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoSnifferTest {

    // ---- classifyVideoUrl ----

    @Test
    fun classifyVideoUrl_detectsHlsPlaylists() {
        assertEquals(
            "hls",
            VideoSniffer.classifyVideoUrl("https://cdn.example.com/hls/master.m3u8")
        )
        assertEquals(
            "hls",
            VideoSniffer.classifyVideoUrl("https://cdn.example.com/live/INDEX.M3U8?token=abc&exp=12345")
        )
        assertEquals(
            "hls",
            VideoSniffer.classifyVideoUrl("https://cdn.example.com/stream/live.m3u8;sid=99?auth=1")
        )
        assertEquals(
            "hls",
            VideoSniffer.classifyVideoUrl(
                "https://cdn.example.com/play/stream?id=42",
                contentType = "application/vnd.apple.mpegurl"
            )
        )
        assertEquals(
            "hls",
            VideoSniffer.classifyVideoUrl(
                "https://cdn.example.com/play/stream?id=43",
                contentType = "application/x-mpegURL; charset=utf-8"
            )
        )
    }

    @Test
    fun classifyVideoUrl_detectsMp4AndWebm() {
        assertEquals(
            "mp4",
            VideoSniffer.classifyVideoUrl("https://cdn.example.com/videos/movie_1080p.mp4?sig=xyz")
        )
        assertEquals(
            "mp4",
            VideoSniffer.classifyVideoUrl("https://cdn.example.com/download/episode01.mp4")
        )
        assertEquals(
            "mp4",
            VideoSniffer.classifyVideoUrl(
                "https://cdn.example.com/media/12345",
                contentType = "video/mp4"
            )
        )
        assertEquals(
            "mp4",
            VideoSniffer.classifyVideoUrl("https://cdn.example.com/videoplayback?itag=18&mime=video%2Fmp4")
        )
        assertEquals(
            "webm",
            VideoSniffer.classifyVideoUrl("https://cdn.example.com/clips/clip.webm")
        )
        assertEquals(
            "webm",
            VideoSniffer.classifyVideoUrl(
                "https://cdn.example.com/media/999",
                contentType = "video/webm; codecs=vp9"
            )
        )
    }

    @Test
    fun classifyVideoUrl_rejectsHlsTsAndM4sChunks() {
        assertNull(VideoSniffer.classifyVideoUrl("https://cdn.example.com/hls/seg_0001.ts"))
        assertNull(VideoSniffer.classifyVideoUrl("https://cdn.example.com/hls/seg_0001.ts?token=abc"))
        assertNull(VideoSniffer.classifyVideoUrl("https://cdn.example.com/hls/video.m3u8.ts"))
        assertNull(VideoSniffer.classifyVideoUrl("https://cdn.example.com/hls/chunk_001.m4s"))
        assertNull(
            VideoSniffer.classifyVideoUrl(
                "https://cdn.example.com/hls/segment",
                contentType = "video/mp2t"
            )
        )
    }

    @Test
    fun classifyVideoUrl_filtersAdsTrackersAndTinyPixels() {
        assertNull(VideoSniffer.classifyVideoUrl("https://googleads.g.doubleclick.net/pagead/ad.mp4"))
        assertNull(VideoSniffer.classifyVideoUrl("https://tpc.googlesyndication.com/simgad/promo.mp4"))
        assertNull(VideoSniffer.classifyVideoUrl("https://adservice.google.com/adsid/video.m3u8"))
        assertNull(VideoSniffer.classifyVideoUrl("https://ads.example.com/banner/video.mp4"))
        assertNull(VideoSniffer.classifyVideoUrl("https://cdn.example.com/ads/preroll.mp4"))
        assertNull(VideoSniffer.classifyVideoUrl("https://cdn.example.com/vast/spot.m3u8"))
        assertNull(VideoSniffer.classifyVideoUrl("https://cdn.example.com/static/1x1.mp4"))
        assertNull(VideoSniffer.classifyVideoUrl("https://cdn.example.com/track/pixel.mp4"))
    }

    @Test
    fun classifyVideoUrl_rejectsStaticAssetsAndNonHttpSchemes() {
        assertNull(VideoSniffer.classifyVideoUrl("https://example.com/static/player.js"))
        assertNull(VideoSniffer.classifyVideoUrl("https://example.com/poster.jpg"))
        assertNull(VideoSniffer.classifyVideoUrl("https://example.com/watch.html?ref=movie.mp4"))
        assertNull(
            VideoSniffer.classifyVideoUrl(
                "https://example.com/video.mp4",
                contentType = "text/html; charset=utf-8"
            )
        )
        assertNull(VideoSniffer.classifyVideoUrl("blob:https://example.com/1234-5678"))
        assertNull(VideoSniffer.classifyVideoUrl("data:video/mp4;base64,AAAA"))
        assertNull(VideoSniffer.classifyVideoUrl("   "))
    }

    // ---- isBlockedPopupOrHijack ----

    @Test
    fun isBlockedPopupOrHijack_blocksExternalAppSchemes() {
        val hijackUrls = listOf(
            "intent://scan/#Intent;scheme=zxing;end",
            "market://details?id=com.shady.app",
            "baiduboxapp://easybrowse?url=https://example.com",
            "taobao://item.taobao.com/item.htm?id=12345",
            "alipays://platformapi/startapp?appId=20000067",
            "weixin://dl/business/?t=abc123",
            "tbopen://m.taobao.com/tbopen/index.html",
            "snssdk1128://aweme/detail/7123456789",
            "snssdk://open",
            "bilibili://video/12345",
            "tel:10086"
        )
        for (url in hijackUrls) {
            assertTrue("Expected blocked: $url", VideoSniffer.isBlockedPopupOrHijack(url, "video.example.com"))
            assertTrue(
                "Expected blocked even with allowHttpPopups=true: $url",
                VideoSniffer.isBlockedPopupOrHijack(url, "video.example.com", allowHttpPopups = true)
            )
        }
    }

    @Test
    fun isBlockedPopupOrHijack_blocksShadyPopupDomainsAndCrossSiteApk() {
        assertTrue(VideoSniffer.isBlockedPopupOrHijack("https://popads.net/pop?id=99", "video.example.com"))
        assertTrue(VideoSniffer.isBlockedPopupOrHijack("https://ads.doubleclick.net/click?x=1", "video.example.com"))
        assertTrue(VideoSniffer.isBlockedPopupOrHijack("https://cdn.propellerads.com/go", "video.example.com"))
        assertTrue(VideoSniffer.isBlockedPopupOrHijack("https://exoclick.com/redirect", "video.example.com"))
        assertTrue(VideoSniffer.isBlockedPopupOrHijack("https://popup.shady.xyz/offer", "video.example.com"))
        assertTrue(
            VideoSniffer.isBlockedPopupOrHijack(
                "https://dl.random-site.xyz/fake-player.apk",
                "video.example.com"
            )
        )
    }

    @Test
    fun isBlockedPopupOrHijack_popupTabModeAllowsHttpRedirectsButStillBlocksApk() {
        // In v2.0.0 multi-window popup mode, HTTP(S) popup tabs are allowed to load so
        // the user can close them and return to the parent playback tab without an ad loop.
        assertFalse(
            VideoSniffer.isBlockedPopupOrHijack(
                "https://popads.net/pop?id=99",
                "video.example.com",
                allowHttpPopups = true
            )
        )
        assertFalse(
            VideoSniffer.isBlockedPopupOrHijack(
                "https://sponsor.example.net/ads/promo",
                "video.example.com",
                allowHttpPopups = true
            )
        )
        // Drive-by APK downloads and non-http schemes remain strictly blocked!
        assertTrue(
            VideoSniffer.isBlockedPopupOrHijack(
                "https://dl.random-site.xyz/fake-player.apk",
                "video.example.com",
                allowHttpPopups = true
            )
        )
    }

    @Test
    fun isBlockedPopupOrHijack_allowsLegitimateNavigation() {
        assertFalse(VideoSniffer.isBlockedPopupOrHijack("https://video.example.com/watch/123", "video.example.com"))
        assertFalse(VideoSniffer.isBlockedPopupOrHijack("https://m.bilibili.com/video/BV1xx411c7mD", "www.bilibili.com"))
        assertFalse(VideoSniffer.isBlockedPopupOrHijack("https://www.bing.com/search?q=movie", null))
        assertFalse(VideoSniffer.isBlockedPopupOrHijack("about:blank", "video.example.com"))
    }

    // ---- looksLikeUrl & normalizeInputUrl ----

    @Test
    fun looksLikeUrl_distinguishesUrlsFromSearchQueries() {
        assertTrue(VideoSniffer.looksLikeUrl("https://example.com"))
        assertTrue(VideoSniffer.looksLikeUrl("m.bilibili.com/video/BV123"))
        assertTrue(VideoSniffer.looksLikeUrl("192.168.1.10:8080/nas"))
        assertTrue(VideoSniffer.looksLikeUrl("localhost:3000"))

        assertFalse(VideoSniffer.looksLikeUrl("kotlin"))
        assertFalse(VideoSniffer.looksLikeUrl("funny cat video 4k"))
        assertFalse(VideoSniffer.looksLikeUrl("流浪地球 4K"))
        assertFalse(VideoSniffer.looksLikeUrl("   "))
    }

    @Test
    fun normalizeInputUrl_normalizesDomainsIpsAndSearchQueries() {
        assertEquals(
            "https://example.com/watch?v=1",
            VideoSniffer.normalizeInputUrl("  https://example.com/watch?v=1  ")
        )
        assertEquals(
            "http://192.168.1.5:8080/video",
            VideoSniffer.normalizeInputUrl("http://192.168.1.5:8080/video")
        )
        assertEquals(
            "https://example.com",
            VideoSniffer.normalizeInputUrl("example.com")
        )
        assertEquals(
            "https://m.bilibili.com/video/BV123?p=1",
            VideoSniffer.normalizeInputUrl("  m.bilibili.com/video/BV123?p=1 ")
        )
        assertEquals(
            "http://192.168.1.10:8080/nas",
            VideoSniffer.normalizeInputUrl("192.168.1.10:8080/nas")
        )
        assertEquals(
            "http://localhost:3000",
            VideoSniffer.normalizeInputUrl("localhost:3000")
        )
        val searchUrl = VideoSniffer.normalizeInputUrl("funny cat video 4k")
        assertTrue(searchUrl.startsWith("https://www.bing.com/search?q="))
        assertTrue(searchUrl.contains("funny"))
        assertTrue(searchUrl.contains("4k"))

        val singleWordSearch = VideoSniffer.normalizeInputUrl("kotlin")
        assertEquals("https://www.bing.com/search?q=kotlin", singleWordSearch)

        val baiduSearch = VideoSniffer.normalizeInputUrl(
            "android compose",
            searchTemplate = "https://www.baidu.com/s?wd=%s"
        )
        assertEquals("https://www.baidu.com/s?wd=android+compose", baiduSearch)

        assertEquals("", VideoSniffer.normalizeInputUrl("   "))
    }

    // ---- mergeStreams ----

    @Test
    fun mergeStreams_deduplicatesAndMergesHeadersAndTitle() {
        val url = "https://cdn.example.com/hls/master.m3u8"
        val first = SniffedVideo(
            url = url,
            title = "",
            mimeHint = "hls",
            headers = mapOf("Cookie" to "sid=123", "User-Agent" to "UA1"),
            detectedAtMs = 1000L
        )
        val second = SniffedVideo(
            url = " $url ",
            title = "Episode 1",
            mimeHint = "hls",
            headers = mapOf("Referer" to "https://example.com/watch", "User-Agent" to "UA2"),
            detectedAtMs = 2000L
        )

        val merged = VideoSniffer.mergeStreams(listOf(first), second)
        assertEquals(1, merged.size)
        val result = merged.first()
        assertEquals(url, result.url)
        assertEquals("Episode 1", result.title)
        assertEquals("sid=123", result.headers["Cookie"])
        assertEquals("https://example.com/watch", result.headers["Referer"])
        assertEquals("UA2", result.headers["User-Agent"])
        assertEquals(2000L, result.detectedAtMs)
    }

    @Test
    fun mergeStreams_ranksHlsMasterAboveSecondaryHlsAndRawClips() {
        val preview = SniffedVideo(
            url = "https://cdn.example.com/video/preview.mp4",
            mimeHint = "mp4",
            detectedAtMs = 5000L
        )
        val rawMp4 = SniffedVideo(
            url = "https://cdn.example.com/video/clip.mp4",
            mimeHint = "mp4",
            detectedAtMs = 4000L
        )
        val subHls = SniffedVideo(
            url = "https://cdn.example.com/hls/720p/chunklist.m3u8",
            mimeHint = "hls",
            detectedAtMs = 3000L
        )
        val masterHls = SniffedVideo(
            url = "https://cdn.example.com/hls/master.m3u8",
            mimeHint = "hls",
            detectedAtMs = 2000L
        )

        var list = emptyList<SniffedVideo>()
        list = VideoSniffer.mergeStreams(list, preview)
        list = VideoSniffer.mergeStreams(list, rawMp4)
        list = VideoSniffer.mergeStreams(list, subHls)
        list = VideoSniffer.mergeStreams(list, masterHls)

        assertEquals(4, list.size)
        assertEquals(masterHls.url, list[0].url)
        assertEquals(subHls.url, list[1].url)
        assertEquals(rawMp4.url, list[2].url)
        assertEquals(preview.url, list[3].url)
    }

    @Test
    fun mergeStreams_capsAtTwelveNewestStreams() {
        var list = emptyList<SniffedVideo>()
        for (i in 1..20) {
            list = VideoSniffer.mergeStreams(
                list,
                SniffedVideo(
                    url = "https://cdn.example.com/video/clip_$i.mp4",
                    mimeHint = "mp4",
                    detectedAtMs = i * 1000L
                )
            )
        }
        assertEquals(VideoSniffer.MAX_STREAMS, list.size)
        assertEquals("https://cdn.example.com/video/clip_20.mp4", list.first().url)
        assertEquals("https://cdn.example.com/video/clip_9.mp4", list.last().url)
    }

    @Test
    fun videoHookJs_containsExpectedBridgeAndVideoInspection() {
        assertTrue(VideoSniffer.VIDEO_HOOK_JS.contains("ScrubSniffer.onVideoFound"))
        assertTrue(VideoSniffer.VIDEO_HOOK_JS.contains("currentSrc"))
        assertTrue(VideoSniffer.VIDEO_HOOK_JS.contains("querySelectorAll('video')"))
        assertTrue(VideoSniffer.VIDEO_HOOK_JS.contains("querySelectorAll('source')"))
    }
}
