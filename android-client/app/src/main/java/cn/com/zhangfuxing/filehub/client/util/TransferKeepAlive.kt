package cn.com.zhangfuxing.filehub.client.util

import cn.com.zhangfuxing.filehub.client.data.DownloadStatus
import cn.com.zhangfuxing.filehub.client.data.DownloadTask
import cn.com.zhangfuxing.filehub.client.data.UploadStatus
import cn.com.zhangfuxing.filehub.client.data.UploadTask

/** 前台保活服务所需的状态：进行中的上传/下载数量与总体进度百分比（-1 表示无法估算）。 */
data class TransferKeepAliveState(
    val uploads: Int,
    val downloads: Int,
    val percent: Int
) {
    val active: Boolean get() = uploads + downloads > 0
}

object TransferKeepAlive {
    fun compute(uploadTasks: List<UploadTask>, downloadTasks: List<DownloadTask>): TransferKeepAliveState {
        val activeUploads = uploadTasks.filter {
            it.status == UploadStatus.UPLOADING || it.status == UploadStatus.PENDING
        }
        val activeDownloads = downloadTasks.filter { it.status == DownloadStatus.DOWNLOADING }
        val count = activeUploads.size + activeDownloads.size
        if (count == 0) return TransferKeepAliveState(0, 0, -1)

        var total = 0L
        var done = 0L
        var known = true
        for (task in activeUploads) {
            if (task.size <= 0L || task.totalParts <= 0) {
                known = false
                continue
            }
            total += task.size
            val parts = task.uploadedParts.size.coerceAtMost(task.totalParts)
            done += task.size * parts / task.totalParts
        }
        for (task in activeDownloads) {
            if (task.totalSize <= 0L) {
                known = false
                continue
            }
            total += task.totalSize
            done += task.downloaded.coerceIn(0L, task.totalSize)
        }
        val percent = if (known && total > 0L) {
            ((done * 100L) / total).toInt().coerceIn(0, 100)
        } else {
            -1
        }
        return TransferKeepAliveState(activeUploads.size, activeDownloads.size, percent)
    }
}
