package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import cn.com.zhangfuxing.filehub.auth.AuthUser;
import cn.com.zhangfuxing.filehub.auth.PermissionService;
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

    public AdminUserController(AuthService authService, PermissionService permissionService) {
        this.authService = authService;
        this.permissionService = permissionService;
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
                request.password(), request.role(), request.enabled(), request.permissions());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    public AuthService.UserView update(@PathVariable long id, @RequestBody(required = false) UpdateUserRequest request) {
        permissionService.requireAuthEnabledAdmin();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        AuthUser actor = authService.currentUser();
        return authService.updateUser(actor.id(), id, request.displayName(), request.role(), request.enabled());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        permissionService.requireAuthEnabledAdmin();
        AuthUser actor = authService.currentUser();
        authService.deleteUser(actor.id(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/reset-password")
    public ResponseEntity<Void> resetPassword(@PathVariable long id,
                                              @RequestBody(required = false) ResetPasswordRequest request) {
        permissionService.requireAuthEnabledAdmin();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        authService.resetPassword(id, request.password());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}/keys")
    public ResponseEntity<Void> clearKeys(@PathVariable long id) {
        permissionService.requireAuthEnabledAdmin();
        authService.clearUserKeys(id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/{id}/permissions")
    public AuthService.UserView updatePermissions(@PathVariable long id,
                                                  @RequestBody(required = false) PermissionsRequest request) {
        permissionService.requireAuthEnabledAdmin();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        return authService.setPermissions(id, request.permissions());
    }

    public record CreateUserRequest(String username, String displayName, String password, String role,
                                    Boolean enabled, Map<String, List<String>> permissions) {
    }

    public record UpdateUserRequest(String displayName, String role, Boolean enabled) {
    }

    public record ResetPasswordRequest(String password) {
    }

    public record PermissionsRequest(Map<String, List<String>> permissions) {
    }
}