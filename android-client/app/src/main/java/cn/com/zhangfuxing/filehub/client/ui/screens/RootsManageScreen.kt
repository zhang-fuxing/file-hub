package cn.com.zhangfuxing.filehub.client.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import cn.com.zhangfuxing.filehub.client.data.RootChangeResult
import cn.com.zhangfuxing.filehub.client.data.RootInfo
import cn.com.zhangfuxing.filehub.client.ui.AppViewModel

private data class RootFormState(
    val editingName: String? = null,
    val name: String = "",
    val path: String = "",
    val missingPolicy: String = "fail"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RootsManageScreen(
    viewModel: AppViewModel,
    onBack: () -> Unit
) {
    val state by viewModel.browser.collectAsState()
    var refreshing by remember { mutableStateOf(false) }
    var formState by remember { mutableStateOf<RootFormState?>(null) }
    var deleteTarget by remember { mutableStateOf<RootInfo?>(null) }

    LaunchedEffect(Unit) {
        refreshing = true
        viewModel.refreshRootsOnly()
        refreshing = false
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("共享目录管理") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                )
            )
        },
        floatingActionButton = {
            if (state.rootOptions.dynamicEnabled) {
                ExtendedFloatingActionButton(
                    onClick = {
                        formState = RootFormState()
                    },
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("新增共享目录") }
                )
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (state.rootOptions.dynamicEnabled) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.90f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.90f)
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            if (state.rootOptions.dynamicEnabled) "动态共享目录已开启" else "动态共享目录未开启",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (state.rootOptions.dynamicEnabled) {
                                "application.yml 中的静态目录只读；页面新增的目录可修改或删除。修改/删除目录会使旧下载短链失效，并清理该目录未完成的上传临时文件，不会删除业务文件。"
                            } else {
                                "当前仅展示 application.yml 中的静态共享目录且不可修改。如需在手机上增删改目录，请在服务端 application.yml 开启 file-hub.dynamic-roots.enabled=true 后重启服务。"
                            },
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (state.rootOptions.dynamicRootsFile.isNotBlank()) {
                            Text(
                                "动态配置文件：${state.rootOptions.dynamicRootsFile}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (state.roots.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (state.loading) {
                                CircularProgressIndicator()
                                Spacer(Modifier.size(10.dp))
                                Text("正在加载共享目录…")
                            } else {
                                Text("暂无共享目录", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                TextButton(onClick = { viewModel.refreshRootsOnly() }) { Text("刷新") }
                            }
                        }
                    }
                }
            }

            items(state.roots, key = { it.name }) { root ->
                RootCard(
                    root = root,
                    onEdit = {
                        formState = RootFormState(
                            editingName = root.name,
                            name = root.name,
                            path = root.path,
                            missingPolicy = root.missingPolicy.ifBlank { "fail" }
                        )
                    },
                    onDelete = { deleteTarget = root }
                )
            }

            item { Spacer(Modifier.size(80.dp)) }
        }
    }

    formState?.let { initial ->
        RootFormDialog(
            initial = initial,
            onDismiss = { formState = null },
            onConfirm = { form, resultCallback ->
                if (form.editingName == null) {
                    viewModel.addRoot(form.name, form.path, form.missingPolicy) { result ->
                        resultCallback(result)
                        if (result.isSuccess) {
                            formState = null
                        }
                    }
                } else {
                    viewModel.updateRoot(form.editingName, form.path, form.missingPolicy) { result ->
                        resultCallback(result)
                        if (result.isSuccess) {
                            formState = null
                        }
                    }
                }
            }
        )
    }

    deleteTarget?.let { target ->
        DeleteRootDialog(
            root = target,
            onDismiss = { deleteTarget = null },
            onConfirm = { resultCallback ->
                viewModel.deleteRoot(target.name) { result ->
                    resultCallback(result)
                    if (result.isSuccess) {
                        deleteTarget = null
                    }
                }
            }
        )
    }
}

@Composable
private fun RootCard(
    root: RootInfo,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    root.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (root.source == "dynamic") "动态" else "静态·只读",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (root.source == "dynamic") {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            Text(
                root.path,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "缺失策略：${policyLabel(root.missingPolicy)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (root.editable) {
                    TextButton(onClick = onEdit) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("编辑")
                    }
                    TextButton(onClick = onDelete) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun RootFormDialog(
    initial: RootFormState,
    onDismiss: () -> Unit,
    onConfirm: (RootFormState, (Result<RootChangeResult>) -> Unit) -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var path by remember { mutableStateOf(initial.path) }
    var policy by remember { mutableStateOf(initial.missingPolicy.ifBlank { "fail" }) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val editing = initial.editingName != null

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(if (editing) "编辑共享目录" else "新增共享目录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    label = { Text("目录名称") },
                    enabled = !editing && !saving,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = {
                        path = it
                        error = null
                    },
                    label = { Text("服务器目录绝对路径") },
                    placeholder = { Text("例如 D:\\data\\media 或 /data/media") },
                    enabled = !saving,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "目录不存在时的策略",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("fail" to "阻止", "create" to "创建", "ignore" to "忽略").forEach { (value, label) ->
                        FilterChip(
                            selected = policy == value,
                            onClick = {
                                policy = value
                                error = null
                            },
                            label = { Text(label) },
                            enabled = !saving
                        )
                    }
                }
                Text(
                    "说明：新增或修改时目标目录必须可用；选择“创建”会自动创建目录，选择“忽略”且目录不存在也会被拒绝。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!error.isNullOrBlank()) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !saving,
                onClick = {
                    val form = RootFormState(initial.editingName, name.trim(), path.trim(), policy)
                    if (form.name.isBlank() && !editing) {
                        error = "目录名称不能为空"
                        return@Button
                    }
                    if (form.path.isBlank()) {
                        error = "目录路径不能为空"
                        return@Button
                    }
                    saving = true
                    error = null
                    onConfirm(form) { result ->
                        saving = false
                        result.onFailure { error = it.message ?: "操作失败" }
                    }
                }
            ) {
                if (saving) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (editing) "保存" else "创建")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("取消") }
        }
    )
}

@Composable
private fun DeleteRootDialog(
    root: RootInfo,
    onDismiss: () -> Unit,
    onConfirm: ((Result<RootChangeResult>) -> Unit) -> Unit
) {
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text("确认删除共享目录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("确定删除动态共享目录“${root.name}”吗？")
                Text(
                    "删除后将立即：\n• 删除该目录关联的全部下载短链映射，旧短链失效\n• 报错并清理未完成的上传任务与临时文件\n• 不会删除该目录中的业务文件",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!error.isNullOrBlank()) {
                    Text(error ?: "", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !deleting,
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
                Text("删除")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !deleting) { Text("取消") }
        }
    )
}

private fun policyLabel(policy: String): String = when (policy) {
    "create" -> "create（自动创建）"
    "ignore" -> "ignore（忽略缺失）"
    else -> "fail（阻止启动）"
}