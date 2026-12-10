package com.pomorlyk.scrubbrowser.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

class SettingsStore(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _bookmarks = MutableStateFlow(loadBookmarks())
    val bookmarks: StateFlow<List<Bookmark>> = _bookmarks.asStateFlow()

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        var updated = _settings.value
        _settings.update { current ->
            updated = sanitizeSettings(transform(current))
            updated
        }
        saveSettings(updated)
    }

    fun addBookmark(title: String, url: String) {
        val cleanUrl = url.trim()
        if (cleanUrl.isBlank()) return
        val cleanTitle = title.trim().ifBlank { cleanUrl }
        var updated = _bookmarks.value
        _bookmarks.update { current ->
            val filtered = current.filterNot { it.url.equals(cleanUrl, ignoreCase = true) }
            updated = listOf(Bookmark(title = cleanTitle, url = cleanUrl)) + filtered
            updated
        }
        saveBookmarks(updated)
    }

    fun removeBookmark(url: String) {
        val cleanUrl = url.trim()
        var updated = _bookmarks.value
        _bookmarks.update { current ->
            updated = current.filterNot { it.url.equals(cleanUrl, ignoreCase = true) }
            updated
        }
        saveBookmarks(updated)
    }

    fun resetBarPositions() {
        val defaults = AppSettings()
        updateSettings { current ->
            current.copy(
                barPosCover = defaults.barPosCover,
                barPosWide = defaults.barPosWide
            )
        }
    }

    private fun sanitizeSettings(s: AppSettings): AppSettings {
        return s.copy(
            secondsPerScreen = s.secondsPerScreen.coerceIn(15, 300),
            barWidthDp = s.barWidthDp.coerceIn(220, 520),
            barScale = s.barScale.coerceIn(0.8f, 1.35f),
            barPosCover = BarPosition(
                xPct = s.barPosCover.xPct.coerceIn(0f, 100f),
                yPct = s.barPosCover.yPct.coerceIn(0f, 100f)
            ),
            barPosWide = BarPosition(
                xPct = s.barPosWide.xPct.coerceIn(0f, 100f),
                yPct = s.barPosWide.yPct.coerceIn(0f, 100f)
            ),
            maxCacheMb = s.maxCacheMb.coerceIn(256, 16384),
            defaultSpeed = s.defaultSpeed.coerceIn(0.25f, 4.0f)
        )
    }

    private fun loadSettings(): AppSettings {
        val defaults = AppSettings()
        val aspectName = prefs.getString(KEY_ASPECT_MODE, defaults.aspectMode.name)
        val aspectMode = runCatching {
            AspectMode.valueOf(aspectName ?: defaults.aspectMode.name)
        }.getOrDefault(defaults.aspectMode)

        return sanitizeSettings(
            AppSettings(
                gestureEnabled = prefs.getBoolean(KEY_GESTURE_ENABLED, defaults.gestureEnabled),
                secondsPerScreen = prefs.getInt(KEY_SECONDS_PER_SCREEN, defaults.secondsPerScreen),
                barWidthDp = prefs.getInt(KEY_BAR_WIDTH_DP, defaults.barWidthDp),
                barScale = prefs.getFloat(KEY_BAR_SCALE, defaults.barScale),
                barLocked = prefs.getBoolean(KEY_BAR_LOCKED, defaults.barLocked),
                barPosCover = BarPosition(
                    xPct = prefs.getFloat(KEY_BAR_POS_COVER_X, defaults.barPosCover.xPct),
                    yPct = prefs.getFloat(KEY_BAR_POS_COVER_Y, defaults.barPosCover.yPct)
                ),
                barPosWide = BarPosition(
                    xPct = prefs.getFloat(KEY_BAR_POS_WIDE_X, defaults.barPosWide.xPct),
                    yPct = prefs.getFloat(KEY_BAR_POS_WIDE_Y, defaults.barPosWide.yPct)
                ),
                wifiFullPrefetch = prefs.getBoolean(KEY_WIFI_FULL_PREFETCH, defaults.wifiFullPrefetch),
                cellularPrefetch = prefs.getBoolean(KEY_CELLULAR_PREFETCH, defaults.cellularPrefetch),
                maxCacheMb = prefs.getInt(KEY_MAX_CACHE_MB, defaults.maxCacheMb),
                defaultSpeed = prefs.getFloat(KEY_DEFAULT_SPEED, defaults.defaultSpeed),
                aspectMode = aspectMode
            )
        )
    }

    private fun saveSettings(s: AppSettings) {
        prefs.edit()
            .putBoolean(KEY_GESTURE_ENABLED, s.gestureEnabled)
            .putInt(KEY_SECONDS_PER_SCREEN, s.secondsPerScreen)
            .putInt(KEY_BAR_WIDTH_DP, s.barWidthDp)
            .putFloat(KEY_BAR_SCALE, s.barScale)
            .putBoolean(KEY_BAR_LOCKED, s.barLocked)
            .putFloat(KEY_BAR_POS_COVER_X, s.barPosCover.xPct)
            .putFloat(KEY_BAR_POS_COVER_Y, s.barPosCover.yPct)
            .putFloat(KEY_BAR_POS_WIDE_X, s.barPosWide.xPct)
            .putFloat(KEY_BAR_POS_WIDE_Y, s.barPosWide.yPct)
            .putBoolean(KEY_WIFI_FULL_PREFETCH, s.wifiFullPrefetch)
            .putBoolean(KEY_CELLULAR_PREFETCH, s.cellularPrefetch)
            .putInt(KEY_MAX_CACHE_MB, s.maxCacheMb)
            .putFloat(KEY_DEFAULT_SPEED, s.defaultSpeed)
            .putString(KEY_ASPECT_MODE, s.aspectMode.name)
            .apply()
    }

    private fun loadBookmarks(): List<Bookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    if (url.isNotEmpty()) {
                        val title = obj.optString("title", url).ifBlank { url }
                        add(Bookmark(title = title, url = url))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun saveBookmarks(list: List<Bookmark>) {
        val array = JSONArray()
        for (item in list) {
            val obj = JSONObject()
            obj.put("title", item.title)
            obj.put("url", item.url)
            array.put(obj)
        }
        prefs.edit().putString(KEY_BOOKMARKS_JSON, array.toString()).apply()
    }

    private companion object {
        const val PREFS_NAME = "scrub_browser_prefs"

        const val KEY_GESTURE_ENABLED = "gesture_enabled"
        const val KEY_SECONDS_PER_SCREEN = "seconds_per_screen"
        const val KEY_BAR_WIDTH_DP = "bar_width_dp"
        const val KEY_BAR_SCALE = "bar_scale"
        const val KEY_BAR_LOCKED = "bar_locked"
        const val KEY_BAR_POS_COVER_X = "bar_pos_cover_x"
        const val KEY_BAR_POS_COVER_Y = "bar_pos_cover_y"
        const val KEY_BAR_POS_WIDE_X = "bar_pos_wide_x"
        const val KEY_BAR_POS_WIDE_Y = "bar_pos_wide_y"
        const val KEY_WIFI_FULL_PREFETCH = "wifi_full_prefetch"
        const val KEY_CELLULAR_PREFETCH = "cellular_prefetch"
        const val KEY_MAX_CACHE_MB = "max_cache_mb"
        const val KEY_DEFAULT_SPEED = "default_speed"
        const val KEY_ASPECT_MODE = "aspect_mode"
        const val KEY_BOOKMARKS_JSON = "bookmarks_json"
    }
}
