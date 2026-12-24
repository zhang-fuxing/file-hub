package cn.com.kingshine.downloadservice.web;

import cn.com.kingshine.downloadservice.config.DownloadProperties;
import cn.com.kingshine.downloadservice.domain.DownloadLink;
import cn.com.kingshine.downloadservice.exception.InvalidDownloadRequestException;
import cn.com.kingshine.downloadservice.exception.UnauthorizedException;
import cn.com.kingshine.downloadservice.service.DownloadLinkService;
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

    private final DownloadProperties properties;

    public LinkAdminController(DownloadLinkService service, DownloadProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @PostMapping
    public ResponseEntity<RegisterLinkResponse> register(
            @RequestHeader(value = API_KEY_HEADER, required = false) String apiKey,
            @RequestBody(required = false) RegisterLinkRequest request) {
        authenticate(apiKey);
        DownloadLink link = service.register(request);
        String url = buildDownloadUrl(link.code());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new RegisterLinkResponse(link.code(), url, link.expireAt()));
    }

    private void authenticate(String apiKey) {
        String expected = properties.getApiToken();
        if (!StringUtils.hasText(expected)) {
            throw new UnauthorizedException("注册接口未配置 api-token");
        }
        if (apiKey == null || !MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8), apiKey.getBytes(StandardCharsets.UTF_8))) {
            throw new UnauthorizedException("API Key 无效");
        }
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