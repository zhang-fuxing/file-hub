package cn.com.kingshine.downloadclient

import cn.com.kingshine.downloadclient.data.FileEntry
import cn.com.kingshine.downloadclient.data.SettingsStore
import cn.com.kingshine.downloadclient.util.formatDurationMs
import cn.com.kingshine.downloadclient.util.formatSize
import cn.com.kingshine.downloadclient.util.isDirectory
import cn.com.kingshine.downloadclient.util.isImage
import cn.com.kingshine.downloadclient.util.isVideo
import cn.com.kingshine.downloadclient.util.joinPath
import cn.com.kingshine.downloadclient.util.parentPath
import cn.com.kingshine.downloadclient.util.pathSegments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatsTest {

    @Test
    fun mediaTypeDetection() {
        assertTrue(FileEntry(name = "a.JPG", type = "file").isImage())
        assertTrue(FileEntry(name = "b.webp", type = "file").isImage())
        assertFalse(FileEntry(name = "c.txt", type = "file").isImage())
        assertTrue(FileEntry(name = "d.MP4", type = "file").isVideo())
        assertTrue(FileEntry(name = "e.mkv", type = "file").isVideo())
        assertFalse(FileEntry(name = "f.mp4", type = "directory").isVideo())
        assertTrue(FileEntry(name = "folder", type = "directory").isDirectory())
    }

    @Test
    fun pathHelpers() {
        assertEquals("a/b/c", joinPath("a/b", "c"))
        assertEquals("c", joinPath("", "c"))
        assertEquals("a/b", joinPath("/a/b/", "/"))
        assertEquals("a/b", parentPath("a/b/c"))
        assertEquals("", parentPath("top"))
        assertEquals(listOf("a", "b", "c"), pathSegments("/a/b/c/"))
        assertEquals(emptyList<String>(), pathSegments(""))
    }

    @Test
    fun formatting() {
        assertEquals("0 B", formatSize(0))
        assertEquals("1.00 KB", formatSize(1024))
        assertEquals("2.50 MB", formatSize(2_621_440))
        assertEquals("00:00", formatDurationMs(0))
        assertEquals("02:03", formatDurationMs(123_000))
        assertEquals("1:01:01", formatDurationMs(3_661_000))
    }

    @Test
    fun baseUrlNormalizationAndValidation() {
        assertEquals("http://192.168.1.10:22222/", SettingsStore.normalizeBaseUrl("192.168.1.10:22222"))
        assertEquals("https://example.com/download/", SettingsStore.normalizeBaseUrl("https://example.com/download"))
        assertEquals("", SettingsStore.normalizeBaseUrl("  "))
        assertTrue(SettingsStore.isValidBaseUrl("127.0.0.1:22222/download"))
        assertFalse(SettingsStore.isValidBaseUrl("not a url"))
        assertFalse(SettingsStore.isValidBaseUrl(""))
    }
}