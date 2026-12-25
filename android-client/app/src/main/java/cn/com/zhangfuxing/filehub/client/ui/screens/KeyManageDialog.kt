package cn.com.zhangfuxing.filehub.client.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.client.data.KeyInfo
import cn.com.zhangfuxing.filehub.client.data.LocalLoginKey
import cn.com.zhangfuxing.filehub.client.ui.AppViewModel

@Composable
fun KeyManageDialog(
    viewModel: AppViewModel,
    onDismiss: () -> Unit
) {
    val auth by viewModel.auth.collectAsState()
    var pendingDelete by remember { mutableStateOf<KeyInfo?>(null) }
    val currentUsername = auth.user?.username.orEmpty()
    val localKeys = auth.localKeys

    LaunchedEffect(Unit) {
        viewModel.refreshLoginKeys()
    }

    AlertDialog(
        onDismissRequest = { if (!auth.keyBusy) onDismiss() },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Default.Key,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text("登录密钥")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "类似 SSH 公钥：本机在 Android Keystore 中生成不可导出的 ECDSA P-256 私钥，只上传公钥；同一台设备可为多个账号保存密钥，登录时勾选免密登录即可。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                LocalKeySection(
                    localKeys = localKeys,
                    currentUsername = currentUsername,
                    serverKeys = auth.keys,
                    keysLoading = auth.keysLoading,
                    busy = auth.keyBusy,
                    onBind = { viewModel.registerLocalKey() },
                    onClearLocal = { key -> viewModel.clearLocalLoginKeyRecord(key.keyId) },
                    onRemove = { key -> pendingDelete = key }
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "当前账号服务端已绑定密钥（${auth.keys.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { viewModel.refreshLoginKeys() },
                        enabled = !auth.keysLoading && !auth.keyBusy
                    ) {
                        Text(if (auth.keysLoading) "刷新中…" else "刷新")
                    }
                }

                auth.keysError?.let { message ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            message,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                when {
                    auth.keysLoading && auth.keys.isEmpty() -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(8.dp))
                            Text("正在加载登录密钥…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    auth.keys.isEmpty() -> {
                        val hasCurrentLocalKey = localKeys.any { it.username.equals(currentUsername, ignoreCase = true) }
                        Text(
                            if (hasCurrentLocalKey) {
                                "服务端密钥列表为空。如果本机仍保存着当前账号的密钥，可先清除本机记录再重新绑定。"
                            } else {
                                "当前账号还没有绑定任何登录密钥。点击上方「为当前账号生成并绑定密钥」即可创建第一把。"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    else -> {
                        auth.keys.forEach { key ->
                            ServerKeyItem(
                                key = key,
                                isLocal = localKeys.any { it.keyId == key.id },
                                busy = auth.keyBusy,
                                onRemove = { pendingDelete = key }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !auth.keyBusy) {
                Text("关闭")
            }
        }
    )

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!auth.keyBusy) pendingDelete = null },
            title = { Text("移除登录密钥") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("确定移除「${target.name.ifBlank { "未命名设备" }}」吗？通过该密钥登录的会话会立即失效，本机若保存了该密钥也会一并清除。")
                    auth.keysError?.let { message ->
                        Text(
                            message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteLoginKey(target.id)
                        pendingDelete = null
                    },
                    enabled = !auth.keyBusy
                ) {
                    Text("移除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDelete = null },
                    enabled = !auth.keyBusy
                ) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun LocalKeySection(
    localKeys: List<LocalLoginKey>,
    currentUsername: String,
    serverKeys: List<KeyInfo>,
    keysLoading: Boolean,
    busy: Boolean,
    onBind: () -> Unit,
    onClearLocal: (LocalLoginKey) -> Unit,
    onRemove: (KeyInfo) -> Unit
) {
    val currentLocalKey = localKeys.firstOrNull { it.username.equals(currentUsername, ignoreCase = true) }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "本机保存的登录密钥（${localKeys.size}）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "每个账号在本机保留一把当前密钥；切换账号登录时会自动绑定，不会覆盖其他账号。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (currentLocalKey == null) {
                Text(
                    "当前账号「$currentUsername」尚未在本机绑定密钥。绑定后，登录页勾选免密登录并输入该用户名即可直接登录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onBind,
                    enabled = !busy && currentUsername.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.size(8.dp))
                    }
                    Text("为当前账号生成并绑定密钥")
                }
            } else {
                Text(
                    "当前账号「$currentUsername」已在本机绑定密钥；如需重新生成，可先清除本机记录。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (localKeys.isEmpty()) {
                Text(
                    "本机尚未保存任何登录密钥。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                localKeys.forEach { localKey ->
                    val isCurrentAccount = localKey.username.equals(currentUsername, ignoreCase = true)
                    val serverKey = if (isCurrentAccount) {
                        serverKeys.firstOrNull { it.id == localKey.keyId }
                    } else {
                        null
                    }
                    LocalKeyItem(
                        localKey = localKey,
                        isCurrentAccount = isCurrentAccount,
                        serverKey = serverKey,
                        keysLoading = keysLoading,
                        busy = busy,
                        onClearLocal = { onClearLocal(localKey) },
                        onRemove = onRemove
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalKeyItem(
    localKey: LocalLoginKey,
    isCurrentAccount: Boolean,
    serverKey: KeyInfo?,
    keysLoading: Boolean,
    busy: Boolean,
    onClearLocal: () -> Unit,
    onRemove: (KeyInfo) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            localKey.username,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isCurrentAccount) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    "当前账号",
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                    Text(
                        "${localKey.deviceName.ifBlank { "本机设备" }} · 算法 EC-P256-SHA256",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Text(
                "指纹：${formatAndroidFingerprint(localKey.fingerprint)}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            when {
                !isCurrentAccount -> {
                    Text(
                        "其他账号的本机密钥，登录该账号后可在服务端移除；这里只能清除本机记录。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                serverKey == null && !keysLoading -> {
                    Text(
                        "当前账号的服务端密钥列表中未找到这把密钥（可能已被管理员移除，或列表加载失败），可清除本机残留记录。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onClearLocal, enabled = !busy) {
                    Text("清除本机记录")
                }
                if (isCurrentAccount && serverKey != null) {
                    OutlinedButton(onClick = { onRemove(serverKey) }, enabled = !busy) {
                        Text("移除密钥")
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerKeyItem(
    key: KeyInfo,
    isLocal: Boolean,
    busy: Boolean,
    onRemove: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    key.name.ifBlank { "未命名设备" },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isLocal) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            "本机",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
                TextButton(onClick = onRemove, enabled = !busy) {
                    Text("移除")
                }
            }
            Text(
                "算法 ${key.algorithm.ifBlank { "EC-P256-SHA256" }} · 添加于 ${formatAndroidKeyTime(key.createdAt)} · 最近使用 ${formatAndroidKeyTime(key.lastUsedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                formatAndroidFingerprint(key.fingerprint),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

internal fun formatAndroidFingerprint(fingerprint: String): String {
    val clean = fingerprint.trim().lowercase()
    if (clean.isEmpty()) return "—"
    return clean.chunked(4).joinToString(" ")
}

private fun formatAndroidKeyTime(value: String?): String {
    if (value.isNullOrBlank()) return "从未"
    return value.replace('T', ' ').substringBefore('.').trimEnd('Z')
}