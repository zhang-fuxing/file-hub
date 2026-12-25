package cn.com.zhangfuxing.filehub.desktop.ui.screens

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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import cn.com.zhangfuxing.filehub.desktop.app.AppState
import cn.com.zhangfuxing.filehub.desktop.data.KeyInfo
import cn.com.zhangfuxing.filehub.desktop.data.LocalLoginKey
import cn.com.zhangfuxing.filehub.desktop.ui.components.ConfirmDialog
import cn.com.zhangfuxing.filehub.desktop.ui.components.ModalOverlay

@Composable
fun KeyManageDialog(
    state: AppState,
    onDismiss: () -> Unit
) {
    val auth by state.auth.collectAsState()
    var pendingDelete by remember { mutableStateOf<KeyInfo?>(null) }

    LaunchedEffect(Unit) {
        state.refreshLoginKeys()
    }

    val deleteTarget = pendingDelete
    if (deleteTarget != null) {
        ConfirmDialog(
            title = "移除登录密钥",
            message = "确定移除「${deleteTarget.name.ifBlank { "未命名设备" }}」吗？通过该密钥登录的会话会立即失效，本机若保存了该密钥也会一并清除。",
            confirmText = "移除",
            danger = true,
            busy = auth.keyBusy,
            error = auth.keysError,
            onConfirm = {
                state.deleteLoginKey(deleteTarget.id)
                pendingDelete = null
            },
            onDismiss = {
                if (!auth.keyBusy) pendingDelete = null
            }
        )
        return
    }

    ModalOverlay(onDismiss = { if (!auth.keyBusy) onDismiss() }) {
        Card(
            modifier = Modifier
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .padding(20.dp),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        Icons.Default.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "登录密钥",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "类似 SSH 公钥：本机生成 ECDSA P-256 密钥对，只上传公钥，私钥保存在本机配置中；之后输入用户名即可免密登录。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss, enabled = !auth.keyBusy) {
                        Icon(Icons.Default.Close, contentDescription = "关闭")
                    }
                }

                LocalKeyCard(
                    localKey = auth.localKey,
                    serverKeys = auth.keys,
                    keysLoading = auth.keysLoading,
                    busy = auth.keyBusy,
                    onBind = { state.registerLocalKey() },
                    onClearLocal = { state.clearLocalLoginKeyRecord() },
                    onRemove = { key -> pendingDelete = key }
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "服务端已绑定密钥（${auth.keys.size}）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { state.refreshLoginKeys() },
                        enabled = !auth.keysLoading && !auth.keyBusy
                    ) {
                        Text(if (auth.keysLoading) "刷新中…" else "刷新")
                    }
                }

                auth.keysError?.let { message ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            message,
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 72.dp, max = 320.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    when {
                        auth.keysLoading && auth.keys.isEmpty() -> {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(18.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("正在加载登录密钥…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        auth.keys.isEmpty() -> {
                            Text(
                                "还没有绑定任何登录密钥。点击上方「生成并绑定本机密钥」即可创建第一把。",
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        else -> {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                auth.keys.forEach { key ->
                                    KeyItem(
                                        key = key,
                                        isLocal = auth.localKey?.keyId == key.id,
                                        busy = auth.keyBusy,
                                        onRemove = {
                                            pendingDelete = key
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss, enabled = !auth.keyBusy) {
                        Text("关闭")
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalKeyCard(
    localKey: LocalLoginKey?,
    serverKeys: List<KeyInfo>,
    keysLoading: Boolean,
    busy: Boolean,
    onBind: () -> Unit,
    onClearLocal: () -> Unit,
    onRemove: (KeyInfo) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "本机登录密钥",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            if (localKey == null) {
                Text(
                    "本机尚未绑定登录密钥。绑定后退出登录时，直接输入用户名即可使用密钥登录，无需再输入密码。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = onBind,
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().height(42.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("生成并绑定本机密钥")
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${localKey.deviceName.ifBlank { "本机设备" }} · ${localKey.username}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "算法 ${localKey.algorithmOrDefault()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = onClearLocal,
                        enabled = !busy
                    ) {
                        Text("清除本机记录")
                    }
                }
                Text(
                    "指纹：${formatFingerprint(localKey.fingerprint)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val serverKey = serverKeys.firstOrNull { it.id == localKey.keyId }
                if (serverKey != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = { onRemove(serverKey) },
                            enabled = !busy
                        ) {
                            Text("移除本机密钥")
                        }
                    }
                } else if (!keysLoading) {
                    Text(
                        "服务端密钥列表中未找到这把密钥（可能已被管理员移除，或列表加载失败），可清除本机残留记录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onClearLocal,
                            enabled = !busy
                        ) {
                            Text("清除本机记录")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KeyItem(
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
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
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
                "算法 ${key.algorithm.ifBlank { "EC-P256-SHA256" }} · 添加于 ${formatKeyTime(key.createdAt)} · 最近使用 ${formatKeyTime(key.lastUsedAt)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                formatFingerprint(key.fingerprint),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun LocalLoginKey.algorithmOrDefault(): String = "EC-P256-SHA256"

fun formatFingerprint(fingerprint: String): String {
    val clean = fingerprint.trim().lowercase()
    if (clean.isEmpty()) return "—"
    return clean.chunked(4).joinToString(" ")
}

private fun formatKeyTime(value: String?): String {
    if (value.isNullOrBlank()) return "从未"
    return value.replace('T', ' ').substringBefore('.').trimEnd('Z')
}