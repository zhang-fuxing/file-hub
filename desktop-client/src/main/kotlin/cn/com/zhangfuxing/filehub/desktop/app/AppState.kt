package cn.com.zhangfuxing.filehub.desktop.app

import cn.com.zhangfuxing.filehub.desktop.data.ApiClient
import cn.com.zhangfuxing.filehub.desktop.data.ApiException
import cn.com.zhangfuxing.filehub.desktop.data.AppearanceSettings
import cn.com.zhangfuxing.filehub.desktop.data.BatchDeleteItem
import cn.com.zhangfuxing.filehub.desktop.data.BatchDeleteRequest
import cn.com.zhangfuxing.filehub.desktop.data.BatchDeleteResponse
import cn.com.zhangfuxing.filehub.desktop.data.ArchiveRequest
import cn.com.zhangfuxing.filehub.desktop.data.AppUpdateInfo
import cn.com.zhangfuxing.filehub.desktop.data.AuthUser
import cn.com.zhangfuxing.filehub.desktop.data.BackgroundMode
import cn.com.zhangfuxing.filehub.desktop.data.BrowserViewMode
import cn.com.zhangfuxing.filehub.desktop.data.CreateDirectoryRequest
import cn.com.zhangfuxing.filehub.desktop.data.CreateRootRequest
import cn.com.zhangfuxing.filehub.desktop.data.CreateShareRequest
import cn.com.zhangfuxing.filehub.desktop.data.DownloadStatus
import cn.com.zhangfuxing.filehub.desktop.data.EmptyTrashRequest
import cn.com.zhangfuxing.filehub.desktop.data.ExtractRequest
import cn.com.zhangfuxing.filehub.desktop.data.ExtractResult
import cn.com.zhangfuxing.filehub.desktop.data.ExtractTaskView
import cn.com.zhangfuxing.filehub.desktop.data.FavoriteItem
import cn.com.zhangfuxing.filehub.desktop.data.FavoriteRequest
import cn.com.zhangfuxing.filehub.desktop.data.DownloadTask
import cn.com.zhangfuxing.filehub.desktop.data.FileEntry
import cn.com.zhangfuxing.filehub.desktop.data.FileHubApi
import cn.com.zhangfuxing.filehub.desktop.data.FileItemsRequest
import cn.com.zhangfuxing.filehub.desktop.data.FileItemRef
import cn.com.zhangfuxing.filehub.desktop.data.FileOperationResponse
import cn.com.zhangfuxing.filehub.desktop.data.InitUploadRequest
import cn.com.zhangfuxing.filehub.desktop.data.KeyChallengeRequest
import cn.com.zhangfuxing.filehub.desktop.data.KeyInfo
import cn.com.zhangfuxing.filehub.desktop.data.KeyLoginRequest
import cn.com.zhangfuxing.filehub.desktop.data.LocalLoginKey
import cn.com.zhangfuxing.filehub.desktop.data.LoginKeyCrypto
import cn.com.zhangfuxing.filehub.desktop.data.LoginRequest
import cn.com.zhangfuxing.filehub.desktop.data.LoginResponse
import cn.com.zhangfuxing.filehub.desktop.data.RefreshThumbnailRequest
import cn.com.zhangfuxing.filehub.desktop.data.RegisterKeyRequest
import cn.com.zhangfuxing.filehub.desktop.data.RenameRequest
import cn.com.zhangfuxing.filehub.desktop.data.RootChangeResult
import cn.com.zhangfuxing.filehub.desktop.data.RootInfo
import cn.com.zhangfuxing.filehub.desktop.data.RootOptions
import cn.com.zhangfuxing.filehub.desktop.data.ServerInfo
import cn.com.zhangfuxing.filehub.desktop.data.SettingsStore
import cn.com.zhangfuxing.filehub.desktop.data.ShareItem
import cn.com.zhangfuxing.filehub.desktop.data.ThumbnailInfo
import cn.com.zhangfuxing.filehub.desktop.data.TrashItem
import cn.com.zhangfuxing.filehub.desktop.data.UpdateRootRequest
import cn.com.zhangfuxing.filehub.desktop.data.UploadSessionInfo
import cn.com.zhangfuxing.filehub.desktop.data.UploadStatus
import cn.com.zhangfuxing.filehub.desktop.data.UploadTask
import cn.com.zhangfuxing.filehub.desktop.util.AppVersion
import cn.com.zhangfuxing.filehub.desktop.util.NaturalOrder
import cn.com.zhangfuxing.filehub.desktop.util.ServerHistory
import cn.com.zhangfuxing.filehub.desktop.util.ServerUrls
import cn.com.zhangfuxing.filehub.desktop.util.extension
import cn.com.zhangfuxing.filehub.desktop.util.isDirectory
import cn.com.zhangfuxing.filehub.desktop.util.isImage
import cn.com.zhangfuxing.filehub.desktop.util.isVideo
import cn.com.zhangfuxing.filehub.desktop.util.joinPath
import cn.com.zhangfuxing.filehub.desktop.util.nextAvailableFileName
import cn.com.zhangfuxing.filehub.desktop.util.parentPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import retrofit2.HttpException
import java.awt.Desktop
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class BrowserState(
    val roots: List<RootInfo> = emptyList(),
    val rootOptions: RootOptions = RootOptions(),
    val selectedRoot: String? = null,
    val path: String = "",
    val entries: List<FileEntry> = emptyList(),
    val keyword: String = "",
    val scope: String = "directory",
    val sort: String = "name",
    val order: String = "asc",
    val fileType: String = "",
    val page: Int = 0,
    val total: Long = 0L,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val initialized: Boolean = false,
    val folderThumbnailsEnabled: Boolean = false,
    val thumbnailRevisions: Map<String, Int> = emptyMap()
)

data class AuthState(
    val checking: Boolean = true,
    val enabled: Boolean = false,
    val authenticated: Boolean = false,
    val user: AuthUser? = null,
    val submitting: Boolean = false,
    val error: String? = null,
    val localKeys: List<LocalLoginKey> = emptyList(),
    val keys: List<KeyInfo> = emptyList(),
    val keysLoading: Boolean = false,
    val keyBusy: Boolean = false,
    val keysError: String? = null
)

sealed interface MediaTarget {
    data class ImageViewer(val images: List<FileEntry>, val initialIndex: Int) : MediaTarget
    data class VideoPlayer(
        val entry: FileEntry,
        val videos: List<FileEntry> = listOf(entry),
        val index: Int = 0
    ) : MediaTarget
}

data class TextPreviewData(
    val text: String,
    val truncated: Boolean,
    val totalBytes: Long
)

data class UpdateState(
    val checking: Boolean = false,
    val manual: Boolean = false,
    val info: AppUpdateInfo? = null,
    val hasUpdate: Boolean = false,
    val upToDate: Boolean = false,
    val error: String? = null,
    val downloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val installerPath: String? = null,
    val installError: String? = null
)

/**
 * 桌面客户端全局状态与业务逻辑（对应安卓端 AppViewModel，用 StateFlow + 协程作用域实现）。
 * 网络/上传/下载均在后台协程执行，Compose 界面只读取 StateFlow 并调用这里的方法。
 */
class AppState(
    val settingsStore: SettingsStore = SettingsStore(),
    val apiClient: ApiClient = ApiClient(settingsStore)
) {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val configDir: Path get() = settingsStore.configDir

    val baseUrl = MutableStateFlow(settingsStore.baseUrl)

    private val _auth = MutableStateFlow(AuthState(checking = baseUrl.value.isNotBlank()))
    val auth: StateFlow<AuthState> = _auth.asStateFlow()

    private val _serverInfo = MutableStateFlow(settingsStore.loadServerInfo(baseUrl.value))
    val serverInfo: StateFlow<ServerInfo?> = _serverInfo.asStateFlow()

    private val _serverHistory = MutableStateFlow(settingsStore.loadServerHistory())
    val serverHistory: StateFlow<List<String>> = _serverHistory.asStateFlow()

    private val _appearance = MutableStateFlow(settingsStore.loadAppearance())
    val appearance: StateFlow<AppearanceSettings> = _appearance.asStateFlow()

    private val _autoClearCompletedTransfers = MutableStateFlow(settingsStore.autoClearCompletedTransfers)
    val autoClearCompletedTransfers: StateFlow<Boolean> = _autoClearCompletedTransfers.asStateFlow()

    private val _browserViewMode = MutableStateFlow(settingsStore.browserViewMode)
    val browserViewMode: StateFlow<BrowserViewMode> = _browserViewMode.asStateFlow()

    private val _browser = MutableStateFlow(BrowserState())
    val browser: StateFlow<BrowserState> = _browser.asStateFlow()

    private val _uploadTasks = MutableStateFlow(settingsStore.loadUploadTasks())
    val uploadTasks: StateFlow<List<UploadTask>> = _uploadTasks.asStateFlow()

    private val _downloadTasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val downloadTasks: StateFlow<List<DownloadTask>> = _downloadTasks.asStateFlow()

    private val _mediaTarget = MutableStateFlow<MediaTarget?>(null)
    val mediaTarget: StateFlow<MediaTarget?> = _mediaTarget.asStateFlow()

    private val _favorites = MutableStateFlow<List<FavoriteItem>>(emptyList())
    val favorites: StateFlow<List<FavoriteItem>> = _favorites.asStateFlow()

    private val _updateState = MutableStateFlow(UpdateState())
    val updateState: StateFlow<UpdateState> = _updateState.asStateFlow()

    private val _showTransferDialog = MutableStateFlow(false)
    val showTransferDialog: StateFlow<Boolean> = _showTransferDialog.asStateFlow()

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()

    private var loadJob: Job? = null
    private var updateJob: Job? = null
    private var updateCheckedOnce = false
    private val uploadJobs = ConcurrentHashMap<String, Job>()
    private val downloadJobs = ConcurrentHashMap<String, Job>()
    private val uploadSemaphore = Semaphore(2)

    init {
        cleanupCompletedTransfersIfEnabled()
        if (baseUrl.value.isNotBlank()) {
            rememberServer(baseUrl.value)
            checkAuth()
        } else {
            _auth.value = AuthState(checking = false)
        }
    }

    fun shutdown() {
        scope.cancel()
    }

    private fun postMessage(message: String) {
        messageChannel.trySend(message)
    }

    private fun api(): FileHubApi = apiClient.api(baseUrl.value)

    private suspend fun <T> apiCall(block: suspend FileHubApi.() -> T): T {
        return try {
            api().block()
        } catch (e: HttpException) {
            val mapped = apiClient.parseError(e)
            if (mapped.statusCode == 401) onSessionExpired()
            throw mapped
        }
    }

    private fun errorMessage(error: Throwable): String {
        return when (error) {
            is ApiException -> error.message
            is IllegalArgumentException -> error.message ?: "参数错误"
            else -> error.message?.takeIf { it.isNotBlank() } ?: "网络请求失败"
        }
    }

    private fun mapFailure(error: Throwable): Throwable {
        if (error is HttpException) {
            val mapped = apiClient.parseError(error)
            if (mapped.statusCode == 401) onSessionExpired()
            return mapped
        }
        return error
    }

    // ---------- 认证 ----------

    private suspend fun refreshServerInfo(url: String) {
        val normalized = runCatching { ServerUrls.normalize(url) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return
        val info = runCatching {
            withTimeout(5000L) { apiClient.api(normalized).serverInfo() }
        }.getOrNull()?.takeIf { it.version.isNotBlank() } ?: return
        settingsStore.saveServerInfo(normalized, info)
        if (ServerUrls.normalize(baseUrl.value) == normalized) {
            _serverInfo.value = info
        }
    }

    private fun checkAuth() {
        val url = baseUrl.value
        if (url.isBlank()) {
            _auth.value = AuthState(checking = false)
            _serverInfo.value = null
            return
        }
        _serverInfo.value = settingsStore.loadServerInfo(url)
        scope.launch { refreshServerInfo(url) }
        scope.launch {
            _auth.update { it.copy(checking = true, error = null) }
            try {
                val status = apiClient.api(url).authStatus()
                when {
                    status.enabled && status.authenticated -> {
                        _auth.value = AuthState(
                            checking = false,
                            enabled = true,
                            authenticated = true,
                            user = status.user,
                            localKeys = localKeysForCurrentServer()
                        )
                        refreshRootsAndBrowse()
                    }
                    status.enabled -> {
                        settingsStore.authToken = ""
                        _auth.value = AuthState(
                            checking = false,
                            enabled = true,
                            authenticated = false,
                            localKeys = localKeysForCurrentServer()
                        )
                    }
                    else -> {
                        settingsStore.authToken = ""
                        _auth.value = AuthState(
                            checking = false,
                            enabled = false,
                            authenticated = true
                        )
                        refreshRootsAndBrowse()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 旧版服务端没有认证接口或网络暂不可用时按无认证处理，让浏览页展示连接错误
                _auth.value = AuthState(
                    checking = false,
                    enabled = false,
                    authenticated = true
                )
                refreshRootsAndBrowse()
            }
        }
    }

    fun login(username: String, password: String, forceAutoBind: Boolean = false) {
        if (_auth.value.submitting) return
        val trimmedUsername = username.trim()
        if (trimmedUsername.isEmpty() || password.isEmpty()) {
            _auth.update { it.copy(error = "请输入用户名和密码") }
            return
        }
        val url = baseUrl.value
        if (url.isBlank()) return
        scope.launch {
            _auth.update { it.copy(submitting = true, error = null) }
            try {
                val result = apiClient.api(url).login(LoginRequest(trimmedUsername, password))
                if (result.token.isBlank()) {
                    throw IllegalStateException("服务端未返回登录凭证")
                }
                settingsStore.authToken = result.token
                _auth.value = AuthState(
                    checking = false,
                    enabled = true,
                    authenticated = true,
                    user = result.user,
                    submitting = false,
                    localKeys = localKeysForCurrentServer()
                )
                _browser.value = BrowserState()
                refreshRootsAndBrowse()
                autoBindLocalKeyIfNeeded(force = forceAutoBind)
            } catch (e: Exception) {
                val mapped = mapFailure(e)
                _auth.update {
                    it.copy(
                        submitting = false,
                        error = errorMessage(mapped)
                    )
                }
            }
        }
    }

    private fun autoBindIdentity(serverUrl: String, username: String): String {
        return ServerUrls.normalize(serverUrl) + "|" + username.trim().lowercase()
    }

    private fun localKeysForCurrentServer(): List<LocalLoginKey> {
        val currentServer = runCatching { ServerUrls.normalize(baseUrl.value) }.getOrNull() ?: return emptyList()
        return settingsStore.loginKeys.filter { key ->
            key.keyId > 0L && key.username.isNotBlank() && key.privateKeyPkcs8.isNotBlank() &&
                runCatching { ServerUrls.normalize(key.serverUrl) == currentServer }.getOrDefault(false)
        }.sortedBy { it.username.lowercase() }
    }

    private fun findLocalKey(username: String): LocalLoginKey? {
        val trimmed = username.trim()
        if (trimmed.isEmpty()) return null
        return localKeysForCurrentServer().firstOrNull { it.username.equals(trimmed, ignoreCase = true) }
    }

    private fun autoBindLocalKeyIfNeeded(force: Boolean = false) {
        if (!_auth.value.enabled || !_auth.value.authenticated) return
        val username = _auth.value.user?.username?.takeIf { it.isNotBlank() } ?: return
        if (findLocalKey(username) != null) return
        if (!force && settingsStore.isKeyBindSkipped(autoBindIdentity(baseUrl.value, username))) return
        registerLocalKey(auto = true)
    }

    private fun launchAuthenticated(result: LoginResponse) {
        settingsStore.authToken = result.token
        _auth.value = AuthState(
            checking = false,
            enabled = true,
            authenticated = true,
            user = result.user,
            submitting = false,
            localKeys = localKeysForCurrentServer()
        )
        _browser.value = BrowserState()
        refreshRootsAndBrowse()
    }

    fun loginWithKey(usernameInput: String = "") {
        if (_auth.value.submitting) return
        val username = usernameInput.trim()
        if (username.isEmpty()) {
            _auth.update { it.copy(error = "请输入用户名") }
            return
        }
        val localKey = findLocalKey(username)
        if (localKey == null) {
            _auth.update { it.copy(error = "本机未保存用户「$username」的登录密钥，请取消勾选免密登录并使用密码登录") }
            return
        }
        val url = baseUrl.value
        if (url.isBlank()) return
        scope.launch {
            _auth.update { it.copy(submitting = true, error = null) }
            try {
                val api = apiClient.api(url)
                val challenge = api.keyChallenge(KeyChallengeRequest(localKey.username, localKey.keyId))
                if (challenge.challengeId.isBlank() || challenge.challenge.isBlank()) {
                    throw IllegalStateException("服务端未返回登录挑战")
                }
                val signature = LoginKeyCrypto.sign(
                    localKey.privateKeyPkcs8, challenge.challengeId, challenge.challenge
                )
                val result = api.keyLogin(
                    KeyLoginRequest(
                        username = localKey.username,
                        keyId = localKey.keyId,
                        challengeId = challenge.challengeId,
                        signature = signature
                    )
                )
                if (result.token.isBlank()) {
                    throw IllegalStateException("服务端未返回登录凭证")
                }
                launchAuthenticated(result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val mapped = mapFailure(e)
                val invalidKey = mapped is ApiException && mapped.statusCode == 401 &&
                    mapped.message.contains("密钥无效")
                if (invalidKey) {
                    settingsStore.loginKeys = settingsStore.loginKeys.filterNot { it.keyId == localKey.keyId }
                    _auth.update {
                        it.copy(
                            submitting = false,
                            error = "本机登录密钥已失效，已清除「${localKey.username}」的本机记录；请使用密码登录后重新绑定",
                            localKeys = localKeysForCurrentServer(),
                            keysError = null
                        )
                    }
                } else {
                    _auth.update {
                        it.copy(
                            submitting = false,
                            error = errorMessage(mapped)
                        )
                    }
                }
            }
        }
    }

    fun refreshLoginKeys() {
        if (!_auth.value.enabled || !_auth.value.authenticated || _auth.value.keysLoading) return
        scope.launch {
            _auth.update { it.copy(keysLoading = true, keysError = null) }
            try {
                val list = apiCall { keys() }
                _auth.update {
                    it.copy(
                        keysLoading = false,
                        keys = list,
                        keysError = null,
                        localKeys = localKeysForCurrentServer()
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val mapped = mapFailure(e)
                _auth.update {
                    it.copy(keysLoading = false, keysError = errorMessage(mapped))
                }
            }
        }
    }

    fun registerLocalKey(deviceNameInput: String = "", auto: Boolean = false) {
        val current = _auth.value
        if (current.keyBusy || !current.enabled || !current.authenticated) return
        val username = current.user?.username ?: return
        val url = baseUrl.value
        if (url.isBlank()) return
        scope.launch {
            _auth.update { it.copy(keyBusy = true, keysError = null) }
            try {
                val generated = LoginKeyCrypto.generate()
                val name = deviceNameInput.trim().ifBlank { LoginKeyCrypto.defaultDeviceName() }.take(64)
                val created = apiCall { registerKey(RegisterKeyRequest(name, generated.publicKeyBase64)) }
                val normalizedServer = ServerUrls.normalize(url)
                val local = LocalLoginKey(
                    keyId = created.id,
                    username = username,
                    serverUrl = normalizedServer,
                    deviceName = created.name.ifBlank { name },
                    privateKeyPkcs8 = generated.privateKeyPkcs8,
                    publicKeyBase64 = generated.publicKeyBase64,
                    fingerprint = created.fingerprint.ifBlank { generated.fingerprint }
                )
                settingsStore.loginKeys = settingsStore.loginKeys.filterNot { existing ->
                    existing.username.equals(username, ignoreCase = true) &&
                        runCatching { ServerUrls.normalize(existing.serverUrl) == normalizedServer }.getOrDefault(false)
                } + local
                settingsStore.unmarkKeyBindSkipped(autoBindIdentity(normalizedServer, username))
                _auth.update {
                    it.copy(
                        keyBusy = false,
                        keys = it.keys.filterNot { key -> key.id == created.id } + created,
                        keysError = null,
                        localKeys = localKeysForCurrentServer()
                    )
                }
                postMessage(
                    if (auto) "已为本机自动绑定登录密钥：${local.deviceName}，之后可免密登录"
                    else "已为本机绑定登录密钥：${local.deviceName}"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val mapped = mapFailure(e)
                _auth.update {
                    it.copy(keyBusy = false, keysError = errorMessage(mapped))
                }
                if (auto) {
                    postMessage("本机登录密钥自动绑定失败：${errorMessage(mapped)}")
                }
            }
        }
    }

    fun deleteLoginKey(keyId: Long) {
        if (_auth.value.keyBusy) return
        scope.launch {
            _auth.update { it.copy(keyBusy = true, keysError = null) }
            try {
                apiCall { deleteKey(keyId) }
                val local = settingsStore.loginKeys.firstOrNull { it.keyId == keyId }
                if (local != null) {
                    settingsStore.loginKeys = settingsStore.loginKeys.filterNot { it.keyId == keyId }
                    settingsStore.markKeyBindSkipped(autoBindIdentity(local.serverUrl, local.username))
                }
                _auth.update {
                    it.copy(
                        keyBusy = false,
                        keys = it.keys.filterNot { key -> key.id == keyId },
                        keysError = null,
                        localKeys = localKeysForCurrentServer()
                    )
                }
                postMessage("已移除登录密钥")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val mapped = mapFailure(e)
                _auth.update {
                    it.copy(keyBusy = false, keysError = errorMessage(mapped))
                }
            }
        }
    }

    fun clearLocalLoginKeyRecord(keyId: Long) {
        val local = settingsStore.loginKeys.firstOrNull { it.keyId == keyId } ?: return
        settingsStore.markKeyBindSkipped(autoBindIdentity(local.serverUrl, local.username))
        settingsStore.loginKeys = settingsStore.loginKeys.filterNot { it.keyId == keyId }
        _auth.update { it.copy(localKeys = localKeysForCurrentServer(), keysError = null) }
        postMessage("已清除本机登录密钥记录")
    }

    /** 清理当前服务器的免密登录：删除当前账号在服务端的全部密钥，并清除本机当前服务器保存的全部密钥。 */
    fun clearAllLoginKeys() {
        val current = _auth.value
        if (current.keyBusy || !current.enabled || !current.authenticated) return
        val url = baseUrl.value
        if (url.isBlank()) return
        val normalizedServer = runCatching { ServerUrls.normalize(url) }.getOrNull() ?: return
        val currentUsername = current.user?.username?.trim()?.takeIf { it.isNotBlank() }
        scope.launch {
            _auth.update { it.copy(keyBusy = true, keysError = null) }
            var failedCount = 0
            var fetchFailed = false
            var failureMessage: String? = null
            try {
                val serverKeys = apiCall { keys() }
                for (key in serverKeys) {
                    try {
                        apiCall { deleteKey(key.id) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        failedCount++
                        failureMessage = errorMessage(mapFailure(e))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fetchFailed = true
                failureMessage = errorMessage(mapFailure(e))
            }
            if (currentUsername != null) {
                settingsStore.markKeyBindSkipped(autoBindIdentity(normalizedServer, currentUsername))
            }
            val clearedLocal = settingsStore.loginKeys.filter { key ->
                runCatching { ServerUrls.normalize(key.serverUrl) == normalizedServer }.getOrDefault(false)
            }
            if (clearedLocal.isNotEmpty()) {
                clearedLocal.forEach { key ->
                    if (key.username.isNotBlank()) {
                        settingsStore.markKeyBindSkipped(autoBindIdentity(key.serverUrl, key.username))
                    }
                }
                settingsStore.loginKeys = settingsStore.loginKeys.filterNot { key -> clearedLocal.any { it.keyId == key.keyId } }
            }
            _auth.update {
                it.copy(
                    keyBusy = false,
                    keys = emptyList(),
                    keysError = null,
                    localKeys = localKeysForCurrentServer()
                )
            }
            when {
                fetchFailed -> postMessage("本机免密密钥已清理，但读取服务端密钥失败：${failureMessage ?: "未知错误"}")
                failedCount > 0 -> postMessage("本机免密密钥已清理，但服务端有 $failedCount 把密钥移除失败：${failureMessage ?: "未知错误"}")
                else -> postMessage("已清理本机和服务器保存的登录密钥")
            }
        }
    }

    fun clearAuthError() {
        _auth.update { if (it.error != null) it.copy(error = null) else it }
        if (_auth.value.keysError != null) {
            _auth.update { it.copy(keysError = null) }
        }
    }

    fun logout() {
        scope.launch {
            runCatching { api().logout() }
            settingsStore.authToken = ""
            uploadJobs.values.forEach { it.cancel() }
            downloadJobs.values.forEach { it.cancel() }
            _mediaTarget.value = null
            _browser.value = BrowserState()
            _auth.value = AuthState(
                checking = false,
                enabled = true,
                authenticated = false,
                localKeys = localKeysForCurrentServer()
            )
        }
    }

    private fun onSessionExpired() {
        if (!_auth.value.enabled || _auth.value.submitting) return
        if (!_auth.value.authenticated && _auth.value.user == null) return
        settingsStore.authToken = ""
        _mediaTarget.value = null
        _browser.value = BrowserState()
        _auth.value = AuthState(
            checking = false,
            enabled = true,
            authenticated = false,
            error = "登录已失效，请重新登录",
            localKeys = localKeysForCurrentServer()
        )
    }

    fun isAdmin(): Boolean = !_auth.value.enabled || _auth.value.user?.role == "ADMIN"

    fun rootPermissions(rootName: String?): List<String> {
        if (!_auth.value.enabled) return listOf("READ", "WRITE", "DELETE")
        val root = _browser.value.roots.firstOrNull { it.name == rootName } ?: return emptyList()
        return root.permissions
    }

    fun canWriteRoot(rootName: String?): Boolean = rootPermissions(rootName).contains("WRITE")

    fun canDeleteEntry(entry: FileEntry): Boolean = rootPermissions(entry.root).contains("DELETE")

    fun currentAuthToken(): String = settingsStore.authToken

    // ---------- 服务器配置 ----------

    suspend fun testServer(input: String): Result<String> {
        if (!ServerUrls.isValid(input)) {
            return Result.failure(IllegalArgumentException("服务器地址格式不正确"))
        }
        val normalized = ServerUrls.normalize(input)
        return runCatching {
            val api = apiClient.api(normalized)
            val status = runCatching { api.authStatus() }.getOrNull()
            if (status?.enabled == true && !status.authenticated) {
                rememberServer(normalized)
                return@runCatching "连接成功，该服务已开启访问认证，保存地址后请登录"
            }
            val roots = api.roots()
            val options = try {
                api.rootOptions()
            } catch (_: Exception) {
                null
            }
            buildString {
                append("连接成功，发现 ${roots.size} 个共享目录")
                if (options != null) {
                    append(if (options.dynamicEnabled) "，动态目录管理已开启" else "，动态目录管理已关闭")
                }
            }
        }.fold(
            onSuccess = {
                rememberServer(normalized)
                Result.success(it)
            },
            onFailure = { Result.failure(mapFailure(it)) }
        )
    }

    fun saveServerBaseUrl(input: String): Boolean {
        if (!ServerUrls.isValid(input)) {
            postMessage("服务器地址格式不正确")
            return false
        }
        val normalized = ServerUrls.normalize(input)
        rememberServer(normalized)
        val changed = settingsStore.baseUrl != normalized
        settingsStore.baseUrl = normalized
        if (changed) {
            settingsStore.authToken = ""
            uploadJobs.values.forEach { it.cancel() }
            downloadJobs.values.forEach { it.cancel() }
            _mediaTarget.value = null
        }
        baseUrl.value = normalized
        _browser.value = BrowserState()
        _auth.value = AuthState(checking = true)
        _serverInfo.value = settingsStore.loadServerInfo(normalized)
        checkAuth()
        return true
    }

    private fun rememberServer(input: String) {
        val normalized = ServerUrls.normalize(input)
        if (normalized.isBlank()) return
        val stored = settingsStore.loadServerHistory()
        val updated = ServerHistory.add(stored, normalized)
        if (updated != stored) {
            settingsStore.saveServerHistory(updated)
        }
        _serverHistory.value = updated
    }

    fun removeServerFromHistory(url: String) {
        val updated = ServerHistory.remove(settingsStore.loadServerHistory(), url)
        settingsStore.saveServerHistory(updated)
        _serverHistory.value = updated
    }

    // ---------- 外观设置 ----------

    private fun updateAppearance(transform: (AppearanceSettings) -> AppearanceSettings) {
        val updated = transform(_appearance.value)
        _appearance.value = updated
        settingsStore.saveAppearance(updated)
    }

    fun setBackgroundMode(mode: BackgroundMode) {
        updateAppearance { it.copy(backgroundMode = mode) }
    }

    fun setBackgroundColor(colorArgb: Int) {
        updateAppearance { it.copy(backgroundColor = colorArgb, backgroundMode = BackgroundMode.COLOR) }
    }

    fun setBackgroundImagePath(path: String) {
        updateAppearance {
            it.copy(
                backgroundImagePath = path,
                backgroundMode = if (path.isBlank()) BackgroundMode.DEFAULT else BackgroundMode.IMAGE
            )
        }
    }

    fun setBackgroundImageAlpha(alpha: Float) {
        updateAppearance { it.copy(backgroundImageAlpha = alpha.coerceIn(0f, 1f)) }
    }

    fun resetAppearance() {
        updateAppearance { AppearanceSettings() }
    }

    // ---------- 目录浏览 ----------

    fun setBrowserViewMode(mode: BrowserViewMode) {
        if (_browserViewMode.value == mode) return
        _browserViewMode.value = mode
        settingsStore.browserViewMode = mode
    }

    fun refreshRootsAndBrowse(showRefreshIndicator: Boolean = false) {
        loadJob?.cancel()
        if (showRefreshIndicator) {
            _browser.update { it.copy(refreshing = true) }
        }
        loadJob = scope.launch {
            _browser.update { it.copy(loading = true, error = null) }
            try {
                val roots = apiCall { roots() }
                val options = try {
                    apiCall { rootOptions() }
                } catch (_: Exception) {
                    RootOptions()
                }
                val current = _browser.value
                // selectedRoot == null 表示虚拟根目录 /；不自动跳进第一个共享目录。
                val selected = current.selectedRoot?.takeIf { name -> roots.any { it.name == name } }
                val rootRemoved = current.selectedRoot != null && selected == null
                val path = if (selected != null && selected == current.selectedRoot) current.path else ""
                _browser.update {
                    it.copy(
                        roots = roots,
                        rootOptions = options,
                        selectedRoot = selected,
                        path = path,
                        keyword = if (rootRemoved) "" else it.keyword,
                        scope = if (selected == null) "all" else it.scope,
                        fileType = if (selected == null) "" else it.fileType,
                        entries = if (rootRemoved) emptyList() else it.entries,
                        page = if (rootRemoved) 0 else it.page,
                        total = if (rootRemoved) 0L else it.total,
                        hasMore = if (rootRemoved) false else it.hasMore,
                        initialized = true
                    )
                }
                loadFirstPageInternal()
                loadFavorites()
                if (!updateCheckedOnce) {
                    updateCheckedOnce = true
                    checkForUpdate(manual = false)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _browser.update {
                    it.copy(
                        loading = false,
                        initialized = true,
                        error = errorMessage(e),
                        entries = emptyList(),
                        hasMore = false
                    )
                }
            } finally {
                if (showRefreshIndicator) {
                    _browser.update { it.copy(refreshing = false) }
                }
            }
        }
    }

    fun selectRoot(name: String) {
        if (_browser.value.selectedRoot == name) return
        _browser.update {
            it.copy(
                selectedRoot = name,
                path = "",
                keyword = "",
                scope = "directory",
                fileType = "",
                entries = emptyList(),
                page = 0,
                total = 0,
                hasMore = false,
                error = null
            )
        }
        reload()
    }

    fun navigateToVirtualRoot() {
        val current = _browser.value
        if (current.selectedRoot == null && current.path.isEmpty() && current.keyword.isEmpty() &&
            current.scope == "all" && current.fileType.isEmpty()
        ) {
            return
        }
        _browser.update {
            it.copy(
                selectedRoot = null,
                path = "",
                keyword = "",
                scope = "all",
                fileType = "",
                entries = emptyList(),
                page = 0,
                total = 0,
                hasMore = false,
                error = null
            )
        }
        reload()
    }

    fun navigateTo(path: String) {
        if (_browser.value.selectedRoot == null) return
        val normalized = path.trim('/')
        _browser.update {
            it.copy(
                path = normalized,
                keyword = "",
                scope = "directory",
                fileType = "",
                entries = emptyList(),
                page = 0,
                total = 0,
                hasMore = false,
                error = null
            )
        }
        reload()
    }

    /** 打开指定共享目录下的目录条目（虚拟根目录条目或跨目录搜索结果均适用）。 */
    fun openDirectory(entry: FileEntry) {
        _browser.update {
            it.copy(
                selectedRoot = entry.root,
                path = if (entry.isDirectory()) entry.path else "",
                keyword = "",
                scope = "directory",
                fileType = "",
                entries = emptyList(),
                page = 0,
                total = 0,
                hasMore = false,
                error = null
            )
        }
        reload()
    }

    fun updateKeyword(value: String) {
        _browser.update { it.copy(keyword = value) }
    }

    fun updateSearchScope(scope: String) {
        val normalized = if (_browser.value.selectedRoot == null) "all" else scope
        _browser.update { it.copy(scope = normalized) }
        reload()
    }

    fun updateFileType(fileType: String) {
        val normalized = if (_browser.value.selectedRoot == null) "" else fileType
        _browser.update { it.copy(fileType = normalized) }
        reload()
    }

    fun updateSort(sort: String) {
        _browser.update { it.copy(sort = sort) }
        reload()
    }

    fun toggleOrder() {
        _browser.update { it.copy(order = if (it.order == "asc") "desc" else "asc") }
        reload()
    }

    fun submitSearch() {
        if (_browser.value.selectedRoot == null) {
            _browser.update { it.copy(scope = "all") }
        }
        reload()
    }

    fun clearSearch() {
        _browser.update {
            it.copy(
                keyword = "",
                scope = if (it.selectedRoot == null) "all" else "directory",
                fileType = ""
            )
        }
        reload()
    }

    fun reload() {
        loadJob?.cancel()
        loadJob = scope.launch {
            loadFirstPageInternal()
        }
    }

    private fun buildVirtualRootEntries(roots: List<RootInfo>, order: String): List<FileEntry> {
        val sorted = roots.sortedWith(Comparator { left, right -> NaturalOrder.compare(left.name, right.name) })
        val ordered = if (order == "desc") sorted.reversed() else sorted
        return ordered.map { root ->
            FileEntry(
                root = root.name,
                name = root.name,
                path = "",
                type = "directory",
                size = 0L,
                lastModified = null,
                fileType = "directory",
                extension = ""
            )
        }
    }

    private suspend fun loadFirstPageInternal() {
        val state = _browser.value
        val root = state.selectedRoot
        if (root == null) {
            val keyword = state.keyword.trim()
            if (keyword.isEmpty()) {
                val entries = buildVirtualRootEntries(state.roots, state.order)
                _browser.update {
                    it.copy(
                        entries = entries,
                        page = 0,
                        total = entries.size.toLong(),
                        hasMore = false,
                        loading = false,
                        loadingMore = false,
                        error = null,
                        scope = "all",
                        fileType = ""
                    )
                }
                return
            }
            _browser.update { it.copy(loading = true, loadingMore = false, error = null, scope = "all") }
            try {
                val response = apiCall {
                    browse(
                        root = "",
                        path = "",
                        keyword = keyword,
                        scope = "all",
                        sort = state.sort,
                        order = state.order,
                        fileType = state.fileType,
                        page = 0,
                        size = PAGE_SIZE
                    )
                }
                _browser.update {
                    it.copy(
                        entries = response.entries,
                        page = response.page,
                        total = response.total,
                        hasMore = response.hasMore,
                        folderThumbnailsEnabled = response.folderThumbnailsEnabled,
                        loading = false,
                        error = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _browser.update {
                    it.copy(
                        loading = false,
                        error = errorMessage(e),
                        entries = emptyList(),
                        page = 0,
                        total = 0,
                        hasMore = false
                    )
                }
            }
            return
        }
        _browser.update { it.copy(loading = true, loadingMore = false, error = null) }
        try {
            val response = apiCall {
                browse(
                    root = root,
                    path = state.path,
                    keyword = state.keyword.trim(),
                    scope = state.scope,
                    sort = state.sort,
                    order = state.order,
                    fileType = state.fileType,
                    page = 0,
                    size = PAGE_SIZE
                )
            }
            _browser.update {
                it.copy(
                    entries = response.entries,
                    page = response.page,
                    total = response.total,
                    hasMore = response.hasMore,
                    folderThumbnailsEnabled = response.folderThumbnailsEnabled,
                    loading = false,
                    error = null
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _browser.update {
                it.copy(
                    loading = false,
                    error = errorMessage(e),
                    entries = emptyList(),
                    page = 0,
                    total = 0,
                    hasMore = false
                )
            }
        }
    }

    fun loadMore() {
        val state = _browser.value
        val root = state.selectedRoot
        val keyword = state.keyword.trim()
        if (root == null && keyword.isEmpty()) return
        if (state.loading || state.loadingMore || !state.hasMore) return
        val effectiveRoot = root ?: ""
        val effectivePath = if (root == null) "" else state.path
        val effectiveScope = if (root == null) "all" else state.scope
        scope.launch {
            _browser.update { it.copy(loadingMore = true) }
            try {
                val response = apiCall {
                    browse(
                        root = effectiveRoot,
                        path = effectivePath,
                        keyword = keyword,
                        scope = effectiveScope,
                        sort = state.sort,
                        order = state.order,
                        fileType = state.fileType,
                        page = state.page + 1,
                        size = PAGE_SIZE
                    )
                }
                _browser.update {
                    it.copy(
                        entries = it.entries + response.entries,
                        page = response.page,
                        total = response.total,
                        hasMore = response.hasMore,
                        folderThumbnailsEnabled = response.folderThumbnailsEnabled,
                        loadingMore = false
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _browser.update { it.copy(loadingMore = false) }
                postMessage("加载更多失败：${errorMessage(e)}")
            }
        }
    }

    suspend fun createDirectory(name: String): Result<Unit> {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            return Result.failure(IllegalArgumentException("文件夹名称不能为空，且不能包含斜杠"))
        }
        val state = _browser.value
        val root = state.selectedRoot ?: return Result.failure(IllegalStateException("请先进入一个共享目录"))
        if (!canWriteRoot(root)) {
            return Result.failure(ApiException(403, "当前共享目录没有写入权限"))
        }
        val result = runCatching {
            apiCall {
                createDirectory(CreateDirectoryRequest(root, joinPath(state.path, trimmed)))
            }
            Unit
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        if (result.isSuccess) {
            postMessage("已创建文件夹：$trimmed")
            reload()
        }
        return result
    }

    /** 在指定共享目录的目标路径下新建文件夹（供移动/复制弹窗使用）。 */
    suspend fun createDirectoryAt(root: String, path: String, name: String): Result<Unit> {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == ".." || trimmed.contains('/') || trimmed.contains('\\')) {
            return Result.failure(IllegalArgumentException("文件夹名称不能为空，且不能包含路径分隔符"))
        }
        if (root.isBlank()) {
            return Result.failure(IllegalStateException("请选择目标共享目录"))
        }
        if (!canWriteRoot(root)) {
            return Result.failure(ApiException(403, "当前共享目录没有写入权限"))
        }
        val result = runCatching {
            apiCall {
                createDirectory(CreateDirectoryRequest(root, joinPath(path, trimmed)))
            }
            Unit
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        if (result.isSuccess) {
            postMessage("已创建文件夹：$trimmed")
            if (_browser.value.selectedRoot == root) reload()
        }
        return result
    }

    suspend fun deleteFile(entry: FileEntry, recursive: Boolean = false): Result<Unit> {
        if (!canDeleteEntry(entry)) {
            return Result.failure(ApiException(403, "当前共享目录没有删除权限"))
        }
        val result = runCatching {
            val response = api().deleteFile(entry.root, entry.path, recursive)
            if (!response.isSuccessful) {
                throw apiClient.parseError(HttpException(response))
            }
            Unit
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        if (result.isSuccess) {
            postMessage(if (recursive && entry.isDirectory()) "已递归删除：${entry.name}" else "已删除：${entry.name}")
            reload()
        }
        return result
    }

    suspend fun deleteFiles(entries: List<FileEntry>, recursive: Boolean): Result<BatchDeleteResponse> {
        if (entries.isEmpty()) {
            return Result.failure(IllegalArgumentException("请选择要删除的项目"))
        }
        if (entries.any { !canDeleteEntry(it) }) {
            return Result.failure(ApiException(403, "所选项目中包含没有删除权限的共享目录"))
        }
        val result = runCatching {
            apiCall {
                this.deleteFiles(
                    BatchDeleteRequest(
                        items = entries.map { BatchDeleteItem(it.root, it.path) },
                        recursive = recursive
                    )
                )
            }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.getOrNull()?.let { response ->
            postMessage(
                if (response.failed.isEmpty()) {
                    "已删除 ${response.deleted.size} 项"
                } else {
                    "已删除 ${response.deleted.size} 项，${response.failed.size} 项失败：${response.failed.first().message}"
                }
            )
            reload()
        }
        return result
    }

    // ---------- 文件管理增强（重命名 / 移动 / 复制 / 打包 / 收藏 / 回收站 / 分享） ----------

    suspend fun renameEntry(entry: FileEntry, newName: String): Result<Unit> {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("名称不能为空"))
        if (trimmed.contains('/') || trimmed.contains('\\')) {
            return Result.failure(IllegalArgumentException("名称不能包含斜杠"))
        }
        if (trimmed == entry.name) return Result.success(Unit)
        if (!canWriteRoot(entry.root)) {
            return Result.failure(ApiException(403, "当前共享目录没有写入权限"))
        }
        val result = runCatching {
            apiCall { rename(RenameRequest(entry.root, entry.path, trimmed)) }
            Unit
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        if (result.isSuccess) {
            postMessage("已重命名为：$trimmed")
            reload()
            loadFavorites()
        }
        return result
    }

    suspend fun extractArchive(
        entry: FileEntry,
        password: String,
        onProgress: (ExtractTaskView) -> Unit = {}
    ): Result<ExtractResult> {
        if (entry.isDirectory()) {
            return Result.failure(IllegalArgumentException("只能解压普通文件"))
        }
        if (!canWriteRoot(entry.root)) {
            return Result.failure(ApiException(403, "当前共享目录没有写入权限"))
        }
        val trimmedPassword = password.trim().takeIf { it.isNotEmpty() }
        val request = ExtractRequest(entry.root, entry.path, trimmedPassword)
        val result = runCatching {
            var task = apiCall { startExtract(request) }
            onProgress(task)
            while (task.state == "RUNNING") {
                delay(350)
                task = apiCall { extractTask(task.taskId) }
                onProgress(task)
            }
            when (task.state) {
                "SUCCESS" -> task.result ?: throw IllegalStateException("解压任务未返回结果")
                "FAILED" -> throw IllegalStateException(task.error?.takeIf { it.isNotBlank() } ?: "解压失败")
                else -> throw IllegalStateException("未知的解压任务状态：${task.state}")
            }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.onSuccess { extracted ->
            postMessage("已解压到：${extracted.targetName.ifBlank { "同名文件夹" }}")
            reload()
        }
        return result
    }

    suspend fun moveEntries(
        entries: List<FileEntry>,
        targetRoot: String,
        targetPath: String
    ): Result<FileOperationResponse> = transferEntries(entries, targetRoot, targetPath, move = true)

    suspend fun copyEntries(
        entries: List<FileEntry>,
        targetRoot: String,
        targetPath: String
    ): Result<FileOperationResponse> = transferEntries(entries, targetRoot, targetPath, move = false)

    private suspend fun transferEntries(
        entries: List<FileEntry>,
        targetRoot: String,
        targetPath: String,
        move: Boolean
    ): Result<FileOperationResponse> {
        val verb = if (move) "移动" else "复制"
        if (entries.isEmpty()) return Result.failure(IllegalArgumentException("请选择要$verb 的项目"))
        if (targetRoot.isBlank()) return Result.failure(IllegalArgumentException("请选择目标共享目录"))
        if (!canWriteRoot(targetRoot)) return Result.failure(ApiException(403, "目标共享目录没有写入权限"))
        if (move && entries.any { !canWriteRoot(it.root) }) {
            return Result.failure(ApiException(403, "所选项目中包含只读共享目录，无法移动"))
        }
        val result = runCatching {
            val request = FileItemsRequest(
                items = entries.map { FileItemRef(it.root, it.path) },
                targetRoot = targetRoot,
                targetPath = targetPath.trim('/')
            )
            if (move) apiCall { move(request) } else apiCall { copy(request) }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.getOrNull()?.let { response ->
            val target = if (targetPath.isBlank()) targetRoot else "$targetRoot/$targetPath"
            postMessage(
                if (response.failed.isEmpty()) {
                    "已$verb ${response.completed.size} 项到 $target"
                } else {
                    "已$verb ${response.completed.size} 项，${response.failed.size} 项失败：${response.failed.first().message}"
                }
            )
            reload()
            loadFavorites()
        }
        return result
    }

    suspend fun listDirectories(root: String, path: String): Result<List<FileEntry>> {
        return runCatching {
            val response = apiCall {
                browse(
                    root = root,
                    path = path,
                    keyword = "",
                    scope = "directory",
                    sort = "name",
                    order = "asc",
                    fileType = "",
                    page = 0,
                    size = 500
                )
            }
            response.entries.filter { it.isDirectory() && it.path.isNotBlank() }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
    }

    /** 多选打包下载：服务端流式打包 ZIP，直接写入本机下载目录。 */
    suspend fun archiveEntries(entries: List<FileEntry>): Result<File> {
        if (entries.isEmpty()) return Result.failure(IllegalArgumentException("请选择要打包的项目"))
        return runCatching {
            val api = api()
            val response = api.archive(ArchiveRequest(entries.map { FileItemRef(it.root, it.path) }))
            if (!response.isSuccessful) throw apiClient.parseError(HttpException(response))
            val body = response.body() ?: throw IOException("服务端返回内容为空")
            val fileName = parseArchiveFileName(response.headers()["Content-Disposition"]) ?: defaultArchiveName()
            val temp = File(System.getProperty("java.io.tmpdir"), "filehub-archive-${System.currentTimeMillis()}.zip")
            try {
                body.byteStream().use { input ->
                    FileOutputStream(temp).use { output -> input.copyTo(output, 64 * 1024) }
                }
                moveToDownloadDirectory(temp, fileName)
            } finally {
                temp.delete()
            }
        }.fold(
            onSuccess = {
                postMessage("打包完成，已保存到 ${it.absolutePath}")
                Result.success(it)
            },
            onFailure = { Result.failure(mapFailure(it)) }
        )
    }

    private fun parseArchiveFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8 = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(header)?.groupValues?.getOrNull(1)
        val raw = utf8 ?: Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(header)?.groupValues?.getOrNull(1)
        return raw?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            ?.takeIf { it.isNotBlank() }
    }

    private fun defaultArchiveName(): String =
        "filehub-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.zip"

    fun loadFavorites() {
        scope.launch {
            try {
                _favorites.value = apiCall { favorites() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    suspend fun toggleFavorite(entry: FileEntry): Result<Boolean> {
        if (entry.path.isBlank()) return Result.failure(IllegalArgumentException("共享目录根不能收藏"))
        val wasFavorite = _favorites.value.any { it.root == entry.root && it.path == entry.path }
        val result = runCatching {
            if (wasFavorite) {
                apiCall { removeFavorite(entry.root, entry.path) }
            } else {
                apiCall { addFavorite(FavoriteRequest(entry.root, entry.path)) }
            }
            !wasFavorite
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.onSuccess { added ->
            if (wasFavorite) {
                _favorites.update { list -> list.filterNot { it.root == entry.root && it.path == entry.path } }
            }
            postMessage(if (added) "已收藏：${entry.name}" else "已取消收藏：${entry.name}")
            loadFavorites()
        }.onFailure { postMessage("收藏操作失败：${errorMessage(it)}") }
        return result
    }

    suspend fun removeFavoriteItem(item: FavoriteItem): Result<Unit> {
        val result = runCatching {
            apiCall { removeFavorite(item.root, item.path) }
            Unit
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        if (result.isSuccess) {
            _favorites.update { list -> list.filterNot { it.root == item.root && it.path == item.path } }
            loadFavorites()
        }
        return result
    }

    fun openFavorite(item: FavoriteItem) {
        val targetRoot = _browser.value.roots.firstOrNull { it.name == item.root }
        if (targetRoot == null) {
            postMessage("共享目录不存在或无权访问：${item.root}")
            return
        }
        _browser.update {
            it.copy(
                selectedRoot = targetRoot.name,
                path = if (item.directory) item.path.trim('/') else parentPath(item.path),
                keyword = "",
                scope = "directory",
                fileType = "",
                entries = emptyList(),
                page = 0,
                total = 0,
                hasMore = false,
                error = null
            )
        }
        reload()
    }

    suspend fun loadTrashList(): Result<List<TrashItem>> = runCatching {
        apiCall { trash() }
    }.fold(
        onSuccess = { Result.success(it) },
        onFailure = { Result.failure(mapFailure(it)) }
    )

    suspend fun restoreTrashItem(id: String): Result<Unit> {
        val result = runCatching {
            apiCall { restoreTrash(id) }
            Unit
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        if (result.isSuccess) {
            postMessage("已还原到原位置")
            reload()
            loadFavorites()
        }
        return result
    }

    suspend fun purgeTrashItem(id: String): Result<Unit> {
        val result = runCatching {
            apiCall { purgeTrash(id) }
            Unit
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        if (result.isSuccess) postMessage("已永久删除")
        return result
    }

    suspend fun emptyTrashForRoots(roots: List<String>): Result<Int> {
        val distinct = roots.distinct().filter { it.isNotBlank() }
        if (distinct.isEmpty()) return Result.success(0)
        val result = runCatching {
            var removed = 0
            for (root in distinct) {
                removed += apiCall { emptyTrash(EmptyTrashRequest(root)) }.removed
            }
            removed
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.onSuccess { postMessage("已清空回收站，共移除 $it 项") }
        return result
    }

    suspend fun loadShareList(): Result<List<ShareItem>> = runCatching {
        apiCall { shares() }
    }.fold(
        onSuccess = { Result.success(it) },
        onFailure = { Result.failure(mapFailure(it)) }
    )

    suspend fun createShareLink(entry: FileEntry, ttlSeconds: Long?, password: String? = null): Result<ShareItem> {
        if (entry.isDirectory()) return Result.failure(IllegalArgumentException("仅支持分享文件，暂不支持分享文件夹"))
        val sharePassword = password?.takeIf { it.isNotBlank() }
        val result = runCatching {
            apiCall { createShare(CreateShareRequest(entry.root, entry.path, ttlSeconds, sharePassword)) }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.onSuccess { postMessage("已创建分享链接：${it.fileName}") }
        return result
    }

    suspend fun revokeShareLink(code: String): Result<Unit> {
        val result = runCatching {
            apiCall { revokeShare(code) }
            Unit
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        if (result.isSuccess) postMessage("已撤销分享链接")
        return result
    }

    // ---------- 文本预览 / 系统应用打开 ----------

    fun downloadBytes(entry: FileEntry, maxBytes: Long? = null): ByteArray {
        val url = apiClient.mediaUrl(baseUrl.value, entry.root, entry.path)
        val builder = Request.Builder().url(url)
        val token = settingsStore.authToken
        if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")
        apiClient.transferHttpClient.newCall(builder.build()).execute().use { response ->
            if (response.code == 401) {
                onSessionExpired()
                throw ApiException(401, "未登录或登录已失效")
            }
            if (!response.isSuccessful) throw IOException("请求失败：HTTP ${response.code}")
            val body = response.body ?: throw IOException("响应内容为空")
            body.byteStream().use { input ->
                if (maxBytes == null) return input.readBytes()
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (total < maxBytes) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    val remaining = (maxBytes - total).coerceAtMost(read.toLong()).toInt()
                    out.write(buffer, 0, remaining)
                    total += remaining
                    if (remaining < read) break
                }
                return out.toByteArray()
            }
        }
    }

    suspend fun loadTextContent(entry: FileEntry): Result<TextPreviewData> = runCatching {
        withContext(Dispatchers.IO) {
            val maxBytes = 512 * 1024L
            val bytes = downloadBytes(entry, maxBytes + 1)
            val truncated = bytes.size > maxBytes || entry.size > maxBytes
            val shown = if (bytes.size > maxBytes) bytes.copyOf(maxBytes.toInt()) else bytes
            TextPreviewData(
                text = String(shown, Charsets.UTF_8),
                truncated = truncated,
                totalBytes = if (entry.size > 0) entry.size else bytes.size.toLong()
            )
        }
    }.fold(
        onSuccess = { Result.success(it) },
        onFailure = { Result.failure(mapFailure(it)) }
    )

    /** 下载音频/PDF/Office 等文件到缓存目录，并交给系统默认应用打开。 */
    suspend fun openWithSystemApp(entry: FileEntry): Result<Unit> {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val dir = File(System.getProperty("java.io.tmpdir"), "file-hub-preview").apply { mkdirs() }
                dir.listFiles()?.forEach { if (it.isFile) it.delete() }
                val safeName = entry.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "preview.bin" }
                val target = File(dir, safeName)
                val bytes = downloadBytes(entry)
                FileOutputStream(target).use { it.write(bytes) }
                if (!Desktop.isDesktopSupported()) throw IllegalStateException("当前系统不支持调用默认应用")
                Desktop.getDesktop().open(target)
                Unit
            }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.onFailure { postMessage("打开失败：${errorMessage(it)}") }
        return result
    }

    // ---------- 客户端更新 ----------

    fun currentVersionName(): String = AppVersion.NAME

    fun checkForUpdate(manual: Boolean = false) {
        if (_updateState.value.checking) return
        _updateState.update {
            it.copy(checking = true, manual = manual || it.manual, error = null, installError = null)
        }
        scope.launch {
            val result = runCatching {
                apiCall { appUpdate(AppVersion.platform) }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { error ->
                    if (error is ApiException && error.statusCode == 404) Result.success(null)
                    else Result.failure(mapFailure(error))
                }
            )
            _updateState.update { state ->
                result.fold(
                    onSuccess = { info ->
                        val hasUpdate = info != null && (info.versionCode ?: 0) > AppVersion.CODE
                        state.copy(
                            checking = false,
                            info = info,
                            hasUpdate = hasUpdate,
                            upToDate = info == null || !hasUpdate,
                            error = null,
                            installerPath = null,
                            downloadedBytes = 0L,
                            totalBytes = info?.size ?: 0L
                        )
                    },
                    onFailure = { error -> state.copy(checking = false, error = errorMessage(error)) }
                )
            }
        }
    }

    fun resetUpdateDialogState() {
        _updateState.update { it.copy(manual = false, installError = null) }
    }

    fun downloadUpdate() {
        val state = _updateState.value
        val info = state.info ?: return
        if (state.downloading) return
        val dir = File(System.getProperty("java.io.tmpdir"), "file-hub-updates").apply { mkdirs() }
        val target = File(dir, info.fileName.ifBlank { "file-hub-desktop-update.bin" })
        val url = ServerUrls.normalize(baseUrl.value) + "api/app-updates/${AppVersion.platform}/download"
        updateJob?.cancel()
        _updateState.update {
            it.copy(
                downloading = true,
                downloadedBytes = 0L,
                totalBytes = info.size,
                installerPath = null,
                error = null,
                installError = null
            )
        }
        updateJob = scope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(url).build()
                apiClient.transferHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("下载失败：HTTP ${response.code}")
                    val body = response.body ?: throw IOException("响应内容为空")
                    val total = if (body.contentLength() > 0) body.contentLength() else info.size
                    var downloaded = 0L
                    var lastReported = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(target).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (downloaded - lastReported >= 256 * 1024) {
                                    lastReported = downloaded
                                    _updateState.update { it.copy(downloadedBytes = downloaded, totalBytes = total) }
                                }
                            }
                        }
                    }
                    _updateState.update { it.copy(downloadedBytes = downloaded, totalBytes = total) }
                    if (info.sha256.isNotBlank() && !sha256Hex(target).equals(info.sha256, ignoreCase = true)) {
                        target.delete()
                        throw IOException("安装包校验失败，请重新下载")
                    }
                }
                _updateState.update { it.copy(downloading = false, installerPath = target.absolutePath) }
                postMessage("新版本下载完成，可点击安装")
            } catch (e: CancellationException) {
                _updateState.update { it.copy(downloading = false) }
                throw e
            } catch (e: Exception) {
                _updateState.update { it.copy(downloading = false, error = errorMessage(e)) }
            }
        }
    }

    fun cancelUpdateDownload() {
        updateJob?.cancel()
        updateJob = null
        _updateState.update { it.copy(downloading = false, downloadedBytes = 0L) }
    }

    fun installUpdate(): Boolean {
        val path = _updateState.value.installerPath ?: return false
        val file = File(path)
        if (!file.exists()) {
            _updateState.update { it.copy(installError = "安装包不存在，请重新下载") }
            return false
        }
        return try {
            Desktop.getDesktop().open(file)
            true
        } catch (e: Exception) {
            _updateState.update { it.copy(installError = "无法启动安装程序：${e.message ?: "未知错误"}") }
            false
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    // ---------- 动态共享目录管理 ----------

    fun refreshRootsOnly() {
        scope.launch {
            try {
                val roots = apiCall { roots() }
                val options = try {
                    apiCall { rootOptions() }
                } catch (_: Exception) {
                    _browser.value.rootOptions
                }
                val current = _browser.value
                val selected = current.selectedRoot?.takeIf { name -> roots.any { it.name == name } }
                val rootRemoved = current.selectedRoot != null && selected == null
                val atVirtualRootList = selected == null && current.keyword.isBlank()
                _browser.update {
                    val entries = when {
                        rootRemoved -> emptyList()
                        atVirtualRootList -> buildVirtualRootEntries(roots, it.order)
                        else -> it.entries
                    }
                    it.copy(
                        roots = roots,
                        rootOptions = options,
                        selectedRoot = selected,
                        path = if (selected == null) "" else it.path,
                        keyword = if (rootRemoved) "" else it.keyword,
                        scope = if (selected == null) "all" else it.scope,
                        fileType = if (selected == null) "" else it.fileType,
                        entries = entries,
                        total = when {
                            rootRemoved -> 0L
                            atVirtualRootList -> entries.size.toLong()
                            else -> it.total
                        },
                        hasMore = if (rootRemoved) false else it.hasMore
                    )
                }
            } catch (e: Exception) {
                postMessage("刷新共享目录失败：${errorMessage(e)}")
            }
        }
    }

    private suspend fun refreshAfterRootChanged(modifiedName: String? = null) {
        try {
            val roots = apiCall { roots() }
            val options = try {
                apiCall { rootOptions() }
            } catch (_: Exception) {
                _browser.value.rootOptions
            }
            val current = _browser.value
            val selected = current.selectedRoot?.takeIf { name -> roots.any { it.name == name } }
            val rootRemoved = current.selectedRoot != null && selected == null
            var path = current.path
            var keyword = current.keyword
            if (rootRemoved) {
                path = ""
                keyword = ""
            } else if (selected != null && selected == modifiedName) {
                path = ""
            }
            if (selected == null) {
                path = ""
            }
            val scope = if (selected == null) "all" else current.scope
            _browser.update {
                it.copy(
                    roots = roots,
                    rootOptions = options,
                    selectedRoot = selected,
                    path = path,
                    keyword = keyword,
                    scope = scope,
                    fileType = if (selected == null) "" else current.fileType,
                    entries = if (selected == current.selectedRoot && path == current.path) it.entries else emptyList()
                )
            }
            loadFirstPageInternal()
        } catch (e: Exception) {
            postMessage("刷新共享目录失败：${errorMessage(e)}")
        }
    }

    suspend fun addRoot(name: String, path: String, missingPolicy: String): Result<RootChangeResult> {
        val result = runCatching {
            apiCall { addRoot(CreateRootRequest(name.trim(), path.trim(), missingPolicy)) }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.onSuccess {
            postMessage("已新增共享目录：${it.name}")
            refreshAfterRootChanged()
        }
        return result
    }

    suspend fun updateRoot(name: String, path: String, missingPolicy: String): Result<RootChangeResult> {
        val result = runCatching {
            apiCall { updateRoot(name, UpdateRootRequest(path.trim(), missingPolicy)) }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.onSuccess {
            postMessage(buildString {
                append("已修改共享目录：${it.name}")
                if (it.invalidatedLinks > 0) append("，失效链接 ${it.invalidatedLinks} 个")
                if (it.removedUploadSessions > 0) append("，清理上传任务 ${it.removedUploadSessions} 个")
            })
            refreshAfterRootChanged(modifiedName = name)
        }
        return result
    }

    suspend fun deleteRoot(name: String): Result<RootChangeResult> {
        val result = runCatching {
            apiCall { deleteRoot(name) }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.onSuccess {
            postMessage(buildString {
                append("已删除共享目录：${it.name}")
                append("，失效链接 ${it.invalidatedLinks} 个")
                append("，清理上传任务 ${it.removedUploadSessions} 个")
                if (it.warnings.isNotEmpty()) append("，警告 ${it.warnings.size} 条")
            })
            refreshAfterRootChanged()
        }
        return result
    }

    // ---------- 媒体查看 ----------

    fun openImage(entry: FileEntry) {
        val images = _browser.value.entries.filter { it.isImage() }
        if (images.isEmpty()) return
        val index = images.indexOfFirst { it.root == entry.root && it.path == entry.path }.coerceAtLeast(0)
        _mediaTarget.value = MediaTarget.ImageViewer(images, index)
    }

    fun openVideo(entry: FileEntry) {
        val videos = _browser.value.entries.filter { it.isVideo() }
        val index = videos.indexOfFirst { it.root == entry.root && it.path == entry.path }
        _mediaTarget.value = if (index >= 0) {
            MediaTarget.VideoPlayer(entry, videos, index)
        } else {
            MediaTarget.VideoPlayer(entry)
        }
    }

    fun playVideoAt(index: Int) {
        val target = _mediaTarget.value as? MediaTarget.VideoPlayer ?: return
        if (target.videos.isEmpty()) return
        val next = Math.floorMod(index, target.videos.size)
        _mediaTarget.value = MediaTarget.VideoPlayer(target.videos[next], target.videos, next)
    }

    fun closeMedia() {
        _mediaTarget.value = null
    }

    private fun withMediaToken(url: String): String {
        val token = settingsStore.authToken
        if (token.isBlank()) return url
        return url.toHttpUrl().newBuilder()
            .addQueryParameter("access_token", token)
            .build()
            .toString()
    }

    fun mediaUrl(entry: FileEntry): String =
        withMediaToken(apiClient.mediaUrl(baseUrl.value, entry.root, entry.path))

    fun thumbnailUrl(entry: FileEntry, size: Int = 320): String {
        val version = _browser.value.thumbnailRevisions[thumbnailKey(entry)] ?: 0
        return withMediaToken(
            apiClient.thumbnailUrl(baseUrl.value, entry.root, entry.path, size = size, version = version)
        )
    }

    suspend fun loadThumbnailMeta(entry: FileEntry): Result<ThumbnailInfo> {
        return runCatching {
            apiCall { thumbnailMeta(entry.root, entry.path) }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
    }

    suspend fun refreshThumbnail(entry: FileEntry, timeSeconds: Double?): Result<ThumbnailInfo> {
        if (!canWriteRoot(entry.root)) {
            return Result.failure(ApiException(403, "当前共享目录没有修改封面权限"))
        }
        val result = runCatching {
            apiCall { refreshThumbnail(RefreshThumbnailRequest(entry.root, entry.path, timeSeconds)) }
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure(mapFailure(it)) }
        )
        result.onSuccess { info ->
            val key = thumbnailKey(entry)
            _browser.update { state ->
                val next = (state.thumbnailRevisions[key] ?: 0) + 1
                state.copy(thumbnailRevisions = state.thumbnailRevisions + (key to next))
            }
            val message = if (timeSeconds == null) {
                "已恢复自动抽帧并更新封面"
            } else {
                "已在 ${formatFrameSeconds(info.frameTimeSeconds ?: timeSeconds)} 秒处更新封面"
            }
            postMessage(message)
        }
        return result
    }

    private fun thumbnailKey(entry: FileEntry): String = "${entry.root}\u0000${entry.path}"

    private fun formatFrameSeconds(seconds: Double): String =
        BigDecimal.valueOf(seconds).stripTrailingZeros().toPlainString()

    // ---------- 传输面板 ----------

    fun setShowTransferDialog(show: Boolean) {
        _showTransferDialog.value = show
    }

    // ---------- 上传任务 ----------

    @Synchronized
    private fun updateUploadTasks(transform: (List<UploadTask>) -> List<UploadTask>) {
        val updated = transform(_uploadTasks.value)
        _uploadTasks.value = updated
        settingsStore.saveUploadTasks(updated)
    }

    private fun updateUploadTask(id: String, transform: (UploadTask) -> UploadTask) {
        updateUploadTasks { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }

    private fun findUploadTask(id: String): UploadTask? = _uploadTasks.value.firstOrNull { it.id == id }

    fun enqueueLocalFiles(files: List<File>) {
        val state = _browser.value
        val root = state.selectedRoot ?: run {
            postMessage("请先进入一个共享目录再上传")
            return
        }
        if (!canWriteRoot(root)) {
            postMessage("当前共享目录只有只读权限，无法上传")
            return
        }
        val valid = files.filter { it.isFile }
        if (valid.isEmpty()) {
            postMessage("没有可上传的文件")
            return
        }
        val tasks = mutableListOf<UploadTask>()
        for (file in valid) {
            val size = file.length()
            if (size < 0) {
                postMessage("无法读取文件大小：${file.name}")
                continue
            }
            tasks.add(
                UploadTask(
                    id = UUID.randomUUID().toString(),
                    root = root,
                    targetPath = state.path,
                    localPath = file.absolutePath,
                    fileName = file.name,
                    size = size
                )
            )
        }
        if (tasks.isEmpty()) return
        updateUploadTasks { it + tasks }
        setShowTransferDialog(true)
        tasks.forEach { startUpload(it.id) }
    }

    fun enqueueLocalFolder(dir: File) {
        val state = _browser.value
        val root = state.selectedRoot ?: run {
            postMessage("请先进入一个共享目录再上传")
            return
        }
        if (!canWriteRoot(root)) {
            postMessage("当前共享目录只有只读权限，无法上传")
            return
        }
        if (!dir.isDirectory) {
            postMessage("无法读取所选文件夹")
            return
        }
        scope.launch(Dispatchers.IO) {
            val folderName = dir.name.ifBlank { "folder" }
            val collected = mutableListOf<UploadTask>()
            dir.walkTopDown().forEach { file ->
                if (file.isFile) {
                    val relative = file.relativeTo(dir).path.replace(File.separatorChar, '/')
                    val relativeDir = relative.substringBeforeLast('/', "")
                    val targetPath = if (relativeDir.isEmpty()) {
                        joinPath(state.path, folderName)
                    } else {
                        joinPath(joinPath(state.path, folderName), relativeDir)
                    }
                    val size = file.length()
                    if (size >= 0) {
                        collected.add(
                            UploadTask(
                                id = UUID.randomUUID().toString(),
                                root = root,
                                targetPath = targetPath,
                                localPath = file.absolutePath,
                                fileName = file.name,
                                size = size
                            )
                        )
                    }
                }
            }
            if (collected.isEmpty()) {
                postMessage("所选文件夹中没有文件")
                return@launch
            }
            updateUploadTasks { it + collected }
            setShowTransferDialog(true)
            collected.forEach { startUpload(it.id) }
        }
    }

    private fun startUpload(id: String) {
        if (uploadJobs[id]?.isActive == true) return
        var jobRef: Job? = null
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            var acquired = false
            try {
                uploadSemaphore.acquire()
                acquired = true
                var task = findUploadTask(id) ?: return@launch
                val source = File(task.localPath)
                if (!source.isFile) {
                    throw IOException("本地文件不存在：${task.localPath}")
                }
                updateUploadTask(id) { it.copy(status = UploadStatus.UPLOADING, error = null) }
                task = findUploadTask(id) ?: return@launch

                var uploadId = task.uploadId
                if (uploadId != null) {
                    val existingUploadId = uploadId
                    try {
                        val session = apiCall { getUpload(existingUploadId) }
                        updateUploadTask(id) {
                            it.copy(
                                chunkSize = session.chunkSize,
                                totalParts = session.totalParts,
                                uploadedParts = session.uploadedParts
                            )
                        }
                    } catch (e: ApiException) {
                        if (e.statusCode == 404) {
                            uploadId = null
                            updateUploadTask(id) {
                                it.copy(uploadId = null, uploadedParts = emptyList(), status = UploadStatus.UPLOADING)
                            }
                        } else {
                            throw e
                        }
                    }
                }

                task = findUploadTask(id) ?: return@launch
                if (uploadId == null) {
                    val session: UploadSessionInfo = try {
                        apiCall {
                            initUpload(
                                InitUploadRequest(
                                    root = task.root,
                                    targetPath = task.targetPath,
                                    fileName = task.fileName,
                                    size = task.size,
                                    overwrite = task.overwrite
                                )
                            )
                        }
                    } catch (e: ApiException) {
                        if (e.statusCode == 409) {
                            updateUploadTask(id) {
                                it.copy(status = UploadStatus.CONFLICT, error = e.message)
                            }
                            return@launch
                        }
                        throw e
                    }
                    uploadId = session.uploadId
                    updateUploadTask(id) {
                        it.copy(
                            uploadId = session.uploadId,
                            chunkSize = session.chunkSize,
                            totalParts = session.totalParts,
                            uploadedParts = session.uploadedParts
                        )
                    }
                }

                task = findUploadTask(id) ?: return@launch
                val uploaded = task.uploadedParts.toMutableSet()
                val activeUploadId = uploadId!!
                for (part in 0 until task.totalParts) {
                    if (part in uploaded) continue
                    val offset = part.toLong() * task.chunkSize
                    val length = minOf(task.chunkSize.toLong(), task.size - offset)
                    if (length <= 0) continue
                    val body = FilePartRequestBody(source, offset, length)
                    apiCall { uploadPart(activeUploadId, part, body) }
                    uploaded.add(part)
                    updateUploadTask(id) { it.copy(uploadedParts = uploaded.toList()) }
                }

                val completed = apiCall { completeUpload(activeUploadId) }
                updateUploadTask(id) {
                    it.copy(
                        status = UploadStatus.COMPLETED,
                        uploadedParts = (0 until it.totalParts).toList(),
                        error = null
                    )
                }
                cleanupCompletedTransfersIfEnabled()
                val browserState = _browser.value
                if (browserState.selectedRoot == completed.root ||
                    (browserState.selectedRoot == null && browserState.keyword.isNotBlank())
                ) {
                    reload()
                }
            } catch (e: CancellationException) {
                val current = findUploadTask(id)
                if (current != null && current.status == UploadStatus.UPLOADING) {
                    updateUploadTask(id) { it.copy(status = UploadStatus.PAUSED) }
                }
                throw e
            } catch (e: Exception) {
                updateUploadTask(id) {
                    it.copy(status = UploadStatus.FAILED, error = errorMessage(e))
                }
            } finally {
                if (acquired) {
                    uploadSemaphore.release()
                }
                if (jobRef != null) {
                    uploadJobs.remove(id, jobRef)
                }
            }
        }
        jobRef = job
        uploadJobs[id] = job
        job.start()
    }

    fun pauseUpload(id: String) {
        uploadJobs.remove(id)?.cancel()
        updateUploadTask(id) {
            if (it.status == UploadStatus.UPLOADING || it.status == UploadStatus.PENDING) {
                it.copy(status = UploadStatus.PAUSED)
            } else {
                it
            }
        }
    }

    fun resumeUpload(id: String) {
        val task = findUploadTask(id) ?: return
        if (task.status != UploadStatus.PAUSED && task.status != UploadStatus.FAILED) return
        updateUploadTask(id) { it.copy(status = UploadStatus.PENDING, error = null) }
        startUpload(id)
    }

    fun overwriteUpload(id: String) {
        val task = findUploadTask(id) ?: return
        if (task.status != UploadStatus.CONFLICT) return
        val oldUploadId = task.uploadId
        updateUploadTask(id) {
            it.copy(
                status = UploadStatus.PENDING,
                overwrite = true,
                uploadId = null,
                uploadedParts = emptyList(),
                error = null
            )
        }
        if (oldUploadId != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { api().cancelUpload(oldUploadId) }
            }
        }
        startUpload(id)
    }

    /** 上传冲突时保留两者：自动在文件名后追加 (1)、(2)… 作为新名称重试上传。 */
    fun keepBothUpload(id: String) {
        val task = findUploadTask(id) ?: return
        if (task.status != UploadStatus.CONFLICT) return
        val oldUploadId = task.uploadId
        updateUploadTask(id) {
            it.copy(
                status = UploadStatus.PENDING,
                fileName = nextAvailableFileName(it.fileName),
                overwrite = false,
                uploadId = null,
                uploadedParts = emptyList(),
                error = null
            )
        }
        if (oldUploadId != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { api().cancelUpload(oldUploadId) }
            }
        }
        startUpload(id)
    }

    fun cancelUpload(id: String) {
        uploadJobs.remove(id)?.cancel()
        val task = findUploadTask(id)
        if (task?.uploadId != null) {
            scope.launch(Dispatchers.IO) {
                runCatching { api().cancelUpload(task.uploadId) }
            }
        }
        updateUploadTasks { list -> list.filterNot { it.id == id } }
    }

    fun dismissUpload(id: String) {
        val task = findUploadTask(id)
        if (task != null && (task.status == UploadStatus.UPLOADING || task.status == UploadStatus.PENDING)) {
            return
        }
        updateUploadTasks { list -> list.filterNot { it.id == id } }
    }

    fun clearFinishedTransfers() {
        updateUploadTasks { list ->
            list.filterNot { it.status == UploadStatus.COMPLETED || it.status == UploadStatus.FAILED }
        }
        updateDownloadTasks { list ->
            list.filterNot {
                it.status == DownloadStatus.COMPLETED ||
                    it.status == DownloadStatus.FAILED ||
                    it.status == DownloadStatus.CANCELLED
            }
        }
    }

    fun setAutoClearCompletedTransfers(enabled: Boolean) {
        _autoClearCompletedTransfers.value = enabled
        settingsStore.autoClearCompletedTransfers = enabled
        if (enabled) {
            cleanupCompletedTransfersIfEnabled()
        }
    }

    private fun cleanupCompletedTransfersIfEnabled() {
        if (!_autoClearCompletedTransfers.value) return
        if (_uploadTasks.value.any { it.status == UploadStatus.COMPLETED }) {
            updateUploadTasks { list -> list.filterNot { it.status == UploadStatus.COMPLETED } }
        }
        if (_downloadTasks.value.any { it.status == DownloadStatus.COMPLETED }) {
            updateDownloadTasks { list -> list.filterNot { it.status == DownloadStatus.COMPLETED } }
        }
    }

    // ---------- 下载任务 ----------

    @Synchronized
    private fun updateDownloadTasks(transform: (List<DownloadTask>) -> List<DownloadTask>) {
        _downloadTasks.value = transform(_downloadTasks.value)
    }

    private fun updateDownloadTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        updateDownloadTasks { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun findDownloadTask(id: String): DownloadTask? = _downloadTasks.value.firstOrNull { it.id == id }

    private fun downloadPartFile(root: String, path: String): File {
        val dir = settingsStore.downloadPartsDirectory().toFile().apply { mkdirs() }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$root|$path".toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return File(dir, "$digest.part")
    }

    fun downloadFile(entry: FileEntry) {
        if (entry.isDirectory()) return
        val existing = _downloadTasks.value.firstOrNull {
            it.root == entry.root && it.path == entry.path &&
                (it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.FAILED)
        }
        if (existing != null) {
            setShowTransferDialog(true)
            return
        }
        val task = DownloadTask(
            id = UUID.randomUUID().toString(),
            root = entry.root,
            path = entry.path,
            fileName = entry.name,
            totalSize = entry.size
        )
        updateDownloadTasks { it + task }
        setShowTransferDialog(true)
        startDownload(task.id)
    }

    private fun startDownload(id: String) {
        if (downloadJobs[id]?.isActive == true) return
        var jobRef: Job? = null
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            try {
                val task = findDownloadTask(id) ?: return@launch
                val url = apiClient.mediaUrl(baseUrl.value, task.root, task.path)
                val partFile = downloadPartFile(task.root, task.path)
                var existing = if (partFile.exists()) partFile.length() else 0L
                if (task.totalSize > 0 && existing > task.totalSize) {
                    partFile.delete()
                    existing = 0L
                }
                if (task.totalSize <= 0 || existing < task.totalSize) {
                    val requestBuilder = Request.Builder().url(url)
                    if (existing > 0) requestBuilder.header("Range", "bytes=$existing-")
                    apiClient.transferHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                        if (response.code == 416) {
                            // 可能已完整下载，交由后续移动处理
                        } else if (response.code == 401) {
                            onSessionExpired()
                            throw IOException("未登录或登录已失效")
                        } else if (!response.isSuccessful) {
                            throw IOException("下载失败：HTTP ${response.code}")
                        } else {
                            val append = existing > 0 && response.code == 206
                            if (existing > 0 && response.code == 200) {
                                existing = 0L
                            }
                            val body = response.body ?: throw IOException("响应内容为空")
                            val total = if (body.contentLength() >= 0) existing + body.contentLength() else task.totalSize
                            updateDownloadTask(id) {
                                it.copy(downloaded = existing, totalSize = if (total > 0) total else it.totalSize)
                            }
                            body.byteStream().use { input ->
                                FileOutputStream(partFile, append).use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    var downloaded = existing
                                    var lastReported = 0L
                                    while (true) {
                                        val read = input.read(buffer)
                                        if (read < 0) break
                                        output.write(buffer, 0, read)
                                        downloaded += read
                                        if (downloaded - lastReported >= 256 * 1024) {
                                            lastReported = downloaded
                                            updateDownloadTask(id) { it.copy(downloaded = downloaded) }
                                        }
                                    }
                                    updateDownloadTask(id) { it.copy(downloaded = downloaded) }
                                }
                            }
                        }
                    }
                }
                val finalSize = partFile.length()
                val savedFile = moveToDownloadDirectory(partFile, task.fileName)
                updateDownloadTask(id) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        downloaded = finalSize,
                        totalSize = if (it.totalSize > 0) it.totalSize else finalSize,
                        savedLocation = savedFile.absolutePath,
                        error = null
                    )
                }
                cleanupCompletedTransfersIfEnabled()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateDownloadTask(id) {
                    it.copy(status = DownloadStatus.FAILED, error = errorMessage(e))
                }
            } finally {
                if (jobRef != null) {
                    downloadJobs.remove(id, jobRef)
                }
            }
        }
        jobRef = job
        downloadJobs[id] = job
        job.start()
    }

    private fun moveToDownloadDirectory(partFile: File, originalName: String): File {
        val dir = settingsStore.resolveDownloadDirectory()
        Files.createDirectories(dir)
        val safeName = originalName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "download.bin" }
        var target = dir.resolve(safeName)
        val dot = safeName.lastIndexOf('.')
        val base = if (dot > 0) safeName.substring(0, dot) else safeName
        val ext = if (dot > 0) safeName.substring(dot) else ""
        var index = 1
        while (Files.exists(target)) {
            target = dir.resolve("$base ($index)$ext")
            index++
        }
        return try {
            Files.move(partFile.toPath(), target, StandardCopyOption.REPLACE_EXISTING)
            target.toFile()
        } catch (_: Exception) {
            Files.copy(partFile.toPath(), target, StandardCopyOption.REPLACE_EXISTING)
            partFile.delete()
            target.toFile()
        }
    }

    fun retryDownload(id: String) {
        val task = findDownloadTask(id) ?: return
        if (task.status != DownloadStatus.FAILED) return
        updateDownloadTask(id) { it.copy(status = DownloadStatus.DOWNLOADING, error = null) }
        startDownload(id)
    }

    fun cancelDownload(id: String) {
        val task = findDownloadTask(id)
        downloadJobs.remove(id)?.cancel()
        if (task != null) {
            downloadPartFile(task.root, task.path).delete()
        }
        updateDownloadTasks { list -> list.filterNot { it.id == id } }
    }

    fun dismissDownload(id: String) {
        val task = findDownloadTask(id) ?: return
        if (task.status == DownloadStatus.DOWNLOADING) return
        updateDownloadTasks { list -> list.filterNot { it.id == id } }
    }

    companion object {
        private const val PAGE_SIZE = 100
    }
}

/** 按偏移与长度读取本机文件分片作为上传请求体。 */
class FilePartRequestBody(
    private val file: File,
    private val offset: Long,
    private val length: Long
) : RequestBody() {

    override fun contentType() = "application/octet-stream".toMediaType()

    override fun contentLength(): Long = length

    override fun writeTo(sink: BufferedSink) {
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(offset)
            val buffer = ByteArray(64 * 1024)
            var remaining = length
            while (remaining > 0) {
                val wanted = minOf(buffer.size.toLong(), remaining).toInt()
                val read = raf.read(buffer, 0, wanted)
                if (read <= 0) throw IOException("读取本地文件被提前结束")
                sink.write(buffer, 0, read)
                remaining -= read
            }
        }
    }
}
