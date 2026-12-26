package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import cn.com.zhangfuxing.filehub.auth.AuthUser;
import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.service.AuditService;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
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

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final AuthService authService;
    private final PermissionService permissionService;
    private final AuditService auditService;

    public AdminUserController(AuthService authService, PermissionService permissionService,
                               AuditService auditService) {
        this.authService = authService;
        this.permissionService = permissionService;
        this.auditService = auditService;
    }

    private String usernameOf(long id) {
        return authService.findUserView(id).map(AuthService.UserView::username).orElse("user#" + id);
    }

    @GetMapping
    public List<AuthService.UserView> list() {
        permissionService.requireAuthEnabledAdmin();
        return authService.listUsers();
    }

    @PostMapping
    public ResponseEntity<AuthService.UserView> create(@RequestBody(required = false) CreateUserRequest request) {
        permissionService.requireAuthEnabledAdmin();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        AuthService.UserView created = authService.createUser(request.username(), request.displayName(),
                request.password(), request.role(), request.enabled(), request.permissions(),
                request.pathPermissions());
        auditService.record("USER_CREATE", null, null, created.username(), AuditService.SUCCESS,
                "role=" + created.role() + ", enabled=" + created.enabled());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    public AuthService.UserView update(@PathVariable long id, @RequestBody(required = false) UpdateUserRequest request) {
        permissionService.requireAuthEnabledAdmin();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        AuthUser actor = authService.currentUser();
        AuthService.UserView updated = authService.updateUser(actor.id(), id, request.displayName(),
                request.role(), request.enabled());
        auditService.record("USER_UPDATE", null, null, updated.username(), AuditService.SUCCESS,
                "displayName=" + updated.displayName() + ", role=" + updated.role()
                        + ", enabled=" + updated.enabled());
        return updated;
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        permissionService.requireAuthEnabledAdmin();
        AuthUser actor = authService.currentUser();
        String username = usernameOf(id);
        authService.deleteUser(actor.id(), id);
        auditService.record("USER_DELETE", null, null, username, AuditService.SUCCESS, null);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/reset-password")
    public ResponseEntity<Void> resetPassword(@PathVariable long id,
                                              @RequestBody(required = false) ResetPasswordRequest request) {
        permissionService.requireAuthEnabledAdmin();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        String username = usernameOf(id);
        authService.resetPassword(id, request.password());
        auditService.record("USER_RESET_PASSWORD", null, null, username, AuditService.SUCCESS, null);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/keys")
    public ResponseEntity<Void> clearKeys(@PathVariable long id) {
        permissionService.requireAuthEnabledAdmin();
        String username = usernameOf(id);
        int removed = authService.clearUserKeys(id);
        auditService.record("USER_CLEAR_KEYS", null, null, username, AuditService.SUCCESS,
                "removed=" + removed);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/permissions")
    public AuthService.UserView updatePermissions(@PathVariable long id,
                                                  @RequestBody(required = false) PermissionsRequest request) {
        permissionService.requireAuthEnabledAdmin();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        AuthService.UserView updated = authService.setPermissions(id, request.permissions(),
                request.pathPermissions());
        auditService.record("PERMISSION_UPDATE", null, null, updated.username(), AuditService.SUCCESS,
                String.valueOf(request.permissions()));
        return updated;
    }

    public record CreateUserRequest(String username, String displayName, String password, String role,
                                    Boolean enabled, Map<String, List<String>> permissions,
                                    List<AuthService.PathPermissionInput> pathPermissions) {
    }

    public record UpdateUserRequest(String displayName, String role, Boolean enabled) {
    }

    public record ResetPasswordRequest(String password) {
    }

    public record PermissionsRequest(Map<String, List<String>> permissions,
                                     List<AuthService.PathPermissionInput> pathPermissions) {
    }
}