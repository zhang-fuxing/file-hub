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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.auth.enabled=false",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.expire.default-ttl=2h",
        "file-hub.expire.max-ttl=6h",
        "file-hub.trash.enabled=true",
        "file-hub.trash.retention-days=7",
        "file-hub.audit.enabled=true",
        "file-hub.audit.retention-days=90"
})
class AuditLogApiTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");
    private static final Pattern TRASH_ID = Pattern.compile("\"id\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern SHARE_CODE = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(ROOT_A.resolve("docs"));
        Files.createDirectories(ROOT_B.resolve("sub"));
        Files.writeString(ROOT_A.resolve("docs/a.txt"), "audit-note");
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.database.sqlite.path", () -> WORK.resolve("meta/file-hub-meta.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.roots[1].name", () -> "rootB");
        registry.add("file-hub.roots[1].path", ROOT_B::toString);
    }

    @Test
    void recordsAndQueriesAuditTrailForFileShareAndTrashOperations() throws Exception {
        // 新建目录
        assertThat(send("POST", "/api/admin/directories", "{\"root\":\"rootA\",\"path\":\"created\"}")
                .statusCode()).isEqualTo(201);
        assertThat(send("POST", "/api/admin/directories", "{\"root\":\"rootB\",\"path\":\"moved\"}")
                .statusCode()).isEqualTo(201);
        // 重命名
        HttpResponse<String> rename = send("POST", "/api/admin/files/rename",
                "{\"root\":\"rootA\",\"path\":\"docs/a.txt\",\"newName\":\"b.txt\"}");
        assertThat(rename.statusCode()).isEqualTo(200);
        // 复制到其他根
        HttpResponse<String> copy = send("POST", "/api/admin/files/copy",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"docs/b.txt\"}],"
                        + "\"targetRoot\":\"rootB\",\"targetPath\":\"sub\"}");
        assertThat(copy.statusCode()).isEqualTo(200);
        assertThat(copy.body()).contains("\"completed\"");
        // 移动
        HttpResponse<String> move = send("POST", "/api/admin/files/move",
                "{\"items\":[{\"root\":\"rootB\",\"path\":\"sub/b.txt\"}],"
                        + "\"targetRoot\":\"rootB\",\"targetPath\":\"moved\"}");
        assertThat(move.statusCode()).isEqualTo(200);
        // 删除进回收站 → 还原
        assertThat(send("DELETE", "/api/admin/files?root=rootA&path=docs/b.txt&recursive=false", null)
                .statusCode()).isEqualTo(204);
        String trashId = firstTrashId();
        assertThat(send("POST", "/api/admin/trash/" + trashId + "/restore", null).statusCode()).isEqualTo(200);
        // 再删除并永久删除
        assertThat(send("DELETE", "/api/admin/files?root=rootA&path=docs/b.txt&recursive=false", null)
                .statusCode()).isEqualTo(204);
        String purgeId = firstTrashId();
        assertThat(send("DELETE", "/api/admin/trash/" + purgeId, null).statusCode()).isEqualTo(204);
        // 分享创建与撤销
        HttpResponse<String> share = send("POST", "/api/admin/shares",
                "{\"root\":\"rootB\",\"path\":\"moved/b.txt\",\"ttlSeconds\":3600}");
        assertThat(share.statusCode()).isEqualTo(201);
        Matcher codeMatcher = SHARE_CODE.matcher(share.body());
        assertThat(codeMatcher.find()).isTrue();
        String code = codeMatcher.group(1);
        assertThat(send("DELETE", "/api/admin/shares/" + code, null).statusCode()).isEqualTo(204);

        // 按操作 + 用户 + 根目录筛选重命名记录
        HttpResponse<String> renameLogs = get("/api/admin/audit?action=FILE_RENAME&actor=default&root=rootA");
        assertThat(renameLogs.statusCode()).isEqualTo(200);
        assertThat(renameLogs.body())
                .contains("\"actor\":\"default\"")
                .contains("\"actorRole\":\"SYSTEM\"")
                .contains("\"action\":\"FILE_RENAME\"")
                .contains("\"path\":\"docs/a.txt\"")
                .contains("\"target\":\"b.txt\"")
                .contains("\"outcome\":\"SUCCESS\"");

        // 关键字搜索（路径/目标/详情）
        HttpResponse<String> keyword = get("/api/admin/audit?keyword=b.txt");
        assertThat(keyword.statusCode()).isEqualTo(200);
        assertThat(keyword.body()).contains("FILE_RENAME").contains("SHARE_CREATE");

        // 其他操作均已记录
        assertThat(get("/api/admin/audit?action=FILE_COPY").body()).contains("\"outcome\":\"SUCCESS\"");
        assertThat(get("/api/admin/audit?action=FILE_MOVE").body()).contains("\"outcome\":\"SUCCESS\"");
        assertThat(get("/api/admin/audit?action=TRASH_RESTORE").body()).contains(trashId);
        assertThat(get("/api/admin/audit?action=TRASH_PURGE").body()).contains(purgeId);
        assertThat(get("/api/admin/audit?action=SHARE_CREATE").body()).contains(code);
        assertThat(get("/api/admin/audit?action=SHARE_REVOKE").body()).contains(code);
        assertThat(get("/api/admin/audit?action=FOLDER_CREATE").body()).contains("created");

        // 分页
        HttpResponse<String> paged = get("/api/admin/audit?page=1&size=2");
        assertThat(paged.statusCode()).isEqualTo(200);
        assertThat(countOccurrences(paged.body(), "\"occurredAt\"")).isEqualTo(2);
        assertThat(paged.body()).contains("\"page\":1").contains("\"size\":2");

        // 清空后仅剩一条清空记录
        HttpResponse<String> cleared = send("DELETE", "/api/admin/audit", null);
        assertThat(cleared.statusCode()).isEqualTo(200);
        assertThat(cleared.body()).doesNotContain("\"removed\":0");
        HttpResponse<String> afterClear = get("/api/admin/audit");
        assertThat(afterClear.body()).contains("\"total\":1").contains("\"action\":\"AUDIT_CLEAR\"");
    }

    private String firstTrashId() throws Exception {
        HttpResponse<String> trash = get("/api/admin/trash");
        assertThat(trash.statusCode()).isEqualTo(200);
        Matcher matcher = TRASH_ID.matcher(trash.body());
        assertThat(matcher.find()).as("回收站应有条目: " + trash.body()).isTrue();
        return matcher.group(1);
    }

    private static int countOccurrences(String text, String token) {
        int count = 0;
        int index = 0;
        while ((index = text.indexOf(token, index)) >= 0) {
            count++;
            index += token.length();
        }
        return count;
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> send(String method, String path, String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10));
        if (json != null) {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("filehub-audit-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
