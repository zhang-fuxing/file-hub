package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import cn.com.zhangfuxing.filehub.auth.AuthUser;
import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.exception.ForbiddenException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.service.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final FileHubProperties properties;
    private final AuditService auditService;

    public AuthController(AuthService authService, FileHubProperties properties, AuditService auditService) {
        this.authService = authService;
        this.properties = properties;
        this.auditService = auditService;
    }

    @GetMapping("/status")
    public AuthService.AuthStatus status(HttpServletRequest request) {
        return authService.status(request);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthService.LoginResult> login(@RequestBody(required = false) LoginRequest request,
                                                         HttpServletRequest servletRequest,
                                                         HttpServletResponse servletResponse) {
        if (!authService.isEnabled()) {
            throw new ForbiddenException("认证功能未开启");
        }
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        AuthService.LoginResult result;
        try {
            result = authService.login(request.username(), request.password());
        } catch (RuntimeException e) {
            auditService.recordAs(request.username(), null, "LOGIN", null, null, null,
                    AuditService.FAILURE, e.getMessage());
            throw e;
        }
        auditService.recordAs(result.user().username(), result.user().role(), "LOGIN", null, null, null,
                AuditService.SUCCESS, "密码登录");
        writeSessionCookie(servletRequest, servletResponse, result.token(),
                properties.getAuth().getSessionTtl().toSeconds());
        return ResponseEntity.ok(result);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        AuthUser current = null;
        if (authService.isEnabled()) {
            try {
                current = authService.currentUser();
            } catch (RuntimeException ignored) {
                // 会话已失效时仍允许退出
            }
        }
        authService.logout(request);
        writeSessionCookie(request, response, "", 0);
        if (current != null) {
            auditService.recordAs(current.username(), current.role(), "LOGOUT", null, null, null,
                    AuditService.SUCCESS, null);
        }
        return ResponseEntity.status(HttpStatus.NO_CONTENT).build();
    }

    @GetMapping("/me")
    public AuthService.UserView me() {
        if (!authService.isEnabled()) {
            throw new ForbiddenException("认证功能未开启");
        }
        return authService.currentUserView();
    }

    @PostMapping("/change-password")
    public ResponseEntity<Void> changePassword(@RequestBody(required = false) ChangePasswordRequest request) {
        if (!authService.isEnabled()) {
            throw new ForbiddenException("认证功能未开启");
        }
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        AuthUser user = authService.currentUser();
        authService.changePassword(user.id(), request.currentPassword(), request.newPassword());
        auditService.record("PASSWORD_CHANGE", null, null, user.username(), AuditService.SUCCESS, null);
        return ResponseEntity.noContent().build();
    }

    // ---------- 登录密钥（ECDSA P-256）管理 ----------

    @GetMapping("/keys")
    public List<AuthService.KeyView> listKeys() {
        requireAuthEnabled();
        return authService.listKeys(authService.currentUser().id());
    }

    @PostMapping("/keys")
    public ResponseEntity<AuthService.KeyView> registerKey(@RequestBody(required = false) RegisterKeyRequest request) {
        requireAuthEnabled();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        AuthService.KeyView created = authService.registerKey(
                authService.currentUser().id(), request.name(), request.publicKey());
        auditService.record("KEY_REGISTER", null, null, created.name(), AuditService.SUCCESS,
                "fingerprint=" + created.fingerprint());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @DeleteMapping("/keys/{id}")
    public ResponseEntity<Void> deleteKey(@PathVariable long id) {
        requireAuthEnabled();
        authService.deleteKey(authService.currentUser().id(), id);
        auditService.record("KEY_DELETE", null, null, "key#" + id, AuditService.SUCCESS, null);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/keys/challenge")
    public AuthService.KeyChallengeView keyChallenge(@RequestBody(required = false) KeyChallengeRequest request) {
        requireAuthEnabled();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        return authService.createKeyChallenge(request.username(), request.keyId());
    }

    @PostMapping("/keys/login")
    public ResponseEntity<AuthService.LoginResult> keyLogin(@RequestBody(required = false) KeyLoginRequest request,
                                                            HttpServletRequest servletRequest,
                                                            HttpServletResponse servletResponse) {
        requireAuthEnabled();
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        AuthService.LoginResult result;
        try {
            result = authService.loginWithKey(
                    request.username(), request.keyId(), request.challengeId(), request.signature());
        } catch (RuntimeException e) {
            auditService.recordAs(request.username(), null, "KEY_LOGIN", null, null,
                    "key#" + request.keyId(), AuditService.FAILURE, e.getMessage());
            throw e;
        }
        auditService.recordAs(result.user().username(), result.user().role(), "KEY_LOGIN", null, null,
                "key#" + request.keyId(), AuditService.SUCCESS, "密钥登录");
        writeSessionCookie(servletRequest, servletResponse, result.token(),
                properties.getAuth().getSessionTtl().toSeconds());
        return ResponseEntity.ok(result);
    }

    private void requireAuthEnabled() {
        if (!authService.isEnabled()) {
            throw new ForbiddenException("认证功能未开启");
        }
    }

    private static void writeSessionCookie(HttpServletRequest request, HttpServletResponse response,
                                           String value, long maxAgeSeconds) {
        String cookiePath = StringUtils.hasText(request.getContextPath()) ? request.getContextPath() : "/";
        ResponseCookie cookie = ResponseCookie.from(AuthService.COOKIE_NAME, value)
                .httpOnly(true)
                .sameSite("Lax")
                .path(cookiePath)
                .maxAge(maxAgeSeconds)
                .secure(request.isSecure())
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public record LoginRequest(String username, String password) {
    }

    public record ChangePasswordRequest(String currentPassword, String newPassword) {
    }

    public record RegisterKeyRequest(String name, String publicKey) {
    }

    public record KeyChallengeRequest(String username, Long keyId) {
    }

    public record KeyLoginRequest(String username, Long keyId, String challengeId, String signature) {
    }
}