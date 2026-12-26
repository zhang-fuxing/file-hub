package cn.com.zhangfuxing.filehub;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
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
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 可选 PostgreSQL 实机集成测试：默认跳过，使用 -Dfile-hub.test.postgres=true 启用。
 * 在指定数据库的独立 schema 中运行，不污染其它 schema；覆盖用户/登录、下载链接、收藏、回收站。
 */
@EnabledIfSystemProperty(named = "file-hub.test.postgres", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.api-token=test-token",
        "file-hub.auth.enabled=true",
        "file-hub.auth.bootstrap-admin-username=admin",
        "file-hub.auth.bootstrap-admin-password=admin-pass",
        "file-hub.auth.session-ttl=1h",
        "file-hub.cleanup.enabled=false",
        "file-hub.thumbnail.enabled=false",
        "file-hub.trash.enabled=true"
})
class PostgresIntegrationTest {

    private static final String BASE_URL = System.getProperty("file-hub.test.postgres.url",
            "jdbc:postgresql://127.0.0.1:5432/file_hub");
    private static final String SCHEMA = System.getProperty("file-hub.test.postgres.schema", "file_hub_it");
    private static final String USERNAME = System.getProperty("file-hub.test.postgres.username", "file_hub");
    private static final String PASSWORD = System.getProperty("file-hub.test.postgres.password", "filehub");
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build();
    private static final Pattern TOKEN_PATTERN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern CODE_PATTERN = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");

    static {
        try {
            Files.createDirectories(ROOT_A);
            Files.writeString(ROOT_A.resolve("pg-note.txt"), "postgres-content", StandardCharsets.UTF_8);
            try (Connection conn = DriverManager.getConnection(BASE_URL, USERNAME, PASSWORD);
                 Statement st = conn.createStatement()) {
                st.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
                st.execute("CREATE SCHEMA " + SCHEMA);
            }
        } catch (Exception e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @LocalServerPort
    int port;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.database.type", () -> "postgresql");
        registry.add("file-hub.database.url", () -> BASE_URL + (BASE_URL.contains("?") ? "&" : "?")
                + "currentSchema=" + SCHEMA);
        registry.add("file-hub.database.username", () -> USERNAME);
        registry.add("file-hub.database.password", () -> PASSWORD);
        registry.add("file-hub.store.type", () -> "sqlite");
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("legacy-link.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.favorites.file", () -> WORK.resolve("legacy-favorites.json").toString());
        registry.add("file-hub.auth.db-path", () -> WORK.resolve("legacy-auth.db").toString());
    }

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(ROOT_A);
        Files.writeString(ROOT_A.resolve("pg-note.txt"), "postgres-content", StandardCharsets.UTF_8);
    }

    @Test
    void fullMetadataFlowWorksOnPostgres() throws Exception {
        // 登录（bootstrap 管理员 insertReturningId 走 RETURNING id）
        HttpResponse<String> login = HTTP.send(HttpRequest.newBuilder(uri("/api/auth/login"))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"admin\",\"password\":\"admin-pass\"}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).isEqualTo(200);
        Matcher tokenMatcher = TOKEN_PATTERN.matcher(login.body());
        assertThat(tokenMatcher.find()).isTrue();
        String token = tokenMatcher.group(1);

        // 共享目录读取
        HttpResponse<String> roots = authorizedGet("/api/admin/roots", token);
        assertThat(roots.statusCode()).isEqualTo(200);
        assertThat(roots.body()).contains("\"name\":\"rootA\"");

        // 收藏写入/查询/删除（favorite 表）
        HttpResponse<String> added = sendJson("POST", "/api/admin/favorites",
                "{\"root\":\"rootA\",\"path\":\"pg-note.txt\"}", token);
        assertThat(added.statusCode()).isEqualTo(200);
        HttpResponse<String> favorites = authorizedGet("/api/admin/favorites", token);
        assertThat(favorites.body()).contains("\"name\":\"pg-note.txt\"");
        assertThat(sendJson("DELETE", "/api/admin/favorites?root=rootA&path=pg-note.txt", null, token)
                .statusCode()).isEqualTo(204);

        // 下载链接（download_link 表）
        HttpResponse<String> registered = HTTP.send(HttpRequest.newBuilder(uri("/api/download-links"))
                .timeout(Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .header("X-API-Key", "test-token")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"root\":\"rootA\",\"path\":\"pg-note.txt\",\"ttlSeconds\":600}"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(registered.statusCode()).isEqualTo(201);
        Matcher codeMatcher = CODE_PATTERN.matcher(registered.body());
        assertThat(codeMatcher.find()).isTrue();
        String code = codeMatcher.group(1);
        HttpResponse<String> download = HTTP.send(HttpRequest.newBuilder(uri("/d/" + code))
                .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).isEqualTo("postgres-content");

        // 回收站：删除 → 列表 → 还原（trash_item 表）
        HttpResponse<String> deleted = HTTP.send(HttpRequest.newBuilder(
                        uri("/api/admin/files?root=rootA&path=pg-note.txt"))
                .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + token)
                .DELETE().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(deleted.statusCode()).isEqualTo(204);
        HttpResponse<String> trash = authorizedGet("/api/admin/trash", token);
        assertThat(trash.body()).contains("\"name\":\"pg-note.txt\"");
        Matcher idMatcher = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"").matcher(trash.body());
        assertThat(idMatcher.find()).isTrue();
        HttpResponse<String> restored = sendJson("POST", "/api/admin/trash/" + idMatcher.group(1) + "/restore",
                "", token);
        assertThat(restored.statusCode()).isEqualTo(200);
        assertThat(Files.readString(ROOT_A.resolve("pg-note.txt"), StandardCharsets.UTF_8))
                .isEqualTo("postgres-content");

        // 分享/下载记录列表（download_link 表）
        HttpResponse<String> shares = authorizedGet("/api/admin/shares", token);
        assertThat(shares.statusCode()).isEqualTo(200);
        assertThat(shares.body()).contains("\"code\":\"" + code + "\"");
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> authorizedGet(String path, String token) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + token).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> sendJson(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json");
        if ("DELETE".equals(method)) {
            builder.method("DELETE", HttpRequest.BodyPublishers.noBody());
        } else {
            builder.method(method, body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-pg-it-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
