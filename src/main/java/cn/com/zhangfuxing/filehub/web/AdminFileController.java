package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.auth.RootPermission;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.ConflictException;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.ForbiddenException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.service.ArchiveExtractService;
import cn.com.zhangfuxing.filehub.service.ArchiveService;
import cn.com.zhangfuxing.filehub.service.AuditService;
import cn.com.zhangfuxing.filehub.service.DownloadStreamer;
import cn.com.zhangfuxing.filehub.service.FileBrowserService;
import cn.com.zhangfuxing.filehub.service.FileOperationService;
import cn.com.zhangfuxing.filehub.service.FolderThumbnailService;
import cn.com.zhangfuxing.filehub.service.ImageThumbnailService;
import cn.com.zhangfuxing.filehub.service.TrashService;
import cn.com.zhangfuxing.filehub.service.VideoThumbnailService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 管理页面的共享目录浏览、目录创建/删除、媒体访问与直接文件下载。
 * 认证关闭时保持开放；认证开启时按共享目录 READ/WRITE/DELETE 权限校验。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminFileController {

    private static final MediaType DEFAULT_MEDIA_TYPE = MediaType.APPLICATION_OCTET_STREAM;
    private static final int MAX_BATCH_DELETE = 1000;
    private static final MediaType IMAGE_JPEG = MediaType.IMAGE_JPEG;

    private final RootPathRegistry rootPathRegistry;
    private final FileBrowserService fileBrowserService;
    private final DownloadStreamer streamer;
    private final VideoThumbnailService videoThumbnailService;
    private final ImageThumbnailService imageThumbnailService;
    private final FolderThumbnailService folderThumbnailService;
    private final PermissionService permissionService;
    private final TrashService trashService;
    private final FileOperationService fileOperationService;
    private final ArchiveService archiveService;
    private final ArchiveExtractService archiveExtractService;
    private final AuditService auditService;

    public AdminFileController(RootPathRegistry rootPathRegistry,
                               FileBrowserService fileBrowserService,
                               DownloadStreamer streamer,
                               VideoThumbnailService videoThumbnailService,
                               ImageThumbnailService imageThumbnailService,
                               FolderThumbnailService folderThumbnailService,
                               PermissionService permissionService,
                               TrashService trashService,
                               FileOperationService fileOperationService,
                               ArchiveService archiveService,
                               ArchiveExtractService archiveExtractService,
                               AuditService auditService) {
        this.rootPathRegistry = rootPathRegistry;
        this.fileBrowserService = fileBrowserService;
        this.streamer = streamer;
        this.videoThumbnailService = videoThumbnailService;
        this.imageThumbnailService = imageThumbnailService;
        this.folderThumbnailService = folderThumbnailService;
        this.permissionService = permissionService;
        this.trashService = trashService;
        this.fileOperationService = fileOperationService;
        this.archiveService = archiveService;
        this.archiveExtractService = archiveExtractService;
        this.auditService = auditService;
    }

    @GetMapping("/files")
    public FileBrowserService.BrowseResponse browse(
            @RequestParam(required = false, defaultValue = "") String root,
            @RequestParam(required = false, defaultValue = "") String path,
            @RequestParam(required = false, defaultValue = "") String keyword,
            @RequestParam(required = false, defaultValue = "directory") String scope,
            @RequestParam(required = false, defaultValue = "name") String sort,
            @RequestParam(required = false, defaultValue = "asc") String order,
            @RequestParam(required = false, defaultValue = "") String fileType,
            @RequestParam(required = false) Long minSize,
            @RequestParam(required = false) Long maxSize,
            @RequestParam(required = false) Long modifiedAfter,
            @RequestParam(required = false) Long modifiedBefore,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "200") int size) {
        boolean allRoots = "all".equalsIgnoreCase(scope == null ? "" : scope.trim());
        Set<String> allowedRoots = allRoots ? permissionService.rootsWithPermission(RootPermission.READ) : null;
        if (!allRoots) {
            permissionService.requireBrowse(root, path);
        }
        FileBrowserService.EntryFilter filter = permissionService.isAuthEnabled()
                ? permissionService::canBrowsePath : null;
        FileBrowserService.BrowseFilter browseFilter = new FileBrowserService.BrowseFilter(
                fileType, minSize, maxSize, modifiedAfter, modifiedBefore);
        return fileBrowserService.browse(root, path, keyword, scope, sort, order, browseFilter, page, size,
                allowedRoots, filter);
    }

    @PostMapping("/directories")
    public ResponseEntity<FileBrowserService.FileEntry> createDirectory(@RequestBody DirectoryRequest request) {
        if (request == null) {
            throw new cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException("请求体不能为空");
        }
        permissionService.requirePath(request.root(), request.path(), RootPermission.WRITE);
        FileBrowserService.FileEntry entry = fileBrowserService.createDirectory(request.root(), request.path());
        auditService.record("FOLDER_CREATE", request.root(), request.path(), entry.name(),
                AuditService.SUCCESS, null);
        return ResponseEntity.status(HttpStatus.CREATED).body(entry);
    }

    @DeleteMapping("/files")
    public ResponseEntity<Void> delete(@RequestParam String root,
                                       @RequestParam String path,
                                       @RequestParam(required = false, defaultValue = "false") boolean recursive) {
        permissionService.requirePathTree(root, path, RootPermission.DELETE);
        trashService.delete(root, path, recursive);
        auditService.record("FILE_DELETE", root, path, null, AuditService.SUCCESS, "recursive=" + recursive);
        return ResponseEntity.noContent().build();
    }

    /**
     * 重命名文件/目录（仅修改同一目录下的名称）；
     */
    @PostMapping("/files/rename")
    public FileBrowserService.FileEntry rename(@RequestBody RenameRequest request) {
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        permissionService.requirePathTree(request.root(), request.path(), RootPermission.WRITE);
        String renamedParent = parentPath(request.path());
        String renamedPath = renamedParent.isEmpty() ? request.newName() : renamedParent + "/" + request.newName();
        permissionService.requirePath(request.root(), renamedPath, RootPermission.WRITE);
        FileBrowserService.FileEntry renamed = fileOperationService.rename(request.root(), request.path(),
                request.newName());
        auditService.record("FILE_RENAME", request.root(), request.path(), request.newName(),
                AuditService.SUCCESS, null);
        return renamed;
    }

    /**
     * 批量移动文件/目录到目标共享目录下的指定目录（目标目录必须已存在）。
     * 源共享目录需要 WRITE + DELETE 权限，目标共享目录需要 WRITE 权限。
     */
    @PostMapping("/files/move")
    public FileOperationService.OperationResult move(@RequestBody FileItemsRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new InvalidDownloadRequestException("items 不能为空");
        }
        requireTransferPermissions(false, request.items(), request.targetRoot(), request.targetPath());
        FileOperationService.OperationResult result = fileOperationService.move(
                request.items(), request.targetRoot(), request.targetPath());
        recordTransferred("FILE_MOVE", result, request.targetRoot(), request.targetPath());
        return result;
    }

    /**
     * 批量复制文件/目录到目标共享目录下的指定目录；源共享目录需要 READ，目标共享目录需要 WRITE。
     */
    @PostMapping("/files/copy")
    public FileOperationService.OperationResult copy(@RequestBody FileItemsRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new InvalidDownloadRequestException("items 不能为空");
        }
        requireTransferPermissions(true, request.items(), request.targetRoot(), request.targetPath());
        FileOperationService.OperationResult result = fileOperationService.copy(
                request.items(), request.targetRoot(), request.targetPath());
        recordTransferred("FILE_COPY", result, request.targetRoot(), request.targetPath());
        return result;
    }

    /**
     * 启动后台移动任务（立即返回任务快照，客户端轮询进度、支持取消）；权限与旧同步接口一致。
     */
    @PostMapping("/files/move/tasks")
    public FileOperationService.TransferTaskView startMoveTask(@RequestBody FileItemsRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new InvalidDownloadRequestException("items 不能为空");
        }
        requireTransferPermissions(false, request.items(), request.targetRoot(), request.targetPath());
        AuditService.DeferredAudit audit = auditService.defer();
        return fileOperationService.startTransfer(false, request.items(), request.targetRoot(), request.targetPath(),
                result -> recordTransferred(audit, "FILE_MOVE", result, request.targetRoot(), request.targetPath()));
    }

    /**
     * 启动后台复制任务（立即返回任务快照，客户端轮询进度、支持取消）；权限与旧同步接口一致。
     */
    @PostMapping("/files/copy/tasks")
    public FileOperationService.TransferTaskView startCopyTask(@RequestBody FileItemsRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new InvalidDownloadRequestException("items 不能为空");
        }
        requireTransferPermissions(true, request.items(), request.targetRoot(), request.targetPath());
        AuditService.DeferredAudit audit = auditService.defer();
        return fileOperationService.startTransfer(true, request.items(), request.targetRoot(), request.targetPath(),
                result -> recordTransferred(audit, "FILE_COPY", result, request.targetRoot(), request.targetPath()));
    }

    /**
     * 查询后台移动/复制任务进度与结果；需与起始请求相同的路径权限。
     */
    @GetMapping("/files/transfer/tasks/{taskId}")
    public FileOperationService.TransferTaskView transferTask(@PathVariable String taskId) {
        FileOperationService.TransferTaskView view = fileOperationService.getTransferTask(taskId);
        if (view == null) {
            throw new DownloadLinkNotFoundException("传输任务不存在或已过期");
        }
        FileOperationService.TransferTaskAccess access = fileOperationService.getTransferTaskAccess(taskId);
        if (access == null) {
            throw new DownloadLinkNotFoundException("传输任务不存在或已过期");
        }
        requireTransferPermissions(access.copy(), access.items(), access.targetRoot(), access.targetPath());
        return view;
    }

    /**
     * 请求取消后台移动/复制任务（当前项清理暂存，已完成项保留）；需与起始请求相同的路径权限。
     */
    @PostMapping("/files/transfer/tasks/{taskId}/cancel")
    public FileOperationService.TransferTaskView cancelTransferTask(@PathVariable String taskId) {
        FileOperationService.TransferTaskView view = fileOperationService.cancelTransferTask(taskId);
        if (view == null) {
            throw new DownloadLinkNotFoundException("传输任务不存在或已过期");
        }
        FileOperationService.TransferTaskAccess access = fileOperationService.getTransferTaskAccess(taskId);
        if (access == null) {
            throw new DownloadLinkNotFoundException("传输任务不存在或已过期");
        }
        requireTransferPermissions(access.copy(), access.items(), access.targetRoot(), access.targetPath());
        return view;
    }

    private void requireTransferPermissions(boolean copy, List<FileOperationService.Item> items,
                                            String targetRoot, String targetPath) {
        permissionService.requirePath(targetRoot, targetPath, RootPermission.WRITE);
        for (FileOperationService.Item item : items) {
            if (item == null || item.root() == null || item.root().isBlank()) {
                throw new InvalidDownloadRequestException("每个操作项都需要 root 与 path");
            }
            if (copy) {
                permissionService.requirePathTree(item.root(), item.path(), RootPermission.READ);
            } else {
                permissionService.requirePathTree(item.root(), item.path(), RootPermission.WRITE);
                permissionService.requirePathTree(item.root(), item.path(), RootPermission.DELETE);
            }
            permissionService.requirePath(targetRoot,
                    joinPath(targetPath, item.path()), RootPermission.WRITE);
        }
    }

    /**
     * 解压压缩包到同目录下的同名子文件夹（已存在时自动追加序号），保留原压缩包。
     * 压缩包需要 READ 权限，所在目录需要 WRITE 权限；rar/7z/加密包依赖服务端 7-Zip。
     */
    @PostMapping("/files/extract")
    public ArchiveExtractService.ExtractResult extract(@RequestBody ExtractRequest request) {
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        permissionService.requirePath(request.root(), request.path(), RootPermission.READ);
        permissionService.requirePath(request.root(), parentPath(request.path()), RootPermission.WRITE);
        ArchiveExtractService.ExtractResult result = archiveExtractService.extract(
                request.root(), request.path(), request.password());
        auditService.record("FILE_EXTRACT", request.root(), request.path(), result.targetPath(),
                AuditService.SUCCESS, "files=" + result.fileCount() + ",engine=" + result.engine());
        return result;
    }

    /**
     * 启动后台解压任务（立即返回任务快照，客户端轮询进度与结果）。
     */
    @PostMapping("/files/extract/tasks")
    public ArchiveExtractService.ExtractTaskView startExtractTask(@RequestBody ExtractRequest request) {
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        permissionService.requirePath(request.root(), request.path(), RootPermission.READ);
        permissionService.requirePath(request.root(), parentPath(request.path()), RootPermission.WRITE);
        AuditService.DeferredAudit audit = auditService.defer();
        return archiveExtractService.startTask(request.root(), request.path(), request.password(),
                result -> audit.record("FILE_EXTRACT", request.root(), request.path(), result.targetPath(),
                        AuditService.SUCCESS, "files=" + result.fileCount() + ",engine=" + result.engine()),
                error -> audit.record("FILE_EXTRACT", request.root(), request.path(), "",
                        AuditService.FAILURE, "error=" + error));
    }

    /**
     * 查询后台解压任务进度/结果；需与起始请求相同的 READ/WRITE 权限。
     */
    @GetMapping("/files/extract/tasks/{taskId}")
    public ArchiveExtractService.ExtractTaskView extractTask(@PathVariable String taskId) {
        ArchiveExtractService.ExtractTaskView view = archiveExtractService.getTaskView(taskId);
        if (view == null) {
            throw new DownloadLinkNotFoundException("解压任务不存在或已过期");
        }
        permissionService.requirePath(view.root(), view.sourcePath(), RootPermission.READ);
        permissionService.requirePath(view.root(), parentPath(view.sourcePath()), RootPermission.WRITE);
        return view;
    }

    /**
     * 请求取消后台解压任务（终止 7-Zip 进程并清理临时目录）；需与起始请求相同的 READ/WRITE 权限。
     * 返回取消请求发出后的任务快照，客户端可继续轮询直至状态变为 CANCELLED。
     */
    @PostMapping("/files/extract/tasks/{taskId}/cancel")
    public ArchiveExtractService.ExtractTaskView cancelExtractTask(@PathVariable String taskId) {
        ArchiveExtractService.ExtractTaskView view = archiveExtractService.cancelTask(taskId);
        if (view == null) {
            throw new DownloadLinkNotFoundException("解压任务不存在或已过期");
        }
        permissionService.requirePath(view.root(), view.sourcePath(), RootPermission.READ);
        permissionService.requirePath(view.root(), parentPath(view.sourcePath()), RootPermission.WRITE);
        return view;
    }

    /**
     * 多选批量下载：把选中的文件/目录流式打包为 ZIP（不落临时文件），单个文件也打包在内。
     */
    @PostMapping("/files/archive")
    public void archive(@RequestBody ArchiveRequest request, HttpServletResponse response) throws IOException {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new InvalidDownloadRequestException("items 不能为空");
        }
        for (ArchiveService.Item item : request.items()) {
            if (item == null || item.root() == null || item.root().isBlank()) {
                throw new InvalidDownloadRequestException("每个打包项都需要 root 与 path");
            }
            permissionService.requirePathTree(item.root(), item.path(), RootPermission.READ);
        }
        List<ArchiveService.Entry> entries = archiveService.plan(request.items(), null);
        String fileName = archiveService.archiveName();
        auditService.record("FILE_ARCHIVE", null, null, fileName, AuditService.SUCCESS,
                "items=" + request.items().size());
        response.setStatus(HttpStatus.OK.value());
        response.setContentType("application/zip");
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(fileName, StandardCharsets.UTF_8).build().toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("X-Content-Type-Options", "nosniff");
        archiveService.write(entries, response.getOutputStream());
    }

    /**
     * 多选批量删除：逐项返回成功/失败结果；参数非法或任一共享目录缺少 DELETE 权限时整体返回 4xx 且不删除任何条目。
     * recursive=true 时对目录递归删除，且先删除更深层路径，避免同时选中文件夹与其子项时出现误报失败。
     */
    @PostMapping("/files/batch-delete")
    public BatchDeleteResponse batchDelete(@RequestBody BatchDeleteRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new InvalidDownloadRequestException("items 不能为空");
        }
        if (request.items().size() > MAX_BATCH_DELETE) {
            throw new InvalidDownloadRequestException("单次批量删除最多 " + MAX_BATCH_DELETE + " 项");
        }
        // 先统一校验参数与权限，避免删除部分条目后才发现越权
        Map<String, BatchDeleteRequest.Item> uniqueItems = new LinkedHashMap<>();
        for (BatchDeleteRequest.Item item : request.items()) {
            if (item == null || item.root() == null || item.root().isBlank()
                    || item.path() == null || item.path().isBlank()) {
                throw new InvalidDownloadRequestException("每个删除项都需要 root 与 path");
            }
            permissionService.requirePathTree(item.root(), item.path(), RootPermission.DELETE);
            String root = item.root().trim();
            String path = item.path().trim();
            uniqueItems.putIfAbsent(root + "\u0000" + path, new BatchDeleteRequest.Item(root, path));
        }
        List<BatchDeleteRequest.Item> ordered = new ArrayList<>(uniqueItems.values());
        if (request.recursiveEnabled()) {
            ordered.sort(Comparator.comparingInt((BatchDeleteRequest.Item item) -> pathDepth(item.path())).reversed());
        }
        List<BatchDeleteResponse.DeletedItem> deleted = new ArrayList<>();
        List<BatchDeleteResponse.FailedItem> failed = new ArrayList<>();
        for (BatchDeleteRequest.Item item : ordered) {
            try {
                trashService.delete(item.root(), item.path(), request.recursiveEnabled());
                deleted.add(new BatchDeleteResponse.DeletedItem(item.root(), item.path()));
            } catch (RuntimeException e) {
                failed.add(new BatchDeleteResponse.FailedItem(item.root(), item.path(), errorCode(e), errorMessage(e)));
            }
        }
        for (BatchDeleteResponse.DeletedItem item : deleted) {
            auditService.record("FILE_DELETE", item.root(), item.path(), null, AuditService.SUCCESS,
                    request.recursiveEnabled() ? "批量删除 recursive=true" : "批量删除");
        }
        for (BatchDeleteResponse.FailedItem item : failed) {
            auditService.record("FILE_DELETE", item.root(), item.path(), null, AuditService.FAILURE,
                    item.code() + ": " + item.message());
        }
        return new BatchDeleteResponse(deleted, failed);
    }

    private void recordTransferred(String action, FileOperationService.OperationResult result,
                                   String targetRoot, String targetPath) {
        recordTransferred(auditService::record, action, result, targetRoot, targetPath);
    }

    private void recordTransferred(AuditService.DeferredAudit audit, String action,
                                   FileOperationService.OperationResult result,
                                   String targetRoot, String targetPath) {
        String target = targetRoot + (targetPath == null || targetPath.isBlank() ? "" : "/" + targetPath);
        for (FileOperationService.CompletedItem item : result.completed()) {
            audit.record(action, item.root(), item.path(), target, AuditService.SUCCESS, null);
        }
        for (FileOperationService.FailedItem item : result.failed()) {
            audit.record(action, item.root(), item.path(), target, AuditService.FAILURE,
                    item.code() + ": " + item.message());
        }
    }

    private static int pathDepth(String path) {
        int depth = 0;
        for (int i = 0; i < path.length(); i++) {
            if (path.charAt(i) == '/') {
                depth++;
            }
        }
        return depth;
    }

    private static String errorCode(RuntimeException e) {
        if (e instanceof ConflictException) {
            return "CONFLICT";
        }
        if (e instanceof DownloadLinkNotFoundException) {
            return "NOT_FOUND";
        }
        if (e instanceof InvalidDownloadRequestException) {
            return "BAD_REQUEST";
        }
        if (e instanceof ForbiddenException) {
            return "FORBIDDEN";
        }
        return "OPERATION_FAILED";
    }

    private static String errorMessage(RuntimeException e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? "删除失败" : message;
    }

    @RequestMapping(path = "/files/download", method = RequestMethod.HEAD)
    public ResponseEntity<Void> head(@RequestParam String root, @RequestParam String path) {
        return buildHeadResponse(root, path, true);
    }

    @GetMapping("/files/download")
    public void download(
            @RequestParam String root,
            @RequestParam String path,
            @RequestHeader(value = "Range", required = false) String rangeHeader,
            @RequestHeader(value = "If-Range", required = false) String ifRangeHeader,
            HttpServletResponse response) throws IOException {
        streamFile(root, path, rangeHeader, ifRangeHeader, response, true);
    }

    /**
     * 媒体内联访问接口：用于 Android 客户端/播放器/图片查看器，返回 inline Content-Disposition 并允许私有缓存。
     */
    @RequestMapping(path = "/files/content", method = RequestMethod.HEAD)
    public ResponseEntity<Void> headContent(@RequestParam String root, @RequestParam String path) {
        return buildHeadResponse(root, path, false);
    }

    @GetMapping("/files/content")
    public void content(
            @RequestParam String root,
            @RequestParam String path,
            @RequestHeader(value = "Range", required = false) String rangeHeader,
            @RequestHeader(value = "If-Range", required = false) String ifRangeHeader,
            HttpServletResponse response) throws IOException {
        streamFile(root, path, rangeHeader, ifRangeHeader, response, false);
    }

    private ResponseEntity<Void> buildHeadResponse(String root, String path, boolean download) {
        permissionService.requirePath(root, path, RootPermission.READ);
        RootPathRegistry.ResolvedFile file = rootPathRegistry.resolve(root, path);
        try {
            HttpHeaders headers = buildBaseHeaders(file, download);
            headers.setContentLength(Files.size(file.realPath()));
            return ResponseEntity.ok().headers(headers).build();
        } catch (IOException e) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
    }

    private void streamFile(String root, String path, String rangeHeader, String ifRangeHeader,
                            HttpServletResponse response, boolean download) throws IOException {
        permissionService.requirePath(root, path, RootPermission.READ);
        RootPathRegistry.ResolvedFile file = rootPathRegistry.resolve(root, path);
        long totalSize;
        Instant lastModified;
        try {
            totalSize = Files.size(file.realPath());
            lastModified = Files.getLastModifiedTime(file.realPath()).toInstant();
        } catch (IOException e) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
        HttpHeaders headers = buildBaseHeaders(file, totalSize, lastModified, download);
        ResolvedRange range = resolveRange(rangeHeader, ifRangeHeader, totalSize, lastModified, headers);
        if (range.kind() == RangeKind.UNSATISFIABLE) {
            headers.set("Content-Range", "bytes */" + totalSize);
            response.setStatus(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE.value());
            applyHeaders(response, headers);
            response.setContentLengthLong(0);
            return;
        }
        if (range.kind() == RangeKind.FULL) {
            writeFile(response, headers, HttpStatus.OK, totalSize, file.realPath(), 0L, totalSize);
            return;
        }
        long length = range.end() - range.start() + 1;
        headers.set("Content-Range", "bytes " + range.start() + "-" + range.end() + "/" + totalSize);
        writeFile(response, headers, HttpStatus.PARTIAL_CONTENT, length, file.realPath(), range.start(), length);
    }

    /**
     * 缩略图接口：图片按比例缩放为 JPEG 并持久化到磁盘与 SQLite 元数据（按原图大小/修改时间复用）；
     * 视频封面同样持久化到磁盘与 SQLite 元数据（支持 H.264 的常见容器）；
     * 不支持的图片格式或无法解码的图片回退原图（不超过 50MB），视频无法抽帧时返回 400 由客户端展示占位图标。
     * 开启 file-hub.thumbnail.folder.enabled 后也支持传入文件夹路径，返回文件夹内第一张图片的缩略图。
     */
    @GetMapping("/files/thumbnail")
    public ResponseEntity<byte[]> thumbnail(
            @RequestParam String root,
            @RequestParam String path,
            @RequestParam(required = false, defaultValue = "320") int size,
            @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) throws IOException {
        String rootName = root == null ? "" : root.trim();
        if (!StringUtils.hasText(rootName) || !StringUtils.hasText(path)) {
            throw new InvalidDownloadRequestException("root 和 path 不能为空");
        }
        permissionService.requirePath(rootName, path, RootPermission.READ);
        Path rootPath = rootPathRegistry.rootPath(rootName);
        Path realPath = rootPathRegistry.resolveExisting(rootName, path);
        int target = Math.max(64, Math.min(size, 1024));

        if (Files.isDirectory(realPath)) {
            return folderThumbnail(rootName, rootPath, realPath, target, ifNoneMatch);
        }
        if (!Files.isRegularFile(realPath)) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
        String relativePath = rootPathRegistry.relativePath(rootPath, realPath);
        return fileThumbnail(rootName, relativePath, realPath, target, ifNoneMatch);
    }

    private ResponseEntity<byte[]> folderThumbnail(String rootName, Path rootPath, Path folderPath, int target,
                                                   String ifNoneMatch) throws IOException {
        if (!folderThumbnailService.isEnabled()) {
            throw new DownloadLinkNotFoundException("未开启文件夹缩略图");
        }
        Path cover = folderThumbnailService.findCoverImage(rootPath, folderPath)
                .orElseThrow(() -> new DownloadLinkNotFoundException("文件夹内没有可用图片"));
        try {
            // 文件夹封面直接复用封面图片自身的持久化缩略图，避免同一张图片重复生成
            String coverRelativePath = rootPathRegistry.relativePath(rootPath, cover);
            return imageThumbnail(rootName, coverRelativePath, cover, target, ifNoneMatch);
        } catch (NoSuchFileException e) {
            folderThumbnailService.invalidate(folderPath);
            throw new DownloadLinkNotFoundException("文件夹内没有可用图片");
        }
    }

    private ResponseEntity<byte[]> fileThumbnail(String rootName, String relativePath, Path realPath, int target,
                                                 String ifNoneMatch) throws IOException {
        long fileSize = Files.size(realPath);
        Instant lastModified = Files.getLastModifiedTime(realPath).toInstant();
        String fileName = realPath.getFileName().toString();

        if (videoThumbnailService.isVideoFileName(fileName)) {
            VideoThumbnailService.ThumbnailResult result =
                    videoThumbnailService.getOrGenerate(rootName, relativePath, realPath, target);
            String cacheKey = "video|" + rootName + "|" + relativePath + "|"
                    + fileSize + "|" + lastModified.toEpochMilli() + "|" + target
                    + "|" + result.generatedAt();
            return jpegResponse(result.bytes(), cacheKey, ifNoneMatch);
        }
        return imageThumbnail(rootName, relativePath, realPath, target, ifNoneMatch);
    }

    private ResponseEntity<byte[]> imageThumbnail(String rootName, String relativePath, Path realPath, int target,
                                                  String ifNoneMatch) throws IOException {
        long fileSize = Files.size(realPath);
        Instant lastModified = Files.getLastModifiedTime(realPath).toInstant();
        String fileName = realPath.getFileName().toString();

        long fallbackMaxBytes = imageThumbnailService.getFallbackMaxBytes();
        if (!ImageThumbnailService.isSupportedImageFileName(fileName)) {
            if (fileSize > fallbackMaxBytes) {
                throw new InvalidDownloadRequestException(
                        "不支持为该格式生成缩略图: " + extensionOf(fileName));
            }
            return originalFileResponse(realPath, fileName, fileSize);
        }

        ImageThumbnailService.ThumbnailLookup lookup =
                imageThumbnailService.requestThumbnail(rootName, relativePath, realPath, target);
        if (lookup.ready()) {
            ImageThumbnailService.ThumbnailResult result = lookup.result();
            String cacheKey = "image|" + rootName + "|" + relativePath + "|"
                    + fileSize + "|" + lastModified.toEpochMilli() + "|" + target
                    + "|" + result.generatedAt();
            return jpegResponse(result.bytes(), cacheKey, ifNoneMatch);
        }
        if (lookup.status() == ImageThumbnailService.LookupStatus.PENDING) {
            // 后台仍在解码大图：快速返回 503 + Retry-After，避免请求线程被长时间占用/客户端超时卡死
            return pendingThumbnailResponse();
        }
        if (fileSize > fallbackMaxBytes) {
            throw new InvalidDownloadRequestException("图片过大，无法生成缩略图");
        }
        return originalFileResponse(realPath, fileName, fileSize);
    }

    private static ResponseEntity<byte[]> pendingThumbnailResponse() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .cacheControl(CacheControl.noStore())
                .header("Retry-After", "1")
                .header("X-Thumbnail-Status", "pending")
                .build();
    }

    /**
     * 大图预览接口：供图片查看器/轮播加载屏幕级大图 JPEG 变体（默认长边 2560、质量 0.85），
     * 避免客户端直接下载并完整解码 20~40MB 的原图。变体按原图大小/修改时间持久化缓存，
     * 首次请求时后台降采样生成：等待超时返回 503 + Retry-After（X-Preview-Status: pending）由客户端重试；
     * 预览功能关闭、格式不支持或图片无法解码时返回 400，由客户端回退加载原图。
     */
    @GetMapping("/files/preview")
    public ResponseEntity<byte[]> preview(
            @RequestParam String root,
            @RequestParam String path,
            @RequestParam(required = false, defaultValue = "2560") int size,
            @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) throws IOException {
        String rootName = root == null ? "" : root.trim();
        if (!StringUtils.hasText(rootName) || !StringUtils.hasText(path)) {
            throw new InvalidDownloadRequestException("root 和 path 不能为空");
        }
        if (!imageThumbnailService.isPreviewEnabled()) {
            throw new InvalidDownloadRequestException("未开启大图预览");
        }
        permissionService.requirePath(rootName, path, RootPermission.READ);
        Path rootPath = rootPathRegistry.rootPath(rootName);
        Path realPath = rootPathRegistry.resolveExisting(rootName, path);
        if (!Files.isRegularFile(realPath)) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
        String fileName = realPath.getFileName().toString();
        if (!ImageThumbnailService.isSupportedImageFileName(fileName)) {
            throw new InvalidDownloadRequestException("不支持生成预览图: " + extensionOf(fileName));
        }
        String relativePath = rootPathRegistry.relativePath(rootPath, realPath);
        long fileSize = Files.size(realPath);
        Instant lastModified = Files.getLastModifiedTime(realPath).toInstant();
        ImageThumbnailService.ThumbnailLookup lookup =
                imageThumbnailService.requestPreview(rootName, relativePath, realPath, size);
        if (lookup.ready()) {
            ImageThumbnailService.ThumbnailResult result = lookup.result();
            String cacheKey = "preview|" + rootName + "|" + relativePath + "|" + fileSize + "|"
                    + lastModified.toEpochMilli() + "|" + size + "|" + result.generatedAt();
            return jpegResponse(result.bytes(), cacheKey, ifNoneMatch);
        }
        if (lookup.status() == ImageThumbnailService.LookupStatus.PENDING) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .cacheControl(CacheControl.noStore())
                    .header("Retry-After", "1")
                    .header("X-Preview-Status", "pending")
                    .build();
        }
        throw new InvalidDownloadRequestException("无法生成预览图");
    }

    private static ResponseEntity<byte[]> originalFileResponse(Path realPath, String fileName, long fileSize)
            throws IOException {
        return ResponseEntity.ok()
                .contentType(MediaTypeFactory.getMediaType(fileName).orElse(DEFAULT_MEDIA_TYPE))
                .contentLength(fileSize)
                .header("Cache-Control", "private, max-age=300")
                .body(Files.readAllBytes(realPath));
    }

    /**
     * 查询视频封面当前元数据（状态、尺寸、抽帧时间、是否手动指定时间）；未生成过返回 status=MISSING。
     */
    @GetMapping("/files/thumbnail/meta")
    public ThumbnailInfoResponse thumbnailMeta(
            @RequestParam String root,
            @RequestParam String path) {
        permissionService.requirePath(root, path, RootPermission.READ);
        RootPathRegistry.ResolvedFile file = resolveVideoFile(root, path);
        return toThumbnailInfoResponse(
                videoThumbnailService.getInfo(root.trim(), file.relativePath()));
    }

    /**
     * 重新抽取视频封面。timeSeconds 为空时恢复系统自动选帧；指定非负秒数则按该时间点抽帧并持久化。
     * 指定时间抽帧失败时不会覆盖已有可用封面。
     */
    @PostMapping("/files/thumbnail/refresh")
    public ThumbnailInfoResponse refreshThumbnail(@RequestBody RefreshThumbnailRequest request) throws IOException {
        if (request == null || !StringUtils.hasText(request.root()) || !StringUtils.hasText(request.path())) {
            throw new InvalidDownloadRequestException("root 和 path 不能为空");
        }
        permissionService.requirePath(request.root(), request.path(), RootPermission.WRITE);
        RootPathRegistry.ResolvedFile file = resolveVideoFile(request.root(), request.path());
        VideoThumbnailService.ThumbnailInfo info = videoThumbnailService.refresh(
                request.root().trim(), file.relativePath(), file.realPath(), request.timeSeconds());
        return toThumbnailInfoResponse(info);
    }

    private RootPathRegistry.ResolvedFile resolveVideoFile(String root, String path) {
        if (!StringUtils.hasText(root) || !StringUtils.hasText(path)) {
            throw new InvalidDownloadRequestException("root 和 path 不能为空");
        }
        RootPathRegistry.ResolvedFile file = rootPathRegistry.resolve(root.trim(), path);
        if (!Files.isRegularFile(file.realPath())) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
        if (!videoThumbnailService.isVideoFileName(file.fileName())) {
            throw new InvalidDownloadRequestException("仅视频文件支持调整封面");
        }
        return file;
    }

    private static ThumbnailInfoResponse toThumbnailInfoResponse(VideoThumbnailService.ThumbnailInfo info) {
        Double frameTimeSeconds = info.frameTimeMs() == null ? null : info.frameTimeMs() / 1000.0;
        return new ThumbnailInfoResponse(info.status(), info.width(), info.height(),
                frameTimeSeconds, info.customTime(), info.generatedAt());
    }

    private ResponseEntity<byte[]> jpegResponse(byte[] bytes, String cacheKey, String ifNoneMatch) {
        String etag = "\"" + Integer.toHexString(cacheKey.hashCode()) + "\"";
        HttpHeaders headers = new HttpHeaders();
        headers.setETag(etag);
        headers.setCacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePrivate());
        headers.set("X-Content-Type-Options", "nosniff");
        if (etagMatches(ifNoneMatch, etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).headers(headers).build();
        }
        headers.setContentType(IMAGE_JPEG);
        headers.setContentLength(bytes.length);
        return ResponseEntity.ok().headers(headers).body(bytes);
    }

    private static boolean etagMatches(String ifNoneMatch, String etag) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
            return false;
        }
        String value = ifNoneMatch.trim();
        if ("*".equals(value)) {
            return true;
        }
        for (String candidate : value.split(",")) {
            String trimmed = candidate.trim();
            if (trimmed.startsWith("W/")) {
                trimmed = trimmed.substring(2).trim();
            }
            if (etag.equals(trimmed)) {
                return true;
            }
        }
        return false;
    }

    private static String extensionOf(String fileName) {
        int index = fileName.lastIndexOf('.');
        return index < 0 ? "" : fileName.substring(index + 1).toLowerCase(java.util.Locale.ROOT);
    }

    private void writeFile(HttpServletResponse response, HttpHeaders headers, HttpStatus status,
                           long contentLength, Path path, long start, long length) throws IOException {
        response.setStatus(status.value());
        applyHeaders(response, headers);
        response.setContentLengthLong(contentLength);
        streamer.write(path, start, length, response.getOutputStream());
    }

    private static void applyHeaders(HttpServletResponse response, HttpHeaders headers) {
        headers.forEach((name, values) -> {
            if (values == null || values.isEmpty()) {
                return;
            }
            response.setHeader(name, values.get(0));
            for (int i = 1; i < values.size(); i++) {
                response.addHeader(name, values.get(i));
            }
        });
    }

    private HttpHeaders buildBaseHeaders(RootPathRegistry.ResolvedFile file, boolean download) throws IOException {
        long size = Files.size(file.realPath());
        Instant lastModified = Files.getLastModifiedTime(file.realPath()).toInstant();
        return buildBaseHeaders(file, size, lastModified, download);
    }

    private HttpHeaders buildBaseHeaders(RootPathRegistry.ResolvedFile file, long size, Instant lastModified) {
        return buildBaseHeaders(file, size, lastModified, true);
    }

    private HttpHeaders buildBaseHeaders(RootPathRegistry.ResolvedFile file, long size, Instant lastModified,
                                         boolean download) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Accept-Ranges", "bytes");
        headers.setContentType(MediaTypeFactory.getMediaType(file.fileName()).orElse(DEFAULT_MEDIA_TYPE));
        ContentDisposition.Builder disposition = download ? ContentDisposition.attachment() : ContentDisposition.inline();
        headers.setContentDisposition(disposition
                .filename(file.fileName(), StandardCharsets.UTF_8)
                .build());
        String etag = "\"" + Long.toHexString(size) + "-" + Long.toHexString(lastModified.toEpochMilli()) + "\"";
        headers.setETag(etag);
        headers.setLastModified(lastModified.toEpochMilli());
        headers.setCacheControl(download ? CacheControl.noStore() : CacheControl.noCache().cachePrivate());
        headers.set("X-Content-Type-Options", "nosniff");
        return headers;
    }

    private static ResolvedRange resolveRange(String rangeHeader, String ifRangeHeader, long totalSize,
                                              Instant lastModified, HttpHeaders headers) {
        if (!StringUtils.hasText(rangeHeader)) {
            return ResolvedRange.full();
        }
        if (!isIfRangeSatisfied(ifRangeHeader, headers.getETag(), lastModified.toEpochMilli())) {
            return ResolvedRange.full();
        }
        List<HttpRange> ranges;
        try {
            ranges = HttpRange.parseRanges(rangeHeader);
        } catch (IllegalArgumentException e) {
            return ResolvedRange.full();
        }
        if (ranges.size() != 1) {
            return ResolvedRange.full();
        }
        long start;
        long end;
        try {
            HttpRange range = ranges.get(0);
            start = range.getRangeStart(totalSize);
            end = range.getRangeEnd(totalSize);
        } catch (IllegalArgumentException e) {
            return ResolvedRange.full();
        }
        if (start >= totalSize || end < start) {
            return ResolvedRange.unsatisfiable();
        }
        if (end >= totalSize) {
            end = totalSize - 1;
        }
        return ResolvedRange.partial(start, end);
    }

    private static boolean isIfRangeSatisfied(String ifRangeHeader, String etag, long lastModifiedMillis) {
        if (!StringUtils.hasText(ifRangeHeader)) {
            return true;
        }
        String candidate = ifRangeHeader.trim();
        if (etag != null && etag.equals(candidate)) {
            return true;
        }
        try {
            Instant ifRangeInstant = ZonedDateTime.parse(candidate, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return ifRangeInstant.toEpochMilli() / 1000 == lastModifiedMillis / 1000;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private enum RangeKind {
        FULL, PARTIAL, UNSATISFIABLE
    }

    private record ResolvedRange(RangeKind kind, long start, long end) {
        static ResolvedRange full() {
            return new ResolvedRange(RangeKind.FULL, 0, -1);
        }

        static ResolvedRange unsatisfiable() {
            return new ResolvedRange(RangeKind.UNSATISFIABLE, 0, -1);
        }

        static ResolvedRange partial(long start, long end) {
            return new ResolvedRange(RangeKind.PARTIAL, start, end);
        }
    }

    public record DirectoryRequest(String root, String path) {
    }

    public record RenameRequest(String root, String path, String newName) {
    }

    public record FileItemsRequest(List<FileOperationService.Item> items, String targetRoot, String targetPath) {
    }

    public record ArchiveRequest(List<ArchiveService.Item> items) {
    }

    public record ExtractRequest(String root, String path, String password) {
    }

    private static String parentPath(String path) {
        String normalized = cn.com.zhangfuxing.filehub.auth.AuthUser.normalizePath(path);
        int slash = normalized.lastIndexOf('/');
        return slash < 0 ? "" : normalized.substring(0, slash);
    }

    private static String joinPath(String dir, String path) {
        String name = cn.com.zhangfuxing.filehub.auth.AuthUser.normalizePath(path);
        int slash = name.lastIndexOf('/');
        String leaf = slash < 0 ? name : name.substring(slash + 1);
        String normalizedDir = cn.com.zhangfuxing.filehub.auth.AuthUser.normalizePath(dir);
        return normalizedDir.isEmpty() ? leaf : normalizedDir + "/" + leaf;
    }
}