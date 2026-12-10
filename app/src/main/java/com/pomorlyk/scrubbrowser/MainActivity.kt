package com.pomorlyk.scrubbrowser

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.pomorlyk.scrubbrowser.browser.BrowserScreen
import com.pomorlyk.scrubbrowser.data.SettingsStore
import com.pomorlyk.scrubbrowser.data.SniffedVideo
import com.pomorlyk.scrubbrowser.data.SpaceId
import com.pomorlyk.scrubbrowser.data.ThemeMode
import com.pomorlyk.scrubbrowser.player.PlayerScreen
import java.lang.ref.WeakReference

private val ScrubDarkColorScheme = darkColorScheme(
    primary = Color(0xFF4CC9F0),
    onPrimary = Color(0xFF002433),
    primaryContainer = Color(0xFF0C4A6E),
    onPrimaryContainer = Color(0xFFE0F2FE),
    secondary = Color(0xFF818CF8),
    onSecondary = Color(0xFF1E1B4B),
    background = Color(0xFF0D0E12),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF15171F),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E212D),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = Color(0xFF2D3142)
)

private val ScrubLightColorScheme = lightColorScheme(
    primary = Color(0xFF0284C7),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = Color(0xFF4F46E5),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE2E8F0),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1)
)

private val ScrubHiddenDarkColorScheme = darkColorScheme(
    primary = Color(0xFFA855F7),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF4C1D95),
    onPrimaryContainer = Color(0xFFF3E8FF),
    secondary = Color(0xFFC084FC),
    onSecondary = Color(0xFF2E1065),
    background = Color(0xFF110D1A),
    onBackground = Color(0xFFF5F3FF),
    surface = Color(0xFF1A1426),
    onSurface = Color(0xFFF5F3FF),
    surfaceVariant = Color(0xFF251D36),
    onSurfaceVariant = Color(0xFFC4B5FD),
    outline = Color(0xFF3B2D59)
)

private val ScrubHiddenLightColorScheme = lightColorScheme(
    primary = Color(0xFFA855F7),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFF3E8FF),
    onPrimaryContainer = Color(0xFF581C87),
    secondary = Color(0xFFC084FC),
    onSecondary = Color(0xFF2E1065),
    background = Color(0xFFF6F2FF),
    onBackground = Color(0xFF1E1033),
    surface = Color(0xFFEFE8FF),
    onSurface = Color(0xFF1E1033),
    surfaceVariant = Color(0xFFE4D8FF),
    onSurfaceVariant = Color(0xFF5B4580),
    outline = Color(0xFFD0BEF2)
)

class MainActivity : ComponentActivity() {

    private lateinit var settingsStore: SettingsStore

    private var activeVideo by mutableStateOf<SniffedVideo?>(null)
    private var pendingUrl by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        settingsStore = SettingsStore(applicationContext)
        handleIncomingIntent(intent)

        setContent {
            val appSettings by settingsStore.settings.collectAsState()
            val activeSpace by settingsStore.activeSpace.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val useDarkTheme = when (appSettings.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }
            val colorScheme = when {
                activeSpace == SpaceId.HIDDEN && useDarkTheme -> ScrubHiddenDarkColorScheme
                activeSpace == SpaceId.HIDDEN && !useDarkTheme -> ScrubHiddenLightColorScheme
                useDarkTheme -> ScrubDarkColorScheme
                else -> ScrubLightColorScheme
            }
            val isPlayingNative = activeVideo != null

            LaunchedEffect(useDarkTheme, isPlayingNative) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                val lightBars = !useDarkTheme && !isPlayingNative
                controller.isAppearanceLightStatusBars = lightBars
                controller.isAppearanceLightNavigationBars = lightBars
            }

            MaterialTheme(colorScheme = colorScheme) {
                val pausedWebViews = remember { mutableListOf<Pair<WeakReference<WebView>, Int>>() }

                LaunchedEffect(isPlayingNative) {
                    if (isPlayingNative) {
                        pausedWebViews.clear()
                        collectWebViews(window.decorView).forEach { webView ->
                            pausedWebViews.add(WeakReference(webView) to webView.visibility)
                            webView.onPause()
                            if (webView.visibility == View.VISIBLE) {
                                webView.visibility = View.INVISIBLE
                            }
                        }
                    } else {
                        restoreSystemChromeForBrowser()
                        pausedWebViews.forEach { (ref, prevVisibility) ->
                            ref.get()?.let { webView ->
                                webView.visibility = prevVisibility
                                webView.onResume()
                            }
                        }
                        pausedWebViews.clear()
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    // Keep BrowserScreen alive in composition so multi-tab WebViews persist across playback.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.systemBars)
                    ) {
                        BrowserScreen(
                            settingsStore = settingsStore,
                            initialUrl = pendingUrl,
                            onConsumeInitialUrl = { pendingUrl = null },
                            onPlayVideo = { video -> activeVideo = video }
                        )
                    }

                    val currentVideo = activeVideo
                    if (currentVideo != null) {
                        BackHandler {
                            closePlayer()
                        }
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = Color.Black
                        ) {
                            PlayerScreen(
                                video = currentVideo,
                                settingsStore = settingsStore,
                                onBack = { closePlayer() }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (settingsStore.activeSpace.value == SpaceId.HIDDEN &&
            settingsStore.settings.value.hiddenAutoLockOnBackground &&
            activeVideo == null
        ) {
            settingsStore.switchSpace(SpaceId.NORMAL)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun closePlayer() {
        activeVideo = null
        restoreSystemChromeForBrowser()
    }

    private fun restoreSystemChromeForBrowser() {
        if (requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        WindowCompat.getInsetsController(window, window.decorView)
            .show(WindowInsetsCompat.Type.systemBars())
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                if (sharedText.isNotEmpty()) {
                    val extractedUrl = URL_REGEX.find(sharedText)?.value ?: sharedText
                    activeVideo = null
                    pendingUrl = extractedUrl
                }
            }

            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                val mimeType = intent.type.orEmpty().lowercase()
                val scheme = uri.scheme.orEmpty().lowercase()
                val uriStr = uri.toString()
                val lowerPath = uri.path.orEmpty().lowercase()

                val isDirectVideo = mimeType.startsWith("video/") ||
                    scheme == "content" ||
                    scheme == "file" ||
                    lowerPath.endsWith(".m3u8") ||
                    lowerPath.endsWith(".mp4") ||
                    lowerPath.endsWith(".webm") ||
                    lowerPath.endsWith(".mkv") ||
                    lowerPath.endsWith(".mov")

                if (isDirectVideo) {
                    val mimeHint = when {
                        scheme == "content" || scheme == "file" -> "local"
                        mimeType.contains("mpegurl") || lowerPath.endsWith(".m3u8") -> "hls"
                        mimeType.contains("webm") || lowerPath.endsWith(".webm") -> "webm"
                        else -> "mp4"
                    }
                    activeVideo = SniffedVideo(
                        url = uriStr,
                        title = resolveDisplayName(uri),
                        mimeHint = mimeHint
                    )
                } else if (scheme == "http" || scheme == "https") {
                    activeVideo = null
                    pendingUrl = uriStr
                }
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        if (uri.scheme.equals("content", ignoreCase = true)) {
            runCatching {
                contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = cursor.getString(idx)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "Video"
    }

    private fun collectWebViews(root: View?): List<WebView> {
        if (root == null) return emptyList()
        val result = mutableListOf<WebView>()
        fun traverse(view: View) {
            if (view is WebView) {
                result.add(view)
                return
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    traverse(view.getChildAt(i))
                }
            }
        }
        traverse(root)
        return result
    }

    private companion object {
        val URL_REGEX = Regex("https?://[^\\s\"'<>]+", RegexOption.IGNORE_CASE)
    }
}
