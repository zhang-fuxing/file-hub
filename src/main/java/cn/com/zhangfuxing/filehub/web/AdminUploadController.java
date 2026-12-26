package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.auth.RootPermission;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.service.AuditService;
import cn.com.zhangfuxing.filehub.service.UploadService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.InputStream;

/**
 * 分片断点上传接口：初始化会话、查询进度、上传分片、完成与取消。
 */
@RestController
@RequestMapping("/api/admin/uploads")
public class AdminUploadController {

    private final UploadService uploadService;
    private final PermissionService permissionService;
    private final AuditService auditService;

    public AdminUploadController(UploadService uploadService, PermissionService permissionService,
                                 AuditService auditService) {
        this.uploadService = uploadService;
        this.permissionService = permissionService;
        this.auditService = auditService;
    }

    @PostMapping
    public ResponseEntity<UploadService.UploadSessionInfo> init(@RequestBody(required = false) InitUploadRequest request) {
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        permissionService.requirePath(request.root(), request.targetPath(), RootPermission.WRITE);
        permissionService.requirePath(request.root(),
                joinPath(request.targetPath(), request.fileName()), RootPermission.WRITE);
        UploadService.UploadSessionInfo info = uploadService.init(
                request.root(), request.targetPath(), request.fileName(), request.size(), request.overwrite());
        return ResponseEntity.status(HttpStatus.CREATED).body(info);
    }

    @GetMapping("/{uploadId}")
    public UploadService.UploadSessionInfo get(@PathVariable String uploadId) {
        UploadService.UploadSessionInfo info = uploadService.getSession(uploadId);
        requireSessionWrite(info);
        return info;
    }

    @PutMapping("/{uploadId}/parts/{partNumber}")
    public UploadService.UploadPartResult uploadPart(@PathVariable String uploadId,
                                                     @PathVariable int partNumber,
                                                     HttpServletRequest request) {
        requireUploadWrite(uploadId);
        try (InputStream inputStream = request.getInputStream()) {
            return uploadService.writePart(uploadId, partNumber, inputStream);
        } catch (IOException e) {
            throw new IllegalStateException("读取上传分片失败: " + e.getMessage(), e);
        }
    }

    @PostMapping("/{uploadId}/complete")
    public UploadService.UploadedFileInfo complete(@PathVariable String uploadId) {
        requireUploadWrite(uploadId);
        UploadService.UploadedFileInfo info = uploadService.complete(uploadId);
        auditService.record("FILE_UPLOAD", info.root(), info.path(), info.fileName(),
                AuditService.SUCCESS, "size=" + info.size());
        return info;
    }

    @DeleteMapping("/{uploadId}")
    public ResponseEntity<Void> cancel(@PathVariable String uploadId) {
        requireUploadWrite(uploadId);
        uploadService.cancel(uploadId);
        return ResponseEntity.noContent().build();
    }

    private void requireUploadWrite(String uploadId) {
        UploadService.UploadSessionInfo info = uploadService.getSession(uploadId);
        requireSessionWrite(info);
    }

    private void requireSessionWrite(UploadService.UploadSessionInfo info) {
        permissionService.requirePath(info.root(), info.targetPath(), RootPermission.WRITE);
        permissionService.requirePath(info.root(), joinPath(info.targetPath(), info.fileName()),
                RootPermission.WRITE);
    }

    private static String joinPath(String dir, String fileName) {
        String normalizedDir = dir == null ? "" : dir.trim().replace('\\', '/');
        while (normalizedDir.startsWith("/")) {
            normalizedDir = normalizedDir.substring(1);
        }
        while (normalizedDir.endsWith("/")) {
            normalizedDir = normalizedDir.substring(0, normalizedDir.length() - 1);
        }
        String name = fileName == null ? "" : fileName.trim();
        return normalizedDir.isEmpty() ? name : normalizedDir + "/" + name;
    }

    public record InitUploadRequest(String root, String targetPath, String fileName, Long size, Boolean overwrite) {
    }
}