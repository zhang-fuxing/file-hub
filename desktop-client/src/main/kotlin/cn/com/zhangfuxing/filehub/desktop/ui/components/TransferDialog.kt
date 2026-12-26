package cn.com.zhangfuxing.filehub.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.desktop.app.AppState
import cn.com.zhangfuxing.filehub.desktop.data.DownloadStatus
import cn.com.zhangfuxing.filehub.desktop.data.DownloadTask
import cn.com.zhangfuxing.filehub.desktop.data.UploadStatus
import cn.com.zhangfuxing.filehub.desktop.data.UploadTask
import cn.com.zhangfuxing.filehub.desktop.util.formatSize
import java.awt.Desktop
import java.io.File

@Composable
fun TransferDialog(state: AppState) {
    val uploads by state.uploadTasks.collectAsState()
    val downloads by state.downloadTasks.collectAsState()
    val autoClear by state.autoClearCompletedTransfers.collectAsState()
    var tab by remember { mutableStateOf(0) }

    val orderedUploads = uploads.sortedBy {
        when (it.status) {
            UploadStatus.FAILED, UploadStatus.CONFLICT -> 0
            UploadStatus.UPLOADING, UploadStatus.PENDING, UploadStatus.PAUSED -> 1
            else -> 2
        }
    }
    val orderedDownloads = downloads.sortedBy {
        when (it.status) {
            DownloadStatus.FAILED -> 0
            DownloadStatus.DOWNLOADING -> 1
            else -> 2
        }
    }

    ModalOverlay(onDismiss = { state.setShowTransferDialog(false) }) {
        Card(
            modifier = Modifier
                .widthIn(max = 780.dp)
                .fillMaxWidth(0.9f)
                .height(620.dp)
                .padding(16.dp),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.SwapVert,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("传输任务", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { state.setShowTransferDialog(false) }) {
                        Icon(Icons.Default.Close, contentDescription = "关闭")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlatChip(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        label = "上传 (${uploads.size})"
                    )
                    FlatChip(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        label = "下载 (${downloads.size})"
                    )
                }
                Spacer(Modifier.height(10.dp))
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when (tab) {
                        0 -> {
                            if (orderedUploads.isEmpty()) {
                                EmptyTransferHint("暂无上传任务。在文件列表选择「上传文件」或「上传文件夹」开始上传。")
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(orderedUploads, key = { it.id }) { task ->
                                        UploadTaskItem(task, state)
                                    }
                                }
                            }
                        }

                        else -> {
                            if (orderedDownloads.isEmpty()) {
                                EmptyTransferHint("暂无下载任务。点击文件行的下载按钮即可保存到本机下载目录。")
                            } else {
                                LazyColumn(
                                    modifier = Modifier.fillMaxSize(),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(orderedDownloads, key = { it.id }) { task ->
                                        DownloadTaskItem(task, state)
                                    }
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = autoClear,
                        onCheckedChange = { state.setAutoClearCompletedTransfers(it) }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("自动清理已完成任务", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { state.clearFinishedTransfers() }) { Text("清空已结束任务") }
                }
            }
        }
    }
}

@Composable
private fun EmptyTransferHint(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

@Composable
private fun UploadTaskItem(task: UploadTask, state: AppState) {
    val fraction = when {
        task.status == UploadStatus.COMPLETED -> 1f
        task.totalParts > 0 -> (task.uploadedParts.size.toFloat() / task.totalParts).coerceIn(0f, 1f)
        else -> 0f
    }
    val (statusText, statusColor) = when (task.status) {
        UploadStatus.PENDING -> "等待上传" to MaterialTheme.colorScheme.onSurfaceVariant
        UploadStatus.UPLOADING -> "上传中" to MaterialTheme.colorScheme.primary
        UploadStatus.PAUSED -> "已暂停" to MaterialTheme.colorScheme.onSurfaceVariant
        UploadStatus.CONFLICT -> "目标已存在" to MaterialTheme.colorScheme.error
        UploadStatus.COMPLETED -> "已完成" to Color(0xFF1B8A5A)
        UploadStatus.FAILED -> "上传失败" to MaterialTheme.colorScheme.error
    }
    SurfaceCard {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    task.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(statusText, style = MaterialTheme.typography.labelMedium, color = statusColor)
            }
            Text(
                "目标：${task.root}:/${task.targetPath.ifEmpty { "" }}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = if (task.status == UploadStatus.FAILED || task.status == UploadStatus.CONFLICT) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildString {
                        append(formatSize(task.size))
                        if (task.totalParts > 0) {
                            append(" · 分片 ${task.uploadedParts.size}/${task.totalParts}")
                        }
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                when (task.status) {
                    UploadStatus.UPLOADING, UploadStatus.PENDING -> {
                        TextButton(onClick = { state.pauseUpload(task.id) }) { Text("暂停") }
                        TextButton(onClick = { state.cancelUpload(task.id) }) { Text("取消") }
                    }

                    UploadStatus.PAUSED -> {
                        TextButton(onClick = { state.resumeUpload(task.id) }) { Text("继续") }
                        TextButton(onClick = { state.cancelUpload(task.id) }) { Text("取消") }
                    }

                    UploadStatus.FAILED -> {
                        TextButton(onClick = { state.resumeUpload(task.id) }) { Text("继续") }
                        TextButton(onClick = { state.dismissUpload(task.id) }) { Text("移除") }
                    }

                    UploadStatus.CONFLICT -> {
                        TextButton(onClick = { state.keepBothUpload(task.id) }) { Text("保留两者") }
                        TextButton(onClick = { state.overwriteUpload(task.id) }) { Text("覆盖") }
                        TextButton(onClick = { state.cancelUpload(task.id) }) { Text("跳过") }
                    }

                    UploadStatus.COMPLETED -> {
                        TextButton(onClick = { state.dismissUpload(task.id) }) { Text("移除") }
                    }
                }
            }
            if (!task.error.isNullOrBlank() && task.status != UploadStatus.COMPLETED) {
                Text(
                    task.error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DownloadTaskItem(task: DownloadTask, state: AppState) {
    val fraction = if (task.totalSize > 0) {
        (task.downloaded.toFloat() / task.totalSize).coerceIn(0f, 1f)
    } else {
        0f
    }
    val (statusText, statusColor) = when (task.status) {
        DownloadStatus.DOWNLOADING -> "下载中" to MaterialTheme.colorScheme.primary
        DownloadStatus.COMPLETED -> "已完成" to Color(0xFF1B8A5A)
        DownloadStatus.FAILED -> "下载失败" to MaterialTheme.colorScheme.error
        DownloadStatus.CANCELLED -> "已取消" to MaterialTheme.colorScheme.onSurfaceVariant
    }
    SurfaceCard {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    task.fileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(statusText, style = MaterialTheme.typography.labelMedium, color = statusColor)
            }
            Text(
                "${task.root}:/${task.path}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier.fillMaxWidth().height(6.dp),
                color = if (task.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
            if (!task.savedLocation.isNullOrBlank() && task.status == DownloadStatus.COMPLETED) {
                Text(
                    "已保存到：${task.savedLocation}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${formatSize(task.downloaded)} / ${if (task.totalSize > 0) formatSize(task.totalSize) else "未知大小"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.weight(1f))
                if (task.status == DownloadStatus.COMPLETED && !task.savedLocation.isNullOrBlank()) {
                    TextButton(onClick = { openInFileManager(task.savedLocation!!) }) { Text("打开所在文件夹") }
                }
                when (task.status) {
                    DownloadStatus.DOWNLOADING -> {
                        TextButton(onClick = { state.cancelDownload(task.id) }) { Text("取消") }
                    }

                    DownloadStatus.FAILED -> {
                        TextButton(onClick = { state.retryDownload(task.id) }) { Text("重试") }
                        TextButton(onClick = { state.dismissDownload(task.id) }) { Text("移除") }
                    }

                    else -> {
                        TextButton(onClick = { state.dismissDownload(task.id) }) { Text("移除") }
                    }
                }
            }
            if (!task.error.isNullOrBlank() && task.status == DownloadStatus.FAILED) {
                Text(
                    task.error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SurfaceCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
    ) {
        Box(modifier = Modifier.padding(12.dp)) { content() }
    }
}

private fun openInFileManager(path: String) {
    runCatching {
        if (Desktop.isDesktopSupported()) {
            val desktop = Desktop.getDesktop()
            val file = File(path)
            val target = if (file.parentFile?.exists() == true) file.parentFile else file
            if (target.exists()) desktop.open(target)
        }
    }
}
