package com.pomorlyk.scrubbrowser.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pomorlyk.scrubbrowser.data.Bookmark
import com.pomorlyk.scrubbrowser.data.BrowserTabRecord
import com.pomorlyk.scrubbrowser.data.HistoryEntry
import com.pomorlyk.scrubbrowser.data.SearchEngine
import com.pomorlyk.scrubbrowser.data.SearchHistoryEntry
import com.pomorlyk.scrubbrowser.data.SettingsStore
import com.pomorlyk.scrubbrowser.data.SniffedVideo
import com.pomorlyk.scrubbrowser.data.SpaceId
import com.pomorlyk.scrubbrowser.data.SpaceRepository
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.Executors

private val AccentGold = Color(0xFFFBBF24)
private val TakeoverPillBg = Color(0xE8162033)
private val TakeoverPillBorder = Color(0x7060A5FA)
private val PopupBannerBg = Color(0xFFF59E0B)
private val PopupBannerText = Color(0xFF1A1100)
private val PrivacyViolet = Color(0xFFA855F7)
private val PrivacyVioletLight = Color(0xFFC084FC)
private val PrivacyDarkTint = Color(0xFF151022)
private val PrivacyLightTint = Color(0xFFF2EAFF)

private val HTTP_URL_EXTRACT_REGEX =
    Regex("https?://[^\\s<>\"'\\u4e00-\\u9fff]+", RegexOption.IGNORE_CASE)

/**
 * Video-specialized multi-tab browser (v2.0.0) featuring:
 * - Dual strictly isolated spaces (NORMAL & HIDDEN) with disguised Settings entry
 * - Always-present bottom 2-tab bar (「标签组」 / 「收藏」) with parabolic drop-in animations
 * - Chrome-style collapsible real-thumbnail tab groups + individual webpage renaming + LRU WebView cache
 * - Real multi-window window.open child-tab support with 1-tap return banner (fixes ad-redirect loops)
 * - Minimalist search-box homepage with switchable search engines & isolated search/browsing history
 * - Automatic HLS/MP4/WebM stream sniffing + fullscreen native takeover + local video picker
 */
@Composable
fun BrowserScreen(
    settingsStore: SettingsStore,
    initialUrl: String?,
    onConsumeInitialUrl: () -> Unit,
    onPlayVideo: (SniffedVideo) -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    val session = remember(activity) {
        if (activity != null) {
            BrowserRuntimeRegistry.getOrCreate(activity)
        } else {
            BrowserRuntimeSession(context)
        }
    }
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val webViewBgArgb = colors.background.toArgb()

    val activeSpace by settingsStore.activeSpace.collectAsState()
    val appSettings by settingsStore.settings.collectAsState()

    val latestOnPlayVideo by rememberUpdatedState(onPlayVideo)
    val latestSettings by rememberUpdatedState(appSettings)
    val latestSpace by rememberUpdatedState(activeSpace)
    val latestWebViewBg by rememberUpdatedState(webViewBgArgb)

    // Keep global session providers & space-transition cleanup outside key(activeSpace)
    SideEffect {
        session.popupNewTabEnabledProvider = { latestSettings.popupNewTabEnabled }
        session.isIncognitoForSpaceProvider = { space ->
            when (space) {
                SpaceId.NORMAL -> latestSettings.incognitoNormal
                SpaceId.HIDDEN -> latestSettings.incognitoHidden
            }
        }
        session.webViewBgColorProvider = { latestWebViewBg }
    }

    // Handle space transitions (including MainActivity.onStop auto-lock HIDDEN -> NORMAL)
    var previousSpace by remember { mutableStateOf(activeSpace) }
    LaunchedEffect(activeSpace) {
        if (previousSpace != activeSpace) {
            val outgoing = previousSpace
            val outgoingIncognito = when (outgoing) {
                SpaceId.NORMAL -> latestSettings.incognitoNormal
                SpaceId.HIDDEN -> latestSettings.incognitoHidden
            }
            session.captureActiveThumbnail(outgoing, settingsStore.repoFor(outgoing))
            session.detachAndPauseSpace(outgoing)
            // Strict cookie isolation when leaving Hidden Space or an Incognito space
            if (outgoing == SpaceId.HIDDEN || outgoingIncognito) {
                session.clearCookiesAndStorage()
            }
            previousSpace = activeSpace
        }
        settingsStore.repoFor(activeSpace).ensureAtLeastOneTab()
    }

    // Propagate popupNewTabEnabled toggle dynamically to live WebViews
    LaunchedEffect(appSettings.popupNewTabEnabled) {
        session.updateMultipleWindowsSetting(appSettings.popupNewTabEnabled)
    }

    // Lifecycle cleanup
    DisposableEffect(session, activity) {
        onDispose {
            if (activity == null) {
                session.destroyAll()
            } else {
                session.detachAndPauseAll()
            }
        }
    }

    val openLocalVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val displayName = resolveDocumentDisplayName(context, uri)
            val currentSpace = latestSpace
            session.pauseActiveWebViewMedia(
                currentSpace,
                settingsStore.repoFor(currentSpace).activeTabId.value
            )
            latestOnPlayVideo(
                SniffedVideo(
                    url = uri.toString(),
                    title = displayName,
                    mimeHint = "local"
                )
            )
        }
    }

    val launchLocalPicker = {
        openLocalVideoLauncher.launch(arrayOf("video/*"))
    }

    // Strictly isolate all space-scoped StateFlow collectors, LaunchedEffects, and modals via key(activeSpace)
    // so frame 0 after a space switch initializes synchronously from the target repo with zero cross-space leak.
    key(activeSpace) {
        val repo = remember(activeSpace) { settingsStore.repoFor(activeSpace) }

        val tabs by repo.tabs.collectAsState()
        val activeTabId by repo.activeTabId.collectAsState()
        val groups by repo.groups.collectAsState()
        val bookmarks by repo.bookmarks.collectAsState()
        val bookmarkFolders by repo.bookmarkFolders.collectAsState()
        val history by repo.history.collectAsState()
        val searchHistory by repo.searchHistory.collectAsState()

        val isCurrentIncognito = when (activeSpace) {
            SpaceId.NORMAL -> appSettings.incognitoNormal
            SpaceId.HIDDEN -> appSettings.incognitoHidden
        }
        val activeEngine = remember(
            appSettings.searchEngineId,
            appSettings.customSearchName,
            appSettings.customSearchTemplate
        ) {
            SettingsStore.resolveActiveSearchEngine(appSettings)
        }

        // Ensure current space always has at least one persisted tab
        LaunchedEffect(repo, tabs.isEmpty()) {
            if (tabs.isEmpty()) {
                repo.ensureAtLeastOneTab()
            }
        }

        val activeTabRecord: BrowserTabRecord? = remember(tabs, activeTabId) {
            tabs.firstOrNull { it.id == activeTabId } ?: tabs.firstOrNull()
        }
        val isHomeTab = activeTabRecord == null ||
            (activeTabRecord.url.isBlank() && activeTabRecord.isPopupChildOfTabId == null)

        // Space-local UI state (resets automatically on space switch / background auto-lock)
        var urlInput by remember { mutableStateOf(activeTabRecord?.url.orEmpty()) }
        var isUrlFocused by remember { mutableStateOf(false) }
        var openHubSection by remember { mutableStateOf<HubSection?>(null) }
        var showSettingsDialog by remember { mutableStateOf(false) }
        var showStreamMenu by remember { mutableStateOf(false) }

        // Coordinates & drop-in animations
        var starButtonCenter by remember { mutableStateOf(Offset.Zero) }
        var urlBarCenter by remember { mutableStateOf(Offset.Zero) }
        var groupsTabCenter by remember { mutableStateOf(Offset.Zero) }
        var bookmarksTabCenter by remember { mutableStateOf(Offset.Zero) }
        var dropEventCounter by remember { mutableLongStateOf(1L) }
        var activeDropEvent by remember { mutableStateOf<DropInEvent?>(null) }

        val groupsBounce = remember { Animatable(1f) }
        val bookmarksBounce = remember { Animatable(1f) }

        val emitDropIn: (DropTarget, String, Offset) -> Unit = { target, label, start ->
            val nextId = dropEventCounter++
            activeDropEvent = DropInEvent(
                id = nextId,
                target = target,
                label = label,
                startOffset = start
            )
        }

        SideEffect {
            session.onPlayVideoCallback = { video ->
                session.pauseActiveWebViewMedia(activeSpace, activeTabRecord?.id)
                latestOnPlayVideo(video)
            }
            session.onTabAddedDropHint = { label ->
                emitDropIn(DropTarget.TAB_GROUPS, label, urlBarCenter)
            }
        }

        // Defense-in-depth: ensure active tab truly belongs to activeSpace's repo before loading its WebView
        LaunchedEffect(activeSpace, activeTabRecord?.id, activeTabRecord?.url) {
            val record = activeTabRecord
            if (record != null &&
                record.url.isNotBlank() &&
                repo.spaceId == activeSpace &&
                repo.tabs.value.any { it.id == record.id }
            ) {
                session.ensureLiveRuntime(
                    space = activeSpace,
                    record = record,
                    repo = repo
                )
            }
        }

        val focusRequester = remember { FocusRequester() }
        val focusManager = LocalFocusManager.current
        val keyboardController = LocalSoftwareKeyboardController.current

        // Sync address bar text with active tab URL
        LaunchedEffect(activeTabRecord?.id, activeTabRecord?.url, isUrlFocused) {
            if (!isUrlFocused) {
                urlInput = activeTabRecord?.url.orEmpty()
            }
        }

        // Consume external intents (ACTION_SEND / ACTION_VIEW)
        LaunchedEffect(initialUrl, activeSpace) {
            val raw = initialUrl?.trim().orEmpty()
            if (raw.isNotEmpty()) {
                val extracted = extractSharedUrlOrInput(raw)
                val targetUrl = if (VideoSniffer.looksLikeUrl(extracted)) {
                    VideoSniffer.normalizeInputUrl(extracted)
                } else {
                    settingsStore.buildSearchUrl(extracted)
                }
                if (targetUrl.isNotEmpty()) {
                    val current = repo.ensureAtLeastOneTab()
                    if (current.url.isBlank()) {
                        session.loadUrlInTab(activeSpace, current.id, targetUrl, repo)
                    } else {
                        val created = repo.createTab(url = targetUrl, groupId = current.groupId, select = true)
                        session.loadUrlInTab(activeSpace, created.id, targetUrl, repo)
                        emitDropIn(DropTarget.TAB_GROUPS, VideoSniffer.extractHost(targetUrl) ?: "新标签", urlBarCenter)
                    }
                }
                onConsumeInitialUrl()
            }
        }

    val submitAddressOrSearch: (String) -> Unit = { rawInput ->
        val trimmed = rawInput.trim()
        if (trimmed.isNotEmpty()) {
            val targetUrl = if (VideoSniffer.looksLikeUrl(trimmed)) {
                VideoSniffer.normalizeInputUrl(trimmed)
            } else {
                if (!settingsStore.isCurrentSpaceIncognito()) {
                    repo.recordSearch(trimmed, activeEngine.id)
                }
                settingsStore.buildSearchUrl(trimmed)
            }
            if (targetUrl.isNotEmpty()) {
                urlInput = targetUrl
                focusManager.clearFocus()
                keyboardController?.hide()
                val current = activeTabRecord ?: repo.ensureAtLeastOneTab()
                session.loadUrlInTab(activeSpace, current.id, targetUrl, repo)
            }
        }
    }

    // Observe live runtime state for current tab
    @Suppress("UNUSED_VARIABLE")
    val poolVersion = session.poolVersion(activeSpace)
    val activeRuntime = activeTabRecord?.let { session.getLiveRuntime(activeSpace, it.id) }
    val sniffedCounts = session.sniffedCountsForSpace(activeSpace)

    val canHandleBack = session.customFullscreenView != null ||
        showSettingsDialog ||
        openHubSection != null ||
        showStreamMenu ||
        !isHomeTab

    BackHandler(enabled = canHandleBack) {
        when {
            session.customFullscreenView != null -> session.exitCustomFullscreen()
            showSettingsDialog -> showSettingsDialog = false
            showStreamMenu -> showStreamMenu = false
            openHubSection != null -> openHubSection = null
            activeRuntime?.webView?.canGoBack() == true -> activeRuntime.webView.goBack()
            activeTabRecord != null && activeTabRecord.isPopupChildOfTabId != null -> {
                val id = activeTabRecord.id
                session.closeTabRuntime(activeSpace, id)
                repo.closeTab(id)
            }
            activeTabRecord != null && activeTabRecord.url.isNotBlank() -> {
                session.navigateTabToHome(activeSpace, activeTabRecord.id, repo)
            }
        }
    }

    val currentUrl = activeTabRecord?.url.orEmpty()
    val isBookmarked = currentUrl.isNotBlank() &&
        bookmarks.any { it.url.equals(currentUrl, ignoreCase = true) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact Top Bar
            BrowserTopBar(
                urlInput = urlInput,
                onUrlInputChange = { urlInput = it },
                isUrlFocused = isUrlFocused,
                onUrlFocusChange = { isUrlFocused = it },
                focusRequester = focusRequester,
                onSubmitUrl = { submitAddressOrSearch(urlInput) },
                canGoBack = !isHomeTab,
                onBackClick = {
                    when {
                        activeRuntime?.webView?.canGoBack() == true -> activeRuntime.webView.goBack()
                        activeTabRecord != null && activeTabRecord.isPopupChildOfTabId != null -> {
                            val id = activeTabRecord.id
                            session.closeTabRuntime(activeSpace, id)
                            repo.closeTab(id)
                        }
                        activeTabRecord != null && !isHomeTab -> {
                            session.navigateTabToHome(activeSpace, activeTabRecord.id, repo)
                        }
                    }
                },
                isLoading = activeRuntime?.isLoading == true,
                isHome = isHomeTab,
                onReloadOrStopClick = {
                    val rt = activeRuntime ?: return@BrowserTopBar
                    if (rt.isLoading) {
                        rt.webView.stopLoading()
                        rt.isLoading = false
                    } else {
                        rt.sniffedVideos = emptyList()
                        rt.webView.reload()
                    }
                },
                isBookmarked = isBookmarked,
                isIncognito = isCurrentIncognito,
                isHiddenSpace = activeSpace == SpaceId.HIDDEN,
                onBookmarkToggle = {
                    if (currentUrl.isBlank()) {
                        openHubSection = HubSection.BOOKMARKS
                    } else if (isBookmarked) {
                        repo.removeBookmarkByUrl(currentUrl)
                    } else {
                        val title = activeTabRecord?.displayTitle?.takeIf { it.isNotBlank() }
                            ?: VideoSniffer.extractHost(currentUrl)
                            ?: currentUrl
                        repo.addBookmark(title = title, url = currentUrl)
                        emitDropIn(
                            DropTarget.BOOKMARKS,
                            VideoSniffer.extractHost(currentUrl) ?: title,
                            starButtonCenter
                        )
                    }
                },
                onLocalVideoClick = launchLocalPicker,
                onSettingsClick = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    showSettingsDialog = true
                },
                onStarPositioned = { starButtonCenter = it },
                onUrlBarPositioned = { urlBarCenter = it }
            )

            // Slim Loading Progress Bar
            if (activeRuntime?.isLoading == true && activeRuntime.progress in 1..99) {
                LinearProgressIndicator(
                    progress = { activeRuntime.progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = colors.primary,
                    trackColor = colors.surface
                )
            } else {
                HorizontalDivider(thickness = 0.5.dp, color = colors.outline.copy(alpha = 0.5f))
            }

            // Prominent 1-Tap Return Banner when viewing a window.open popup child tab (fixes ad-redirect loops!)
            val popupParentId = activeTabRecord?.isPopupChildOfTabId
            if (activeTabRecord != null && popupParentId != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = PopupBannerBg,
                    shadowElevation = 4.dp,
                    onClick = {
                        val closingId = activeTabRecord.id
                        session.closeTabRuntime(activeSpace, closingId)
                        repo.closeTab(closingId)
                    }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "← 返回原播放页（并关闭此跳转页）",
                            color = PopupBannerText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Main Content Area (Homepage Search Dashboard OR Live Tab WebView) + Hub Overlay
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                if (!isHomeTab) {
                    if (activeRuntime != null) {
                        val targetWebView = activeRuntime.webView
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx -> FrameLayout(ctx) },
                            onRelease = { container -> container.removeAllViews() },
                            update = { container ->
                                if (container.childCount != 1 || container.getChildAt(0) !== targetWebView) {
                                    container.removeAllViews()
                                    (targetWebView.parent as? ViewGroup)?.removeView(targetWebView)
                                    container.addView(
                                        targetWebView,
                                        FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                    )
                                }
                            }
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(colors.background)
                        )
                    }
                } else {
                    HomeSearchDashboard(
                        activeEngine = activeEngine,
                        customSearchName = appSettings.customSearchName,
                        hasCustomSearch = appSettings.customSearchTemplate.isNotBlank(),
                        isIncognito = isCurrentIncognito,
                        isHiddenSpace = activeSpace == SpaceId.HIDDEN,
                        searchHistory = searchHistory,
                        history = history,
                        bookmarks = bookmarks,
                        onSelectEngine = { engineId ->
                            settingsStore.updateSettings { it.copy(searchEngineId = engineId) }
                        },
                        onSubmitSearchOrUrl = submitAddressOrSearch,
                        onRemoveSearchHistory = { entry -> repo.removeSearchEntry(entry.query) },
                        onClearSearchHistory = { repo.clearSearchHistory() },
                        onOpenHistoryEntry = { entry ->
                            val current = activeTabRecord ?: repo.ensureAtLeastOneTab()
                            session.loadUrlInTab(activeSpace, current.id, entry.url, repo)
                        },
                        onRemoveHistoryEntry = { entry -> repo.removeHistoryEntry(entry.url) },
                        onClearHistory = { repo.clearHistory() },
                        onOpenBookmark = { bm ->
                            val current = activeTabRecord ?: repo.ensureAtLeastOneTab()
                            session.loadUrlInTab(activeSpace, current.id, bm.url, repo)
                        },
                        onOpenAllBookmarks = { openHubSection = HubSection.BOOKMARKS },
                        onOpenLocalVideo = launchLocalPicker
                    )
                }

                // Floating bottom-right frosted pill: ▶ 原生接管 + stream picker dropdown
                val detectedStreams = activeRuntime?.sniffedVideos.orEmpty()
                if (!isHomeTab &&
                    detectedStreams.isNotEmpty() &&
                    openHubSection == null &&
                    session.customFullscreenView == null
                ) {
                    NativeTakeoverPill(
                        streams = detectedStreams,
                        tabTitle = activeTabRecord?.displayTitle.orEmpty(),
                        menuExpanded = showStreamMenu,
                        onMenuExpandedChange = { showStreamMenu = it },
                        onSelectStream = { stream ->
                            showStreamMenu = false
                            session.pauseActiveWebViewMedia(activeSpace, activeTabRecord?.id)
                            latestOnPlayVideo(
                                stream.withFallbackTitle(activeTabRecord?.displayTitle.orEmpty())
                            )
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 14.dp)
                    )
                }

                // Scrim + Hub Drawer (docked right above the always-present Bottom 2-Tab Bar)
                androidx.compose.animation.AnimatedVisibility(
                    visible = openHubSection != null,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0x99000000))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { openHubSection = null }
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = openHubSection != null,
                    enter = slideInVertically(initialOffsetY = { it }),
                    exit = slideOutVertically(targetOffsetY = { it }),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    val sectionToShow = openHubSection ?: HubSection.GROUPS
                    BrowserHubDrawer(
                        section = sectionToShow,
                        repo = repo,
                        tabs = tabs,
                        activeTabId = activeTabRecord?.id,
                        groups = groups,
                        bookmarks = bookmarks,
                        bookmarkFolders = bookmarkFolders,
                        sniffedCountByTabId = sniffedCounts,
                        thumbnailRefreshTick = session.thumbnailTick(activeSpace),
                        onSelectTab = { targetTabId ->
                            val outgoingId = activeTabRecord?.id
                            if (outgoingId != null && outgoingId != targetTabId) {
                                session.captureThumbnailNow(activeSpace, outgoingId, repo)
                                session.pauseTab(activeSpace, outgoingId)
                            }
                            repo.selectTab(targetTabId)
                            session.resumeTab(activeSpace, targetTabId)
                            openHubSection = null
                        },
                        onCloseTab = { tabId ->
                            session.closeTabRuntime(activeSpace, tabId)
                            repo.closeTab(tabId)
                            if (repo.tabs.value.isEmpty()) {
                                repo.ensureAtLeastOneTab()
                            }
                        },
                        onCreateTab = { targetGroupId ->
                            activeTabRecord?.id?.let { outgoingId ->
                                session.captureThumbnailNow(activeSpace, outgoingId, repo)
                                session.pauseTab(activeSpace, outgoingId)
                            }
                            val created = repo.createTab(
                                url = "",
                                groupId = targetGroupId,
                                select = true
                            )
                            val groupName = groups.firstOrNull { it.id == targetGroupId }?.name ?: "新标签"
                            emitDropIn(DropTarget.TAB_GROUPS, groupName, urlBarCenter)
                            if (created.url.isBlank()) {
                                openHubSection = null
                            }
                        },
                        onMoveTabToGroup = { tabId, targetGroupId ->
                            repo.moveTabToGroup(tabId, targetGroupId)
                            val groupName = groups.firstOrNull { it.id == targetGroupId }?.name ?: "已移动"
                            emitDropIn(DropTarget.TAB_GROUPS, groupName, urlBarCenter)
                        },
                        onDeleteGroup = { groupId, closeTabs ->
                            if (closeTabs) {
                                tabs.filter { it.groupId == groupId }.forEach { t ->
                                    session.closeTabRuntime(activeSpace, t.id)
                                }
                            }
                            repo.deleteGroup(groupId, closeTabs)
                            if (repo.tabs.value.isEmpty()) {
                                repo.ensureAtLeastOneTab()
                            }
                        },
                        onOpenBookmarkCurrentTab = { bookmark ->
                            val current = activeTabRecord ?: repo.ensureAtLeastOneTab()
                            session.loadUrlInTab(activeSpace, current.id, bookmark.url, repo)
                            openHubSection = null
                        },
                        onOpenBookmarkNewTab = { bookmark ->
                            activeTabRecord?.id?.let { outgoingId ->
                                session.captureThumbnailNow(activeSpace, outgoingId, repo)
                                session.pauseTab(activeSpace, outgoingId)
                            }
                            val created = repo.createTab(url = bookmark.url, select = true)
                            session.loadUrlInTab(activeSpace, created.id, bookmark.url, repo)
                            emitDropIn(DropTarget.TAB_GROUPS, bookmark.title, urlBarCenter)
                            openHubSection = null
                        },
                        onAddBookmarkUrl = { title, rawUrl, folderId ->
                            val normalized = VideoSniffer.normalizeInputUrl(rawUrl)
                            if (normalized.isNotEmpty()) {
                                val cleanTitle = title.trim().ifBlank {
                                    VideoSniffer.extractHost(normalized) ?: normalized
                                }
                                repo.addBookmark(title = cleanTitle, url = normalized, folderId = folderId)
                                emitDropIn(DropTarget.BOOKMARKS, cleanTitle, starButtonCenter)
                            }
                        },
                        onDismiss = { openHubSection = null },
                        modifier = Modifier.fillMaxHeight(0.84f)
                    )
                }
            }

            // Always-Present Bottom 2-Tab Bar (「标签组」 | + | 「收藏」)
            BrowserBottomNavBar(
                tabCount = tabs.size,
                bookmarkCount = bookmarks.size,
                activeHubSection = openHubSection,
                groupsBounceScale = groupsBounce.value,
                bookmarksBounceScale = bookmarksBounce.value,
                isHiddenSpace = activeSpace == SpaceId.HIDDEN,
                onGroupsTabClick = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    if (openHubSection == HubSection.GROUPS) {
                        openHubSection = null
                    } else {
                        activeTabRecord?.id?.let { id ->
                            session.captureThumbnailNow(activeSpace, id, repo)
                        }
                        openHubSection = HubSection.GROUPS
                    }
                },
                onBookmarksTabClick = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    openHubSection = if (openHubSection == HubSection.BOOKMARKS) {
                        null
                    } else {
                        HubSection.BOOKMARKS
                    }
                },
                onQuickNewTabClick = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    activeTabRecord?.id?.let { outgoingId ->
                        session.captureThumbnailNow(activeSpace, outgoingId, repo)
                        session.pauseTab(activeSpace, outgoingId)
                    }
                    repo.createTab(
                        url = "",
                        groupId = activeTabRecord?.groupId,
                        select = true
                    )
                    openHubSection = null
                    emitDropIn(DropTarget.TAB_GROUPS, "新标签页", urlBarCenter)
                },
                onGroupsTargetPositioned = { groupsTabCenter = it },
                onBookmarksTargetPositioned = { bookmarksTabCenter = it }
            )
        }

        // Parabolic Drop-In Arc Animation Overlay (flies star/tab into bottom 收藏 / 标签组 tab)
        DropInArcOverlay(
            event = activeDropEvent,
            groupsTargetOffset = groupsTabCenter,
            bookmarksTargetOffset = bookmarksTabCenter,
            onLanded = { target ->
                scope.launch {
                    when (target) {
                        DropTarget.TAB_GROUPS -> playTabBounce(groupsBounce)
                        DropTarget.BOOKMARKS -> playTabBounce(bookmarksBounce)
                    }
                }
            },
            onFinished = { finishedId ->
                if (activeDropEvent?.id == finishedId) {
                    activeDropEvent = null
                }
            }
        )

        // Normal web fullscreen fallback (when no sniffed stream is available yet)
        val fullscreenView = session.customFullscreenView
        if (fullscreenView != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx -> FrameLayout(ctx) },
                    onRelease = { container -> container.removeAllViews() },
                    update = { container ->
                        if (container.childCount != 1 || container.getChildAt(0) !== fullscreenView) {
                            container.removeAllViews()
                            (fullscreenView.parent as? ViewGroup)?.removeView(fullscreenView)
                            container.addView(
                                fullscreenView,
                                FrameLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            )
                        }
                    }
                )
            }
        }
    }

        if (showSettingsDialog) {
            BrowserSettingsDialog(
                settingsStore = settingsStore,
                activeSpace = activeSpace,
                repo = repo,
                onDismiss = { showSettingsDialog = false },
                onOpenUrl = { targetUrl ->
                    val current = activeTabRecord ?: repo.ensureAtLeastOneTab()
                    session.loadUrlInTab(activeSpace, current.id, targetUrl, repo)
                },
                onClearWebCache = {
                    session.clearCacheForSpace(activeSpace)
                },
                onSpaceSwitched = { nextSpace ->
                    settingsStore.switchSpace(nextSpace)
                }
            )
        }
    }
}

@Composable
private fun BrowserTopBar(
    urlInput: String,
    onUrlInputChange: (String) -> Unit,
    isUrlFocused: Boolean,
    onUrlFocusChange: (Boolean) -> Unit,
    focusRequester: FocusRequester,
    onSubmitUrl: () -> Unit,
    canGoBack: Boolean,
    onBackClick: () -> Unit,
    isLoading: Boolean,
    isHome: Boolean,
    onReloadOrStopClick: () -> Unit,
    isBookmarked: Boolean,
    isIncognito: Boolean,
    isHiddenSpace: Boolean,
    onBookmarkToggle: () -> Unit,
    onLocalVideoClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onStarPositioned: (Offset) -> Unit,
    onUrlBarPositioned: (Offset) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val topBarBg = if (isHiddenSpace) {
        if (isDark) PrivacyDarkTint else PrivacyLightTint
    } else {
        colors.surface
    }
    val barAccent = if (isHiddenSpace) PrivacyViolet else colors.primary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(topBarBg)
            .statusBarsPadding()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // Back
        IconButton(
            onClick = onBackClick,
            enabled = canGoBack,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = if (canGoBack) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.size(19.dp)
            )
        }

        // Reload / Stop
        IconButton(
            onClick = onReloadOrStopClick,
            enabled = !isHome,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                contentDescription = if (isLoading) "停止加载" else "刷新",
                tint = if (!isHome) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.size(18.dp)
            )
        }

        // Compact Privacy Space Badge (visible at a glance while browsing any webpage)
        if (isHiddenSpace) {
            Surface(
                shape = RoundedCornerShape(7.dp),
                color = PrivacyViolet,
                modifier = Modifier.padding(end = 2.dp)
            ) {
                Text(
                    text = "隐私",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }

        // Compact URL Input Field
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .onGloballyPositioned { coords ->
                    onUrlBarPositioned(coords.boundsInRoot().center)
                },
            shape = RoundedCornerShape(11.dp),
            color = colors.surfaceVariant.copy(alpha = 0.72f),
            border = BorderStroke(
                width = 1.dp,
                color = when {
                    isUrlFocused -> barAccent
                    isHiddenSpace -> PrivacyViolet.copy(alpha = 0.5f)
                    else -> colors.outline.copy(alpha = 0.55f)
                }
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = when {
                        isIncognito -> Icons.Rounded.VisibilityOff
                        urlInput.isBlank() -> Icons.Rounded.Search
                        else -> Icons.Rounded.Public
                    },
                    contentDescription = null,
                    tint = if (isUrlFocused || isIncognito || isHiddenSpace) barAccent else colors.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (urlInput.isEmpty()) {
                        Text(
                            text = when {
                                isHiddenSpace -> "隐私空间 · 输入网址或搜索..."
                                isIncognito -> "无痕浏览 · 输入网址或搜索..."
                                else -> "输入网址或搜索..."
                            },
                            color = colors.onSurfaceVariant,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = urlInput,
                        onValueChange = onUrlInputChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = colors.onSurface,
                            fontSize = 12.5.sp
                        ),
                        cursorBrush = SolidColor(barAccent),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go
                        ),
                        keyboardActions = KeyboardActions(
                            onGo = { onSubmitUrl() }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .onFocusChanged { onUrlFocusChange(it.isFocused) }
                    )
                }
                if (isUrlFocused && urlInput.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "清除地址",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onUrlInputChange("") }
                    )
                }
            }
        }

        // Bookmark Star Toggle (tracks position for drop-in animation)
        IconButton(
            onClick = onBookmarkToggle,
            modifier = Modifier
                .size(32.dp)
                .onGloballyPositioned { coords ->
                    onStarPositioned(coords.boundsInRoot().center)
                }
        ) {
            Icon(
                imageVector = if (isBookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = if (isBookmarked) "取消收藏" else "收藏网页",
                tint = if (isBookmarked) AccentGold else colors.onSurfaceVariant,
                modifier = Modifier.size(19.dp)
            )
        }

        // Local Video Picker Button
        IconButton(
            onClick = onLocalVideoClick,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.VideoLibrary,
                contentDescription = "打开本地视频",
                tint = colors.primary,
                modifier = Modifier.size(19.dp)
            )
        }

        // Browser Settings Button
        IconButton(
            onClick = onSettingsClick,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = "浏览器设置",
                tint = colors.onSurface,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeSearchDashboard(
    activeEngine: SearchEngine,
    customSearchName: String,
    hasCustomSearch: Boolean,
    isIncognito: Boolean,
    isHiddenSpace: Boolean,
    searchHistory: List<SearchHistoryEntry>,
    history: List<HistoryEntry>,
    bookmarks: List<Bookmark>,
    onSelectEngine: (String) -> Unit,
    onSubmitSearchOrUrl: (String) -> Unit,
    onRemoveSearchHistory: (SearchHistoryEntry) -> Unit,
    onClearSearchHistory: () -> Unit,
    onOpenHistoryEntry: (HistoryEntry) -> Unit,
    onRemoveHistoryEntry: (HistoryEntry) -> Unit,
    onClearHistory: () -> Unit,
    onOpenBookmark: (Bookmark) -> Unit,
    onOpenAllBookmarks: () -> Unit,
    onOpenLocalVideo: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val accent = if (isHiddenSpace) PrivacyViolet else colors.primary
    val accentDisplay = if (isHiddenSpace && isDark) PrivacyVioletLight else accent
    val homeBgModifier = if (isHiddenSpace) {
        val baseTint = if (isDark) PrivacyDarkTint else PrivacyLightTint
        Modifier.background(
            Brush.verticalGradient(
                listOf(
                    PrivacyViolet.copy(alpha = if (isDark) 0.18f else 0.14f),
                    baseTint,
                    colors.background
                )
            )
        )
    } else {
        Modifier.background(colors.background)
    }

    var searchText by remember { mutableStateOf("") }
    var engineMenuExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .then(homeBgModifier),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Minimalist Centered Header + Search Box with Switchable Search Engine Pill
        item(key = "home_search_hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (isHiddenSpace) "Scrub Browser · 隐私空间" else "Scrub Browser",
                    color = if (isHiddenSpace) accentDisplay else colors.onBackground,
                    fontSize = if (isHiddenSpace) 24.sp else 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                if (isHiddenSpace) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = PrivacyViolet.copy(alpha = if (isDark) 0.2f else 0.13f),
                        border = BorderStroke(1.dp, PrivacyViolet.copy(alpha = 0.6f))
                    ) {
                        Text(
                            text = "🔒 隐私独立模式 · 记录与收藏与主空间完全隔离",
                            color = if (isDark) PrivacyVioletLight else PrivacyViolet,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (isIncognito) "无痕浏览已开启 · 不保留搜索与浏览痕迹" else "极简搜索 · 视频嗅探与硬件精准拖放",
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
                Spacer(modifier = Modifier.height(18.dp))

                // Centered Search Bar with inline Switchable Engine Capsule
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .height(50.dp),
                    shape = RoundedCornerShape(25.dp),
                    color = colors.surface,
                    border = BorderStroke(
                        width = if (isHiddenSpace) 1.5.dp else 1.2.dp,
                        color = if (isHiddenSpace) PrivacyViolet else colors.primary.copy(alpha = 0.55f)
                    ),
                    shadowElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 8.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Switchable Search Engine Capsule
                        Box {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = if (isHiddenSpace) {
                                    PrivacyViolet.copy(alpha = if (isDark) 0.25f else 0.16f)
                                } else {
                                    colors.primaryContainer
                                },
                                border = if (isHiddenSpace) {
                                    BorderStroke(0.8.dp, PrivacyViolet.copy(alpha = 0.6f))
                                } else {
                                    null
                                },
                                onClick = { engineMenuExpanded = true }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = activeEngine.name,
                                        color = if (isHiddenSpace) accentDisplay else colors.onPrimaryContainer,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "切换搜索引擎",
                                        tint = if (isHiddenSpace) accentDisplay else colors.onPrimaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = engineMenuExpanded,
                                onDismissRequest = { engineMenuExpanded = false }
                            ) {
                                SearchEngine.BUILT_IN_SEARCH_ENGINES.forEach { engine ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = engine.name,
                                                fontWeight = if (engine.id == activeEngine.id) {
                                                    FontWeight.Bold
                                                } else {
                                                    FontWeight.Normal
                                                }
                                            )
                                        },
                                        onClick = {
                                            engineMenuExpanded = false
                                            onSelectEngine(engine.id)
                                        }
                                    )
                                }
                                if (hasCustomSearch) {
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = customSearchName.ifBlank { "自定义搜索" },
                                                fontWeight = if (activeEngine.id == SettingsStore.CUSTOM_ENGINE_ID) {
                                                    FontWeight.Bold
                                                } else {
                                                    FontWeight.Normal
                                                }
                                            )
                                        },
                                        onClick = {
                                            engineMenuExpanded = false
                                            onSelectEngine(SettingsStore.CUSTOM_ENGINE_ID)
                                        }
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        // Search Text Input
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (searchText.isEmpty()) {
                                Text(
                                    text = if (isHiddenSpace) {
                                        "隐私搜索（仅保存在隐私空间）..."
                                    } else {
                                        "使用 ${activeEngine.name} 搜索或输入网址..."
                                    },
                                    color = colors.onSurfaceVariant,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = searchText,
                                onValueChange = { searchText = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = colors.onSurface,
                                    fontSize = 14.sp
                                ),
                                cursorBrush = SolidColor(accent),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        if (searchText.trim().isNotEmpty()) {
                                            onSubmitSearchOrUrl(searchText)
                                        }
                                    }
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        // Submit Search Icon Button
                        Surface(
                            shape = CircleShape,
                            color = accent,
                            onClick = {
                                if (searchText.trim().isNotEmpty()) {
                                    onSubmitSearchOrUrl(searchText)
                                }
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "搜索",
                                    tint = if (isHiddenSpace) Color.White else colors.onPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Quick Action Row: Open Local Video Pill
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.75f),
                        border = BorderStroke(0.9.dp, colors.primary.copy(alpha = 0.45f)),
                        onClick = onOpenLocalVideo
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "打开本地视频",
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    if (isIncognito) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = colors.primaryContainer.copy(alpha = 0.65f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VisibilityOff,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "无痕中",
                                    color = colors.onPrimaryContainer,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        // Search History Chips (isolated to current space)
        if (searchHistory.isNotEmpty()) {
            item(key = "home_search_history") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "搜索记录",
                            color = colors.onBackground,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(
                            onClick = onClearSearchHistory,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(text = "清空", color = colors.onSurfaceVariant, fontSize = 12.sp)
                        }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        searchHistory.take(12).forEach { entry ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = colors.surfaceVariant.copy(alpha = 0.65f),
                                border = BorderStroke(0.6.dp, colors.outline.copy(alpha = 0.45f)),
                                onClick = { onSubmitSearchOrUrl(entry.query) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 11.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = entry.query,
                                        color = colors.onSurface,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 180.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "删除搜索记录",
                                        tint = colors.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clickable { onRemoveSearchHistory(entry) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Pinned Bookmarks Preview (isolated to current space)
        if (bookmarks.isNotEmpty()) {
            item(key = "home_bookmarks_preview") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "快捷收藏",
                            color = colors.onBackground,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(
                            onClick = onOpenAllBookmarks,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(text = "全部 (${bookmarks.size}) ›", color = colors.primary, fontSize = 12.sp)
                        }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        bookmarks.take(8).forEach { bm ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = colors.surface,
                                border = BorderStroke(0.7.dp, colors.outline.copy(alpha = 0.5f)),
                                onClick = { onOpenBookmark(bm) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Star,
                                        contentDescription = null,
                                        tint = AccentGold,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = bm.title.ifBlank { VideoSniffer.extractHost(bm.url) ?: bm.url },
                                        color = colors.onSurface,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 150.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recent Browsing History (isolated to current space)
        if (history.isNotEmpty()) {
            item(key = "home_history_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "最近浏览",
                        color = colors.onBackground,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(
                        onClick = onClearHistory,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(text = "清空", color = colors.onSurfaceVariant, fontSize = 12.sp)
                    }
                }
            }
            items(
                items = history.take(8),
                key = { "hist_${it.url}_${it.visitedAtMs}" }
            ) { entry ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surface,
                    border = BorderStroke(0.6.dp, colors.outline.copy(alpha = 0.45f)),
                    onClick = { onOpenHistoryEntry(entry) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = entry.title.ifBlank { entry.url },
                                color = colors.onSurface,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = VideoSniffer.extractHost(entry.url) ?: entry.url,
                                color = colors.onSurfaceVariant,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onRemoveHistoryEntry(entry) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "移除记录",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NativeTakeoverPill(
    streams: List<SniffedVideo>,
    tabTitle: String,
    menuExpanded: Boolean,
    onMenuExpandedChange: (Boolean) -> Unit,
    onSelectStream: (SniffedVideo) -> Unit,
    modifier: Modifier = Modifier
) {
    val topStream = streams.firstOrNull() ?: return
    val colors = MaterialTheme.colorScheme

    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = TakeoverPillBg,
            border = BorderStroke(1.dp, TakeoverPillBorder),
            shadowElevation = 10.dp
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier
                        .clip(
                            if (streams.size > 1) {
                                RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp)
                            } else {
                                RoundedCornerShape(26.dp)
                            }
                        )
                        .clickable { onSelectStream(topStream) }
                        .padding(
                            start = 14.dp,
                            end = if (streams.size > 1) 10.dp else 16.dp,
                            top = 10.dp,
                            bottom = 10.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "▶ 原生接管",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (streams.size > 1) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0x5538BDF8))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = streams.size.toString(),
                                color = Color(0xFF7DD3FC),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (streams.size > 1) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(22.dp)
                            .background(TakeoverPillBorder.copy(alpha = 0.5f))
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp))
                            .clickable { onMenuExpandedChange(!menuExpanded) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "选择视频流",
                            tint = Color(0xFF7DD3FC),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { onMenuExpandedChange(false) },
            modifier = Modifier
                .widthIn(min = 240.dp, max = 320.dp)
                .background(colors.surface)
        ) {
            streams.forEachIndexed { index, stream ->
                val formatLabel = stream.mimeHint.ifBlank {
                    VideoSniffer.classifyVideoUrl(stream.url) ?: "video"
                }.uppercase(Locale.US)
                val badgeColor = when (formatLabel) {
                    "HLS" -> Color(0xFF38BDF8)
                    "MP4" -> Color(0xFF60A5FA)
                    else -> AccentGold
                }
                val fileLabel = remember(stream.url, stream.title, tabTitle) {
                    formatStreamLabel(stream, tabTitle)
                }
                val hostLabel = remember(stream.url) {
                    VideoSniffer.extractHost(stream.url) ?: stream.url
                }

                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(badgeColor.copy(alpha = 0.18f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = formatLabel,
                                    color = badgeColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (index == 0) "推荐 · $fileLabel" else "#${index + 1} · $fileLabel",
                                    color = colors.onSurface,
                                    fontSize = 12.sp,
                                    fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = hostLabel,
                                    color = colors.onSurfaceVariant,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    onClick = { onSelectStream(stream) }
                )
            }
        }
    }
}

/**
 * Per-tab live WebView runtime entry kept inside the per-space LRU pool.
 */
private class LiveTabRuntime(
    val tabId: String,
    val webView: WebView
) {
    var isLoading by mutableStateOf(false)
    var progress by mutableIntStateOf(0)
    var sniffedVideos by mutableStateOf<List<SniffedVideo>>(emptyList())

    @Volatile
    var lastPageUrl: String = ""

    @Volatile
    var lastPageTitle: String = ""
}

private class SpaceWebViewPool {
    val runtimes = LinkedHashMap<String, LiveTabRuntime>(16, 0.75f, true)
    val savedStates = mutableMapOf<String, Bundle>()
    var version by mutableIntStateOf(0)
    var thumbnailTick by mutableIntStateOf(0)
}

private class ScrubSnifferBridge(
    private val onVideoFoundCallback: (url: String, title: String) -> Unit
) {
    @JavascriptInterface
    fun onVideoFound(url: String?, title: String?) {
        val safeUrl = url?.trim().orEmpty()
        if (safeUrl.isEmpty()) return
        onVideoFoundCallback(safeUrl, title?.trim().orEmpty())
    }
}

/**
 * Activity-lifecycle-scoped runtime registry managing isolated per-space LRU WebView pools.
 */
private object BrowserRuntimeRegistry {
    private val sessions = mutableMapOf<Int, BrowserRuntimeSession>()

    fun getOrCreate(activity: ComponentActivity): BrowserRuntimeSession {
        val key = System.identityHashCode(activity)
        sessions[key]?.let { return it }

        val session = BrowserRuntimeSession(activity)
        sessions[key] = session

        activity.lifecycle.addObserver(object : LifecycleEventObserver {
            override fun onStateChanged(
                source: androidx.lifecycle.LifecycleOwner,
                event: Lifecycle.Event
            ) {
                if (event == Lifecycle.Event.ON_DESTROY) {
                    sessions.remove(key)?.destroyAll()
                    source.lifecycle.removeObserver(this)
                }
            }
        })
        return session
    }
}

private class BrowserRuntimeSession(
    private val context: Context
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val thumbExecutor = Executors.newSingleThreadExecutor()
    private val pools = mapOf(
        SpaceId.NORMAL to SpaceWebViewPool(),
        SpaceId.HIDDEN to SpaceWebViewPool()
    )

    var customFullscreenView by mutableStateOf<View?>(null)
    private var customFullscreenCallback: WebChromeClient.CustomViewCallback? = null

    var onPlayVideoCallback: ((SniffedVideo) -> Unit)? = null
    var popupNewTabEnabledProvider: () -> Boolean = { true }
    var isIncognitoForSpaceProvider: (SpaceId) -> Boolean = { false }
    var webViewBgColorProvider: () -> Int = { android.graphics.Color.parseColor("#0D0E12") }
    var onTabAddedDropHint: ((String) -> Unit)? = null

    private fun poolFor(space: SpaceId): SpaceWebViewPool = pools.getValue(space)

    fun poolVersion(space: SpaceId): Int = poolFor(space).version

    fun thumbnailTick(space: SpaceId): Int = poolFor(space).thumbnailTick

    fun getLiveRuntime(space: SpaceId, tabId: String): LiveTabRuntime? {
        return poolFor(space).runtimes[tabId]
    }

    fun sniffedCountsForSpace(space: SpaceId): Map<String, Int> {
        val map = HashMap<String, Int>()
        poolFor(space).runtimes.forEach { (id, rt) ->
            if (rt.sniffedVideos.isNotEmpty()) {
                map[id] = rt.sniffedVideos.size
            }
        }
        return map
    }

    fun ensureLiveRuntime(
        space: SpaceId,
        record: BrowserTabRecord,
        repo: SpaceRepository
    ): LiveTabRuntime? {
        if (repo.spaceId != space || repo.tabs.value.none { it.id == record.id }) {
            return null
        }
        val pool = poolFor(space)
        pool.runtimes[record.id]?.let { existing ->
            existing.webView.onResume()
            return existing
        }

        val runtime = createLiveRuntimeForTab(
            space = space,
            tabId = record.id,
            repo = repo,
            initialUrl = record.url,
            initialTitle = record.pageTitle
        )
        val restored = pool.savedStates.remove(record.id)?.let { bundle ->
            runtime.webView.restoreState(bundle) != null
        } ?: false

        if (!restored && record.url.isNotBlank()) {
            runtime.isLoading = true
            runtime.progress = 10
            runtime.webView.loadUrl(record.url)
        }
        evictIfNeeded(space, repo, protectedIds = setOfNotNull(record.id, record.isPopupChildOfTabId))
        return runtime
    }

    fun loadUrlInTab(
        space: SpaceId,
        tabId: String,
        url: String,
        repo: SpaceRepository
    ) {
        if (repo.spaceId != space || repo.tabs.value.none { it.id == tabId }) {
            return
        }
        val pool = poolFor(space)
        val record = repo.tabs.value.firstOrNull { it.id == tabId }
        val runtime = pool.runtimes[tabId] ?: createLiveRuntimeForTab(
            space = space,
            tabId = tabId,
            repo = repo,
            initialUrl = url,
            initialTitle = record?.pageTitle.orEmpty()
        )
        pool.savedStates.remove(tabId)
        runtime.lastPageUrl = url
        runtime.sniffedVideos = emptyList()
        runtime.isLoading = true
        runtime.progress = 10
        repo.updateTab(tabId) {
            it.copy(url = url, lastAccessedMs = System.currentTimeMillis())
        }
        runtime.webView.onResume()
        runtime.webView.loadUrl(url)
        evictIfNeeded(space, repo, protectedIds = setOfNotNull(tabId, record?.isPopupChildOfTabId))
    }

    fun navigateTabToHome(space: SpaceId, tabId: String, repo: SpaceRepository) {
        closeTabRuntime(space, tabId)
        repo.updateTab(tabId) {
            it.copy(
                url = "",
                pageTitle = "",
                thumbnailPath = null,
                isPopupChildOfTabId = null,
                lastAccessedMs = System.currentTimeMillis()
            )
        }
    }

    fun pauseTab(space: SpaceId, tabId: String) {
        poolFor(space).runtimes[tabId]?.webView?.onPause()
    }

    fun resumeTab(space: SpaceId, tabId: String) {
        poolFor(space).runtimes[tabId]?.webView?.onResume()
    }

    fun pauseActiveWebViewMedia(space: SpaceId, tabId: String?) {
        if (tabId == null) return
        val wv = poolFor(space).runtimes[tabId]?.webView ?: return
        wv.evaluateJavascript(
            "(function(){try{document.querySelectorAll('video,audio').forEach(function(m){try{m.pause();}catch(e){}});}catch(e){}})();",
            null
        )
        wv.onPause()
    }

    fun closeTabRuntime(space: SpaceId, tabId: String) {
        val pool = poolFor(space)
        pool.savedStates.remove(tabId)
        val removed = pool.runtimes.remove(tabId)
        if (removed != null) {
            destroyWebView(removed.webView)
            pool.version++
        }
    }

    fun updateMultipleWindowsSetting(enabled: Boolean) {
        pools.values.forEach { pool ->
            pool.runtimes.values.forEach { rt ->
                rt.webView.settings.setSupportMultipleWindows(enabled)
                rt.webView.settings.javaScriptCanOpenWindowsAutomatically = enabled
            }
        }
    }

    fun captureActiveThumbnail(space: SpaceId, repo: SpaceRepository) {
        val activeId = repo.activeTabId.value ?: return
        captureThumbnailNow(space, activeId, repo)
    }

    fun captureThumbnailNow(space: SpaceId, tabId: String, repo: SpaceRepository) {
        val runtime = poolFor(space).runtimes[tabId] ?: return
        val wv = runtime.webView
        val url = runtime.lastPageUrl
        if (url.isBlank() || url.equals("about:blank", ignoreCase = true)) return
        if (wv.width <= 0 || wv.height <= 0) return

        val targetWidth = THUMBNAIL_WIDTH_PX
        val scale = targetWidth.toFloat() / wv.width.toFloat()
        val targetHeight = (wv.height * scale).toInt().coerceIn(220, 420)

        val bitmap = runCatching {
            val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.RGB_565)
            val canvas = Canvas(bmp)
            canvas.drawColor(webViewBgColorProvider())
            canvas.scale(scale, scale)
            canvas.translate(-wv.scrollX.toFloat(), -wv.scrollY.toFloat())
            wv.draw(canvas)
            bmp
        }.getOrNull() ?: return

        thumbExecutor.execute {
            try {
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 70, out)
                val bytes = out.toByteArray()
                if (bytes.isNotEmpty()) {
                    repo.saveThumbnailBytes(tabId, bytes)
                    mainHandler.post {
                        poolFor(space).thumbnailTick++
                    }
                }
            } catch (_: Throwable) {
                // Ignore transient thumbnail encode failures
            } finally {
                bitmap.recycle()
            }
        }
    }

    fun clearCacheForSpace(space: SpaceId) {
        poolFor(space).runtimes.values.forEach { rt ->
            runCatching { rt.webView.clearCache(true) }
        }
        clearCookiesAndStorage()
    }

    fun clearCookiesAndStorage() {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.removeAllCookies(null)
            cm.flush()
        }
        runCatching {
            WebStorage.getInstance().deleteAllData()
        }
    }

    fun detachAndPauseSpace(space: SpaceId) {
        exitCustomFullscreen()
        poolFor(space).runtimes.values.forEach { rt ->
            rt.webView.onPause()
            (rt.webView.parent as? ViewGroup)?.removeView(rt.webView)
        }
    }

    fun detachAndPauseAll() {
        exitCustomFullscreen()
        pools.values.forEach { pool ->
            pool.runtimes.values.forEach { rt ->
                rt.webView.onPause()
                (rt.webView.parent as? ViewGroup)?.removeView(rt.webView)
            }
        }
    }

    fun exitCustomFullscreen() {
        val view = customFullscreenView
        val cb = customFullscreenCallback
        customFullscreenView = null
        customFullscreenCallback = null
        (view?.parent as? ViewGroup)?.removeView(view)
        runCatching { cb?.onCustomViewHidden() }
    }

    fun destroyAll() {
        exitCustomFullscreen()
        if (isIncognitoForSpaceProvider(SpaceId.NORMAL) || isIncognitoForSpaceProvider(SpaceId.HIDDEN)) {
            clearCookiesAndStorage()
        }
        pools.values.forEach { pool ->
            pool.runtimes.values.forEach { rt -> destroyWebView(rt.webView) }
            pool.runtimes.clear()
            pool.savedStates.clear()
            pool.version++
        }
        runCatching { thumbExecutor.shutdown() }
    }

    private fun evictIfNeeded(
        space: SpaceId,
        repo: SpaceRepository,
        protectedIds: Set<String>
    ) {
        val pool = poolFor(space)
        while (pool.runtimes.size > MAX_LIVE_WEBVIEWS) {
            val victimEntry = pool.runtimes.entries.firstOrNull { it.key !in protectedIds } ?: break
            val victimId = victimEntry.key
            val victimRuntime = victimEntry.value
            captureThumbnailNow(space, victimId, repo)
            val bundle = Bundle()
            runCatching { victimRuntime.webView.saveState(bundle) }
            if (!bundle.isEmpty) {
                pool.savedStates[victimId] = bundle
            }
            pool.runtimes.remove(victimId)
            destroyWebView(victimRuntime.webView)
            pool.version++
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createLiveRuntimeForTab(
        space: SpaceId,
        tabId: String,
        repo: SpaceRepository,
        initialUrl: String,
        initialTitle: String
    ): LiveTabRuntime {
        val webView = WebView(context)
        webView.setBackgroundColor(webViewBgColorProvider())

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        val allowPopups = popupNewTabEnabledProvider()
        settings.setSupportMultipleWindows(allowPopups)
        settings.javaScriptCanOpenWindowsAutomatically = allowPopups
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

        val cleanUserAgent = settings.userAgentString
            .replace("; wv", "")
            .replace("Version/4.0 ", "")
        settings.userAgentString = cleanUserAgent

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        val runtime = LiveTabRuntime(tabId = tabId, webView = webView).apply {
            lastPageUrl = initialUrl
            lastPageTitle = initialTitle
        }

        webView.addJavascriptInterface(
            ScrubSnifferBridge { foundUrl, foundTitle ->
                val mimeHint = VideoSniffer.classifyVideoUrl(foundUrl)
                    ?: VideoSniffer.classifyVideoUrl(foundUrl, "video/mp4")
                    ?: return@ScrubSnifferBridge
                val headers = buildStreamHeaders(
                    streamUrl = foundUrl,
                    requestHeaders = emptyMap(),
                    pageUrl = runtime.lastPageUrl,
                    userAgent = cleanUserAgent
                )
                val video = SniffedVideo(
                    url = foundUrl,
                    title = foundTitle.ifBlank { runtime.lastPageTitle },
                    mimeHint = mimeHint,
                    headers = headers
                )
                mainHandler.post {
                    runtime.sniffedVideos = VideoSniffer.mergeStreams(runtime.sniffedVideos, video)
                }
            },
            "ScrubSniffer"
        )

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val targetUrl = request?.url?.toString().orEmpty()
                val currentHost = VideoSniffer.extractHost(runtime.lastPageUrl)
                return VideoSniffer.isBlockedPopupOrHijack(
                    url = targetUrl,
                    currentHost = currentHost,
                    allowHttpPopups = popupNewTabEnabledProvider()
                )
            }

            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                val reqUrl = request?.url?.toString().orEmpty()
                if (reqUrl.isNotEmpty()) {
                    val mimeHint = VideoSniffer.classifyVideoUrl(reqUrl)
                    if (mimeHint != null) {
                        val headers = buildStreamHeaders(
                            streamUrl = reqUrl,
                            requestHeaders = request?.requestHeaders.orEmpty(),
                            pageUrl = runtime.lastPageUrl,
                            userAgent = cleanUserAgent
                        )
                        val video = SniffedVideo(
                            url = reqUrl,
                            title = runtime.lastPageTitle,
                            mimeHint = mimeHint,
                            headers = headers
                        )
                        mainHandler.post {
                            runtime.sniffedVideos = VideoSniffer.mergeStreams(runtime.sniffedVideos, video)
                        }
                    }
                }
                return null
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                runtime.isLoading = true
                runtime.progress = 15
                if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                    val prevBase = runtime.lastPageUrl.substringBefore('#')
                    val nextBase = url.substringBefore('#')
                    if (prevBase != nextBase) {
                        runtime.sniffedVideos = emptyList()
                    }
                    runtime.lastPageUrl = url
                    repo.updateTab(tabId) {
                        it.copy(url = url, lastAccessedMs = System.currentTimeMillis())
                    }
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                    runtime.lastPageUrl = url
                    repo.updateTab(tabId) { it.copy(url = url) }
                    view?.evaluateJavascript(VideoSniffer.VIDEO_HOOK_JS, null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                runtime.isLoading = false
                runtime.progress = 100
                if (repo.spaceId != space || repo.tabs.value.none { it.id == tabId }) {
                    return
                }
                if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                    runtime.lastPageUrl = url
                    val pageTitle = view?.title?.trim().orEmpty().ifBlank { runtime.lastPageTitle }
                    if (pageTitle.isNotBlank()) {
                        runtime.lastPageTitle = pageTitle
                    }
                    repo.updateTab(tabId) {
                        it.copy(
                            url = url,
                            pageTitle = pageTitle.ifBlank { it.pageTitle },
                            lastAccessedMs = System.currentTimeMillis()
                        )
                    }
                    if (!isIncognitoForSpaceProvider(space)) {
                        repo.recordVisit(url, pageTitle.ifBlank { url })
                    }
                    mainHandler.postDelayed({
                        captureThumbnailNow(space, tabId, repo)
                    }, 450L)
                }
                view?.evaluateJavascript(VideoSniffer.VIDEO_HOOK_JS, null)
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                runtime.progress = newProgress
                if (newProgress >= 100) {
                    runtime.isLoading = false
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    runtime.lastPageTitle = title
                    repo.updateTab(tabId) { it.copy(pageTitle = title) }
                    if (runtime.sniffedVideos.any { it.title.isBlank() }) {
                        runtime.sniffedVideos = runtime.sniffedVideos.map { stream ->
                            if (stream.title.isBlank()) stream.copy(title = title) else stream
                        }
                    }
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                if (!popupNewTabEnabledProvider()) return false
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false

                captureThumbnailNow(space, tabId, repo)
                val parentRecord = repo.tabs.value.firstOrNull { it.id == tabId }
                val childRecord = repo.createTab(
                    url = "",
                    groupId = parentRecord?.groupId,
                    popupParentTabId = tabId,
                    select = true
                )
                val childRuntime = createLiveRuntimeForTab(
                    space = space,
                    tabId = childRecord.id,
                    repo = repo,
                    initialUrl = "",
                    initialTitle = ""
                )
                // Keep parent tab untouched & alive in LRU pool while child popup loads!
                evictIfNeeded(space, repo, protectedIds = setOf(tabId, childRecord.id))

                transport.webView = childRuntime.webView
                resultMsg.sendToTarget()
                onTabAddedDropHint?.invoke("跳转页")
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                val currentRecord = repo.tabs.value.firstOrNull { it.id == tabId }
                if (currentRecord?.isPopupChildOfTabId != null) {
                    closeTabRuntime(space, tabId)
                    repo.closeTab(tabId)
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                val topStream = runtime.sniffedVideos.firstOrNull()
                if (topStream != null) {
                    runCatching { callback?.onCustomViewHidden() }
                    val fallbackTitle = repo.tabs.value.firstOrNull { it.id == tabId }?.displayTitle
                        ?: runtime.lastPageTitle
                    onPlayVideoCallback?.invoke(topStream.withFallbackTitle(fallbackTitle))
                    return
                }
                if (customFullscreenView != null) {
                    runCatching { callback?.onCustomViewHidden() }
                    return
                }
                customFullscreenView = view
                customFullscreenCallback = callback
            }

            override fun onHideCustomView() {
                exitCustomFullscreen()
            }
        }

        val pool = poolFor(space)
        pool.runtimes[tabId] = runtime
        pool.version++
        return runtime
    }

    private fun buildStreamHeaders(
        streamUrl: String,
        requestHeaders: Map<String, String>,
        pageUrl: String,
        userAgent: String
    ): Map<String, String> = buildMap {
        val ua = requestHeaders.headerIgnoreCase("User-Agent") ?: userAgent
        if (ua.isNotBlank()) put("User-Agent", ua)

        val referer = requestHeaders.headerIgnoreCase("Referer") ?: pageUrl
        if (referer.isNotBlank()) put("Referer", referer)

        val origin = requestHeaders.headerIgnoreCase("Origin")
        if (!origin.isNullOrBlank()) put("Origin", origin)

        val cookie = requestHeaders.headerIgnoreCase("Cookie")
            ?: runCatching { CookieManager.getInstance().getCookie(streamUrl) }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
            ?: runCatching {
                if (pageUrl.isNotBlank()) CookieManager.getInstance().getCookie(pageUrl) else null
            }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
        if (!cookie.isNullOrBlank()) put("Cookie", cookie)
    }

    private fun destroyWebView(webView: WebView) {
        runCatching {
            webView.stopLoading()
            webView.onPause()
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.removeJavascriptInterface("ScrubSniffer")
            webView.removeAllViews()
            webView.destroy()
        }
    }

    private companion object {
        const val MAX_LIVE_WEBVIEWS = 6
        const val THUMBNAIL_WIDTH_PX = 420
    }
}

private fun Map<String, String>.headerIgnoreCase(name: String): String? {
    this[name]?.takeIf { it.isNotBlank() }?.let { return it }
    return entries.firstOrNull { it.key.equals(name, ignoreCase = true) && it.value.isNotBlank() }?.value
}

private fun SniffedVideo.withFallbackTitle(pageTitle: String): SniffedVideo {
    return if (title.isNotBlank()) this else copy(
        title = pageTitle.ifBlank { VideoSniffer.extractHost(url) ?: "在线视频" }
    )
}

private fun formatStreamLabel(stream: SniffedVideo, tabTitle: String): String {
    val pathSegment = stream.url
        .substringBefore('?')
        .substringBefore('#')
        .substringAfterLast('/')
        .takeIf { it.isNotBlank() && it.length <= 48 }
    return when {
        !pathSegment.isNullOrBlank() -> pathSegment
        stream.title.isNotBlank() -> stream.title
        tabTitle.isNotBlank() -> tabTitle
        else -> stream.url
    }
}

private fun extractSharedUrlOrInput(raw: String): String {
    val trimmed = raw.trim()
    val match = HTTP_URL_EXTRACT_REGEX.find(trimmed)
    return match?.value ?: trimmed
}

private fun resolveDocumentDisplayName(context: Context, uri: Uri): String {
    val queried = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }.getOrNull()
    return queried?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "本地视频"
}

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}
