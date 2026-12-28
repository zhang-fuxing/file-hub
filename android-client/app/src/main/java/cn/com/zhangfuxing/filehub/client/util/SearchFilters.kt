package cn.com.zhangfuxing.filehub.client.util

import java.time.Instant
import java.time.ZoneId

/** 搜索用文件大小预设（区间含边界；minSize/maxSize 为 null 表示不限制）。 */
data class SearchSizePreset(
    val id: String,
    val label: String,
    val minSize: Long?,
    val maxSize: Long?
)

/** 搜索用修改时间预设。 */
data class SearchTimePreset(
    val id: String,
    val label: String
)

/** 最近一次搜索条件，用于历史记录回填。 */
data class SearchHistoryEntry(
    val keyword: String = "",
    val scope: String = "directory",
    val fileType: String = "",
    val sizePreset: String = "",
    val timePreset: String = ""
)

object SearchFilters {

    private const val KB = 1024L
    private const val MB = 1024L * KB
    private const val GB = 1024L * MB

    val sizePresets: List<SearchSizePreset> = listOf(
        SearchSizePreset("", "大小不限", null, null),
        SearchSizePreset("lt1m", "小于 1 MB", null, MB - 1),
        SearchSizePreset("1m_10m", "1–10 MB", MB, 10 * MB - 1),
        SearchSizePreset("10m_100m", "10–100 MB", 10 * MB, 100 * MB - 1),
        SearchSizePreset("100m_1g", "100 MB–1 GB", 100 * MB, GB - 1),
        SearchSizePreset("gt1g", "大于 1 GB", GB, null)
    )

    val timePresets: List<SearchTimePreset> = listOf(
        SearchTimePreset("", "时间不限"),
        SearchTimePreset("today", "今天"),
        SearchTimePreset("7d", "近 7 天"),
        SearchTimePreset("30d", "近 30 天"),
        SearchTimePreset("1y", "近 1 年")
    )

    fun sizePreset(id: String): SearchSizePreset =
        sizePresets.firstOrNull { it.id == id } ?: sizePresets.first()

    fun timePreset(id: String): SearchTimePreset =
        timePresets.firstOrNull { it.id == id } ?: timePresets.first()

    fun sizeLabel(id: String): String = sizePreset(id).label

    fun timeLabel(id: String): String = timePreset(id).label

    fun minSize(id: String): Long? = sizePreset(id).minSize

    fun maxSize(id: String): Long? = sizePreset(id).maxSize

    /** 按预设计算 modifiedAfter（epoch 毫秒）；空字符串或未知预设返回 null。 */
    fun modifiedAfter(id: String, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        return when (id) {
            "today" -> Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
                .atStartOfDay(zone).toInstant().toEpochMilli()
            "7d" -> daysBefore(nowMillis, 7)
            "30d" -> daysBefore(nowMillis, 30)
            "1y" -> daysBefore(nowMillis, 365)
            else -> null
        }
    }

    /** 当前生效的筛选/搜索条件数量（不含范围），用于在界面上提示。 */
    fun activeFilterCount(
        sizePreset: String,
        timePreset: String,
        fileType: String
    ): Int {
        var count = 0
        if (sizePreset.isNotBlank()) count++
        if (timePreset.isNotBlank()) count++
        if (fileType.isNotBlank()) count++
        return count
    }

    /** 历史记录唯一键：关键字 + 范围 + 类型 + 大小/时间预设。 */
    fun historyKey(entry: SearchHistoryEntry): String =
        listOf(
            entry.keyword.trim(),
            entry.scope.trim(),
            entry.fileType.trim(),
            entry.sizePreset.trim(),
            entry.timePreset.trim()
        ).joinToString("\u001f")

    /** 将新搜索加入历史：空白关键字忽略，重复条目移到最前，最多保留 limit 条。 */
    fun addHistory(
        history: List<SearchHistoryEntry>,
        entry: SearchHistoryEntry,
        limit: Int = 10
    ): List<SearchHistoryEntry> {
        val normalized = entry.copy(keyword = entry.keyword.trim())
        if (normalized.keyword.isEmpty()) return history
        val key = historyKey(normalized)
        val rest = history.filterNot { historyKey(it) == key }
        return (listOf(normalized) + rest).take(limit.coerceAtLeast(1))
    }

    private fun daysBefore(nowMillis: Long, days: Long): Long =
        Instant.ofEpochMilli(nowMillis).minusSeconds(days * 24 * 60 * 60).toEpochMilli()
}
