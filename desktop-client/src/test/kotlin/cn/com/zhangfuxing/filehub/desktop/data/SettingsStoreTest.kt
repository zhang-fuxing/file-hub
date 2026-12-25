package cn.com.zhangfuxing.filehub.desktop.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.Path

class SettingsStoreTest {

    private fun tempDir(): Path = Files.createTempDirectory("filehub-settings-test")

    @Test
    fun persistsAndReloadsSettings() {
        val dir = tempDir()
        val store = SettingsStore(dir)
        store.baseUrl = "http://192.168.1.10:22222/"
        store.saveServerHistory(listOf("http://192.168.1.10:22222/"))
        store.browserViewMode = BrowserViewMode.GRID
        store.autoClearCompletedTransfers = true
        store.downloadDirectory = "/tmp/downloads"
        store.saveAppearance(AppearanceSettings(backgroundMode = BackgroundMode.COLOR, backgroundColor = 0xFF202938.toInt(), backgroundImageAlpha = 2f))

        val reloaded = SettingsStore(dir)
        assertEquals("http://192.168.1.10:22222/", reloaded.baseUrl)
        assertEquals(listOf("http://192.168.1.10:22222/"), reloaded.loadServerHistory())
        assertEquals(BrowserViewMode.GRID, reloaded.browserViewMode)
        assertTrue(reloaded.autoClearCompletedTransfers)
        assertEquals("/tmp/downloads", reloaded.downloadDirectory)
        assertEquals(BackgroundMode.COLOR, reloaded.loadAppearance().backgroundMode)
        assertEquals(1f, reloaded.loadAppearance().backgroundImageAlpha)
    }

    @Test
    fun interruptedUploadsRecoverAsPaused() {
        val dir = tempDir()
        val store = SettingsStore(dir)
        val tasks = listOf(
            UploadTask(id = "1", root = "local", targetPath = "", localPath = "a.bin", fileName = "a.bin", size = 10, status = UploadStatus.UPLOADING, uploadedParts = listOf(0)),
            UploadTask(id = "2", root = "local", targetPath = "", localPath = "b.bin", fileName = "b.bin", size = 10, status = UploadStatus.PENDING),
            UploadTask(id = "3", root = "local", targetPath = "", localPath = "c.bin", fileName = "c.bin", size = 10, status = UploadStatus.COMPLETED),
            UploadTask(id = "4", root = "local", targetPath = "", localPath = "d.bin", fileName = "d.bin", size = 10, status = UploadStatus.FAILED)
        )
        store.saveUploadTasks(tasks)

        val recovered = SettingsStore(dir).loadUploadTasks().associateBy { it.id }
        assertEquals(UploadStatus.PAUSED, recovered.getValue("1").status)
        assertEquals(listOf(0), recovered.getValue("1").uploadedParts)
        assertEquals(UploadStatus.PAUSED, recovered.getValue("2").status)
        assertEquals(UploadStatus.COMPLETED, recovered.getValue("3").status)
        assertEquals(UploadStatus.FAILED, recovered.getValue("4").status)
    }

    @Test
    fun corruptFileFallsBackToDefaultsAndBacksUp() {
        val dir = tempDir()
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("settings.json"), "{not valid json")
        val store = SettingsStore(dir)
        assertEquals("", store.baseUrl)
        assertTrue(store.loadServerHistory().isEmpty())
        assertEquals(BrowserViewMode.LIST, store.browserViewMode)
        assertTrue(Files.exists(dir.resolve("settings.json.bak")))

        // 损坏后仍可正常写入新设置
        store.baseUrl = "http://127.0.0.1:22222/"
        assertEquals("http://127.0.0.1:22222/", SettingsStore(dir).baseUrl)
    }

    @Test
    fun downloadDirectoryResolutionAndPartFiles() {
        val dir = tempDir()
        val store = SettingsStore(dir)
        val defaultDir = store.resolveDownloadDirectory()
        assertTrue(defaultDir.endsWith("Downloads"))
        assertEquals(dir.resolve("download-parts"), store.downloadPartsDirectory())
        assertEquals(dir.resolve("cache"), store.cacheDirectory())

        val custom = tempDir()
        store.downloadDirectory = custom.toString()
        assertEquals(custom, store.resolveDownloadDirectory())
    }

    @Test
    fun persistsAndReloadsLoginKey() {
        val dir = tempDir()
        val store = SettingsStore(dir)
        val key = LocalLoginKey(
            keyId = 7L,
            username = "alice",
            serverUrl = "http://192.168.1.10:22222/",
            deviceName = "ZFX-PC",
            privateKeyPkcs8 = "cHJpdmF0ZQ==",
            publicKeyBase64 = "cHVibGlj",
            fingerprint = "abcdef"
        )
        store.loginKey = key
        assertEquals(key, SettingsStore(dir).loginKey)

        store.loginKey = null
        assertEquals(null, SettingsStore(dir).loginKey)
    }

    @Test
    fun atomicWriteLeavesNoTempFile() {
        val dir = tempDir()
        val store = SettingsStore(dir)
        store.baseUrl = "http://a.example:22222/"
        assertTrue(Files.exists(dir.resolve("settings.json")))
        assertFalse(Files.exists(dir.resolve("settings.json.tmp")))
        assertFalse(Files.readString(dir.resolve("settings.json")).isBlank())
    }
}
