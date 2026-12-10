package com.pomorlyk.scrubbrowser.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pomorlyk.scrubbrowser.data.HistoryEntry
import com.pomorlyk.scrubbrowser.data.SearchEngine
import com.pomorlyk.scrubbrowser.data.SettingsStore
import com.pomorlyk.scrubbrowser.data.SpaceId
import com.pomorlyk.scrubbrowser.data.SpaceRepository
import com.pomorlyk.scrubbrowser.data.ThemeMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PinModalMode {
    VERIFY_ENTER_HIDDEN,
    SET_OR_UPDATE_PIN
}

/**
 * Full browser settings modal covering per-space incognito mode, dynamic theme,
 * search engine selector (+ custom %s template), popup new-tab toggle,
 * per-space history viewer & data cleanup, and disguised Hidden Space entry.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun BrowserSettingsDialog(
    settingsStore: SettingsStore,
    activeSpace: SpaceId,
    repo: SpaceRepository,
    onDismiss: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onClearWebCache: () -> Unit,
    onSpaceSwitched: (SpaceId) -> Unit
) {
    val settings by settingsStore.settings.collectAsState()
    val history by repo.history.collectAsState()
    val searchHistory by repo.searchHistory.collectAsState()
    val colors = MaterialTheme.colorScheme

    val isHiddenSpace = activeSpace == SpaceId.HIDDEN
    val isIncognito = if (isHiddenSpace) settings.incognitoHidden else settings.incognitoNormal

    var showHistoryViewer by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var pinModalMode by remember { mutableStateOf<PinModalMode?>(null) }

    var customNameInput by remember(settings.customSearchName) {
        mutableStateOf(settings.customSearchName)
    }
    var customTemplateInput by remember(settings.customSearchTemplate) {
        mutableStateOf(settings.customSearchTemplate)
    }

    // Track timestamps for disguised 3-tap-within-1.5s entry
    val disguisedTapTimestamps = remember { mutableStateListOf<Long>() }

    val triggerHiddenEntry: () -> Unit = {
        if (isHiddenSpace) {
            onSpaceSwitched(SpaceId.NORMAL)
            onDismiss()
        } else if (settings.hiddenPin.isNotBlank()) {
            pinModalMode = PinModalMode.VERIFY_ENTER_HIDDEN
        } else {
            onSpaceSwitched(SpaceId.HIDDEN)
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .heightIn(max = 720.dp),
            shape = RoundedCornerShape(22.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.7f)),
            shadowElevation = 16.dp
        ) {
            if (showHistoryViewer) {
                SpaceHistoryViewer(
                    history = history,
                    onBack = { showHistoryViewer = false },
                    onOpenEntry = { entry ->
                        showHistoryViewer = false
                        onDismiss()
                        onOpenUrl(entry.url)
                    },
                    onDeleteEntry = { entry -> repo.removeHistoryEntry(entry.url) },
                    onClearAll = {
                        repo.clearHistory()
                        statusBanner = "已清除当前空间浏览记录"
                    }
                )
            } else {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 10.dp, top = 14.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "浏览器设置",
                            color = colors.onSurface,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "关闭设置",
                                tint = colors.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(color = colors.outline.copy(alpha = 0.5f))

                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        if (statusBanner != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.primaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = statusBanner.orEmpty(),
                                    color = colors.onPrimaryContainer,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }

                        // Hidden Space Management Controls (only visible when ALREADY inside Hidden Space)
                        if (isHiddenSpace) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.primaryContainer.copy(alpha = 0.55f),
                                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.Shield,
                                                contentDescription = null,
                                                tint = colors.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "隐藏独立空间",
                                                color = colors.onSurface,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Button(
                                            onClick = {
                                                onSpaceSwitched(SpaceId.NORMAL)
                                                onDismiss()
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = colors.primary,
                                                contentColor = colors.onPrimary
                                            ),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.height(34.dp)
                                        ) {
                                            Text(text = "退出隐藏空间", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }

                                    Text(
                                        text = "当前标签组、缩略图、收藏、搜索与浏览记录与正常空间完全隔离。",
                                        color = colors.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "设置/修改 4位伪入口密码",
                                                color = colors.onSurface,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                            Text(
                                                text = if (settings.hiddenPin.isNotEmpty()) "已启用 4 位数字密码" else "未设置（可直接进入）",
                                                color = colors.onSurfaceVariant,
                                                fontSize = 11.sp
                                            )
                                        }
                                        OutlinedButton(
                                            onClick = { pinModalMode = PinModalMode.SET_OR_UPDATE_PIN },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Lock,
                                                contentDescription = null,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = if (settings.hiddenPin.isNotEmpty()) "修改密码" else "设置密码",
                                                fontSize = 12.sp
                                            )
                                        }
                                    }

                                    SettingsSwitchRow(
                                        title = "退到后台自动切回正常空间",
                                        subtitle = "离开应用时自动退出隐藏空间，再次打开直接回到正常空间",
                                        checked = settings.hiddenAutoLockOnBackground,
                                        onCheckedChange = { checked ->
                                            settingsStore.updateSettings {
                                                it.copy(hiddenAutoLockOnBackground = checked)
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        // Section 1: Browsing & Privacy switches
                        SettingsSectionCard(title = "浏览模式") {
                            SettingsSwitchRow(
                                title = "无痕浏览模式",
                                subtitle = "开启后不保存当前空间的浏览与搜索记录，退出时自动清除 Cookie",
                                checked = isIncognito,
                                onCheckedChange = { enabled ->
                                    settingsStore.updateSettings { current ->
                                        if (isHiddenSpace) {
                                            current.copy(incognitoHidden = enabled)
                                        } else {
                                            current.copy(incognitoNormal = enabled)
                                        }
                                    }
                                    if (!enabled) {
                                        onClearWebCache()
                                    }
                                }
                            )

                            HorizontalDivider(
                                color = colors.outline.copy(alpha = 0.35f),
                                modifier = Modifier.padding(vertical = 4.dp)
                            )

                            SettingsSwitchRow(
                                title = "允许网页弹窗跳新标签页",
                                subtitle = "解决视频网站点击播放被广告跳转死循环的问题，可一键关闭跳转页返回原播放页",
                                checked = settings.popupNewTabEnabled,
                                onCheckedChange = { enabled ->
                                    settingsStore.updateSettings { it.copy(popupNewTabEnabled = enabled) }
                                }
                            )
                        }

                        // Section 2: Player Scrub Bar Settings
                        SettingsSectionCard(title = "播放器进度条") {
                            SettingsSwitchRow(
                                title = "进度条允许点击直接跳转",
                                subtitle = "关闭时像苹果一样只能相对拖动，触碰后方不误跳（默认关闭）",
                                checked = settings.barTapToSeek,
                                onCheckedChange = { enabled ->
                                    settingsStore.updateSettings { it.copy(barTapToSeek = enabled) }
                                }
                            )
                        }

                        // Section 3: Appearance Theme
                        SettingsSectionCard(title = "外观主题") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val options = listOf(
                                    ThemeMode.DARK to "深色",
                                    ThemeMode.LIGHT to "浅色",
                                    ThemeMode.SYSTEM to "跟随系统"
                                )
                                options.forEach { (mode, label) ->
                                    val selected = settings.themeMode == mode
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp)),
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (selected) colors.primary else colors.surface,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) colors.primary else colors.outline.copy(alpha = 0.6f)
                                        ),
                                        onClick = {
                                            settingsStore.updateSettings { it.copy(themeMode = mode) }
                                        }
                                    ) {
                                        Box(
                                            modifier = Modifier.padding(vertical = 9.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = label,
                                                color = if (selected) colors.onPrimary else colors.onSurface,
                                                fontSize = 13.sp,
                                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Section 3: Search Engine
                        SettingsSectionCard(title = "默认搜索引擎") {
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                SearchEngine.BUILT_IN_SEARCH_ENGINES.forEach { engine ->
                                    val selected = settings.searchEngineId.equals(engine.id, ignoreCase = true)
                                    EngineChoiceChip(
                                        label = engine.name,
                                        selected = selected,
                                        onClick = {
                                            settingsStore.updateSettings { it.copy(searchEngineId = engine.id) }
                                        }
                                    )
                                }
                                val customSelected = settings.searchEngineId == SettingsStore.CUSTOM_ENGINE_ID
                                EngineChoiceChip(
                                    label = settings.customSearchName.ifBlank { "自定义" },
                                    selected = customSelected,
                                    onClick = {
                                        settingsStore.updateSettings {
                                            it.copy(searchEngineId = SettingsStore.CUSTOM_ENGINE_ID)
                                        }
                                    }
                                )
                            }

                            if (settings.searchEngineId == SettingsStore.CUSTOM_ENGINE_ID) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = customNameInput,
                                    onValueChange = { customNameInput = it },
                                    label = { Text("自定义引擎名称", fontSize = 12.sp) },
                                    placeholder = { Text("例如：搜狗 / 360", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = customTemplateInput,
                                    onValueChange = { customTemplateInput = it },
                                    label = { Text("搜索 URL 模板（用 %s 代表搜索词）", fontSize = 12.sp) },
                                    placeholder = { Text("https://example.com/search?q=%s", fontSize = 12.sp) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    Button(
                                        onClick = {
                                            val tpl = customTemplateInput.trim()
                                            if (tpl.isNotEmpty()) {
                                                settingsStore.updateSettings {
                                                    it.copy(
                                                        searchEngineId = SettingsStore.CUSTOM_ENGINE_ID,
                                                        customSearchName = customNameInput.trim().ifBlank { "自定义" },
                                                        customSearchTemplate = tpl
                                                    )
                                                }
                                                statusBanner = "自定义搜索引擎已保存"
                                            }
                                        },
                                        enabled = customTemplateInput.trim().isNotEmpty(),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("保存模板", fontSize = 12.sp)
                                    }
                                }
                            }
                        }

                        // Section 4: Privacy & Space Data
                        SettingsSectionCard(title = "隐私与数据（仅当前空间）") {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.surface,
                                border = BorderStroke(0.8.dp, colors.outline.copy(alpha = 0.55f)),
                                onClick = { showHistoryViewer = true },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Rounded.History,
                                            contentDescription = null,
                                            tint = colors.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "查看当前空间浏览历史",
                                            color = colors.onSurface,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Text(
                                        text = "${history.size} 条 ›",
                                        color = colors.onSurfaceVariant,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        repo.clearHistory()
                                        statusBanner = "已清除当前空间浏览记录"
                                    },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "清除浏览(${history.size})",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        repo.clearSearchHistory()
                                        statusBanner = "已清除当前空间搜索记录"
                                    },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "清除搜索(${searchHistory.size})",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        onClearWebCache()
                                        statusBanner = "已清除网页缓存与 Cookie"
                                    },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "清除缓存",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Disguised Entry Footer: normal-looking version diagnostics item.
                        // Rapid 3 taps (<= 1.5s) OR long-press enters/exits Hidden Space.
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onClick = {
                                        val now = System.currentTimeMillis()
                                        disguisedTapTimestamps.removeAll { now - it > 1500L }
                                        disguisedTapTimestamps.add(now)
                                        if (disguisedTapTimestamps.size >= 3) {
                                            disguisedTapTimestamps.clear()
                                            triggerHiddenEntry()
                                        }
                                    },
                                    onLongClick = {
                                        disguisedTapTimestamps.clear()
                                        triggerHiddenEntry()
                                    }
                                ),
                            shape = RoundedCornerShape(12.dp),
                            color = colors.surfaceVariant.copy(alpha = 0.5f),
                            border = BorderStroke(0.6.dp, colors.outline.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Info,
                                    contentDescription = null,
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "关于内核 · v2.1.0",
                                        color = colors.onSurface,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "WebView 诊断与版本信息",
                                        color = colors.onSurfaceVariant,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 4-Digit PIN Modal (either verifying entry or configuring new PIN inside Hidden Space)
    val activePinMode = pinModalMode
    if (activePinMode != null) {
        PinPadDialog(
            mode = activePinMode,
            existingPin = settings.hiddenPin,
            onDismiss = { pinModalMode = null },
            onPinVerified = {
                pinModalMode = null
                onSpaceSwitched(SpaceId.HIDDEN)
                onDismiss()
            },
            onPinSaved = { newPin ->
                settingsStore.updateSettings { it.copy(hiddenPin = newPin) }
                pinModalMode = null
                statusBanner = if (newPin.isEmpty()) "已关闭 4 位伪入口密码" else "4 位伪入口密码已更新"
            }
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(0.7.dp, colors.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                color = colors.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            content()
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                color = colors.onSurfaceVariant,
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.onPrimary,
                checkedTrackColor = colors.primary
            )
        )
    }
}

@Composable
private fun EngineChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (selected) colors.primary else colors.surface,
        border = BorderStroke(
            1.dp,
            if (selected) colors.primary else colors.outline.copy(alpha = 0.6f)
        ),
        onClick = onClick
    ) {
        Text(
            text = label,
            color = if (selected) colors.onPrimary else colors.onSurface,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun SpaceHistoryViewer(
    history: List<HistoryEntry>,
    onBack: () -> Unit,
    onOpenEntry: (HistoryEntry) -> Unit,
    onDeleteEntry: (HistoryEntry) -> Unit,
    onClearAll: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val formatter = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回设置",
                        tint = colors.onSurface
                    )
                }
                Text(
                    text = "浏览历史 (${history.size})",
                    color = colors.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            if (history.isNotEmpty()) {
                TextButton(onClick = onClearAll) {
                    Text(text = "清空", color = colors.primary, fontSize = 13.sp)
                }
            }
        }

        HorizontalDivider(color = colors.outline.copy(alpha = 0.45f))

        if (history.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "当前空间暂无浏览记录",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(items = history, key = { "${it.url}_${it.visitedAtMs}" }) { entry ->
                    val timeText = remember(entry.visitedAtMs) {
                        formatter.format(Date(entry.visitedAtMs))
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.55f),
                        onClick = { onOpenEntry(entry) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Public,
                                contentDescription = null,
                                tint = colors.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.title.ifBlank { entry.url },
                                    color = colors.onSurface,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${VideoSniffer.extractHost(entry.url) ?: entry.url} · $timeText",
                                    color = colors.onSurfaceVariant,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { onDeleteEntry(entry) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除历史",
                                    tint = colors.onSurfaceVariant,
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
private fun PinPadDialog(
    mode: PinModalMode,
    existingPin: String,
    onDismiss: () -> Unit,
    onPinVerified: () -> Unit,
    onPinSaved: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var entered by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val handleDigit: (String) -> Unit = { digit ->
        if (entered.length < 4) {
            errorMsg = null
            val next = entered + digit
            entered = next
            if (next.length == 4) {
                when (mode) {
                    PinModalMode.VERIFY_ENTER_HIDDEN -> {
                        if (next == existingPin) {
                            onPinVerified()
                        } else {
                            errorMsg = "密码不正确，请重试"
                            entered = ""
                        }
                    }
                    PinModalMode.SET_OR_UPDATE_PIN -> {
                        onPinSaved(next)
                    }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = if (mode == PinModalMode.VERIFY_ENTER_HIDDEN) {
                    "输入 4 位验证密码"
                } else {
                    "设置 4 位伪入口密码"
                },
                color = colors.onSurface,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 4 PIN dots
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    for (i in 0 until 4) {
                        val filled = i < entered.length
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    if (filled) colors.primary else colors.outline.copy(alpha = 0.5f)
                                )
                        )
                    }
                }

                if (errorMsg != null) {
                    Text(
                        text = errorMsg.orEmpty(),
                        color = Color(0xFFEF4444),
                        fontSize = 12.sp
                    )
                }

                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("", "0", "DEL")
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            row.forEach { key ->
                                when (key) {
                                    "" -> Spacer(modifier = Modifier.size(56.dp))
                                    "DEL" -> {
                                        Surface(
                                            modifier = Modifier.size(56.dp),
                                            shape = CircleShape,
                                            color = colors.surfaceVariant,
                                            onClick = {
                                                if (entered.isNotEmpty()) {
                                                    entered = entered.dropLast(1)
                                                }
                                            }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.Backspace,
                                                    contentDescription = "退格",
                                                    tint = colors.onSurface,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                    else -> {
                                        Surface(
                                            modifier = Modifier.size(56.dp),
                                            shape = CircleShape,
                                            color = colors.surfaceVariant,
                                            onClick = { handleDigit(key) }
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = key,
                                                    color = colors.onSurface,
                                                    fontSize = 18.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (mode == PinModalMode.SET_OR_UPDATE_PIN && existingPin.isNotEmpty()) {
                TextButton(onClick = { onPinSaved("") }) {
                    Text(text = "清除密码", color = Color(0xFFEF4444))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = "取消", color = colors.onSurfaceVariant)
            }
        }
    )
}
