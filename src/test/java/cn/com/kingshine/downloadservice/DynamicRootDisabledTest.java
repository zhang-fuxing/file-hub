package cn.com.kingshine.downloadservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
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

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "download.store.type=h2",
        "download.cleanup.enabled=false",
        "download.dynamic-roots.enabled=false"
})
class DynamicRootDisabledTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path STATIC_ROOT = WORK.resolve("static-root");
    private static final Path CONFIG_FILE = WORK.resolve("config/disabled-dynamic.yml").toAbsolutePath().normalize();
    private static final String UNREAD_CONFIG = "roots: [this is not valid yaml";

    static {
        try {
            Files.createDirectories(STATIC_ROOT);
            Files.createDirectories(WORK.resolve("db"));
            Files.createDirectories(CONFIG_FILE.getParent());
            Files.writeString(CONFIG_FILE, UNREAD_CONFIG);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("download.store.h2.path", () -> WORK.resolve("db/download").toString());
        registry.add("download.roots[0].name", () -> "rootA");
        registry.add("download.roots[0].path", STATIC_ROOT::toString);
        registry.add("download.dynamic-roots.file", CONFIG_FILE::toString);
    }

    @Test
    void disabledSwitchSkipsDynamicFileAndRejectsMutations() throws Exception {
        HttpResponse<String> options = send("GET", "/api/admin/roots/options", null);
        assertThat(options.statusCode()).isEqualTo(200);
        assertThat(options.body()).contains("\"dynamicEnabled\":false");
        assertThat(options.body()).contains(escapeJson(CONFIG_FILE.toString()));

        HttpResponse<String> roots = send("GET", "/api/admin/roots", null);
        assertThat(roots.statusCode()).isEqualTo(200);
        assertThat(roots.body()).contains("\"name\":\"rootA\"");
        assertThat(roots.body()).contains("\"source\":\"static\"");

        HttpResponse<String> add = send("POST", "/api/admin/roots",
                "{\"name\":\"newRoot\",\"path\":\"" + escapeJson(STATIC_ROOT.toString()) + "\",\"missingPolicy\":\"fail\"}");
        assertThat(add.statusCode()).isEqualTo(403);
        assertThat(add.body()).contains("动态共享目录功能未启用");
        assertThat(send("PUT", "/api/admin/roots/rootA",
                "{\"path\":\"" + escapeJson(STATIC_ROOT.toString()) + "\",\"missingPolicy\":\"fail\"}").statusCode())
                .isEqualTo(403);
        assertThat(send("DELETE", "/api/admin/roots/rootA", null).statusCode()).isEqualTo(403);

        // 关闭时既不读取也不改写动态配置文件
        assertThat(Files.readString(CONFIG_FILE)).isEqualTo(UNREAD_CONFIG);
    }

    private HttpResponse<String> send(String method, String path, String jsonBody) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (jsonBody != null) {
            builder.header("Content-Type", "application/json");
        }
        switch (method) {
            case "GET" -> builder.GET();
            case "POST" -> builder.POST(jsonBody == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
            case "PUT" -> builder.PUT(jsonBody == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
            case "DELETE" -> builder.DELETE();
            default -> throw new IllegalArgumentException("unsupported method " + method);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("download-service-dynamic-disabled-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}