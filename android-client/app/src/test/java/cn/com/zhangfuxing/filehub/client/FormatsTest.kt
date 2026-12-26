package cn.com.zhangfuxing.filehub.client

import cn.com.zhangfuxing.filehub.client.data.FileEntry
import cn.com.zhangfuxing.filehub.client.data.SettingsStore
import cn.com.zhangfuxing.filehub.client.util.formatDurationMs
import cn.com.zhangfuxing.filehub.client.util.formatModifiedShort
import cn.com.zhangfuxing.filehub.client.util.formatSize
import cn.com.zhangfuxing.filehub.client.util.isDirectory
import cn.com.zhangfuxing.filehub.client.util.isImage
import cn.com.zhangfuxing.filehub.client.util.isVideo
import cn.com.zhangfuxing.filehub.client.util.joinPath
import cn.com.zhangfuxing.filehub.client.util.parentPath
import cn.com.zhangfuxing.filehub.client.util.pathSegments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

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
    fun shortModifiedFormatting() {
        assertEquals("", formatModifiedShort(null))
        assertEquals("", formatModifiedShort("  "))
        assertEquals("", formatModifiedShort("not-a-date"))
        val zone = ZoneId.systemDefault()
        fun expected(iso: String, pattern: String): String =
            DateTimeFormatter.ofPattern(pattern).format(Instant.parse(iso).atZone(zone))
        val reference = ZonedDateTime.of(2026, 12, 26, 12, 0, 0, 0, zone)
        val sameYearIso = "2026-03-05T12:00:00Z"
        assertEquals(expected(sameYearIso, "MM-dd"), formatModifiedShort(sameYearIso, reference))
        val crossYearIso = "2020-06-15T12:00:00Z"
        assertEquals(
            expected(crossYearIso, "yyyy-MM-dd"),
            formatModifiedShort(crossYearIso, reference)
        )
    }

    @Test
    fun baseUrlNormalizationAndValidation() {
        assertEquals("http://192.168.1.10:22222/", SettingsStore.normalizeBaseUrl("192.168.1.10:22222"))
        assertEquals("https://example.com/file-hub/", SettingsStore.normalizeBaseUrl("https://example.com/file-hub"))
        assertEquals("", SettingsStore.normalizeBaseUrl("  "))
        assertTrue(SettingsStore.isValidBaseUrl("127.0.0.1:22222/file-hub"))
        assertFalse(SettingsStore.isValidBaseUrl("not a url"))
        assertFalse(SettingsStore.isValidBaseUrl(""))
    }
}