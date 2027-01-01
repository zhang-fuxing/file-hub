package cn.com.zhangfuxing.filehub.desktop.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.desktop.app.AppState
import cn.com.zhangfuxing.filehub.desktop.app.BrowserState
import cn.com.zhangfuxing.filehub.desktop.data.BatchDeleteResponse
import cn.com.zhangfuxing.filehub.desktop.data.BrowserViewMode
import cn.com.zhangfuxing.filehub.desktop.data.DownloadStatus
import cn.com.zhangfuxing.filehub.desktop.data.FileEntry
import cn.com.zhangfuxing.filehub.desktop.data.ThumbnailInfo
import cn.com.zhangfuxing.filehub.desktop.data.UploadStatus
import cn.com.zhangfuxing.filehub.desktop.ui.components.ConfirmDialog
import cn.com.zhangfuxing.filehub.desktop.ui.components.FileThumbnail
import cn.com.zhangfuxing.filehub.desktop.ui.components.FlatChip
import cn.com.zhangfuxing.filehub.desktop.ui.components.ModalOverlay
import cn.com.zhangfuxing.filehub.desktop.ui.components.RemoteImage
import cn.com.zhangfuxing.filehub.desktop.ui.components.TextPromptDialog
import cn.com.zhangfuxing.filehub.desktop.util.AppVersion
import cn.com.zhangfuxing.filehub.desktop.util.FILE_TYPE_FILTER_OPTIONS
import cn.com.zhangfuxing.filehub.desktop.util.fileTypeChipLabel
import cn.com.zhangfuxing.filehub.desktop.util.fileTypeLabel
import cn.com.zhangfuxing.filehub.desktop.util.formatModifiedTime
import cn.com.zhangfuxing.filehub.desktop.util.formatSize
import cn.com.zhangfuxing.filehub.desktop.util.isAudio
import cn.com.zhangfuxing.filehub.desktop.util.isDirectory
import cn.com.zhangfuxing.filehub.desktop.util.isExternalDocument
import cn.com.zhangfuxing.filehub.desktop.util.isImage
import cn.com.zhangfuxing.filehub.desktop.util.isTextPreviewable
import cn.com.zhangfuxing.filehub.desktop.util.isVideo
import cn.com.zhangfuxing.filehub.desktop.util.pathSegments
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.util.Locale
import javax.swing.JFileChooser

@Composable
fun BrowserScreen(
    state: AppState,
    onOpenSettings: () -> Unit,
    onOpenRoots: () -> Unit,
    onOpenAppearance: () -> Unit
) {
    val browser by state.browser.collectAsState()
    val auth by state.auth.collectAsState()
    val isAdmin = !auth.enabled || auth.user?.role == "ADMIN"
    val canWriteCurrent = browser.selectedRoot != null &&
        rootAllows(browser.roots, auth.enabled, browser.selectedRoot, "WRITE")
    val baseUrl by state.baseUrl.collectAsState()
    val serverInfo by state.serverInfo.collectAsState()
    val uploads by state.uploadTasks.collectAsState()
    val downloads by state.downloadTasks.collectAsState()
    val viewMode by state.browserViewMode.collectAsState()
    val scope = rememberCoroutineScope()

    var searchDraft by remember { mutableStateOf("") }
    LaunchedEffect(browser.selectedRoot, browser.path, browser.keyword) {
        searchDraft = browser.keyword
    }

    var showNewFolder by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<FileEntry?>(null) }
    var deleteRecursive by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf(setOf<String>()) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var coverTarget by remember { mutableStateOf<FileEntry?>(null) }
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var extractTarget by remember { mutableStateOf<FileEntry?>(null) }
    var moveCopyRequest by remember { mutableStateOf<Pair<DesktopTransferMode, List<FileEntry>>?>(null) }
    var toolsTab by remember { mutableStateOf<Int?>(null) }
    var shareEntry by remember { mutableStateOf<FileEntry?>(null) }
    var textPreviewTarget by remember { mutableStateOf<FileEntry?>(null) }
    var lastUploadDir by remember { mutableStateOf<String?>(null) }
    val favorites by state.favorites.collectAsState()
    val favoriteKeys = remember(favorites) { favorites.map { "${it.root}\u0000${it.path}" }.toSet() }

    val listState: LazyListState = rememberLazyListState()
    val gridState: LazyGridState = rememberLazyGridState()

    val isVirtualRoot = browser.selectedRoot == null && browser.keyword.isBlank()
    val crossRootSearch = browser.keyword.isNotBlank() &&
        (browser.selectedRoot == null || browser.scope == "all")
    val canSelectEntry: (FileEntry) -> Boolean = { entry ->
        browser.selectedRoot != null && entry.root == browser.selectedRoot &&
            rootAllows(browser.roots, auth.enabled, entry.root, "DELETE")
    }
    val selectableEntries = browser.entries.filter(canSelectEntry)
    val selectedEntries = browser.entries.filter { canSelectEntry(it) && desktopSelectionKey(it) in selectedKeys }

    // 切换目录、搜索或排序时退出多选；仅保留当前列表中仍可删除的已选项
    LaunchedEffect(browser.selectedRoot, browser.path, browser.keyword, browser.scope, browser.sort, browser.order) {
        selectionMode = false
        selectedKeys = emptySet()
    }
    LaunchedEffect(browser.entries) {
        val validKeys = browser.entries
            .filter {
                browser.selectedRoot != null && it.root == browser.selectedRoot &&
                    rootAllows(browser.roots, auth.enabled, it.root, "DELETE")
            }
            .map { desktopSelectionKey(it) }
            .toSet()
        val pruned = selectedKeys.filter { it in validKeys }.toSet()
        if (pruned != selectedKeys) {
            selectedKeys = pruned
        }
    }

    val attentionTransfers = uploads.count {
        it.status == UploadStatus.FAILED || it.status == UploadStatus.CONFLICT
    } + downloads.count { it.status == DownloadStatus.FAILED }
    val activeTransfers = uploads.count {
        it.status == UploadStatus.UPLOADING || it.status == UploadStatus.PENDING || it.status == UploadStatus.PAUSED
    } + downloads.count { it.status == DownloadStatus.DOWNLOADING }

    val pickFiles: () -> Unit = {
        try {
            val dialog = FileDialog(null as Frame?, "选择要上传的文件", FileDialog.LOAD)
            lastUploadDir?.let { dir -> if (File(dir).isDirectory) dialog.directory = dir }
            dialog.isMultipleMode = true
            dialog.isVisible = true
            val chosen = dialog.files?.toList().orEmpty()
            if (chosen.isNotEmpty()) {
                lastUploadDir = dialog.directory
                state.enqueueLocalFiles(chosen)
            }
        } catch (e: Exception) {
            // 忽略文件选择框异常（例如无图形环境）
        }
    }

    val pickFolder: () -> Unit = {
        try {
            val chooser = JFileChooser(lastUploadDir?.let { File(it) })
            chooser.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            chooser.dialogTitle = "选择要上传的文件夹"
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                val dir = chooser.selectedFile
                if (dir != null) {
                    lastUploadDir = dir.parent
                    state.enqueueLocalFolder(dir)
                }
            }
        } catch (e: Exception) {
            // 忽略
        }
    }

    val openEntry: (FileEntry) -> Unit = { entry ->
        when {
            entry.isDirectory() -> state.openDirectory(entry)
            entry.isImage() -> state.openImage(entry)
            entry.isVideo() -> state.openVideo(entry)
            entry.isTextPreviewable() -> textPreviewTarget = entry
            entry.isAudio() || entry.isExternalDocument() -> scope.launch { state.openWithSystemApp(entry) }
            else -> state.downloadFile(entry)
        }
    }
    val requestDelete: (FileEntry) -> Unit = { entry ->
        deleteRecursive = false
        deleteTarget = entry
    }
    val handleEntryAction: (EntryAction, FileEntry) -> Unit = { action, entry ->
        when (action) {
            EntryAction.RENAME -> renameTarget = entry
            EntryAction.MOVE -> moveCopyRequest = DesktopTransferMode.MOVE to listOf(entry)
            EntryAction.COPY -> moveCopyRequest = DesktopTransferMode.COPY to listOf(entry)
            EntryAction.EXTRACT -> extractTarget = entry
            EntryAction.FAVORITE -> scope.launch { state.toggleFavorite(entry) }
            EntryAction.SHARE -> {
                shareEntry = entry
                toolsTab = 2
            }
            EntryAction.DOWNLOAD -> state.downloadFile(entry)
            EntryAction.DELETE -> requestDelete(entry)
        }
    }
    val handleEntryClick: (FileEntry) -> Unit = { entry ->
        if (selectionMode) {
            if (canSelectEntry(entry)) {
                val key = desktopSelectionKey(entry)
                selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
            }
        } else {
            openEntry(entry)
        }
    }

    val submitSearch: () -> Unit = {
        val keyword = searchDraft.trim()
        state.updateKeyword(keyword)
        state.submitSearch()
    }

    Box(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 顶栏
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.widthIn(max = 260.dp)) {
                        Text("文件管理", style = MaterialTheme.typography.titleMedium)
                        Text(
                            baseUrl.trimEnd('/'),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        TextButton(onClick = { state.setShowTransferDialog(true) }) {
                            Icon(Icons.Default.SwapVert, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                buildString {
                                    append("传输")
                                    if (activeTransfers > 0) append(" ($activeTransfers)")
                                    if (attentionTransfers > 0) append("  !$attentionTransfers")
                                },
                                color = if (attentionTransfers > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Button(
                            onClick = pickFiles,
                            enabled = canWriteCurrent,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("上传文件")
                        }
                        OutlinedButton(
                            onClick = pickFolder,
                            enabled = canWriteCurrent,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("上传文件夹")
                        }
                        OutlinedButton(
                            onClick = { showNewFolder = true },
                            enabled = canWriteCurrent,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("新建文件夹")
                        }
                        IconButton(onClick = { state.refreshRootsAndBrowse(true) }) {
                            if (browser.loading || browser.refreshing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = "刷新")
                            }
                        }
                        IconButton(onClick = { shareEntry = null; toolsTab = 0 }) {
                            Icon(Icons.Default.Star, contentDescription = "我的收藏")
                        }
                        IconButton(onClick = { shareEntry = null; toolsTab = 1 }) {
                            Icon(Icons.Default.RestoreFromTrash, contentDescription = "回收站")
                        }
                        IconButton(onClick = { shareEntry = null; toolsTab = 2 }) {
                            Icon(Icons.Default.Share, contentDescription = "分享管理")
                        }
                        IconButton(onClick = { shareEntry = null; toolsTab = 3 }) {
                            Icon(Icons.Default.SystemUpdate, contentDescription = "检查更新")
                        }
                        if (isAdmin) {
                            IconButton(onClick = onOpenRoots) {
                                Icon(Icons.Default.FolderOpen, contentDescription = "共享目录管理")
                            }
                        }
                        if (selectionMode || selectableEntries.isNotEmpty()) {
                            IconButton(onClick = {
                                if (selectionMode) {
                                    selectionMode = false
                                    selectedKeys = emptySet()
                                } else {
                                    selectionMode = true
                                    selectedKeys = emptySet()
                                }
                            }) {
                                Icon(
                                    if (selectionMode) Icons.Default.Close else Icons.Default.CheckCircle,
                                    contentDescription = if (selectionMode) "退出多选" else "多选批量删除"
                                )
                            }
                        }
                        IconButton(onClick = onOpenAppearance) {
                            Icon(Icons.Default.Palette, contentDescription = "外观与背景")
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Default.Settings, contentDescription = "服务器设置")
                        }
                        if (auth.enabled && auth.user != null) {
                            IconButton(onClick = { state.logout() }) {
                                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "退出登录")
                            }
                        }
                    }
                }
            }

            // 面包屑
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                tonalElevation = 1.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BreadcrumbTrail(browser, state)
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        when {
                            browser.total > 0 -> "共 ${browser.total} 项"
                            !browser.loading && browser.initialized -> "0 项"
                            else -> ""
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 搜索 / 范围 / 排序 / 视图
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                tonalElevation = 1.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = searchDraft,
                        onValueChange = { searchDraft = it },
                        modifier = Modifier
                            .width(240.dp)
                            .onPreviewKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown &&
                                    (event.key == Key.Enter || event.key == Key.NumPadEnter)
                                ) {
                                    submitSearch()
                                    true
                                } else {
                                    false
                                }
                            },
                        placeholder = { Text("搜索文件名…") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchDraft.isNotEmpty()) {
                                IconButton(onClick = {
                                    searchDraft = ""
                                    state.clearSearch()
                                }) {
                                    Icon(Icons.Default.Clear, contentDescription = "清除搜索", modifier = Modifier.size(18.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submitSearch() })
                    )
                    TextButton(onClick = submitSearch) { Text("搜索") }

                    if (browser.selectedRoot != null) {
                        val scopes = listOf("directory" to "当前目录", "subtree" to "含子目录", "all" to "全部目录")
                        scopes.forEach { (value, label) ->
                            FlatChip(
                                selected = browser.scope == value,
                                onClick = { state.updateSearchScope(value) },
                                label = label
                            )
                        }
                    } else {
                        Text(
                            "范围：全部共享目录及子目录",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.weight(1f))

                    TypeFilterControl(browser, state)
                    SortControl(browser, state)
                    OutlinedButton(
                        onClick = { state.toggleOrder() },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            if (browser.order == "asc") Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (browser.order == "asc") "升序" else "降序")
                    }
                    ViewModeToggle(viewMode, state)
                }
            }

            if (selectionMode) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f),
                    tonalElevation = 1.dp
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val allSelected = selectableEntries.isNotEmpty() &&
                            selectableEntries.all { desktopSelectionKey(it) in selectedKeys }
                        Checkbox(
                            checked = allSelected,
                            onCheckedChange = {
                                selectedKeys = if (allSelected) {
                                    emptySet()
                                } else {
                                    selectableEntries.map { desktopSelectionKey(it) }.toSet()
                                }
                            },
                            enabled = selectableEntries.isNotEmpty()
                        )
                        Text(
                            "已选 ${selectedEntries.size} / ${selectableEntries.size} 项",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = {
                            selectionMode = false
                            selectedKeys = emptySet()
                        }) { Text("退出多选") }
                        OutlinedButton(
                            onClick = { moveCopyRequest = DesktopTransferMode.MOVE to selectedEntries },
                            enabled = selectedEntries.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("移动到…") }
                        OutlinedButton(
                            onClick = { moveCopyRequest = DesktopTransferMode.COPY to selectedEntries },
                            enabled = selectedEntries.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text("复制到…") }
                        OutlinedButton(
                            onClick = {
                                val targets = selectedEntries
                                if (targets.isNotEmpty()) {
                                    scope.launch { state.archiveEntries(targets) }
                                }
                            },
                            enabled = selectedEntries.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("打包下载")
                        }
                        Button(
                            onClick = { showBatchDelete = true },
                            enabled = selectedEntries.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            )
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("删除所选")
                        }
                    }
                }
            }

            // 文件列表 / 网格
            Surface(
                modifier = Modifier.fillMaxWidth().weight(1f),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                tonalElevation = 1.dp
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        browser.loading && browser.entries.isEmpty() -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(12.dp))
                                Text("正在加载…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        browser.error != null && browser.entries.isEmpty() -> {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    Icons.Default.BrokenImage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(46.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text("加载失败", style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    browser.error ?: "",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(14.dp))
                                Button(onClick = { state.reload() }) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("重试")
                                }
                            }
                        }

                        browser.entries.isEmpty() -> {
                            Column(
                                modifier = Modifier.fillMaxSize().padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    if (browser.keyword.isNotBlank()) Icons.Default.Search else Icons.Default.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(46.dp)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    when {
                                        browser.keyword.isNotBlank() -> "没有找到匹配「${browser.keyword}」的文件"
                                        browser.selectedRoot == null -> "暂无可浏览的共享目录，请先在「共享目录管理」中确认配置"
                                        else -> "这个目录还是空的，可以上传文件或新建文件夹"
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        viewMode == BrowserViewMode.LIST -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                itemsIndexed(
                                    browser.entries,
                                    key = { index, entry -> "${entry.root}|${entry.path}|${entry.name}|$index" }
                                ) { _, entry ->
                                    val isSelected = selectionMode && desktopSelectionKey(entry) in selectedKeys
                                    FileRow(
                                        state = state,
                                        browser = browser,
                                        entry = entry,
                                        isVirtualRoot = isVirtualRoot,
                                        canOperate = !isVirtualRoot,
                                        canDelete = canSelectEntry(entry),
                                        canEditCover = rootAllows(browser.roots, auth.enabled, entry.root, "WRITE"),
                                        selectionMode = selectionMode,
                                        selected = isSelected,
                                        selectable = canSelectEntry(entry),
                                        onOpen = { handleEntryClick(entry) },
                                        onToggleSelect = { handleEntryClick(entry) },
                                        onDownload = { state.downloadFile(entry) },
                                        onDelete = { requestDelete(entry) },
                                        onCover = { coverTarget = entry },
                                        canWrite = rootAllows(browser.roots, auth.enabled, entry.root, "WRITE"),
                                        isFavorite = "${entry.root}\u0000${entry.path}" in favoriteKeys,
                                        onAction = { action -> handleEntryAction(action, entry) }
                                    )
                                }
                                if (browser.hasMore) {
                                    item(key = "load-more") {
                                        LoadMoreRow(browser, state)
                                    }
                                } else if (browser.entries.isNotEmpty()) {
                                    item(key = "all-loaded") { AllLoadedRow(browser) }
                                }
                            }
                        }

                        else -> {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 172.dp),
                                state = gridState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                gridItemsIndexed(
                                    browser.entries,
                                    key = { index, entry -> "${entry.root}|${entry.path}|${entry.name}|$index" }
                                ) { _, entry ->
                                    val isSelected = selectionMode && desktopSelectionKey(entry) in selectedKeys
                                    FileCard(
                                        state = state,
                                        browser = browser,
                                        entry = entry,
                                        isVirtualRoot = isVirtualRoot,
                                        canOperate = !isVirtualRoot,
                                        canDelete = canSelectEntry(entry),
                                        canEditCover = rootAllows(browser.roots, auth.enabled, entry.root, "WRITE"),
                                        selectionMode = selectionMode,
                                        selected = isSelected,
                                        selectable = canSelectEntry(entry),
                                        onOpen = { handleEntryClick(entry) },
                                        onToggleSelect = { handleEntryClick(entry) },
                                        onDownload = { state.downloadFile(entry) },
                                        onDelete = { requestDelete(entry) },
                                        onCover = { coverTarget = entry },
                                        canWrite = rootAllows(browser.roots, auth.enabled, entry.root, "WRITE"),
                                        isFavorite = "${entry.root}\u0000${entry.path}" in favoriteKeys,
                                        onAction = { action -> handleEntryAction(action, entry) }
                                    )
                                }
                                if (browser.hasMore) {
                                    item(key = "grid-load-more", span = { GridItemSpan(maxLineSpan) }) {
                                        LoadMoreRow(browser, state)
                                    }
                                } else if (browser.entries.isNotEmpty()) {
                                    item(key = "grid-all-loaded", span = { GridItemSpan(maxLineSpan) }) {
                                        AllLoadedRow(browser)
                                    }
                                }
                            }
                        }
                    }

                    if (browser.loading && browser.entries.isNotEmpty()) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(3.dp).align(Alignment.TopCenter)
                        )
                    }
                }
            }

            // 底部状态栏
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "FileHub Desktop v${AppVersion.NAME}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        serverInfo?.version?.takeIf { it.isNotBlank() }?.let { "服务端 v$it" } ?: "服务端版本未提供",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (showNewFolder) {
            NewFolderDialog(state = state, onDismiss = { showNewFolder = false })
        }
        deleteTarget?.let { target ->
            DeleteConfirmDialog(
                state = state,
                entry = target,
                recursive = deleteRecursive,
                onRecursiveChange = { deleteRecursive = it },
                onDismiss = { deleteTarget = null }
            )
        }
        if (showBatchDelete) {
            val targets = selectedEntries
            BatchDeleteDialog(
                state = state,
                entries = targets,
                onDismiss = { showBatchDelete = false },
                onDeleted = { response ->
                    val failedPairs = response.failed.map { it.root to it.path }.toSet()
                    val remaining = targets
                        .filter { (it.root to it.path) in failedPairs }
                        .map { desktopSelectionKey(it) }
                        .toSet()
                    selectedKeys = remaining
                    showBatchDelete = false
                    if (remaining.isEmpty()) {
                        selectionMode = false
                    }
                }
            )
        }
        coverTarget?.let { target ->
            VideoCoverDialog(
                state = state,
                entry = target,
                currentThumbUrl = state.thumbnailUrl(target, 480),
                onDismiss = { coverTarget = null }
            )
        }
        renameTarget?.let { target ->
            RenameEntryDialog(state = state, entry = target, onDismiss = { renameTarget = null })
        }
        extractTarget?.let { target ->
            ExtractArchiveDialog(state = state, entry = target, onDismiss = { extractTarget = null })
        }
        moveCopyRequest?.let { (mode, entries) ->
            MoveCopyDialog(
                state = state,
                entries = entries,
                mode = mode,
                onDismiss = { moveCopyRequest = null },
                onDone = {
                    moveCopyRequest = null
                    selectionMode = false
                    selectedKeys = emptySet()
                }
            )
        }
        toolsTab?.let { tab ->
            ToolsCenterDialog(
                state = state,
                initialTab = tab,
                shareEntry = shareEntry,
                onDismiss = {
                    toolsTab = null
                    shareEntry = null
                }
            )
        }
        textPreviewTarget?.let { target ->
            TextPreviewDialog(state = state, entry = target, onDismiss = { textPreviewTarget = null })
        }
    }
}

@Composable
private fun BreadcrumbTrail(browser: BrowserState, state: AppState) {
    val crumbStyle = MaterialTheme.typography.bodyMedium
    val lastColor = MaterialTheme.colorScheme.primary
    val normalColor = MaterialTheme.colorScheme.onSurface
    val separatorColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "根目录",
            style = crumbStyle,
            fontWeight = if (browser.selectedRoot == null) FontWeight.SemiBold else FontWeight.Normal,
            color = if (browser.selectedRoot == null) lastColor else normalColor,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable { state.navigateToVirtualRoot() }
                .padding(horizontal = 6.dp, vertical = 3.dp)
        )
        if (browser.selectedRoot != null) {
            Text(" / ", color = separatorColor, style = crumbStyle)
            Text(
                browser.selectedRoot,
                style = crumbStyle,
                fontWeight = if (browser.path.isEmpty() && browser.keyword.isEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                color = if (browser.path.isEmpty() && browser.keyword.isEmpty()) lastColor else normalColor,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { if (browser.path.isNotEmpty() || browser.keyword.isNotEmpty()) state.navigateTo("") }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            )
            val segments = pathSegments(browser.path)
            segments.forEachIndexed { index, segment ->
                Text(" / ", color = separatorColor, style = crumbStyle)
                val isLast = index == segments.lastIndex && browser.keyword.isEmpty()
                val prefix = segments.take(index + 1).joinToString("/")
                Text(
                    segment,
                    style = crumbStyle,
                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isLast) lastColor else normalColor,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { state.navigateTo(prefix) }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }
        }
        if (browser.keyword.isNotBlank()) {
            Text(" / ", color = separatorColor, style = crumbStyle)
            Text(
                "搜索：${browser.keyword}",
                style = crumbStyle,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
            )
        }
    }
}

@Composable
private fun TypeFilterControl(browser: BrowserState, state: AppState) {
    var expanded by remember { mutableStateOf(false) }
    val label = if (browser.fileType.isBlank()) "全部" else fileTypeChipLabel(browser.fileType)
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text("类型：$label")
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            FILE_TYPE_FILTER_OPTIONS.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        state.updateFileType(value)
                    }
                )
            }
        }
    }
}

@Composable
private fun SortControl(browser: BrowserState, state: AppState) {
    var expanded by remember { mutableStateOf(false) }
    val options = listOf("name" to "名称", "type" to "文件类型", "size" to "大小", "modified" to "修改时间")
    val label = options.firstOrNull { it.first == browser.sort }?.second ?: "名称"
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text("排序：$label")
            Icon(Icons.Default.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        state.updateSort(value)
                    }
                )
            }
        }
    }
}

@Composable
private fun ViewModeToggle(viewMode: BrowserViewMode, state: AppState) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
    ) {
        Row(modifier = Modifier.padding(2.dp), verticalAlignment = Alignment.CenterVertically) {
            ViewModeButton(
                icon = Icons.AutoMirrored.Filled.ViewList,
                description = "列表视图",
                selected = viewMode == BrowserViewMode.LIST,
                onClick = { state.setBrowserViewMode(BrowserViewMode.LIST) }
            )
            ViewModeButton(
                icon = Icons.Default.GridView,
                description = "网格视图",
                selected = viewMode == BrowserViewMode.GRID,
                onClick = { state.setBrowserViewMode(BrowserViewMode.GRID) }
            )
        }
    }
}

@Composable
private fun ViewModeButton(icon: ImageVector, description: String, selected: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(19.dp)
        )
    }
}

private fun thumbnailUrlFor(state: AppState, browser: BrowserState, entry: FileEntry, isVirtualRoot: Boolean): String? {
    return when {
        entry.isDirectory() -> if (!isVirtualRoot && browser.folderThumbnailsEnabled) state.thumbnailUrl(entry, 160) else null
        entry.isImage() || entry.isVideo() -> state.thumbnailUrl(entry, 320)
        else -> null
    }
}

@Composable
private fun FileRow(
    state: AppState,
    browser: BrowserState,
    entry: FileEntry,
    isVirtualRoot: Boolean,
    canOperate: Boolean,
    canDelete: Boolean,
    canEditCover: Boolean,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    onCover: () -> Unit,
    canWrite: Boolean = false,
    isFavorite: Boolean = false,
    onAction: (EntryAction) -> Unit = {},
    selectionMode: Boolean = false,
    selected: Boolean = false,
    selectable: Boolean = true,
    onToggleSelect: () -> Unit = {}
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val thumbUrl = thumbnailUrlFor(state, browser, entry, isVirtualRoot)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    hovered -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    else -> Color.Transparent
                }
            )
            .clickable(interactionSource = interaction, indication = null, onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = { if (selectable) onToggleSelect() },
                enabled = selectable,
                modifier = Modifier.padding(end = 6.dp)
            )
        }
        FileThumbnail(entry = entry, url = thumbUrl, modifier = Modifier.size(46.dp), iconSize = 24.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isFavorite) {
                    Icon(
                        Icons.Default.Star,
                        contentDescription = "已收藏",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    entry.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val subtitle = when {
                isVirtualRoot -> "共享目录"
                browser.keyword.isNotBlank() && (browser.selectedRoot == null || entry.root != browser.selectedRoot) ->
                    buildString {
                        append(entry.root)
                        if (entry.path.isNotBlank()) append(" / ${entry.path}")
                    }
                entry.isDirectory() -> "文件夹"
                else -> entry.name.substringAfterLast('.', "").uppercase(Locale.ROOT).ifBlank { "文件" }
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            entry.fileTypeLabel(),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(96.dp)
        )
        Text(
            if (entry.isDirectory()) "—" else formatSize(entry.size),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.width(92.dp)
        )
        Text(
            formatModifiedTime(entry.lastModified).ifBlank { "—" },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.width(128.dp).padding(end = 6.dp)
        )
        if (isVirtualRoot) {
            Icon(
                Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        } else if (selectionMode) {
            Spacer(Modifier.width(150.dp))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.width(150.dp), horizontalArrangement = Arrangement.End) {
                if (!entry.isDirectory()) {
                    RowActionButton(Icons.Default.Download, "下载到本地", onDownload)
                }
                if (entry.isVideo() && canEditCover) {
                    RowActionButton(Icons.Default.Movie, "调整视频封面", onCover)
                }
                Box {
                    RowActionButton(Icons.Default.MoreVert, "更多操作") { menuExpanded = true }
                    DesktopEntryMenu(
                        entry = entry,
                        expanded = menuExpanded,
                        canWrite = canWrite,
                        canDelete = canDelete,
                        isFavorite = isFavorite,
                        onDismiss = { menuExpanded = false },
                        onAction = onAction
                    )
                }
            }
        }
    }
}

@Composable
private fun RowActionButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(34.dp)) {
        Icon(
            icon,
            contentDescription = description,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun FileCard(
    state: AppState,
    browser: BrowserState,
    entry: FileEntry,
    isVirtualRoot: Boolean,
    canOperate: Boolean,
    canDelete: Boolean,
    canEditCover: Boolean,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    onCover: () -> Unit,
    canWrite: Boolean = false,
    isFavorite: Boolean = false,
    onAction: (EntryAction) -> Unit = {},
    selectionMode: Boolean = false,
    selected: Boolean = false,
    selectable: Boolean = true,
    onToggleSelect: () -> Unit = {}
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val thumbUrl = thumbnailUrlFor(state, browser, entry, isVirtualRoot)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onOpen),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = when {
                selected -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                hovered -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = if (selected || hovered) 3.dp else 1.dp)
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box {
                FileThumbnail(
                    entry = entry,
                    url = thumbUrl,
                    modifier = Modifier.fillMaxWidth().height(116.dp),
                    iconSize = 40.dp
                )
                if (selectionMode) {
                    Surface(
                        modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        tonalElevation = 1.dp
                    ) {
                        Checkbox(
                            checked = selected,
                            onCheckedChange = { if (selectable) onToggleSelect() },
                            enabled = selectable
                        )
                    }
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(
                entry.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.height(38.dp)
            )
            Text(
                buildString {
                    append(entry.fileTypeLabel())
                    if (!entry.isDirectory()) {
                        append(" · ")
                        append(formatSize(entry.size))
                    }
                    if (isVirtualRoot) {
                        append(" · 共享目录")
                    } else if (browser.keyword.isNotBlank() && browser.selectedRoot == null) {
                        append(" · ")
                        append(entry.root)
                    }
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth().height(32.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isVirtualRoot) {
                    Spacer(Modifier.weight(1f))
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(
                        formatModifiedTime(entry.lastModified).take(10),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (!selectionMode) {
                        if (!entry.isDirectory()) {
                            RowActionButton(Icons.Default.Download, "下载到本地", onDownload)
                        }
                        if (entry.isVideo() && canEditCover) {
                            RowActionButton(Icons.Default.Movie, "调整视频封面", onCover)
                        }
                        Box {
                            RowActionButton(Icons.Default.MoreVert, "更多操作") { menuExpanded = true }
                            DesktopEntryMenu(
                                entry = entry,
                                expanded = menuExpanded,
                                canWrite = canWrite,
                                canDelete = canDelete,
                                isFavorite = isFavorite,
                                onDismiss = { menuExpanded = false },
                                onAction = onAction
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LoadMoreRow(browser: BrowserState, state: AppState) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedButton(onClick = { state.loadMore() }, enabled = !browser.loadingMore) {
            if (browser.loadingMore) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("加载中…")
            } else {
                Text("加载更多（已加载 ${browser.entries.size} / ${browser.total}）")
            }
        }
    }
}

@Composable
private fun AllLoadedRow(browser: BrowserState) {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(
            "已加载全部 ${browser.total} 项",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun NewFolderDialog(state: AppState, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    TextPromptDialog(
        title = "新建文件夹",
        label = "文件夹名称",
        placeholder = "例如：2026 旅行照片",
        confirmText = "创建",
        busy = busy,
        error = error,
        onConfirm = { name ->
            if (busy) return@TextPromptDialog
            busy = true
            error = null
            scope.launch {
                val result = state.createDirectory(name)
                busy = false
                result.onSuccess { onDismiss() }
                    .onFailure { error = it.message ?: "创建失败" }
            }
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun DeleteConfirmDialog(
    state: AppState,
    entry: FileEntry,
    recursive: Boolean,
    onRecursiveChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val isDirectory = entry.isDirectory()
    ConfirmDialog(
        title = "删除${if (isDirectory) "文件夹" else "文件"}",
        message = "确定要删除「${entry.name}」吗？服务端开启回收站时会先移入回收站，可在回收站中还原。",
        confirmText = if (isDirectory && recursive) "递归删除" else "删除",
        danger = true,
        busy = busy,
        error = error,
        extraContent = {
            if (isDirectory) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !busy) { onRecursiveChange(!recursive) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Checkbox(checked = recursive, onCheckedChange = null, enabled = !busy)
                        Text(
                            "强制递归删除该文件夹及其中的全部内容",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = if (recursive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        if (recursive) {
                            "将递归删除该文件夹内的所有文件和子文件夹；服务端开启回收站时会移入回收站，否则无法恢复。"
                        } else {
                            "不勾选时只能删除空文件夹；若文件夹非空，请勾选上方选项。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (recursive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        onConfirm = {
            if (busy) return@ConfirmDialog
            busy = true
            error = null
            scope.launch {
                val result = state.deleteFile(entry, recursive && isDirectory)
                busy = false
                result.onSuccess { onDismiss() }
                    .onFailure { error = it.message ?: "删除失败" }
            }
        },
        onDismiss = onDismiss
    )
}

@Composable
private fun BatchDeleteDialog(
    state: AppState,
    entries: List<FileEntry>,
    onDismiss: () -> Unit,
    onDeleted: (BatchDeleteResponse) -> Unit
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var recursive by remember { mutableStateOf(false) }
    val hasDirectory = entries.any { it.isDirectory() }
    val count = entries.size
    ModalOverlay(onDismiss = { if (!busy) onDismiss() }) {
        Card(
            modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(20.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "批量删除 $count 项",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    "确定要删除所选的 $count 个项目吗？此操作不可撤销。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    entries.take(8).forEach { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                if (entry.isDirectory()) Icons.Default.Folder else Icons.Default.Description,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                entry.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                "${entry.root} / ${entry.path.ifBlank { "/" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (count > 8) {
                        Text(
                            "等共 $count 项…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (hasDirectory) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(enabled = !busy) { recursive = !recursive }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Checkbox(checked = recursive, onCheckedChange = null, enabled = !busy)
                            Text(
                                "强制递归删除所选文件夹及其中的全部内容",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = if (recursive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            if (recursive) {
                                "将删除所选文件夹内的所有文件和子文件夹，且无法恢复。"
                            } else {
                                "不勾选时只能删除空文件夹；若所选文件夹非空，请勾选上方选项。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (recursive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
                            scope.launch {
                                val result = state.deleteFiles(entries, recursive && hasDirectory)
                                busy = false
                                result.onSuccess { onDeleted(it) }
                                    .onFailure { error = it.message ?: "批量删除失败" }
                            }
                        },
                        enabled = !busy && entries.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (hasDirectory && recursive) "递归删除 $count 项" else "删除 $count 项")
                    }
                }
            }
        }
    }
}

private fun desktopSelectionKey(entry: FileEntry): String =
    "${entry.root}\u0000${entry.path}\u0000${entry.type}"

@Composable
private fun VideoCoverDialog(
    state: AppState,
    entry: FileEntry,
    currentThumbUrl: String,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var meta by remember { mutableStateOf<ThumbnailInfo?>(null) }
    var metaError by remember { mutableStateOf<String?>(null) }
    var secondsInput by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }

    fun reloadMeta() {
        scope.launch {
            state.loadThumbnailMeta(entry).onSuccess { meta = it; metaError = null }
                .onFailure { metaError = it.message ?: "读取封面信息失败" }
        }
    }

    LaunchedEffect(entry.root, entry.path) {
        state.loadThumbnailMeta(entry).onSuccess { meta = it; metaError = null }
            .onFailure { metaError = it.message ?: "读取封面信息失败" }
    }

    fun applyCover(seconds: Double?) {
        if (busy) return
        busy = true
        message = null
        scope.launch {
            val result = state.refreshThumbnail(entry, seconds)
            busy = false
            result.onSuccess { info ->
                messageIsError = false
                message = if (seconds == null) {
                    "已恢复自动抽帧并更新封面"
                } else {
                    val actual = info.frameTimeSeconds ?: seconds
                    "已在 ${String.format(Locale.ROOT, "%.1f", actual).removeSuffix(".0")} 秒处更新封面"
                }
                reloadMeta()
            }.onFailure {
                messageIsError = true
                message = "设置封面失败：${it.message ?: "请稍后重试"}"
            }
        }
    }

    ModalOverlay(onDismiss = { if (!busy) onDismiss() }) {
        Card(
            modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(0.9f).padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("调整视频封面", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    entry.name,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(
                        modifier = Modifier
                            .size(width = 230.dp, height = 132.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF0F172A)),
                        contentAlignment = Alignment.Center
                    ) {
                        RemoteImage(
                            url = currentThumbUrl,
                            contentDescription = "当前封面",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                            loading = { CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp, color = Color.White) },
                            error = { Icon(Icons.Default.Movie, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(34.dp)) }
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val info = meta
                        val statusText = when (info?.status?.uppercase(Locale.ROOT)) {
                            "READY" -> "封面已生成"
                            "FAILED" -> "抽帧失败"
                            "PENDING", "PROCESSING", "RUNNING" -> "封面生成中"
                            "MISSING", null -> "暂无封面"
                            else -> info.status
                        }
                        Text(
                            "当前状态：$statusText",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (info?.status?.uppercase(Locale.ROOT) == "FAILED") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                        if (info != null) {
                            if (info.frameTimeSeconds != null) {
                                Text(
                                    "封面时间：${String.format(Locale.ROOT, "%.2f", info.frameTimeSeconds).trimEnd('0').trimEnd('.')} 秒" +
                                        if (info.customTime) "（自定义）" else "（自动）",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (info.width > 0 && info.height > 0) {
                                Text(
                                    "尺寸：${info.width} × ${info.height}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (metaError != null) {
                            Text(metaError!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        }
                        TextButton(onClick = { reloadMeta() }, enabled = !busy) { Text("刷新状态") }
                    }
                }
                OutlinedTextField(
                    value = secondsInput,
                    onValueChange = { secondsInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("抽帧时间（秒）") },
                    placeholder = { Text("例如 12.5；留空无效，可点下方恢复自动抽帧") },
                    singleLine = true,
                    enabled = !busy
                )
                if (message != null) {
                    Text(
                        message!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (messageIsError) MaterialTheme.colorScheme.error else Color(0xFF1B8A5A)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss, enabled = !busy) { Text("关闭") }
                    OutlinedButton(
                        onClick = { applyCover(null) },
                        enabled = !busy
                    ) { Text("恢复自动抽帧") }
                    Button(
                        onClick = {
                            val seconds = secondsInput.trim().toDoubleOrNull()
                            if (seconds == null || seconds < 0) {
                                messageIsError = true
                                message = "请输入有效的抽帧秒数（大于等于 0 的数字）"
                            } else {
                                applyCover(seconds)
                            }
                        },
                        enabled = !busy
                    ) { Text(if (busy) "设置中…" else "按秒数更新封面") }
                }
            }
        }
    }
}

private fun rootAllows(
    roots: List<cn.com.zhangfuxing.filehub.desktop.data.RootInfo>,
    authEnabled: Boolean,
    rootName: String?,
    permission: String
): Boolean {
    if (!authEnabled) return true
    val root = roots.firstOrNull { it.name == rootName } ?: return false
    return root.permissions.contains(permission)
}
