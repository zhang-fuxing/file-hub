package cn.com.zhangfuxing.filehub.client.ui

import android.app.Application
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings as AndroidSettings
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.com.zhangfuxing.filehub.client.FileHubApplication
import cn.com.zhangfuxing.filehub.client.TransferKeepAliveService
import cn.com.zhangfuxing.filehub.client.data.AndroidKeyStoreCrypto
import cn.com.zhangfuxing.filehub.client.data.ApiClient
import cn.com.zhangfuxing.filehub.client.data.ApiException
import cn.com.zhangfuxing.filehub.client.data.AppUpdateInfo
import cn.com.zhangfuxing.filehub.client.data.AppearanceSettings
import cn.com.zhangfuxing.filehub.client.data.ArchiveRequest
import cn.com.zhangfuxing.filehub.client.data.AuthUser
import cn.com.zhangfuxing.filehub.client.data.BackgroundMode
import cn.com.zhangfuxing.filehub.client.data.BatchDeleteItem
import cn.com.zhangfuxing.filehub.client.data.BatchDeleteRequest
import cn.com.zhangfuxing.filehub.client.data.BatchDeleteResponse
import cn.com.zhangfuxing.filehub.client.data.BrowseResponse
import cn.com.zhangfuxing.filehub.client.data.BrowserViewMode
import cn.com.zhangfuxing.filehub.client.data.CreateDirectoryRequest
import cn.com.zhangfuxing.filehub.client.data.CreateRootRequest
import cn.com.zhangfuxing.filehub.client.data.CreateShareRequest
import cn.com.zhangfuxing.filehub.client.data.DownloadStatus
import cn.com.zhangfuxing.filehub.client.data.DownloadTask
import cn.com.zhangfuxing.filehub.client.data.EmptyTrashRequest
import cn.com.zhangfuxing.filehub.client.data.ExtractRequest
import cn.com.zhangfuxing.filehub.client.data.ExtractResult
import cn.com.zhangfuxing.filehub.client.data.ExtractTaskView
import cn.com.zhangfuxing.filehub.client.data.FavoriteItem
import cn.com.zhangfuxing.filehub.client.data.FavoriteRequest
import cn.com.zhangfuxing.filehub.client.data.FileEntry
import cn.com.zhangfuxing.filehub.client.data.FileItemsRequest
import cn.com.zhangfuxing.filehub.client.data.FileItemRef
import cn.com.zhangfuxing.filehub.client.data.FileOperationResponse
import cn.com.zhangfuxing.filehub.client.data.InitUploadRequest
import cn.com.zhangfuxing.filehub.client.data.KeyChallengeRequest
import cn.com.zhangfuxing.filehub.client.data.KeyInfo
import cn.com.zhangfuxing.filehub.client.data.KeyLoginRequest
import cn.com.zhangfuxing.filehub.client.data.LocalLoginKey
import cn.com.zhangfuxing.filehub.client.data.LoginRequest
import cn.com.zhangfuxing.filehub.client.data.RegisterKeyRequest
import cn.com.zhangfuxing.filehub.client.data.RenameRequest
import cn.com.zhangfuxing.filehub.client.data.RootChangeResult
import cn.com.zhangfuxing.filehub.client.data.RefreshThumbnailRequest
import cn.com.zhangfuxing.filehub.client.data.RootInfo
import cn.com.zhangfuxing.filehub.client.data.RootOptions
import cn.com.zhangfuxing.filehub.client.data.ServerInfo
import cn.com.zhangfuxing.filehub.client.data.SettingsStore
import cn.com.zhangfuxing.filehub.client.data.ShareItem
import cn.com.zhangfuxing.filehub.client.data.ThumbnailInfo
import cn.com.zhangfuxing.filehub.client.data.TrashItem
import cn.com.zhangfuxing.filehub.client.data.UpdateRootRequest
import cn.com.zhangfuxing.filehub.client.data.UploadSessionInfo
import cn.com.zhangfuxing.filehub.client.data.UploadStatus
import cn.com.zhangfuxing.filehub.client.data.UploadTask
import cn.com.zhangfuxing.filehub.client.util.BrowseScrollMemory
import cn.com.zhangfuxing.filehub.client.util.NaturalOrder
import cn.com.zhangfuxing.filehub.client.util.ScrollAnchor
import cn.com.zhangfuxing.filehub.client.util.SearchFilters
import cn.com.zhangfuxing.filehub.client.util.SearchHistoryEntry
import cn.com.zhangfuxing.filehub.client.util.ServerHistory
import cn.com.zhangfuxing.filehub.client.util.TransferKeepAlive
import cn.com.zhangfuxing.filehub.client.util.extension
import cn.com.zhangfuxing.filehub.client.util.isDirectory
import cn.com.zhangfuxing.filehub.client.util.isImage
import cn.com.zhangfuxing.filehub.client.util.isVideo
import cn.com.zhangfuxing.filehub.client.util.joinPath
import cn.com.zhangfuxing.filehub.client.util.parentPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import retrofit2.HttpException
import retrofit2.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.math.BigDecimal
import java.nio.ByteBuffer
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
    val sizePreset: String = "",
    val timePreset: String = "",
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
    data class AudioPlayer(val entry: FileEntry) : MediaTarget
    data class TextPreview(val entry: FileEntry) : MediaTarget
    data class DocumentPreview(val entry: FileEntry) : MediaTarget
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
    val apkPath: String? = null,
    val installError: String? = null
)

class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val app: FileHubApplication
        get() = getApplication()

    private val graph
        get() = app.graph

    val baseUrl = MutableStateFlow(graph.settingsStore.baseUrl)

    private val _auth = MutableStateFlow(AuthState(checking = baseUrl.value.isNotBlank()))
    val auth: StateFlow<AuthState> = _auth.asStateFlow()

    private val _serverInfo = MutableStateFlow(graph.settingsStore.loadServerInfo(baseUrl.value))
    val serverInfo: StateFlow<ServerInfo?> = _serverInfo.asStateFlow()

    private val _serverHistory = MutableStateFlow(graph.settingsStore.loadServerHistory())
    val serverHistory: StateFlow<List<String>> = _serverHistory.asStateFlow()

    private val _appearance = MutableStateFlow(graph.settingsStore.loadAppearance())
    val appearance: StateFlow<AppearanceSettings> = _appearance.asStateFlow()

    private val _autoClearCompletedTransfers = MutableStateFlow(graph.settingsStore.autoClearCompletedTransfers)
    val autoClearCompletedTransfers: StateFlow<Boolean> = _autoClearCompletedTransfers.asStateFlow()

    private val _browserViewMode = MutableStateFlow(graph.settingsStore.browserViewMode)
    val browserViewMode: StateFlow<BrowserViewMode> = _browserViewMode.asStateFlow()

    private val _browser = MutableStateFlow(BrowserState())
    val browser: StateFlow<BrowserState> = _browser.asStateFlow()

    private val _extractProgress = MutableStateFlow<ExtractTaskView?>(null)
    val extractProgress: StateFlow<ExtractTaskView?> = _extractProgress.asStateFlow()

    private val _uploadTasks = MutableStateFlow(graph.uploadTaskStore.load())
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

    private val _searchHistory = MutableStateFlow(graph.settingsStore.loadSearchHistory())
    val searchHistory: StateFlow<List<SearchHistoryEntry>> = _searchHistory.asStateFlow()

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()

    private var loadJob: Job? = null
    private var updateJob: Job? = null
    private var updateCheckedOnce = false
    private val browseScrollMemory = BrowseScrollMemory()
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

    // ---------- 认证 ----------

    private suspend fun refreshServerInfo(url: String) {
        val normalized = runCatching { SettingsStore.normalizeBaseUrl(url) }.getOrNull()
            ?.takeIf { it.isNotEmpty() } ?: return
        val info = runCatching {
            graph.apiClient.probeApi(normalized).serverInfo()
        }.getOrNull()?.takeIf { it.version.isNotBlank() } ?: return
        graph.settingsStore.saveServerInfo(normalized, info)
        if (SettingsStore.normalizeBaseUrl(baseUrl.value) == normalized) {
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
        _serverInfo.value = graph.settingsStore.loadServerInfo(url)
        viewModelScope.launch { refreshServerInfo(url) }
        viewModelScope.launch {
            _auth.update { it.copy(checking = true, error = null) }
            try {
                val status = graph.apiClient.probeApi(url).authStatus()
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
                        graph.settingsStore.authToken = ""
                        _auth.value = AuthState(
                            checking = false,
                            enabled = true,
                            authenticated = false,
                            localKeys = localKeysForCurrentServer()
                        )
                    }
                    else -> {
                        graph.settingsStore.authToken = ""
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
            } catch (e: IOException) {
                // 服务掉线或网络不可达：5 秒探测超时后直接展示连接错误，不再发起第二次可能长时间等待的浏览请求。
                _auth.value = AuthState(
                    checking = false,
                    enabled = false,
                    authenticated = true
                )
                _browser.value = BrowserState(
                    loading = false,
                    initialized = true,
                    error = connectionErrorMessage(e)
                )
            } catch (e: Exception) {
                // 旧版服务端没有认证接口等 HTTP 异常按无认证处理，让浏览页展示具体错误
                _auth.value = AuthState(
                    checking = false,
                    enabled = false,
                    authenticated = true
                )
                refreshRootsAndBrowse()
            }
        }
    }

    fun login(username: String, password: String, rememberDevice: Boolean = true) {
        if (_auth.value.submitting) return
        val trimmedUsername = username.trim()
        if (trimmedUsername.isEmpty() || password.isEmpty()) {
            _auth.update { it.copy(error = "请输入用户名和密码") }
            return
        }
        val url = baseUrl.value
        if (url.isBlank()) return
        viewModelScope.launch {
            _auth.update { it.copy(submitting = true, error = null) }
            try {
                val result = graph.apiClient.api(url).login(LoginRequest(trimmedUsername, password))
                if (result.token.isBlank()) {
                    throw IllegalStateException("服务端未返回登录凭证")
                }
                graph.settingsStore.authToken = result.token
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
                val loggedInUsername = result.user?.username?.takeIf { it.isNotBlank() } ?: trimmedUsername
                if (rememberDevice) {
                    // 用户明确同意（或从未拒绝过）：为本机绑定免密密钥；force 会清掉之前的跳过标记
                    autoBindLocalKeyIfNeeded(force = true)
                } else {
                    // 用户在密码表单主动取消“在此设备记住我”：记录跳过标记，之后不再自动绑定
                    graph.settingsStore.autoKeyBindSkipped =
                        graph.settingsStore.autoKeyBindSkipped + autoBindIdentity(url, loggedInUsername)
                }
                touchLocalKeyLastUsed(loggedInUsername)
                _auth.update { it.copy(localKeys = localKeysForCurrentServer()) }
            } catch (e: CancellationException) {
                throw e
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
        return SettingsStore.normalizeBaseUrl(serverUrl) + "|" + username.trim().lowercase()
    }

    private fun localKeysForCurrentServer(): List<LocalLoginKey> {
        val currentServer = runCatching { SettingsStore.normalizeBaseUrl(baseUrl.value) }.getOrNull() ?: return emptyList()
        return graph.settingsStore.loginKeys.filter { key ->
            key.keyId > 0L && key.username.isNotBlank() && key.keyAlias.isNotBlank() &&
                runCatching { SettingsStore.normalizeBaseUrl(key.serverUrl) == currentServer }.getOrDefault(false)
        }.sortedWith(compareByDescending<LocalLoginKey> { it.lastUsedAt }.thenBy { it.username.lowercase() })
    }

    /** 当前用户名是否仍允许在密码登录成功后自动开启免密：用户主动取消“记住我”或清理过免密的账号返回 false。 */
    fun shouldRememberAccount(usernameInput: String): Boolean {
        val username = usernameInput.trim()
        if (username.isEmpty()) return true
        return autoBindIdentity(baseUrl.value, username) !in graph.settingsStore.autoKeyBindSkipped
    }

    /** 记录账号最近一次登录成功的时间，用于登录页免密账号列表的排序与“上次使用”展示。 */
    private fun touchLocalKeyLastUsed(usernameInput: String) {
        val username = usernameInput.trim()
        if (username.isEmpty()) return
        val currentServer = runCatching { SettingsStore.normalizeBaseUrl(baseUrl.value) }.getOrNull() ?: return
        val now = System.currentTimeMillis()
        var changed = false
        val updated = graph.settingsStore.loginKeys.map { key ->
            val sameAccount = key.username.equals(username, ignoreCase = true) &&
                runCatching { SettingsStore.normalizeBaseUrl(key.serverUrl) == currentServer }.getOrDefault(false)
            if (sameAccount) {
                changed = true
                key.copy(lastUsedAt = now)
            } else {
                key
            }
        }
        if (changed) {
            graph.settingsStore.loginKeys = updated
        }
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
        if (!force && autoBindIdentity(baseUrl.value, username) in graph.settingsStore.autoKeyBindSkipped) return
        registerLocalKey(auto = true)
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
        viewModelScope.launch {
            _auth.update { it.copy(submitting = true, error = null) }
            try {
                val api = graph.apiClient.api(url)
                val challenge = api.keyChallenge(KeyChallengeRequest(localKey.username, localKey.keyId))
                if (challenge.challengeId.isBlank() || challenge.challenge.isBlank()) {
                    throw IllegalStateException("服务端未返回登录挑战")
                }
                val signature = withContext(Dispatchers.IO) {
                    AndroidKeyStoreCrypto.sign(
                        localKey.keyAlias, challenge.challengeId, challenge.challenge
                    )
                }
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
                graph.settingsStore.authToken = result.token
                touchLocalKeyLastUsed(localKey.username)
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val mapped = mapFailure(e)
                val invalidKey = mapped is ApiException && mapped.statusCode == 401 &&
                    mapped.message.contains("密钥无效")
                if (invalidKey) {
                    graph.settingsStore.loginKeys =
                        graph.settingsStore.loginKeys.filterNot { it.keyId == localKey.keyId }
                    withContext(Dispatchers.IO) { AndroidKeyStoreCrypto.delete(localKey.keyAlias) }
                    _auth.update {
                        it.copy(
                            submitting = false,
                            error = "「${localKey.username}」的免密登录已失效，已从本机移除；请用密码登录一次重新开启",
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
        viewModelScope.launch {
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
        val normalizedServer = SettingsStore.normalizeBaseUrl(url)
        viewModelScope.launch {
            _auth.update { it.copy(keyBusy = true, keysError = null) }
            val alias = AndroidKeyStoreCrypto.newAliasFor(normalizedServer, username)
            try {
                val generated = withContext(Dispatchers.IO) {
                    AndroidKeyStoreCrypto.generate(alias)
                }
                val name = deviceNameInput.trim().ifBlank { AndroidKeyStoreCrypto.defaultDeviceName() }.take(64)
                val created = apiCall { registerKey(RegisterKeyRequest(name, generated.publicKeyBase64)) }
                val local = LocalLoginKey(
                    keyId = created.id,
                    username = username,
                    serverUrl = normalizedServer,
                    deviceName = created.name.ifBlank { name },
                    publicKeyBase64 = generated.publicKeyBase64,
                    fingerprint = created.fingerprint.ifBlank { generated.fingerprint },
                    keyAlias = generated.alias,
                    lastUsedAt = System.currentTimeMillis()
                )
                val existingKeys = graph.settingsStore.loginKeys
                val oldAlias = existingKeys.firstOrNull { existing ->
                    existing.username.equals(username, ignoreCase = true) &&
                        runCatching { SettingsStore.normalizeBaseUrl(existing.serverUrl) == normalizedServer }.getOrDefault(false)
                }?.keyAlias
                graph.settingsStore.loginKeys = existingKeys.filterNot { existing ->
                    existing.username.equals(username, ignoreCase = true) &&
                        runCatching { SettingsStore.normalizeBaseUrl(existing.serverUrl) == normalizedServer }.getOrDefault(false)
                } + local
                graph.settingsStore.autoKeyBindSkipped =
                    graph.settingsStore.autoKeyBindSkipped - autoBindIdentity(normalizedServer, username)
                if (!oldAlias.isNullOrBlank() && oldAlias != generated.alias) {
                    withContext(Dispatchers.IO) { AndroidKeyStoreCrypto.delete(oldAlias) }
                }
                _auth.update {
                    it.copy(
                        keyBusy = false,
                        keys = it.keys.filterNot { key -> key.id == created.id } + created,
                        keysError = null,
                        localKeys = localKeysForCurrentServer()
                    )
                }
                postMessage(
                    if (auto) "已为 $username 开启免密登录，下次在此设备可直接免密进入"
                    else "已为本机绑定登录密钥：${local.deviceName}"
                )
            } catch (e: CancellationException) {
                withContext(Dispatchers.IO) { AndroidKeyStoreCrypto.delete(alias) }
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.IO) { AndroidKeyStoreCrypto.delete(alias) }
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
        viewModelScope.launch {
            _auth.update { it.copy(keyBusy = true, keysError = null) }
            try {
                apiCall { deleteKey(keyId) }
                val local = graph.settingsStore.loginKeys.firstOrNull { it.keyId == keyId }
                if (local != null) {
                    graph.settingsStore.loginKeys =
                        graph.settingsStore.loginKeys.filterNot { it.keyId == keyId }
                    graph.settingsStore.autoKeyBindSkipped =
                        graph.settingsStore.autoKeyBindSkipped + autoBindIdentity(local.serverUrl, local.username)
                    withContext(Dispatchers.IO) { AndroidKeyStoreCrypto.delete(local.keyAlias) }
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
        val local = graph.settingsStore.loginKeys.firstOrNull { it.keyId == keyId } ?: return
        graph.settingsStore.autoKeyBindSkipped =
            graph.settingsStore.autoKeyBindSkipped + autoBindIdentity(local.serverUrl, local.username)
        graph.settingsStore.loginKeys = graph.settingsStore.loginKeys.filterNot { it.keyId == keyId }
        if (local.keyAlias.isNotBlank()) {
            AndroidKeyStoreCrypto.delete(local.keyAlias)
        }
        _auth.update {
            it.copy(localKeys = localKeysForCurrentServer(), keysError = null)
        }
        postMessage("已清除本机登录密钥记录")
    }

    /** 清理当前服务器的免密登录：删除当前账号在服务端的全部密钥，并清除本机当前服务器保存的全部密钥。 */
    fun clearAllLoginKeys() {
        val current = _auth.value
        if (current.keyBusy || !current.enabled || !current.authenticated) return
        val url = baseUrl.value
        if (url.isBlank()) return
        val normalizedServer = runCatching { SettingsStore.normalizeBaseUrl(url) }.getOrNull() ?: return
        val currentUsername = current.user?.username?.trim()?.takeIf { it.isNotBlank() }
        viewModelScope.launch {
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
                graph.settingsStore.autoKeyBindSkipped =
                    graph.settingsStore.autoKeyBindSkipped + autoBindIdentity(normalizedServer, currentUsername)
            }
            val clearedLocal = graph.settingsStore.loginKeys.filter { key ->
                runCatching { SettingsStore.normalizeBaseUrl(key.serverUrl) == normalizedServer }.getOrDefault(false)
            }
            if (clearedLocal.isNotEmpty()) {
                var skipped = graph.settingsStore.autoKeyBindSkipped
                clearedLocal.forEach { key ->
                    if (key.username.isNotBlank()) {
                        skipped = skipped + autoBindIdentity(key.serverUrl, key.username)
                    }
                }
                graph.settingsStore.autoKeyBindSkipped = skipped
                graph.settingsStore.loginKeys = graph.settingsStore.loginKeys.filterNot { key ->
                    clearedLocal.any { it.keyId == key.keyId }
                }
                withContext(Dispatchers.IO) {
                    clearedLocal.forEach { key ->
                        if (key.keyAlias.isNotBlank()) {
                            runCatching { AndroidKeyStoreCrypto.delete(key.keyAlias) }
                        }
                    }
                }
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

    /** 浏览页连接失败后的重试入口：未通过认证检查时重新走 5 秒探测，避免直接发起长超时的业务请求。 */
    fun retryConnection() {
        when {
            _auth.value.checking -> Unit
            _auth.value.enabled && _auth.value.authenticated -> refreshRootsAndBrowse()
            else -> {
                _auth.value = AuthState(checking = true)
                checkAuth()
            }
        }
    }

    fun logout() {
        val api = api()
        viewModelScope.launch {
            runCatching { api.logout() }
            graph.settingsStore.authToken = ""
            uploadJobs.values.forEach { it.cancel() }
            downloadJobs.values.forEach { it.cancel() }
            _mediaTarget.value = null
            _browser.value = BrowserState()
            browseScrollMemory.clear()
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
        graph.settingsStore.authToken = ""
        _mediaTarget.value = null
        _browser.value = BrowserState()
        browseScrollMemory.clear()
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

    fun canWriteCurrentRoot(): Boolean {
        val state = _browser.value
        return state.selectedRoot != null && canWriteRoot(state.selectedRoot)
    }

    private fun postMessage(message: String) {
        messageChannel.trySend(message)
    }

    private fun api(): cn.com.zhangfuxing.filehub.client.data.FileHubApi =
        graph.apiClient.api(baseUrl.value)

    private suspend fun <T> apiCall(block: suspend cn.com.zhangfuxing.filehub.client.data.FileHubApi.() -> T): T {
        return try {
            api().block()
        } catch (e: HttpException) {
            val mapped = graph.apiClient.parseError(e)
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

    private fun connectionErrorMessage(error: Throwable): String {
        val isTimeout = error is java.net.SocketTimeoutException ||
            (error is java.io.InterruptedIOException &&
                error.message?.contains("timeout", ignoreCase = true) == true)
        return if (isTimeout) {
            "连接服务器超时（5 秒），请检查服务是否在线或网络是否正常"
        } else {
            "无法连接服务器，请检查服务是否在线或网络是否正常"
        }
    }

    private fun networkAwareErrorMessage(error: Throwable): String =
        if (error is IOException) connectionErrorMessage(error) else errorMessage(error)

    private fun mapFailure(error: Throwable, baseUrlUsed: String = baseUrl.value): Throwable {
        if (error is HttpException) {
            val mapped = graph.apiClient.parseError(error)
            if (mapped.statusCode == 401) onSessionExpired()
            return mapped
        }
        return error
    }

    // ---------- 服务器配置 ----------

    fun testServer(input: String, onResult: (Result<String>) -> Unit) {
        if (!SettingsStore.isValidBaseUrl(input)) {
            onResult(Result.failure(IllegalArgumentException("服务器地址格式不正确")))
            return
        }
        val normalized = SettingsStore.normalizeBaseUrl(input)
        viewModelScope.launch {
            val result = runCatching {
                val api = graph.apiClient.probeApi(normalized)
                val status = try {
                    api.authStatus()
                } catch (_: HttpException) {
                    // 旧版服务端没有认证状态接口时继续用共享目录接口探测连接
                    null
                }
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
                onFailure = {
                    val mapped = mapFailure(it, normalized)
                    Result.failure(
                        if (mapped is IOException) IOException(connectionErrorMessage(mapped)) else mapped
                    )
                }
            )
            onResult(result)
        }
    }

    fun saveServerBaseUrl(input: String): Boolean {
        if (!SettingsStore.isValidBaseUrl(input)) {
            postMessage("服务器地址格式不正确")
            return false
        }
        val normalized = SettingsStore.normalizeBaseUrl(input)
        rememberServer(normalized)
        val changed = graph.settingsStore.baseUrl != normalized
        graph.settingsStore.baseUrl = normalized
        if (changed) {
            graph.settingsStore.authToken = ""
            uploadJobs.values.forEach { it.cancel() }
            downloadJobs.values.forEach { it.cancel() }
            _mediaTarget.value = null
        }
        baseUrl.value = normalized
        _browser.value = BrowserState()
        browseScrollMemory.clear()
        _auth.value = AuthState(checking = true)
        _serverInfo.value = graph.settingsStore.loadServerInfo(normalized)
        checkAuth()
        return true
    }

    private fun rememberServer(input: String) {
        val normalized = SettingsStore.normalizeBaseUrl(input)
        if (normalized.isBlank()) return
        val stored = graph.settingsStore.loadServerHistory()
        val updated = ServerHistory.add(stored, normalized)
        if (updated != stored) {
            graph.settingsStore.saveServerHistory(updated)
        }
        _serverHistory.value = updated
    }

    fun removeServerFromHistory(url: String) {
        val updated = ServerHistory.remove(graph.settingsStore.loadServerHistory(), url)
        graph.settingsStore.saveServerHistory(updated)
        _serverHistory.value = updated
    }

    // ---------- 外观设置 ----------

    private fun updateAppearance(transform: (AppearanceSettings) -> AppearanceSettings) {
        val updated = transform(_appearance.value)
        _appearance.value = updated
        graph.settingsStore.saveAppearance(updated)
    }

    fun setBackgroundMode(mode: BackgroundMode) {
        updateAppearance { it.copy(backgroundMode = mode) }
    }

    fun setBackgroundColor(colorArgb: Int) {
        updateAppearance { it.copy(backgroundColor = colorArgb, backgroundMode = BackgroundMode.COLOR) }
    }

    fun setBackgroundImageUri(uri: String) {
        updateAppearance {
            it.copy(
                backgroundImageUri = uri,
                backgroundMode = if (uri.isBlank()) BackgroundMode.DEFAULT else BackgroundMode.IMAGE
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

    fun recordBrowserScroll(key: String, anchor: ScrollAnchor) {
        browseScrollMemory.record(key, anchor)
    }

    fun recallBrowserScroll(key: String): ScrollAnchor? = browseScrollMemory.recall(key)

    fun setBrowserViewMode(mode: BrowserViewMode) {
        if (_browserViewMode.value == mode) return
        _browserViewMode.value = mode
        graph.settingsStore.browserViewMode = mode
    }

    fun refreshRootsAndBrowse(showRefreshIndicator: Boolean = false) {
        loadJob?.cancel()
        if (showRefreshIndicator) {
            _browser.update { it.copy(refreshing = true) }
        }
        loadJob = viewModelScope.launch {
            _browser.update { it.copy(loading = true, error = null) }
            try {
                val roots = apiCall { roots() }
                val options = try {
                    apiCall { rootOptions() }
                } catch (_: Exception) {
                    RootOptions()
                }
                val current = _browser.value
                // selectedRoot == null 表示虚拟根目录 /；这里不再自动跳进第一个共享目录。
                val selected = current.selectedRoot
                    ?.takeIf { name -> roots.any { it.name == name } }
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
                        sizePreset = if (selected == null) "" else it.sizePreset,
                        timePreset = if (selected == null) "" else it.timePreset,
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
                        error = networkAwareErrorMessage(e),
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
                sizePreset = "",
                timePreset = "",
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
            current.scope == "all" && current.fileType.isEmpty() &&
            current.sizePreset.isEmpty() && current.timePreset.isEmpty()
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
                sizePreset = "",
                timePreset = "",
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
                sizePreset = "",
                timePreset = "",
                entries = emptyList(),
                page = 0,
                total = 0,
                hasMore = false,
                error = null
            )
        }
        reload()
    }

    fun navigateToEntry(entry: FileEntry) {
        _browser.update {
            it.copy(
                selectedRoot = entry.root,
                path = if (entry.isDirectory()) entry.path else it.path,
                keyword = "",
                scope = "directory",
                fileType = "",
                sizePreset = "",
                timePreset = "",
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

    fun updateSizePreset(id: String) {
        _browser.update { it.copy(sizePreset = id) }
        reload()
    }

    fun updateTimePreset(id: String) {
        _browser.update { it.copy(timePreset = id) }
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
        recordSearchHistory()
        reload()
    }

    private fun recordSearchHistory() {
        val state = _browser.value
        val keyword = state.keyword.trim()
        if (keyword.isEmpty()) return
        val updated = SearchFilters.addHistory(
            _searchHistory.value,
            SearchHistoryEntry(
                keyword = keyword,
                scope = state.scope,
                fileType = state.fileType,
                sizePreset = state.sizePreset,
                timePreset = state.timePreset
            )
        )
        _searchHistory.value = updated
        graph.settingsStore.saveSearchHistory(updated)
    }

    fun applySearchHistory(entry: SearchHistoryEntry) {
        val atVirtualRoot = _browser.value.selectedRoot == null
        _browser.update {
            it.copy(
                keyword = entry.keyword,
                scope = if (atVirtualRoot) "all" else entry.scope.ifBlank { "directory" },
                fileType = if (atVirtualRoot) "" else entry.fileType,
                sizePreset = entry.sizePreset,
                timePreset = entry.timePreset
            )
        }
        recordSearchHistory()
        reload()
    }

    fun removeSearchHistory(entry: SearchHistoryEntry) {
        val updated = _searchHistory.value.filterNot { SearchFilters.historyKey(it) == SearchFilters.historyKey(entry) }
        _searchHistory.value = updated
        graph.settingsStore.saveSearchHistory(updated)
    }

    fun clearSearchHistory() {
        _searchHistory.value = emptyList()
        graph.settingsStore.saveSearchHistory(emptyList())
    }

    fun clearSearch() {
        _browser.update {
            it.copy(
                keyword = "",
                scope = if (it.selectedRoot == null) "all" else "directory",
                fileType = "",
                sizePreset = "",
                timePreset = ""
            )
        }
        reload()
    }

    fun reload() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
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
                        minSize = SearchFilters.minSize(state.sizePreset),
                        maxSize = SearchFilters.maxSize(state.sizePreset),
                        modifiedAfter = SearchFilters.modifiedAfter(state.timePreset, System.currentTimeMillis()),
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
                    minSize = SearchFilters.minSize(state.sizePreset),
                    maxSize = SearchFilters.maxSize(state.sizePreset),
                    modifiedAfter = SearchFilters.modifiedAfter(state.timePreset, System.currentTimeMillis()),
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
        viewModelScope.launch {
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
                        minSize = SearchFilters.minSize(state.sizePreset),
                        maxSize = SearchFilters.maxSize(state.sizePreset),
                        modifiedAfter = SearchFilters.modifiedAfter(state.timePreset, System.currentTimeMillis()),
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

    fun createDirectory(name: String, onResult: (Result<Unit>) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains('\\')) {
            onResult(Result.failure(IllegalArgumentException("文件夹名称不能为空，且不能包含斜杠")))
            return
        }
        val selectedRoot = _browser.value.selectedRoot
        if (selectedRoot == null) {
            onResult(Result.failure(IllegalStateException("请先进入一个共享目录")))
            return
        }
        if (!canWriteRoot(selectedRoot)) {
            onResult(Result.failure(ApiException(403, "当前共享目录没有写入权限")))
            return
        }
        viewModelScope.launch {
            val result = runCatching {
                val state = _browser.value
                val root = state.selectedRoot ?: throw IllegalStateException("请先进入一个共享目录")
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
            onResult(result)
        }
    }

    /** 在指定共享目录的目标路径下新建文件夹（供移动/复制弹窗使用）。 */
    fun createDirectoryAt(root: String, path: String, name: String, onResult: (Result<Unit>) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == ".." || trimmed.contains('/') || trimmed.contains('\\')) {
            onResult(Result.failure(IllegalArgumentException("文件夹名称不能为空，且不能包含路径分隔符")))
            return
        }
        if (root.isBlank()) {
            onResult(Result.failure(IllegalStateException("请选择目标共享目录")))
            return
        }
        if (!canWriteRoot(root)) {
            onResult(Result.failure(ApiException(403, "当前共享目录没有写入权限")))
            return
        }
        viewModelScope.launch {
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
            onResult(result)
        }
    }

    fun deleteFile(entry: FileEntry, recursive: Boolean = false, onResult: (Result<Unit>) -> Unit) {
        if (!canDeleteEntry(entry)) {
            onResult(Result.failure(ApiException(403, "当前共享目录没有删除权限")))
            return
        }
        viewModelScope.launch {
            val result = runCatching {
                val response = api().deleteFile(entry.root, entry.path, recursive)
                if (!response.isSuccessful) {
                    throw graph.apiClient.parseError(HttpException(response))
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
            onResult(result)
        }
    }

    fun deleteFiles(entries: List<FileEntry>, recursive: Boolean, onResult: (Result<BatchDeleteResponse>) -> Unit) {
        if (entries.isEmpty()) {
            onResult(Result.failure(IllegalArgumentException("请选择要删除的项目")))
            return
        }
        if (entries.any { !canDeleteEntry(it) }) {
            onResult(Result.failure(ApiException(403, "所选项目中包含没有删除权限的共享目录")))
            return
        }
        viewModelScope.launch {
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
                val failed = response.failed
                postMessage(
                    if (failed.isEmpty()) {
                        "已删除 ${response.deleted.size} 项"
                    } else {
                        "已删除 ${response.deleted.size} 项，${failed.size} 项失败：${failed.first().message}"
                    }
                )
                reload()
            }
            onResult(result)
        }
    }

    // ---------- 文件管理增强（重命名 / 移动 / 复制 / 打包 / 收藏 / 回收站 / 分享） ----------

    fun renameEntry(entry: FileEntry, newName: String, onResult: (Result<Unit>) -> Unit) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) {
            onResult(Result.failure(IllegalArgumentException("名称不能为空")))
            return
        }
        if (trimmed.contains('/') || trimmed.contains('\\')) {
            onResult(Result.failure(IllegalArgumentException("名称不能包含斜杠")))
            return
        }
        if (trimmed == entry.name) {
            onResult(Result.success(Unit))
            return
        }
        if (!canWriteRoot(entry.root)) {
            onResult(Result.failure(ApiException(403, "当前共享目录没有写入权限")))
            return
        }
        viewModelScope.launch {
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
            onResult(result)
        }
    }

    fun extractArchive(entry: FileEntry, password: String, onResult: (Result<ExtractResult>) -> Unit) {
        if (entry.isDirectory()) {
            onResult(Result.failure(IllegalArgumentException("只能解压文件")))
            return
        }
        if (!canWriteRoot(entry.root)) {
            onResult(Result.failure(ApiException(403, "当前共享目录没有写入权限")))
            return
        }
        val trimmed = password.trim().takeIf { it.isNotEmpty() }
        val request = ExtractRequest(entry.root, entry.path, trimmed)
        _extractProgress.value = null
        viewModelScope.launch {
            val result = runCatching {
                var task = apiCall { startExtract(request) }
                _extractProgress.value = task
                while (task.state == "RUNNING") {
                    delay(350)
                    task = apiCall { extractTask(task.taskId) }
                    _extractProgress.value = task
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
                postMessage("已解压到：${extracted.targetName.ifBlank { extracted.targetPath }}")
                reload()
                loadFavorites()
            }
            onResult(result)
        }
    }

    fun clearExtractProgress() {
        _extractProgress.value = null
    }

    fun moveEntries(
        entries: List<FileEntry>,
        targetRoot: String,
        targetPath: String,
        onResult: (Result<FileOperationResponse>) -> Unit
    ) = transferEntries(entries, targetRoot, targetPath, move = true, onResult = onResult)

    fun copyEntries(
        entries: List<FileEntry>,
        targetRoot: String,
        targetPath: String,
        onResult: (Result<FileOperationResponse>) -> Unit
    ) = transferEntries(entries, targetRoot, targetPath, move = false, onResult = onResult)

    private fun transferEntries(
        entries: List<FileEntry>,
        targetRoot: String,
        targetPath: String,
        move: Boolean,
        onResult: (Result<FileOperationResponse>) -> Unit
    ) {
        val verb = if (move) "移动" else "复制"
        if (entries.isEmpty()) {
            onResult(Result.failure(IllegalArgumentException("请选择要$verb 的项目")))
            return
        }
        if (targetRoot.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("请选择目标共享目录")))
            return
        }
        if (!canWriteRoot(targetRoot)) {
            onResult(Result.failure(ApiException(403, "目标共享目录没有写入权限")))
            return
        }
        if (move && entries.any { !canWriteRoot(it.root) }) {
            onResult(Result.failure(ApiException(403, "所选项目中包含只读共享目录，无法移动")))
            return
        }
        viewModelScope.launch {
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
                val failed = response.failed
                val target = if (targetPath.isBlank()) targetRoot else "$targetRoot/$targetPath"
                postMessage(
                    if (failed.isEmpty()) {
                        "已$verb ${response.completed.size} 项到 $target"
                    } else {
                        "已$verb ${response.completed.size} 项，${failed.size} 项失败：${failed.first().message}"
                    }
                )
                reload()
                loadFavorites()
            }
            onResult(result)
        }
    }

    /** 在移动/复制弹窗中浏览指定共享目录下的子目录。 */
    fun listDirectories(root: String, path: String, onResult: (Result<List<FileEntry>>) -> Unit) {
        viewModelScope.launch {
            val result = runCatching {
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
            onResult(result)
        }
    }

    /** 多选打包下载：服务端流式打包为 ZIP，客户端边收边写入系统下载目录。 */
    fun archiveEntries(entries: List<FileEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val api = api()
                val response = api.archive(ArchiveRequest(entries.map { FileItemRef(it.root, it.path) }))
                if (!response.isSuccessful) {
                    throw graph.apiClient.parseError(HttpException(response))
                }
                val body = response.body() ?: throw IOException("服务端返回内容为空")
                val fileName = parseArchiveFileName(response.headers()["Content-Disposition"]) ?: defaultArchiveName()
                val context = getApplication<Application>()
                val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
                val partFile = File(dir, "archive-${System.currentTimeMillis()}.zip")
                try {
                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            input.copyTo(output, 64 * 1024)
                        }
                    }
                    val saved = saveToDownloads(context.contentResolver, partFile, fileName)
                    postMessage("打包完成，已保存到 $saved")
                } finally {
                    partFile.delete()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val error = mapFailure(e)
                postMessage("打包下载失败：${errorMessage(error)}")
            }
        }
    }

    private fun parseArchiveFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8 = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(header)?.groupValues?.getOrNull(1)
        val raw = utf8 ?: Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(header)?.groupValues?.getOrNull(1)
        return raw?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
            ?.takeIf { it.isNotBlank() }
    }

    private fun defaultArchiveName(): String {
        val formatter = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
        return "filehub-${formatter.format(Date())}.zip"
    }

    fun loadFavorites() {
        viewModelScope.launch {
            try {
                _favorites.value = apiCall { favorites() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 旧版服务端没有收藏接口时保持现有列表
            }
        }
    }

    fun toggleFavorite(entry: FileEntry, onResult: (Result<Boolean>) -> Unit = {}) {
        if (entry.path.isBlank()) {
            onResult(Result.failure(IllegalArgumentException("共享目录根不能收藏")))
            return
        }
        val wasFavorite = _favorites.value.any { it.root == entry.root && it.path == entry.path }
        viewModelScope.launch {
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
            onResult(result)
        }
    }

    fun removeFavoriteItem(item: FavoriteItem, onResult: (Result<Unit>) -> Unit = {}) {
        viewModelScope.launch {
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
            onResult(result)
        }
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
                sizePreset = "",
                timePreset = "",
                entries = emptyList(),
                page = 0,
                total = 0,
                hasMore = false,
                error = null
            )
        }
        reload()
    }

    fun loadTrashList(onResult: (Result<List<TrashItem>>) -> Unit) {
        viewModelScope.launch {
            val result = runCatching {
                apiCall { trash() }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(mapFailure(it)) }
            )
            onResult(result)
        }
    }

    fun restoreTrashItem(id: String, onResult: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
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
            onResult(result)
        }
    }

    fun purgeTrashItem(id: String, onResult: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val result = runCatching {
                apiCall { purgeTrash(id) }
                Unit
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(mapFailure(it)) }
            )
            if (result.isSuccess) {
                postMessage("已永久删除")
            }
            onResult(result)
        }
    }

    fun emptyTrashForRoots(roots: List<String>, onResult: (Result<Int>) -> Unit) {
        val distinct = roots.distinct().filter { it.isNotBlank() }
        if (distinct.isEmpty()) {
            onResult(Result.success(0))
            return
        }
        viewModelScope.launch {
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
            onResult(result)
        }
    }

    fun loadShareList(onResult: (Result<List<ShareItem>>) -> Unit) {
        viewModelScope.launch {
            val result = runCatching {
                apiCall { shares() }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(mapFailure(it)) }
            )
            onResult(result)
        }
    }

    fun createShareLink(
        entry: FileEntry,
        ttlSeconds: Long?,
        password: String? = null,
        onResult: (Result<ShareItem>) -> Unit
    ) {
        if (entry.isDirectory()) {
            onResult(Result.failure(IllegalArgumentException("仅支持分享文件，暂不支持分享文件夹")))
            return
        }
        val sharePassword = password?.takeIf { it.isNotBlank() }
        viewModelScope.launch {
            val result = runCatching {
                apiCall { createShare(CreateShareRequest(entry.root, entry.path, ttlSeconds, sharePassword)) }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(mapFailure(it)) }
            )
            result.onSuccess { postMessage("已创建分享链接：${it.fileName}") }
            onResult(result)
        }
    }

    fun revokeShareLink(code: String, onResult: (Result<Unit>) -> Unit) {
        viewModelScope.launch {
            val result = runCatching {
                apiCall { revokeShare(code) }
                Unit
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(mapFailure(it)) }
            )
            if (result.isSuccess) {
                postMessage("已撤销分享链接")
            }
            onResult(result)
        }
    }

    // ---------- 文本预览与外部文档打开 ----------

    fun loadTextContent(entry: FileEntry, onResult: (Result<TextPreviewData>) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val url = graph.apiClient.mediaUrl(baseUrl.value, entry.root, entry.path)
                val builder = Request.Builder().url(url)
                val token = graph.settingsStore.authToken
                if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")
                graph.apiClient.transferHttpClient.newCall(builder.build()).execute().use { response ->
                    if (response.code == 401) {
                        onSessionExpired()
                        throw ApiException(401, "未登录或登录已失效")
                    }
                    if (!response.isSuccessful) {
                        throw IOException("读取失败：HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IOException("响应内容为空")
                    val maxBytes = 512 * 1024
                    val knownLength = body.contentLength()
                    val buffer = ByteArrayOutputStream()
                    var truncated = knownLength > maxBytes
                    body.byteStream().use { input ->
                        val chunk = ByteArray(16 * 1024)
                        var total = 0
                        while (true) {
                            val read = input.read(chunk)
                            if (read < 0) break
                            val remaining = maxBytes - total
                            if (remaining <= 0) {
                                truncated = true
                                break
                            }
                            if (read > remaining) {
                                buffer.write(chunk, 0, remaining)
                                total += remaining
                                truncated = true
                                break
                            }
                            buffer.write(chunk, 0, read)
                            total += read
                        }
                    }
                    TextPreviewData(
                        text = String(buffer.toByteArray(), Charsets.UTF_8),
                        truncated = truncated,
                        totalBytes = if (knownLength > 0) knownLength else buffer.size().toLong()
                    )
                }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(mapFailure(it)) }
            )
            onResult(result)
        }
    }

    /** 下载 PDF/Office 等外部文档到缓存目录，并调用系统应用打开。 */
    fun openDocumentExternally(entry: FileEntry, onResult: (Result<Unit>) -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val context = getApplication<Application>()
                val dir = File(context.cacheDir, "preview").apply { mkdirs() }
                dir.listFiles()?.forEach { if (it.isFile) it.delete() }
                val safeName = entry.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "preview.bin" }
                val target = File(dir, safeName)
                val url = graph.apiClient.mediaUrl(baseUrl.value, entry.root, entry.path)
                val builder = Request.Builder().url(url)
                val token = graph.settingsStore.authToken
                if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")
                graph.apiClient.transferHttpClient.newCall(builder.build()).execute().use { response ->
                    if (response.code == 401) {
                        onSessionExpired()
                        throw ApiException(401, "未登录或登录已失效")
                    }
                    if (!response.isSuccessful) throw IOException("下载失败：HTTP ${response.code}")
                    val body = response.body ?: throw IOException("响应内容为空")
                    body.byteStream().use { input ->
                        FileOutputStream(target).use { output -> input.copyTo(output, 64 * 1024) }
                    }
                }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", target)
                val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(entry.extension()) ?: "*/*"
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try {
                    context.startActivity(intent)
                } catch (_: Exception) {
                    throw IllegalStateException("没有可打开该文件类型的应用")
                }
                Unit
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(mapFailure(it)) }
            )
            if (result.isFailure) {
                postMessage("打开失败：${errorMessage(result.exceptionOrNull() ?: Exception())}")
            }
            onResult(result)
        }
    }

    // ---------- 客户端更新 ----------

    fun currentVersionName(): String = try {
        val context = getApplication<Application>()
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    private fun currentVersionCode(): Int = try {
        val context = getApplication<Application>()
        context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
    } catch (_: Exception) {
        0
    }

    fun checkForUpdate(manual: Boolean = false) {
        if (_updateState.value.checking) return
        _updateState.update {
            it.copy(checking = true, manual = manual || it.manual, error = null, installError = null)
        }
        viewModelScope.launch {
            val result = runCatching {
                apiCall { appUpdate("android") }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { error ->
                    if (error is ApiException && error.statusCode == 404) {
                        Result.success(null)
                    } else {
                        Result.failure(mapFailure(error))
                    }
                }
            )
            val current = currentVersionCode()
            _updateState.update { state ->
                result.fold(
                    onSuccess = { info ->
                        val hasUpdate = info != null && (info.versionCode ?: 0) > current
                        state.copy(
                            checking = false,
                            info = info,
                            hasUpdate = hasUpdate,
                            upToDate = info == null || !hasUpdate,
                            error = null,
                            apkPath = null,
                            downloadedBytes = 0L,
                            totalBytes = info?.size ?: 0L
                        )
                    },
                    onFailure = { error ->
                        state.copy(checking = false, error = errorMessage(error))
                    }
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
        val context = getApplication<Application>()
        val dir = File(context.filesDir, "updates").apply { mkdirs() }
        val target = File(dir, "file-hub-client-update.apk")
        val url = SettingsStore.normalizeBaseUrl(baseUrl.value) + "api/app-updates/android/download"
        updateJob?.cancel()
        _updateState.update {
            it.copy(
                downloading = true,
                downloadedBytes = 0L,
                totalBytes = info.size,
                apkPath = null,
                error = null,
                installError = null
            )
        }
        updateJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(url).build()
                graph.apiClient.transferHttpClient.newCall(request).execute().use { response ->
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
                                if (downloaded - lastReported >= 128 * 1024) {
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
                _updateState.update { it.copy(downloading = false, apkPath = target.absolutePath) }
                postMessage("新版本下载完成，可点击安装")
            } catch (e: CancellationException) {
                _updateState.update { it.copy(downloading = false) }
                throw e
            } catch (e: Exception) {
                _updateState.update { it.copy(downloading = false, error = networkAwareErrorMessage(e)) }
            }
        }
    }

    fun cancelUpdateDownload() {
        updateJob?.cancel()
        updateJob = null
        _updateState.update { it.copy(downloading = false, downloadedBytes = 0L) }
    }

    fun installUpdate(): Boolean {
        val path = _updateState.value.apkPath ?: return false
        val context = getApplication<Application>()
        val file = File(path)
        if (!file.exists()) {
            _updateState.update { it.copy(installError = "安装包不存在，请重新下载") }
            return false
        }
        val packageManager = context.packageManager
        if (!packageManager.canRequestPackageInstalls()) {
            _updateState.update { it.copy(installError = "请允许本应用安装未知来源应用，返回后再点击安装") }
            runCatching {
                val intent = Intent(
                    AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                context.startActivity(intent)
            }
            return false
        }
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            _updateState.update { it.copy(installError = "无法启动安装：${e.message ?: "未知错误"}") }
            false
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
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
        viewModelScope.launch {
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
                        sizePreset = if (selected == null) "" else it.sizePreset,
                        timePreset = if (selected == null) "" else it.timePreset,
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

    private fun refreshAfterRootChanged(removedName: String? = null, modifiedName: String? = null) {
        viewModelScope.launch {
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
                        sizePreset = if (selected == null) "" else current.sizePreset,
                        timePreset = if (selected == null) "" else current.timePreset,
                        entries = if (selected == current.selectedRoot && path == current.path) it.entries else emptyList()
                    )
                }
                loadFirstPageInternal()
            } catch (e: Exception) {
                postMessage("刷新共享目录失败：${errorMessage(e)}")
            }
        }
    }

    fun addRoot(
        name: String,
        path: String,
        missingPolicy: String,
        onResult: (Result<RootChangeResult>) -> Unit
    ) {
        viewModelScope.launch {
            val result = runCatching {
                apiCall {
                    addRoot(CreateRootRequest(name.trim(), path.trim(), missingPolicy))
                }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(mapFailure(it)) }
            )
            result.onSuccess {
                postMessage("已新增共享目录：${it.name}")
                refreshAfterRootChanged()
            }
            onResult(result)
        }
    }

    fun updateRoot(
        name: String,
        path: String,
        missingPolicy: String,
        onResult: (Result<RootChangeResult>) -> Unit
    ) {
        viewModelScope.launch {
            val result = runCatching {
                apiCall {
                    updateRoot(name, UpdateRootRequest(path.trim(), missingPolicy))
                }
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
            onResult(result)
        }
    }

    fun deleteRoot(name: String, onResult: (Result<RootChangeResult>) -> Unit) {
        viewModelScope.launch {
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
                refreshAfterRootChanged(removedName = name)
            }
            onResult(result)
        }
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

    fun openAudio(entry: FileEntry) {
        _mediaTarget.value = MediaTarget.AudioPlayer(entry)
    }

    fun openTextPreview(entry: FileEntry) {
        _mediaTarget.value = MediaTarget.TextPreview(entry)
    }

    fun openDocumentPreview(entry: FileEntry) {
        _mediaTarget.value = MediaTarget.DocumentPreview(entry)
    }

    fun closeMedia() {
        _mediaTarget.value = null
    }

    fun mediaUrl(entry: FileEntry): String =
        graph.apiClient.mediaUrl(baseUrl.value, entry.root, entry.path)

    fun currentAuthToken(): String = graph.settingsStore.authToken

    fun thumbnailUrl(entry: FileEntry): String {
        val version = _browser.value.thumbnailRevisions[thumbnailKey(entry)] ?: 0
        return graph.apiClient.thumbnailUrl(baseUrl.value, entry.root, entry.path, version = version)
    }

    fun loadThumbnailMeta(entry: FileEntry, onResult: (Result<ThumbnailInfo>) -> Unit) {
        viewModelScope.launch {
            val result = runCatching {
                apiCall { thumbnailMeta(entry.root, entry.path) }
            }.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure(mapFailure(it)) }
            )
            onResult(result)
        }
    }

    fun refreshThumbnail(
        entry: FileEntry,
        timeSeconds: Double?,
        onResult: (Result<ThumbnailInfo>) -> Unit
    ) {
        if (!canWriteRoot(entry.root)) {
            onResult(Result.failure(ApiException(403, "当前共享目录没有修改封面权限")))
            return
        }
        viewModelScope.launch {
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
            onResult(result)
        }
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
        graph.uploadTaskStore.save(updated)
        syncTransferKeepAlive()
    }

    /** 根据当前上传/下载任务同步前台保活服务与通知。 */
    private fun syncTransferKeepAlive() {
        val state = TransferKeepAlive.compute(_uploadTasks.value, _downloadTasks.value)
        TransferKeepAliveService.update(getApplication(), state.uploads, state.downloads, state.percent)
    }

    private fun updateUploadTask(id: String, transform: (UploadTask) -> UploadTask) {
        updateUploadTasks { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }

    private fun findUploadTask(id: String): UploadTask? = _uploadTasks.value.firstOrNull { it.id == id }

    fun enqueueFileUpload(uri: Uri, fileNameHint: String? = null) {
        val context = getApplication<Application>()
        val state = _browser.value
        val root = state.selectedRoot ?: run {
            postMessage("请先进入一个共享目录再上传")
            return
        }
        if (!canWriteRoot(root)) {
            postMessage("当前共享目录只有只读权限，无法上传")
            return
        }
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
            // 某些文件提供方不支持持久授权，仍允许本次会话上传
        }
        viewModelScope.launch(Dispatchers.IO) {
            val name = fileNameHint ?: queryDisplayName(context.contentResolver, uri) ?: uri.lastPathSegment ?: "upload.bin"
            val size = queryFileSize(context.contentResolver, uri)
            if (size == null || size < 0) {
                postMessage("无法获取文件大小：$name")
                return@launch
            }
            val task = UploadTask(
                id = UUID.randomUUID().toString(),
                root = root,
                targetPath = state.path,
                uri = uri.toString(),
                fileName = name,
                size = size
            )
            updateUploadTasks { it + task }
            startUpload(task.id)
        }
    }

    fun enqueueFolderUpload(treeUri: Uri) {
        val context = getApplication<Application>()
        val state = _browser.value
        val root = state.selectedRoot ?: run {
            postMessage("请先进入一个共享目录再上传")
            return
        }
        if (!canWriteRoot(root)) {
            postMessage("当前共享目录只有只读权限，无法上传")
            return
        }
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: SecurityException) {
        }
        viewModelScope.launch(Dispatchers.IO) {
            val tree = DocumentFile.fromTreeUri(context, treeUri)
            if (tree == null || !tree.isDirectory) {
                postMessage("无法读取所选文件夹")
                return@launch
            }
            val folderName = tree.name?.takeIf { it.isNotBlank() } ?: "folder"
            val collected = mutableListOf<UploadTask>()
            fun collect(dir: DocumentFile, relativeDir: String) {
                for (child in dir.listFiles()) {
                    val childName = child.name ?: continue
                    if (child.isDirectory) {
                        collect(child, joinPath(relativeDir, childName))
                    } else if (child.isFile) {
                        val size = child.length().takeIf { it >= 0 } ?: 0L
                        collected.add(
                            UploadTask(
                                id = UUID.randomUUID().toString(),
                                root = root,
                                targetPath = joinPath(state.path, relativeDir),
                                uri = child.uri.toString(),
                                fileName = childName,
                                size = size
                            )
                        )
                    }
                }
            }
            collect(tree, folderName)
            if (collected.isEmpty()) {
                postMessage("所选文件夹中没有文件")
                return@launch
            }
            updateUploadTasks { it + collected }
            collected.forEach { startUpload(it.id) }
        }
    }

    private fun startUpload(id: String) {
        if (uploadJobs[id]?.isActive == true) return
        val job = viewModelScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            var acquired = false
            try {
                uploadSemaphore.acquire()
                acquired = true
                var task = findUploadTask(id) ?: return@launch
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
                val resolver = getApplication<Application>().contentResolver
                val uri = Uri.parse(task.uri)
                for (part in 0 until task.totalParts) {
                    if (part in uploaded) continue
                    val offset = part.toLong() * task.chunkSize
                    val length = minOf(task.chunkSize.toLong(), task.size - offset)
                    if (length <= 0) continue
                    val body = ContentUriPartRequestBody(resolver, uri, offset, length)
                    apiCall { uploadPart(uploadId!!, part, body) }
                    uploaded.add(part)
                    updateUploadTask(id) { it.copy(uploadedParts = uploaded.toList()) }
                }

                val completed = apiCall { completeUpload(uploadId!!) }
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
                    withContext(Dispatchers.Main) {
                        reload()
                    }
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
                uploadJobs.remove(id)
            }
        }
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
            viewModelScope.launch(Dispatchers.IO) {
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
                fileName = cn.com.zhangfuxing.filehub.client.util.nextAvailableFileName(it.fileName),
                overwrite = false,
                uploadId = null,
                uploadedParts = emptyList(),
                error = null
            )
        }
        if (oldUploadId != null) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { api().cancelUpload(oldUploadId) }
            }
        }
        startUpload(id)
    }


    fun cancelUpload(id: String) {
        uploadJobs.remove(id)?.cancel()
        val task = findUploadTask(id)
        if (task?.uploadId != null) {
            viewModelScope.launch(Dispatchers.IO) {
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
        graph.settingsStore.autoClearCompletedTransfers = enabled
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
        syncTransferKeepAlive()
    }

    private fun updateDownloadTask(id: String, transform: (DownloadTask) -> DownloadTask) {
        updateDownloadTasks { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun findDownloadTask(id: String): DownloadTask? = _downloadTasks.value.firstOrNull { it.id == id }

    private fun downloadPartFile(root: String, path: String): File {
        val context = getApplication<Application>()
        val dir = File(context.cacheDir, "downloads").apply { mkdirs() }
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
        _showTransferDialog.value = true
        startDownload(task.id)
    }

    private fun startDownload(id: String) {
        if (downloadJobs[id]?.isActive == true) return
        val job = viewModelScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            try {
                val task = findDownloadTask(id) ?: return@launch
                val context = getApplication<Application>()
                val url = graph.apiClient.mediaUrl(baseUrl.value, task.root, task.path)
                val partFile = downloadPartFile(task.root, task.path)
                var existing = if (partFile.exists()) partFile.length() else 0L
                if (task.totalSize > 0 && existing > task.totalSize) {
                    partFile.delete()
                    existing = 0L
                }
                if (task.totalSize <= 0 || existing < task.totalSize) {
                    val requestBuilder = Request.Builder().url(url)
                    if (existing > 0) requestBuilder.header("Range", "bytes=$existing-")
                    graph.apiClient.transferHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                        if (response.code == 416) {
                            // 可能已完整下载，交由后续复制处理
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
                val savedName = saveToDownloads(context.contentResolver, partFile, task.fileName)
                partFile.delete()
                updateDownloadTask(id) {
                    it.copy(
                        status = DownloadStatus.COMPLETED,
                        downloaded = finalSize,
                        totalSize = if (it.totalSize > 0) it.totalSize else finalSize,
                        savedLocation = savedName,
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
                downloadJobs.remove(id)
            }
        }
        downloadJobs[id] = job
        job.start()
    }

    private fun saveToDownloads(resolver: ContentResolver, partFile: File, fileName: String): String {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val uri = resolver.insert(collection, values) ?: throw IOException("无法在系统下载目录创建文件")
        try {
            resolver.openOutputStream(uri)?.use { output ->
                FileInputStream(partFile).use { input -> input.copyTo(output) }
            } ?: throw IOException("无法打开下载输出流")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            var actualName = fileName
            resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                    if (index >= 0) actualName = cursor.getString(index) ?: fileName
                }
            }
            return "Downloads/$actualName"
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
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

    // ---------- 文件信息读取 ----------

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? {
        return try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryFileSize(resolver: ContentResolver, uri: Uri): Long? {
        return try {
            var size: Long? = null
            resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (index >= 0 && !cursor.isNull(index)) {
                        size = cursor.getLong(index)
                    }
                }
            }
            if (size != null && size!! >= 0) return size
            try {
                resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    return afd.length.takeIf { it >= 0 }
                }
            } catch (_: Exception) {
            }
            size
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val PAGE_SIZE = 100
    }
}

private class ContentUriPartRequestBody(
    private val resolver: ContentResolver,
    private val uri: Uri,
    private val offset: Long,
    private val length: Long
) : RequestBody() {

    override fun contentType() = "application/octet-stream".toMediaType()

    override fun contentLength(): Long = length

    override fun writeTo(sink: BufferedSink) {
        val pfd = resolver.openFileDescriptor(uri, "r") ?: throw IOException("无法打开文件")
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
            val channel = input.channel
            channel.position(offset)
            val buffer = ByteArray(64 * 1024)
            val byteBuffer = ByteBuffer.wrap(buffer)
            var remaining = length
            while (remaining > 0) {
                val chunkSize = minOf(buffer.size.toLong(), remaining).toInt()
                byteBuffer.clear()
                byteBuffer.limit(chunkSize)
                val read = channel.read(byteBuffer)
                if (read <= 0) throw IOException("读取文件被提前结束")
                sink.write(buffer, 0, read)
                remaining -= read
            }
        }
    }
}