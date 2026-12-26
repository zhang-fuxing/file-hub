package cn.com.zhangfuxing.filehub.client.util

import cn.com.zhangfuxing.filehub.client.data.DownloadStatus
import cn.com.zhangfuxing.filehub.client.data.DownloadTask
import cn.com.zhangfuxing.filehub.client.data.UploadStatus
import cn.com.zhangfuxing.filehub.client.data.UploadTask
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferKeepAliveTest {

    private fun upload(
        id: String,
        status: UploadStatus,
        size: Long = 1000L,
        totalParts: Int = 4,
        uploaded: Int = 0
    ) = UploadTask(
        id = id,
        root = "root",
        targetPath = "",
        uri = "content://x/$id",
        fileName = "$id.bin",
        size = size,
        totalParts = totalParts,
        uploadedParts = (0 until uploaded).toList(),
        status = status
    )

    private fun download(id: String, status: DownloadStatus, total: Long = 1000L, downloaded: Long = 0L) =
        DownloadTask(
            id = id,
            root = "root",
            path = "$id.bin",
            fileName = "$id.bin",
            totalSize = total,
            downloaded = downloaded,
            status = status
        )

    @Test
    fun countsOnlyActiveTransfers() {
        val state = TransferKeepAlive.compute(
            listOf(
                upload("a", UploadStatus.UPLOADING, uploaded = 1),
                upload("b", UploadStatus.PENDING),
                upload("c", UploadStatus.PAUSED, uploaded = 2),
                upload("d", UploadStatus.COMPLETED, uploaded = 4),
                upload("e", UploadStatus.FAILED)
            ),
            listOf(
                download("1", DownloadStatus.DOWNLOADING, downloaded = 500),
                download("2", DownloadStatus.COMPLETED, downloaded = 1000),
                download("3", DownloadStatus.FAILED)
            )
        )
        assertEquals(2, state.uploads)
        assertEquals(1, state.downloads)
        assertTrue(state.active)
    }

    @Test
    fun computesOverallPercentAcrossUploadsAndDownloads() {
        val state = TransferKeepAlive.compute(
            listOf(upload("a", UploadStatus.UPLOADING, size = 1000, totalParts = 4, uploaded = 2)),
            listOf(download("1", DownloadStatus.DOWNLOADING, total = 1000, downloaded = 750))
        )
        // 上传完成 500/1000，下载完成 750/1000，合计 1250/2000 = 62.5% → 62
        assertEquals(62, state.percent)
    }

    @Test
    fun returnsUnknownPercentWhenAnyTotalIsMissing() {
        val state = TransferKeepAlive.compute(
            listOf(upload("a", UploadStatus.UPLOADING, size = 0)),
            listOf(download("1", DownloadStatus.DOWNLOADING, total = 0, downloaded = 10))
        )
        assertEquals(-1, state.percent)
    }

    @Test
    fun inactiveWhenNothingIsRunning() {
        val state = TransferKeepAlive.compute(
            listOf(upload("a", UploadStatus.PAUSED)),
            listOf(download("1", DownloadStatus.COMPLETED, downloaded = 1000))
        )
        assertEquals(0, state.uploads)
        assertEquals(0, state.downloads)
        assertFalse(state.active)
    }
}
