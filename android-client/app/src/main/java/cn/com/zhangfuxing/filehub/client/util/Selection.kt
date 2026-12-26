package cn.com.zhangfuxing.filehub.client.util

/** 多选状态快照：是否处于多选模式，以及已选条目的 key 集合。 */
data class SelectionSnapshot(
    val selectionMode: Boolean,
    val selected: Set<String>
)

/** 切换某个条目在多选集合中的选中状态。 */
fun toggleSelectionKey(selected: Set<String>, key: String): Set<String> =
    if (key in selected) selected - key else selected + key

/**
 * 长按条目后的多选状态：
 * - 条目不可选（无删除权限、虚拟根目录等）：保持原状态，不进入多选；
 * - 未处于多选模式：进入多选并只选中该条目；
 * - 已处于多选模式：切换该条目的选中状态，并保持多选模式。
 */
fun selectOnLongPress(
    selectionMode: Boolean,
    selected: Set<String>,
    key: String,
    selectable: Boolean
): SelectionSnapshot = when {
    !selectable -> SelectionSnapshot(selectionMode, selected)
    selectionMode -> SelectionSnapshot(true, toggleSelectionKey(selected, key))
    else -> SelectionSnapshot(true, setOf(key))
}
