package cn.com.zhangfuxing.filehub;

import org.junit.jupiter.api.BeforeAll;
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

/**
 * 验证升级前回收站 meta.json 中的旧条目在首次访问时自动导入数据库并可正常还原。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.api-token=test-token",
        "file-hub.auth.enabled=false",
        "file-hub.cleanup.enabled=false",
        "file-hub.thumbnail.enabled=false"
})
class LegacyTrashImportApiTest {

    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT = WORK.resolve("rootA");
    private static final String LEGACY_ID = "20260101-120000-abcdef";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @LocalServerPort
    int port;

    static {
        try {
            Files.createDirectories(WORK.resolve("db"));
            Path trash = ROOT.resolve(".file-hub/trash").resolve(LEGACY_ID);
            Files.createDirectories(trash);
            Files.writeString(trash.resolve("payload"), "legacy-trash-content", StandardCharsets.UTF_8);
            Files.writeString(trash.resolve("meta.json"), """
                    {"id":"%s","root":"rootA","originalPath":"legacy.txt","name":"legacy.txt",
                     "directory":false,"deletedAt":"2026-01-01T12:00:00Z",
                     "expiresAt":"2099-01-01T00:00:00Z","size":20}
                    """.formatted(LEGACY_ID), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.database.sqlite.path", () -> WORK.resolve("db/meta.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT::toString);
        registry.add("file-hub.store.type", () -> "sqlite");
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/meta.db").toString());
    }

    @Test
    void legacyTrashMetaJsonIsImportedAndRestorable() throws Exception {
        HttpResponse<String> list = HTTP.send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/admin/trash"))
                .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(list.body()).contains("\"id\":\"" + LEGACY_ID + "\"")
                .contains("\"originalPath\":\"legacy.txt\"");

        HttpResponse<String> restored = HTTP.send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/admin/trash/" + LEGACY_ID + "/restore"))
                .timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(restored.statusCode()).isEqualTo(200);
        assertThat(Files.readString(ROOT.resolve("legacy.txt"), StandardCharsets.UTF_8))
                .isEqualTo("legacy-trash-content");

        HttpResponse<String> after = HTTP.send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/admin/trash"))
                .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(after.body()).doesNotContain(LEGACY_ID);
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-legacy-trash-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
