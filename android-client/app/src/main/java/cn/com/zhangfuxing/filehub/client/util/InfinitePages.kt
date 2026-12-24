package cn.com.zhangfuxing.filehub.client.util

/**
 * 无限循环 Pager 的页码与图片下标映射。
 * 通过把页数设为极大值并把初始页放在中间，自动播放/左右滑动到末尾后仍可继续向后平滑切换，不会跨越多页回卷。
 */
object InfinitePages {
    const val VIRTUAL_PAGE_COUNT = Int.MAX_VALUE

    /**
     * 与 [itemCount] 对应的 Pager 页数：只有一张图时保持单页，避免越界与无意义循环。
     */
    fun pageCount(itemCount: Int): Int = if (itemCount > 1) VIRTUAL_PAGE_COUNT else 1

    /**
     * 计算初始页码：位于虚拟页数中点附近并精确对应 [initialIndex]，前后都有足够空间循环。
     */
    fun initialPage(initialIndex: Int, itemCount: Int): Int {
        if (itemCount <= 1) return 0
        val base = VIRTUAL_PAGE_COUNT / 2
        val index = initialIndex.coerceIn(0, itemCount - 1)
        return base - base % itemCount + index
    }

    /**
     * 把任意虚拟页码映射为 [0, itemCount) 内的图片下标。
     */
    fun imageIndex(page: Int, itemCount: Int): Int {
        if (itemCount <= 0) return 0
        return Math.floorMod(page, itemCount)
    }
}
