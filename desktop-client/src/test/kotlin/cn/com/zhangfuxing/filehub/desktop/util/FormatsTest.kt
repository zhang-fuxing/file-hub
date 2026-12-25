package cn.com.zhangfuxing.filehub.desktop.util

import cn.com.zhangfuxing.filehub.desktop.data.FileEntry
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
        assertEquals("http://192.168.1.10:22222/", ServerUrls.normalize("192.168.1.10:22222"))
        assertEquals("https://example.com/file-hub/", ServerUrls.normalize("https://example.com/file-hub"))
        assertEquals("", ServerUrls.normalize("  "))
        assertTrue(ServerUrls.isValid("127.0.0.1:22222/file-hub"))
        assertFalse(ServerUrls.isValid("not a url"))
        assertFalse(ServerUrls.isValid(""))
        assertEquals("http://192.168.1.10:22222", ServerUrls.display("192.168.1.10:22222/"))
    }
}
