package cn.com.zhangfuxing.filehub.desktop.data

import kotlinx.serialization.Serializable

@Serializable
data class RootInfo(
    val name: String = "",
    val path: String = "",
    val source: String = "static",
    val editable: Boolean = false,
    val missingPolicy: String = "fail",
    val permissions: List<String> = emptyList()
)

@Serializable
data class AuthUser(
    val id: Long = 0L,
    val username: String = "",
    val displayName: String = "",
    val role: String = "USER",
    val enabled: Boolean = true,
    val mustChangePassword: Boolean = false
)

@Serializable
data class AuthStatus(
    val enabled: Boolean = false,
    val authenticated: Boolean = false,
    val user: AuthUser? = null
)

@Serializable
data class ServerInfo(
    val name: String = "FileHub",
    val version: String = "",
    val buildTime: String? = null,
    val gitCommit: String? = null
)

@Serializable
data class LoginRequest(
    val username: String,
    val password: String
)

@Serializable
data class LoginResponse(
    val token: String = "",
    val expiresAt: String? = null,
    val user: AuthUser? = null
)

@Serializable
data class KeyInfo(
    val id: Long = 0L,
    val name: String = "",
    val algorithm: String = "EC-P256-SHA256",
    val fingerprint: String = "",
    val createdAt: String? = null,
    val lastUsedAt: String? = null
)

@Serializable
data class RegisterKeyRequest(
    val name: String,
    val publicKey: String
)

@Serializable
data class KeyChallengeRequest(
    val username: String,
    val keyId: Long
)

@Serializable
data class KeyChallengeResponse(
    val challengeId: String = "",
    val challenge: String = "",
    val expiresAt: String? = null
)

@Serializable
data class KeyLoginRequest(
    val username: String,
    val keyId: Long,
    val challengeId: String,
    val signature: String
)

@Serializable
data class LocalLoginKey(
    val keyId: Long = 0L,
    val username: String = "",
    val serverUrl: String = "",
    val deviceName: String = "",
    val privateKeyPkcs8: String = "",
    val publicKeyBase64: String = "",
    val fingerprint: String = ""
)

@Serializable
data class RootOptions(
    val dynamicEnabled: Boolean = false,
    val dynamicRootsFile: String = ""
)

@Serializable
data class FileEntry(
    val root: String = "",
    val name: String = "",
    val path: String = "",
    val type: String = "file",
    val size: Long = 0L,
    val lastModified: String? = null,
    val fileType: String = "",
    val extension: String = ""
)

@Serializable
data class BrowseResponse(
    val root: String = "",
    val path: String = "",
    val entries: List<FileEntry> = emptyList(),
    val page: Int = 0,
    val size: Int = 100,
    val total: Long = 0L,
    val hasMore: Boolean = false,
    val keyword: String = "",
    val scope: String = "directory",
    val sort: String = "name",
    val order: String = "asc",
    val fileType: String = "",
    val folderThumbnailsEnabled: Boolean = false
)

@Serializable
data class ThumbnailInfo(
    val status: String = "MISSING",
    val width: Int = 0,
    val height: Int = 0,
    val frameTimeSeconds: Double? = null,
    val customTime: Boolean = false,
    val generatedAt: Long = 0L
)

@Serializable
data class RefreshThumbnailRequest(
    val root: String,
    val path: String,
    val timeSeconds: Double? = null
)

@Serializable
data class BatchDeleteItem(
    val root: String,
    val path: String
)

@Serializable
data class BatchDeleteRequest(
    val items: List<BatchDeleteItem>,
    val recursive: Boolean = false
)

@Serializable
data class BatchDeleteFailure(
    val root: String = "",
    val path: String = "",
    val code: String = "",
    val message: String = ""
)

@Serializable
data class BatchDeleteResponse(
    val deleted: List<BatchDeleteItem> = emptyList(),
    val failed: List<BatchDeleteFailure> = emptyList()
)

@Serializable
data class CreateDirectoryRequest(
    val root: String,
    val path: String
)

@Serializable
data class CreateRootRequest(
    val name: String,
    val path: String,
    val missingPolicy: String
)

@Serializable
data class UpdateRootRequest(
    val path: String,
    val missingPolicy: String
)

@Serializable
data class RootChangeResult(
    val name: String = "",
    val action: String = "",
    val root: RootInfo? = null,
    val invalidatedLinks: Int = 0,
    val removedUploadSessions: Int = 0,
    val warnings: List<String> = emptyList()
)

@Serializable
data class InitUploadRequest(
    val root: String,
    val targetPath: String,
    val fileName: String,
    val size: Long,
    val overwrite: Boolean
)

@Serializable
data class UploadSessionInfo(
    val uploadId: String = "",
    val root: String = "",
    val targetPath: String = "",
    val fileName: String = "",
    val totalSize: Long = 0L,
    val chunkSize: Int = 0,
    val totalParts: Int = 0,
    val uploadedParts: List<Int> = emptyList(),
    val overwrite: Boolean = false
)

@Serializable
data class UploadPartResult(
    val uploadId: String = "",
    val partNumber: Int = 0,
    val uploadedPartsCount: Int = 0,
    val totalParts: Int = 0
)

@Serializable
data class UploadedFileInfo(
    val root: String = "",
    val path: String = "",
    val fileName: String = "",
    val size: Long = 0L,
    val lastModified: String? = null
)

@Serializable
data class FileItemRef(
    val root: String,
    val path: String
)

@Serializable
data class RenameRequest(
    val root: String,
    val path: String,
    val newName: String
)

@Serializable
data class FileItemsRequest(
    val items: List<FileItemRef>,
    val targetRoot: String,
    val targetPath: String
)

@Serializable
data class ArchiveRequest(
    val items: List<FileItemRef>
)

@Serializable
data class ExtractRequest(
    val root: String,
    val path: String,
    val password: String? = null
)

@Serializable
data class ExtractResult(
    val root: String = "",
    val sourcePath: String = "",
    val targetPath: String = "",
    val targetName: String = "",
    val fileCount: Long = 0L,
    val totalBytes: Long = 0L,
    val engine: String = ""
)

@Serializable
data class ExtractTaskView(
    val taskId: String = "",
    val state: String = "",
    val root: String = "",
    val sourcePath: String = "",
    val targetName: String = "",
    val totalEntries: Long = 0L,
    val processedEntries: Long = 0L,
    val totalBytes: Long = 0L,
    val processedBytes: Long = 0L,
    val percent: Int = 0,
    val elapsedMillis: Long = 0L,
    val result: ExtractResult? = null,
    val error: String? = null
)

@Serializable
data class OperationCompletedItem(
    val root: String = "",
    val path: String = "",
    val name: String = "",
    val directory: Boolean = false
)

@Serializable
data class OperationFailedItem(
    val root: String = "",
    val path: String = "",
    val code: String = "",
    val message: String = ""
)

@Serializable
data class FileOperationResponse(
    val completed: List<OperationCompletedItem> = emptyList(),
    val failed: List<OperationFailedItem> = emptyList()
)

@Serializable
data class FavoriteItem(
    val root: String = "",
    val path: String = "",
    val name: String = "",
    val directory: Boolean = false,
    val addedAt: String? = null
)

@Serializable
data class FavoriteRequest(
    val root: String,
    val path: String
)

@Serializable
data class TrashItem(
    val id: String = "",
    val root: String = "",
    val originalPath: String = "",
    val name: String = "",
    val directory: Boolean = false,
    val deletedAt: String? = null,
    val expiresAt: String? = null,
    val size: Long = 0L
)

@Serializable
data class EmptyTrashRequest(
    val root: String
)

@Serializable
data class EmptyTrashResponse(
    val root: String = "",
    val removed: Int = 0
)

@Serializable
data class ShareItem(
    val code: String = "",
    val url: String = "",
    val root: String = "",
    val path: String = "",
    val fileName: String = "",
    val size: Long = 0L,
    val createdAt: String? = null,
    val expireAt: String? = null,
    val expired: Boolean = false,
    val passwordProtected: Boolean = false
)

@Serializable
data class CreateShareRequest(
    val root: String,
    val path: String,
    val ttlSeconds: Long? = null,
    val password: String? = null
)

@Serializable
data class AppUpdateInfo(
    val platform: String = "",
    val versionName: String = "",
    val versionCode: Int? = null,
    val fileName: String = "",
    val size: Long = 0L,
    val sha256: String = "",
    val notes: String = "",
    val publishedAt: String? = null,
    val downloadUrl: String = ""
)

@Serializable
data class ApiErrorBody(
    val code: String? = null,
    val message: String? = null
)

@Serializable
enum class BrowserViewMode {
    LIST, GRID
}

@Serializable
enum class UploadStatus {
    PENDING, UPLOADING, PAUSED, CONFLICT, COMPLETED, FAILED
}

@Serializable
data class UploadTask(
    val id: String,
    val root: String,
    val targetPath: String,
    /** 桌面端上传的是本机文件，这里保存本机绝对路径 */
    val localPath: String,
    val fileName: String,
    val size: Long,
    val uploadId: String? = null,
    val chunkSize: Int = 0,
    val totalParts: Int = 0,
    val uploadedParts: List<Int> = emptyList(),
    val status: UploadStatus = UploadStatus.PENDING,
    val error: String? = null,
    val overwrite: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
enum class DownloadStatus {
    DOWNLOADING, COMPLETED, FAILED, CANCELLED
}

@Serializable
data class DownloadTask(
    val id: String,
    val root: String,
    val path: String,
    val fileName: String,
    val totalSize: Long,
    val downloaded: Long = 0L,
    val status: DownloadStatus = DownloadStatus.DOWNLOADING,
    val error: String? = null,
    val savedLocation: String? = null
)
