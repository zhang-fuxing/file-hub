package cn.com.kingshine.downloadservice;

import cn.com.kingshine.downloadservice.support.TestClockConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证单端口反向代理场景：base-url 留空时，注册接口返回的短链依据 X-Forwarded-* 生成。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "download.api-token=test-token",
        "download.base-url=",
        "download.expire.default-ttl=2h",
        "download.expire.max-ttl=6h",
        "download.cleanup.enabled=false"
})
@Import(TestClockConfig.class)
class ForwardedUrlApiTest {

    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT = WORK.resolve("proxyRoot");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Pattern CODE_PATTERN = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");

    @LocalServerPort
    private int port;

    static {
        try {
            Files.createDirectories(ROOT);
            Files.writeString(ROOT.resolve("proxy.txt"), "proxy-test", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("download.store.type", () -> "sqlite");
        registry.add("download.store.sqlite.path", () -> WORK.resolve("db/download.db").toString());
        registry.add("download.roots[0].name", () -> "proxyRoot");
        registry.add("download.roots[0].path", () -> ROOT.toString());
    }

    @Test
    void buildsExternalUrlFromForwardedHeadersWhenBaseUrlIsBlank() throws Exception {
        HttpResponse<String> response = register(
                "{\"path\":\"proxy.txt\"}",
                "X-API-Key", "test-token",
                "X-Forwarded-Proto", "https",
                "X-Forwarded-Host", "files.example.com:8443",
                "X-Forwarded-Prefix", "/download");

        assertThat(response.statusCode()).isEqualTo(201);
        String code = extractCode(response.body());
        assertThat(response.body())
                .contains("\"url\":\"https://files.example.com:8443/download/d/" + code + "\"");
    }

    @Test
    void fallsBackToRequestHostWhenNoForwardedHeaders() throws Exception {
        HttpResponse<String> response = register("{\"path\":\"proxy.txt\"}", "X-API-Key", "test-token");

        assertThat(response.statusCode()).isEqualTo(201);
        String code = extractCode(response.body());
        assertThat(response.body())
                .contains("\"url\":\"http://127.0.0.1:" + port + "/d/" + code + "\"");
    }

    private HttpResponse<String> register(String json, String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/download-links"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        for (int i = 0; i + 1 < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String extractCode(String body) {
        Matcher matcher = CODE_PATTERN.matcher(body);
        assertThat(matcher.find()).as("响应中应包含 code: %s", body).isTrue();
        return matcher.group(1);
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("download-service-proxy-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}