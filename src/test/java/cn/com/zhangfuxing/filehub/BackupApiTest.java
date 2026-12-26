package cn.com.zhangfuxing.filehub;

import cn.com.zhangfuxing.filehub.service.BackupJob;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 自动备份：手动/定时备份生成可用的 SQLite 快照（gzip）、按保留份数清理、删除与审计。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=sqlite",
        "file-hub.auth.enabled=false",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.backup.enabled=true",
        "file-hub.backup.retention-count=2"
})
class BackupApiTest {

    private static final Pattern NAME_PATTERN = Pattern.compile(
            "file-hub-meta-\\d{8}-\\d{6}-\\d{3}\\.db\\.gz");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path BACKUPS = WORK.resolve("backups");

    static {
        try {
            Files.createDirectories(ROOT_A);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    BackupJob backupJob;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.database.sqlite.path", () -> WORK.resolve("meta/file-hub-meta.db").toString());
        registry.add("file-hub.auth.db-path", () -> WORK.resolve("legacy/auth.db").toString());
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("legacy/ds-link.db").toString());
        registry.add("file-hub.favorites.file", () -> WORK.resolve("legacy/favorites.json").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.backup.directory", BACKUPS::toString);
    }

    @Test
    void backupCreatesValidSnapshotPrunesAndDeletes() throws Exception {
        // 1. 手动备份
        HttpResponse<String> created = send("POST", "/api/admin/backups");
        assertThat(created.statusCode()).isEqualTo(201);
        String firstName = extractName(created.body());
        assertThat(firstName).matches(NAME_PATTERN);
        Path firstFile = BACKUPS.resolve(firstName);
        assertThat(firstFile).exists();
        assertThat(Files.size(firstFile)).isPositive();
        assertThat(created.body()).contains("\"size\":" + Files.size(firstFile));

        // 快照应为完整可读的元数据库，包含 v6 表结构
        Path restored = WORK.resolve("restored.db");
        try (InputStream in = new GZIPInputStream(Files.newInputStream(firstFile))) {
            Files.copy(in, restored);
        }
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + restored.toString().replace('\\', '/'));
             Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM metadata_schema_version")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isEqualTo(6);
            }
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM download_link WHERE password_hash IS NULL OR password_hash IS NOT NULL")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isZero();
            }
        }

        // 2. 定时任务入口也能备份（名单带毫秒，避免同秒覆盖）
        Thread.sleep(5);
        backupJob.scheduledBackup();
        HttpResponse<String> listTwo = send("GET", "/api/admin/backups");
        assertThat(listTwo.statusCode()).isEqualTo(200);
        assertThat(countOccurrences(listTwo.body(), "\"name\":")).isEqualTo(2);

        // 3. 再备份一次：超过保留份数 2，最旧的被清理
        Thread.sleep(5);
        HttpResponse<String> third = send("POST", "/api/admin/backups");
        assertThat(third.statusCode()).isEqualTo(201);
        String thirdName = extractName(third.body());
        HttpResponse<String> afterPrune = send("GET", "/api/admin/backups");
        assertThat(countOccurrences(afterPrune.body(), "\"name\":")).isEqualTo(2);
        assertThat(afterPrune.body()).doesNotContain(firstName).contains(thirdName);
        assertThat(firstFile).doesNotExist();

        // 4. 删除存在的备份
        HttpResponse<String> deleted = send("DELETE", "/api/admin/backups/" + thirdName);
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(BACKUPS.resolve(thirdName)).doesNotExist();
        assertThat(send("DELETE", "/api/admin/backups/" + thirdName).statusCode()).isEqualTo(404);
        assertThat(send("DELETE", "/api/admin/backups/evil.db").statusCode()).isEqualTo(400);

        // 5. 审计记录
        HttpResponse<String> auditCreate = send("GET", "/api/admin/audit?action=BACKUP_CREATE");
        assertThat(auditCreate.body()).contains(thirdName).contains("size=");
        HttpResponse<String> auditDelete = send("GET", "/api/admin/audit?action=BACKUP_DELETE");
        assertThat(auditDelete.body()).contains(thirdName);
    }

    private HttpResponse<String> send(String method, String path) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(30));
        if ("POST".equals(method)) {
            builder.POST(HttpRequest.BodyPublishers.noBody());
        } else if ("DELETE".equals(method)) {
            builder.DELETE();
        } else {
            builder.GET();
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String extractName(String body) {
        Matcher matcher = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
        assertThat(matcher.find()).as("响应应包含备份文件名: " + body).isTrue();
        return matcher.group(1);
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(needle, index)) >= 0) {
            count++;
            index += needle.length();
        }
        return count;
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-backup-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
