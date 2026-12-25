package cn.com.zhangfuxing.filehub.desktop.ui.screens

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.desktop.app.AppState
import cn.com.zhangfuxing.filehub.desktop.data.RootInfo
import cn.com.zhangfuxing.filehub.desktop.ui.components.ConfirmDialog
import cn.com.zhangfuxing.filehub.desktop.ui.components.FlatChip
import cn.com.zhangfuxing.filehub.desktop.ui.components.ModalOverlay
import kotlinx.coroutines.launch

@Composable
fun RootsManageScreen(state: AppState, onBack: () -> Unit) {
    val browser by state.browser.collectAsState()
    val roots = browser.roots
    val options = browser.rootOptions
    val scope = rememberCoroutineScope()

    var editing by remember { mutableStateOf<RootInfo?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<RootInfo?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.55f))
            .padding(12.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("共享目录管理", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { state.refreshRootsOnly() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新共享目录")
                    }
                    Button(
                        onClick = { creating = true },
                        enabled = options.dynamicEnabled,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新增共享目录")
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onBack) { Text("完成") }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (options.dynamicEnabled) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                    }
                )
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        tint = if (options.dynamicEnabled) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            if (options.dynamicEnabled) "动态目录管理已开启" else "动态目录管理未开启（静态配置）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            if (options.dynamicEnabled) {
                                buildString {
                                    append("可在本页新增、编辑或删除动态共享目录。修改后会立即失效关联的分享短链，并清理未完成的上传任务。")
                                    if (options.dynamicRootsFile.isNotBlank()) {
                                        append("\n配置文件：${options.dynamicRootsFile}")
                                    }
                                }
                            } else {
                                "当前仅展示服务端配置中的静态共享目录，只读不可修改。如需在客户端管理共享目录，请在服务端配置中启用动态目录（file-hub.dynamic-roots.enabled=true）并重启服务。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Surface(
                modifier = Modifier.fillMaxWidth().weight(1f),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                tonalElevation = 1.dp
            ) {
                if (roots.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "暂无共享目录",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(roots, key = { it.name }) { root ->
                            RootCard(
                                root = root,
                                onEdit = { editing = root },
                                onDelete = { deleting = root }
                            )
                        }
                    }
                }
            }
        }

        if (creating) {
            RootFormDialog(
                state = state,
                editing = null,
                onDismiss = { creating = false }
            )
        }
        editing?.let { root ->
            RootFormDialog(
                state = state,
                editing = root,
                onDismiss = { editing = null }
            )
        }
        deleting?.let { root ->
            DeleteRootDialog(state = state, root = root, onDismiss = { deleting = null })
        }
    }
}

@Composable
private fun RootCard(root: RootInfo, onEdit: () -> Unit, onDelete: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Folder,
                    contentDescription = null,
                    tint = Color(0xFFE89A1C),
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(root.name, style = MaterialTheme.typography.titleMedium)
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (root.source.equals("dynamic", ignoreCase = true)) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        Text(
                            when (root.source.lowercase()) {
                                "static" -> "静态配置"
                                "dynamic" -> "动态管理"
                                else -> root.source
                            },
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    if (!root.editable) {
                        Text(
                            "只读",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    root.path,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "缺失策略：${policyLabel(root.missingPolicy)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (root.editable) {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "编辑共享目录", tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "删除共享目录", tint = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
private fun RootFormDialog(state: AppState, editing: RootInfo?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val isEdit = editing != null
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var path by remember { mutableStateOf(editing?.path ?: "") }
    var policy by remember { mutableStateOf(editing?.missingPolicy?.ifBlank { "fail" } ?: "fail") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    ModalOverlay(onDismiss = { if (!busy) onDismiss() }) {
        Card(
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(0.9f).padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
        ) {
            Column(modifier = Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (isEdit) "编辑共享目录：${editing?.name}" else "新增动态共享目录",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("目录名称") },
                    placeholder = { Text("例如：movies") },
                    singleLine = true,
                    enabled = !isEdit && !busy
                )
                OutlinedTextField(
                    value = path,
                    onValueChange = { path = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("服务器上的目录路径") },
                    placeholder = { Text("例如：E:\\media\\movies 或 /data/media/movies") },
                    singleLine = true,
                    enabled = !busy
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("目录不存在时的处理策略", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "fail" to "阻止（fail）",
                            "create" to "自动创建（create）",
                            "ignore" to "忽略（ignore）"
                        ).forEach { (value, label) ->
                            FlatChip(
                                selected = policy == value,
                                onClick = { policy = value },
                                label = label,
                                enabled = !busy
                            )
                        }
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
                            val trimmedName = name.trim()
                            val trimmedPath = path.trim()
                            if (!isEdit && trimmedName.isEmpty()) {
                                error = "请输入目录名称"
                                return@Button
                            }
                            if (trimmedPath.isEmpty()) {
                                error = "请输入服务器上的目录路径"
                                return@Button
                            }
                            busy = true
                            error = null
                            scope.launch {
                                val result = if (isEdit) {
                                    state.updateRoot(editing!!.name, trimmedPath, policy)
                                } else {
                                    state.addRoot(trimmedName, trimmedPath, policy)
                                }
                                busy = false
                                result.onSuccess { onDismiss() }
                                    .onFailure { error = it.message ?: "保存失败" }
                            }
                        },
                        enabled = !busy
                    ) {
                        Text(if (busy) "保存中…" else if (isEdit) "保存修改" else "新增")
                    }
                }
            }
        }
    }
}

@Composable
private fun DeleteRootDialog(state: AppState, root: RootInfo, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    ConfirmDialog(
        title = "删除共享目录「${root.name}」",
        message = "删除后将立即：\n• 删除该目录关联的全部下载短链映射，旧短链失效\n• 报错并清理未完成的上传任务与临时文件\n• 不会删除该目录中的业务文件\n\n是否继续？",
        confirmText = "删除",
        danger = true,
        busy = busy,
        error = error,
        onConfirm = {
            if (busy) return@ConfirmDialog
            busy = true
            error = null
            scope.launch {
                val result = state.deleteRoot(root.name)
                busy = false
                result.onSuccess { onDismiss() }
                    .onFailure { error = it.message ?: "删除失败" }
            }
        },
        onDismiss = onDismiss
    )
}

private fun policyLabel(policy: String): String = when (policy.lowercase()) {
    "fail" -> "fail（阻止）"
    "create" -> "create（自动创建）"
    "ignore" -> "ignore（忽略）"
    else -> policy.ifBlank { "fail（阻止）" }
}
