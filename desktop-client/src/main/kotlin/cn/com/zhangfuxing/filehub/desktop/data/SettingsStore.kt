package cn.com.zhangfuxing.filehub.desktop.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import cn.com.zhangfuxing.filehub.desktop.util.ServerUrls
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption

@Serializable
data class PersistedSettings(
    val baseUrl: String = "",
    val serverHistory: List<String> = emptyList(),
    val authToken: String = "",
    val appearance: AppearanceSettings = AppearanceSettings(),
    val autoClearCompletedTransfers: Boolean = false,
    val browserViewMode: BrowserViewMode = BrowserViewMode.LIST,
    val uploadTasks: List<UploadTask> = emptyList(),
    val loginKeys: List<LocalLoginKey> = emptyList(),
    /** 旧版单密钥字段，仅用于兼容迁移；新代码统一使用 loginKeys。 */
    val loginKey: LocalLoginKey? = null,
    val autoKeyBindSkippedList: List<String> = emptyList(),
    /** 旧版单条跳过记录，仅用于兼容迁移；新代码使用 autoKeyBindSkippedList。 */
    val autoKeyBindSkipped: String = "",
    val downloadDirectory: String = "",
    /** 按服务器地址缓存上次成功获取的服务端版本信息，供离线或切换前展示。 */
    val serverInfoCache: Map<String, ServerInfo> = emptyMap()
)

/**
 * 桌面端本地设置存储：以 JSON 文件保存在用户配置目录（Windows 为 %APPDATA%\file-hub-client，
 * Linux 为 $XDG_CONFIG_HOME/file-hub-client 或 ~/.config/file-hub-client）。
 * 可通过系统属性 `filehub.config.dir` 或环境变量 `FILE_HUB_CLIENT_HOME` 指定存储目录（便于测试与便携使用）。
 */
class SettingsStore(val configDir: Path = defaultConfigDir()) {

    private val file: Path = configDir.resolve("settings.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }
    private val lock = Any()
    private var cached: PersistedSettings = readFromDisk()

    val state: PersistedSettings
        get() = synchronized(lock) { cached }

    fun update(transform: (PersistedSettings) -> PersistedSettings): PersistedSettings {
        synchronized(lock) {
            cached = transform(cached)
            writeToDisk(cached)
            return cached
        }
    }

    private fun readFromDisk(): PersistedSettings {
        if (!Files.isRegularFile(file)) return PersistedSettings()
        return try {
            val parsed = json.decodeFromString(PersistedSettings.serializer(), Files.readString(file))
            // 上次运行中断的任务恢复为暂停状态，用户可继续上传
            parsed.copy(
                uploadTasks = parsed.uploadTasks.map { task ->
                    if (task.status == UploadStatus.UPLOADING || task.status == UploadStatus.PENDING) {
                        task.copy(status = UploadStatus.PAUSED)
                    } else {
                        task
                    }
                }
            )
        } catch (_: Exception) {
            runCatching {
                Files.copy(file, configDir.resolve("settings.json.bak"), StandardCopyOption.REPLACE_EXISTING)
            }
            PersistedSettings()
        }
    }

    private fun writeToDisk(value: PersistedSettings) {
        try {
            Files.createDirectories(configDir)
            val tmp = configDir.resolve("settings.json.tmp")
            Files.writeString(tmp, json.encodeToString(PersistedSettings.serializer(), value))
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (_: Exception) {
            // 持久化失败不应导致界面崩溃；保留内存中的设置继续使用
        }
    }

    var baseUrl: String
        get() = state.baseUrl
        set(value) {
            update { it.copy(baseUrl = value) }
        }

    var authToken: String
        get() = state.authToken
        set(value) {
            update { it.copy(authToken = value) }
        }

    /** 本机保存的登录密钥列表，可包含同一服务器下多个用户的密钥；旧版单密钥字段会在此自动迁移。 */
    var loginKeys: List<LocalLoginKey>
        get() {
            val current = state
            if (current.loginKeys.isNotEmpty()) return current.loginKeys
            return listOfNotNull(current.loginKey)
        }
        set(value) {
            update { it.copy(loginKeys = value, loginKey = null) }
        }

    /** 用户主动移除/清理本机密钥后记录需要跳过自动绑定的 "serverUrl|username" 列表。 */
    var autoKeyBindSkippedList: List<String>
        get() {
            val current = state
            val list = current.autoKeyBindSkippedList.toMutableList()
            val legacy = current.autoKeyBindSkipped.trim()
            if (legacy.isNotEmpty() && legacy !in list) list.add(legacy)
            return list
        }
        set(value) {
            update {
                it.copy(
                    autoKeyBindSkippedList = value.map { item -> item.trim() }.filter { item -> item.isNotEmpty() }.distinct(),
                    autoKeyBindSkipped = ""
                )
            }
        }

    fun isKeyBindSkipped(identity: String): Boolean = identity in autoKeyBindSkippedList

    fun markKeyBindSkipped(identity: String) {
        val current = autoKeyBindSkippedList
        if (identity !in current) autoKeyBindSkippedList = current + identity
    }

    fun unmarkKeyBindSkipped(identity: String) {
        val current = autoKeyBindSkippedList
        if (identity in current) autoKeyBindSkippedList = current - identity
    }

    fun loadServerHistory(): List<String> = state.serverHistory

    fun saveServerHistory(history: List<String>) {
        update { it.copy(serverHistory = history) }
    }

    fun loadServerInfo(baseUrl: String): ServerInfo? {
        val normalized = runCatching { ServerUrls.normalize(baseUrl) }.getOrNull() ?: return null
        if (normalized.isBlank()) return null
        return state.serverInfoCache[normalized]?.takeIf { it.version.isNotBlank() }
    }

    fun saveServerInfo(baseUrl: String, info: ServerInfo) {
        if (info.version.isBlank()) return
        val normalized = runCatching { ServerUrls.normalize(baseUrl) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return
        update { it.copy(serverInfoCache = it.serverInfoCache + (normalized to info)) }
    }

    var autoClearCompletedTransfers: Boolean
        get() = state.autoClearCompletedTransfers
        set(value) {
            update { it.copy(autoClearCompletedTransfers = value) }
        }

    var browserViewMode: BrowserViewMode
        get() = state.browserViewMode
        set(value) {
            update { it.copy(browserViewMode = value) }
        }

    fun loadAppearance(): AppearanceSettings = state.appearance

    fun saveAppearance(settings: AppearanceSettings) {
        update {
            it.copy(
                appearance = settings.copy(
                    backgroundImageAlpha = settings.backgroundImageAlpha.coerceIn(0f, 1f)
                )
            )
        }
    }

    fun loadUploadTasks(): List<UploadTask> = state.uploadTasks

    fun saveUploadTasks(tasks: List<UploadTask>) {
        update { it.copy(uploadTasks = tasks) }
    }

    var downloadDirectory: String
        get() = state.downloadDirectory
        set(value) {
            update { it.copy(downloadDirectory = value) }
        }

    fun resolveDownloadDirectory(): Path {
        val configured = state.downloadDirectory.trim()
        if (configured.isNotEmpty()) return Paths.get(configured)
        val home = System.getProperty("user.home") ?: "."
        return Paths.get(home, "Downloads")
    }

    fun downloadPartsDirectory(): Path = configDir.resolve("download-parts")

    fun cacheDirectory(): Path = configDir.resolve("cache")

    companion object {
        fun defaultConfigDir(): Path {
            System.getProperty("filehub.config.dir")?.takeIf { it.isNotBlank() }?.let { return Paths.get(it) }
            System.getenv("FILE_HUB_CLIENT_HOME")?.takeIf { it.isNotBlank() }?.let { return Paths.get(it) }
            val os = System.getProperty("os.name", "").lowercase()
            if (os.contains("win")) {
                val base = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                    ?: System.getProperty("user.home") ?: "."
                return Paths.get(base, "file-hub-client")
            }
            val xdg = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
            val base = xdg ?: Paths.get(System.getProperty("user.home") ?: ".", ".config").toString()
            return Paths.get(base, "file-hub-client")
        }
    }
}
