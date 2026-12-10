package com.pomorlyk.scrubbrowser.data

data class SniffedVideo(
    val url: String,
    val title: String = "",
    val mimeHint: String = "",
    val headers: Map<String, String> = emptyMap(),
    val detectedAtMs: Long = System.currentTimeMillis()
)

data class Bookmark(
    val title: String,
    val url: String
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
    val aspectMode: AspectMode = AspectMode.FIT
)
