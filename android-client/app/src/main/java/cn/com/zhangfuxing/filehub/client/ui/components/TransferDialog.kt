package cn.com.zhangfuxing.filehub.client.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import cn.com.zhangfuxing.filehub.client.data.DownloadStatus
import cn.com.zhangfuxing.filehub.client.data.DownloadTask
import cn.com.zhangfuxing.filehub.client.data.UploadStatus
import cn.com.zhangfuxing.filehub.client.data.UploadTask
import cn.com.zhangfuxing.filehub.client.ui.AppViewModel
import cn.com.zhangfuxing.filehub.client.util.formatSize

@Composable
fun TransferDialog(
    viewModel: AppViewModel,
    onDismiss: () -> Unit,
    onPickFile: () -> Unit,
    onPickFolder: () -> Unit
) {
    val uploads by viewModel.uploadTasks.collectAsState()
    val downloads by viewModel.downloadTasks.collectAsState()
    val autoClearCompleted by viewModel.autoClearCompletedTransfers.collectAsState()
    val sortedUploads = uploads.sortedBy { uploadTaskPriority(it.status) }
    val attentionUploads = sortedUploads.filter {
        it.status == UploadStatus.FAILED || it.status == UploadStatus.CONFLICT
    }
    val normalUploads = sortedUploads.filterNot {
        it.status == UploadStatus.FAILED || it.status == UploadStatus.CONFLICT
    }
    val sortedDownloads = downloads.sortedBy { downloadTaskPriority(it.status) }
    val attentionDownloads = sortedDownloads.filter { it.status == DownloadStatus.FAILED }
    val normalDownloads = sortedDownloads.filterNot { it.status == DownloadStatus.FAILED }
    val attentionCount = attentionUploads.size + attentionDownloads.size
    val hasFinished = uploads.any {
        it.status == UploadStatus.COMPLETED || it.status == UploadStatus.FAILED
    } || downloads.any {
        it.status == DownloadStatus.COMPLETED ||
            it.status == DownloadStatus.FAILED ||
            it.status == DownloadStatus.CANCELLED
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = MaterialTheme.shapes.large,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "传输任务",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { viewModel.clearFinishedTransfers() },
                        enabled = hasFinished
                    ) { Text("清空") }
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onPickFile,
                        modifier = Modifier.weight(1f)
                    ) { Text("上传文件") }
                    OutlinedButton(
                        onClick = onPickFolder,
                        modifier = Modifier.weight(1f)
                    ) { Text("上传文件夹") }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "自动清理已完成任务",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Text(
                            "完成后直接静默移除，仅保留失败或需处理的任务",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = autoClearCompleted,
                        onCheckedChange = { viewModel.setAutoClearCompletedTransfers(it) }
                    )
                }
                HorizontalDivider()
                LazyColumn(
                    modifier = Modifier.heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (uploads.isEmpty() && downloads.isEmpty()) {
                        item {
                            Text(
                                "暂无上传或下载任务",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp)
                            )
                        }
                    }
                    if (attentionCount > 0) {
                        item {
                            Text(
                                "异常任务（$attentionCount）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        items(attentionUploads, key = { "upload-${it.id}" }) { task ->
                            UploadTaskCard(task, viewModel)
                        }
                        items(attentionDownloads, key = { "download-${it.id}" }) { task ->
                            DownloadTaskCard(task, viewModel)
                        }
                    }
                    if (normalUploads.isNotEmpty()) {
                        item {
                            Text(
                                "上传（${normalUploads.size}）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(normalUploads, key = { "upload-${it.id}" }) { task ->
                            UploadTaskCard(task, viewModel)
                        }
                    }
                    if (normalDownloads.isNotEmpty()) {
                        item {
                            Text(
                                "下载（${normalDownloads.size}）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(normalDownloads, key = { "download-${it.id}" }) { task ->
                            DownloadTaskCard(task, viewModel)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UploadTaskCard(task: UploadTask, viewModel: AppViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    task.fileName,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    uploadStatusLabel(task.status),
                    style = MaterialTheme.typography.labelMedium,
                    color = when (task.status) {
                        UploadStatus.FAILED, UploadStatus.CONFLICT -> MaterialTheme.colorScheme.error
                        UploadStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            Text(
                "${task.root}/${task.targetPath.ifBlank { "" }} · ${formatSize(task.size)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val progress = if (task.totalParts > 0) {
                task.uploadedParts.size.toFloat() / task.totalParts.toFloat()
            } else if (task.status == UploadStatus.COMPLETED) 1f else 0f
            if (task.status == UploadStatus.UPLOADING || task.status == UploadStatus.PAUSED || task.status == UploadStatus.PENDING) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "${task.uploadedParts.size}/${task.totalParts} 分片",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!task.error.isNullOrBlank()) {
                Text(
                    task.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (task.status) {
                    UploadStatus.UPLOADING, UploadStatus.PENDING -> {
                        TextButton(onClick = { viewModel.pauseUpload(task.id) }) { Text("暂停") }
                        TextButton(onClick = { viewModel.cancelUpload(task.id) }) { Text("取消") }
                    }
                    UploadStatus.PAUSED -> {
                        TextButton(onClick = { viewModel.resumeUpload(task.id) }) { Text("继续") }
                        TextButton(onClick = { viewModel.cancelUpload(task.id) }) { Text("取消") }
                    }
                    UploadStatus.CONFLICT -> {
                        TextButton(onClick = { viewModel.keepBothUpload(task.id) }) { Text("保留两者") }
                        TextButton(onClick = { viewModel.overwriteUpload(task.id) }) { Text("覆盖") }
                        TextButton(onClick = { viewModel.cancelUpload(task.id) }) { Text("跳过") }
                    }
                    UploadStatus.FAILED -> {
                        TextButton(onClick = { viewModel.resumeUpload(task.id) }) { Text("重试") }
                        TextButton(onClick = { viewModel.dismissUpload(task.id) }) { Text("移除") }
                    }
                    UploadStatus.COMPLETED -> {
                        TextButton(onClick = { viewModel.dismissUpload(task.id) }) { Text("移除") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadTaskCard(task: DownloadTask, viewModel: AppViewModel) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    task.fileName,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    downloadStatusLabel(task.status),
                    style = MaterialTheme.typography.labelMedium,
                    color = when (task.status) {
                        DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                        DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            val progress = if (task.totalSize > 0) {
                task.downloaded.toFloat() / task.totalSize.toFloat()
            } else 0f
            if (task.status == DownloadStatus.DOWNLOADING) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Text(
                if (task.totalSize > 0) {
                    "${formatSize(task.downloaded)} / ${formatSize(task.totalSize)}"
                } else {
                    formatSize(task.downloaded)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!task.savedLocation.isNullOrBlank()) {
                Text(
                    "已保存：${task.savedLocation}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (!task.error.isNullOrBlank()) {
                Text(
                    task.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (task.status) {
                    DownloadStatus.DOWNLOADING -> {
                        TextButton(onClick = { viewModel.cancelDownload(task.id) }) { Text("取消") }
                    }
                    DownloadStatus.FAILED -> {
                        TextButton(onClick = { viewModel.retryDownload(task.id) }) { Text("重试") }
                        TextButton(onClick = { viewModel.dismissDownload(task.id) }) { Text("移除") }
                    }
                    DownloadStatus.COMPLETED, DownloadStatus.CANCELLED -> {
                        TextButton(onClick = { viewModel.dismissDownload(task.id) }) { Text("移除") }
                    }
                }
            }
        }
    }
}

private fun uploadTaskPriority(status: UploadStatus): Int = when (status) {
    UploadStatus.FAILED -> 0
    UploadStatus.CONFLICT -> 1
    UploadStatus.UPLOADING, UploadStatus.PENDING -> 2
    UploadStatus.PAUSED -> 3
    UploadStatus.COMPLETED -> 4
}

private fun downloadTaskPriority(status: DownloadStatus): Int = when (status) {
    DownloadStatus.FAILED -> 0
    DownloadStatus.DOWNLOADING -> 1
    DownloadStatus.COMPLETED -> 2
    DownloadStatus.CANCELLED -> 3
}

private fun uploadStatusLabel(status: UploadStatus): String = when (status) {
    UploadStatus.PENDING -> "等待中"
    UploadStatus.UPLOADING -> "上传中"
    UploadStatus.PAUSED -> "已暂停"
    UploadStatus.CONFLICT -> "文件已存在"
    UploadStatus.COMPLETED -> "已完成"
    UploadStatus.FAILED -> "失败"
}

private fun downloadStatusLabel(status: DownloadStatus): String = when (status) {
    DownloadStatus.DOWNLOADING -> "下载中"
    DownloadStatus.COMPLETED -> "已完成"
    DownloadStatus.FAILED -> "失败"
    DownloadStatus.CANCELLED -> "已取消"
}