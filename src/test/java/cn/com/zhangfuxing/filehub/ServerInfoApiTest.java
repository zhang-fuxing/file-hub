package cn.com.zhangfuxing.filehub;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.auth.enabled=false",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false"
})
class ServerInfoApiTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");

    @LocalServerPort
    int port;

    @Autowired
    BuildProperties buildProperties;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.database.sqlite.path", () -> WORK.resolve("meta/file-hub-meta.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
    }

    @Test
    void serverInfoIsPublicWhenAuthDisabled() throws Exception {
        HttpResponse<String> response = HTTP.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/server-info"))
                        .timeout(Duration.ofSeconds(5))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains("\"name\":\"FileHub\"")
                .contains("\"version\":\"" + escapeJson(buildProperties.getVersion()) + "\"")
                .contains("\"buildTime\":\"")
                .contains("\"gitCommit\":")
                .contains("\"trashEnabled\":true");
    }

    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static Path createWorkDirectory() {
        try {
            Path path = Files.createTempDirectory("file-hub-server-info-test-");
            Files.createDirectories(path.resolve("rootA"));
            return path;
        } catch (IOException e) {
            throw new IllegalStateException("无法创建测试临时目录", e);
        }
    }
}