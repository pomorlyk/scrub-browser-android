package com.pomorlyk.scrubbrowser.data

import java.util.UUID

enum class SpaceId(val dirName: String) {
    NORMAL("space_normal"),
    HIDDEN("space_hidden")
}

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

data class SearchEngine(
    val id: String,
    val name: String,
    val queryUrlTemplate: String
) {
    companion object {
        val BUILT_IN_SEARCH_ENGINES: List<SearchEngine> = listOf(
            SearchEngine("baidu", "百度", "https://www.baidu.com/s?wd=%s"),
            SearchEngine("bing", "Bing", "https://www.bing.com/search?q=%s"),
            SearchEngine("google", "Google", "https://www.google.com/search?q=%s"),
            SearchEngine("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
            SearchEngine("yandex", "Yandex", "https://yandex.com/search/?text=%s")
        )
    }
}

data class SniffedVideo(
    val url: String,
    val title: String = "",
    val mimeHint: String = "",
    val headers: Map<String, String> = emptyMap(),
    val detectedAtMs: Long = System.currentTimeMillis()
)

data class TabGroup(
    val id: String,
    val name: String,
    val colorHex: Long = 0xFF4CC9F0L,
    val isCollapsed: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class BrowserTabRecord(
    val id: String,
    val url: String = "",
    val pageTitle: String = "",
    val customTitle: String = "",
    val groupId: String? = null,
    val thumbnailPath: String? = null,
    val isPopupChildOfTabId: String? = null,
    val lastAccessedMs: Long = System.currentTimeMillis()
) {
    val displayTitle: String
        get() = customTitle.ifBlank {
            pageTitle.ifBlank {
                if (url.isBlank()) "新标签页" else url
            }
        }
}

data class BookmarkFolder(
    val id: String,
    val name: String,
    val isCollapsed: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class Bookmark(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val url: String,
    val folderId: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class HistoryEntry(
    val url: String,
    val title: String,
    val visitedAtMs: Long = System.currentTimeMillis()
)

data class SearchHistoryEntry(
    val query: String,
    val engineId: String,
    val searchedAtMs: Long = System.currentTimeMillis()
)

data class BarPosition(
    val xPct: Float,
    val yPct: Float
)

enum class AspectMode {
    FIT,
    FILL
}

data class AppSettings(
    val gestureEnabled: Boolean = true,
    val secondsPerScreen: Int = 90,
    val barWidthDp: Int = 340,
    val barScale: Float = 1.0f,
    val barLocked: Boolean = false,
    val barPosCover: BarPosition = BarPosition(50f, 86f),
    val barPosWide: BarPosition = BarPosition(76f, 86f),
    val wifiFullPrefetch: Boolean = true,
    val cellularPrefetch: Boolean = false,
    val maxCacheMb: Int = 4096,
    val defaultSpeed: Float = 1.0f,
    val aspectMode: AspectMode = AspectMode.FIT,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val incognitoNormal: Boolean = false,
    val incognitoHidden: Boolean = false,
    val searchEngineId: String = "bing",
    val customSearchName: String = "",
    val customSearchTemplate: String = "",
    val hiddenPin: String = "",
    val hiddenAutoLockOnBackground: Boolean = true,
    val popupNewTabEnabled: Boolean = true,
    val barTapToSeek: Boolean = false
)
