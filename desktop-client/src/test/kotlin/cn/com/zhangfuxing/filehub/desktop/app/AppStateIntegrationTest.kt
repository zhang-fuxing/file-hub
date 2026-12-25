package cn.com.zhangfuxing.filehub.desktop.app

import cn.com.zhangfuxing.filehub.desktop.data.ApiClient
import cn.com.zhangfuxing.filehub.desktop.data.BrowseResponse
import cn.com.zhangfuxing.filehub.desktop.data.CreateDirectoryRequest
import cn.com.zhangfuxing.filehub.desktop.data.CreateRootRequest
import cn.com.zhangfuxing.filehub.desktop.data.FileEntry
import cn.com.zhangfuxing.filehub.desktop.data.InitUploadRequest
import cn.com.zhangfuxing.filehub.desktop.data.RefreshThumbnailRequest
import cn.com.zhangfuxing.filehub.desktop.data.RootChangeResult
import cn.com.zhangfuxing.filehub.desktop.data.RootInfo
import cn.com.zhangfuxing.filehub.desktop.data.RootOptions
import cn.com.zhangfuxing.filehub.desktop.data.SettingsStore
import cn.com.zhangfuxing.filehub.desktop.data.ThumbnailInfo
import cn.com.zhangfuxing.filehub.desktop.data.UpdateRootRequest
import cn.com.zhangfuxing.filehub.desktop.data.UploadPartResult
import cn.com.zhangfuxing.filehub.desktop.data.UploadSessionInfo
import cn.com.zhangfuxing.filehub.desktop.data.UploadStatus
import cn.com.zhangfuxing.filehub.desktop.data.UploadedFileInfo
import cn.com.zhangfuxing.filehub.desktop.data.DownloadStatus
import cn.com.zhangfuxing.filehub.desktop.util.joinPath
import com.google.gson.Gson
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** 单测用内存版 FileHub 服务端（仅实现桌面客户端使用的 admin 接口）。 */
private class FakeBackend {

    private val gson = Gson()
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val executor = Executors.newCachedThreadPool()
    val baseUrl: String get() = "http://127.0.0.1:${server.address.port}/"

    val roots = CopyOnWriteArrayList<RootInfo>().apply {
        add(RootInfo(name = "video", path = "/srv/video", source = "static", editable = false, missingPolicy = "fail"))
        add(RootInfo(name = "local", path = "/srv/local", source = "dynamic", editable = true, missingPolicy = "fail"))
    }

    val createdDirectories = CopyOnWriteArrayList<CreateDirectoryRequest>()
    val deletedPaths = CopyOnWriteArrayList<String>()
    val mediaRangeHeaders = CopyOnWriteArrayList<String>()
    val uploadedBytes = ConcurrentHashMap<String, ByteArray>()
    val uploadParts = ConcurrentHashMap<String, MutableMap<Int, ByteArray>>()
    val uploadRequests = ConcurrentHashMap<String, InitUploadRequest>()
    @Volatile var lastUploadOverwrite: Boolean? = null
    @Volatile var conflictAttempts = 0

    private val uploadSeq = AtomicInteger(0)
    private val files: Map<Pair<String, String>, List<Pair<FileEntry, ByteArray>>> = buildMap {
        val localEntries = listOf(
            FileEntry(root = "local", name = "docs", path = "docs", type = "directory", size = 0) to ByteArray(0),
            FileEntry(root = "local", name = "a.txt", path = "a.txt", type = "file", size = CONTENT.size.toLong()) to CONTENT,
            FileEntry(root = "local", name = "pic.jpg", path = "pic.jpg", type = "file", size = 5) to byteArrayOf(1, 2, 3, 4, 5),
            FileEntry(root = "local", name = "movie.mp4", path = "movie.mp4", type = "file", size = 20) to ByteArray(20) { it.toByte() },
            FileEntry(root = "local", name = "conflict.txt", path = "conflict.txt", type = "file", size = 4) to ByteArray(4)
        )
        val docsEntries = listOf(
            FileEntry(root = "local", name = "b.txt", path = "docs/b.txt", type = "file", size = 3) to byteArrayOf(97, 98, 99)
        )
        val videoEntries = listOf(
            FileEntry(root = "video", name = "clip.mkv", path = "clip.mkv", type = "file", size = 4) to ByteArray(4)
        )
        put("local" to "", localEntries)
        put("local" to "docs", docsEntries)
        put("local" to "docs/b.txt", emptyList())
        put("video" to "", videoEntries)
        put("video" to "clip.mkv", emptyList())
    }

    fun start() {
        server.executor = executor
        server.createContext("/") { exchange ->
            try {
                handle(exchange)
            } catch (e: Throwable) {
                try {
                    sendJson(exchange, 500, mapOf("message" to (e.message ?: "internal error")))
                } catch (_: Throwable) {
                }
            } finally {
                exchange.close()
            }
        }
        server.start()
    }

    fun stop() {
        server.stop(0)
        executor.shutdownNow()
    }

    fun partsOf(uploadId: String): List<Int> = uploadParts[uploadId]?.keys?.sorted() ?: emptyList()

    private fun query(exchange: HttpExchange): Map<String, String> {
        val raw = exchange.requestURI.rawQuery ?: return emptyMap()
        val result = mutableMapOf<String, String>()
        for (pair in raw.split('&')) {
            if (pair.isEmpty()) continue
            val key = URLDecoder.decode(pair.substringBefore('='), "UTF-8")
            val value = if (pair.contains('=')) URLDecoder.decode(pair.substringAfter('='), "UTF-8") else ""
            result[key] = value
        }
        return result
    }

    private fun bodyText(exchange: HttpExchange): String =
        exchange.requestBody.readBytes().toString(Charsets.UTF_8)

    private fun sendJson(exchange: HttpExchange, status: Int, payload: Any) {
        val bytes = gson.toJson(payload).toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun sendEmpty(exchange: HttpExchange, status: Int) {
        exchange.sendResponseHeaders(status, -1)
        exchange.responseBody.close()
    }

    private fun handle(exchange: HttpExchange) {
        val path = exchange.requestURI.path
        val method = exchange.requestMethod.uppercase()
        val q = query(exchange)

        when {
            path == "/api/admin/roots" && method == "GET" -> sendJson(exchange, 200, roots)

            path == "/api/admin/roots/options" && method == "GET" ->
                sendJson(exchange, 200, RootOptions(dynamicEnabled = true, dynamicRootsFile = "/srv/roots.json"))

            path == "/api/admin/roots" && method == "POST" -> {
                val req = gson.fromJson(bodyText(exchange), CreateRootRequest::class.java)
                val root = RootInfo(req.name, req.path, "dynamic", true, req.missingPolicy)
                roots.removeIf { it.name == req.name }
                roots.add(root)
                sendJson(exchange, 200, RootChangeResult(name = req.name, action = "ADD", root = root))
            }

            path.startsWith("/api/admin/roots/") && method == "PUT" -> {
                val name = path.substringAfterLast('/')
                val req = gson.fromJson(bodyText(exchange), UpdateRootRequest::class.java)
                val index = roots.indexOfFirst { it.name == name }
                if (index < 0) {
                    sendJson(exchange, 404, mapOf("message" to "共享目录不存在"))
                } else {
                    val updated = roots[index].copy(path = req.path, missingPolicy = req.missingPolicy)
                    roots[index] = updated
                    sendJson(exchange, 200, RootChangeResult(name = name, action = "UPDATE", root = updated, invalidatedLinks = 2))
                }
            }

            path.startsWith("/api/admin/roots/") && method == "DELETE" -> {
                val name = path.substringAfterLast('/')
                val removed = roots.removeIf { it.name == name }
                if (removed) {
                    sendJson(exchange, 200, RootChangeResult(name = name, action = "DELETE", invalidatedLinks = 1, removedUploadSessions = 2))
                } else {
                    sendJson(exchange, 404, mapOf("message" to "共享目录不存在"))
                }
            }

            path == "/api/admin/files" && method == "GET" -> handleBrowse(exchange, q)

            path == "/api/admin/files/content" && method == "GET" -> handleContent(exchange, q)

            path == "/api/admin/files" && method == "DELETE" -> {
                deletedPaths.add("${q["root"]}:${q["path"]}")
                sendEmpty(exchange, 204)
            }

            path == "/api/admin/directories" && method == "POST" -> {
                val req = gson.fromJson(bodyText(exchange), CreateDirectoryRequest::class.java)
                createdDirectories.add(req)
                sendJson(
                    exchange,
                    200,
                    FileEntry(
                        root = req.root,
                        name = req.path.substringAfterLast('/'),
                        path = req.path,
                        type = "directory",
                        size = 0,
                        lastModified = "2026-01-01T00:00:00Z"
                    )
                )
            }

            path == "/api/admin/files/thumbnail/meta" && method == "GET" ->
                sendJson(exchange, 200, ThumbnailInfo("READY", 320, 180, 1.0, false, 1))

            path == "/api/admin/files/thumbnail/refresh" && method == "POST" -> {
                val req = gson.fromJson(bodyText(exchange), RefreshThumbnailRequest::class.java)
                sendJson(
                    exchange,
                    200,
                    ThumbnailInfo(
                        status = "READY",
                        width = 320,
                        height = 180,
                        frameTimeSeconds = req.timeSeconds ?: 1.0,
                        customTime = req.timeSeconds != null,
                        generatedAt = 2
                    )
                )
            }

            path == "/api/admin/uploads" && method == "POST" -> {
                val req = gson.fromJson(bodyText(exchange), InitUploadRequest::class.java)
                lastUploadOverwrite = req.overwrite
                if (req.fileName == "conflict.txt" && !req.overwrite) {
                    conflictAttempts++
                    sendJson(exchange, 409, mapOf("code" to "CONFLICT", "message" to "目标文件已存在"))
                    return
                }
                val id = "up-${uploadSeq.incrementAndGet()}"
                uploadRequests[id] = req
                uploadParts[id] = ConcurrentHashMap()
                val totalParts = if (req.size <= 0) 0 else ((req.size + CHUNK - 1) / CHUNK).toInt()
                sendJson(exchange, 200, sessionInfo(id))
            }

            path.startsWith("/api/admin/uploads/") -> handleUploads(exchange, path, method)
        }
    }

    private fun sessionInfo(id: String): UploadSessionInfo {
        val req = uploadRequests.getValue(id)
        val totalParts = if (req.size <= 0) 0 else ((req.size + CHUNK - 1) / CHUNK).toInt()
        return UploadSessionInfo(
            uploadId = id,
            root = req.root,
            targetPath = req.targetPath,
            fileName = req.fileName,
            totalSize = req.size,
            chunkSize = CHUNK,
            totalParts = totalParts,
            uploadedParts = partsOf(id),
            overwrite = req.overwrite
        )
    }

    private fun handleUploads(exchange: HttpExchange, path: String, method: String) {
        val rest = path.removePrefix("/api/admin/uploads/")
        val id = rest.substringBefore('/')
        if (id.isEmpty() || !uploadRequests.containsKey(id)) {
            sendJson(exchange, 404, mapOf("message" to "上传任务不存在"))
            return
        }
        val tail = rest.substringAfter('/', "")
        val req = uploadRequests.getValue(id)
        when {
            tail.isEmpty() && method == "GET" -> sendJson(exchange, 200, sessionInfo(id))

            tail == "complete" && method == "POST" -> {
                val info = sessionInfo(id)
                val parts = uploadParts.getValue(id)
                val assembled = ByteArray(req.size.toInt())
                for (part in 0 until info.totalParts) {
                    val data = parts[part]
                    if (data == null) {
                        sendJson(exchange, 400, mapOf("message" to "分片缺失：$part"))
                        return
                    }
                    System.arraycopy(data, 0, assembled, part * CHUNK, data.size)
                }
                uploadedBytes[req.fileName] = assembled
                sendJson(
                    exchange,
                    200,
                    UploadedFileInfo(
                        root = req.root,
                        path = joinPath(req.targetPath, req.fileName),
                        fileName = req.fileName,
                        size = req.size.toLong(),
                        lastModified = "2026-01-01T00:00:00Z"
                    )
                )
            }

            tail.isEmpty() && method == "DELETE" -> {
                uploadRequests.remove(id)
                uploadParts.remove(id)
                sendEmpty(exchange, 204)
            }

            method == "PUT" && tail.startsWith("parts/") -> {
                val partNumber = tail.removePrefix("parts/").toInt()
                val data = exchange.requestBody.readBytes()
                uploadParts.getValue(id)[partNumber] = data
                val totalParts = sessionInfo(id).totalParts
                sendJson(
                    exchange,
                    200,
                    UploadPartResult(
                        uploadId = id,
                        partNumber = partNumber,
                        uploadedPartsCount = uploadParts.getValue(id).size,
                        totalParts = totalParts
                    )
                )
            }

            else -> sendJson(exchange, 404, mapOf("message" to "未知上传接口"))
        }
    }

    private fun handleContent(exchange: HttpExchange, q: Map<String, String>) {
        val root = q["root"].orEmpty()
        val path = q["path"].orEmpty()
        val data = files.values.flatten()
            .firstOrNull { it.first.root == root && it.first.path == path && it.first.type == "file" }
            ?.second
        if (data == null) {
            sendJson(exchange, 404, mapOf("message" to "文件不存在"))
            return
        }
        val range = exchange.requestHeaders.getFirst("Range")
        if (range != null) {
            mediaRangeHeaders.add(range)
        }
        val start = range?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull()?.coerceIn(0, data.size)
        val body = if (start != null && start > 0) data.copyOfRange(start, data.size) else data
        exchange.responseHeaders.add("Content-Type", "application/octet-stream")
        exchange.responseHeaders.add("Accept-Ranges", "bytes")
        if (start != null && start > 0) {
            exchange.responseHeaders.add("Content-Range", "bytes $start-${data.size - 1}/${data.size}")
            exchange.sendResponseHeaders(206, body.size.toLong())
        } else {
            exchange.sendResponseHeaders(200, body.size.toLong())
        }
        exchange.responseBody.use { it.write(body) }
    }

    private fun handleBrowse(exchange: HttpExchange, q: Map<String, String>) {
        val root = q["root"].orEmpty()
        val path = q["path"].orEmpty()
        val keyword = q["keyword"].orEmpty()
        val page = q["page"]?.toIntOrNull() ?: 0
        val size = q["size"]?.toIntOrNull() ?: 100

        if (root.isEmpty() && keyword.isBlank()) {
            sendJson(exchange, 400, mapOf("message" to "root 不能为空"))
            return
        }

        val entries: List<FileEntry> = if (root.isEmpty()) {
            files.values.flatten().map { it.first }.filter { entry ->
                entry.type == "file" && entry.name.contains(keyword, ignoreCase = true)
            }
        } else {
            files[root to path].orEmpty().map { it.first }.filter { entry ->
                keyword.isBlank() || entry.name.contains(keyword, ignoreCase = true)
            }
        }

        val response = BrowseResponse(
            root = root,
            path = path,
            entries = if (page == 0) entries else emptyList(),
            page = page,
            size = size,
            total = entries.size.toLong(),
            hasMore = false,
            keyword = keyword,
            scope = q["scope"].orEmpty(),
            sort = q["sort"].orEmpty(),
            order = q["order"].orEmpty(),
            folderThumbnailsEnabled = false
        )
        sendJson(exchange, 200, response)
    }

    companion object {
        const val CHUNK = 4
        val CONTENT: ByteArray = "hello world!".toByteArray()
    }
}

class AppStateIntegrationTest {

    private lateinit var backend: FakeBackend
    private lateinit var tempRoot: Path
    private lateinit var configDir: Path
    private lateinit var state: AppState

    @Before
    fun setUp() {
        tempRoot = Files.createTempDirectory("filehub-appstate-test")
        backend = FakeBackend()
        backend.start()
        configDir = tempRoot.resolve("config")
        val store = SettingsStore(configDir)
        store.baseUrl = backend.baseUrl
        store.downloadDirectory = tempRoot.resolve("downloads").toString()
        state = AppState(settingsStore = store, apiClient = ApiClient(store))
        await("initial virtual root loaded") {
            state.browser.value.initialized && state.browser.value.entries.size == 2
        }
    }

    @After
    fun tearDown() {
        state.shutdown()
        backend.stop()
    }

    private fun await(label: String, timeoutMs: Long = 8000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("等待超时：$label；当前 uploads=${state.uploadTasks.value} downloads=${state.downloadTasks.value}")
    }

    private fun selectLocal(): BrowserState {
        state.selectRoot("local")
        await("local 根目录加载") {
            val b = state.browser.value
            b.selectedRoot == "local" && !b.loading && b.entries.any { it.name == "docs" }
        }
        return state.browser.value
    }

    @Test
    fun virtualRootAndDirectoryNavigation() {
        val virtual = state.browser.value
        assertNull(virtual.selectedRoot)
        assertEquals(listOf("local", "video"), virtual.entries.map { it.name })
        assertTrue(virtual.entries.all { it.type == "directory" && it.path.isEmpty() })

        val local = selectLocal()
        assertEquals(
            listOf("a.txt", "conflict.txt", "docs", "movie.mp4", "pic.jpg"),
            local.entries.map { it.name }.sorted()
        )

        state.navigateTo("docs")
        await("进入 docs 子目录") {
            val b = state.browser.value
            b.path == "docs" && b.entries.map { it.name } == listOf("b.txt")
        }

        // 父路径导航
        state.navigateTo("")
        await("返回共享目录根") {
            val b = state.browser.value
            b.path.isEmpty() && b.entries.any { it.name == "docs" }
        }

        state.navigateToVirtualRoot()
        await("回到虚拟根目录") {
            val b = state.browser.value
            b.selectedRoot == null && b.entries.size == 2
        }

        // 虚拟根目录条目可直接打开共享目录，跨目录搜索条目也可用 openDirectory 进入
        state.openDirectory(FileEntry(root = "video", name = "clip.mkv", path = "clip.mkv", type = "file"))
        await("openDirectory 进入 video") {
            val b = state.browser.value
            b.selectedRoot == "video" && b.entries.map { it.name } == listOf("clip.mkv")
        }
    }

    @Test
    fun searchAcrossRootsAndClear() {
        state.updateKeyword("b.txt")
        state.submitSearch()
        await("跨目录搜索到 b.txt") {
            val b = state.browser.value
            !b.loading && b.selectedRoot == null && b.scope == "all" && b.entries.any { it.name == "b.txt" }
        }
        assertEquals(listOf("b.txt"), state.browser.value.entries.map { it.name })
        assertEquals(1L, state.browser.value.total)
        assertFalse(state.browser.value.hasMore)

        state.clearSearch()
        await("清除搜索回到虚拟根目录") {
            val b = state.browser.value
            b.keyword.isEmpty() && b.entries.size == 2
        }
    }

    @Test
    fun createDirectoryAndDeleteFile() = runBlocking {
        selectLocal()
        state.navigateTo("docs")
        await("进入 docs") { state.browser.value.path == "docs" && state.browser.value.entries.isNotEmpty() }

        val invalid = state.createDirectory("a/b")
        assertTrue(invalid.isFailure)

        val created = state.createDirectory("新建文件夹")
        assertTrue(created.isSuccess)
        assertEquals(CreateDirectoryRequest("local", "docs/新建文件夹"), backend.createdDirectories.last())

        val deleted = state.deleteFile(FileEntry(root = "local", path = "docs/b.txt", name = "b.txt"))
        assertTrue(deleted.isSuccess)
        assertEquals("local:docs/b.txt", backend.deletedPaths.last())
    }

    @Test
    fun rootManagementCallsBackendAndRefreshes() = runBlocking {
        val added = state.addRoot("extra", "/srv/extra", "fail")
        assertTrue(added.isSuccess)
        assertEquals("extra", added.getOrThrow().name)
        await("新增后 roots 包含 extra") { state.browser.value.roots.any { it.name == "extra" } }

        val updated = state.updateRoot("extra", "/srv/extra2", "create")
        assertTrue(updated.isSuccess)
        assertEquals("/srv/extra2", backend.roots.first { it.name == "extra" }.path)
        await("更新后 roots 路径变化") {
            state.browser.value.roots.first { it.name == "extra" }.path == "/srv/extra2"
        }

        val deleted = state.deleteRoot("extra")
        assertTrue(deleted.isSuccess)
        await("删除后 roots 不再包含 extra") { state.browser.value.roots.none { it.name == "extra" } }
        assertEquals(listOf("local", "video"), state.browser.value.entries.map { it.name }.sorted())
    }

    @Test
    fun thumbnailRefreshUpdatesVersionAndMeta() = runBlocking {
        selectLocal()
        val entry = FileEntry(root = "local", name = "movie.mp4", path = "movie.mp4", type = "file", size = 20)
        assertFalse(state.thumbnailUrl(entry).contains("v="))

        val meta = state.loadThumbnailMeta(entry)
        assertTrue(meta.isSuccess)
        assertEquals("READY", meta.getOrThrow().status)

        val refreshed = state.refreshThumbnail(entry, 12.5)
        assertTrue(refreshed.isSuccess)
        assertEquals(12.5, refreshed.getOrThrow().frameTimeSeconds!!, 0.0001)
        assertTrue(refreshed.getOrThrow().customTime)
        assertTrue(state.thumbnailUrl(entry).contains("v=1"))

        val auto = state.refreshThumbnail(entry, null)
        assertTrue(auto.isSuccess)
        assertTrue(state.thumbnailUrl(entry).contains("v=2"))
    }

    @Test
    fun chunkedUploadCompletesAndPersistsBackendFile() {
        selectLocal()
        state.navigateTo("docs")
        await("进入 docs") { state.browser.value.path == "docs" && state.browser.value.entries.isNotEmpty() }

        val localFile = tempRoot.resolve("upload-test.bin").toFile()
        val bytes = "0123456789".toByteArray()
        localFile.writeBytes(bytes)

        state.enqueueLocalFiles(listOf(localFile))
        await("上传完成") {
            val task = state.uploadTasks.value.singleOrNull()
            task != null && task.status == UploadStatus.COMPLETED
        }
        val task = state.uploadTasks.value.single()
        assertTrue(state.showTransferDialog.value)
        assertEquals("docs", task.targetPath)
        assertEquals("local", task.root)
        assertEquals(3, task.totalParts)
        assertEquals(listOf(0, 1, 2), task.uploadedParts)
        assertEquals(listOf(0, 1, 2), backend.partsOf(task.uploadId!!))
        assertArrayEquals(bytes, backend.uploadedBytes["upload-test.bin"])
    }

    @Test
    fun uploadConflictCanBeOverwritten() {
        selectLocal()
        val localFile = tempRoot.resolve("conflict.txt").toFile()
        localFile.writeBytes(byteArrayOf(1, 2, 3, 4))
        state.enqueueLocalFiles(listOf(localFile))
        await("上传出现冲突") {
            val task = state.uploadTasks.value.singleOrNull()
            task != null && task.status == UploadStatus.CONFLICT
        }
        val conflict = state.uploadTasks.value.single()
        assertNotNull(conflict.error)
        assertEquals(1, backend.conflictAttempts)

        state.overwriteUpload(conflict.id)
        await("覆盖后上传完成") {
            val task = state.uploadTasks.value.singleOrNull()
            task != null && task.status == UploadStatus.COMPLETED
        }
        val done = state.uploadTasks.value.single()
        assertTrue(done.overwrite)
        assertEquals(true, backend.lastUploadOverwrite)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), backend.uploadedBytes["conflict.txt"])

        // 自动清理已完成任务
        state.setAutoClearCompletedTransfers(true)
        await("已完成任务被自动清理") { state.uploadTasks.value.isEmpty() }
        assertTrue(SettingsStore(configDir).autoClearCompletedTransfers)
    }

    @Test
    fun uploadFolderPreservesRelativeDirectories() {
        selectLocal()
        val folder = tempRoot.resolve("album").toFile()
        File(folder, "sub").mkdirs()
        File(folder, "1.jpg").writeBytes(ByteArray(5) { 1 })
        File(folder, "sub/2.jpg").writeBytes(ByteArray(6) { 2 })

        state.enqueueLocalFolder(folder)
        await("文件夹内两个文件均上传完成") {
            val tasks = state.uploadTasks.value
            tasks.size == 2 && tasks.all { it.status == UploadStatus.COMPLETED }
        }
        val tasks = state.uploadTasks.value
        assertEquals(setOf("album", "album/sub"), tasks.map { it.targetPath }.toSet())
        assertEquals(setOf("1.jpg", "2.jpg"), tasks.map { it.fileName }.toSet())
        assertTrue(backend.uploadedBytes.containsKey("1.jpg"))
        assertTrue(backend.uploadedBytes.containsKey("2.jpg"))
    }

    @Test
    fun downloadResumesFromPartialFileAndAvoidsDuplicateCompletion() {
        selectLocal()
        val entry = FileEntry(root = "local", name = "a.txt", path = "a.txt", type = "file", size = FakeBackend.CONTENT.size.toLong())

        // 预先写入一半分片文件，模拟上次中断
        val partsDir = configDir.resolve("download-parts")
        Files.createDirectories(partsDir)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("local|a.txt".toByteArray())
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        Files.write(partsDir.resolve("$digest.part"), FakeBackend.CONTENT.copyOfRange(0, 5))

        state.downloadFile(entry)
        await("断点续传下载完成") {
            val task = state.downloadTasks.value.singleOrNull()
            task != null && task.status == DownloadStatus.COMPLETED
        }
        val task = state.downloadTasks.value.single()
        assertTrue(backend.mediaRangeHeaders.contains("bytes=5-"))
        val saved = Paths.get(task.savedLocation!!)
        assertTrue(Files.exists(saved))
        assertArrayEquals(FakeBackend.CONTENT, Files.readAllBytes(saved))
        assertEquals(FakeBackend.CONTENT.size.toLong(), task.downloaded)
        assertFalse(Files.exists(partsDir.resolve("$digest.part")))

        // 已存在下载任务时不重复创建
        state.downloadFile(entry)
        assertEquals(1, state.downloadTasks.value.size)

        // 清理
        state.clearFinishedTransfers()
        assertTrue(state.downloadTasks.value.isEmpty())
    }

    @Test
    fun serverHistorySavedOnConnect() = runBlocking {
        val result = state.testServer("127.0.0.1:${backend.baseUrl.substringAfter("127.0.0.1:").trimEnd('/')}")
        assertTrue(result.isSuccess)
        assertTrue(result.getOrThrow().contains("发现 2 个共享目录"))
        assertEquals(listOf(backend.baseUrl), state.serverHistory.value)

        state.removeServerFromHistory(backend.baseUrl)
        assertTrue(state.serverHistory.value.isEmpty())
        assertEquals(emptyList<String>(), SettingsStore(configDir).loadServerHistory())

        assertFalse(state.saveServerBaseUrl("not a url"))
        assertFalse(state.saveServerBaseUrl(""))
    }
}
