package cn.com.zhangfuxing.filehub.client.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SystemUpdate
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
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.draw.rotate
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
import cn.com.zhangfuxing.filehub.client.util.SearchFilters
import cn.com.zhangfuxing.filehub.client.util.SearchHistoryEntry
import cn.com.zhangfuxing.filehub.client.util.buildBrowseScrollKey
import cn.com.zhangfuxing.filehub.client.util.formatModifiedShort
import cn.com.zhangfuxing.filehub.client.util.parentPath
import cn.com.zhangfuxing.filehub.client.util.FILE_TYPE_FILTER_OPTIONS
import cn.com.zhangfuxing.filehub.client.util.fileTypeChipLabel
import cn.com.zhangfuxing.filehub.client.util.fileTypeLabel
import cn.com.zhangfuxing.filehub.client.util.formatSize
import cn.com.zhangfuxing.filehub.client.util.isArchive
import cn.com.zhangfuxing.filehub.client.util.isAudio
import cn.com.zhangfuxing.filehub.client.util.isDirectory
import cn.com.zhangfuxing.filehub.client.util.isExternalDocument
import cn.com.zhangfuxing.filehub.client.util.isImage
import cn.com.zhangfuxing.filehub.client.util.isTextPreviewable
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
    val favorites by viewModel.favorites.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val searchHistory by viewModel.searchHistory.collectAsState()
    val favoriteKeys = remember(favorites) {
        favorites.map { "${it.root}\u0000${it.path}" }.toSet()
    }

    val activeScrollKey = buildBrowseScrollKey(
        server = baseUrl,
        root = state.selectedRoot,
        path = state.path,
        keyword = state.keyword,
        scope = state.scope,
        sort = state.sort,
        order = state.order,
        mode = viewMode,
        fileType = state.fileType,
        sizePreset = state.sizePreset,
        timePreset = state.timePreset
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
    var sizeMenuExpanded by remember { mutableStateOf(false) }
    var timeMenuExpanded by remember { mutableStateOf(false) }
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
    var renameTarget by remember { mutableStateOf<FileEntry?>(null) }
    var extractTarget by remember { mutableStateOf<FileEntry?>(null) }
    var moveCopyRequest by remember { mutableStateOf<Pair<TransferMode, List<FileEntry>>?>(null) }
    var showShareDialog by remember { mutableStateOf(false) }
    var shareTarget by remember { mutableStateOf<FileEntry?>(null) }
    var showTrashDialog by remember { mutableStateOf(false) }
    var showFavoritesDialog by remember { mutableStateOf(false) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var fabExpanded by remember { mutableStateOf(false) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }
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
    LaunchedEffect(
        state.selectedRoot,
        state.path,
        state.keyword,
        state.scope,
        state.fileType,
        state.sizePreset,
        state.timePreset,
        state.sort,
        state.order
    ) {
        selectionMode = false
        selectedKeys = emptySet()
        fabExpanded = false
        overflowMenuExpanded = false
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
    // 进入多选或打开搜索时收起右下角 FAB 的展开菜单，避免遮挡
    LaunchedEffect(selectionMode, showSearch) {
        if (selectionMode || showSearch) {
            fabExpanded = false
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            val allSelected = selectableEntries.isNotEmpty() &&
                selectableEntries.all { browserSelectionKey(it) in selectedKeys }
            val toggleSelectAll: () -> Unit = {
                selectedKeys = if (allSelected) {
                    emptySet()
                } else {
                    selectableEntries.map { browserSelectionKey(it) }.toSet()
                }
            }
            TopAppBar(
                title = {
                    Text(
                        if (selectionMode) "已选 ${selectedEntries.size} 项" else "文件管理",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    // 多选模式：左侧关闭退出，顶栏换成主题色底，提示当前处于多选状态
                    if (selectionMode) {
                        IconButton(onClick = exitSelection) {
                            Icon(Icons.Default.Close, contentDescription = "退出多选")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (selectionMode) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                    },
                    titleContentColor = if (selectionMode) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    navigationIconContentColor = if (selectionMode) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    actionIconContentColor = if (selectionMode) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                ),
                actions = {
                    if (selectionMode) {
                        TextButton(
                            onClick = toggleSelectAll,
                            enabled = selectableEntries.isNotEmpty(),
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Text(if (allSelected) "取消全选" else "全选")
                        }
                    } else {
                        // 顶栏只保留 传输 / 搜索 / 更多 三个入口，其余收进「更多」菜单，避免标题被挤换行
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
                        Box {
                            IconButton(onClick = { overflowMenuExpanded = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "更多")
                            }
                            DropdownMenu(
                                expanded = overflowMenuExpanded,
                                onDismissRequest = { overflowMenuExpanded = false }
                            ) {
                                // 长按条目是主要入口，这里保留备选入口（无障碍/可发现性）
                                if (selectableEntries.isNotEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("多选批量删除") },
                                        leadingIcon = {
                                            Icon(Icons.Default.CheckCircle, contentDescription = null)
                                        },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            selectionMode = true
                                            selectedKeys = emptySet()
                                        }
                                    )
                                    HorizontalDivider()
                                }
                                DropdownMenuItem(
                                    text = { Text("我的收藏") },
                                    leadingIcon = {
                                        Icon(Icons.Default.Star, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        showFavoritesDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("回收站") },
                                    leadingIcon = {
                                        Icon(Icons.Default.RestoreFromTrash, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        showTrashDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("分享管理") },
                                    leadingIcon = {
                                        Icon(Icons.Default.Share, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        shareTarget = null
                                        showShareDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("检查更新") },
                                    leadingIcon = {
                                        Icon(Icons.Default.SystemUpdate, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        showUpdateDialog = true
                                        val current = viewModel.updateState.value
                                        if (!current.downloading && current.apkPath == null) {
                                            viewModel.checkForUpdate(manual = true)
                                        }
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("外观与背景") },
                                    leadingIcon = {
                                        Icon(Icons.Default.Palette, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        onOpenAppearance()
                                    }
                                )
                                if (isAdmin) {
                                    DropdownMenuItem(
                                        text = { Text("管理共享目录") },
                                        leadingIcon = {
                                            Icon(Icons.Default.FolderOpen, contentDescription = null)
                                        },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            onOpenRootsManage()
                                        }
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text("服务器设置") },
                                    leadingIcon = {
                                        Icon(Icons.Default.Settings, contentDescription = null)
                                    },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        onOpenSettings()
                                    }
                                )
                                if (auth.enabled && auth.user != null) {
                                    DropdownMenuItem(
                                        text = { Text("退出登录") },
                                        leadingIcon = {
                                            Icon(
                                                Icons.AutoMirrored.Filled.Logout,
                                                contentDescription = null
                                            )
                                        },
                                        onClick = {
                                            overflowMenuExpanded = false
                                            viewModel.logout()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            // 多选模式：底部固定操作栏，拇指可直接点「删除所选」
            if (selectionMode) {
                SelectionActionBar(
                    selectedCount = selectedEntries.size,
                    onMove = { moveCopyRequest = TransferMode.MOVE to selectedEntries },
                    onCopy = { moveCopyRequest = TransferMode.COPY to selectedEntries },
                    onArchive = { viewModel.archiveEntries(selectedEntries) },
                    onDelete = { showBatchDeleteDialog = true }
                )
            }
        },
        floatingActionButton = {
            // 新建/上传收进右下角 FAB；虚拟根目录或无写权限、多选模式下不显示
            if (canWriteCurrent && !selectionMode) {
                CreateFab(
                    expanded = fabExpanded,
                    onToggle = { fabExpanded = !fabExpanded },
                    onNewFolder = {
                        fabExpanded = false
                        showNewFolderDialog = true
                    },
                    onUploadFiles = {
                        fabExpanded = false
                        filePicker.launch(arrayOf("*/*"))
                    },
                    onUploadFolder = {
                        fabExpanded = false
                        folderPicker.launch(null)
                    }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 顶部只有一条工具条：面包屑 + 排序/升降序 + 列表/卡片切换；新建与上传在右下角 FAB
            if (!selectionMode) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                    tonalElevation = 1.dp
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
                                modifier = Modifier.height(36.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    sortChipLabel(state.sort),
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Icon(
                                    Icons.Default.ArrowDropDown,
                                    contentDescription = "排序方式",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = sortMenuExpanded,
                                onDismissRequest = { sortMenuExpanded = false }
                            ) {
                                SORT_OPTIONS.forEach { (value, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label) },
                                        trailingIcon = {
                                            if (state.sort == value) {
                                                Icon(
                                                    Icons.Default.Check,
                                                    contentDescription = "当前排序",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        },
                                        onClick = {
                                            sortMenuExpanded = false
                                            viewModel.updateSort(value)
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = viewModel::toggleOrder,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                if (state.order == "asc") Icons.Default.ArrowUpward else Icons.Default.ArrowDownward,
                                contentDescription = if (state.order == "asc") "升序，点击切换降序" else "降序，点击切换升序",
                                modifier = Modifier.size(18.dp)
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
                                    fileType = state.fileType,
                                    sizePreset = state.sizePreset,
                                    timePreset = state.timePreset
                                )
                                viewModel.recordBrowserScroll(
                                    nextKey,
                                    ScrollAnchor(scrollUiState.firstVisibleIndex, 0)
                                )
                                viewModel.setBrowserViewMode(nextMode)
                            },
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                if (viewMode == BrowserViewMode.LIST) Icons.Default.GridView else Icons.AutoMirrored.Filled.ViewList,
                                contentDescription = if (viewMode == BrowserViewMode.LIST) "切换为卡片视图" else "切换为列表视图",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (!selectionMode && showSearch) {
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
                    sizePreset = state.sizePreset,
                    timePreset = state.timePreset,
                    total = state.total,
                    scopeMenuExpanded = scopeMenuExpanded,
                    scopeSelectable = state.selectedRoot != null,
                    fileTypeMenuExpanded = fileTypeMenuExpanded,
                    fileTypeSelectable = state.selectedRoot != null,
                    sizeMenuExpanded = sizeMenuExpanded,
                    timeMenuExpanded = timeMenuExpanded,
                    history = searchHistory,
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
                    },
                    onToggleSizeMenu = { sizeMenuExpanded = !sizeMenuExpanded },
                    onDismissSizeMenu = { sizeMenuExpanded = false },
                    onSelectSizePreset = {
                        sizeMenuExpanded = false
                        viewModel.updateSizePreset(it)
                    },
                    onToggleTimeMenu = { timeMenuExpanded = !timeMenuExpanded },
                    onDismissTimeMenu = { timeMenuExpanded = false },
                    onSelectTimePreset = {
                        timeMenuExpanded = false
                        viewModel.updateTimePreset(it)
                    },
                    onApplyHistory = viewModel::applySearchHistory,
                    onRemoveHistory = viewModel::removeSearchHistory,
                    onClearHistory = viewModel::clearSearchHistory
                )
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
                            entry.isAudio() -> viewModel.openAudio(entry)
                            entry.isTextPreviewable() -> viewModel.openTextPreview(entry)
                            entry.isExternalDocument() -> viewModel.openDocumentPreview(entry)
                            else -> viewModel.downloadFile(entry)
                        }
                    }
                    val requestDelete: (FileEntry) -> Unit = { entry ->
                        deleteRecursive = false
                        deleteTarget = entry
                    }
                    val requestRename: (FileEntry) -> Unit = { renameTarget = it }
                    val requestMove: (FileEntry) -> Unit = { moveCopyRequest = TransferMode.MOVE to listOf(it) }
                    val requestCopy: (FileEntry) -> Unit = { moveCopyRequest = TransferMode.COPY to listOf(it) }
                    val requestShare: (FileEntry) -> Unit = {
                        shareTarget = it
                        showShareDialog = true
                    }
                    val requestToggleFavorite: (FileEntry) -> Unit = { entry ->
                        viewModel.toggleFavorite(entry)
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
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 6.dp,
                                    bottom = if (canWriteCurrent && !selectionMode) 96.dp else 16.dp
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
                                        shape = RoundedCornerShape(14.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = if (isSelected) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surface.copy(alpha = 0.86f)
                                            }
                                        ),
                                        border = if (isSelected) {
                                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                                        } else {
                                            null
                                        },
                                        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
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
                                            canWrite = rootAllows(state.roots, auth.enabled, entry.root, "WRITE"),
                                            isFavorite = "${entry.root}\u0000${entry.path}" in favoriteKeys,
                                            selectionMode = selectionMode,
                                            selected = isSelected,
                                            selectable = canSelectEntry(entry),
                                            onClick = { handleEntryClick(entry) },
                                            onLongClick = { handleEntryLongClick(entry) },
                                            onToggleSelect = { handleEntryClick(entry) },
                                            onViewImage = { viewModel.openImage(entry) },
                                            onPlayVideo = { viewModel.openVideo(entry) },
                                            onPlayAudio = { viewModel.openAudio(entry) },
                                            onPreviewText = { viewModel.openTextPreview(entry) },
                                            onEditCover = { coverTarget = entry },
                                            onDownload = { viewModel.downloadFile(entry) },
                                            onRename = { requestRename(entry) },
                                            onMove = { requestMove(entry) },
                                            onCopy = { requestCopy(entry) },
                                            onToggleFavorite = { requestToggleFavorite(entry) },
                                            onShare = { requestShare(entry) },
                                            onExtract = { extractTarget = entry },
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
                                    start = 12.dp,
                                    end = 12.dp,
                                    top = 6.dp,
                                    bottom = if (canWriteCurrent && !selectionMode) 96.dp else 16.dp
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
                                        canWrite = rootAllows(state.roots, auth.enabled, entry.root, "WRITE"),
                                        isFavorite = "${entry.root}\u0000${entry.path}" in favoriteKeys,
                                        selectionMode = selectionMode,
                                        selected = isSelected,
                                        selectable = canSelectEntry(entry),
                                        onClick = { handleEntryClick(entry) },
                                        onLongClick = { handleEntryLongClick(entry) },
                                        onToggleSelect = { handleEntryClick(entry) },
                                        onViewImage = { viewModel.openImage(entry) },
                                        onPlayVideo = { viewModel.openVideo(entry) },
                                        onPlayAudio = { viewModel.openAudio(entry) },
                                        onPreviewText = { viewModel.openTextPreview(entry) },
                                        onEditCover = { coverTarget = entry },
                                        onDownload = { viewModel.downloadFile(entry) },
                                        onRename = { requestRename(entry) },
                                        onMove = { requestMove(entry) },
                                        onCopy = { requestCopy(entry) },
                                        onToggleFavorite = { requestToggleFavorite(entry) },
                                        onShare = { requestShare(entry) },
                                        onExtract = { extractTarget = entry },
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

    renameTarget?.let { target ->
        RenameDialog(
            entry = target,
            onDismiss = { renameTarget = null },
            onConfirm = { newName, resultCallback ->
                viewModel.renameEntry(target, newName) { result ->
                    resultCallback(result)
                    if (result.isSuccess) {
                        renameTarget = null
                    }
                }
            }
        )
    }

    extractTarget?.let { target ->
        ExtractArchiveDialog(
            entry = target,
            onDismiss = { extractTarget = null },
            onConfirm = { password, resultCallback ->
                viewModel.extractArchive(target, password) { result ->
                    resultCallback(result)
                    if (result.isSuccess) {
                        extractTarget = null
                    }
                }
            }
        )
    }

    moveCopyRequest?.let { (mode, entries) ->
        MoveCopyDialog(
            viewModel = viewModel,
            entries = entries,
            mode = mode,
            onDismiss = { moveCopyRequest = null },
            onFinished = {
                moveCopyRequest = null
                exitSelection()
            }
        )
    }

    if (showShareDialog) {
        ShareDialog(
            viewModel = viewModel,
            entry = shareTarget,
            onDismiss = {
                showShareDialog = false
                shareTarget = null
            }
        )
    }

    if (showTrashDialog) {
        TrashDialog(
            viewModel = viewModel,
            onDismiss = { showTrashDialog = false }
        )
    }

    if (showFavoritesDialog) {
        FavoritesDialog(
            favorites = favorites,
            onOpen = { item ->
                showFavoritesDialog = false
                viewModel.openFavorite(item)
            },
            onRemove = { item -> viewModel.removeFavoriteItem(item) },
            onDismiss = { showFavoritesDialog = false }
        )
    }

    if (showUpdateDialog) {
        UpdateDialog(
            viewModel = viewModel,
            state = updateState,
            currentVersion = viewModel.currentVersionName(),
            onDismiss = {
                showUpdateDialog = false
                viewModel.resetUpdateDialogState()
            }
        )
    }

    LaunchedEffect(updateState.hasUpdate) {
        if (updateState.hasUpdate && updateState.info != null) {
            showUpdateDialog = true
        }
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
    val scrollState = rememberScrollState()
    // 路径变化后滚动到最右侧，保证当前所在目录始终可见
    LaunchedEffect(rootName, path, scrollState.maxValue) {
        if (scrollState.maxValue > 0) {
            scrollState.scrollTo(scrollState.maxValue)
        }
    }
    Row(
        modifier = modifier
            .horizontalScroll(scrollState)
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BreadcrumbText(
            text = "根目录",
            active = rootName == null,
            onClick = onNavigateRoot
        )
        if (rootName != null) {
            BreadcrumbChevron()
            BreadcrumbText(
                text = rootName,
                active = segments.isEmpty(),
                onClick = { onNavigate("") }
            )
            var accumulated = ""
            segments.forEach { segment ->
                accumulated = joinPath(accumulated, segment)
                val target = accumulated
                BreadcrumbChevron()
                BreadcrumbText(
                    text = segment,
                    active = target == path.trim('/'),
                    onClick = { onNavigate(target) }
                )
            }
        }
    }
}

@Composable
private fun BreadcrumbText(
    text: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Text(
        text = text,
        maxLines = 1,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp)
    )
}

@Composable
private fun BreadcrumbChevron() {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.size(14.dp)
    )
}

/** 多选模式底部操作栏：移动 / 复制 / 打包下载 / 删除所选，拇指可达。 */
@Composable
private fun SelectionActionBar(
    selectedCount: Int,
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit
) {
    val enabled = selectedCount > 0
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
        tonalElevation = 3.dp,
        shadowElevation = 12.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SelectionActionItem(
                label = "移动",
                icon = Icons.AutoMirrored.Filled.DriveFileMove,
                enabled = enabled,
                onClick = onMove,
                modifier = Modifier.weight(1f)
            )
            SelectionActionItem(
                label = "复制",
                icon = Icons.Default.ContentCopy,
                enabled = enabled,
                onClick = onCopy,
                modifier = Modifier.weight(1f)
            )
            SelectionActionItem(
                label = "打包下载",
                icon = Icons.Default.FolderZip,
                enabled = enabled,
                onClick = onArchive,
                modifier = Modifier.weight(1f)
            )
            SelectionActionItem(
                label = if (enabled) "删除($selectedCount)" else "删除",
                icon = Icons.Default.Delete,
                enabled = enabled,
                onClick = onDelete,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SelectionActionItem(
    label: String,
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    val contentColor = if (enabled) tint else tint.copy(alpha = 0.38f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(icon, contentDescription = label, tint = contentColor, modifier = Modifier.size(22.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** 右下角可展开 FAB：新建文件夹 / 上传文件 / 上传文件夹。 */
@Composable
private fun CreateFab(
    expanded: Boolean,
    onToggle: () -> Unit,
    onNewFolder: () -> Unit,
    onUploadFiles: () -> Unit,
    onUploadFolder: () -> Unit
) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 45f else 0f,
        label = "createFabRotation"
    )
    Column(
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 }
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FabAction(
                    label = "新建文件夹",
                    icon = Icons.Default.CreateNewFolder,
                    onClick = onNewFolder
                )
                FabAction(
                    label = "上传文件",
                    icon = Icons.Default.Upload,
                    onClick = onUploadFiles
                )
                FabAction(
                    label = "上传文件夹",
                    icon = Icons.Default.FolderOpen,
                    onClick = onUploadFolder
                )
            }
        }
        FloatingActionButton(
            onClick = onToggle,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        ) {
            Icon(
                Icons.Default.Add,
                contentDescription = if (expanded) "收起新建与上传" else "新建或上传",
                modifier = Modifier.rotate(rotation)
            )
        }
    }
}

@Composable
private fun FabAction(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(start = 8.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            tonalElevation = 2.dp,
            shadowElevation = 2.dp
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        SmallFloatingActionButton(
            onClick = onClick,
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun SearchPanel(
    keyword: String,
    scope: String,
    fileType: String,
    sizePreset: String,
    timePreset: String,
    total: Long,
    scopeMenuExpanded: Boolean,
    scopeSelectable: Boolean,
    fileTypeMenuExpanded: Boolean,
    fileTypeSelectable: Boolean,
    sizeMenuExpanded: Boolean,
    timeMenuExpanded: Boolean,
    history: List<SearchHistoryEntry>,
    onKeywordChange: (String) -> Unit,
    onSubmitSearch: () -> Unit,
    onClearSearch: () -> Unit,
    onToggleScopeMenu: () -> Unit,
    onDismissScopeMenu: () -> Unit,
    onSelectScope: (String) -> Unit,
    onToggleFileTypeMenu: () -> Unit,
    onDismissFileTypeMenu: () -> Unit,
    onSelectFileType: (String) -> Unit,
    onToggleSizeMenu: () -> Unit,
    onDismissSizeMenu: () -> Unit,
    onSelectSizePreset: (String) -> Unit,
    onToggleTimeMenu: () -> Unit,
    onDismissTimeMenu: () -> Unit,
    onSelectTimePreset: (String) -> Unit,
    onApplyHistory: (SearchHistoryEntry) -> Unit,
    onRemoveHistory: (SearchHistoryEntry) -> Unit,
    onClearHistory: () -> Unit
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
            Box {
                OutlinedButton(
                    onClick = onToggleSizeMenu,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        "大小: ${SearchFilters.sizeLabel(sizePreset)}",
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
                    expanded = sizeMenuExpanded,
                    onDismissRequest = onDismissSizeMenu
                ) {
                    SearchFilters.sizePresets.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.label) },
                            onClick = { onSelectSizePreset(preset.id) }
                        )
                    }
                }
            }
            Box {
                OutlinedButton(
                    onClick = onToggleTimeMenu,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        "时间: ${SearchFilters.timeLabel(timePreset)}",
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
                    expanded = timeMenuExpanded,
                    onDismissRequest = onDismissTimeMenu
                ) {
                    SearchFilters.timePresets.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.label) },
                            onClick = { onSelectTimePreset(preset.id) }
                        )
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
        if (history.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "最近搜索",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                history.forEach { entry ->
                    SuggestionChip(
                        onClick = { onApplyHistory(entry) },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(entry.keyword, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.width(2.dp))
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "删除历史记录 ${entry.keyword}",
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { onRemoveHistory(entry) }
                                )
                            }
                        }
                    )
                }
                TextButton(onClick = onClearHistory) {
                    Text("清空历史", maxLines = 1)
                }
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
    canWrite: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onViewImage: () -> Unit,
    onPlayVideo: () -> Unit,
    onPlayAudio: () -> Unit,
    onPreviewText: () -> Unit,
    onEditCover: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onExtract: () -> Unit,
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
            .padding(start = 12.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Checkbox(
                checked = selected,
                onCheckedChange = { if (selectable) onToggleSelect() },
                enabled = selectable,
                modifier = Modifier.padding(end = 2.dp)
            )
        }
        Box(
            modifier = Modifier
                .size(46.dp)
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
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(2.dp))
            if (!actionsEnabled && entry.isDirectory()) {
                Text(
                    "共享目录 · 点击进入",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            } else {
                // 一行元信息：类型 · 大小 · 简短日期（同年只显示 MM-dd，避免被截断成 "2026-..."）
                Text(
                    buildString {
                        append(entry.fileTypeLabel())
                        if (!entry.isDirectory()) {
                            append(" · ")
                            append(formatSize(entry.size))
                        }
                        val shortDate = formatModifiedShort(entry.lastModified)
                        if (shortDate.isNotEmpty()) {
                            append(" · ")
                            append(shortDate)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isCrossRoot) {
                Text(
                    "共享目录：${entry.root}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (actionsEnabled && !selectionMode && (!entry.isDirectory() || canDelete || canWrite)) {
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                }
                EntryActionMenu(
                    entry = entry,
                    expanded = menuExpanded,
                    canEditCover = canEditCover,
                    canDelete = canDelete,
                    canWrite = canWrite,
                    isFavorite = isFavorite,
                    onDismiss = { menuExpanded = false },
                    onViewImage = onViewImage,
                    onPlayVideo = onPlayVideo,
                    onPlayAudio = onPlayAudio,
                    onPreviewText = onPreviewText,
                    onEditCover = onEditCover,
                    onDownload = onDownload,
                    onRename = onRename,
                    onMove = onMove,
                    onCopy = onCopy,
                    onToggleFavorite = onToggleFavorite,
                    onShare = onShare,
                    onExtract = onExtract,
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
    canWrite: Boolean,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onViewImage: () -> Unit,
    onPlayVideo: () -> Unit,
    onPlayAudio: () -> Unit,
    onPreviewText: () -> Unit,
    onEditCover: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onExtract: () -> Unit,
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
            val shortDate = formatModifiedShort(entry.lastModified)
            if (shortDate.isNotEmpty()) {
                append(" · ")
                append(shortDate)
            }
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface.copy(alpha = 0.86f)
            }
        ),
        border = if (selected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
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
                if (actionsEnabled && !selectionMode && (!entry.isDirectory() || canDelete || canWrite)) {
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
                            canWrite = canWrite,
                            isFavorite = isFavorite,
                            onDismiss = { menuExpanded = false },
                            onViewImage = onViewImage,
                            onPlayVideo = onPlayVideo,
                            onPlayAudio = onPlayAudio,
                            onPreviewText = onPreviewText,
                            onEditCover = onEditCover,
                            onDownload = onDownload,
                            onRename = onRename,
                            onMove = onMove,
                            onCopy = onCopy,
                            onToggleFavorite = onToggleFavorite,
                            onShare = onShare,
                            onExtract = onExtract,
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
    canWrite: Boolean,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onViewImage: () -> Unit,
    onPlayVideo: () -> Unit,
    onPlayAudio: () -> Unit,
    onPreviewText: () -> Unit,
    onEditCover: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onCopy: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onExtract: () -> Unit,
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
            if (entry.isAudio()) {
                DropdownMenuItem(
                    text = { Text("播放音频") },
                    leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                    onClick = {
                        onDismiss()
                        onPlayAudio()
                    }
                )
            }
            if (entry.isTextPreviewable()) {
                DropdownMenuItem(
                    text = { Text("预览文本") },
                    leadingIcon = {
                        Icon(Icons.AutoMirrored.Filled.InsertDriveFile, contentDescription = null)
                    },
                    onClick = {
                        onDismiss()
                        onPreviewText()
                    }
                )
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
        if (canWrite) {
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("重命名") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onRename()
                }
            )
            DropdownMenuItem(
                text = { Text("移动到…") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onMove()
                }
            )
        }
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("复制到…") },
            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
            onClick = {
                onDismiss()
                onCopy()
            }
        )
        if (entry.path.isNotBlank()) {
            DropdownMenuItem(
                text = { Text(if (isFavorite) "取消收藏" else "收藏") },
                leadingIcon = {
                    Icon(
                        if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = null
                    )
                },
                onClick = {
                    onDismiss()
                    onToggleFavorite()
                }
            )
        }
        if (!entry.isDirectory()) {
            DropdownMenuItem(
                text = { Text("分享") },
                leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onShare()
                }
            )
        }
        if (canWrite && entry.isArchive()) {
            DropdownMenuItem(
                text = { Text("解压到同名文件夹") },
                leadingIcon = { Icon(Icons.Default.FolderZip, contentDescription = null) },
                onClick = {
                    onDismiss()
                    onExtract()
                }
            )
        }
        if (canDelete) {
            HorizontalDivider()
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
                            "将递归删除该文件夹及其中全部内容；服务端开启回收站时会移入回收站，可在回收站中还原，否则无法恢复。"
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
                        "删除后将移入服务端回收站，可在回收站中还原（需服务端开启回收站）。",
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
                Text("确定删除所选的 ${entries.size} 项吗？服务端开启回收站时会移入回收站，可稍后还原。")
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
                            "将递归删除所选文件夹及其中全部内容（移入回收站或直接删除，取决于服务端回收站开关）。"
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

private val SORT_OPTIONS = listOf(
    "name" to "名称",
    "size" to "大小",
    "type" to "文件类型",
    "modified" to "修改时间"
)

private fun sortChipLabel(sort: String): String = when (sort) {
    "size" -> "大小"
    "modified" -> "时间"
    "type" -> "类型"
    else -> "名称"
}