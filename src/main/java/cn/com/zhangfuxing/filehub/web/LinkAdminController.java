package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import cn.com.zhangfuxing.filehub.auth.AuthUser;
import cn.com.zhangfuxing.filehub.auth.RootPermission;
import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.domain.DownloadLink;
import cn.com.zhangfuxing.filehub.exception.ForbiddenException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.exception.UnauthorizedException;
import cn.com.zhangfuxing.filehub.service.DownloadLinkService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@RestController
@RequestMapping("/api/download-links")
public class LinkAdminController {

    private static final String API_KEY_HEADER = "X-API-Key";

    private final DownloadLinkService service;
    private final FileHubProperties properties;
    private final AuthService authService;
    private final RootPathRegistry rootPathRegistry;

    public LinkAdminController(DownloadLinkService service, FileHubProperties properties,
                               AuthService authService, RootPathRegistry rootPathRegistry) {
        this.service = service;
        this.properties = properties;
        this.authService = authService;
        this.rootPathRegistry = rootPathRegistry;
    }

    @PostMapping
    public ResponseEntity<RegisterLinkResponse> register(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey,
            @RequestBody(required = false) RegisterLinkRequest request,
            HttpServletRequest servletRequest) {
        authenticate(apiKey, request, servletRequest);
        DownloadLink link = service.register(request);
        String url = buildDownloadUrl(link.code());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new RegisterLinkResponse(link.code(), url, link.expireAt()));
    }

    private void authenticate(String apiKey, RegisterLinkRequest request, HttpServletRequest servletRequest) {
        if (!authService.isEnabled()) {
            // 关闭认证时保持原有行为：只接受配置的 API Key
            authenticateApiKey(apiKey, true);
            return;
        }
        if (isValidApiKey(apiKey)) {
            // 配置的 API Key 视为可信上游服务，保持原有登记能力
            return;
        }
        AuthUser user = authService.optionalUser(servletRequest)
                .orElseThrow(() -> new UnauthorizedException("需要登录或提供有效的 API Key"));
        if (user.isAdmin()) {
            return;
        }
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        String rootName = request.root() == null ? "" : request.root().trim();
        if (rootName.isEmpty()) {
            rootName = rootPathRegistry.defaultRootName();
            if (rootName == null) {
                if (rootPathRegistry.isEmpty()) {
                    throw new InvalidDownloadRequestException("当前没有可用的共享目录");
                }
                throw new InvalidDownloadRequestException("存在多个共享目录时必须指定 root");
            }
        }
        if (!user.hasPermission(rootName, RootPermission.READ)) {
            throw new ForbiddenException("没有该共享目录的读取权限");
        }
    }

    private void authenticateApiKey(String apiKey, boolean reportMissingConfig) {
        String expected = properties.getApiToken();
        if (!StringUtils.hasText(expected)) {
            throw new UnauthorizedException("注册接口未配置 api-token");
        }
        if (apiKey == null || !MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), apiKey.getBytes(StandardCharsets.UTF_8))) {
            throw new UnauthorizedException("API Key 无效");
        }
    }

    private boolean isValidApiKey(String apiKey) {
        String expected = properties.getApiToken();
        if (!StringUtils.hasText(expected) || apiKey == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), apiKey.getBytes(StandardCharsets.UTF_8));
    }

    private String buildDownloadUrl(String code) {
        String baseUrl = properties.getBaseUrl() == null ? "" : properties.getBaseUrl().trim();
        if (!baseUrl.isEmpty()) {
            while (baseUrl.endsWith("/")) {
                baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
            }
            return baseUrl + "/d/" + code;
        }
        // 未显式配置 base-url 时，根据当前请求（经 server.forward-headers-strategy 处理后
        // 的 scheme/host/port/contextPath）生成对外可访问的完整短链
        return ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/d/{code}")
                .buildAndExpand(code)
                .toUriString();
    }
}