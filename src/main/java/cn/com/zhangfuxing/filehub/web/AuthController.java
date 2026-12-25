package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import cn.com.zhangfuxing.filehub.auth.AuthUser;
import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.exception.ForbiddenException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final FileHubProperties properties;

    public AuthController(AuthService authService, FileHubProperties properties) {
        this.authService = authService;
        this.properties = properties;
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
        AuthService.LoginResult result = authService.login(request.username(), request.password());
        writeSessionCookie(servletRequest, servletResponse, result.token(),
                properties.getAuth().getSessionTtl().toSeconds());
        return ResponseEntity.ok(result);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        authService.logout(request);
        writeSessionCookie(request, response, "", 0);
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
        return ResponseEntity.noContent().build();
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
}