package cn.com.zhangfuxing.filehub.client.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class SearchFiltersTest {

    @Test
    fun sizePresetsCoverRangesWithInclusiveBounds() {
        assertNull(SearchFilters.minSize(""))
        assertNull(SearchFilters.maxSize(""))

        assertEquals(1L * 1024 * 1024 - 1, SearchFilters.maxSize("lt1m"))
        assertEquals(1L * 1024 * 1024, SearchFilters.minSize("1m_10m"))
        assertEquals(10L * 1024 * 1024 - 1, SearchFilters.maxSize("1m_10m"))
        assertEquals(1L * 1024 * 1024 * 1024, SearchFilters.minSize("gt1g"))
        assertNull(SearchFilters.maxSize("gt1g"))
        // 未知预设回退为不限制
        assertNull(SearchFilters.minSize("unknown"))
        assertNull(SearchFilters.maxSize("unknown"))
    }

    @Test
    fun timePresetTodayStartsAtLocalMidnight() {
        val zone = ZoneId.of("Asia/Shanghai")
        val now = LocalDateTime.of(2026, 12, 26, 15, 30).atZone(zone).toInstant().toEpochMilli()
        val expected = LocalDateTime.of(2026, 12, 26, 0, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(expected, SearchFilters.modifiedAfter("today", now, zone))
    }

    @Test
    fun timePresetDaysAreSubtractedFromNow() {
        val now = 1_800_000_000_000L
        assertEquals(now - 7L * 24 * 3600 * 1000, SearchFilters.modifiedAfter("7d", now))
        assertEquals(now - 30L * 24 * 3600 * 1000, SearchFilters.modifiedAfter("30d", now))
        assertEquals(now - 365L * 24 * 3600 * 1000, SearchFilters.modifiedAfter("1y", now))
        assertNull(SearchFilters.modifiedAfter("", now))
    }

    @Test
    fun activeFilterCountCountsNonEmptyConditions() {
        assertEquals(0, SearchFilters.activeFilterCount("", "", ""))
        assertEquals(3, SearchFilters.activeFilterCount("lt1m", "7d", "image"))
    }

    @Test
    fun historyDeduplicatesMovesToFrontAndLimits() {
        val first = SearchHistoryEntry(keyword = "report", scope = "directory", fileType = "document")
        val second = SearchHistoryEntry(keyword = "photo", scope = "all", sizePreset = "gt1g")
        var history = SearchFilters.addHistory(emptyList(), first)
        history = SearchFilters.addHistory(history, second)
        history = SearchFilters.addHistory(history, SearchHistoryEntry(keyword = "  "))
        history = SearchFilters.addHistory(history, first.copy(keyword = " report "))
        assertEquals(listOf("report", "photo"), history.map { it.keyword })
        // 同关键字不同筛选条件视为不同历史
        history = SearchFilters.addHistory(history, first.copy(sizePreset = "lt1m"))
        assertEquals(3, history.size)
        assertEquals("lt1m", history.first().sizePreset)
    }

    @Test
    fun historyRespectsLimit() {
        var history = emptyList<SearchHistoryEntry>()
        repeat(15) { index ->
            history = SearchFilters.addHistory(history, SearchHistoryEntry(keyword = "k$index"), limit = 10)
        }
        assertEquals(10, history.size)
        assertEquals("k14", history.first().keyword)
        assertTrue(history.none { it.keyword == "k0" })
    }
}
