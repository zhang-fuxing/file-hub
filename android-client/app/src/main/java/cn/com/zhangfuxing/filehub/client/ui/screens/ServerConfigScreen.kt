package cn.com.zhangfuxing.filehub.client.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.client.data.SettingsStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerConfigScreen(
    initialUrl: String,
    showCancel: Boolean,
    onCancel: () -> Unit,
    onSave: (String) -> Boolean,
    onTest: (String, (Result<String>) -> Unit) -> Unit,
    onSaved: () -> Unit = {},
    history: List<String> = emptyList(),
    onRemoveHistory: (String) -> Unit = {},
    authEnabled: Boolean = false,
    authAuthenticated: Boolean = false,
    clearingLoginKeys: Boolean = false,
    onClearLoginKeys: (() -> Unit)? = null
) {
    var url by remember(initialUrl) { mutableStateOf(initialUrl.trimEnd('/')) }
    var testing by remember { mutableStateOf(false) }
    var testMessage by remember { mutableStateOf<String?>(null) }
    var testSuccess by remember { mutableStateOf(false) }
    var showClearKeysConfirm by remember { mutableStateOf(false) }
    val normalizedInitial = SettingsStore.normalizeBaseUrl(initialUrl)
    val connect: (String) -> Unit = { target ->
        url = SettingsStore.displayBaseUrl(target)
        testMessage = null
        if (onSave(target)) {
            onSaved()
        } else {
            testSuccess = false
            testMessage = "地址格式不正确，请输入 http:// 或 https:// 开头的有效地址"
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("连接 FileHub 服务") },
                navigationIcon = {
                    if (showCancel) {
                        IconButton(onClick = onCancel) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f)
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.90f)
                )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        Icons.Default.Cloud,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        "FileHub 文件管理客户端",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        "填写 file-hub 的访问地址。支持单端口反向代理前缀，例如 http://192.168.1.10:22222/file-hub",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            OutlinedTextField(
                value = url,
                onValueChange = {
                    url = it
                    testMessage = null
                },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("服务器地址") },
                placeholder = { Text("http://192.168.1.10:22222") },
                leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done
                )
            )

            if (history.isNotEmpty()) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                    )
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(8.dp))
                            Text(
                                "历史服务器",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                "点地址填入，点连接直接切换",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        history.forEachIndexed { index, item ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            }
                            val display = SettingsStore.displayBaseUrl(item)
                            val isCurrent = normalizedInitial.isNotEmpty() &&
                                SettingsStore.normalizeBaseUrl(item).equals(normalizedInitial, ignoreCase = true)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        url = display
                                        testMessage = null
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(start = 16.dp, top = 8.dp, bottom = 8.dp)
                                ) {
                                    Text(
                                        display,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isCurrent) {
                                        Text(
                                            "当前已连接",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                TextButton(onClick = { connect(item) }) {
                                    Text("连接")
                                }
                                IconButton(onClick = { onRemoveHistory(item) }) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "删除历史记录",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (testMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (testSuccess) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.errorContainer
                        }
                    )
                ) {
                    Text(
                        text = testMessage!!,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        color = if (testSuccess) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onErrorContainer
                        }
                    )
                }
            }

            RowButtons(
                testing = testing,
                onTest = {
                    testing = true
                    testMessage = null
                    onTest(url) { result ->
                        testing = false
                        result.onSuccess {
                            testSuccess = true
                            testMessage = it
                        }.onFailure {
                            testSuccess = false
                            testMessage = "连接失败：${it.message ?: "未知错误"}"
                        }
                    }
                },
                onSave = {
                    if (onSave(url)) {
                        onSaved()
                    } else {
                        testSuccess = false
                        testMessage = "地址格式不正确，请输入 http:// 或 https:// 开头的有效地址"
                    }
                }
            )

            if (showCancel && authEnabled && authAuthenticated && onClearLoginKeys != null) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
                    )
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "免密登录",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            "清除本机为当前服务器保存的全部免密密钥，并移除当前账号在服务端绑定的全部密钥。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = { showClearKeysConfirm = true },
                            enabled = !clearingLoginKeys,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            if (clearingLoginKeys) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.size(8.dp))
                                Text("正在清理…")
                            } else {
                                Text("清理免密登录")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                "提示：服务端默认使用 HTTP 内网地址时，客户端已允许明文连接；如通过公网访问建议使用 HTTPS 与反向代理。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (showClearKeysConfirm && onClearLoginKeys != null) {
        AlertDialog(
            onDismissRequest = { if (!clearingLoginKeys) showClearKeysConfirm = false },
            title = { Text("清理免密登录") },
            text = {
                Text("将清除本机为当前服务器保存的全部免密密钥，并移除当前账号在服务端绑定的全部密钥。清理后免密登录不可用，需要重新用密码登录。确定继续吗？")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearKeysConfirm = false
                        onClearLoginKeys()
                    },
                    enabled = !clearingLoginKeys
                ) {
                    Text("清理", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showClearKeysConfirm = false },
                    enabled = !clearingLoginKeys
                ) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun RowButtons(
    testing: Boolean,
    onTest: () -> Unit,
    onSave: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            onClick = onSave,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text("保存并连接")
        }
        OutlinedButton(
            onClick = onTest,
            enabled = !testing,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            if (testing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.size(8.dp))
                Text("正在测试连接…")
            } else {
                Text("测试连接")
            }
        }
    }
}