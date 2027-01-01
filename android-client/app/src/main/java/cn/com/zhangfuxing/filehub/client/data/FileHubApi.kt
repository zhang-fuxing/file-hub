package cn.com.zhangfuxing.filehub.client.data

import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

interface FileHubApi {

    @GET("api/auth/status")
    suspend fun authStatus(): AuthStatus

    @GET("api/server-info")
    suspend fun serverInfo(): ServerInfo

    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequest): LoginResponse

    @GET("api/auth/keys")
    suspend fun keys(): List<KeyInfo>

    @POST("api/auth/keys")
    suspend fun registerKey(@Body request: RegisterKeyRequest): KeyInfo

    @DELETE("api/auth/keys/{id}")
    suspend fun deleteKey(@Path("id") id: Long)

    @POST("api/auth/keys/challenge")
    suspend fun keyChallenge(@Body request: KeyChallengeRequest): KeyChallengeResponse

    @POST("api/auth/keys/login")
    suspend fun keyLogin(@Body request: KeyLoginRequest): LoginResponse

    @POST("api/auth/logout")
    suspend fun logout(): Response<Unit>

    @GET("api/admin/roots")
    suspend fun roots(): List<RootInfo>

    @GET("api/admin/roots/options")
    suspend fun rootOptions(): RootOptions

    @POST("api/admin/roots")
    suspend fun addRoot(@Body request: CreateRootRequest): RootChangeResult

    @PUT("api/admin/roots/{name}")
    suspend fun updateRoot(@Path("name") name: String, @Body request: UpdateRootRequest): RootChangeResult

    @DELETE("api/admin/roots/{name}")
    suspend fun deleteRoot(@Path("name") name: String): RootChangeResult

    @GET("api/admin/files")
    suspend fun browse(
        @Query("root") root: String,
        @Query("path") path: String,
        @Query("keyword") keyword: String,
        @Query("scope") scope: String,
        @Query("sort") sort: String,
        @Query("order") order: String,
        @Query("fileType") fileType: String = "",
        @Query("minSize") minSize: Long? = null,
        @Query("maxSize") maxSize: Long? = null,
        @Query("modifiedAfter") modifiedAfter: Long? = null,
        @Query("modifiedBefore") modifiedBefore: Long? = null,
        @Query("page") page: Int,
        @Query("size") size: Int = 100
    ): BrowseResponse

    @POST("api/admin/directories")
    suspend fun createDirectory(@Body request: CreateDirectoryRequest): FileEntry

    @DELETE("api/admin/files")
    suspend fun deleteFile(
        @Query("root") root: String,
        @Query("path") path: String,
        @Query("recursive") recursive: Boolean = false
    ): Response<Unit>

    @POST("api/admin/files/batch-delete")
    suspend fun deleteFiles(@Body request: BatchDeleteRequest): BatchDeleteResponse

    @GET("api/admin/files/thumbnail/meta")
    suspend fun thumbnailMeta(
        @Query("root") root: String,
        @Query("path") path: String
    ): ThumbnailInfo

    @POST("api/admin/files/thumbnail/refresh")
    suspend fun refreshThumbnail(@Body request: RefreshThumbnailRequest): ThumbnailInfo

    @POST("api/admin/uploads")
    suspend fun initUpload(@Body request: InitUploadRequest): UploadSessionInfo

    @GET("api/admin/uploads/{uploadId}")
    suspend fun getUpload(@Path("uploadId") uploadId: String): UploadSessionInfo

    @PUT("api/admin/uploads/{uploadId}/parts/{partNumber}")
    suspend fun uploadPart(
        @Path("uploadId") uploadId: String,
        @Path("partNumber") partNumber: Int,
        @Body body: RequestBody
    ): UploadPartResult

    @POST("api/admin/uploads/{uploadId}/complete")
    suspend fun completeUpload(@Path("uploadId") uploadId: String): UploadedFileInfo

    @DELETE("api/admin/uploads/{uploadId}")
    suspend fun cancelUpload(@Path("uploadId") uploadId: String): Response<Unit>

    @POST("api/admin/files/rename")
    suspend fun rename(@Body request: RenameRequest): FileEntry

    @POST("api/admin/files/move")
    suspend fun move(@Body request: FileItemsRequest): FileOperationResponse

    @POST("api/admin/files/copy")
    suspend fun copy(@Body request: FileItemsRequest): FileOperationResponse

    @POST("api/admin/files/archive")
    suspend fun archive(@Body request: ArchiveRequest): Response<ResponseBody>

    @POST("api/admin/files/extract")
    suspend fun extract(@Body request: ExtractRequest): ExtractResult

    @POST("api/admin/files/extract/tasks")
    suspend fun startExtract(@Body request: ExtractRequest): ExtractTaskView

    @GET("api/admin/files/extract/tasks/{taskId}")
    suspend fun extractTask(@Path("taskId") taskId: String): ExtractTaskView

    @GET("api/admin/files/content")
    suspend fun fileContent(
        @Query("root") root: String,
        @Query("path") path: String
    ): Response<ResponseBody>

    @GET("api/admin/favorites")
    suspend fun favorites(): List<FavoriteItem>

    @POST("api/admin/favorites")
    suspend fun addFavorite(@Body request: FavoriteRequest): FavoriteItem

    @DELETE("api/admin/favorites")
    suspend fun removeFavorite(
        @Query("root") root: String,
        @Query("path") path: String
    ): Response<Unit>

    @GET("api/admin/trash")
    suspend fun trash(): List<TrashItem>

    @POST("api/admin/trash/{id}/restore")
    suspend fun restoreTrash(@Path("id") id: String): TrashItem

    @DELETE("api/admin/trash/{id}")
    suspend fun purgeTrash(@Path("id") id: String): Response<Unit>

    @POST("api/admin/trash/empty")
    suspend fun emptyTrash(@Body request: EmptyTrashRequest): EmptyTrashResponse

    @GET("api/admin/shares")
    suspend fun shares(): List<ShareItem>

    @POST("api/admin/shares")
    suspend fun createShare(@Body request: CreateShareRequest): ShareItem

    @DELETE("api/admin/shares/{code}")
    suspend fun revokeShare(@Path("code") code: String): Response<Unit>

    @GET("api/app-updates/{platform}")
    suspend fun appUpdate(@Path("platform") platform: String): AppUpdateInfo

    @GET("api/app-updates/{platform}/download")
    suspend fun downloadAppUpdate(@Path("platform") platform: String): Response<ResponseBody>
}