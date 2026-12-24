package cn.com.zhangfuxing.filehub.desktop.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InfinitePagesTest {

    @Test
    fun pageCountIsOneForSingleOrEmptyList() {
        assertEquals(1, InfinitePages.pageCount(0))
        assertEquals(1, InfinitePages.pageCount(1))
        assertEquals(InfinitePages.VIRTUAL_PAGE_COUNT, InfinitePages.pageCount(2))
    }

    @Test
    fun initialPageMapsBackToRequestedIndex() {
        val counts = listOf(2, 3, 7, 100)
        for (count in counts) {
            for (index in 0 until count) {
                val page = InfinitePages.initialPage(index, count)
                assertEquals(index, InfinitePages.imageIndex(page, count))
                assertTrue(page > count && page < InfinitePages.VIRTUAL_PAGE_COUNT - count)
            }
        }
        assertEquals(0, InfinitePages.initialPage(5, 1))
        assertEquals(0, InfinitePages.initialPage(5, 0))
    }

    @Test
    fun stepWrapsAroundBothDirections() {
        assertEquals(0, InfinitePages.step(4, 1, 5))
        assertEquals(4, InfinitePages.step(0, -1, 5))
        assertEquals(2, InfinitePages.step(2, 0, 5))
        assertEquals(0, InfinitePages.step(3, 1, 0))
    }
}
