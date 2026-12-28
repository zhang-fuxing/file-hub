package cn.com.zhangfuxing.filehub.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;

/**
 * 仅在 file-hub.auth.enabled=true 时注册。关闭认证时不会加载该过滤器，现有接口行为完全不变。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@ConditionalOnProperty(prefix = "file-hub.auth", name = "enabled", havingValue = "true")
public class AuthFilter extends OncePerRequestFilter {

    public static final String USER_ATTRIBUTE = AuthFilter.class.getName() + ".user";

    private final AuthService authService;

    public AuthFilter(AuthService authService) {
        this.authService = authService;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = relativePath(request);
        if (path.equals("/") || path.equals("/admin") || path.startsWith("/admin/")
                || path.equals("/favicon.ico") || path.equals("/error")) {
            return true;
        }
        if (path.equals("/api/auth/status") || path.equals("/api/auth/login")
                || path.equals("/api/auth/keys/challenge") || path.equals("/api/auth/keys/login")) {
            return true;
        }
        // 服务端版本信息为公开只读接口，不含业务数据
        if (path.equals("/api/server-info")) {
            return true;
        }
        // 客户端更新查询与更新包下载为公开只读接口，不含业务数据
        if (path.startsWith("/api/app-updates/")) {
            return true;
        }
        // 短链下载按能力型链接免登录；登记接口由 LinkAdminController 自己校验 API Key 或登录用户权限
        if (path.startsWith("/d/") || path.equals("/api/download-links") || path.startsWith("/api/download-links/")) {
            return true;
        }
        // 密码保护分享的解锁接口：校验提取密码后签发限时令牌，无需登录
        if (path.startsWith("/api/shares/") && path.endsWith("/unlock")) {
            return true;
        }
        return false;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Optional<AuthUser> user = authService.resolveUser(request);
        if (user.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            boolean hasToken = authService.extractToken(request) != null;
            String message = hasToken ? "登录已失效，请重新登录" : "请先登录";
            String body = "{\"code\":\"UNAUTHORIZED\",\"message\":\"" + message
                    + "\",\"timestamp\":\"" + Instant.now() + "\"}";
            response.getWriter().write(body);
            return;
        }
        request.setAttribute(USER_ATTRIBUTE, user.get());
        filterChain.doFilter(request, response);
    }

    private static String relativePath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }
}