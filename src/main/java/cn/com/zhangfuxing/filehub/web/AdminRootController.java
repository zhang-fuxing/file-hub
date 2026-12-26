package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import cn.com.zhangfuxing.filehub.auth.AuthUser;
import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.auth.RootPermission;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.service.AuditService;
import cn.com.zhangfuxing.filehub.service.RootManagementService;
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

import java.util.ArrayList;
import java.util.List;

/**
 * 共享目录管理接口：列出静态/动态目录，动态目录支持新增、修改、删除。
 */
@RestController
@RequestMapping("/api/admin/roots")
public class AdminRootController {

    private final RootPathRegistry rootPathRegistry;
    private final RootManagementService rootManagementService;
    private final AuthService authService;
    private final PermissionService permissionService;
    private final AuditService auditService;

    public AdminRootController(RootPathRegistry rootPathRegistry,
                               RootManagementService rootManagementService,
                               AuthService authService,
                               PermissionService permissionService,
                               AuditService auditService) {
        this.rootPathRegistry = rootPathRegistry;
        this.rootManagementService = rootManagementService;
        this.authService = authService;
        this.permissionService = permissionService;
        this.auditService = auditService;
    }

    @GetMapping
    public List<RootView> roots() {
        if (!authService.isEnabled()) {
            return rootPathRegistry.rootInfos().stream().map(RootView::fromFull).toList();
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return rootPathRegistry.rootInfos().stream().map(RootView::fromFull).toList();
        }
        List<RootView> views = new ArrayList<>();
        for (RootPathRegistry.RootInfo info : rootPathRegistry.rootInfos()) {
            int mask = user.rootPermissions().getOrDefault(info.name(), 0);
            int displayMask = mask;
            if (!RootPermission.READ.granted(mask)) {
                // 仅通过子目录规则获得 READ 权限时，仍允许在根列表中看到目录并使用筛选后的浏览
                boolean subRead = user.pathPermissions().getOrDefault(info.name(), java.util.Map.of())
                        .values().stream().anyMatch(m -> m != null && RootPermission.READ.granted(m));
                if (!subRead) {
                    continue;
                }
                displayMask = mask | RootPermission.READ.mask();
            }
            // 普通用户不暴露服务器真实路径，且不能管理共享目录
            views.add(new RootView(info.name(), "", info.source(), false, info.missingPolicy(),
                    RootPermission.names(displayMask)));
        }
        return views;
    }

    @GetMapping("/options")
    public RootManagementService.RootOptions options() {
        permissionService.requireAdmin();
        return rootManagementService.options();
    }

    @PostMapping
    public ResponseEntity<RootManagementService.RootChangeResult> add(
            @RequestBody(required = false) CreateRootRequest request) {
        permissionService.requireAdmin();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        RootManagementService.RootChangeResult result =
                rootManagementService.add(request.name(), request.path(), request.missingPolicy());
        auditService.record("ROOT_CREATE", request.name(), request.path(), null, AuditService.SUCCESS,
                "missingPolicy=" + request.missingPolicy());
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @PutMapping("/{name}")
    public RootManagementService.RootChangeResult update(@PathVariable String name,
                                                         @RequestBody(required = false) UpdateRootRequest request) {
        permissionService.requireAdmin();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        RootManagementService.RootChangeResult result =
                rootManagementService.update(name, request.path(), request.missingPolicy());
        auditService.record("ROOT_UPDATE", name, request.path(), null, AuditService.SUCCESS,
                "missingPolicy=" + request.missingPolicy());
        return result;
    }

    @DeleteMapping("/{name}")
    public RootManagementService.RootChangeResult delete(@PathVariable String name) {
        permissionService.requireAdmin();
        RootManagementService.RootChangeResult result = rootManagementService.delete(name);
        auditService.record("ROOT_DELETE", name, null, null, AuditService.SUCCESS, null);
        return result;
    }

    public record RootView(String name, String path, String source, boolean editable, String missingPolicy,
                           List<String> permissions) {
        static RootView fromFull(RootPathRegistry.RootInfo info) {
            return new RootView(info.name(), info.path(), info.source(), info.editable(), info.missingPolicy(),
                    RootPermission.names(RootPermission.allMask()));
        }
    }

    public record CreateRootRequest(String name, String path, String missingPolicy) {
    }

    public record UpdateRootRequest(String path, String missingPolicy) {
    }
}