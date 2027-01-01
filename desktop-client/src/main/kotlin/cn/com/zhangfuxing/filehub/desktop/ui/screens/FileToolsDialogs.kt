package cn.com.zhangfuxing.filehub.desktop.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.com.zhangfuxing.filehub.desktop.app.AppState
import cn.com.zhangfuxing.filehub.desktop.app.BrowserState
import cn.com.zhangfuxing.filehub.desktop.app.TextPreviewData
import cn.com.zhangfuxing.filehub.desktop.data.FavoriteItem
import cn.com.zhangfuxing.filehub.desktop.data.ExtractTaskView
import cn.com.zhangfuxing.filehub.desktop.data.FileEntry
import cn.com.zhangfuxing.filehub.desktop.data.ShareItem
import cn.com.zhangfuxing.filehub.desktop.data.TrashItem
import cn.com.zhangfuxing.filehub.desktop.ui.components.FlatChip
import cn.com.zhangfuxing.filehub.desktop.ui.components.ModalOverlay
import cn.com.zhangfuxing.filehub.desktop.ui.components.TextPromptDialog
import cn.com.zhangfuxing.filehub.desktop.util.formatModifiedTime
import cn.com.zhangfuxing.filehub.desktop.util.formatSize
import cn.com.zhangfuxing.filehub.desktop.util.isArchive
import cn.com.zhangfuxing.filehub.desktop.util.isDirectory
import cn.com.zhangfuxing.filehub.desktop.util.parentPath
import kotlinx.coroutines.launch
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

enum class EntryAction { RENAME, MOVE, COPY, FAVORITE, SHARE, EXTRACT, DOWNLOAD, DELETE }

enum class DesktopTransferMode { MOVE, COPY }

@Composable
fun DesktopEntryMenu(
    entry: FileEntry,
    expanded: Boolean,
    canWrite: Boolean,
    canDelete: Boolean,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onAction: (EntryAction) -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (!entry.isDirectory()) {
            DropdownMenuItem(
                text = { Text("下载到本地") },
                leadingIcon = { Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onAction(EntryAction.DOWNLOAD)
                }
            )
            DropdownMenuItem(
                text = { Text("分享") },
                leadingIcon = { Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onAction(EntryAction.SHARE)
                }
            )
            if (canWrite && entry.isArchive()) {
                DropdownMenuItem(
                    text = { Text("解压到同名文件夹") },
                    leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        onDismiss()
                        onAction(EntryAction.EXTRACT)
                    }
                )
            }
        }
        if (canWrite) {
            DropdownMenuItem(
                text = { Text("重命名") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onDismiss()
                    onAction(EntryAction.RENAME)
                }
            )
            DropdownMenuItem(
                text = { Text("移动到…") },
                leadingIcon = {
                    Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                onClick = {
                    onDismiss()
                    onAction(EntryAction.MOVE)
                }
            )
        }
        DropdownMenuItem(
            text = { Text("复制到…") },
            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
            onClick = {
                onDismiss()
                onAction(EntryAction.COPY)
            }
        )
        if (entry.path.isNotBlank()) {
            DropdownMenuItem(
                text = { Text(if (isFavorite) "取消收藏" else "收藏") },
                leadingIcon = {
                    Icon(
                        if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                },
                onClick = {
                    onDismiss()
                    onAction(EntryAction.FAVORITE)
                }
            )
        }
        if (canDelete) {
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("删除", color = MaterialTheme.colorScheme.error) },
                leadingIcon = {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                },
                onClick = {
                    onDismiss()
                    onAction(EntryAction.DELETE)
                }
            )
        }
    }
}

@Composable
fun RenameEntryDialog(state: AppState, entry: FileEntry, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    TextPromptDialog(
        title = if (entry.isDirectory()) "重命名文件夹" else "重命名文件",
        label = "新名称",
        initial = entry.name,
        confirmText = "保存",
        busy = busy,
        error = error,
        onConfirm = { name ->
            if (busy) return@TextPromptDialog
            busy = true
            error = null
            scope.launch {
                val result = state.renameEntry(entry, name)
                busy = false
                result.onSuccess { onDismiss() }
                    .onFailure { error = it.message ?: "重命名失败" }
            }
        },
        onDismiss = { if (!busy) onDismiss() }
    )
}

@Composable
fun ExtractArchiveDialog(state: AppState, entry: FileEntry, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var task by remember { mutableStateOf<ExtractTaskView?>(null) }
    ModalOverlay(onDismiss = { if (!busy) onDismiss() }) {
        Card(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .padding(20.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("解压压缩包", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "将解压到同目录下的同名文件夹（已存在时自动追加序号），原压缩包保留。rar/7z 与加密压缩包需要服务端安装 7-Zip。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "压缩包：${entry.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("解压密码（无密码留空）") },
                    singleLine = true,
                    enabled = !busy,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (busy) {
                    val view = task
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
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                ) {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
                    Button(
                        onClick = {
                            if (busy) return@Button
                            busy = true
                            error = null
                            task = null
                            scope.launch {
                                val result = state.extractArchive(entry, password) { view -> task = view }
                                busy = false
                                result.onSuccess { onDismiss() }
                                    .onFailure { error = it.message ?: "解压失败" }
                            }
                        },
                        enabled = !busy
                    ) {
                        Text(if (busy) "解压中…" else "开始解压")
                    }
                }
            }
        }
    }
}

@Composable
fun MoveCopyDialog(
    state: AppState,
    entries: List<FileEntry>,
    mode: DesktopTransferMode,
    onDismiss: () -> Unit,
    onDone: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val browser by state.browser.collectAsState()
    val auth by state.auth.collectAsState()
    val writableRoots = remember(browser.roots, auth.enabled) {
        if (!auth.enabled) browser.roots else browser.roots.filter { it.permissions.contains("WRITE") }
    }
    var targetRoot by remember { mutableStateOf("") }
    var targetPath by remember { mutableStateOf("") }
    var dirs by remember { mutableStateOf<List<FileEntry>>(emptyList()) }
    var loadingDirs by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var newFolderVisible by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var creatingFolder by remember { mutableStateOf(false) }
    var folderError by remember { mutableStateOf<String?>(null) }
    val verb = if (mode == DesktopTransferMode.MOVE) "移动" else "复制"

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
        val result = state.listDirectories(targetRoot, targetPath)
        loadingDirs = false
        result.onSuccess {
            dirs = it
            error = null
        }.onFailure {
            dirs = emptyList()
            error = it.message ?: "读取目录失败"
        }
    }

    ModalOverlay(onDismiss = { if (!busy) onDismiss() }) {
        Card(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxWidth(0.9f)
                .padding(20.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    if (mode == DesktopTransferMode.MOVE) "移动到…" else "复制到…",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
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
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        writableRoots.forEach { root ->
                            FlatChip(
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
                                label = root.name,
                                enabled = !busy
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
                                enabled = !busy && !creatingFolder,
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) { Text("返回上级") }
                        }
                        TextButton(
                            onClick = {
                                newFolderVisible = !newFolderVisible
                                newFolderName = ""
                                folderError = null
                            },
                            enabled = !busy && !creatingFolder,
                            contentPadding = PaddingValues(horizontal = 8.dp)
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
                            enabled = !creatingFolder && !busy,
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
                                enabled = !creatingFolder && !busy && newFolderName.isNotBlank(),
                                onClick = {
                                    val name = newFolderName.trim()
                                    creatingFolder = true
                                    folderError = null
                                    scope.launch {
                                        val result = state.createDirectoryAt(targetRoot, targetPath, name)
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
                    Card(
                        modifier = Modifier.fillMaxWidth().height(240.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                    ) {
                        when {
                            loadingDirs -> Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                            dirs.isEmpty() -> Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) {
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
                                            .clickable(enabled = !busy) {
                                                targetPath = dir.path
                                                error = null
                                                newFolderVisible = false
                                                folderError = null
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.Folder,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(dir.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
                if (!error.isNullOrBlank()) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                ) {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
                    Button(
                        enabled = !busy && !loadingDirs && targetRoot.isNotBlank(),
                        onClick = {
                            busy = true
                            error = null
                            scope.launch {
                                val result = if (mode == DesktopTransferMode.MOVE) {
                                    state.moveEntries(entries, targetRoot, targetPath)
                                } else {
                                    state.copyEntries(entries, targetRoot, targetPath)
                                }
                                busy = false
                                result.onSuccess { onDone() }
                                    .onFailure { error = it.message ?: "$verb 失败" }
                            }
                        }
                    ) {
                        if (busy) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("$verb 到这里")
                    }
                }
            }
        }
    }
}

private fun copyTextToClipboard(text: String) {
    runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
    }
}

@Composable
fun ToolsCenterDialog(
    state: AppState,
    initialTab: Int,
    shareEntry: FileEntry?,
    onDismiss: () -> Unit
) {
    var tab by remember { mutableStateOf(initialTab) }
    val favorites by state.favorites.collectAsState()
    val updateState by state.updateState.collectAsState()
    val tabs = listOf("我的收藏", "回收站", "分享管理", "检查更新")

    LaunchedEffect(tab) {
        when (tab) {
            0 -> state.loadFavorites()
            1 -> Unit
            3 -> {
                val current = state.updateState.value
                if (!current.downloading && current.installerPath == null) {
                    state.checkForUpdate(manual = true)
                }
            }
        }
    }

    ModalOverlay(onDismiss = onDismiss) {
        Card(
            modifier = Modifier
                .widthIn(max = 760.dp)
                .fillMaxWidth(0.92f)
                .padding(20.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "文件工具",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tabs.forEachIndexed { index, label ->
                        FlatChip(
                            selected = tab == index,
                            onClick = { tab = index },
                            label = if (index == 3 && updateState.hasUpdate) "$label ●" else label
                        )
                    }
                }
                HorizontalDivider()
                Box(modifier = Modifier.fillMaxWidth().height(440.dp)) {
                    when (tab) {
                        0 -> FavoritesTab(state, favorites)
                        1 -> TrashTab(state)
                        2 -> SharesTab(state, shareEntry)
                        else -> UpdateTab(state)
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoritesTab(state: AppState, favorites: List<FavoriteItem>) {
    val scope = rememberCoroutineScope()
    if (favorites.isEmpty()) {
        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
            Text(
                "还没有收藏任何文件或目录。\n在条目的「更多操作」菜单中选择「收藏」即可添加到此处。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(favorites, key = { "${it.root}|${it.path}" }) { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        state.openFavorite(item)
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    if (item.directory) Icons.Default.Folder else Icons.Default.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(item.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${item.root} / ${item.path}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TextButton(onClick = {
                    scope.launch { state.removeFavoriteItem(item) }
                }) { Text("取消收藏") }
            }
        }
    }
}

@Composable
private fun TrashTab(state: AppState) {
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<TrashItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        loading = true
        scope.launch {
            val result = state.loadTrashList()
            loading = false
            result.onSuccess { items = it }.onFailure { error = it.message ?: "读取回收站失败" }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "删除的文件会先移入回收站，到期后自动清理；可还原到原位置或永久删除。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!error.isNullOrBlank()) {
            Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        when {
            loading -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            }
            items.isEmpty() -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                Text("回收站是空的", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(items, key = { it.id }) { item ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${item.root} / ${item.originalPath}" + if (item.directory) "" else " · ${formatSize(item.size)}",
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
                            }
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    error = null
                                    scope.launch {
                                        val result = state.restoreTrashItem(item.id)
                                        busy = false
                                        result.onFailure { error = it.message ?: "还原失败" }
                                        refresh()
                                    }
                                }
                            ) { Text("还原") }
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    error = null
                                    scope.launch {
                                        val result = state.purgeTrashItem(item.id)
                                        busy = false
                                        result.onFailure { error = it.message ?: "永久删除失败" }
                                        refresh()
                                    }
                                }
                            ) { Text("永久删除", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            val result = state.emptyTrashForRoots(items.map { it.root })
                            busy = false
                            result.onFailure { error = it.message ?: "清空失败" }
                            refresh()
                        }
                    }
                ) { Text("清空回收站（不可恢复）", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun SharesTab(state: AppState, shareEntry: FileEntry?) {
    val scope = rememberCoroutineScope()
    var shares by remember { mutableStateOf<List<ShareItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var creating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var copiedCode by remember { mutableStateOf<String?>(null) }
    var password by remember { mutableStateOf("") }
    var createdNotice by remember { mutableStateOf<String?>(null) }
    var ttlSeconds by remember { mutableStateOf<Long?>(7L * 24 * 3600) }
    val ttlOptions = listOf<Pair<String, Long?>>(
        "默认有效期" to null,
        "1 天" to 24L * 3600,
        "7 天" to 7L * 24 * 3600,
        "30 天" to 30L * 24 * 3600
    )

    fun refresh() {
        loading = true
        scope.launch {
            val result = state.loadShareList()
            loading = false
            result.onSuccess { shares = it }.onFailure { error = it.message ?: "读取分享列表失败" }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (shareEntry != null) {
            Text(
                "创建分享：${shareEntry.name}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ttlOptions.forEach { (label, seconds) ->
                    FlatChip(
                        selected = ttlSeconds == seconds,
                        onClick = { ttlSeconds = seconds },
                        label = label,
                        enabled = !creating
                    )
                }
            }
            OutlinedTextField(
                value = password,
                onValueChange = {
                    password = it
                    error = null
                    createdNotice = null
                },
                label = { Text("提取密码（可选）") },
                placeholder = { Text("留空无需密码；4-64 位") },
                singleLine = true,
                enabled = !creating,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Button(
            enabled = !creating && shareEntry != null,
            onClick = {
                val entry = shareEntry ?: return@Button
                val chosen = password
                if (chosen.isNotEmpty() && chosen.length !in 4..64) {
                    error = "提取密码长度需为 4-64 位，留空则无需密码"
                    return@Button
                }
                creating = true
                error = null
                createdNotice = null
                scope.launch {
                    val result = state.createShareLink(entry, ttlSeconds, chosen)
                    creating = false
                    result.onSuccess { created ->
                        copyTextToClipboard(created.url)
                        copiedCode = created.code
                        createdNotice = if (created.passwordProtected) {
                            "已创建并复制链接，提取密码：$chosen"
                        } else {
                            "已创建并复制链接"
                        }
                        password = ""
                        refresh()
                    }.onFailure { error = it.message ?: "创建分享失败" }
                }
            }
        ) {
            if (creating) {
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(if (shareEntry != null) "创建并复制链接" else "请从文件菜单选择「分享」以创建链接")
        }
        if (!error.isNullOrBlank()) {
            Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (createdNotice != null) {
            Text(createdNotice ?: "", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
        if (loading) {
            Box(Modifier.fillMaxWidth().height(140.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        } else if (shares.isEmpty()) {
            Text("暂无分享链接", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(shares, key = { it.code }) { share ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(share.fileName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        SelectionContainer {
                            Text(
                                share.url,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        val expireText = (if (share.passwordProtected) "密码保护 · " else "") + when {
                            share.expired -> "已过期"
                            share.expireAt != null -> "有效期至 ${formatModifiedTime(share.expireAt)}"
                            else -> "长期有效"
                        } + " · ${formatSize(share.size)}"
                        Text(expireText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (copiedCode == share.code) {
                                Text(
                                    "已复制",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(end = 6.dp)
                                )
                            }
                            TextButton(onClick = {
                                copyTextToClipboard(share.url)
                                copiedCode = share.code
                            }) { Text("复制") }
                            TextButton(onClick = {
                                scope.launch {
                                    val result = state.revokeShareLink(share.code)
                                    result.onFailure { error = it.message ?: "撤销失败" }
                                    refresh()
                                }
                            }) { Text("撤销", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UpdateTab(state: AppState) {
    val updateState by state.updateState.collectAsState()
    val info = updateState.info
    val current = state.currentVersionName()
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("当前版本 v$current", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { state.checkForUpdate(manual = true) }, enabled = !updateState.checking && !updateState.downloading) {
                if (updateState.checking) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text("检查更新")
            }
        }
        when {
            updateState.checking -> Text("正在检查更新…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            updateState.error != null && info == null -> Text("检查更新失败：${updateState.error}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            info == null -> Text("服务端暂未发布桌面客户端更新。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            !updateState.hasUpdate -> Text(
                "当前已是最新版本（v$current）。" + if (info.versionName.isNotBlank()) "服务端最新版本：v${info.versionName}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            else -> {
                Text("发现新版本 v${info.versionName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "当前版本 v$current · 安装包 ${formatSize(info.size)}" +
                        if (info.publishedAt != null) " · 发布于 ${formatModifiedTime(info.publishedAt)}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (info.notes.isNotBlank()) {
                    Text(info.notes, style = MaterialTheme.typography.bodySmall)
                }
                if (updateState.downloading) {
                    val progress = if (updateState.totalBytes > 0) {
                        (updateState.downloadedBytes.toFloat() / updateState.totalBytes.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(6.dp))
                    Text(
                        "正在下载 ${formatSize(updateState.downloadedBytes)} / ${formatSize(updateState.totalBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (updateState.error != null) {
                    Text(updateState.error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (updateState.installError != null) {
                    Text(updateState.installError ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    when {
                        updateState.downloading -> Button(onClick = { state.cancelUpdateDownload() }) { Text("取消下载") }
                        updateState.installerPath != null -> Button(onClick = { state.installUpdate() }) { Text("运行安装程序") }
                        else -> Button(onClick = { state.downloadUpdate() }) { Text(if (updateState.error != null) "重新下载" else "下载更新") }
                    }
                    if (updateState.installerPath != null) {
                        TextButton(onClick = { state.downloadUpdate() }) { Text("重新下载") }
                    }
                }
            }
        }
    }
}

@Composable
fun TextPreviewDialog(state: AppState, entry: FileEntry, onDismiss: () -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var data by remember { mutableStateOf<TextPreviewData?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }

    LaunchedEffect(entry.root, entry.path, reloadKey) {
        loading = true
        error = null
        val result = state.loadTextContent(entry)
        loading = false
        result.onSuccess { data = it }.onFailure { error = it.message ?: "读取失败" }
    }

    ModalOverlay(onDismiss = onDismiss) {
        Card(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxWidth(0.92f)
                .padding(20.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val subtitle = buildString {
                            append("文本预览 · ")
                            append(formatSize(data?.totalBytes ?: entry.size))
                            if (data?.truncated == true) append(" · 仅显示前 512 KB")
                        }
                        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
                HorizontalDivider()
                Box(modifier = Modifier.fillMaxWidth().height(460.dp)) {
                    when {
                        loading -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), strokeWidth = 2.dp)
                        error != null -> Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { reloadKey += 1 }) { Text("重试") }
                        }
                        else -> Box(
                            modifier = Modifier.fillMaxWidth().height(460.dp).verticalScroll(rememberScrollState())
                        ) {
                            SelectionContainer {
                                Text(
                                    data?.text?.takeIf { it.isNotEmpty() } ?: "（空文件）",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 13.sp,
                                    lineHeight = 20.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
