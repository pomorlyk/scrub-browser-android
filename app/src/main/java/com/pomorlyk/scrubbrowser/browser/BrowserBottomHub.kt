package com.pomorlyk.scrubbrowser.browser

import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pomorlyk.scrubbrowser.data.Bookmark
import com.pomorlyk.scrubbrowser.data.BookmarkFolder
import com.pomorlyk.scrubbrowser.data.BrowserTabRecord
import com.pomorlyk.scrubbrowser.data.SpaceRepository
import com.pomorlyk.scrubbrowser.data.TabGroup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

enum class HubSection {
    GROUPS,
    BOOKMARKS
}

enum class DropTarget {
    TAB_GROUPS,
    BOOKMARKS
}

data class DropInEvent(
    val id: Long,
    val target: DropTarget,
    val label: String,
    val startOffset: Offset
)

private val GROUP_ACCENT_COLORS = listOf(
    0xFF4CC9F0L,
    0xFF818CF8L,
    0xFF34D399L,
    0xFFFBBF24L,
    0xFFF472B6L,
    0xFFFB7185L
)

private val HubPrivacyViolet = Color(0xFFA855F7)
private val HubPrivacyVioletLight = Color(0xFFC084FC)
private val HubPrivacyDarkSurface = Color(0xFF151022)
private val HubPrivacyLightSurface = Color(0xFFF2EAFF)

/**
 * Always-present sleek bottom 2-column navigation bar:
 * Left: 「标签组」[tabCount]  |  Center: quick `+` new tab  |  Right: 「收藏」[bookmarkCount]
 */
@Composable
fun BrowserBottomNavBar(
    tabCount: Int,
    bookmarkCount: Int,
    activeHubSection: HubSection?,
    groupsBounceScale: Float,
    bookmarksBounceScale: Float,
    isHiddenSpace: Boolean = false,
    onGroupsTabClick: () -> Unit,
    onBookmarksTabClick: () -> Unit,
    onQuickNewTabClick: () -> Unit,
    onGroupsTargetPositioned: (Offset) -> Unit,
    onBookmarksTargetPositioned: (Offset) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val barBg = if (isHiddenSpace) {
        if (isDark) HubPrivacyDarkSurface else HubPrivacyLightSurface
    } else {
        colors.surface
    }
    val dividerColor = if (isHiddenSpace) {
        HubPrivacyViolet.copy(alpha = 0.5f)
    } else {
        colors.outline.copy(alpha = 0.55f)
    }
    val addBg = if (isHiddenSpace) HubPrivacyViolet.copy(alpha = 0.22f) else colors.primaryContainer
    val addBorder = if (isHiddenSpace) HubPrivacyViolet else colors.primary.copy(alpha = 0.45f)
    val addIconTint = if (isHiddenSpace) {
        if (isDark) HubPrivacyVioletLight else HubPrivacyViolet
    } else {
        colors.onPrimaryContainer
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = barBg,
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 0.8.dp, color = dividerColor)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .height(54.dp)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Left Tab: 标签组
                BottomNavTabItem(
                    label = "标签组",
                    count = tabCount,
                    icon = Icons.Rounded.Tab,
                    selected = activeHubSection == HubSection.GROUPS,
                    isHiddenSpace = isHiddenSpace,
                    bounceScale = groupsBounceScale,
                    onClick = onGroupsTabClick,
                    onPositioned = onGroupsTargetPositioned,
                    modifier = Modifier.weight(1f)
                )

                // Quick inline '+' new tab button for one-hand use
                Surface(
                    onClick = onQuickNewTabClick,
                    shape = RoundedCornerShape(14.dp),
                    color = addBg,
                    border = BorderStroke(1.dp, addBorder),
                    modifier = Modifier.size(width = 44.dp, height = 36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "新建标签页",
                            tint = addIconTint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Right Tab: 收藏
                BottomNavTabItem(
                    label = "收藏",
                    count = bookmarkCount,
                    icon = Icons.Rounded.Bookmarks,
                    selected = activeHubSection == HubSection.BOOKMARKS,
                    isHiddenSpace = isHiddenSpace,
                    bounceScale = bookmarksBounceScale,
                    onClick = onBookmarksTabClick,
                    onPositioned = onBookmarksTargetPositioned,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun BottomNavTabItem(
    label: String,
    count: Int,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    isHiddenSpace: Boolean,
    bounceScale: Float,
    onClick: () -> Unit,
    onPositioned: (Offset) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f
    val accent = if (isHiddenSpace) {
        if (isDark) HubPrivacyVioletLight else HubPrivacyViolet
    } else {
        colors.primary
    }
    val contentColor = if (selected) accent else colors.onSurfaceVariant
    val badgeBg = when {
        selected -> if (isHiddenSpace) HubPrivacyViolet else colors.primary
        isHiddenSpace -> HubPrivacyViolet.copy(alpha = 0.22f)
        else -> colors.surfaceVariant
    }
    val badgeText = when {
        selected -> Color.White
        isHiddenSpace -> if (isDark) HubPrivacyVioletLight else HubPrivacyViolet
        else -> colors.onSurfaceVariant
    }

    Row(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) accent.copy(alpha = 0.16f) else Color.Transparent
            )
            .clickable(onClick = onClick)
            .onGloballyPositioned { coords ->
                onPositioned(coords.boundsInRoot().center)
            }
            .scale(bounceScale)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(19.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = contentColor,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
        Spacer(modifier = Modifier.width(6.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(badgeBg)
                .padding(horizontal = 6.dp, vertical = 1.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (count > 99) "99+" else count.toString(),
                color = badgeText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/**
 * Parabolic arc drop-in animation overlay: flies a glowing mini badge from [event.startOffset]
 * into the target bottom bar tab ([groupsTargetOffset] or [bookmarksTargetOffset]) and fires
 * [onLanded] so the target bottom tab plays a bounce scale animation.
 */
@Composable
fun DropInArcOverlay(
    event: DropInEvent?,
    groupsTargetOffset: Offset,
    bookmarksTargetOffset: Offset,
    onLanded: (DropTarget) -> Unit,
    onFinished: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var overlayTopLeftInRoot by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                overlayTopLeftInRoot = coords.boundsInRoot().topLeft
            }
    ) {
        if (event == null) return@Box

        val rawTargetOffset = when (event.target) {
            DropTarget.TAB_GROUPS -> groupsTargetOffset
            DropTarget.BOOKMARKS -> bookmarksTargetOffset
        }
        if (rawTargetOffset == Offset.Zero) return@Box

        val progress = remember(event.id) { Animatable(0f) }

        LaunchedEffect(event.id) {
            progress.snapTo(0f)
            launch {
                delay(430L)
                onLanded(event.target)
            }
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
            )
            onFinished(event.id)
        }

        val t = progress.value

        // Convert root-window coordinates into this overlay's local coordinate space
        val targetOffset = rawTargetOffset - overlayTopLeftInRoot
        val start = if (event.startOffset != Offset.Zero) {
            event.startOffset - overlayTopLeftInRoot
        } else {
            Offset(targetOffset.x, (targetOffset.y - 420f).coerceAtLeast(40f))
        }

        // Parabolic quadratic Bezier curve with clean horizontal & vertical arch
        val horizontalPull = if (event.target == DropTarget.BOOKMARKS) -130f else 130f
        val control = Offset(
            x = (start.x + targetOffset.x) * 0.5f + horizontalPull,
            y = min(start.y, targetOffset.y) - 110f
        )
        val oneMinusT = 1f - t
        val curX = oneMinusT * oneMinusT * start.x +
            2f * oneMinusT * t * control.x +
            t * t * targetOffset.x
        val curY = oneMinusT * oneMinusT * start.y +
            2f * oneMinusT * t * control.y +
            t * t * targetOffset.y

        val scale = when {
            t < 0.35f -> 0.85f + (t / 0.35f) * 0.27f
            else -> 1.12f - ((t - 0.35f) / 0.65f) * 0.74f
        }.coerceAtLeast(0.32f)

        val alpha = if (t > 0.88f) ((1f - t) / 0.12f).coerceIn(0f, 1f) else 1f
        val isBookmark = event.target == DropTarget.BOOKMARKS
        val badgeBg = if (isBookmark) Color(0xFFF59E0B) else MaterialTheme.colorScheme.primary
        val badgeContent = if (isBookmark) Color(0xFF1F1300) else MaterialTheme.colorScheme.onPrimary

        Surface(
            modifier = Modifier
                .offset { IntOffset((curX - 64f).roundToInt(), (curY - 18f).roundToInt()) }
                .scale(scale)
                .alpha(alpha),
            shape = RoundedCornerShape(18.dp),
            color = badgeBg,
            shadowElevation = 12.dp,
            border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.75f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (isBookmark) Icons.Rounded.Star else Icons.Rounded.Tab,
                    contentDescription = null,
                    tint = badgeContent,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = event.label.take(12).ifBlank { if (isBookmark) "已收藏" else "新标签" },
                    color = badgeContent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Helper suspend bounce curve for the bottom bar tabs (`1.0 -> 1.24 -> 1.0`).
 */
suspend fun playTabBounce(animatable: Animatable<Float, *>) {
    animatable.snapTo(1f)
    animatable.animateTo(
        targetValue = 1.24f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing)
    )
    animatable.animateTo(
        targetValue = 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        )
    )
}

/**
 * Full Hub Drawer docked directly above the Bottom 2-Tab Bar, switching smoothly between:
 * - 「标签组」: Chrome-style collapsible real-thumbnail card groups + individual tab renaming
 * - 「收藏」: Collapsible BookmarkFolder sections + per-item rename/move/delete
 */
@Composable
fun BrowserHubDrawer(
    section: HubSection,
    repo: SpaceRepository,
    tabs: List<BrowserTabRecord>,
    activeTabId: String?,
    groups: List<TabGroup>,
    bookmarks: List<Bookmark>,
    bookmarkFolders: List<BookmarkFolder>,
    sniffedCountByTabId: Map<String, Int>,
    thumbnailRefreshTick: Int,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onCreateTab: (groupId: String?) -> Unit,
    onMoveTabToGroup: (tabId: String, groupId: String?) -> Unit,
    onDeleteGroup: (groupId: String, closeTabs: Boolean) -> Unit,
    onOpenBookmarkCurrentTab: (Bookmark) -> Unit,
    onOpenBookmarkNewTab: (Bookmark) -> Unit,
    onAddBookmarkUrl: (title: String, url: String, folderId: String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        color = colors.surface,
        border = BorderStroke(0.8.dp, colors.outline.copy(alpha = 0.6f)),
        shadowElevation = 18.dp
    ) {
        when (section) {
            HubSection.GROUPS -> TabGroupsHubContent(
                repo = repo,
                tabs = tabs,
                activeTabId = activeTabId,
                groups = groups,
                sniffedCountByTabId = sniffedCountByTabId,
                thumbnailRefreshTick = thumbnailRefreshTick,
                onSelectTab = onSelectTab,
                onCloseTab = onCloseTab,
                onCreateTab = onCreateTab,
                onMoveTabToGroup = onMoveTabToGroup,
                onDeleteGroup = onDeleteGroup,
                onDismiss = onDismiss
            )

            HubSection.BOOKMARKS -> BookmarksHubContent(
                repo = repo,
                bookmarks = bookmarks,
                folders = bookmarkFolders,
                onOpenBookmarkCurrentTab = onOpenBookmarkCurrentTab,
                onOpenBookmarkNewTab = onOpenBookmarkNewTab,
                onAddBookmarkUrl = onAddBookmarkUrl,
                onDismiss = onDismiss
            )
        }
    }
}

@Composable
private fun TabGroupsHubContent(
    repo: SpaceRepository,
    tabs: List<BrowserTabRecord>,
    activeTabId: String?,
    groups: List<TabGroup>,
    sniffedCountByTabId: Map<String, Int>,
    thumbnailRefreshTick: Int,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onCreateTab: (groupId: String?) -> Unit,
    onMoveTabToGroup: (tabId: String, groupId: String?) -> Unit,
    onDeleteGroup: (groupId: String, closeTabs: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var renamingGroup by remember { mutableStateOf<TabGroup?>(null) }
    var deletingGroup by remember { mutableStateOf<TabGroup?>(null) }
    var renamingTab by remember { mutableStateOf<BrowserTabRecord?>(null) }
    var ungroupedCollapsed by remember { mutableStateOf(false) }

    val knownGroupIds = remember(groups) { groups.map { it.id }.toSet() }
    val tabsByGroup = remember(tabs, knownGroupIds) {
        tabs.groupBy { tab -> tab.groupId?.takeIf { it in knownGroupIds } }
    }
    val ungroupedTabs = tabsByGroup[null].orEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        // Drawer Top Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "标签组",
                    color = colors.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${tabs.size} 个网页 · ${groups.size} 个分组",
                    color = colors.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { showCreateGroupDialog = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "新建标签组", fontSize = 12.sp)
                }
                Button(
                    onClick = { onCreateTab(null) },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(text = "新标签", fontSize = 12.sp)
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
        ) {
            val columns = when {
                maxWidth >= 820.dp -> 4
                maxWidth >= 540.dp -> 3
                else -> 2
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Created Tab Groups (each collapsible with real webpage thumbnail grid when expanded)
                groups.forEach { group ->
                    val groupTabs = tabsByGroup[group.id].orEmpty()
                    val groupColor = Color(group.colorHex)

                    item(key = "group_header_${group.id}") {
                        TabGroupHeaderBar(
                            name = group.name,
                            tabCount = groupTabs.size,
                            accentColor = groupColor,
                            isCollapsed = group.isCollapsed,
                            onToggleCollapse = { repo.toggleGroupCollapsed(group.id) },
                            onAddTab = { onCreateTab(group.id) },
                            onRename = { renamingGroup = group },
                            onDelete = { deletingGroup = group }
                        )
                    }

                    if (!group.isCollapsed) {
                        if (groupTabs.isEmpty()) {
                            item(key = "group_empty_${group.id}") {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.surfaceVariant.copy(alpha = 0.35f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "此分组暂无网页，点右侧 + 添加网页，或将其他网页移入此组",
                                        color = colors.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                        } else {
                            val rows = groupTabs.chunked(columns)
                            items(
                                items = rows,
                                key = { row -> "group_${group.id}_row_${row.first().id}" }
                            ) { rowTabs ->
                                ThumbnailCardRow(
                                    rowTabs = rowTabs,
                                    columns = columns,
                                    activeTabId = activeTabId,
                                    accentColor = groupColor,
                                    groups = groups,
                                    sniffedCountByTabId = sniffedCountByTabId,
                                    thumbnailRefreshTick = thumbnailRefreshTick,
                                    onSelectTab = onSelectTab,
                                    onCloseTab = onCloseTab,
                                    onRenameTab = { renamingTab = it },
                                    onMoveTabToGroup = onMoveTabToGroup
                                )
                            }
                        }
                    }
                }

                // Ungrouped Webpages section
                if (ungroupedTabs.isNotEmpty() || groups.isEmpty()) {
                    item(key = "ungrouped_header") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.surfaceVariant.copy(alpha = 0.65f),
                            border = BorderStroke(0.7.dp, colors.outline.copy(alpha = 0.45f)),
                            onClick = { ungroupedCollapsed = !ungroupedCollapsed },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (ungroupedCollapsed) {
                                            Icons.Rounded.ChevronRight
                                        } else {
                                            Icons.Rounded.ExpandMore
                                        },
                                        contentDescription = null,
                                        tint = colors.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "未分组网页",
                                        color = colors.onSurface,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "(${ungroupedTabs.size})",
                                        color = colors.onSurfaceVariant,
                                        fontSize = 12.sp
                                    )
                                }
                                IconButton(
                                    onClick = { onCreateTab(null) },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "添加未分组标签",
                                        tint = colors.primary,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (!ungroupedCollapsed && ungroupedTabs.isNotEmpty()) {
                        val rows = ungroupedTabs.chunked(columns)
                        items(
                            items = rows,
                            key = { row -> "ungrouped_row_${row.first().id}" }
                        ) { rowTabs ->
                            ThumbnailCardRow(
                                rowTabs = rowTabs,
                                columns = columns,
                                activeTabId = activeTabId,
                                accentColor = colors.primary,
                                groups = groups,
                                sniffedCountByTabId = sniffedCountByTabId,
                                thumbnailRefreshTick = thumbnailRefreshTick,
                                onSelectTab = onSelectTab,
                                onCloseTab = onCloseTab,
                                onRenameTab = { renamingTab = it },
                                onMoveTabToGroup = onMoveTabToGroup
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        CreateTabGroupDialog(
            onDismiss = { showCreateGroupDialog = false },
            onConfirm = { name, colorHex ->
                repo.createGroup(name = name, colorHex = colorHex)
                showCreateGroupDialog = false
            }
        )
    }

    renamingGroup?.let { target ->
        SimpleTextInputDialog(
            title = "重命名标签组",
            label = "分组名称",
            initialValue = target.name,
            onDismiss = { renamingGroup = null },
            onConfirm = { newName ->
                repo.renameGroup(target.id, newName)
                renamingGroup = null
            }
        )
    }

    deletingGroup?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingGroup = null },
            containerColor = colors.surface,
            title = { Text("删除标签组「${target.name}」", color = colors.onSurface, fontSize = 16.sp) },
            text = {
                Text(
                    "选择仅解散分组（保留组内网页），或同时关闭组内所有网页。",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteGroup(target.id, true)
                        deletingGroup = null
                    }
                ) {
                    Text("删除并关闭网页", color = Color(0xFFEF4444))
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { deletingGroup = null }) {
                        Text("取消", color = colors.onSurfaceVariant)
                    }
                    TextButton(
                        onClick = {
                            onDeleteGroup(target.id, false)
                            deletingGroup = null
                        }
                    ) {
                        Text("仅解散分组", color = colors.primary)
                    }
                }
            }
        )
    }

    renamingTab?.let { target ->
        SimpleTextInputDialog(
            title = "自定义网页名称",
            label = "自定义名称（留空恢复网页原标题）",
            initialValue = target.customTitle.ifBlank { target.displayTitle },
            allowEmpty = true,
            onDismiss = { renamingTab = null },
            onConfirm = { newTitle ->
                repo.renameTab(target.id, newTitle)
                renamingTab = null
            }
        )
    }
}

@Composable
private fun TabGroupHeaderBar(
    name: String,
    tabCount: Int,
    accentColor: Color,
    isCollapsed: Boolean,
    onToggleCollapse: () -> Unit,
    onAddTab: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.5f)),
        onClick = onToggleCollapse,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isCollapsed) Icons.Rounded.ChevronRight else Icons.Rounded.ExpandMore,
                contentDescription = if (isCollapsed) "展开" else "收起",
                tint = accentColor,
                modifier = Modifier.size(19.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = name,
                    color = colors.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "($tabCount)",
                    color = colors.onSurfaceVariant,
                    fontSize = 12.sp
                )
            }
            IconButton(onClick = onAddTab, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "在此组新建标签",
                    tint = accentColor,
                    modifier = Modifier.size(17.dp)
                )
            }
            IconButton(onClick = onRename, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "重命名分组",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "删除分组",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun ThumbnailCardRow(
    rowTabs: List<BrowserTabRecord>,
    columns: Int,
    activeTabId: String?,
    accentColor: Color,
    groups: List<TabGroup>,
    sniffedCountByTabId: Map<String, Int>,
    thumbnailRefreshTick: Int,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onRenameTab: (BrowserTabRecord) -> Unit,
    onMoveTabToGroup: (tabId: String, groupId: String?) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        rowTabs.forEach { tab ->
            TabThumbnailCard(
                tab = tab,
                isActive = tab.id == activeTabId,
                accentColor = accentColor,
                groups = groups,
                sniffedCount = sniffedCountByTabId[tab.id] ?: 0,
                thumbnailRefreshTick = thumbnailRefreshTick,
                onSelect = { onSelectTab(tab.id) },
                onClose = { onCloseTab(tab.id) },
                onRename = { onRenameTab(tab) },
                onMoveToGroup = { targetGroupId -> onMoveTabToGroup(tab.id, targetGroupId) },
                modifier = Modifier.weight(1f)
            )
        }
        repeat(columns - rowTabs.size) {
            Spacer(modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun TabThumbnailCard(
    tab: BrowserTabRecord,
    isActive: Boolean,
    accentColor: Color,
    groups: List<TabGroup>,
    sniffedCount: Int,
    thumbnailRefreshTick: Int,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    onRename: () -> Unit,
    onMoveToGroup: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    var showMoveMenu by remember { mutableStateOf(false) }

    val thumbnailBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = tab.thumbnailPath,
        key2 = thumbnailRefreshTick
    ) {
        value = withContext(Dispatchers.IO) {
            val path = tab.thumbnailPath ?: return@withContext null
            val file = File(path)
            if (!file.exists() || file.length() <= 0L) return@withContext null
            runCatching {
                BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
            }.getOrNull()
        }
    }

    val hostLabel = remember(tab.url) {
        if (tab.url.isBlank()) "搜索主页" else (VideoSniffer.extractHost(tab.url) ?: tab.url)
    }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(
            width = if (isActive) 2.dp else 0.9.dp,
            color = if (isActive) accentColor else colors.outline.copy(alpha = 0.55f)
        ),
        shadowElevation = if (isActive) 6.dp else 1.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Compact Chrome-style card top bar with custom title + rename + move + close
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface.copy(alpha = 0.92f))
                    .padding(start = 8.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = tab.displayTitle,
                    color = colors.onSurface,
                    fontSize = 11.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onRename, modifier = Modifier.size(24.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "重命名网页",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Box {
                    IconButton(onClick = { showMoveMenu = true }, modifier = Modifier.size(24.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.DriveFileMove,
                            contentDescription = "移动到标签组",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMoveMenu,
                        onDismissRequest = { showMoveMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("移出分组（未分组）", fontSize = 12.sp) },
                            onClick = {
                                showMoveMenu = false
                                onMoveToGroup(null)
                            }
                        )
                        groups.forEach { group ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(Color(group.colorHex))
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(group.name, fontSize = 12.sp)
                                    }
                                },
                                onClick = {
                                    showMoveMenu = false
                                    onMoveToGroup(group.id)
                                }
                            )
                        }
                    }
                }
                IconButton(onClick = onClose, modifier = Modifier.size(24.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭网页",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            // Real Webpage Visual Thumbnail Preview Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(116.dp)
                    .background(colors.background)
            ) {
                val bmp = thumbnailBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp,
                        contentDescription = tab.displayTitle,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // Clean visual placeholder for blank homepage or not-yet-captured page
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        accentColor.copy(alpha = 0.14f),
                                        colors.background
                                    )
                                )
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                tint = accentColor.copy(alpha = 0.75f),
                                modifier = Modifier.size(26.dp)
                            )
                            Spacer(modifier = Modifier.height(5.dp))
                            Text(
                                text = hostLabel,
                                color = colors.onSurfaceVariant,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Popup badge if spawned via window.open
                if (tab.isPopupChildOfTabId != null) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xCCF59E0B))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = "跳转页",
                            color = Color.Black,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Bottom gradient + host/video pill overlay
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color(0xBB000000))
                            )
                        )
                        .padding(horizontal = 7.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = hostLabel,
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (sniffedCount > 0) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(0xDD0284C7))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = sniffedCount.toString(),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookmarksHubContent(
    repo: SpaceRepository,
    bookmarks: List<Bookmark>,
    folders: List<BookmarkFolder>,
    onOpenBookmarkCurrentTab: (Bookmark) -> Unit,
    onOpenBookmarkNewTab: (Bookmark) -> Unit,
    onAddBookmarkUrl: (title: String, url: String, folderId: String?) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showAddBookmarkDialog by remember { mutableStateOf(false) }
    var renamingFolder by remember { mutableStateOf<BookmarkFolder?>(null) }
    var renamingBookmark by remember { mutableStateOf<Bookmark?>(null) }

    val knownFolderIds = remember(folders) { folders.map { it.id }.toSet() }
    val bookmarksByFolder = remember(bookmarks, knownFolderIds) {
        bookmarks.groupBy { bm -> bm.folderId?.takeIf { it in knownFolderIds } }
    }
    val unfiledBookmarks = bookmarksByFolder[null].orEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "收藏",
                    color = colors.onSurface,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${bookmarks.size} 个网址 · ${folders.size} 个分栏",
                    color = colors.onSurfaceVariant,
                    fontSize = 11.sp
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { showCreateFolderDialog = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(text = "新建分栏", fontSize = 12.sp)
                }
                Button(
                    onClick = { showAddBookmarkDialog = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(text = "添加网址", fontSize = 12.sp)
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "关闭",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (bookmarks.isEmpty() && folders.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "当前空间暂无收藏，浏览网页时点击顶部星标即可收藏并落入此处",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                folders.forEach { folder ->
                    val folderItems = bookmarksByFolder[folder.id].orEmpty()
                    item(key = "bm_folder_${folder.id}") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = colors.primaryContainer.copy(alpha = 0.45f),
                            border = BorderStroke(0.8.dp, colors.primary.copy(alpha = 0.4f)),
                            onClick = { repo.toggleBookmarkFolderCollapsed(folder.id) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (folder.isCollapsed) {
                                        Icons.Rounded.ChevronRight
                                    } else {
                                        Icons.Rounded.ExpandMore
                                    },
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = colors.primary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = folder.name,
                                        color = colors.onSurface,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "(${folderItems.size})",
                                        color = colors.onSurfaceVariant,
                                        fontSize = 12.sp
                                    )
                                }
                                IconButton(
                                    onClick = { renamingFolder = folder },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "重命名分栏",
                                        tint = colors.onSurfaceVariant,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { repo.deleteBookmarkFolder(folder.id) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.DeleteOutline,
                                        contentDescription = "删除分栏",
                                        tint = colors.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (!folder.isCollapsed) {
                        if (folderItems.isEmpty()) {
                            item(key = "bm_folder_empty_${folder.id}") {
                                Text(
                                    text = "分栏内暂无收藏，可从下方收藏移入此分栏",
                                    color = colors.onSurfaceVariant,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                                )
                            }
                        } else {
                            items(items = folderItems, key = { "bm_${it.id}" }) { bookmark ->
                                BookmarkHubRow(
                                    bookmark = bookmark,
                                    folders = folders,
                                    onOpenCurrent = { onOpenBookmarkCurrentTab(bookmark) },
                                    onOpenNewTab = { onOpenBookmarkNewTab(bookmark) },
                                    onRename = { renamingBookmark = bookmark },
                                    onMoveToFolder = { targetId ->
                                        repo.moveBookmarkToFolder(bookmark.id, targetId)
                                    },
                                    onDelete = { repo.removeBookmarkById(bookmark.id) }
                                )
                            }
                        }
                    }
                }

                if (unfiledBookmarks.isNotEmpty()) {
                    if (folders.isNotEmpty()) {
                        item(key = "bm_unfiled_header") {
                            Text(
                                text = "未分栏收藏 (${unfiledBookmarks.size})",
                                color = colors.onSurfaceVariant,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                            )
                        }
                    }
                    items(items = unfiledBookmarks, key = { "bm_unfiled_${it.id}" }) { bookmark ->
                        BookmarkHubRow(
                            bookmark = bookmark,
                            folders = folders,
                            onOpenCurrent = { onOpenBookmarkCurrentTab(bookmark) },
                            onOpenNewTab = { onOpenBookmarkNewTab(bookmark) },
                            onRename = { renamingBookmark = bookmark },
                            onMoveToFolder = { targetId ->
                                repo.moveBookmarkToFolder(bookmark.id, targetId)
                            },
                            onDelete = { repo.removeBookmarkById(bookmark.id) }
                        )
                    }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        SimpleTextInputDialog(
            title = "新建收藏分栏",
            label = "分栏名称",
            initialValue = "",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                repo.createBookmarkFolder(name)
                showCreateFolderDialog = false
            }
        )
    }

    if (showAddBookmarkDialog) {
        AddBookmarkToFolderDialog(
            folders = folders,
            onDismiss = { showAddBookmarkDialog = false },
            onConfirm = { title, url, folderId ->
                onAddBookmarkUrl(title, url, folderId)
                showAddBookmarkDialog = false
            }
        )
    }

    renamingFolder?.let { target ->
        SimpleTextInputDialog(
            title = "重命名收藏分栏",
            label = "分栏名称",
            initialValue = target.name,
            onDismiss = { renamingFolder = null },
            onConfirm = { newName ->
                repo.renameBookmarkFolder(target.id, newName)
                renamingFolder = null
            }
        )
    }

    renamingBookmark?.let { target ->
        SimpleTextInputDialog(
            title = "重命名收藏",
            label = "收藏名称",
            initialValue = target.title,
            onDismiss = { renamingBookmark = null },
            onConfirm = { newTitle ->
                repo.renameBookmark(target.id, newTitle)
                renamingBookmark = null
            }
        )
    }
}

@Composable
private fun BookmarkHubRow(
    bookmark: Bookmark,
    folders: List<BookmarkFolder>,
    onOpenCurrent: () -> Unit,
    onOpenNewTab: () -> Unit,
    onRename: () -> Unit,
    onMoveToFolder: (String?) -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var showMoveMenu by remember { mutableStateOf(false) }
    val hostLabel = remember(bookmark.url) {
        VideoSniffer.extractHost(bookmark.url) ?: bookmark.url
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(0.7.dp, colors.outline.copy(alpha = 0.45f)),
        onClick = onOpenCurrent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Star,
                contentDescription = null,
                tint = Color(0xFFFBBF24),
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bookmark.title.ifBlank { hostLabel },
                    color = colors.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = hostLabel,
                    color = colors.onSurfaceVariant,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onOpenNewTab, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "在新标签页打开",
                    tint = colors.primary,
                    modifier = Modifier.size(16.dp)
                )
            }
            IconButton(onClick = onRename, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "重命名收藏",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
            }
            if (folders.isNotEmpty()) {
                Box {
                    IconButton(onClick = { showMoveMenu = true }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.DriveFileMove,
                            contentDescription = "移动分栏",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMoveMenu,
                        onDismissRequest = { showMoveMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("移出分栏（未分栏）", fontSize = 12.sp) },
                            onClick = {
                                showMoveMenu = false
                                onMoveToFolder(null)
                            }
                        )
                        folders.forEach { folder ->
                            DropdownMenuItem(
                                text = { Text(folder.name, fontSize = 12.sp) },
                                onClick = {
                                    showMoveMenu = false
                                    onMoveToFolder(folder.id)
                                }
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "删除收藏",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun CreateTabGroupDialog(
    onDismiss: () -> Unit,
    onConfirm: (name: String, colorHex: Long) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf(GROUP_ACCENT_COLORS.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("新建标签组", color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("分组名称") },
                    placeholder = { Text("例如：追剧 / 学习 / 资讯") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GROUP_ACCENT_COLORS.forEach { hex ->
                        val isChosen = selectedColor == hex
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .then(
                                    if (isChosen) {
                                        Modifier.border(2.5.dp, colors.onSurface, CircleShape)
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { selectedColor = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim().ifBlank { "新建分组" }, selectedColor) }
            ) {
                Text("创建", color = colors.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceVariant)
            }
        }
    )
}

@Composable
private fun AddBookmarkToFolderDialog(
    folders: List<BookmarkFolder>,
    onDismiss: () -> Unit,
    onConfirm: (title: String, url: String, folderId: String?) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var title by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var selectedFolderId by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text("添加收藏网址", color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("网址") },
                    placeholder = { Text("例如 m.bilibili.com") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (folders.isNotEmpty()) {
                    Text(text = "所属分栏", color = colors.onSurfaceVariant, fontSize = 12.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (selectedFolderId == null) colors.primary else colors.surfaceVariant,
                            onClick = { selectedFolderId = null }
                        ) {
                            Text(
                                text = "未分栏",
                                color = if (selectedFolderId == null) colors.onPrimary else colors.onSurface,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                        folders.take(3).forEach { folder ->
                            val picked = selectedFolderId == folder.id
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (picked) colors.primary else colors.surfaceVariant,
                                onClick = { selectedFolderId = folder.id }
                            ) {
                                Text(
                                    text = folder.name,
                                    color = if (picked) colors.onPrimary else colors.onSurface,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(title, url, selectedFolderId) },
                enabled = url.trim().isNotEmpty()
            ) {
                Text("保存", color = if (url.trim().isNotEmpty()) colors.primary else colors.onSurfaceVariant)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceVariant)
            }
        }
    )
}

@Composable
private fun SimpleTextInputDialog(
    title: String,
    label: String,
    initialValue: String,
    allowEmpty: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var text by remember(initialValue) { mutableStateOf(initialValue) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = { Text(title, color = colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            val enabled = allowEmpty || text.trim().isNotEmpty()
            TextButton(
                onClick = { onConfirm(text.trim()) },
                enabled = enabled
            ) {
                Text("确定", color = if (enabled) colors.primary else colors.onSurfaceVariant)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.onSurfaceVariant)
            }
        }
    )
}
