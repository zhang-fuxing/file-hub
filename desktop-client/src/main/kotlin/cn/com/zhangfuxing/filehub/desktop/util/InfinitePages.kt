package cn.com.zhangfuxing.filehub.desktop.util

/** 图片查看器循环下标与自动播放辅助逻辑（支持首尾无缝循环）。 */
object InfinitePages {
    const val VIRTUAL_PAGE_COUNT = Int.MAX_VALUE

    fun pageCount(itemCount: Int): Int = if (itemCount > 1) VIRTUAL_PAGE_COUNT else 1

    fun initialPage(initialIndex: Int, itemCount: Int): Int {
        if (itemCount <= 1) return 0
        val base = VIRTUAL_PAGE_COUNT / 2
        val index = initialIndex.coerceIn(0, itemCount - 1)
        return base - base % itemCount + index
    }

    fun imageIndex(page: Int, itemCount: Int): Int {
        if (itemCount <= 0) return 0
        return Math.floorMod(page, itemCount)
    }

    /** 按步长循环移动图片下标（上一张/下一张）。 */
    fun step(currentIndex: Int, delta: Int, itemCount: Int): Int {
        if (itemCount <= 0) return 0
        return Math.floorMod(currentIndex + delta, itemCount)
    }
}
