package cn.com.zhangfuxing.filehub.client.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import cn.com.zhangfuxing.filehub.client.data.LocalLoginKey
import cn.com.zhangfuxing.filehub.client.data.ServerInfo
import cn.com.zhangfuxing.filehub.client.data.SettingsStore
import cn.com.zhangfuxing.filehub.client.ui.AuthState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * 登录页：两个状态。
 *  - 账号列表：本机（当前服务器）已有免密账号时默认展示，点账号直接免密进入，可移除；底部「使用其他账号登录」切到密码表单。
 *  - 密码表单：用户名 + 密码；输入的用户名命中本机免密账号时提示可直接免密；未命中时提供「在此设备记住我」，
 *    登录成功后为该账号开启免密。本机没有任何免密账号时不显示免密入口。
 */
@Composable
fun LoginScreen(
    auth: AuthState,
    baseUrl: String,
    serverInfo: ServerInfo? = null,
    onLogin: (String, String, Boolean) -> Unit,
    onKeyLogin: (String) -> Unit,
    onRemoveLocalAccount: (Long) -> Unit,
    shouldRememberAccount: (String) -> Boolean,
    onClearError: () -> Unit,
    onChangeServer: () -> Unit
) {
    val localKeys = auth.localKeys
    val displayServer = SettingsStore.displayBaseUrl(baseUrl)
    val serverVersionText = serverInfo?.version?.takeIf { it.isNotBlank() }
        ?.let { "服务端 v$it" } ?: "服务端版本未提供"

    // 本机已有免密账号时默认展示账号列表；否则直接展示密码表单
    var showAccountList by remember(localKeys.isNotEmpty()) { mutableStateOf(localKeys.isNotEmpty()) }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var rememberDevice by remember { mutableStateOf(true) }
    var keyLoginTarget by remember { mutableStateOf<String?>(null) }
    var removeTarget by remember { mutableStateOf<LocalLoginKey?>(null) }
    val passwordFocusRequester = remember { FocusRequester() }

    val trimmedUsername = username.trim()
    val matchedKey = if (trimmedUsername.isNotEmpty()) {
        localKeys.firstOrNull { it.username.equals(trimmedUsername, ignoreCase = true) }
    } else {
        null
    }

    // 用户名变化时按该账号是否被取消过“记住我”重置勾选状态
    LaunchedEffect(trimmedUsername) {
        if (trimmedUsername.isNotEmpty()) {
            rememberDevice = shouldRememberAccount(trimmedUsername)
        }
    }
    // 免密登录结束（成功离开本页或失败留在本页）后清掉行内转圈
    LaunchedEffect(auth.submitting) {
        if (!auth.submitting) keyLoginTarget = null
    }

    val submitPasswordLogin: () -> Unit = {
        if (!auth.submitting) onLogin(username, password, rememberDevice)
    }
    val submitKeyLogin: (String) -> Unit = { target ->
        if (!auth.submitting) {
            keyLoginTarget = target
            onKeyLogin(target)
        }
    }

    Scaffold(containerColor = Color.Transparent) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.Center
        ) {
            if (auth.checking) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        "正在检查登录状态…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 28.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
                        ),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            LoginHeader(
                                title = if (showAccountList) "免密登录" else "登录 FileHub",
                                serverText = displayServer,
                                versionText = serverVersionText
                            )
                            Text(
                                if (showAccountList) {
                                    "选择此设备已开启免密的账号，点一下即可进入，无需输入密码。"
                                } else {
                                    "此服务已开启访问认证，请登录后继续访问共享目录。"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (showAccountList) {
                                if (auth.error != null) {
                                    LoginErrorCard(auth.error)
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    localKeys.forEach { key ->
                                        AccountRow(
                                            key = key,
                                            busy = auth.submitting && keyLoginTarget == key.username,
                                            enabled = !auth.submitting,
                                            onClick = { submitKeyLogin(key.username) },
                                            onRemove = { removeTarget = key }
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = {
                                        onClearError()
                                        password = ""
                                        showAccountList = false
                                    },
                                    enabled = !auth.submitting,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text("使用其他账号登录")
                                }
                            } else {
                                OutlinedTextField(
                                    value = username,
                                    onValueChange = {
                                        username = it
                                        if (auth.error != null) onClearError()
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("用户名") },
                                    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                                    singleLine = true,
                                    enabled = !auth.submitting,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Text,
                                        imeAction = if (matchedKey != null) ImeAction.Done else ImeAction.Next
                                    ),
                                    keyboardActions = KeyboardActions(
                                        onNext = { passwordFocusRequester.requestFocus() },
                                        onDone = { matchedKey?.let { submitKeyLogin(it.username) } }
                                    ),
                                    colors = loginFieldColors()
                                )
                                if (matchedKey != null) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Key,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    "已为 ${matchedKey.username} 开启免密登录",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    "无需输入密码，直接进入",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            TextButton(
                                                onClick = { submitKeyLogin(matchedKey.username) },
                                                enabled = !auth.submitting
                                            ) {
                                                Text(if (auth.submitting && keyLoginTarget == matchedKey.username) "登录中…" else "直接进入")
                                            }
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = {
                                        password = it
                                        if (auth.error != null) onClearError()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .focusRequester(passwordFocusRequester),
                                    label = { Text("密码") },
                                    leadingIcon = { Icon(Icons.Default.Lock, contentDescription = null) },
                                    singleLine = true,
                                    enabled = !auth.submitting,
                                    visualTransformation = PasswordVisualTransformation(),
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Password,
                                        imeAction = ImeAction.Done
                                    ),
                                    keyboardActions = KeyboardActions(onDone = { submitPasswordLogin() }),
                                    colors = loginFieldColors()
                                )
                                if (matchedKey == null) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (rememberDevice) {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f)
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable(enabled = !auth.submitting) {
                                                    rememberDevice = !rememberDevice
                                                    if (auth.error != null) onClearError()
                                                }
                                                .padding(horizontal = 8.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Checkbox(
                                                checked = rememberDevice,
                                                onCheckedChange = null,
                                                enabled = !auth.submitting
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    "在此设备记住我",
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    if (rememberDevice) "登录成功后开启免密，下次点账号直接进入" else "本次登录不会开启免密登录",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                }
                                if (auth.error != null) {
                                    LoginErrorCard(auth.error)
                                }
                                Button(
                                    onClick = submitPasswordLogin,
                                    enabled = !auth.submitting,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                ) {
                                    if (auth.submitting && keyLoginTarget == null) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                        Spacer(Modifier.size(8.dp))
                                        Text("登录中…")
                                    } else {
                                        Text("登录")
                                    }
                                }
                                if (localKeys.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = {
                                            onClearError()
                                            showAccountList = true
                                        },
                                        enabled = !auth.submitting,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                    ) {
                                        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.size(8.dp))
                                        Text("免密登录 · ${localKeys.size} 个账号")
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = onChangeServer) {
                        Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(6.dp))
                        Text("更换服务器地址")
                    }
                }
            }
        }
    }

    removeTarget?.let { key ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("移除免密账号") },
            text = {
                Text(
                    "将移除本机为「${key.username}」保存的免密密钥，之后需要用密码登录才能再次进入。" +
                        "服务端上的公钥记录可在登录后于网页端删除。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRemoveLocalAccount(key.keyId)
                        removeTarget = null
                    }
                ) {
                    Text("移除")
                }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun LoginHeader(title: String, serverText: String, versionText: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            Icons.Default.Cloud,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(38.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                serverText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                versionText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LoginErrorCard(message: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Text(
            message,
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Start
        )
    }
}

@Composable
private fun AccountRow(
    key: LocalLoginKey,
    busy: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    key.username.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    key.username,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    accountMeta(key),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (busy) {
                Box(modifier = Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                }
            } else {
                IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.size(36.dp)) {
                    Icon(
                        Icons.Default.Close,
                        contentDescription = "移除 ${key.username} 的免密登录",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun loginFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
    unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
)

private fun accountMeta(key: LocalLoginKey): String {
    val last = key.lastUsedAt
    if (last <= 0L) return "本机 · 尚未使用"
    val date = runCatching { Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault()).toLocalDate() }.getOrNull()
        ?: return "本机"
    val today = LocalDate.now()
    val text = if (date.year == today.year) {
        "${date.monthValue} 月 ${date.dayOfMonth} 日"
    } else {
        "${date.year} 年 ${date.monthValue} 月 ${date.dayOfMonth} 日"
    }
    return "本机 · 上次使用 $text"
}
