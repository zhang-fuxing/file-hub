package cn.com.zhangfuxing.filehub.client

import cn.com.zhangfuxing.filehub.client.data.BrowserViewMode
import cn.com.zhangfuxing.filehub.client.util.BrowseScrollMemory
import cn.com.zhangfuxing.filehub.client.util.ScrollAnchor
import cn.com.zhangfuxing.filehub.client.util.ScrollRestoreAction
import cn.com.zhangfuxing.filehub.client.util.buildBrowseScrollKey
import cn.com.zhangfuxing.filehub.client.util.planScrollRestore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowseScrollMemoryTest {

    @Test
    fun scrollKeyDistinguishesDirectorySearchAndViewMode() {
        val parentList = buildBrowseScrollKey(
            server = "http://192.168.1.10:22222/",
            root = "local",
            path = "照片",
            keyword = " ",
            scope = "directory",
            sort = "name",
            order = "asc",
            mode = BrowserViewMode.LIST
        )
        val sameWithTrimmedValues = buildBrowseScrollKey(
            server = "http://192.168.1.10:22222",
            root = "local",
            path = "/照片/",
            keyword = "",
            scope = "DIRECTORY",
            sort = "NAME",
            order = "ASC",
            mode = BrowserViewMode.LIST
        )
        val childList = buildBrowseScrollKey(
            server = "http://192.168.1.10:22222",
            root = "local",
            path = "照片/2024",
            keyword = "",
            scope = "directory",
            sort = "name",
            order = "asc",
            mode = BrowserViewMode.LIST
        )
        val parentGrid = buildBrowseScrollKey(
            server = "http://192.168.1.10:22222",
            root = "local",
            path = "照片",
            keyword = "",
            scope = "directory",
            sort = "name",
            order = "asc",
            mode = BrowserViewMode.GRID
        )

        assertEquals(parentList, sameWithTrimmedValues)
        assertNotEquals(parentList, childList)
        assertNotEquals(parentList, parentGrid)
    }

    @Test
    fun memoryRestoresParentAnchorAfterVisitingChildFolder() {
        val memory = BrowseScrollMemory()
        val parentKey = "local/photos/list"
        val childKey = "local/photos/2024/list"

        memory.record(parentKey, ScrollAnchor(index = 42, offset = 128))
        memory.record(childKey, ScrollAnchor(index = 5, offset = 0))

        assertEquals(ScrollAnchor(42, 128), memory.recall(parentKey))
        assertEquals(ScrollAnchor(5, 0), memory.recall(childKey))

        // 顶部位置不占缓存；再次回到顶部时不应恢复旧位置。
        memory.record(parentKey, ScrollAnchor.Top)
        assertNull(memory.recall(parentKey))
    }

    @Test
    fun memoryClampsValuesAndEvictsLeastRecentlyUsed() {
        val memory = BrowseScrollMemory(maxEntries = 2)
        memory.record("a", ScrollAnchor(index = -3, offset = -8))
        assertNull(memory.recall("a"))
        assertEquals(0, memory.size)

        memory.record("a", ScrollAnchor(1, 10))
        memory.record("b", ScrollAnchor(2, 20))
        assertEquals(ScrollAnchor(1, 10), memory.recall("a")) // a 变为最近访问
        memory.record("c", ScrollAnchor(3, 30))

        assertEquals(2, memory.size)
        assertNull(memory.recall("b"))
        assertEquals(ScrollAnchor(1, 10), memory.recall("a"))
        assertEquals(ScrollAnchor(3, 30), memory.recall("c"))
    }

    @Test
    fun restoreAppliesAnchorWhenTargetIsAlreadyLoaded() {
        val action = planScrollRestore(
            anchor = ScrollAnchor(index = 42, offset = 128),
            entriesSize = 100,
            hasMore = true,
            loading = false,
            loadingMore = false,
            loadRequestedForCurrentSize = false
        )
        assertEquals(ScrollRestoreAction.Apply(ScrollAnchor(42, 128)), action)
    }

    @Test
    fun restoreRequestsMorePagesWhenTargetIsInLaterPage() {
        val action = planScrollRestore(
            anchor = ScrollAnchor(index = 150, offset = 64),
            entriesSize = 100,
            hasMore = true,
            loading = false,
            loadingMore = false,
            loadRequestedForCurrentSize = false
        )
        assertEquals(ScrollRestoreAction.RequestMore, action)

        val waiting = planScrollRestore(
            anchor = ScrollAnchor(index = 150, offset = 64),
            entriesSize = 100,
            hasMore = true,
            loading = false,
            loadingMore = true,
            loadRequestedForCurrentSize = true
        )
        assertEquals(ScrollRestoreAction.Wait, waiting)

        val readyAfterNextPage = planScrollRestore(
            anchor = ScrollAnchor(index = 150, offset = 64),
            entriesSize = 200,
            hasMore = true,
            loading = false,
            loadingMore = false,
            loadRequestedForCurrentSize = false
        )
        assertEquals(ScrollRestoreAction.Apply(ScrollAnchor(150, 64)), readyAfterNextPage)
    }

    @Test
    fun restoreFallsBackToLastLoadedItemWhenNoMorePagesOrRequestFailed() {
        val noMore = planScrollRestore(
            anchor = ScrollAnchor(index = 150, offset = 64),
            entriesSize = 100,
            hasMore = false,
            loading = false,
            loadingMore = false,
            loadRequestedForCurrentSize = false
        )
        assertEquals(ScrollRestoreAction.Apply(ScrollAnchor(99, 0)), noMore)

        val failedRequest = planScrollRestore(
            anchor = ScrollAnchor(index = 150, offset = 64),
            entriesSize = 100,
            hasMore = true,
            loading = false,
            loadingMore = false,
            loadRequestedForCurrentSize = true
        )
        assertEquals(ScrollRestoreAction.Apply(ScrollAnchor(99, 0)), failedRequest)
    }

    @Test
    fun restoreWaitsForLoadingOrEmptyEntries() {
        assertEquals(
            ScrollRestoreAction.Wait,
            planScrollRestore(
                anchor = ScrollAnchor(10, 0),
                entriesSize = 0,
                hasMore = false,
                loading = false,
                loadingMore = false,
                loadRequestedForCurrentSize = false
            )
        )
        assertEquals(
            ScrollRestoreAction.Wait,
            planScrollRestore(
                anchor = ScrollAnchor(10, 0),
                entriesSize = 100,
                hasMore = true,
                loading = true,
                loadingMore = false,
                loadRequestedForCurrentSize = false
            )
        )
    }
}