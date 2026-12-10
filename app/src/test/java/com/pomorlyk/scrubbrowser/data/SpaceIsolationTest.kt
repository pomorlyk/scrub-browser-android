package com.pomorlyk.scrubbrowser.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SpaceIsolationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createRepo(spaceId: SpaceId): SpaceRepository {
        val dir = File(tempFolder.root, spaceId.dirName)
        return SpaceRepository(rootDir = dir, spaceId = spaceId)
    }

    @Test
    fun normalAndHiddenSpacesAreStrictlyIsolated() {
        val normal = createRepo(SpaceId.NORMAL)
        val hidden = createRepo(SpaceId.HIDDEN)

        val normalGroup = normal.createGroup("新闻", 0xFF38BDF8L)
        val normalTab = normal.createTab("https://news.example.com", groupId = normalGroup.id)
        normal.renameTab(normalTab.id, "每日资讯")
        normal.saveThumbnailBytes(normalTab.id, byteArrayOf(1, 2, 3, 4))
        val normalFolder = normal.createBookmarkFolder("常用")
        normal.addBookmark("新闻网", "https://news.example.com", normalFolder.id)
        normal.recordVisit("https://news.example.com", "新闻网")
        normal.recordSearch("今日天气", "baidu")

        val hiddenGroup = hidden.createGroup("私人影院", 0xFFF43F5EL)
        val hiddenTab = hidden.createTab("https://secret.example.org/movie", groupId = hiddenGroup.id)
        hidden.renameTab(hiddenTab.id, "午夜电影")
        hidden.saveThumbnailBytes(hiddenTab.id, byteArrayOf(9, 8, 7, 6))
        val hiddenFolder = hidden.createBookmarkFolder("收藏影单")
        hidden.addBookmark("私人站点", "https://secret.example.org", hiddenFolder.id)
        hidden.recordVisit("https://secret.example.org/movie", "私人电影")
        hidden.recordSearch("蓝光电影", "duckduckgo")

        // Verify zero leakage into NORMAL
        assertEquals(1, normal.tabs.value.size)
        assertEquals("每日资讯", normal.tabs.value.single().customTitle)
        assertEquals(1, normal.groups.value.size)
        assertEquals("新闻", normal.groups.value.single().name)
        assertEquals(1, normal.bookmarks.value.size)
        assertTrue(normal.isBookmarked("https://news.example.com"))
        assertFalse(normal.isBookmarked("https://secret.example.org"))
        assertEquals(1, normal.bookmarkFolders.value.size)
        assertEquals("常用", normal.bookmarkFolders.value.single().name)
        assertEquals(1, normal.history.value.size)
        assertEquals("https://news.example.com", normal.history.value.single().url)
        assertEquals(1, normal.searchHistory.value.size)
        assertEquals("今日天气", normal.searchHistory.value.single().query)

        // Verify zero leakage into HIDDEN
        assertEquals(1, hidden.tabs.value.size)
        assertEquals("午夜电影", hidden.tabs.value.single().customTitle)
        assertEquals(1, hidden.groups.value.size)
        assertEquals("私人影院", hidden.groups.value.single().name)
        assertEquals(1, hidden.bookmarks.value.size)
        assertTrue(hidden.isBookmarked("https://secret.example.org"))
        assertFalse(hidden.isBookmarked("https://news.example.com"))
        assertEquals(1, hidden.bookmarkFolders.value.size)
        assertEquals("收藏影单", hidden.bookmarkFolders.value.single().name)
        assertEquals(1, hidden.history.value.size)
        assertEquals("https://secret.example.org/movie", hidden.history.value.single().url)
        assertEquals(1, hidden.searchHistory.value.size)
        assertEquals("蓝光电影", hidden.searchHistory.value.single().query)

        // Clearing HIDDEN leaves NORMAL 100% untouched
        hidden.clearAllData()
        assertTrue(hidden.tabs.value.isEmpty())
        assertTrue(hidden.groups.value.isEmpty())
        assertTrue(hidden.bookmarks.value.isEmpty())
        assertTrue(hidden.bookmarkFolders.value.isEmpty())
        assertTrue(hidden.history.value.isEmpty())
        assertTrue(hidden.searchHistory.value.isEmpty())

        assertEquals(1, normal.tabs.value.size)
        assertEquals(1, normal.groups.value.size)
        assertEquals(1, normal.bookmarks.value.size)
        assertEquals(1, normal.bookmarkFolders.value.size)
        assertEquals(1, normal.history.value.size)
        assertEquals(1, normal.searchHistory.value.size)
    }

    @Test
    fun allEntitiesPersistCleanlyAcrossReinstantiation() {
        val repo1 = createRepo(SpaceId.HIDDEN)

        val group = repo1.createGroup("追剧组", 0xFF818CF8L)
        repo1.renameGroup(group.id, "4K 追剧组")
        repo1.toggleGroupCollapsed(group.id)

        val tab1 = repo1.createTab("https://a.example.com/ep1", groupId = group.id)
        repo1.updateTab(tab1.id) { it.copy(pageTitle = "Episode 1") }
        repo1.renameTab(tab1.id, "第一集")
        val thumbBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x11, 0x22, 0x33)
        val thumbPath = repo1.saveThumbnailBytes(tab1.id, thumbBytes)
        assertNotNull(thumbPath)

        val tab2 = repo1.createTab("https://b.example.com/ad", groupId = group.id, popupParentTabId = tab1.id)
        repo1.selectTab(tab1.id)

        val folder = repo1.createBookmarkFolder("影视分栏")
        repo1.renameBookmarkFolder(folder.id, "精选影视")
        repo1.toggleBookmarkFolderCollapsed(folder.id)

        val bm = repo1.addBookmark("示例站", "https://a.example.com", folder.id)
        repo1.renameBookmark(bm.id, "我的主站")

        repo1.recordVisit("https://a.example.com/ep1", "Episode 1")
        repo1.recordVisit("https://a.example.com/ep2", "Episode 2")
        repo1.recordSearch("星际穿越 4K", "google")
        repo1.recordSearch("沙丘2", "bing")

        // Re-instantiate fresh repository against the same directory
        val repo2 = createRepo(SpaceId.HIDDEN)

        assertEquals(tab1.id, repo2.activeTabId.value)
        assertEquals(2, repo2.tabs.value.size)
        val restoredTab1 = repo2.tabs.value.first { it.id == tab1.id }
        assertEquals("https://a.example.com/ep1", restoredTab1.url)
        assertEquals("Episode 1", restoredTab1.pageTitle)
        assertEquals("第一集", restoredTab1.customTitle)
        assertEquals("第一集", restoredTab1.displayTitle)
        assertEquals(group.id, restoredTab1.groupId)
        assertEquals(thumbPath, restoredTab1.thumbnailPath)
        assertArrayEquals(thumbBytes, File(restoredTab1.thumbnailPath!!).readBytes())

        val restoredTab2 = repo2.tabs.value.first { it.id == tab2.id }
        assertEquals(tab1.id, restoredTab2.isPopupChildOfTabId)

        assertEquals(1, repo2.groups.value.size)
        assertEquals("4K 追剧组", repo2.groups.value.single().name)
        assertEquals(0xFF818CF8L, repo2.groups.value.single().colorHex)
        assertTrue(repo2.groups.value.single().isCollapsed)

        assertEquals(1, repo2.bookmarkFolders.value.size)
        assertEquals("精选影视", repo2.bookmarkFolders.value.single().name)
        assertTrue(repo2.bookmarkFolders.value.single().isCollapsed)

        assertEquals(1, repo2.bookmarks.value.size)
        assertEquals("我的主站", repo2.bookmarks.value.single().title)
        assertEquals(folder.id, repo2.bookmarks.value.single().folderId)

        assertEquals(2, repo2.history.value.size)
        assertEquals("https://a.example.com/ep2", repo2.history.value.first().url)

        assertEquals(2, repo2.searchHistory.value.size)
        assertEquals("沙丘2", repo2.searchHistory.value.first().query)
        assertEquals("bing", repo2.searchHistory.value.first().engineId)
    }

    @Test
    fun closingPopupChildTabReturnsToParentAndDeletesThumbnail() {
        val repo = createRepo(SpaceId.NORMAL)
        val parent = repo.createTab("https://movie.example.com/watch")
        val popup = repo.createTab("https://ad.example.net/pop", popupParentTabId = parent.id, select = true)
        val thumbPath = repo.saveThumbnailBytes(popup.id, byteArrayOf(7, 7, 7))
        assertTrue(File(thumbPath!!).exists())
        assertEquals(popup.id, repo.activeTabId.value)

        repo.closeTab(popup.id)

        assertEquals(1, repo.tabs.value.size)
        assertEquals(parent.id, repo.activeTabId.value)
        assertFalse(File(thumbPath).exists())
    }

    @Test
    fun groupDeletionSupportsBothUngroupAndCloseTabsModes() {
        val repo = createRepo(SpaceId.NORMAL)
        val g1 = repo.createGroup("保留标签组")
        val t1 = repo.createTab("https://keep.example.com", groupId = g1.id)
        repo.deleteGroup(g1.id, closeTabs = false)

        assertTrue(repo.groups.value.isEmpty())
        assertEquals(1, repo.tabs.value.size)
        assertNull(repo.tabs.value.single().groupId)

        val g2 = repo.createGroup("关闭标签组")
        val t2 = repo.createTab("https://drop.example.com", groupId = g2.id)
        repo.moveTabToGroup(t1.id, null)
        repo.deleteGroup(g2.id, closeTabs = true)

        assertTrue(repo.groups.value.isEmpty())
        assertEquals(listOf(t1.id), repo.tabs.value.map { it.id })
        assertFalse(repo.tabs.value.any { it.id == t2.id })
    }

    @Test
    fun bookmarkFolderDeletionMovesBookmarksToUngroupedAndCrudWorks() {
        val repo = createRepo(SpaceId.NORMAL)
        val f1 = repo.createBookmarkFolder("工具")
        val f2 = repo.createBookmarkFolder("视频")
        val b1 = repo.addBookmark("工具站", "https://tools.example.com", f1.id)
        repo.moveBookmarkToFolder(b1.id, f2.id)
        assertEquals(f2.id, repo.bookmarks.value.single().folderId)

        repo.deleteBookmarkFolder(f2.id)
        assertEquals(1, repo.bookmarkFolders.value.size)
        assertNull(repo.bookmarks.value.single().folderId)

        // Deduplicates by URL case-insensitively
        repo.addBookmark("工具站更新", "HTTPS://TOOLS.EXAMPLE.COM")
        assertEquals(1, repo.bookmarks.value.size)
        assertEquals("工具站更新", repo.bookmarks.value.single().title)

        repo.removeBookmarkById(repo.bookmarks.value.single().id)
        assertTrue(repo.bookmarks.value.isEmpty())
    }

    @Test
    fun browserTabDisplayTitlePrecedenceAndEnsureAtLeastOneTab() {
        assertEquals("新标签页", BrowserTabRecord(id = "1").displayTitle)
        assertEquals("https://x.com", BrowserTabRecord(id = "1", url = "https://x.com").displayTitle)
        assertEquals("Page", BrowserTabRecord(id = "1", url = "https://x.com", pageTitle = "Page").displayTitle)
        assertEquals(
            "Custom",
            BrowserTabRecord(id = "1", url = "https://x.com", pageTitle = "Page", customTitle = "Custom").displayTitle
        )

        val repo = createRepo(SpaceId.NORMAL)
        val first = repo.ensureAtLeastOneTab()
        assertEquals(1, repo.tabs.value.size)
        assertEquals(first.id, repo.activeTabId.value)
        assertEquals(first.id, repo.ensureAtLeastOneTab().id)
    }

    @Test
    fun searchEnginePresetsAndUrlFormatting() {
        val engines = SearchEngine.BUILT_IN_SEARCH_ENGINES
        assertEquals(listOf("baidu", "bing", "google", "duckduckgo", "yandex"), engines.map { it.id })

        val baidu = SettingsStore.resolveActiveSearchEngine(AppSettings(searchEngineId = "baidu"))
        assertEquals(
            "https://www.baidu.com/s?wd=%E9%AB%98%E6%B8%85+%E7%94%B5%E5%BD%B1",
            SettingsStore.buildSearchUrl(baidu, "  高清 电影 ")
        )

        val google = SettingsStore.resolveActiveSearchEngine(AppSettings(searchEngineId = "google"))
        assertEquals(
            "https://www.google.com/search?q=android+media3",
            SettingsStore.buildSearchUrl(google, "android media3")
        )

        val custom = SettingsStore.resolveActiveSearchEngine(
            AppSettings(
                searchEngineId = SettingsStore.CUSTOM_ENGINE_ID,
                customSearchName = "SearX",
                customSearchTemplate = "https://searx.example.org/search?q=%s&lang=zh"
            )
        )
        assertEquals("SearX", custom.name)
        assertEquals(
            "https://searx.example.org/search?q=a%26b&lang=zh",
            SettingsStore.buildSearchUrl(custom, "a&b")
        )

        // Unknown engine falls back safely to Bing
        val fallback = SettingsStore.resolveActiveSearchEngine(AppSettings(searchEngineId = "unknown_id"))
        assertEquals("bing", fallback.id)
    }

    @Test
    fun defaultAppSettingsDisablesBarTapToSeek() {
        assertFalse(AppSettings().barTapToSeek)
    }
}
