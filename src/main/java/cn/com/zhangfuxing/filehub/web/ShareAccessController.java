package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.domain.DownloadLink;
import cn.com.zhangfuxing.filehub.service.AuditService;
import cn.com.zhangfuxing.filehub.service.DownloadLinkService;
import cn.com.zhangfuxing.filehub.service.SharePasswordService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;

/**
 * 分享链接公开访问接口（免登录）：校验提取密码并签发限时访问令牌。
 * 令牌同时写入 HttpOnly Cookie（路径限定到 /d/{code}），浏览器随后访问 /d/{code} 自动携带；
 * 客户端也可直接在下载请求中携带 token 参数或 X-Share-Token 请求头。
 */
@RestController
@RequestMapping("/api/shares")
public class ShareAccessController {

    private final DownloadLinkService downloadLinkService;
    private final SharePasswordService sharePasswordService;
    private final AuditService auditService;

    public ShareAccessController(DownloadLinkService downloadLinkService,
                                 SharePasswordService sharePasswordService,
                                 AuditService auditService) {
        this.downloadLinkService = downloadLinkService;
        this.sharePasswordService = sharePasswordService;
        this.auditService = auditService;
    }

    @PostMapping("/{code}/unlock")
    public ResponseEntity<?> unlock(@PathVariable String code,
                                    @RequestBody(required = false) UnlockRequest request,
                                    HttpServletRequest httpRequest,
                                    HttpServletResponse httpResponse) {
        DownloadLink link = downloadLinkService.findActive(code);
        if (!link.passwordProtected()) {
            // 未设置密码的分享无需解锁，直接返回成功（不签发令牌，下载入口不校验）
            return ResponseEntity.ok(new UnlockResponse(null, link.expireAt()));
        }
        String clientIp = SharePasswordService.resolveClientIp(httpRequest);
        if (sharePasswordService.isLocked(code, clientIp)) {
            auditService.record("SHARE_UNLOCK", link.root(), link.relativePath(), code,
                    AuditService.DENIED, "password=locked");
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ApiError("TOO_MANY_ATTEMPTS", "提取密码错误次数过多，请稍后再试", Instant.now()));
        }
        String password = request == null ? null : request.password();
        if (!sharePasswordService.verifyPassword(link, password)) {
            sharePasswordService.recordFailure(code, clientIp);
            auditService.record("SHARE_UNLOCK", link.root(), link.relativePath(), code,
                    AuditService.DENIED, "password=invalid");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new ApiError("SHARE_PASSWORD_INVALID", "提取密码错误", Instant.now()));
        }
        sharePasswordService.clearFailures(code, clientIp);
        SharePasswordService.IssuedToken issued = sharePasswordService.issueToken(link);
        ResponseCookie cookie = ResponseCookie.from(SharePasswordService.COOKIE_PREFIX + link.code(), issued.token())
                .path(cookiePath(httpRequest, link.code()))
                .httpOnly(true)
                .sameSite("Lax")
                .secure(httpRequest.isSecure())
                .maxAge(Duration.ofSeconds(issued.maxAgeSeconds()))
                .build();
        httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        auditService.record("SHARE_UNLOCK", link.root(), link.relativePath(), code,
                AuditService.SUCCESS, null);
        return ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(new UnlockResponse(issued.token(), issued.expiresAt()));
    }

    private static String cookiePath(HttpServletRequest request, String code) {
        String contextPath = request.getContextPath() == null ? "" : request.getContextPath();
        return contextPath + "/d/" + code;
    }

    public record UnlockRequest(String password) {
    }

    public record UnlockResponse(String token, Instant expiresAt) {
    }
}
