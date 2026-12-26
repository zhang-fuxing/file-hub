package cn.com.zhangfuxing.filehub.client.util

import cn.com.zhangfuxing.filehub.client.data.BrowserViewMode

data class ScrollAnchor(val index: Int, val offset: Int = 0) {
    val isTop: Boolean
        get() = index <= 0 && offset <= 0

    companion object {
        val Top = ScrollAnchor(0, 0)
    }
}

sealed interface ScrollRestoreAction {
    data class Apply(val anchor: ScrollAnchor) : ScrollRestoreAction
    data object RequestMore : ScrollRestoreAction
    data object Wait : ScrollRestoreAction
}

/**
 * 用于恢复列表/网格滚动位置时决定下一步动作：
 * - 目标条目已加载：直接滚动到目标 index + offset；
 * - 目标条目在后续分页中且还有更多数据：请求加载下一页；
 * - 正在加载或当前没有数据：等待；
 * - 目标超出实际条目数或加载下一页失败：回退到当前最后一条，避免卡在顶部或无限重试。
 */
fun planScrollRestore(
    anchor: ScrollAnchor,
    entriesSize: Int,
    hasMore: Boolean,
    loading: Boolean,
    loadingMore: Boolean,
    loadRequestedForCurrentSize: Boolean
): ScrollRestoreAction {
    if (entriesSize <= 0 || loading) return ScrollRestoreAction.Wait

    val targetIndex = anchor.index.coerceAtLeast(0)
    if (targetIndex < entriesSize) {
        return ScrollRestoreAction.Apply(
            ScrollAnchor(targetIndex, anchor.offset.coerceAtLeast(0))
        )
    }
    if (!hasMore) {
        return ScrollRestoreAction.Apply(ScrollAnchor(entriesSize - 1, 0))
    }
    if (loadingMore) return ScrollRestoreAction.Wait
    if (loadRequestedForCurrentSize) {
        // 已针对当前页数请求过下一页但页数没有增加（例如请求失败），不再无限重试。
        return ScrollRestoreAction.Apply(ScrollAnchor(entriesSize - 1, 0))
    }
    return ScrollRestoreAction.RequestMore
}

/**
 * 构造滚动位置的缓存 key，区分服务器、共享目录/路径、搜索排序条件和列表/卡片视图。
 */
fun buildBrowseScrollKey(
    server: String,
    root: String?,
    path: String,
    keyword: String,
    scope: String,
    sort: String,
    order: String,
    mode: BrowserViewMode,
    fileType: String = "",
    sizePreset: String = "",
    timePreset: String = ""
): String {
    return listOf(
        server.trim().trimEnd('/'),
        root?.trim().orEmpty(),
        path.trim().trim('/'),
        keyword.trim(),
        scope.trim().lowercase(),
        sort.trim().lowercase(),
        order.trim().lowercase(),
        mode.name,
        fileType.trim().lowercase(),
        sizePreset.trim().lowercase(),
        timePreset.trim().lowercase()
    ).joinToString("\u001f")
}

/**
 * 按目录记住最近一次滚动位置，返回上一级目录时恢复；超出容量时淘汰最久未访问的记录。
 */
class BrowseScrollMemory(private val maxEntries: Int = 80) {
    init {
        require(maxEntries > 0) { "maxEntries 必须大于 0" }
    }

    private val anchors = object : LinkedHashMap<String, ScrollAnchor>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ScrollAnchor>?): Boolean {
            return size > maxEntries
        }
    }

    fun record(key: String, anchor: ScrollAnchor) {
        if (key.isBlank()) return
        val normalized = ScrollAnchor(anchor.index.coerceAtLeast(0), anchor.offset.coerceAtLeast(0))
        if (normalized.isTop) {
            anchors.remove(key)
        } else {
            anchors[key] = normalized
        }
    }

    fun recall(key: String): ScrollAnchor? = anchors[key]

    fun clear() {
        anchors.clear()
    }

    val size: Int
        get() = anchors.size
}