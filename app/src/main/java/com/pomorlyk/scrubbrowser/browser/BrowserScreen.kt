package com.pomorlyk.scrubbrowser.browser

import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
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
import com.pomorlyk.scrubbrowser.data.SettingsStore
import com.pomorlyk.scrubbrowser.data.SniffedVideo
import java.util.Locale

private val BgDark = Color(0xFF0D0E12)
private val BarSurface = Color(0xFF14161E)
private val CardSurface = Color(0xFF1A1D28)
private val CardElevated = Color(0xFF222636)
private val BorderSubtle = Color(0xFF282D3E)
private val AccentBlue = Color(0xFF4F8CFF)
private val AccentCyan = Color(0xFF38BDF8)
private val AccentGold = Color(0xFFFBBF24)
private val TextPrimary = Color(0xFFF3F4F6)
private val TextSecondary = Color(0xFF9CA3AF)
private val TextMuted = Color(0xFF6B7280)
private val PillBg = Color(0xE8162033)
private val PillBorder = Color(0x7060A5FA)

private val HTTP_URL_EXTRACT_REGEX = Regex("https?://[^\\s<>\"'\\u4e00-\\u9fff]+", RegexOption.IGNORE_CASE)

/**
 * Minimal video-specialized multi-tab browser with automatic stream sniffing,
 * popup/hijack blocking, in-memory tab WebViews, local video picker,
 * and automatic fullscreen native takeover.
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
            BrowserSessionRegistry.getOrCreate(activity)
        } else {
            BrowserSession(context)
        }
    }

    val latestOnPlayVideo by rememberUpdatedState(onPlayVideo)
    SideEffect {
        session.onPlayVideoCallback = { video ->
            session.pauseActiveWebViewMedia()
            latestOnPlayVideo(video)
        }
    }

    // Detach and pause WebViews when BrowserScreen leaves composition (e.g. switching to PlayerScreen),
    // while keeping tabs & WebViews alive in memory for the Activity's lifetime.
    DisposableEffect(session, activity) {
        session.resumeActiveWebView()
        onDispose {
            if (activity == null) {
                session.destroyAll()
            } else {
                session.detachAndPauseAll()
            }
        }
    }

    val bookmarks by settingsStore.bookmarks.collectAsState()
    val activeTab = session.activeTab

    var urlInput by remember { mutableStateOf(activeTab.url) }
    var isUrlFocused by remember { mutableStateOf(false) }
    var showTabSheet by remember { mutableStateOf(false) }
    var showStreamMenu by remember { mutableStateOf(false) }
    var showAddBookmarkDialog by remember { mutableStateOf(false) }

    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Sync address bar text whenever active tab or its URL changes (unless user is typing)
    LaunchedEffect(activeTab.id, activeTab.url, isUrlFocused) {
        if (!isUrlFocused) {
            urlInput = activeTab.url
        }
    }

    // Consume external URL intents (ACTION_SEND / ACTION_VIEW)
    LaunchedEffect(initialUrl) {
        val raw = initialUrl?.trim().orEmpty()
        if (raw.isNotEmpty()) {
            val extracted = extractSharedUrlOrInput(raw)
            val normalized = VideoSniffer.normalizeInputUrl(extracted)
            if (normalized.isNotEmpty()) {
                if (session.activeTab.isHome) {
                    session.loadUrlInActiveTab(normalized)
                } else {
                    session.openNewTabAndLoad(normalized)
                }
            }
            onConsumeInitialUrl()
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
            session.pauseActiveWebViewMedia()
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

    val navigateInput: (String) -> Unit = { rawInput ->
        val normalized = VideoSniffer.normalizeInputUrl(rawInput)
        if (normalized.isNotEmpty()) {
            urlInput = normalized
            focusManager.clearFocus()
            keyboardController?.hide()
            session.loadUrlInActiveTab(normalized)
        }
    }

    // Hardware / gesture back handling
    val canHandleBack = session.customFullscreenView != null ||
        showTabSheet ||
        showStreamMenu ||
        showAddBookmarkDialog ||
        !activeTab.isHome

    BackHandler(enabled = canHandleBack) {
        when {
            session.customFullscreenView != null -> session.exitCustomFullscreen()
            showAddBookmarkDialog -> showAddBookmarkDialog = false
            showStreamMenu -> showStreamMenu = false
            showTabSheet -> showTabSheet = false
            activeTab.webView?.canGoBack() == true -> activeTab.webView?.goBack()
            !activeTab.isHome -> session.navigateActiveTabToHome()
        }
    }

    val isBookmarked = activeTab.url.isNotBlank() &&
        bookmarks.any { it.url.equals(activeTab.url, ignoreCase = true) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact Top Bar
            BrowserTopBar(
                urlInput = urlInput,
                onUrlInputChange = { urlInput = it },
                isUrlFocused = isUrlFocused,
                onUrlFocusChange = { isUrlFocused = it },
                focusRequester = focusRequester,
                onSubmitUrl = { navigateInput(urlInput) },
                canGoBack = !activeTab.isHome,
                onBackClick = {
                    if (activeTab.webView?.canGoBack() == true) {
                        activeTab.webView?.goBack()
                    } else if (!activeTab.isHome) {
                        session.navigateActiveTabToHome()
                    }
                },
                isLoading = activeTab.isLoading,
                isHome = activeTab.isHome,
                onReloadOrStopClick = {
                    val wv = activeTab.webView ?: return@BrowserTopBar
                    if (activeTab.isLoading) {
                        wv.stopLoading()
                        activeTab.isLoading = false
                    } else {
                        activeTab.sniffedVideos = emptyList()
                        wv.reload()
                    }
                },
                isBookmarked = isBookmarked,
                onBookmarkToggle = {
                    if (activeTab.url.isBlank()) {
                        showAddBookmarkDialog = true
                    } else if (isBookmarked) {
                        settingsStore.removeBookmark(activeTab.url)
                    } else {
                        val title = activeTab.title.ifBlank {
                            VideoSniffer.extractHost(activeTab.url) ?: activeTab.url
                        }
                        settingsStore.addBookmark(title = title, url = activeTab.url)
                    }
                },
                tabCount = session.tabs.size,
                onTabsClick = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                    showTabSheet = !showTabSheet
                },
                onLocalVideoClick = launchLocalPicker
            )

            // Slim loading progress indicator
            if (activeTab.isLoading && activeTab.progress in 1..99) {
                LinearProgressIndicator(
                    progress = { activeTab.progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                    color = AccentBlue,
                    trackColor = BarSurface
                )
            } else {
                HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle)
            }

            // Main Content Area: Home View OR live tab WebView container
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // Keep AndroidView container attached while browsing so tab switches swap WebView instantly without reloading
                if (!activeTab.isHome && activeTab.webView != null) {
                    val targetWebView = activeTab.webView
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx -> FrameLayout(ctx) },
                        onRelease = { container -> container.removeAllViews() },
                        update = { container ->
                            if (targetWebView != null) {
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
                            } else {
                                container.removeAllViews()
                            }
                        }
                    )
                } else {
                    HomeDashboard(
                        bookmarks = bookmarks,
                        onOpenBookmark = { bookmark ->
                            session.loadUrlInActiveTab(bookmark.url)
                        },
                        onRemoveBookmark = { bookmark ->
                            settingsStore.removeBookmark(bookmark.url)
                        },
                        onAddBookmarkClick = { showAddBookmarkDialog = true },
                        onOpenLocalVideo = launchLocalPicker,
                        onFocusUrlBar = {
                            runCatching { focusRequester.requestFocus() }
                        }
                    )
                }

                // Floating bottom-right frosted pill: ▶ 原生接管 + stream picker dropdown
                val detectedStreams = activeTab.sniffedVideos
                if (!activeTab.isHome && detectedStreams.isNotEmpty() && session.customFullscreenView == null) {
                    NativeTakeoverPill(
                        streams = detectedStreams,
                        tabTitle = activeTab.title,
                        menuExpanded = showStreamMenu,
                        onMenuExpandedChange = { showStreamMenu = it },
                        onSelectStream = { stream ->
                            showStreamMenu = false
                            session.pauseActiveWebViewMedia()
                            latestOnPlayVideo(stream.withFallbackTitle(activeTab.title))
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .navigationBarsPadding()
                            .padding(end = 16.dp, bottom = 20.dp)
                    )
                }
            }
        }

        // Compact Multi-Tab Switcher Sheet
        AnimatedVisibility(
            visible = showTabSheet,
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
                    ) { showTabSheet = false }
            )
        }

        AnimatedVisibility(
            visible = showTabSheet,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            MultiTabSheet(
                tabs = session.tabs,
                activeTabId = session.activeTabId,
                onSelectTab = { tabId ->
                    session.switchToTab(tabId)
                    showTabSheet = false
                },
                onCloseTab = { tabId ->
                    session.closeTab(tabId)
                },
                onNewTab = {
                    session.openNewBlankTab()
                    showTabSheet = false
                },
                onDismiss = { showTabSheet = false }
            )
        }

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

    if (showAddBookmarkDialog) {
        AddBookmarkDialog(
            initialTitle = activeTab.title,
            initialUrl = activeTab.url,
            onDismiss = { showAddBookmarkDialog = false },
            onConfirm = { title, rawUrl ->
                val normalized = VideoSniffer.normalizeInputUrl(rawUrl)
                if (normalized.isNotEmpty()) {
                    val finalTitle = title.trim().ifBlank {
                        VideoSniffer.extractHost(normalized) ?: normalized
                    }
                    settingsStore.addBookmark(title = finalTitle, url = normalized)
                }
                showAddBookmarkDialog = false
            }
        )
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
    onBookmarkToggle: () -> Unit,
    tabCount: Int,
    onTabsClick: () -> Unit,
    onLocalVideoClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(BarSurface)
            .statusBarsPadding()
            .padding(horizontal = 6.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // Back
        IconButton(
            onClick = onBackClick,
            enabled = canGoBack,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "返回",
                tint = if (canGoBack) TextPrimary else TextMuted,
                modifier = Modifier.size(20.dp)
            )
        }

        // Reload / Stop
        IconButton(
            onClick = onReloadOrStopClick,
            enabled = !isHome,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = if (isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                contentDescription = if (isLoading) "停止加载" else "刷新",
                tint = if (!isHome) TextPrimary else TextMuted,
                modifier = Modifier.size(19.dp)
            )
        }

        // Compact URL Input Field
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(38.dp),
            shape = RoundedCornerShape(11.dp),
            color = CardSurface,
            border = BorderStroke(
                width = 1.dp,
                color = if (isUrlFocused) AccentBlue else BorderSubtle
            )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (urlInput.isBlank()) Icons.Rounded.Search else Icons.Rounded.Public,
                    contentDescription = null,
                    tint = if (isUrlFocused) AccentBlue else TextMuted,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (urlInput.isEmpty()) {
                        Text(
                            text = "输入网址或搜索视频...",
                            color = TextMuted,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = urlInput,
                        onValueChange = onUrlInputChange,
                        singleLine = true,
                        textStyle = TextStyle(
                            color = TextPrimary,
                            fontSize = 13.sp
                        ),
                        cursorBrush = SolidColor(AccentBlue),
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
                        tint = TextSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .clickable { onUrlInputChange("") }
                    )
                }
            }
        }

        // Bookmark Star Toggle
        IconButton(
            onClick = onBookmarkToggle,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = if (isBookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                contentDescription = if (isBookmarked) "取消书签" else "添加书签",
                tint = if (isBookmarked) AccentGold else TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }

        // Tabs Count Badge [N]
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onTabsClick),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .border(
                        width = 1.6.dp,
                        color = TextPrimary,
                        shape = RoundedCornerShape(6.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (tabCount > 99) "99" else tabCount.toString(),
                    color = TextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Local Video Button
        IconButton(
            onClick = onLocalVideoClick,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.VideoLibrary,
                contentDescription = "打开本地视频",
                tint = AccentCyan,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun HomeDashboard(
    bookmarks: List<Bookmark>,
    onOpenBookmark: (Bookmark) -> Unit,
    onRemoveBookmark: (Bookmark) -> Unit,
    onAddBookmarkClick: () -> Unit,
    onOpenLocalVideo: () -> Unit,
    onFocusUrlBar: () -> Unit
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 152.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(BgDark)
            .navigationBarsPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Brand Header
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(modifier = Modifier.padding(bottom = 4.dp)) {
                Text(
                    text = "Scrub Browser",
                    color = TextPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "极简视频嗅探浏览器 · 原生手势精准拖放",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
        }

        // Big One-Tap Local Video Card
        item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onOpenLocalVideo),
                shape = RoundedCornerShape(16.dp),
                color = CardSurface,
                border = BorderStroke(
                    width = 1.dp,
                    brush = Brush.horizontalGradient(
                        listOf(AccentBlue.copy(alpha = 0.65f), AccentCyan.copy(alpha = 0.45f))
                    )
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(AccentBlue.copy(alpha = 0.25f), AccentCyan.copy(alpha = 0.2f))
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = AccentCyan,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "打开本地视频",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(3.dp))
                        Text(
                            text = "一键选择本地 MP4 / MKV / WebM，直接进入原生逐帧拖放播放器",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            lineHeight = 16.sp
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = AccentBlue,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        // Quick URL Hint Banner
        item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onFocusUrlBar),
                shape = RoundedCornerShape(12.dp),
                color = BarSurface,
                border = BorderStroke(0.8.dp, BorderSubtle)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = AccentBlue,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "点此输入视频网址或搜索词 — 播放视频时点右下角「▶ 原生接管」或网页全屏即可自动接管",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        }

        // Bookmarks Section Header
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "常用书签",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(
                    onClick = onAddBookmarkClick,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        tint = AccentBlue,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "添加书签",
                        color = AccentBlue,
                        fontSize = 13.sp
                    )
                }
            }
        }

        if (bookmarks.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = CardSurface.copy(alpha = 0.65f),
                    border = BorderStroke(0.8.dp, BorderSubtle)
                ) {
                    Text(
                        text = "暂无书签。打开视频网站后点击顶部星标，或点击「添加书签」快速收藏。",
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(items = bookmarks, key = { it.url }) { bookmark ->
                BookmarkCard(
                    bookmark = bookmark,
                    onClick = { onOpenBookmark(bookmark) },
                    onDelete = { onRemoveBookmark(bookmark) }
                )
            }
        }
    }
}

@Composable
private fun BookmarkCard(
    bookmark: Bookmark,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    val hostLabel = remember(bookmark.url) {
        VideoSniffer.extractHost(bookmark.url) ?: bookmark.url
    }
    val badgeChar = remember(bookmark.title, hostLabel) {
        val source = bookmark.title.trim().ifEmpty { hostLabel.removePrefix("www.") }
        source.firstOrNull()?.uppercaseChar()?.toString() ?: "W"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(13.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(13.dp),
        color = CardSurface,
        border = BorderStroke(0.8.dp, BorderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(AccentBlue.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = badgeChar,
                    color = AccentCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bookmark.title.ifBlank { hostLabel },
                    color = TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = hostLabel,
                    color = TextMuted,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "删除书签",
                    tint = TextMuted,
                    modifier = Modifier.size(16.dp)
                )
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

    Box(modifier = modifier) {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = PillBg,
            border = BorderStroke(1.dp, PillBorder),
            shadowElevation = 10.dp
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Main pill tap: immediately play top-ranked stream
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
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (streams.size > 1) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(AccentBlue.copy(alpha = 0.3f))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = streams.size.toString(),
                                color = AccentCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Stream picker dropdown toggle (lets user skip pre-roll ads and pick main stream)
                if (streams.size > 1) {
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(22.dp)
                            .background(PillBorder.copy(alpha = 0.5f))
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
                            tint = AccentCyan,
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
                .background(CardElevated)
        ) {
            streams.forEachIndexed { index, stream ->
                val formatLabel = stream.mimeHint.ifBlank {
                    VideoSniffer.classifyVideoUrl(stream.url) ?: "video"
                }.uppercase(Locale.US)
                val badgeColor = when (formatLabel) {
                    "HLS" -> AccentCyan
                    "MP4" -> AccentBlue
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
                                    color = TextPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = hostLabel,
                                    color = TextMuted,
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

@Composable
private fun MultiTabSheet(
    tabs: List<BrowserTab>,
    activeTabId: Long,
    onSelectTab: (Long) -> Unit,
    onCloseTab: (Long) -> Unit,
    onNewTab: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        color = BarSurface,
        border = BorderStroke(0.8.dp, BorderSubtle),
        shadowElevation = 16.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "标签页 (${tabs.size})",
                    color = TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(
                        onClick = onNewTab,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentBlue,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = "新建标签页", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items = tabs, key = { it.id }) { tab ->
                    val isSelected = tab.id == activeTabId
                    val hostText = if (tab.isHome) {
                        "起始页 · 书签与本地视频"
                    } else {
                        VideoSniffer.extractHost(tab.url) ?: tab.url
                    }
                    val titleText = when {
                        tab.isHome -> "新标签页"
                        tab.title.isNotBlank() -> tab.title
                        else -> hostText
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSelectTab(tab.id) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) CardElevated else CardSurface,
                        border = BorderStroke(
                            width = if (isSelected) 1.2.dp else 0.8.dp,
                            color = if (isSelected) AccentBlue else BorderSubtle
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = titleText,
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (tab.sniffedVideos.isNotEmpty()) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(AccentBlue.copy(alpha = 0.22f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = "${tab.sniffedVideos.size} 视频",
                                                color = AccentCyan,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = hostText,
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onCloseTab(tab.id) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "关闭标签页",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddBookmarkDialog(
    initialTitle: String,
    initialUrl: String,
    onDismiss: () -> Unit,
    onConfirm: (title: String, url: String) -> Unit
) {
    var title by remember { mutableStateOf(initialTitle) }
    var url by remember { mutableStateOf(initialUrl) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = TextPrimary,
        unfocusedTextColor = TextPrimary,
        focusedBorderColor = AccentBlue,
        unfocusedBorderColor = BorderSubtle,
        focusedLabelColor = AccentBlue,
        unfocusedLabelColor = TextSecondary,
        cursorColor = AccentBlue
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = CardSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text(text = "添加书签", fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("名称") },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("网址") },
                    placeholder = { Text("例如 m.bilibili.com", color = TextMuted) },
                    singleLine = true,
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(title, url) },
                enabled = url.trim().isNotEmpty()
            ) {
                Text(text = "保存", color = if (url.trim().isNotEmpty()) AccentBlue else TextMuted)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消", color = TextSecondary)
            }
        }
    )
}

/**
 * In-memory tab model holding its own live [WebView] instance so switching tabs never reloads.
 */
private class BrowserTab(
    val id: Long
) {
    var url by mutableStateOf("")
    var title by mutableStateOf("")
    var isLoading by mutableStateOf(false)
    var progress by mutableIntStateOf(0)
    var sniffedVideos by mutableStateOf<List<SniffedVideo>>(emptyList())
    var webView by mutableStateOf<WebView?>(null)

    @Volatile
    var lastPageUrl: String = ""

    @Volatile
    var lastPageTitle: String = ""

    val isHome: Boolean
        get() = url.isBlank()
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
 * Activity-lifecycle-scoped browser tab session so tabs & WebView instances survive both
 * multi-tab switching and round-trips into PlayerScreen, while destroying cleanly on Activity destroy.
 */
private object BrowserSessionRegistry {
    private val sessions = mutableMapOf<Int, BrowserSession>()

    fun getOrCreate(activity: ComponentActivity): BrowserSession {
        val key = System.identityHashCode(activity)
        sessions[key]?.let { return it }

        val session = BrowserSession(activity)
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

private class BrowserSession(
    private val context: Context
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var nextTabId = 1L

    val tabs = mutableStateListOf<BrowserTab>()
    var activeTabId by mutableLongStateOf(0L)
    var customFullscreenView by mutableStateOf<View?>(null)
    private var customFullscreenCallback: WebChromeClient.CustomViewCallback? = null

    var onPlayVideoCallback: ((SniffedVideo) -> Unit)? = null

    init {
        val initial = BrowserTab(nextTabId++)
        tabs.add(initial)
        activeTabId = initial.id
    }

    val activeTab: BrowserTab
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    fun openNewBlankTab() {
        activeTab.webView?.onPause()
        val tab = BrowserTab(nextTabId++)
        tabs.add(tab)
        activeTabId = tab.id
    }

    fun openNewTabAndLoad(url: String) {
        activeTab.webView?.onPause()
        val tab = BrowserTab(nextTabId++)
        tabs.add(tab)
        activeTabId = tab.id
        loadUrlInTab(tab, url)
    }

    fun switchToTab(tabId: Long) {
        if (tabId == activeTabId) return
        val target = tabs.firstOrNull { it.id == tabId } ?: return
        activeTab.webView?.onPause()
        activeTabId = target.id
        target.webView?.onResume()
    }

    fun closeTab(tabId: Long) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        val removed = tabs.removeAt(idx)
        destroyWebView(removed.webView)
        removed.webView = null

        if (tabs.isEmpty()) {
            val replacement = BrowserTab(nextTabId++)
            tabs.add(replacement)
            activeTabId = replacement.id
        } else if (activeTabId == tabId) {
            val nextIdx = idx.coerceAtMost(tabs.lastIndex)
            activeTabId = tabs[nextIdx].id
            tabs[nextIdx].webView?.onResume()
        }
    }

    fun loadUrlInActiveTab(url: String) {
        loadUrlInTab(activeTab, url)
    }

    fun navigateActiveTabToHome() {
        val tab = activeTab
        destroyWebView(tab.webView)
        tab.webView = null
        tab.url = ""
        tab.title = ""
        tab.lastPageUrl = ""
        tab.lastPageTitle = ""
        tab.isLoading = false
        tab.progress = 0
        tab.sniffedVideos = emptyList()
    }

    fun pauseActiveWebViewMedia() {
        val wv = activeTab.webView ?: return
        wv.evaluateJavascript(
            "(function(){try{document.querySelectorAll('video,audio').forEach(function(m){try{m.pause();}catch(e){}});}catch(e){}})();",
            null
        )
        wv.onPause()
    }

    fun resumeActiveWebView() {
        activeTab.webView?.onResume()
    }

    fun detachAndPauseAll() {
        exitCustomFullscreen()
        tabs.forEach { tab ->
            tab.webView?.let { wv ->
                wv.onPause()
                (wv.parent as? ViewGroup)?.removeView(wv)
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
        tabs.forEach { tab ->
            destroyWebView(tab.webView)
            tab.webView = null
        }
        tabs.clear()
    }

    private fun loadUrlInTab(tab: BrowserTab, url: String) {
        val wv = tab.webView ?: createConfiguredWebView(tab).also { tab.webView = it }
        tab.url = url
        tab.lastPageUrl = url
        tab.sniffedVideos = emptyList()
        tab.isLoading = true
        tab.progress = 10
        wv.onResume()
        wv.loadUrl(url)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(tab: BrowserTab): WebView {
        val webView = WebView(context)
        webView.setBackgroundColor(android.graphics.Color.parseColor("#0D0E12"))

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.setSupportMultipleWindows(false)
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

        val cleanUserAgent = settings.userAgentString
            .replace("; wv", "")
            .replace("Version/4.0 ", "")
        settings.userAgentString = cleanUserAgent

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(
            ScrubSnifferBridge { foundUrl, foundTitle ->
                val mimeHint = VideoSniffer.classifyVideoUrl(foundUrl)
                    ?: VideoSniffer.classifyVideoUrl(foundUrl, "video/mp4")
                    ?: return@ScrubSnifferBridge
                val headers = buildStreamHeaders(
                    streamUrl = foundUrl,
                    requestHeaders = emptyMap(),
                    pageUrl = tab.lastPageUrl,
                    userAgent = cleanUserAgent
                )
                val video = SniffedVideo(
                    url = foundUrl,
                    title = foundTitle.ifBlank { tab.lastPageTitle },
                    mimeHint = mimeHint,
                    headers = headers
                )
                mainHandler.post {
                    tab.sniffedVideos = VideoSniffer.mergeStreams(tab.sniffedVideos, video)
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
                val currentHost = VideoSniffer.extractHost(tab.lastPageUrl)
                return VideoSniffer.isBlockedPopupOrHijack(targetUrl, currentHost)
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
                            pageUrl = tab.lastPageUrl,
                            userAgent = cleanUserAgent
                        )
                        val video = SniffedVideo(
                            url = reqUrl,
                            title = tab.lastPageTitle,
                            mimeHint = mimeHint,
                            headers = headers
                        )
                        mainHandler.post {
                            tab.sniffedVideos = VideoSniffer.mergeStreams(tab.sniffedVideos, video)
                        }
                    }
                }
                return null
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                tab.isLoading = true
                tab.progress = 15
                if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                    val prevBase = tab.lastPageUrl.substringBefore('#')
                    val nextBase = url.substringBefore('#')
                    if (prevBase != nextBase) {
                        tab.sniffedVideos = emptyList()
                    }
                    tab.url = url
                    tab.lastPageUrl = url
                }
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                    tab.url = url
                    tab.lastPageUrl = url
                    view?.evaluateJavascript(VideoSniffer.VIDEO_HOOK_JS, null)
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                tab.isLoading = false
                tab.progress = 100
                if (!url.isNullOrBlank() && !url.equals("about:blank", ignoreCase = true)) {
                    tab.url = url
                    tab.lastPageUrl = url
                }
                view?.evaluateJavascript(VideoSniffer.VIDEO_HOOK_JS, null)
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                tab.progress = newProgress
                if (newProgress >= 100) {
                    tab.isLoading = false
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    tab.title = title
                    tab.lastPageTitle = title
                    if (tab.sniffedVideos.any { it.title.isBlank() }) {
                        tab.sniffedVideos = tab.sniffedVideos.map { stream ->
                            if (stream.title.isBlank()) stream.copy(title = title) else stream
                        }
                    }
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                val topStream = tab.sniffedVideos.firstOrNull()
                if (topStream != null) {
                    // Automatic native player takeover when tapping webpage fullscreen
                    runCatching { callback?.onCustomViewHidden() }
                    onPlayVideoCallback?.invoke(topStream.withFallbackTitle(tab.title))
                    return
                }
                // Fallback to normal web fullscreen cleanly when no sniffed stream exists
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

        return webView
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

    private fun destroyWebView(webView: WebView?) {
        if (webView == null) return
        runCatching {
            webView.stopLoading()
            webView.onPause()
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.removeJavascriptInterface("ScrubSniffer")
            webView.removeAllViews()
            webView.destroy()
        }
    }
}

private fun Map<String, String>.headerIgnoreCase(name: String): String? {
    this[name]?.takeIf { it.isNotBlank() }?.let { return it }
    return entries.firstOrNull { it.key.equals(name, ignoreCase = true) && it.value.isNotBlank() }?.value
}

private fun SniffedVideo.withFallbackTitle(pageTitle: String): SniffedVideo {
    return if (title.isNotBlank()) this else copy(title = pageTitle.ifBlank {
        VideoSniffer.extractHost(url) ?: "在线视频"
    })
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
