package cn.com.zhangfuxing.filehub.client.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import cn.com.zhangfuxing.filehub.client.data.BatchDeleteResponse
import cn.com.zhangfuxing.filehub.client.data.BrowserViewMode
import cn.com.zhangfuxing.filehub.client.data.DownloadStatus
import cn.com.zhangfuxing.filehub.client.data.FileEntry
import cn.com.zhangfuxing.filehub.client.data.RootInfo
import cn.com.zhangfuxing.filehub.client.data.ThumbnailInfo
import cn.com.zhangfuxing.filehub.client.data.UploadStatus
import cn.com.zhangfuxing.filehub.client.ui.AppViewModel
import cn.com.zhangfuxing.filehub.client.ui.components.TransferDialog
import cn.com.zhangfuxing.filehub.client.util.ScrollAnchor
import cn.com.zhangfuxing.filehub.client.util.ScrollRestoreAction
import cn.com.zhangfuxing.filehub.client.util.buildBrowseScrollKey
import cn.com.zhangfuxing.filehub.client.util.formatModifiedTime
import cn.com.zhangfuxing.filehub.client.util.parentPath
import cn.com.zhangfuxing.filehub.client.util.FILE_TYPE_FILTER_OPTIONS
import cn.com.zhangfuxing.filehub.client.util.fileTypeChipLabel
import cn.com.zhangfuxing.filehub.client.util.fileTypeLabel
import cn.com.zhangfuxing.filehub.client.util.formatSize
import cn.com.zhangfuxing.filehub.client.util.isDirectory
import cn.com.zhangfuxing.filehub.client.util.isImage
import cn.com.zhangfuxing.filehub.client.util.isVideo
import cn.com.zhangfuxing.filehub.client.util.joinPath
import cn.com.zhangfuxing.filehub.client.util.pathSegments
import cn.com.zhangfuxing.filehub.client.util.planScrollRestore
import cn.com.zhangfuxing.filehub.client.util.selectOnLongPress
import cn.com.zhangfuxing.filehub.client.util.toggleSelectionKey
import java.math.BigDecimal

private class BrowseScrollUiState(
    initialAnchor: ScrollAnchor
) {
    var pendingRestore by mutableStateOf<ScrollAnchor?>(initialAnchor)
    var firstVisibleIndex by mutableStateOf(initialAnchor.index.coerceAtLeast(0))
    var firstVisibleOffset by mutableStateOf(initialAnchor.offset.coerceAtLeast(0))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserScreen(
    viewModel: AppViewModel,
    onOpenRootsManage: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAppearance: () -> Unit
) {
    val state by viewModel.browser.collectAsState()
    val auth by viewModel.auth.collectAsState()
    val isAdmin = !auth.enabled || auth.user?.role == "ADMIN"
    val canWriteCurrent = state.selectedRoot != null &&
        rootAllows(state.roots, auth.enabled, state.selectedRoot, "WRITE")
    val uploads by viewModel.uploadTasks.collectAsState()
    val downloads by viewModel.downloadTasks.collectAsState()
    val showTransferDialog by viewModel.showTransferDialog.collectAsState()
    val viewMode by viewModel.browserViewMode.collectAsState()
    val baseUrl by viewModel.baseUrl.collectAsState()

    val activeScrollKey = buildBrowseScrollKey(
        server = baseUrl,
        root = state.selectedRoot,
        path = state.path,
        keyword = state.keyword,
        scope = state.scope,
        sort = state.sort,
        order = state.order,
        mode = viewMode,
        fileType = state.fileType
    )
    // 按目录 + 搜索/排序条件 + 视图模式缓存滚动位置，进入子目录再返回时恢复原位置。
    val scrollUiState = remember(activeScrollKey) {
        BrowseScrollUiState(
            initialAnchor = viewModel.recallBrowserScroll(activeScrollKey) ?: ScrollAnchor.Top
        )
    }
    val saveCurrentScroll: () -> Unit = {
        viewModel.recordBrowserScroll(
            activeScrollKey,
            ScrollAnchor(scrollUiState.firstVisibleIndex, scrollUiState.firstVisibleOffset)
        )
    }

    var scopeMenuExpanded by remember { mutableStateOf(false) }
    var fileTypeMenuExpanded by remember { mutableStateOf(false) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<FileEntry?>(null) }
    var deleteRecursive by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf(setOf<String>()) }
    var showBatchDeleteDialog by remember { mutableStateOf(false) }
    var coverTarget by remember { mutableStateOf<FileEntry?>(null) }
    var showExitDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val activity = context.findActivity()
    val haptics = LocalHapticFeedback.current
    val exitSelection: () -> Unit = {
        selectionMode = false
        selectedKeys = emptySet()
    }

    BackHandler {
        saveCurrentScroll()
        when {
            selectionMode -> exitSelection()
            showSearch -> {
                showSearch = false
                if (state.keyword.isNotBlank()) {
                    viewModel.clearSearch()
                }
            }
            state.selectedRoot != null && state.path.isNotBlank() -> viewModel.navigateTo(parentPath(state.path))
            state.selectedRoot != null -> viewModel.navigateToVirtualRoot()
            else -> showExitDialog = true
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { viewModel.enqueueFileUpload(it) }
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.enqueueFolderUpload(uri)
    }

    val attentionTransfers = uploads.count {
        it.status == UploadStatus.FAILED || it.status == UploadStatus.CONFLICT
    } + downloads.count { it.status == DownloadStatus.FAILED }
    val activeTransfers = uploads.count {
        it.status == UploadStatus.UPLOADING ||
            it.status == UploadStatus.PENDING ||
            it.status == UploadStatus.PAUSED
    } + downloads.count { it.status == DownloadStatus.DOWNLOADING }
    val selectedRootName = state.selectedRoot?.let { name ->
        state.roots.firstOrNull { it.name == name }?.name ?: name
    }
    val browsingVirtualRoot = state.selectedRoot == null && state.keyword.isBlank()
    val canSelectEntry: (FileEntry) -> Boolean = { entry ->
        !browsingVirtualRoot && rootAllows(state.roots, auth.enabled, entry.root, "DELETE")
    }
    val selectableEntries = state.entries.filter(canSelectEntry)
    val selectedEntries = state.entries.filter { canSelectEntry(it) && browserSelectionKey(it) in selectedKeys }

    // 切换目录、搜索或排序时退出多选；仅保留当前列表中仍可删除的已选项
    LaunchedEffect(state.selectedRoot, state.path, state.keyword, state.scope, state.fileType, state.sort, state.order) {
        selectionMode = false
        selectedKeys = emptySet()
    }
    LaunchedEffect(state.entries) {
        val validKeys = state.entries
            .filter { !browsingVirtualRoot && rootAllows(state.roots, auth.enabled, it.root, "DELETE") }
            .map { browserSelectionKey(it) }
            .toSet()
        val pruned = selectedKeys.filter { it in validKeys }.toSet()
        if (pruned != selectedKeys) {
            selectedKeys = pruned
        }
        // 刷新后没有任何可删除条目时自动退出多选，避免停留在空的多选状态
        if (selectionMode && validKeys.isEmpty()) {
            selectionMode = false
            selectedKeys = emptySet()
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(if (selectionMode) "已选 ${selectedEntries.size} 项" else "文件管理") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                ),
                actions = {
                    if (selectionMode) {
                        // 多选模式：只保留退出按钮，避免误触搜索/设置等其他入口
                        IconButton(onClick = exitSelection) {
                            Icon(Icons.Default.Close, contentDescription = "退出多选")
                        }
                    } else {
                        IconButton(onClick = {
                            if (showSearch) {
                                showSearch = false
                                if (state.keyword.isNotBlank()) {
                                    viewModel.clearSearch()
                                }
                            } else {
                                showSearch = true
                            }
                        }) {
                            Icon(
                                if (showSearch) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = if (showSearch) "关闭搜索" else "搜索"
                            )
                        }
                        // 长按条目是主要入口，这里保留按钮作为无障碍/可发现性备选
                        if (selectableEntries.isNotEmpty()) {
                            IconButton(onClick = {
                                selectionMode = true
                                selectedKeys = emptySet()
                            }) {
                                Icon(Icons.Default.CheckCircle, contentDescription = "多选批量删除")
                            }
                        }
                        IconButton(onClick = onOpenAppearance) {
                            Icon(Icons.Default.Palette, contentDescription = "外观与背景")
                        }
                        if (isAdmin) {
                            IconButton(onClick = onOpenRootsManage) {
                                Icon(Icons.Default.FolderOpen, contentDescription = "管理共享目录")
                            }
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Default.Settings, contentDescription = "服务器设置")
                        }
                        if (auth.enabled && auth.user != null) {
                            IconButton(onClick = { viewModel.logout() }) {
                                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "退出登录")
                            }
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                tonalElevation = 1.dp
            ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    TextButton(onClick = {
                        saveCurrentScroll()
                        viewModel.navigateToVirtualRoot()
                    }) {
                        Icon(Icons.Default.Folder, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "/ 根目录",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { showNewFolderDialog = true }, enabled = canWriteCurrent) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = "新建文件夹")
                }
                IconButton(onClick = { filePicker.launch(arrayOf("*/*")) }, enabled = canWriteCurrent) {
                    Icon(Icons.Default.Upload, contentDescription = "上传文件")
                }
                IconButton(onClick = { folderPicker.launch(null) }, enabled = canWriteCurrent) {
                    Icon(Icons.Default.FolderOpen, contentDescription = "上传文件夹")
                }
                BadgedBox(
                    badge = {
                        if (attentionTransfers > 0) {
                            Badge(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ) {
                                Text("!", fontWeight = FontWeight.Bold)
                            }
                        } else if (activeTransfers > 0) {
                            Badge { Text(activeTransfers.toString()) }
                        }
                    }
                ) {
                    IconButton(onClick = { viewModel.setShowTransferDialog(true) }) {
                        Icon(
                            Icons.Default.SwapVert,
                            contentDescription = if (attentionTransfers > 0) {
                                "传输任务，有 $attentionTransfers 个异常任务"
                            } else {
                                "传输任务"
                            }
                        )
                    }
                }
            }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
            ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BreadcrumbRow(
                    rootName = selectedRootName,
                    path = state.path,
                    onNavigate = { path ->
                        saveCurrentScroll()
                        viewModel.navigateTo(path)
                    },
                    onNavigateRoot = {
                        saveCurrentScroll()
                        viewModel.navigateToVirtualRoot()
                    },
                    modifier = Modifier.weight(1f)
                )
                Box {
                    TextButton(
                        onClick = { sortMenuExpanded = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            "排序: ${sortChipLabel(state.sort)}",
                            maxLines = 1,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuExpanded,
                        onDismissRequest = { sortMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("名称") },
                            onClick = {
                                sortMenuExpanded = false
                                viewModel.updateSort("name")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("大小") },
                            onClick = {
                                sortMenuExpanded = false
                                viewModel.updateSort("size")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("文件类型") },
                            onClick = {
                                sortMenuExpanded = false
                                viewModel.updateSort("type")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("修改时间") },
                            onClick = {
                                sortMenuExpanded = false
                                viewModel.updateSort("modified")
                            }
                        )
                    }
                }
                IconButton(
                    onClick = viewModel::toggleOrder,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        if (state.order == "asc") Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                        contentDescription = if (state.order == "asc") "升序，点击切换降序" else "降序，点击切换升序",
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = {
                        val nextMode = if (viewMode == BrowserViewMode.LIST) {
                            BrowserViewMode.GRID
                        } else {
                            BrowserViewMode.LIST
                        }
                        saveCurrentScroll()
                        val nextKey = buildBrowseScrollKey(
                            server = baseUrl,
                            root = state.selectedRoot,
                            path = state.path,
                            keyword = state.keyword,
                            scope = state.scope,
                            sort = state.sort,
                            order = state.order,
                            mode = nextMode,
                            fileType = state.fileType
                        )
                        viewModel.recordBrowserScroll(
                            nextKey,
                            ScrollAnchor(scrollUiState.firstVisibleIndex, 0)
                        )
                        viewModel.setBrowserViewMode(nextMode)
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        if (viewMode == BrowserViewMode.LIST) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
                        contentDescription = if (viewMode == BrowserViewMode.LIST) "切换为卡片视图" else "切换为列表视图",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            }

            if (showSearch) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                ) {
                SearchPanel(
                    keyword = state.keyword,
                    scope = state.scope,
                    fileType = state.fileType,
                    total = state.total,
                    scopeMenuExpanded = scopeMenuExpanded,
                    scopeSelectable = state.selectedRoot != null,
                    fileTypeMenuExpanded = fileTypeMenuExpanded,
                    fileTypeSelectable = state.selectedRoot != null,
                    onKeywordChange = viewModel::updateKeyword,
                    onSubmitSearch = viewModel::submitSearch,
                    onClearSearch = viewModel::clearSearch,
                    onToggleScopeMenu = { scopeMenuExpanded = !scopeMenuExpanded },
                    onDismissScopeMenu = { scopeMenuExpanded = false },
                    onSelectScope = {
                        scopeMenuExpanded = false
                        viewModel.updateSearchScope(it)
                    },
                    onToggleFileTypeMenu = { fileTypeMenuExpanded = !fileTypeMenuExpanded },
                    onDismissFileTypeMenu = { fileTypeMenuExpanded = false },
                    onSelectFileType = {
                        fileTypeMenuExpanded = false
                        viewModel.updateFileType(it)
                    }
                )
                }
            }

            if (selectionMode) {
                val allSelected = selectableEntries.isNotEmpty() &&
                    selectableEntries.all { browserSelectionKey(it) in selectedKeys }
                val toggleSelectAll: () -> Unit = {
                    selectedKeys = if (allSelected) {
                        emptySet()
                    } else {
                        selectableEntries.map { browserSelectionKey(it) }.toSet()
                    }
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.9f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = allSelected,
                            onCheckedChange = { toggleSelectAll() },
                            enabled = selectableEntries.isNotEmpty()
                        )
                        Text(
                            "全选（共 ${selectableEntries.size} 项）",
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier
                                .weight(1f)
                                .clickable(
                                    enabled = selectableEntries.isNotEmpty(),
                                    onClick = toggleSelectAll
                                )
                        )
                        Button(
                            onClick = { showBatchDeleteDialog = true },
                            enabled = selectedEntries.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("删除")
                        }
                    }
                }
            }

            if (state.error != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            state.error ?: "",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.retryConnection() }) { Text("重试") }
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = {
                    if (!state.loading && !state.refreshing) {
                        viewModel.refreshRootsAndBrowse(showRefreshIndicator = true)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
            when {
                state.loading && state.entries.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
                state.entries.isEmpty() -> {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        item {
                            Box(
                                modifier = Modifier.fillParentMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Default.FolderOpen,
                                        contentDescription = null,
                                        modifier = Modifier.size(56.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        when {
                                            state.error != null -> "无法连接服务器，请点击上方重试"
                                            state.roots.isEmpty() && state.initialized -> "暂无可用共享目录"
                                            state.keyword.isNotBlank() -> "没有找到匹配的文件"
                                            !state.initialized -> "正在加载…"
                                            else -> "该目录为空，下拉可刷新"
                                        },
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                else -> {
                    val entriesSize = state.entries.size
                    val showFooter = state.loadingMore || state.hasMore || entriesSize > 20
                    val openEntry: (FileEntry) -> Unit = { entry ->
                        when {
                            entry.isDirectory() -> {
                                saveCurrentScroll()
                                viewModel.navigateToEntry(entry)
                            }
                            entry.isImage() -> viewModel.openImage(entry)
                            entry.isVideo() -> viewModel.openVideo(entry)
                            else -> viewModel.downloadFile(entry)
                        }
                    }
                    val requestDelete: (FileEntry) -> Unit = { entry ->
                        deleteRecursive = false
                        deleteTarget = entry
                    }
                    val toggleEntrySelection: (FileEntry) -> Unit = { entry ->
                        if (canSelectEntry(entry)) {
                            selectedKeys = toggleSelectionKey(selectedKeys, browserSelectionKey(entry))
                        }
                    }
                    val handleEntryClick: (FileEntry) -> Unit = { entry ->
                        if (selectionMode) {
                            toggleEntrySelection(entry)
                        } else {
                            openEntry(entry)
                        }
                    }
                    // 长按进入多选并选中该条目；已在多选模式时长按等价于切换选中
                    val handleEntryLongClick: (FileEntry) -> Unit = { entry ->
                        val snapshot = selectOnLongPress(
                            selectionMode = selectionMode,
                            selected = selectedKeys,
                            key = browserSelectionKey(entry),
                            selectable = canSelectEntry(entry)
                        )
                        if (!selectionMode && snapshot.selectionMode) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        selectionMode = snapshot.selectionMode
                        selectedKeys = snapshot.selected
                    }
                    when (viewMode) {
                        BrowserViewMode.LIST -> {
                            val listState = rememberLazyListState()
                            var lastRestoreLoadKey by remember(activeScrollKey) { mutableStateOf<String?>(null) }
                            val pendingRestore = scrollUiState.pendingRestore
                            val shouldLoadMore by remember(entriesSize) {
                                derivedStateOf {
                                    val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                                    entriesSize > 0 && lastVisible >= entriesSize - 4
                                }
                            }
                            LaunchedEffect(
                                shouldLoadMore,
                                state.hasMore,
                                state.loading,
                                state.loadingMore,
                                entriesSize,
                                pendingRestore
                            ) {
                                if (pendingRestore == null &&
                                    shouldLoadMore &&
                                    state.hasMore &&
                                    !state.loading &&
                                    !state.loadingMore
                                ) {
                                    viewModel.loadMore()
                                }
                            }
                            LaunchedEffect(listState, activeScrollKey, pendingRestore) {
                                if (pendingRestore == null) {
                                    snapshotFlow {
                                        ScrollAnchor(
                                            listState.firstVisibleItemIndex,
                                            listState.firstVisibleItemScrollOffset
                                        )
                                    }.collect { anchor ->
                                        scrollUiState.firstVisibleIndex = anchor.index
                                        scrollUiState.firstVisibleOffset = anchor.offset
                                        viewModel.recordBrowserScroll(activeScrollKey, anchor)
                                    }
                                }
                            }
                            LaunchedEffect(
                                pendingRestore,
                                entriesSize,
                                state.hasMore,
                                state.loading,
                                state.loadingMore
                            ) {
                                val restore = pendingRestore ?: return@LaunchedEffect
                                val requestKey = "$activeScrollKey|$entriesSize"
                                when (
                                    val action = planScrollRestore(
                                        anchor = restore,
                                        entriesSize = entriesSize,
                                        hasMore = state.hasMore,
                                        loading = state.loading,
                                        loadingMore = state.loadingMore,
                                        loadRequestedForCurrentSize = lastRestoreLoadKey == requestKey
                                    )
                                ) {
                                    is ScrollRestoreAction.Apply -> {
                                        listState.scrollToItem(action.anchor.index, action.anchor.offset)
                                        scrollUiState.firstVisibleIndex = action.anchor.index
                                        scrollUiState.firstVisibleOffset = action.anchor.offset
                                        lastRestoreLoadKey = null
                                        scrollUiState.pendingRestore = null
                                    }
                                    ScrollRestoreAction.RequestMore -> {
                                        lastRestoreLoadKey = requestKey
                                        viewModel.loadMore()
                                    }
                                    ScrollRestoreAction.Wait -> Unit
                                }
                            }
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 10.dp,
                                    end = 10.dp,
                                    top = 6.dp,
                                    bottom = 16.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(
                                    items = state.entries,
                                    key = { "${it.root}|${it.path}|${it.type}" }
                                ) { entry ->
                                    val isSelected = selectionMode && browserSelectionKey(entry) in selectedKeys
                                    Card(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(16.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f)
                                            } else {
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                                            }
                                        ),
                                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                                    ) {
                                        FileRow(
                                            entry = entry,
                                            thumbnailUrl = { viewModel.thumbnailUrl(entry) },
                                            folderThumbnailsEnabled = state.folderThumbnailsEnabled,
                                            isCrossRoot = if (state.selectedRoot == null) {
                                                !browsingVirtualRoot
                                            } else {
                                                state.scope == "all" && entry.root != state.selectedRoot
                                            },
                                            actionsEnabled = !browsingVirtualRoot,
                                            canEditCover = rootAllows(state.roots, auth.enabled, entry.root, "WRITE"),
                                            canDelete = rootAllows(state.roots, auth.enabled, entry.root, "DELETE"),
                                            selectionMode = selectionMode,
                                            selected = isSelected,
                                            selectable = canSelectEntry(entry),
                                            onClick = { handleEntryClick(entry) },
                                            onLongClick = { handleEntryLongClick(entry) },
                                            onToggleSelect = { handleEntryClick(entry) },
                                            onViewImage = { viewModel.openImage(entry) },
                                            onPlayVideo = { viewModel.openVideo(entry) },
                                            onEditCover = { coverTarget = entry },
                                            onDownload = { viewModel.downloadFile(entry) },
                                            onDelete = { requestDelete(entry) }
                                        )
                                    }
                                }
                                if (showFooter) {
                                    item(key = "list-footer") {
                                        FileListFooter(
                                            loadingMore = state.loadingMore,
                                            hasMore = state.hasMore,
                                            total = state.total,
                                            entryCount = entriesSize,
                                            onLoadMore = viewModel::loadMore
                                        )
                                    }
                                }
                            }
                        }

                        BrowserViewMode.GRID -> {
                            val gridState = rememberLazyGridState()
                            var lastRestoreLoadKey by remember(activeScrollKey) { mutableStateOf<String?>(null) }
                            val pendingRestore = scrollUiState.pendingRestore
                            val shouldLoadMore by remember(entriesSize) {
                                derivedStateOf {
                                    val lastVisible = gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
                                    entriesSize > 0 && lastVisible >= entriesSize - 4
                                }
                            }
                            LaunchedEffect(
                                shouldLoadMore,
                                state.hasMore,
                                state.loading,
                                state.loadingMore,
                                entriesSize,
                                pendingRestore
                            ) {
                                if (pendingRestore == null &&
                                    shouldLoadMore &&
                                    state.hasMore &&
                                    !state.loading &&
                                    !state.loadingMore
                                ) {
                                    viewModel.loadMore()
                                }
                            }
                            LaunchedEffect(gridState, activeScrollKey, pendingRestore) {
                                if (pendingRestore == null) {
                                    snapshotFlow {
                                        ScrollAnchor(
                                            gridState.firstVisibleItemIndex,
                                            gridState.firstVisibleItemScrollOffset
                                        )
                                    }.collect { anchor ->
                                        scrollUiState.firstVisibleIndex = anchor.index
                                        scrollUiState.firstVisibleOffset = anchor.offset
                                        viewModel.recordBrowserScroll(activeScrollKey, anchor)
                                    }
                                }
                            }
                            LaunchedEffect(
                                pendingRestore,
                                entriesSize,
                                state.hasMore,
                                state.loading,
                                state.loadingMore
                            ) {
                                val restore = pendingRestore ?: return@LaunchedEffect
                                val requestKey = "$activeScrollKey|$entriesSize"
                                when (
                                    val action = planScrollRestore(
                                        anchor = restore,
                                        entriesSize = entriesSize,
                                        hasMore = state.hasMore,
                                        loading = state.loading,
                                        loadingMore = state.loadingMore,
                                        loadRequestedForCurrentSize = lastRestoreLoadKey == requestKey
                                    )
                                ) {
                                    is ScrollRestoreAction.Apply -> {
                                        gridState.scrollToItem(action.anchor.index, action.anchor.offset)
                                        scrollUiState.firstVisibleIndex = action.anchor.index
                                        scrollUiState.firstVisibleOffset = action.anchor.offset
                                        lastRestoreLoadKey = null
                                        scrollUiState.pendingRestore = null
                                    }
                                    ScrollRestoreAction.RequestMore -> {
                                        lastRestoreLoadKey = requestKey
                                        viewModel.loadMore()
                                    }
                                    ScrollRestoreAction.Wait -> Unit
                                }
                            }
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 132.dp),
                                state = gridState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 10.dp,
                                    end = 10.dp,
                                    top = 6.dp,
                                    bottom = 16.dp
                                ),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                gridItems(
                                    items = state.entries,
                                    key = { "${it.root}|${it.path}|${it.type}" }
                                ) { entry ->
                                    val isSelected = selectionMode && browserSelectionKey(entry) in selectedKeys
                                    FileCard(
                                        entry = entry,
                                        thumbnailUrl = { viewModel.thumbnailUrl(entry) },
                                        folderThumbnailsEnabled = state.folderThumbnailsEnabled,
                                        isCrossRoot = if (state.selectedRoot == null) {
                                            !browsingVirtualRoot
                                        } else {
                                            state.scope == "all" && entry.root != state.selectedRoot
                                        },
                                        actionsEnabled = !browsingVirtualRoot,
                                        canEditCover = rootAllows(state.roots, auth.enabled, entry.root, "WRITE"),
                                        canDelete = rootAllows(state.roots, auth.enabled, entry.root, "DELETE"),
                                        selectionMode = selectionMode,
                                        selected = isSelected,
                                        selectable = canSelectEntry(entry),
                                        onClick = { handleEntryClick(entry) },
                                        onLongClick = { handleEntryLongClick(entry) },
                                        onToggleSelect = { handleEntryClick(entry) },
                                        onViewImage = { viewModel.openImage(entry) },
                                        onPlayVideo = { viewModel.openVideo(entry) },
                                        onEditCover = { coverTarget = entry },
                                        onDownload = { viewModel.downloadFile(entry) },
                                        onDelete = { requestDelete(entry) }
                                    )
                                }
                                if (showFooter) {
                                    item(
                                        key = "grid-footer",
                                        span = { GridItemSpan(maxLineSpan) }
                                    ) {
                                        FileListFooter(
                                            loadingMore = state.loadingMore,
                                            hasMore = state.hasMore,
                                            total = state.total,
                                            entryCount = entriesSize,
                                            onLoadMore = viewModel::loadMore
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    if (showNewFolderDialog) {
        NewFolderDialog(
            onDismiss = { showNewFolderDialog = false },
            onConfirm = { name, resultCallback ->
                viewModel.createDirectory(name) { result ->
                    resultCallback(result)
                    if (result.isSuccess) {
                        showNewFolderDialog = false
                    }
                }
            }
        )
    }

    coverTarget?.let { target ->
        VideoCoverDialog(
            entry = target,
            previewUrl = viewModel.thumbnailUrl(target),
            viewModel = viewModel,
            onDismiss = { coverTarget = null }
        )
    }

    deleteTarget?.let { target ->
        DeleteFileDialog(
            entry = target,
            recursive = deleteRecursive,
            onRecursiveChange = { deleteRecursive = it },
            onDismiss = { deleteTarget = null },
            onConfirm = { resultCallback ->
                viewModel.deleteFile(target, deleteRecursive) { result ->
                    resultCallback(result)
                    if (result.isSuccess) {
                        deleteTarget = null
                    }
                }
            }
        )
    }

    if (showBatchDeleteDialog) {
        val targets = selectedEntries
        BatchDeleteDialog(
            entries = targets,
            onDismiss = { showBatchDeleteDialog = false },
            onConfirm = { recursive, resultCallback ->
                viewModel.deleteFiles(targets, recursive) { result ->
                    resultCallback(result)
                    if (result.isSuccess) {
                        val failedPairs = result.getOrNull()?.failed?.map { it.root to it.path }?.toSet() ?: emptySet()
                        val remaining = targets
                            .filter { (it.root to it.path) in failedPairs }
                            .map { browserSelectionKey(it) }
                            .toSet()
                        selectedKeys = remaining
                        showBatchDeleteDialog = false
                        if (remaining.isEmpty()) {
                            selectionMode = false
                        }
                    }
                }
            }
        )
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            title = { Text("退出程序") },
            text = { Text("当前已位于根目录 /，是否退出程序？") },
            confirmButton = {
                TextButton(onClick = {
                    showExitDialog = false
                    activity?.finish()
                }) { Text("退出") }
            },
            dismissButton = {
                TextButton(onClick = { showExitDialog = false }) { Text("取消") }
            }
        )
    }

    
    if (showTransferDialog) {
        TransferDialog(
            viewModel = viewModel,
            onDismiss = { viewModel.setShowTransferDialog(false) },
            onPickFile = {
                viewModel.setShowTransferDialog(false)
                filePicker.launch(arrayOf("*/*"))
            },
            onPickFolder = {
                viewModel.setShowTransferDialog(false)
                folderPicker.launch(null)
            }
        )
    }
}

@Composable
private fun BreadcrumbRow(
    rootName: String?,
    path: String,
    onNavigate: (String) -> Unit,
    onNavigateRoot: () -> Unit,
    modifier: Modifier = Modifier
) {
    val segments = pathSegments(path)
    Row(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(
            onClick = onNavigateRoot,
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                "/",
                maxLines = 1,
                fontWeight = FontWeight.Bold,
                color = if (rootName == null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
        if (rootName != null) {
            TextButton(
                onClick = { onNavigate("") },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Text(
                    rootName,
                    maxLines = 1,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            var accumulated = ""
            segments.forEach { segment ->
                accumulated = joinPath(accumulated, segment)
                Text(
                    "/",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium
                )
                TextButton(
                    onClick = { onNavigate(accumulated) },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(segment, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun SearchPanel(
    keyword: String,
    scope: String,
    fileType: String,
    total: Long,
    scopeMenuExpanded: Boolean,
    scopeSelectable: Boolean,
    fileTypeMenuExpanded: Boolean,
    fileTypeSelectable: Boolean,
    onKeywordChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onToggleScopeMenu: () -> Unit,
    onDismissScopeMenu: () -> Unit,
    onSelectScope: (String) -> Unit,
    onToggleFileTypeMenu: () -> Unit,
    onDismissFileTypeMenu: () -> Unit,
    onSelectFileType: (String) -> Unit
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = keyword,
                onValueChange = onKeywordChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text("搜索文件名", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (keyword.isNotEmpty()) {
                        IconButton(onClick = onClearSearch) {
                            Icon(Icons.Default.Clear, contentDescription = "清空搜索")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    keyboardController?.hide()
                    onSubmitSearch()
                })
            )
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = {
                    keyboardController?.hide()
                    onSubmitSearch()
                },
                modifier = Modifier.height(56.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp)
            ) {
                Text("搜索", maxLines = 1)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (scopeSelectable) {
                Box {
                    OutlinedButton(
                        onClick = onToggleScopeMenu,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            "范围: ${scopeChipLabel(scope)}",
                            maxLines = 1,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = scopeMenuExpanded,
                        onDismissRequest = onDismissScopeMenu
                    ) {
                        DropdownMenuItem(
                            text = { Text("当前目录") },
                            onClick = { onSelectScope("directory") }
                        )
                        DropdownMenuItem(
                            text = { Text("当前目录及子目录") },
                            onClick = { onSelectScope("subtree") }
                        )
                        DropdownMenuItem(
                            text = { Text("全部共享目录及子目录") },
                            onClick = { onSelectScope("all") }
                        )
                    }
                }
            } else {
                Text(
                    "范围: 全部共享目录及子目录",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            if (fileTypeSelectable) {
                Box {
                    OutlinedButton(
                        onClick = onToggleFileTypeMenu,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            "类型: ${fileTypeChipLabel(fileType)}",
                            maxLines = 1,
                            style = MaterialTheme.typography.labelMedium
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = fileTypeMenuExpanded,
                        onDismissRequest = onDismissFileTypeMenu
                    ) {
                        FILE_TYPE_FILTER_OPTIONS.forEach { (value, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = { onSelectFileType(value) }
                            )
                        }
                    }
                }
            }
            if (keyword.isNotBlank()) {
                Text(
                    "共 $total 项",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    entry: FileEntry,
    thumbnailUrl: () -> String,
    folderThumbnailsEnabled: Boolean,
    isCrossRoot: Boolean,
    actionsEnabled: Boolean,
    canEditCover: Boolean,
    canDelete: Boolean,
    onClick: () -> Unit,
    onViewImage: () -> Unit,
    onPlayVideo: () -> Unit,
    onEditCover: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    selectable: Boolean = true,
    onToggleSelect: () -> Unit = {},
    onLongClick: () -> Unit = {}
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClickLabel = if (selectionMode) "选择" else "打开",
                onLongClickLabel = "多选",
                onLongClick = onLongClick,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = { if (selectable) onToggleSelect() },
                enabled = selectable,
                modifier = Modifier.padding(end = 4.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            when {
                entry.isDirectory() && folderThumbnailsEnabled && entry.path.isNotBlank() -> SubcomposeAsyncImage(
                    model = thumbnailUrl(),
                    contentDescription = entry.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        ThumbnailPlaceholder(Icons.Default.Folder, Color(0xFFF9A825))
                    },
                    error = {
                        ThumbnailPlaceholder(Icons.Default.Folder, Color(0xFFF9A825))
                    }
                )
                entry.isDirectory() -> Icon(
                    Icons.Default.Folder,
                    contentDescription = null,
                    tint = Color(0xFFF9A825),
                    modifier = Modifier.size(32.dp)
                )
                entry.isImage() -> AsyncImage(
                    model = thumbnailUrl(),
                    contentDescription = entry.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                entry.isVideo() -> SubcomposeAsyncImage(
                    model = thumbnailUrl(),
                    contentDescription = entry.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Movie,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    },
                    error = {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.Movie,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                )
                else -> Icon(
                    Icons.AutoMirrored.Filled.InsertDriveFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(30.dp)
                )
            }
            if (entry.isVideo()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.28f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = "播放",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                entry.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            if (!actionsEnabled && entry.isDirectory()) {
                Text(
                    "共享目录 · 点击进入",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        entry.fileTypeLabel(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                    if (!entry.isDirectory()) {
                        Text(
                            "  ·  ",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            formatSize(entry.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    Text(
                        "  ·  ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        formatModifiedTime(entry.lastModified),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }
            if (isCrossRoot) {
                Text(
                    "共享目录：${entry.root}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (actionsEnabled && !selectionMode && (!entry.isDirectory() || canDelete)) {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                }
                EntryActionMenu(
                    entry = entry,
                    expanded = menuExpanded,
                    canEditCover = canEditCover,
                    canDelete = canDelete,
                    onDismiss = { menuExpanded = false },
                    onViewImage = onViewImage,
                    onPlayVideo = onPlayVideo,
                    onEditCover = onEditCover,
                    onDownload = onDownload,
                    onDelete = onDelete
                )
            }
        }
    }
}

@Composable
private fun FileListFooter(
    loadingMore: Boolean,
    hasMore: Boolean,
    total: Long,
    entryCount: Int,
    onLoadMore: () -> Unit
) {
    when {
        loadingMore -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        hasMore -> TextButton(
            onClick = onLoadMore,
            modifier = Modifier.fillMaxWidth()
        ) { Text("加载更多") }
        entryCount > 20 -> Text(
            "已加载全部 $total 项",
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileCard(
    entry: FileEntry,
    thumbnailUrl: () -> String,
    folderThumbnailsEnabled: Boolean,
    isCrossRoot: Boolean,
    actionsEnabled: Boolean,
    canEditCover: Boolean,
    canDelete: Boolean,
    onClick: () -> Unit,
    onViewImage: () -> Unit,
    onPlayVideo: () -> Unit,
    onEditCover: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    selectable: Boolean = true,
    onToggleSelect: () -> Unit = {},
    onLongClick: () -> Unit = {}
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val metaText = if (!actionsEnabled && entry.isDirectory()) {
        "共享目录 · 点击进入"
    } else {
        buildString {
            append(entry.fileTypeLabel())
            if (!entry.isDirectory()) {
                append(" · ")
                append(formatSize(entry.size))
            }
            append(" · ")
            append(formatModifiedTime(entry.lastModified))
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f)
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
            }
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClickLabel = if (selectionMode) "选择" else "打开",
                    onLongClickLabel = "多选",
                    onLongClick = onLongClick,
                    onClick = onClick
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.35f)
                    .background(
                        if (entry.isDirectory()) {
                            Brush.linearGradient(
                                listOf(Color(0xFFEFF6FF), Color(0xFFDBEAFE))
                            )
                        } else {
                            Brush.linearGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f)
                                )
                            )
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selectionMode) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp),
                        shape = CircleShape,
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
                when {
                    entry.isDirectory() && folderThumbnailsEnabled && entry.path.isNotBlank() -> SubcomposeAsyncImage(
                        model = thumbnailUrl(),
                        contentDescription = entry.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        loading = {
                            ThumbnailPlaceholder(Icons.Default.Folder, Color(0xFFF9A825))
                        },
                        error = {
                            ThumbnailPlaceholder(Icons.Default.Folder, Color(0xFFF9A825))
                        }
                    )
                    entry.isDirectory() -> Icon(
                        Icons.Default.Folder,
                        contentDescription = null,
                        tint = Color(0xFFF9A825),
                        modifier = Modifier.size(48.dp)
                    )
                    entry.isImage() -> SubcomposeAsyncImage(
                        model = thumbnailUrl(),
                        contentDescription = entry.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        loading = {
                            ThumbnailPlaceholder(
                                Icons.Default.Photo,
                                MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        error = {
                            ThumbnailPlaceholder(
                                Icons.Default.Photo,
                                MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    )
                    entry.isVideo() -> SubcomposeAsyncImage(
                        model = thumbnailUrl(),
                        contentDescription = entry.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                        loading = {
                            ThumbnailPlaceholder(
                                Icons.Default.Movie,
                                MaterialTheme.colorScheme.primary
                            )
                        },
                        error = {
                            ThumbnailPlaceholder(
                                Icons.Default.Movie,
                                MaterialTheme.colorScheme.primary
                            )
                        }
                    )
                    else -> Icon(
                        Icons.AutoMirrored.Filled.InsertDriveFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(42.dp)
                    )
                }
                if (entry.isVideo()) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.56f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.PlayArrow,
                            contentDescription = "播放",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                if (actionsEnabled && !selectionMode && (!entry.isDirectory() || canDelete)) {
                    Box(modifier = Modifier.align(Alignment.TopEnd)) {
                        IconButton(onClick = { menuExpanded = true }) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                                tonalElevation = 1.dp
                            ) {
                                Box(
                                    modifier = Modifier.size(30.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.MoreVert,
                                        contentDescription = "更多操作",
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        EntryActionMenu(
                            entry = entry,
                            expanded = menuExpanded,
                            canEditCover = canEditCover,
                            canDelete = canDelete,
                            onDismiss = { menuExpanded = false },
                            onViewImage = onViewImage,
                            onPlayVideo = onPlayVideo,
                            onEditCover = onEditCover,
                            onDownload = onDownload,
                            onDelete = onDelete
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    entry.name,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 18.sp),
                    fontWeight = FontWeight.Medium,
                    minLines = 2,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    metaText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isCrossRoot) {
                    Text(
                        "共享目录：${entry.root}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun ThumbnailPlaceholder(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(38.dp)
        )
    }
}

@Composable
private fun EntryActionMenu(
    entry: FileEntry,
    expanded: Boolean,
    canEditCover: Boolean,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onViewImage: () -> Unit,
    onPlayVideo: () -> Unit,
    onEditCover: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        if (!entry.isDirectory()) {
            if (entry.isImage()) {
                DropdownMenuItem(
                    text = { Text("查看图片") },
                    leadingIcon = { Icon(Icons.Default.Photo, contentDescription = null) },
                    onClick = {
                        onDismiss()
                        onViewImage()
                    }
                )
            }
            if (entry.isVideo()) {
                DropdownMenuItem(
                    text = { Text("播放视频") },
                    leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                    onClick = {
                        onDismiss()
                        onPlayVideo()
                    }
                )
                if (canEditCover) {
                    DropdownMenuItem(
                        text = { Text("调整视频封面") },
                        leadingIcon = { Icon(Icons.Default.Photo, contentDescription = null) },
                        onClick = {
                            onDismiss()
                            onEditCover()
                        }
                    )
                }
            }
            DropdownMenuItem(
                text = { Text("下载到本地") },
                leadingIcon = { Icon(Icons.Default.Download, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onDownload()
                }
            )
        }
        if (canDelete) {
            DropdownMenuItem(
                text = { Text("删除") },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onDelete()
                }
            )
        }
    }
}

@Composable
private fun VideoCoverDialog(
    entry: FileEntry,
    previewUrl: String,
    viewModel: AppViewModel,
    onDismiss: () -> Unit
) {
    var timeInput by remember(entry.root, entry.path) { mutableStateOf("") }
    var info by remember(entry.root, entry.path) { mutableStateOf<ThumbnailInfo?>(null) }
    var loadingMeta by remember(entry.root, entry.path) { mutableStateOf(true) }
    var refreshing by remember(entry.root, entry.path) { mutableStateOf(false) }
    var error by remember(entry.root, entry.path) { mutableStateOf<String?>(null) }

    LaunchedEffect(entry.root, entry.path) {
        loadingMeta = true
        viewModel.loadThumbnailMeta(entry) { result ->
            loadingMeta = false
            result.onSuccess { meta ->
                info = meta
                if (meta.customTime && meta.frameTimeSeconds != null) {
                    timeInput = formatThumbSeconds(meta.frameTimeSeconds)
                }
            }.onFailure { error = it.message ?: "读取封面信息失败" }
        }
    }

    val statusText = when {
        loadingMeta -> "正在读取封面信息…"
        info == null -> ""
        info?.status == "MISSING" -> "尚未生成封面"
        info?.status != "READY" -> "当前封面生成失败，可以重新抽帧或指定抽帧时间"
        info?.customTime == true && info?.frameTimeSeconds != null ->
            "当前封面：手动抽帧 · ${formatThumbSeconds(info!!.frameTimeSeconds!!)} 秒"
        info?.frameTimeSeconds != null ->
            "当前封面：自动抽帧 · 实际约 ${formatThumbSeconds(info!!.frameTimeSeconds!!)} 秒处"
        else -> "当前封面：自动抽帧"
    }

    fun startRefresh(auto: Boolean) {
        if (refreshing || loadingMeta) return
        var timeSeconds: Double? = null
        if (!auto) {
            val raw = timeInput.trim()
            if (raw.isNotEmpty()) {
                val parsed = raw.toDoubleOrNull()
                if (parsed == null || !parsed.isFinite() || parsed < 0.0) {
                    error = "抽帧时间请输入不小于 0 的秒数，留空表示自动抽帧"
                    return
                }
                if (parsed > 2_592_000.0) {
                    error = "抽帧时间不能超过 2592000 秒（30 天）"
                    return
                }
                timeSeconds = parsed
            }
        }
        refreshing = true
        error = null
        viewModel.refreshThumbnail(entry, timeSeconds) { result ->
            refreshing = false
            result.onSuccess { updated ->
                info = updated
                if (auto) timeInput = ""
                onDismiss()
            }.onFailure { error = it.message ?: "重新抽帧失败，请尝试其他时间" }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!refreshing) onDismiss() },
        title = { Text("调整视频封面") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    entry.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0xFF0F172A)),
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = previewUrl,
                        contentDescription = "视频封面预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (refreshing) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                if (statusText.isNotBlank()) {
                    Text(
                        statusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = timeInput,
                    onValueChange = {
                        timeInput = it
                        error = null
                    },
                    label = { Text("抽帧时间（秒）") },
                    placeholder = {
                        Text("留空 = 自动抽帧（约第 1 秒）", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    singleLine = true,
                    enabled = !refreshing,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "0 表示第一帧；留空由系统自动选帧。指定时间抽帧失败时不会覆盖已有封面；超出时长可能取到最后一帧。当前主要支持 H.264 编码的常见视频格式。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    onClick = { startRefresh(true) },
                    enabled = !refreshing && !loadingMeta,
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Text("恢复自动抽帧")
                }
                if (!error.isNullOrBlank()) {
                    Text(
                        error ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { startRefresh(false) },
                enabled = !refreshing && !loadingMeta
            ) {
                Text(if (refreshing) "抽帧中…" else "重新抽帧")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !refreshing) {
                Text("取消")
            }
        }
    )
}

private fun formatThumbSeconds(seconds: Double): String =
    BigDecimal.valueOf(seconds).stripTrailingZeros().toPlainString()

@Composable
private fun NewFolderDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, (Result<Unit>) -> Unit) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("新建文件夹") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    label = { Text("文件夹名称") },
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
                enabled = !saving && name.isNotBlank(),
                onClick = {
                    saving = true
                    error = null
                    onConfirm(name) { result ->
                        saving = false
                        result.onFailure { error = it.message ?: "创建失败" }
                    }
                }
            ) {
                if (saving) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text("创建")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("取消") }
        }
    )
}

@Composable
private fun DeleteFileDialog(
    entry: FileEntry,
    recursive: Boolean,
    onRecursiveChange: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: ((Result<Unit>) -> Unit) -> Unit
) {
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text("确认删除") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("确定删除“${entry.name}”吗？")
                if (entry.isDirectory()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !deleting) { onRecursiveChange(!recursive) },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = recursive,
                            onCheckedChange = { onRecursiveChange(it) },
                            enabled = !deleting
                        )
                        Text("强制递归删除", fontWeight = FontWeight.Medium)
                    }
                    Text(
                        if (recursive) {
                            "将递归删除该文件夹及其中全部内容，删除后无法恢复。"
                        } else {
                            "不勾选时只能删除空文件夹；非空文件夹会提示错误，可勾选递归删除后重试。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (recursive) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                } else {
                    Text(
                        "文件删除后无法恢复。",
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
                enabled = !deleting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                onClick = {
                    deleting = true
                    error = null
                    onConfirm { result ->
                        deleting = false
                        result.onFailure { error = it.message ?: "删除失败" }
                    }
                }
            ) {
                if (deleting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (entry.isDirectory() && recursive) "递归删除" else "删除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !deleting) { Text("取消") }
        }
    )
}

@Composable
private fun BatchDeleteDialog(
    entries: List<FileEntry>,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, (Result<BatchDeleteResponse>) -> Unit) -> Unit
) {
    var recursive by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val hasDirectory = entries.any { it.isDirectory() }
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text("确认批量删除") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("确定删除所选的 ${entries.size} 项吗？删除后无法恢复。")
                Text(
                    entries.take(5).joinToString("、") { it.name } +
                        if (entries.size > 5) " 等 ${entries.size} 项" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                if (hasDirectory) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !deleting) { recursive = !recursive },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = recursive,
                            onCheckedChange = { recursive = it },
                            enabled = !deleting
                        )
                        Text("强制递归删除所选文件夹", fontWeight = FontWeight.Medium)
                    }
                    Text(
                        if (recursive) {
                            "将递归删除所选文件夹及其中全部内容（不可恢复）。"
                        } else {
                            "未勾选时，非空文件夹会保留并作为失败项返回。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (recursive) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                if (!error.isNullOrBlank()) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !deleting && entries.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                onClick = {
                    deleting = true
                    error = null
                    onConfirm(recursive) { result ->
                        deleting = false
                        result.onFailure { error = it.message ?: "批量删除失败" }
                    }
                }
            ) {
                if (deleting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (recursive && hasDirectory) "递归删除" else "删除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !deleting) { Text("取消") }
        }
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun browserSelectionKey(entry: FileEntry): String =
    "${entry.root}\u0000${entry.path}\u0000${entry.type}"

private fun rootAllows(roots: List<RootInfo>, authEnabled: Boolean, rootName: String?, permission: String): Boolean {
    if (!authEnabled) return true
    val root = roots.firstOrNull { it.name == rootName } ?: return false
    return root.permissions.contains(permission)
}

private fun scopeChipLabel(scope: String): String = when (scope) {
    "subtree" -> "含子目录"
    "all" -> "全部目录"
    else -> "当前目录"
}

private fun sortChipLabel(sort: String): String = when (sort) {
    "size" -> "大小"
    "modified" -> "时间"
    "type" -> "类型"
    else -> "名称"
}