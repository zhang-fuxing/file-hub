package cn.com.zhangfuxing.filehub.client

import cn.com.zhangfuxing.filehub.client.util.InfinitePages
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
    fun nextPageWrapsFromLastImageToFirst() {
        val count = 5
        val startPage = InfinitePages.initialPage(count - 1, count)
        val nextPage = startPage + 1
        assertEquals(0, InfinitePages.imageIndex(nextPage, count))
        assertEquals(count - 2, InfinitePages.imageIndex(startPage - 1, count))
    }
}
