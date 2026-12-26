package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.auth.RootPermission;
import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.domain.DownloadLink;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.service.AuditService;
import cn.com.zhangfuxing.filehub.service.DownloadLinkService;
import cn.com.zhangfuxing.filehub.store.DownloadLinkStore;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 分享链接管理：列出当前用户有 READ 权限的共享目录内的下载短链，创建与撤销。
 * 基于短链登记接口与 /d/{code} 能力，支持有效期（ttlSeconds，受 file-hub.expire.max-ttl 限制）。
 */
@RestController
@RequestMapping("/api/admin/shares")
public class ShareController {

    private final DownloadLinkService downloadLinkService;
    private final DownloadLinkStore downloadLinkStore;
    private final RootPathRegistry rootPathRegistry;
    private final FileHubProperties properties;
    private final PermissionService permissionService;
    private final AuditService auditService;

    public ShareController(DownloadLinkService downloadLinkService,
                           DownloadLinkStore downloadLinkStore,
                           RootPathRegistry rootPathRegistry,
                           FileHubProperties properties,
                           PermissionService permissionService,
                           AuditService auditService) {
        this.downloadLinkService = downloadLinkService;
        this.downloadLinkStore = downloadLinkStore;
        this.rootPathRegistry = rootPathRegistry;
        this.properties = properties;
        this.permissionService = permissionService;
        this.auditService = auditService;
    }

    @GetMapping
    public List<ShareView> list() {
        Set<String> allowedRoots = permissionService.rootsWithPermission(RootPermission.READ);
        List<ShareView> views = new ArrayList<>();
        for (DownloadLink link : downloadLinkStore.findAll()) {
            if (allowedRoots != null && !allowedRoots.contains(link.root())) {
                continue;
            }
            if (permissionService.isAuthEnabled()
                    && !permissionService.hasPathPermission(link.root(), link.relativePath(), RootPermission.READ)) {
                continue;
            }
            views.add(toView(link));
        }
        return views;
    }

    @PostMapping
    public ResponseEntity<ShareView> create(@RequestBody ShareRequest request) {
        if (request == null || request.root() == null || request.root().isBlank()
                || request.path() == null || request.path().isBlank()) {
            throw new InvalidDownloadRequestException("root 与 path 不能为空");
        }
        String rootName = request.root().trim();
        permissionService.requirePath(rootName, request.path(), RootPermission.READ);
        Path target = rootPathRegistry.resolveExisting(rootName, request.path());
        if (Files.isDirectory(target)) {
            throw new InvalidDownloadRequestException("仅支持分享文件；目录可使用批量下载打包");
        }
        RegisterLinkRequest register = new RegisterLinkRequest(rootName, request.path(), null, null,
                request.ttlSeconds(), request.password());
        DownloadLink link = downloadLinkService.register(register);
        auditService.record("SHARE_CREATE", rootName, request.path(), link.code(), AuditService.SUCCESS,
                "expireAt=" + link.expireAt() + ",password=" + (link.passwordProtected() ? "yes" : "no"));
        return ResponseEntity.status(HttpStatus.CREATED).body(toView(link));
    }

    @DeleteMapping("/{code}")
    public ResponseEntity<Void> revoke(@PathVariable String code) {
        DownloadLink link = downloadLinkStore.find(code)
                .orElseThrow(() -> new DownloadLinkNotFoundException("分享链接不存在或已过期"));
        permissionService.requirePath(link.root(), link.relativePath(), RootPermission.READ);
        downloadLinkStore.delete(code);
        auditService.record("SHARE_REVOKE", link.root(), link.relativePath(), code, AuditService.SUCCESS, null);
        return ResponseEntity.noContent().build();
    }

    private ShareView toView(DownloadLink link) {
        boolean expired = link.expireAt() == null || !link.expireAt().isAfter(Instant.now());
        return new ShareView(link.code(), buildDownloadUrl(link.code()), link.root(), link.relativePath(),
                link.fileName(), link.fileSize(), link.createdAt(), link.expireAt(), expired, link.passwordProtected());
    }

    private String buildDownloadUrl(String code) {
        String baseUrl = properties.getBaseUrl() == null ? "" : properties.getBaseUrl().trim();
        if (!baseUrl.isEmpty()) {
            while (baseUrl.endsWith("/")) {
                baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
            }
            return baseUrl + "/d/" + code;
        }
        return ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/d/{code}")
                .buildAndExpand(code)
                .toUriString();
    }

    public record ShareRequest(String root, String path, Long ttlSeconds, String password) {
    }

    public record ShareView(String code, String url, String root, String path, String fileName, long size,
                            Instant createdAt, Instant expireAt, boolean expired, boolean passwordProtected) {
    }
}
