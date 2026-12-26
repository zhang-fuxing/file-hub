package cn.com.zhangfuxing.filehub.client

import cn.com.zhangfuxing.filehub.client.util.SelectionSnapshot
import cn.com.zhangfuxing.filehub.client.util.selectOnLongPress
import cn.com.zhangfuxing.filehub.client.util.toggleSelectionKey
import org.junit.Assert.assertEquals
import org.junit.Test

class SelectionTest {

    @Test
    fun toggleSelectionKeyAddsAndRemovesKey() {
        assertEquals(setOf("a"), toggleSelectionKey(emptySet(), "a"))
        assertEquals(setOf("a", "b"), toggleSelectionKey(setOf("a"), "b"))
        assertEquals(setOf("b"), toggleSelectionKey(setOf("a", "b"), "a"))
        assertEquals(emptySet<String>(), toggleSelectionKey(setOf("a"), "a"))
    }

    @Test
    fun longPressEntersSelectionModeWithOnlyPressedEntry() {
        val snapshot = selectOnLongPress(
            selectionMode = false,
            selected = setOf("stale"),
            key = "a",
            selectable = true
        )
        assertEquals(SelectionSnapshot(selectionMode = true, selected = setOf("a")), snapshot)
    }

    @Test
    fun longPressInSelectionModeTogglesEntryAndStaysActive() {
        val added = selectOnLongPress(
            selectionMode = true,
            selected = setOf("a"),
            key = "b",
            selectable = true
        )
        assertEquals(SelectionSnapshot(selectionMode = true, selected = setOf("a", "b")), added)

        val removed = selectOnLongPress(
            selectionMode = true,
            selected = setOf("a", "b"),
            key = "a",
            selectable = true
        )
        assertEquals(SelectionSnapshot(selectionMode = true, selected = setOf("b")), removed)
    }

    @Test
    fun unselectableEntryKeepsStateUnchanged() {
        assertEquals(
            SelectionSnapshot(selectionMode = false, selected = emptySet()),
            selectOnLongPress(false, emptySet(), "a", selectable = false)
        )
        assertEquals(
            SelectionSnapshot(selectionMode = true, selected = setOf("a")),
            selectOnLongPress(true, setOf("a"), "b", selectable = false)
        )
    }
}
