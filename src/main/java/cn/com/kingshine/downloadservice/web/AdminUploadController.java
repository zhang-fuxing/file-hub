package cn.com.kingshine.downloadservice.web;

import cn.com.kingshine.downloadservice.exception.InvalidDownloadRequestException;
import cn.com.kingshine.downloadservice.service.UploadService;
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

    public AdminUploadController(UploadService uploadService) {
        this.uploadService = uploadService;
    }

    @PostMapping
    public ResponseEntity<UploadService.UploadSessionInfo> init(@RequestBody(required = false) InitUploadRequest request) {
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        UploadService.UploadSessionInfo info = uploadService.init(
                request.root(), request.targetPath(), request.fileName(), request.size(), request.overwrite());
        return ResponseEntity.status(HttpStatus.CREATED).body(info);
    }

    @GetMapping("/{uploadId}")
    public UploadService.UploadSessionInfo get(@PathVariable String uploadId) {
        return uploadService.getSession(uploadId);
    }

    @PutMapping("/{uploadId}/parts/{partNumber}")
    public UploadService.UploadPartResult uploadPart(@PathVariable String uploadId,
                                                     @PathVariable int partNumber,
                                                     HttpServletRequest request) {
        try (InputStream inputStream = request.getInputStream()) {
            return uploadService.writePart(uploadId, partNumber, inputStream);
        } catch (IOException e) {
            throw new IllegalStateException("读取上传分片失败: " + e.getMessage(), e);
        }
    }

    @PostMapping("/{uploadId}/complete")
    public UploadService.UploadedFileInfo complete(@PathVariable String uploadId) {
        return uploadService.complete(uploadId);
    }

    @DeleteMapping("/{uploadId}")
    public ResponseEntity<Void> cancel(@PathVariable String uploadId) {
        uploadService.cancel(uploadId);
        return ResponseEntity.noContent().build();
    }

    public record InitUploadRequest(String root, String targetPath, String fileName, Long size, Boolean overwrite) {
    }
}