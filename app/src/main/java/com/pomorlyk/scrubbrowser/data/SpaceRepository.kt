package com.pomorlyk.scrubbrowser.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

class SpaceRepository(
    private val rootDir: File,
    val spaceId: SpaceId
) {
    private val lock = Any()

    private val tabsFile = File(rootDir, "tabs.json")
    private val groupsFile = File(rootDir, "groups.json")
    private val bookmarksFile = File(rootDir, "bookmarks.json")
    private val foldersFile = File(rootDir, "folders.json")
    private val historyFile = File(rootDir, "history.json")
    private val searchHistoryFile = File(rootDir, "search_history.json")
    private val thumbsDir = File(rootDir, "thumbs")

    private val _tabs = MutableStateFlow<List<BrowserTabRecord>>(emptyList())
    val tabs: StateFlow<List<BrowserTabRecord>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow<String?>(null)
    val activeTabId: StateFlow<String?> = _activeTabId.asStateFlow()

    private val _groups = MutableStateFlow<List<TabGroup>>(emptyList())
    val groups: StateFlow<List<TabGroup>> = _groups.asStateFlow()

    private val _bookmarks = MutableStateFlow<List<Bookmark>>(emptyList())
    val bookmarks: StateFlow<List<Bookmark>> = _bookmarks.asStateFlow()

    private val _bookmarkFolders = MutableStateFlow<List<BookmarkFolder>>(emptyList())
    val bookmarkFolders: StateFlow<List<BookmarkFolder>> = _bookmarkFolders.asStateFlow()

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()

    private val _searchHistory = MutableStateFlow<List<SearchHistoryEntry>>(emptyList())
    val searchHistory: StateFlow<List<SearchHistoryEntry>> = _searchHistory.asStateFlow()

    init {
        rootDir.mkdirs()
        thumbsDir.mkdirs()
        loadAll()
    }

    // ---- Tabs ----

    fun ensureAtLeastOneTab(): BrowserTabRecord = synchronized(lock) {
        val currentTabs = _tabs.value
        if (currentTabs.isNotEmpty()) {
            val currentActive = _activeTabId.value
            val existing = currentTabs.firstOrNull { it.id == currentActive }
            if (existing != null) return existing
            val fallback = currentTabs.maxByOrNull { it.lastAccessedMs } ?: currentTabs.first()
            _activeTabId.value = fallback.id
            saveTabsLocked()
            return fallback
        }
        createTabInternal(url = "", groupId = null, popupParentTabId = null, select = true)
    }

    fun createTab(
        url: String = "",
        groupId: String? = null,
        popupParentTabId: String? = null,
        select: Boolean = true
    ): BrowserTabRecord = synchronized(lock) {
        createTabInternal(url, groupId, popupParentTabId, select)
    }

    private fun createTabInternal(
        url: String,
        groupId: String?,
        popupParentTabId: String?,
        select: Boolean
    ): BrowserTabRecord {
        val tab = BrowserTabRecord(
            id = UUID.randomUUID().toString(),
            url = url.trim(),
            groupId = groupId,
            isPopupChildOfTabId = popupParentTabId,
            lastAccessedMs = System.currentTimeMillis()
        )
        _tabs.value = _tabs.value + tab
        if (select || _activeTabId.value == null) {
            _activeTabId.value = tab.id
        }
        saveTabsLocked()
        return tab
    }

    fun selectTab(tabId: String) = synchronized(lock) {
        val current = _tabs.value
        if (current.none { it.id == tabId }) return
        val now = System.currentTimeMillis()
        _tabs.value = current.map { tab ->
            if (tab.id == tabId) tab.copy(lastAccessedMs = now) else tab
        }
        _activeTabId.value = tabId
        saveTabsLocked()
    }

    fun updateTab(tabId: String, transform: (BrowserTabRecord) -> BrowserTabRecord) = synchronized(lock) {
        val current = _tabs.value
        var changed = false
        val updated = current.map { tab ->
            if (tab.id == tabId) {
                changed = true
                transform(tab).copy(id = tabId)
            } else {
                tab
            }
        }
        if (changed) {
            _tabs.value = updated
            saveTabsLocked()
        }
    }

    fun renameTab(tabId: String, customTitle: String) {
        updateTab(tabId) { it.copy(customTitle = customTitle.trim()) }
    }

    fun moveTabToGroup(tabId: String, groupId: String?) {
        updateTab(tabId) { it.copy(groupId = groupId) }
    }

    fun closeTab(tabId: String) = synchronized(lock) {
        val current = _tabs.value
        val index = current.indexOfFirst { it.id == tabId }
        if (index < 0) return

        val closing = current[index]
        val remaining = current.filterNot { it.id == tabId }
        deleteThumbnailFileQuietly(tabId)

        val nextActive = when {
            _activeTabId.value != tabId -> _activeTabId.value?.takeIf { id -> remaining.any { it.id == id } }
                ?: remaining.lastOrNull()?.id
            closing.isPopupChildOfTabId != null && remaining.any { it.id == closing.isPopupChildOfTabId } ->
                closing.isPopupChildOfTabId
            remaining.isEmpty() -> null
            else -> remaining[minOf(index, remaining.lastIndex)].id
        }

        _tabs.value = remaining
        _activeTabId.value = nextActive
        saveTabsLocked()
    }

    fun thumbnailFileFor(tabId: String): File {
        val safeName = SAFE_FILE_REGEX.replace(tabId, "_").ifBlank { "tab" }
        return File(thumbsDir, "$safeName.jpg")
    }

    fun saveThumbnailBytes(tabId: String, jpegBytes: ByteArray): String? = synchronized(lock) {
        if (jpegBytes.isEmpty()) return null
        return runCatching {
            thumbsDir.mkdirs()
            val target = thumbnailFileFor(tabId)
            atomicWriteBytes(target, jpegBytes)
            val path = target.absolutePath
            if (_tabs.value.any { it.id == tabId }) {
                _tabs.value = _tabs.value.map { tab ->
                    if (tab.id == tabId) tab.copy(thumbnailPath = path) else tab
                }
                saveTabsLocked()
            }
            path
        }.getOrNull()
    }

    // ---- Groups ----

    fun createGroup(name: String, colorHex: Long = 0xFF4CC9F0L): TabGroup = synchronized(lock) {
        val group = TabGroup(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "未命名分组" },
            colorHex = colorHex,
            isCollapsed = false,
            createdAtMs = System.currentTimeMillis()
        )
        _groups.value = _groups.value + group
        saveGroupsLocked()
        group
    }

    fun renameGroup(groupId: String, name: String) = synchronized(lock) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        var changed = false
        _groups.value = _groups.value.map { group ->
            if (group.id == groupId) {
                changed = true
                group.copy(name = clean)
            } else {
                group
            }
        }
        if (changed) saveGroupsLocked()
    }

    fun toggleGroupCollapsed(groupId: String) = synchronized(lock) {
        var changed = false
        _groups.value = _groups.value.map { group ->
            if (group.id == groupId) {
                changed = true
                group.copy(isCollapsed = !group.isCollapsed)
            } else {
                group
            }
        }
        if (changed) saveGroupsLocked()
    }

    fun deleteGroup(groupId: String, closeTabs: Boolean = false) = synchronized(lock) {
        val prevGroups = _groups.value
        val nextGroups = prevGroups.filterNot { it.id == groupId }
        if (nextGroups.size != prevGroups.size) {
            _groups.value = nextGroups
            saveGroupsLocked()
        }

        val currentTabs = _tabs.value
        if (closeTabs) {
            val toClose = currentTabs.filter { it.groupId == groupId }
            toClose.forEach { deleteThumbnailFileQuietly(it.id) }
            val remaining = currentTabs.filterNot { it.groupId == groupId }
            _tabs.value = remaining
            if (_activeTabId.value != null && remaining.none { it.id == _activeTabId.value }) {
                _activeTabId.value = remaining.maxByOrNull { it.lastAccessedMs }?.id
            }
            saveTabsLocked()
        } else {
            var tabsChanged = false
            val ungrouped = currentTabs.map { tab ->
                if (tab.groupId == groupId) {
                    tabsChanged = true
                    tab.copy(groupId = null)
                } else {
                    tab
                }
            }
            if (tabsChanged) {
                _tabs.value = ungrouped
                saveTabsLocked()
            }
        }
    }

    // ---- Bookmarks & Folders ----

    fun createBookmarkFolder(name: String): BookmarkFolder = synchronized(lock) {
        val folder = BookmarkFolder(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "未命名分栏" },
            isCollapsed = false,
            createdAtMs = System.currentTimeMillis()
        )
        _bookmarkFolders.value = _bookmarkFolders.value + folder
        saveFoldersLocked()
        folder
    }

    fun renameBookmarkFolder(folderId: String, name: String) = synchronized(lock) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        var changed = false
        _bookmarkFolders.value = _bookmarkFolders.value.map { folder ->
            if (folder.id == folderId) {
                changed = true
                folder.copy(name = clean)
            } else {
                folder
            }
        }
        if (changed) saveFoldersLocked()
    }

    fun toggleBookmarkFolderCollapsed(folderId: String) = synchronized(lock) {
        var changed = false
        _bookmarkFolders.value = _bookmarkFolders.value.map { folder ->
            if (folder.id == folderId) {
                changed = true
                folder.copy(isCollapsed = !folder.isCollapsed)
            } else {
                folder
            }
        }
        if (changed) saveFoldersLocked()
    }

    fun deleteBookmarkFolder(folderId: String) = synchronized(lock) {
        val prevFolders = _bookmarkFolders.value
        val nextFolders = prevFolders.filterNot { it.id == folderId }
        if (nextFolders.size != prevFolders.size) {
            _bookmarkFolders.value = nextFolders
            saveFoldersLocked()
        }
        var bookmarksChanged = false
        val updatedBookmarks = _bookmarks.value.map { bookmark ->
            if (bookmark.folderId == folderId) {
                bookmarksChanged = true
                bookmark.copy(folderId = null)
            } else {
                bookmark
            }
        }
        if (bookmarksChanged) {
            _bookmarks.value = updatedBookmarks
            saveBookmarksLocked()
        }
    }

    fun addBookmark(title: String, url: String, folderId: String? = null): Bookmark = synchronized(lock) {
        val cleanUrl = url.trim()
        val cleanTitle = title.trim().ifBlank { cleanUrl }
        val existing = _bookmarks.value.firstOrNull { it.url.equals(cleanUrl, ignoreCase = true) }
        val bookmark = if (existing != null) {
            existing.copy(
                title = cleanTitle,
                url = cleanUrl,
                folderId = folderId ?: existing.folderId
            )
        } else {
            Bookmark(
                id = UUID.randomUUID().toString(),
                title = cleanTitle,
                url = cleanUrl,
                folderId = folderId,
                createdAtMs = System.currentTimeMillis()
            )
        }
        if (cleanUrl.isNotEmpty()) {
            val filtered = _bookmarks.value.filterNot { it.url.equals(cleanUrl, ignoreCase = true) }
            _bookmarks.value = listOf(bookmark) + filtered
            saveBookmarksLocked()
        }
        bookmark
    }

    fun renameBookmark(bookmarkId: String, newTitle: String) = synchronized(lock) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        var changed = false
        _bookmarks.value = _bookmarks.value.map { bookmark ->
            if (bookmark.id == bookmarkId) {
                changed = true
                bookmark.copy(title = clean)
            } else {
                bookmark
            }
        }
        if (changed) saveBookmarksLocked()
    }

    fun moveBookmarkToFolder(bookmarkId: String, folderId: String?) = synchronized(lock) {
        var changed = false
        _bookmarks.value = _bookmarks.value.map { bookmark ->
            if (bookmark.id == bookmarkId) {
                changed = true
                bookmark.copy(folderId = folderId)
            } else {
                bookmark
            }
        }
        if (changed) saveBookmarksLocked()
    }

    fun removeBookmarkByUrl(url: String) = synchronized(lock) {
        val cleanUrl = url.trim()
        val filtered = _bookmarks.value.filterNot { it.url.equals(cleanUrl, ignoreCase = true) }
        if (filtered.size != _bookmarks.value.size) {
            _bookmarks.value = filtered
            saveBookmarksLocked()
        }
    }

    fun removeBookmarkById(bookmarkId: String) = synchronized(lock) {
        val filtered = _bookmarks.value.filterNot { it.id == bookmarkId }
        if (filtered.size != _bookmarks.value.size) {
            _bookmarks.value = filtered
            saveBookmarksLocked()
        }
    }

    fun isBookmarked(url: String): Boolean {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty()) return false
        return _bookmarks.value.any { it.url.equals(cleanUrl, ignoreCase = true) }
    }

    // ---- History & Search History ----

    fun recordVisit(url: String, title: String) = synchronized(lock) {
        val cleanUrl = url.trim()
        if (cleanUrl.isEmpty() || cleanUrl.equals("about:blank", ignoreCase = true)) return
        val cleanTitle = title.trim().ifBlank { cleanUrl }
        val entry = HistoryEntry(
            url = cleanUrl,
            title = cleanTitle,
            visitedAtMs = System.currentTimeMillis()
        )
        val filtered = _history.value.filterNot { it.url.equals(cleanUrl, ignoreCase = true) }
        _history.value = (listOf(entry) + filtered).take(MAX_HISTORY_ENTRIES)
        saveHistoryLocked()
    }

    fun removeHistoryEntry(url: String) = synchronized(lock) {
        val cleanUrl = url.trim()
        val filtered = _history.value.filterNot { it.url.equals(cleanUrl, ignoreCase = true) }
        if (filtered.size != _history.value.size) {
            _history.value = filtered
            saveHistoryLocked()
        }
    }

    fun clearHistory() = synchronized(lock) {
        _history.value = emptyList()
        saveHistoryLocked()
    }

    fun recordSearch(query: String, engineId: String) = synchronized(lock) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return
        val entry = SearchHistoryEntry(
            query = cleanQuery,
            engineId = engineId.trim().ifBlank { "bing" },
            searchedAtMs = System.currentTimeMillis()
        )
        val filtered = _searchHistory.value.filterNot { it.query.equals(cleanQuery, ignoreCase = true) }
        _searchHistory.value = (listOf(entry) + filtered).take(MAX_SEARCH_HISTORY_ENTRIES)
        saveSearchHistoryLocked()
    }

    fun removeSearchEntry(query: String) = synchronized(lock) {
        val cleanQuery = query.trim()
        val filtered = _searchHistory.value.filterNot { it.query.equals(cleanQuery, ignoreCase = true) }
        if (filtered.size != _searchHistory.value.size) {
            _searchHistory.value = filtered
            saveSearchHistoryLocked()
        }
    }

    fun clearSearchHistory() = synchronized(lock) {
        _searchHistory.value = emptyList()
        saveSearchHistoryLocked()
    }

    fun clearAllData() = synchronized(lock) {
        _tabs.value = emptyList()
        _activeTabId.value = null
        _groups.value = emptyList()
        _bookmarks.value = emptyList()
        _bookmarkFolders.value = emptyList()
        _history.value = emptyList()
        _searchHistory.value = emptyList()

        thumbsDir.listFiles()?.forEach { runCatching { it.delete() } }
        saveTabsLocked()
        saveGroupsLocked()
        saveBookmarksLocked()
        saveFoldersLocked()
        saveHistoryLocked()
        saveSearchHistoryLocked()
    }

    // ---- Persistence ----

    private fun loadAll() = synchronized(lock) {
        loadGroupsLocked()
        loadTabsLocked()
        loadFoldersLocked()
        loadBookmarksLocked()
        loadHistoryLocked()
        loadSearchHistoryLocked()
    }

    private fun loadTabsLocked() {
        val text = readTextQuietly(tabsFile) ?: return
        runCatching {
            val root = JSONObject(text)
            val savedActiveId = root.optStringOrNull("activeTabId")
            val array = root.optJSONArray("tabs") ?: JSONArray()
            val list = buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    if (id.isEmpty()) continue
                    add(
                        BrowserTabRecord(
                            id = id,
                            url = obj.optString("url", ""),
                            pageTitle = obj.optString("pageTitle", ""),
                            customTitle = obj.optString("customTitle", ""),
                            groupId = obj.optStringOrNull("groupId"),
                            thumbnailPath = obj.optStringOrNull("thumbnailPath"),
                            isPopupChildOfTabId = obj.optStringOrNull("isPopupChildOfTabId"),
                            lastAccessedMs = obj.optLong("lastAccessedMs", 0L)
                        )
                    )
                }
            }
            _tabs.value = list
            _activeTabId.value = savedActiveId?.takeIf { id -> list.any { it.id == id } }
                ?: list.maxByOrNull { it.lastAccessedMs }?.id
        }
    }

    private fun saveTabsLocked() {
        val root = JSONObject()
        if (_activeTabId.value != null) {
            root.put("activeTabId", _activeTabId.value)
        }
        val array = JSONArray()
        for (tab in _tabs.value) {
            val obj = JSONObject()
            obj.put("id", tab.id)
            obj.put("url", tab.url)
            obj.put("pageTitle", tab.pageTitle)
            obj.put("customTitle", tab.customTitle)
            if (tab.groupId != null) obj.put("groupId", tab.groupId)
            if (tab.thumbnailPath != null) obj.put("thumbnailPath", tab.thumbnailPath)
            if (tab.isPopupChildOfTabId != null) obj.put("isPopupChildOfTabId", tab.isPopupChildOfTabId)
            obj.put("lastAccessedMs", tab.lastAccessedMs)
            array.put(obj)
        }
        root.put("tabs", array)
        atomicWriteText(tabsFile, root.toString())
    }

    private fun loadGroupsLocked() {
        val text = readTextQuietly(groupsFile) ?: return
        runCatching {
            val array = JSONArray(text)
            val list = buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    val name = obj.optString("name", "").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    add(
                        TabGroup(
                            id = id,
                            name = name,
                            colorHex = obj.optLong("colorHex", 0xFF4CC9F0L),
                            isCollapsed = obj.optBoolean("isCollapsed", false),
                            createdAtMs = obj.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }
            _groups.value = list
        }
    }

    private fun saveGroupsLocked() {
        val array = JSONArray()
        for (group in _groups.value) {
            val obj = JSONObject()
            obj.put("id", group.id)
            obj.put("name", group.name)
            obj.put("colorHex", group.colorHex)
            obj.put("isCollapsed", group.isCollapsed)
            obj.put("createdAtMs", group.createdAtMs)
            array.put(obj)
        }
        atomicWriteText(groupsFile, array.toString())
    }

    private fun loadFoldersLocked() {
        val text = readTextQuietly(foldersFile) ?: return
        runCatching {
            val array = JSONArray(text)
            val list = buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    val name = obj.optString("name", "").trim()
                    if (id.isEmpty() || name.isEmpty()) continue
                    add(
                        BookmarkFolder(
                            id = id,
                            name = name,
                            isCollapsed = obj.optBoolean("isCollapsed", false),
                            createdAtMs = obj.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }
            _bookmarkFolders.value = list
        }
    }

    private fun saveFoldersLocked() {
        val array = JSONArray()
        for (folder in _bookmarkFolders.value) {
            val obj = JSONObject()
            obj.put("id", folder.id)
            obj.put("name", folder.name)
            obj.put("isCollapsed", folder.isCollapsed)
            obj.put("createdAtMs", folder.createdAtMs)
            array.put(obj)
        }
        atomicWriteText(foldersFile, array.toString())
    }

    private fun loadBookmarksLocked() {
        val text = readTextQuietly(bookmarksFile) ?: return
        runCatching {
            val array = JSONArray(text)
            val list = buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    if (url.isEmpty()) continue
                    val id = obj.optString("id", "").trim().ifEmpty { UUID.randomUUID().toString() }
                    val title = obj.optString("title", url).ifBlank { url }
                    add(
                        Bookmark(
                            id = id,
                            title = title,
                            url = url,
                            folderId = obj.optStringOrNull("folderId"),
                            createdAtMs = obj.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }
            _bookmarks.value = list
        }
    }

    private fun saveBookmarksLocked() {
        val array = JSONArray()
        for (bookmark in _bookmarks.value) {
            val obj = JSONObject()
            obj.put("id", bookmark.id)
            obj.put("title", bookmark.title)
            obj.put("url", bookmark.url)
            if (bookmark.folderId != null) obj.put("folderId", bookmark.folderId)
            obj.put("createdAtMs", bookmark.createdAtMs)
            array.put(obj)
        }
        atomicWriteText(bookmarksFile, array.toString())
    }

    private fun loadHistoryLocked() {
        val text = readTextQuietly(historyFile) ?: return
        runCatching {
            val array = JSONArray(text)
            val list = buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url", "").trim()
                    if (url.isEmpty()) continue
                    val title = obj.optString("title", url).ifBlank { url }
                    add(
                        HistoryEntry(
                            url = url,
                            title = title,
                            visitedAtMs = obj.optLong("visitedAtMs", 0L)
                        )
                    )
                }
            }
            _history.value = list
        }
    }

    private fun saveHistoryLocked() {
        val array = JSONArray()
        for (entry in _history.value) {
            val obj = JSONObject()
            obj.put("url", entry.url)
            obj.put("title", entry.title)
            obj.put("visitedAtMs", entry.visitedAtMs)
            array.put(obj)
        }
        atomicWriteText(historyFile, array.toString())
    }

    private fun loadSearchHistoryLocked() {
        val text = readTextQuietly(searchHistoryFile) ?: return
        runCatching {
            val array = JSONArray(text)
            val list = buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val query = obj.optString("query", "").trim()
                    if (query.isEmpty()) continue
                    add(
                        SearchHistoryEntry(
                            query = query,
                            engineId = obj.optString("engineId", "bing"),
                            searchedAtMs = obj.optLong("searchedAtMs", 0L)
                        )
                    )
                }
            }
            _searchHistory.value = list
        }
    }

    private fun saveSearchHistoryLocked() {
        val array = JSONArray()
        for (entry in _searchHistory.value) {
            val obj = JSONObject()
            obj.put("query", entry.query)
            obj.put("engineId", entry.engineId)
            obj.put("searchedAtMs", entry.searchedAtMs)
            array.put(obj)
        }
        atomicWriteText(searchHistoryFile, array.toString())
    }

    private fun deleteThumbnailFileQuietly(tabId: String) {
        runCatching {
            val file = thumbnailFileFor(tabId)
            if (file.exists()) file.delete()
        }
    }

    private fun readTextQuietly(file: File): String? {
        if (!file.exists()) return null
        return runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull()
    }

    private fun atomicWriteText(target: File, content: String) {
        atomicWriteBytes(target, content.toByteArray(StandardCharsets.UTF_8))
    }

    private fun atomicWriteBytes(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.${UUID.randomUUID()}.tmp")
        try {
            tmp.writeBytes(bytes)
            try {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
            }
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
    }

    private fun JSONObject.optStringOrNull(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key, "").takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val MAX_HISTORY_ENTRIES = 300
        const val MAX_SEARCH_HISTORY_ENTRIES = 100
        val SAFE_FILE_REGEX = Regex("[^a-zA-Z0-9._-]")
    }
}
