package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.service.AppUpdateService;
import cn.com.zhangfuxing.filehub.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 客户端更新：
 * - 公开接口（无需登录，AuthFilter 放行）：GET /api/app-updates/{platform} 查询最新版本，
 *   GET /api/app-updates/{platform}/download 下载更新包；
 * - 管理接口：GET/PUT/DELETE /api/admin/app-updates...（需管理员），上传更新包（原始请求体）并维护元数据。
 * 资源与元数据保存在 file-hub.updates.directory（默认 ./metadata/updates）。
 */
@RestController
public class AppUpdateController {

    private final AppUpdateService appUpdateService;
    private final PermissionService permissionService;
    private final AuditService auditService;

    public AppUpdateController(AppUpdateService appUpdateService, PermissionService permissionService,
                               AuditService auditService) {
        this.appUpdateService = appUpdateService;
        this.permissionService = permissionService;
        this.auditService = auditService;
    }

    @GetMapping("/api/app-updates/{platform}")
    public AppUpdateService.AppUpdateView latest(@PathVariable String platform) {
        return appUpdateService.latest(platform)
                .orElseThrow(() -> new DownloadLinkNotFoundException("该平台暂无可用更新"));
    }

    @GetMapping("/api/app-updates/{platform}/download")
    public void download(@PathVariable String platform, HttpServletResponse response) throws IOException {
        AppUpdateService.Artifact artifact = appUpdateService.openArtifact(platform);
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(MediaType.APPLICATION_OCTET_STREAM_VALUE);
        response.setContentLengthLong(artifact.size());
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                ContentDisposition.attachment().filename(artifact.fileName(), StandardCharsets.UTF_8).build().toString());
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
        response.setHeader("X-Content-Type-Options", "nosniff");
        AppUpdateService.copyArtifact(artifact.path(), response.getOutputStream());
    }

    @GetMapping("/api/admin/app-updates")
    public List<AppUpdateService.AppUpdateView> adminList() {
        permissionService.requireAdmin();
        return appUpdateService.list();
    }

    /**
     * 上传更新包（原始请求体，非 multipart），同时写入元数据；versionName/fileName 必填，versionCode 默认 0。
     */
    @PutMapping("/api/admin/app-updates/{platform}")
    public AppUpdateService.AppUpdateView upload(@PathVariable String platform,
                                                 @RequestParam String versionName,
                                                 @RequestParam(required = false) Integer versionCode,
                                                 @RequestParam(required = false, defaultValue = "") String notes,
                                                 @RequestParam String fileName,
                                                 HttpServletRequest request) throws IOException {
        permissionService.requireAdmin();
        AppUpdateService.AppUpdateView view = appUpdateService.publish(platform, versionName,
                versionCode == null ? 0 : versionCode, notes, fileName, request.getInputStream());
        auditService.record("APP_UPDATE_PUBLISH", platform, null, fileName, AuditService.SUCCESS,
                "version=" + view.versionName() + " (" + view.versionCode() + ")");
        return view;
    }

    /**
     * 仅更新版本元数据（不重新上传文件）。
     */
    @PutMapping("/api/admin/app-updates/{platform}/meta")
    public AppUpdateService.AppUpdateView saveMeta(@PathVariable String platform, @RequestBody MetaRequest request) {
        permissionService.requireAdmin();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        AppUpdateService.AppUpdateView view = appUpdateService.saveMeta(platform, request.versionName(),
                request.versionCode() == null ? 0 : request.versionCode(), request.notes());
        auditService.record("APP_UPDATE_META", platform, null, null, AuditService.SUCCESS,
                "version=" + view.versionName() + " (" + view.versionCode() + ")");
        return view;
    }

    @DeleteMapping("/api/admin/app-updates/{platform}")
    public ResponseEntity<Void> delete(@PathVariable String platform) {
        permissionService.requireAdmin();
        appUpdateService.delete(platform);
        auditService.record("APP_UPDATE_DELETE", platform, null, null, AuditService.SUCCESS, null);
        return ResponseEntity.noContent().build();
    }

    public record MetaRequest(String versionName, Integer versionCode, String notes) {
    }
}
