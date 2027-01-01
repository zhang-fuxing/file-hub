package cn.com.zhangfuxing.filehub.client.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.client.data.FavoriteItem
import cn.com.zhangfuxing.filehub.client.data.ExtractResult
import cn.com.zhangfuxing.filehub.client.data.ExtractTaskView
import cn.com.zhangfuxing.filehub.client.data.FileEntry
import cn.com.zhangfuxing.filehub.client.data.FileOperationResponse
import cn.com.zhangfuxing.filehub.client.data.ShareItem
import cn.com.zhangfuxing.filehub.client.data.TrashItem
import cn.com.zhangfuxing.filehub.client.ui.AppViewModel
import cn.com.zhangfuxing.filehub.client.ui.UpdateState
import cn.com.zhangfuxing.filehub.client.util.formatModifiedTime
import cn.com.zhangfuxing.filehub.client.util.formatSize
import cn.com.zhangfuxing.filehub.client.util.isDirectory
import cn.com.zhangfuxing.filehub.client.util.parentPath

enum class TransferMode { MOVE, COPY }

@Composable
fun RenameDialog(
    entry: FileEntry,
    onDismiss: () -> Unit,
    onConfirm: (String, (Result<Unit>) -> Unit) -> Unit
) {
    var name by remember(entry.root, entry.path) { mutableStateOf(entry.name) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (entry.isDirectory()) "重命名文件夹" else "重命名文件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    label = { Text("新名称") },
                    singleLine = true,
                    enabled = !saving,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!error.isNullOrBlank()) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !saving && name.isNotBlank() && name.trim() != entry.name,
                onClick = {
                    saving = true
                    error = null
                    onConfirm(name) { result ->
                        saving = false
                        result.onFailure { error = it.message ?: "重命名失败" }
                    }
                }
            ) {
                if (saving) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("取消") }
        }
    )
}

@Composable
fun ExtractArchiveDialog(
    viewModel: AppViewModel,
    entry: FileEntry,
    onDismiss: () -> Unit,
    onDone: () -> Unit
) {
    val progress by viewModel.extractProgress.collectAsState()
    var password by remember(entry.root, entry.path) { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!running) onDismiss() },
        title = { Text("解压压缩包") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "将 ${entry.name} 解压到当前目录的同名子文件夹，原压缩包保留。",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        error = null
                    },
                    label = { Text("解压密码（可选）") },
                    placeholder = { Text("未加密请留空") },
                    singleLine = true,
                    enabled = !running,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (running) {
                    val view = progress
                    val indeterminate = view == null || (view.totalBytes <= 0L && view.processedEntries <= 0L)
                    if (indeterminate) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(
                            progress = { (view!!.percent.coerceIn(0, 100)) / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text(
                        text = if (view != null && view.totalBytes > 0L) {
                            buildString {
                                append("正在解压：${view.percent}%（${formatSize(view.processedBytes)} / ${formatSize(view.totalBytes)}")
                                if (view.totalEntries > 0L) {
                                    append("，${view.processedEntries}/${view.totalEntries} 项")
                                } else if (view.processedEntries > 0L) {
                                    append("，已处理 ${view.processedEntries} 项")
                                }
                                append("）")
                            }
                        } else {
                            "正在分析压缩包…"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!error.isNullOrBlank()) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !running,
                onClick = {
                    running = true
                    error = null
                    viewModel.extractArchive(entry, password) { result ->
                        running = false
                        result.onSuccess { onDone() }
                        result.onFailure { error = it.message ?: "解压失败" }
                    }
                }
            ) {
                if (running) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (running) "解压中…" else "开始解压")
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    viewModel.clearExtractProgress()
                    onDismiss()
                },
                enabled = !running
            ) { Text("取消") }
        }
    )
}

@Composable
fun MoveCopyDialog(
    viewModel: AppViewModel,
    entries: List<FileEntry>,
    mode: TransferMode,
    onDismiss: () -> Unit,
    onFinished: (FileOperationResponse) -> Unit
) {
    val browser by viewModel.browser.collectAsState()
    val auth by viewModel.auth.collectAsState()
    val writableRoots = remember(browser.roots, auth.enabled) {
        if (!auth.enabled) browser.roots else browser.roots.filter { it.permissions.contains("WRITE") }
    }
    var targetRoot by remember { mutableStateOf("") }
    var targetPath by remember { mutableStateOf("") }
    var dirs by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loadingDirs by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var newFolderVisible by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var creatingFolder by remember { mutableStateOf(false) }
    var folderError by remember { mutableStateOf<String?>(null) }
    val verb = if (mode == TransferMode.MOVE) "移动" else "复制"

    LaunchedEffect(writableRoots) {
        val preferred = browser.selectedRoot?.takeIf { name -> writableRoots.any { it.name == name } }
        if (targetRoot.isBlank() || writableRoots.none { it.name == targetRoot }) {
            targetRoot = preferred ?: writableRoots.firstOrNull()?.name ?: ""
            // 默认定位到当前浏览目录，减少手动逐级进入
            targetPath = if (preferred != null && browser.scope != "all") browser.path else ""
        }
    }
    LaunchedEffect(targetRoot, targetPath) {
        if (targetRoot.isBlank()) {
            dirs = emptyList()
            return@LaunchedEffect
        }
        loadingDirs = true
        viewModel.listDirectories(targetRoot, targetPath) { result ->
            loadingDirs = false
            result.onSuccess {
                dirs = it
                error = null
            }.onFailure {
                dirs = emptyList()
                error = it.message ?: "读取目录失败"
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text(if (mode == TransferMode.MOVE) "移动到…" else "复制到…") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "已选 ${entries.size} 项：" + entries.take(3).joinToString("、") { it.name } +
                        if (entries.size > 3) " 等" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (writableRoots.isEmpty()) {
                    Text("没有可写入的共享目录", color = MaterialTheme.colorScheme.error)
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        writableRoots.forEach { root ->
                            FilterChip(
                                selected = targetRoot == root.name,
                                onClick = {
                                    if (targetRoot != root.name) {
                                        targetRoot = root.name
                                        targetPath = ""
                                        error = null
                                        newFolderVisible = false
                                        folderError = null
                                    }
                                },
                                enabled = !submitting,
                                label = { Text(root.name, maxLines = 1) }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "目标：$targetRoot/${if (targetPath.isBlank()) "（根目录）" else targetPath}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (targetPath.isNotBlank()) {
                            TextButton(
                                onClick = {
                                    targetPath = parentPath(targetPath)
                                    newFolderVisible = false
                                    folderError = null
                                    error = null
                                },
                                enabled = !submitting && !creatingFolder,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                            ) { Text("返回上级") }
                        }
                        TextButton(
                            onClick = {
                                newFolderVisible = !newFolderVisible
                                newFolderName = ""
                                folderError = null
                            },
                            enabled = !submitting && !creatingFolder,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
                        ) { Text(if (newFolderVisible) "收起新建" else "新建文件夹") }
                    }
                    if (newFolderVisible) {
                        OutlinedTextField(
                            value = newFolderName,
                            onValueChange = {
                                newFolderName = it
                                folderError = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !creatingFolder && !submitting,
                            placeholder = { Text("新文件夹名称", style = MaterialTheme.typography.bodySmall) },
                            textStyle = MaterialTheme.typography.bodyMedium
                        )
                        if (!folderError.isNullOrBlank()) {
                            Text(
                                folderError ?: "",
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = {
                                    newFolderVisible = false
                                    newFolderName = ""
                                    folderError = null
                                },
                                enabled = !creatingFolder
                            ) { Text("取消") }
                            Button(
                                enabled = !creatingFolder && !submitting && newFolderName.isNotBlank(),
                                onClick = {
                                    val name = newFolderName.trim()
                                    creatingFolder = true
                                    folderError = null
                                    viewModel.createDirectoryAt(targetRoot, targetPath, name) { result ->
                                        creatingFolder = false
                                        result.onSuccess {
                                            newFolderVisible = false
                                            newFolderName = ""
                                            folderError = null
                                            targetPath = if (targetPath.isBlank()) name else "$targetPath/$name"
                                            error = null
                                        }.onFailure { folderError = it.message ?: "创建文件夹失败" }
                                    }
                                }
                            ) { Text(if (creatingFolder) "创建中…" else "创建") }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 140.dp, max = 240.dp)
                    ) {
                        when {
                            loadingDirs -> Box(
                                modifier = Modifier.fillMaxWidth().height(140.dp),
                                contentAlignment = Alignment.Center
                            ) { CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp) }
                            dirs.isEmpty() -> Box(
                                modifier = Modifier.fillMaxWidth().height(140.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "该目录下没有子目录，可直接$verb 到这里",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            else -> LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                items(dirs, key = { "${it.root}|${it.path}" }) { dir ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !submitting) {
                                                targetPath = dir.path
                                                error = null
                                                newFolderVisible = false
                                                folderError = null
                                            }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            dir.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (!error.isNullOrBlank()) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !submitting && !loadingDirs && targetRoot.isNotBlank(),
                onClick = {
                    submitting = true
                    error = null
                    val callback: (Result<FileOperationResponse>) -> Unit = { result ->
                        submitting = false
                        result.onSuccess { onFinished(it) }
                            .onFailure { error = it.message ?: "$verb 失败" }
                    }
                    if (mode == TransferMode.MOVE) {
                        viewModel.moveEntries(entries, targetRoot, targetPath, callback)
                    } else {
                        viewModel.copyEntries(entries, targetRoot, targetPath, callback)
                    }
                }
            ) {
                if (submitting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text("$verb 到这里")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !submitting) { Text("取消") }
        }
    )
}

@Composable
fun FavoritesDialog(
    favorites: List<FavoriteItem>,
    onOpen: (FavoriteItem) -> Unit,
    onRemove: (FavoriteItem) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("我的收藏") },
        text = {
            if (favorites.isEmpty()) {
                Text(
                    "还没有收藏任何文件或目录。\n在条目的「更多操作」菜单中选择「收藏」即可添加到此处。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(favorites, key = { "${it.root}|${it.path}" }) { item ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(item) }
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            if (item.directory) Icons.Default.Folder else Icons.Default.Star,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            item.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        "${item.root} / ${item.path}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = { onRemove(item) }) {
                                    Icon(
                                        Icons.Default.StarBorder,
                                        contentDescription = "取消收藏",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
fun ShareDialog(
    viewModel: AppViewModel,
    entry: FileEntry?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var shares by remember { mutableStateOf<List<ShareItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var ttlSeconds by remember { mutableStateOf<Long?>(7L * 24 * 3600) }
    var password by remember { mutableStateOf("") }
    val ttlOptions = listOf(
        "默认有效期" to null,
        "1 天" to 24L * 3600,
        "7 天" to 7L * 24 * 3600,
        "30 天" to 30L * 24 * 3600
    )

    fun refresh() {
        loading = true
        viewModel.loadShareList { result ->
            loading = false
            result.onSuccess { shares = it }.onFailure { error = it.message ?: "读取分享列表失败" }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    val copyUrl: (String) -> Unit = { url ->
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        manager?.setPrimaryClip(ClipData.newPlainText("share-link", url))
        Toast.makeText(context, "已复制分享链接", Toast.LENGTH_SHORT).show()
    }

    AlertDialog(
        onDismissRequest = { if (!creating) onDismiss() },
        title = { Text("分享链接") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (entry != null) {
                    Text(
                        "创建分享：${entry.name}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ttlOptions.forEach { (label, seconds) ->
                            FilterChip(
                                selected = ttlSeconds == seconds,
                                onClick = { ttlSeconds = seconds },
                                enabled = !creating,
                                label = { Text(label, maxLines = 1) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = password,
                        onValueChange = {
                            password = it
                            error = null
                        },
                        label = { Text("提取密码（可选）") },
                        placeholder = { Text("留空无需密码；4-64 位") },
                        singleLine = true,
                        enabled = !creating,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        enabled = !creating,
                        onClick = {
                            val chosen = password
                            if (chosen.isNotEmpty() && chosen.length !in 4..64) {
                                error = "提取密码长度需为 4-64 位，留空则无需密码"
                                return@Button
                            }
                            creating = true
                            error = null
                            viewModel.createShareLink(entry, ttlSeconds, chosen) { result ->
                                creating = false
                                result.onSuccess { created ->
                                    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    manager?.setPrimaryClip(ClipData.newPlainText("share-link", created.url))
                                    val tip = if (created.passwordProtected) {
                                        "已创建并复制链接，提取密码：$chosen"
                                    } else {
                                        "已创建并复制链接"
                                    }
                                    Toast.makeText(context, tip, Toast.LENGTH_LONG).show()
                                    password = ""
                                    refresh()
                                }.onFailure { error = it.message ?: "创建分享失败" }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (creating) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("创建并复制链接")
                    }
                } else {
                    Text(
                        "管理已创建的分享链接",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
                if (!error.isNullOrBlank()) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                when {
                    loading -> Box(
                        modifier = Modifier.fillMaxWidth().height(80.dp),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp) }
                    shares.isEmpty() -> Text(
                        "暂无分享链接",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(shares, key = { it.code }) { share ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        share.fileName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        share.url,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val expireText = (if (share.passwordProtected) "密码保护 · " else "") + when {
                                        share.expired -> "已过期"
                                        share.expireAt != null -> "有效期至 ${formatModifiedTime(share.expireAt)}"
                                        else -> "长期有效"
                                    } + " · ${formatSize(share.size)}"
                                    Text(
                                        expireText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End
                                    ) {
                                        TextButton(onClick = { copyUrl(share.url) }) { Text("复制") }
                                        TextButton(onClick = {
                                            viewModel.revokeShareLink(share.code) { result ->
                                                result.onSuccess { refresh() }
                                                    .onFailure { error = it.message ?: "撤销失败" }
                                            }
                                        }) { Text("撤销", color = MaterialTheme.colorScheme.error) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !creating) { Text("关闭") }
        }
    )
}

@Composable
fun TrashDialog(
    viewModel: AppViewModel,
    onDismiss: () -> Unit
) {
    var items by remember { mutableStateOf<List<TrashItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var emptying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        loading = true
        viewModel.loadTrashList { result ->
            loading = false
            result.onSuccess { items = it }.onFailure { error = it.message ?: "读取回收站失败" }
        }
    }

    LaunchedEffect(Unit) { refresh() }

    AlertDialog(
        onDismissRequest = { if (busyId == null && !emptying) onDismiss() },
        title = { Text("回收站") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "删除的文件会先移入回收站，到期后自动清理；可还原到原位置或永久删除。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!error.isNullOrBlank()) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                when {
                    loading -> Box(
                        modifier = Modifier.fillMaxWidth().height(100.dp),
                        contentAlignment = Alignment.Center
                    ) { CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp) }
                    items.isEmpty() -> Text(
                        "回收站是空的",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 320.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(items, key = { it.id }) { item ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            item.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "${item.root} / ${item.originalPath}" +
                                                if (item.directory) "" else " · ${formatSize(item.size)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            "删除于 ${formatModifiedTime(item.deletedAt)}" +
                                                if (item.expiresAt != null) " · 过期 ${formatModifiedTime(item.expiresAt)}" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.End
                                        ) {
                                            TextButton(
                                                enabled = busyId == null,
                                                onClick = {
                                                    busyId = item.id
                                                    error = null
                                                    viewModel.restoreTrashItem(item.id) { result ->
                                                        busyId = null
                                                        result.onFailure { error = it.message ?: "还原失败" }
                                                        refresh()
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    Icons.Default.RestoreFromTrash,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text("还原")
                                            }
                                            TextButton(
                                                enabled = busyId == null,
                                                onClick = {
                                                    busyId = item.id
                                                    error = null
                                                    viewModel.purgeTrashItem(item.id) { result ->
                                                        busyId = null
                                                        result.onFailure { error = it.message ?: "永久删除失败" }
                                                        refresh()
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    Icons.Default.Delete,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text("永久删除", color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        TextButton(
                            enabled = !emptying && busyId == null,
                            onClick = {
                                emptying = true
                                error = null
                                viewModel.emptyTrashForRoots(items.map { it.root }) { result ->
                                    emptying = false
                                    result.onFailure { error = it.message ?: "清空失败" }
                                    refresh()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (emptying) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text("清空回收站（不可恢复）", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = busyId == null && !emptying) { Text("关闭") }
        }
    )
}

@Composable
fun UpdateDialog(
    viewModel: AppViewModel,
    state: UpdateState,
    currentVersion: String,
    onDismiss: () -> Unit
) {
    val info = state.info
    AlertDialog(
        onDismissRequest = { if (!state.downloading) onDismiss() },
        title = { Text("检查更新") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    state.checking -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("正在检查更新…")
                    }
                    state.error != null && info == null -> Column {
                        Text(
                            "检查更新失败：${state.error}",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text("当前版本：v$currentVersion", style = MaterialTheme.typography.bodySmall)
                    }
                    info == null -> Text("服务端暂未发布安卓客户端更新。\n当前版本：v$currentVersion")
                    !state.hasUpdate -> Text(
                        "当前已是最新版本（v$currentVersion）。" +
                            if (info.versionName.isNotBlank()) "\n服务端最新版本：v${info.versionName}" else ""
                    )
                    else -> {
                        Text(
                            "发现新版本 v${info.versionName}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "当前版本 v$currentVersion · 安装包 ${formatSize(info.size)}" +
                                if (info.publishedAt != null) " · 发布于 ${formatModifiedTime(info.publishedAt)}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (info.notes.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    info.notes,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        if (state.downloading) {
                            val progress = if (state.totalBytes > 0) {
                                (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else 0f
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                "正在下载 ${formatSize(state.downloadedBytes)} / ${formatSize(state.totalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (state.installError != null) {
                            Text(
                                state.installError,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        if (state.error != null) {
                            Text(
                                state.error,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                state.checking -> Unit
                state.downloading -> Button(onClick = { viewModel.cancelUpdateDownload() }) { Text("取消下载") }
                state.error != null && info == null -> Button(onClick = { viewModel.checkForUpdate(manual = true) }) { Text("重试") }
                info != null && state.hasUpdate && state.downloading -> Button(onClick = { viewModel.cancelUpdateDownload() }) { Text("取消下载") }
                info != null && state.hasUpdate && state.apkPath != null -> Button(
                    onClick = { viewModel.installUpdate() }
                ) { Text("安装更新") }
                info != null && state.hasUpdate && state.error != null -> Button(
                    onClick = { viewModel.downloadUpdate() }
                ) { Text("重新下载") }
                info != null && state.hasUpdate -> Button(
                    onClick = { viewModel.downloadUpdate() }
                ) { Text("下载更新") }
                else -> Button(onClick = onDismiss) { Text("知道了") }
            }
        },
        dismissButton = {
            if (!state.checking && !(info != null && state.hasUpdate && state.apkPath == null)) {
                TextButton(onClick = onDismiss, enabled = !state.downloading) { Text("关闭") }
            } else if (info != null && state.hasUpdate && state.apkPath == null && !state.downloading) {
                TextButton(onClick = onDismiss) { Text("稍后") }
            }
        }
    )
}
