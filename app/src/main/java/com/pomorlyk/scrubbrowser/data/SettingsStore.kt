package com.pomorlyk.scrubbrowser.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import java.io.File
import java.net.URLEncoder

class SettingsStore(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences = appContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE
    )

    private val normalRepo: SpaceRepository = SpaceRepository(
        rootDir = File(appContext.filesDir, SpaceId.NORMAL.dirName),
        spaceId = SpaceId.NORMAL
    )

    private val hiddenRepo: SpaceRepository = SpaceRepository(
        rootDir = File(appContext.filesDir, SpaceId.HIDDEN.dirName),
        spaceId = SpaceId.HIDDEN
    )

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _activeSpace = MutableStateFlow(SpaceId.NORMAL)
    val activeSpace: StateFlow<SpaceId> = _activeSpace.asStateFlow()

    // Legacy convenience accessor delegated to NORMAL space repository
    val bookmarks: StateFlow<List<Bookmark>>
        get() = normalRepo.bookmarks

    init {
        migrateLegacyBookmarksIfNeeded()
    }

    fun switchSpace(space: SpaceId) {
        _activeSpace.value = space
    }

    fun repoFor(space: SpaceId): SpaceRepository = when (space) {
        SpaceId.NORMAL -> normalRepo
        SpaceId.HIDDEN -> hiddenRepo
    }

    fun currentRepo(): SpaceRepository = repoFor(_activeSpace.value)

    fun isCurrentSpaceIncognito(): Boolean {
        val s = _settings.value
        return when (_activeSpace.value) {
            SpaceId.NORMAL -> s.incognitoNormal
            SpaceId.HIDDEN -> s.incognitoHidden
        }
    }

    fun activeSearchEngine(): SearchEngine = resolveActiveSearchEngine(_settings.value)

    fun buildSearchUrl(query: String): String = buildSearchUrl(activeSearchEngine(), query)

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        var updated = _settings.value
        _settings.update { current ->
            updated = sanitizeSettings(transform(current))
            updated
        }
        saveSettings(updated)
    }

    fun addBookmark(title: String, url: String) {
        normalRepo.addBookmark(title = title, url = url)
    }

    fun removeBookmark(url: String) {
        normalRepo.removeBookmarkByUrl(url)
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

    private fun migrateLegacyBookmarksIfNeeded() {
        val legacyRaw = prefs.getString(KEY_LEGACY_BOOKMARKS_JSON, null) ?: return
        if (normalRepo.bookmarks.value.isEmpty()) {
            runCatching {
                val array = JSONArray(legacyRaw)
                for (i in array.length() - 1 downTo 0) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    if (url.isNotEmpty()) {
                        val title = obj.optString("title", url).ifBlank { url }
                        normalRepo.addBookmark(title = title, url = url)
                    }
                }
            }
        }
        prefs.edit().remove(KEY_LEGACY_BOOKMARKS_JSON).apply()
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
            defaultSpeed = s.defaultSpeed.coerceIn(0.25f, 4.0f),
            searchEngineId = s.searchEngineId.trim().ifBlank { "bing" },
            customSearchName = s.customSearchName.trim(),
            customSearchTemplate = s.customSearchTemplate.trim(),
            hiddenPin = s.hiddenPin.trim().take(8)
        )
    }

    private fun loadSettings(): AppSettings {
        val defaults = AppSettings()
        val aspectName = prefs.getString(KEY_ASPECT_MODE, defaults.aspectMode.name)
        val aspectMode = runCatching {
            AspectMode.valueOf(aspectName ?: defaults.aspectMode.name)
        }.getOrDefault(defaults.aspectMode)

        val themeName = prefs.getString(KEY_THEME_MODE, defaults.themeMode.name)
        val themeMode = runCatching {
            ThemeMode.valueOf(themeName ?: defaults.themeMode.name)
        }.getOrDefault(defaults.themeMode)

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
                aspectMode = aspectMode,
                themeMode = themeMode,
                incognitoNormal = prefs.getBoolean(KEY_INCOGNITO_NORMAL, defaults.incognitoNormal),
                incognitoHidden = prefs.getBoolean(KEY_INCOGNITO_HIDDEN, defaults.incognitoHidden),
                searchEngineId = prefs.getString(KEY_SEARCH_ENGINE_ID, defaults.searchEngineId)
                    ?: defaults.searchEngineId,
                customSearchName = prefs.getString(KEY_CUSTOM_SEARCH_NAME, defaults.customSearchName)
                    ?: defaults.customSearchName,
                customSearchTemplate = prefs.getString(KEY_CUSTOM_SEARCH_TEMPLATE, defaults.customSearchTemplate)
                    ?: defaults.customSearchTemplate,
                hiddenPin = prefs.getString(KEY_HIDDEN_PIN, defaults.hiddenPin) ?: defaults.hiddenPin,
                hiddenAutoLockOnBackground = prefs.getBoolean(
                    KEY_HIDDEN_AUTO_LOCK,
                    defaults.hiddenAutoLockOnBackground
                ),
                popupNewTabEnabled = prefs.getBoolean(KEY_POPUP_NEW_TAB, defaults.popupNewTabEnabled),
                barTapToSeek = prefs.getBoolean(KEY_BAR_TAP_TO_SEEK, defaults.barTapToSeek)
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
            .putString(KEY_THEME_MODE, s.themeMode.name)
            .putBoolean(KEY_INCOGNITO_NORMAL, s.incognitoNormal)
            .putBoolean(KEY_INCOGNITO_HIDDEN, s.incognitoHidden)
            .putString(KEY_SEARCH_ENGINE_ID, s.searchEngineId)
            .putString(KEY_CUSTOM_SEARCH_NAME, s.customSearchName)
            .putString(KEY_CUSTOM_SEARCH_TEMPLATE, s.customSearchTemplate)
            .putString(KEY_HIDDEN_PIN, s.hiddenPin)
            .putBoolean(KEY_HIDDEN_AUTO_LOCK, s.hiddenAutoLockOnBackground)
            .putBoolean(KEY_POPUP_NEW_TAB, s.popupNewTabEnabled)
            .putBoolean(KEY_BAR_TAP_TO_SEEK, s.barTapToSeek)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "scrub_browser_prefs"

        private const val KEY_GESTURE_ENABLED = "gesture_enabled"
        private const val KEY_SECONDS_PER_SCREEN = "seconds_per_screen"
        private const val KEY_BAR_WIDTH_DP = "bar_width_dp"
        private const val KEY_BAR_SCALE = "bar_scale"
        private const val KEY_BAR_LOCKED = "bar_locked"
        private const val KEY_BAR_POS_COVER_X = "bar_pos_cover_x"
        private const val KEY_BAR_POS_COVER_Y = "bar_pos_cover_y"
        private const val KEY_BAR_POS_WIDE_X = "bar_pos_wide_x"
        private const val KEY_BAR_POS_WIDE_Y = "bar_pos_wide_y"
        private const val KEY_WIFI_FULL_PREFETCH = "wifi_full_prefetch"
        private const val KEY_CELLULAR_PREFETCH = "cellular_prefetch"
        private const val KEY_MAX_CACHE_MB = "max_cache_mb"
        private const val KEY_DEFAULT_SPEED = "default_speed"
        private const val KEY_ASPECT_MODE = "aspect_mode"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_INCOGNITO_NORMAL = "incognito_normal"
        private const val KEY_INCOGNITO_HIDDEN = "incognito_hidden"
        private const val KEY_SEARCH_ENGINE_ID = "search_engine_id"
        private const val KEY_CUSTOM_SEARCH_NAME = "custom_search_name"
        private const val KEY_CUSTOM_SEARCH_TEMPLATE = "custom_search_template"
        private const val KEY_HIDDEN_PIN = "hidden_pin"
        private const val KEY_HIDDEN_AUTO_LOCK = "hidden_auto_lock_on_background"
        private const val KEY_POPUP_NEW_TAB = "popup_new_tab_enabled"
        private const val KEY_BAR_TAP_TO_SEEK = "bar_tap_to_seek"
        private const val KEY_LEGACY_BOOKMARKS_JSON = "bookmarks_json"

        const val CUSTOM_ENGINE_ID = "custom"

        fun resolveActiveSearchEngine(settings: AppSettings): SearchEngine {
            if (settings.searchEngineId == CUSTOM_ENGINE_ID &&
                settings.customSearchTemplate.trim().isNotEmpty()
            ) {
                return SearchEngine(
                    id = CUSTOM_ENGINE_ID,
                    name = settings.customSearchName.trim().ifBlank { "自定义" },
                    queryUrlTemplate = settings.customSearchTemplate.trim()
                )
            }
            return SearchEngine.BUILT_IN_SEARCH_ENGINES.firstOrNull {
                it.id.equals(settings.searchEngineId, ignoreCase = true)
            } ?: SearchEngine.BUILT_IN_SEARCH_ENGINES.first { it.id == "bing" }
        }

        fun buildSearchUrl(engine: SearchEngine, query: String): String {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val template = engine.queryUrlTemplate.trim()
            return if (template.contains("%s")) {
                template.replace("%s", encoded)
            } else {
                "$template$encoded"
            }
        }
    }
}
