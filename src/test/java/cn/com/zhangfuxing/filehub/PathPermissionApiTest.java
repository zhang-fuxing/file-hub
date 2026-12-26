package cn.com.zhangfuxing.filehub;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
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
 * 子目录级权限：规则按最长前缀覆盖共享目录级权限；浏览列表按规则过滤；
 * 下载/创建/重命名/删除/整体操作/收藏/分享均按路径校验；用户管理接口可读写规则。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=sqlite",
        "file-hub.api-token=test-token",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.auth.enabled=true",
        "file-hub.auth.bootstrap-admin-username=admin",
        "file-hub.auth.bootstrap-admin-password=admin-pass",
        "file-hub.expire.default-ttl=2h",
        "file-hub.expire.max-ttl=6h"
})
class PathPermissionApiTest {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT_A.resolve("docs/restricted"));
        Files.createDirectories(ROOT_A.resolve("public"));
        Files.createDirectories(ROOT_A.resolve("private"));
        Files.createDirectories(ROOT_B);
        Files.writeString(ROOT_A.resolve("docs/open.txt"), "open", StandardCharsets.UTF_8);
        Files.writeString(ROOT_A.resolve("docs/restricted/secret.txt"), "secret", StandardCharsets.UTF_8);
        Files.writeString(ROOT_A.resolve("public/readme.txt"), "readme", StandardCharsets.UTF_8);
        Files.writeString(ROOT_A.resolve("private/secret.txt"), "private", StandardCharsets.UTF_8);
        Files.writeString(ROOT_B.resolve("b.txt"), "b", StandardCharsets.UTF_8);
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.database.sqlite.path", () -> WORK.resolve("db/meta.db").toString());
        registry.add("file-hub.auth.db-path", () -> WORK.resolve("db/legacy-auth.db").toString());
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/legacy-link.db").toString());
        registry.add("file-hub.favorites.file", () -> WORK.resolve("favorites.json").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.roots[1].name", () -> "rootB");
        registry.add("file-hub.roots[1].path", ROOT_B::toString);
    }

    @Test
    void subdirectoryRulesOverrideRootAndGuardDirectoryOperations() throws Exception {
        String admin = adminToken();
        String bob = createUserAndLogin(admin, "bob", "bob-pass",
                "{\"rootA\":[\"READ\",\"WRITE\",\"DELETE\"]}",
                "[{\"root\":\"rootA\",\"path\":\"docs/restricted\",\"permissions\":[\"READ\"]}]");

        // 根目录浏览仍能看到全部条目
        HttpResponse<String> browseRoot = send("GET", "/api/admin/files?root=rootA&path=", bob, null);
        assertThat(browseRoot.statusCode()).isEqualTo(200);
        assertThat(browseRoot.body()).contains("\"name\":\"docs\"").contains("\"name\":\"public\"")
                .contains("\"name\":\"private\"");

        // 受限子目录：可下载（READ 覆盖），不可写入/删除/重命名
        assertThat(getBytes("/api/admin/files/content?root=rootA&path=docs/restricted/secret.txt", bob)
                .statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/admin/directories", bob,
                "{\"root\":\"rootA\",\"path\":\"docs/restricted/sub\"}").statusCode()).isEqualTo(403);
        assertThat(send("POST", "/api/admin/files/rename", bob,
                "{\"root\":\"rootA\",\"path\":\"docs/restricted/secret.txt\",\"newName\":\"x.txt\"}")
                .statusCode()).isEqualTo(403);
        assertThat(send("DELETE", "/api/admin/files?root=rootA&path=docs/restricted/secret.txt", bob, null)
                .statusCode()).isEqualTo(403);
        // 收藏/分享只要求 READ，允许
        assertThat(send("POST", "/api/admin/favorites", bob,
                "{\"root\":\"rootA\",\"path\":\"docs/restricted/secret.txt\"}").statusCode()).isEqualTo(200);
        HttpResponse<String> share = send("POST", "/api/admin/shares", bob,
                "{\"root\":\"rootA\",\"path\":\"docs/restricted/secret.txt\",\"ttlSeconds\":3600}");
        assertThat(share.statusCode()).isEqualTo(201);
        String shareCode = extract(Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\""), share.body());
        assertThat(send("DELETE", "/api/admin/shares/" + shareCode, bob, null).statusCode()).isEqualTo(204);

        // 普通子目录与根级权限正常
        assertThat(send("POST", "/api/admin/directories", bob,
                "{\"root\":\"rootA\",\"path\":\"docs/sub\"}").statusCode()).isEqualTo(201);
        assertThat(send("POST", "/api/admin/files/rename", bob,
                "{\"root\":\"rootA\",\"path\":\"docs/open.txt\",\"newName\":\"open2.txt\"}").statusCode())
                .isEqualTo(200);
        // 整体操作（删除/重命名 docs）因含受限子目录被拒绝，避免绕过子目录规则
        assertThat(send("DELETE", "/api/admin/files?root=rootA&path=docs&recursive=true", bob, null)
                .statusCode()).isEqualTo(403);
        assertThat(send("POST", "/api/admin/files/rename", bob,
                "{\"root\":\"rootA\",\"path\":\"docs\",\"newName\":\"docs2\"}").statusCode()).isEqualTo(403);

        // 复制受限子目录内的文件到可写目录：源 READ 允许，目标 WRITE 允许
        HttpResponse<String> copied = send("POST", "/api/admin/files/copy", bob,
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"docs/restricted/secret.txt\"}],"
                        + "\"targetRoot\":\"rootA\",\"targetPath\":\"public\"}");
        assertThat(copied.statusCode()).isEqualTo(200);
        assertThat(copied.body()).contains("\"completed\":[{\"root\":\"rootA\",\"path\":\"public/secret.txt\"");
        // 移动到受限子目录：目标无 WRITE 权限，拒绝
        HttpResponse<String> moved = send("POST", "/api/admin/files/move", bob,
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"docs/open2.txt\"}],"
                        + "\"targetRoot\":\"rootA\",\"targetPath\":\"docs/restricted\"}");
        assertThat(moved.statusCode()).isEqualTo(403);
        assertThat(Files.exists(ROOT_A.resolve("docs/open2.txt"))).isTrue();
    }

    @Test
    void subdirectoryOnlyGrantLimitsVisibilityAndAccess() throws Exception {
        String admin = adminToken();
        String carol = createUserAndLogin(admin, "carol", "carol-pass", "{}",
                "[{\"root\":\"rootA\",\"path\":\"public\",\"permissions\":[\"READ\"]}]");

        HttpResponse<String> roots = send("GET", "/api/admin/roots", carol, null);
        assertThat(roots.statusCode()).isEqualTo(200);
        assertThat(roots.body()).contains("\"name\":\"rootA\"").doesNotContain("\"name\":\"rootB\"");

        // 根目录只看得到通往授权子目录的入口
        HttpResponse<String> browseRoot = send("GET", "/api/admin/files?root=rootA&path=", carol, null);
        assertThat(browseRoot.statusCode()).isEqualTo(200);
        assertThat(browseRoot.body()).contains("\"name\":\"public\"").doesNotContain("\"name\":\"docs\"")
                .doesNotContain("\"name\":\"private\"").contains("\"total\":1");
        // 未授权目录不能进入
        assertThat(send("GET", "/api/admin/files?root=rootA&path=docs", carol, null).statusCode()).isEqualTo(403);
        assertThat(send("GET", "/api/admin/files?root=rootB&path=", carol, null).statusCode()).isEqualTo(403);
        // 授权目录可浏览和下载
        HttpResponse<String> browsePublic = send("GET", "/api/admin/files?root=rootA&path=public", carol, null);
        assertThat(browsePublic.statusCode()).isEqualTo(200);
        assertThat(browsePublic.body()).contains("\"name\":\"readme.txt\"");
        assertThat(getBytes("/api/admin/files/content?root=rootA&path=public/readme.txt", carol).statusCode())
                .isEqualTo(200);
        // 其他路径不可下载
        assertThat(getBytes("/api/admin/files/content?root=rootA&path=private/secret.txt", carol).statusCode())
                .isEqualTo(403);
        assertThat(getBytes("/api/admin/files/content?root=rootA&path=docs/open.txt", carol).statusCode())
                .isEqualTo(403);
        // 无写权限
        assertThat(send("POST", "/api/admin/directories", carol,
                "{\"root\":\"rootA\",\"path\":\"public/newdir\"}").statusCode()).isEqualTo(403);
        // 全局搜索（scope=all）只返回可读条目
        HttpResponse<String> searchAll = send("GET", "/api/admin/files?scope=all&keyword=secret", carol, null);
        assertThat(searchAll.statusCode()).isEqualTo(200);
        assertThat(searchAll.body()).doesNotContain("secret.txt");
        HttpResponse<String> searchPublic = send("GET", "/api/admin/files?scope=all&keyword=readme", carol, null);
        assertThat(searchPublic.body()).contains("readme.txt");
    }

    @Test
    void denyRuleHidesAndBlocksSubtree() throws Exception {
        String admin = adminToken();
        String dave = createUserAndLogin(admin, "dave", "dave-pass",
                "{\"rootA\":[\"READ\",\"WRITE\",\"DELETE\"]}",
                "[{\"root\":\"rootA\",\"path\":\"private\",\"permissions\":[]}]");

        HttpResponse<String> browseRoot = send("GET", "/api/admin/files?root=rootA&path=", dave, null);
        assertThat(browseRoot.statusCode()).isEqualTo(200);
        assertThat(browseRoot.body()).contains("\"name\":\"docs\"").contains("\"name\":\"public\"")
                .doesNotContain("\"name\":\"private\"");
        assertThat(send("GET", "/api/admin/files?root=rootA&path=private", dave, null).statusCode())
                .isEqualTo(403);
        assertThat(getBytes("/api/admin/files/content?root=rootA&path=private/secret.txt", dave).statusCode())
                .isEqualTo(403);
        assertThat(send("POST", "/api/admin/directories", dave,
                "{\"root\":\"rootA\",\"path\":\"private/new\"}").statusCode()).isEqualTo(403);
        assertThat(send("DELETE", "/api/admin/files?root=rootA&path=private/secret.txt", dave, null)
                .statusCode()).isEqualTo(403);
        assertThat(send("POST", "/api/admin/favorites", dave,
                "{\"root\":\"rootA\",\"path\":\"private/secret.txt\"}").statusCode()).isEqualTo(403);
        assertThat(send("POST", "/api/admin/shares", dave,
                "{\"root\":\"rootA\",\"path\":\"private/secret.txt\",\"ttlSeconds\":3600}").statusCode())
                .isEqualTo(403);
        // 允许的路径正常
        assertThat(send("POST", "/api/admin/directories", dave,
                "{\"root\":\"rootA\",\"path\":\"public/sub\"}").statusCode()).isEqualTo(201);
    }

    @Test
    void adminApiReadsWritesAndValidatesPathRules() throws Exception {
        String admin = adminToken();
        String username = "erin" + (System.nanoTime() % 100000);
        String erin = createUserAndLogin(admin, username, "erin-pass",
                "{\"rootA\":[\"READ\",\"WRITE\"]}",
                "[{\"root\":\"rootA\",\"path\":\"public\",\"permissions\":[\"READ\"]}]");

        HttpResponse<String> users = send("GET", "/api/admin/users", admin, null);
        assertThat(users.statusCode()).isEqualTo(200);
        assertThat(users.body()).contains("\"pathPermissions\":[{\"root\":\"rootA\",\"path\":\"public\","
                + "\"permissions\":[\"READ\"]}]");
        long userId = findUserId(users.body(), username);

        // 仅更新共享目录权限（未传 pathPermissions）时保留原有子目录规则
        HttpResponse<String> rootOnly = send("PUT", "/api/admin/users/" + userId + "/permissions", admin,
                "{\"permissions\":{\"rootA\":[\"READ\",\"WRITE\",\"DELETE\"]}}");
        assertThat(rootOnly.statusCode()).isEqualTo(200);
        assertThat(rootOnly.body()).contains("\"path\":\"public\"").contains("\"DELETE\"");

        // 更新子目录规则（路径自动规范化）
        HttpResponse<String> updated = send("PUT", "/api/admin/users/" + userId + "/permissions", admin,
                "{\"permissions\":{\"rootA\":[\"READ\"]},\"pathPermissions\":["
                        + "{\"root\":\"rootA\",\"path\":\"/public/\",\"permissions\":[\"READ\",\"WRITE\"]}]}");
        assertThat(updated.statusCode()).isEqualTo(200);
        assertThat(updated.body()).contains("\"path\":\"public\",\"permissions\":[\"READ\",\"WRITE\"]");
        // 子目录授权 WRITE 后可以在 public 下新建目录
        assertThat(send("POST", "/api/admin/directories", erin,
                "{\"root\":\"rootA\",\"path\":\"public/erin-dir\"}").statusCode()).isEqualTo(201);
        // 根级只读的用户仍不能在根目录新建
        assertThat(send("POST", "/api/admin/directories", erin,
                "{\"root\":\"rootA\",\"path\":\"docs/erin\"}").statusCode()).isEqualTo(403);

        // 非法规则校验
        for (String badBody : new String[]{
                "{\"permissions\":{},\"pathPermissions\":[{\"root\":\"rootA\",\"path\":\"\",\"permissions\":[\"READ\"]}]}",
                "{\"permissions\":{},\"pathPermissions\":[{\"root\":\"nope\",\"path\":\"a\",\"permissions\":[\"READ\"]}]}",
                "{\"permissions\":{},\"pathPermissions\":[{\"root\":\"rootA\",\"path\":\"../etc\",\"permissions\":[\"READ\"]}]}",
                "{\"permissions\":{},\"pathPermissions\":[{\"root\":\"rootA\",\"path\":\"docs\",\"permissions\":[\"EXEC\"]}]}"
        }) {
            assertThat(send("PUT", "/api/admin/users/" + userId + "/permissions", admin, badBody).statusCode())
                    .as("非法规则应返回 400: " + badBody).isEqualTo(400);
        }
    }

    private String createUserAndLogin(String adminToken, String username, String password,
                                      String permissionsJson, String pathPermissionsJson) throws Exception {
        HttpResponse<String> created = send("POST", "/api/admin/users", adminToken,
                "{\"username\":\"" + username + "\",\"displayName\":\"" + username + "\",\"password\":\""
                        + password + "\",\"role\":\"USER\",\"enabled\":true,\"permissions\":" + permissionsJson
                        + ",\"pathPermissions\":" + pathPermissionsJson + "}");
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        HttpResponse<String> login = send("POST", "/api/auth/login", null,
                "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
        assertThat(login.statusCode()).as(login.body()).isEqualTo(200);
        return extract(TOKEN_PATTERN, login.body());
    }

    private String adminToken() throws Exception {
        HttpResponse<String> login = send("POST", "/api/auth/login", null,
                "{\"username\":\"admin\",\"password\":\"admin-pass\"}");
        assertThat(login.statusCode()).isEqualTo(200);
        return extract(TOKEN_PATTERN, login.body());
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + encodePath(path)))
                .timeout(Duration.ofSeconds(15));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<byte[]> getBytes(String path, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + encodePath(path)))
                .timeout(Duration.ofSeconds(15))
                .GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static String encodePath(String path) {
        int q = path.indexOf('?');
        if (q < 0) {
            return path;
        }
        String base = path.substring(0, q);
        StringBuilder query = new StringBuilder();
        for (String pair : path.substring(q + 1).split("&")) {
            if (query.length() > 0) {
                query.append('&');
            }
            int eq = pair.indexOf('=');
            if (eq < 0) {
                query.append(pair);
            } else {
                query.append(pair, 0, eq).append('=')
                        .append(URLEncoder.encode(pair.substring(eq + 1), StandardCharsets.UTF_8));
            }
        }
        return base + "?" + query;
    }

    private static long findUserId(String usersJson, String username) {
        Pattern pattern = Pattern.compile("\\{\"id\":(\\d+),\"username\":\"" + Pattern.quote(username) + "\"");
        Matcher matcher = pattern.matcher(usersJson);
        assertThat(matcher.find()).as("用户列表应包含 " + username + ": " + usersJson).isTrue();
        return Long.parseLong(matcher.group(1));
    }

    private static String extract(Pattern pattern, String body) {
        Matcher matcher = pattern.matcher(body);
        assertThat(matcher.find()).as("响应中应包含匹配内容: " + body).isTrue();
        return matcher.group(1);
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-path-perm-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
