package cn.com.zhangfuxing.filehub;

import cn.com.zhangfuxing.filehub.domain.DownloadLink;
import cn.com.zhangfuxing.filehub.store.DownloadLinkStore;
import cn.com.zhangfuxing.filehub.support.MutableClock;
import cn.com.zhangfuxing.filehub.support.TestClockConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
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
import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 分享链接提取密码：创建带密码分享、解锁令牌（Cookie / query / 请求头）、浏览器解锁页、
 * 错误限流、未设密码分享不受影响与令牌过期。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=sqlite",
        "file-hub.api-token=test-token",
        "file-hub.base-url=https://files.example.test/",
        "file-hub.cleanup.enabled=false",
        "file-hub.auth.enabled=true",
        "file-hub.auth.bootstrap-admin-username=admin",
        "file-hub.auth.bootstrap-admin-password=admin-pass",
        "file-hub.expire.default-ttl=2h",
        "file-hub.expire.max-ttl=6h",
        "file-hub.share.unlock-ttl=5m"
})
@Import(TestClockConfig.class)
class SharePasswordApiTest {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern CODE_PATTERN = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");
    private static final String FILE_CONTENT = "top-secret-content-12345";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");

    @LocalServerPort
    int port;

    @Autowired
    MutableClock clock;

    @Autowired
    DownloadLinkStore store;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT_A);
        Files.writeString(ROOT_A.resolve("secret.txt"), FILE_CONTENT, StandardCharsets.UTF_8);
        Files.writeString(ROOT_A.resolve("open.txt"), "public-content", StandardCharsets.UTF_8);
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.database.sqlite.path", () -> WORK.resolve("db/meta.db").toString());
        // 指向不存在的旧路径，避免验证码/测试上下文导入项目目录下的开发元数据
        registry.add("file-hub.auth.db-path", () -> WORK.resolve("db/legacy-auth.db").toString());
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/legacy-link.db").toString());
        registry.add("file-hub.favorites.file", () -> WORK.resolve("favorites.json").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
    }

    @BeforeEach
    void resetClock() {
        clock.setInstant(Instant.now());
    }

    @Test
    void protectedShareRequiresPasswordAndUnlockGrantsAccess() throws Exception {
        String admin = adminToken();
        HttpResponse<String> created = createShare(admin,
                "{\"root\":\"rootA\",\"path\":\"secret.txt\",\"ttlSeconds\":3600,\"password\":\"s3cret\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(created.body()).contains("\"passwordProtected\":true");
        assertThat(created.body()).doesNotContain("s3cret").doesNotContain("pbkdf2");
        String code = extract(CODE_PATTERN, created.body());

        DownloadLink saved = store.find(code).orElseThrow();
        assertThat(saved.passwordProtected()).isTrue();
        assertThat(saved.passwordHash()).startsWith("pbkdf2$");
        assertThat(saved.passwordHash()).doesNotContain("s3cret");

        HttpResponse<String> list = send("GET", "/api/admin/shares", admin, null);
        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(list.body()).contains("\"code\":\"" + code + "\"").contains("\"passwordProtected\":true");
        assertThat(list.body()).doesNotContain("pbkdf2");

        // 未携带令牌：API/下载客户端得到 401 JSON；浏览器得到解锁页面
        HttpResponse<byte[]> noToken = raw("GET", "/d/" + code, null, null);
        assertThat(noToken.statusCode()).isEqualTo(401);
        String noTokenBody = new String(noToken.body(), StandardCharsets.UTF_8);
        assertThat(noTokenBody).contains("SHARE_PASSWORD_REQUIRED");
        assertThat(noToken.headers().firstValue("Cache-Control")).contains("no-store");

        HttpResponse<byte[]> html = raw("GET", "/d/" + code, "Accept", "text/html,application/xhtml+xml");
        assertThat(html.statusCode()).isEqualTo(200);
        assertThat(html.headers().firstValue("Content-Type")).hasValueSatisfying(
                value -> assertThat(value).contains("text/html"));
        String page = new String(html.body(), StandardCharsets.UTF_8);
        assertThat(page).contains("id=\"unlock-form\"").contains("secret.txt").doesNotContain("{{fileName}}");
        assertThat(page).doesNotContain(FILE_CONTENT);

        HttpResponse<byte[]> head = raw("HEAD", "/d/" + code, null, null);
        assertThat(head.statusCode()).isEqualTo(401);

        // 错误密码
        HttpResponse<String> wrong = unlock(code, "wrong-pass", null);
        assertThat(wrong.statusCode()).isEqualTo(401);
        assertThat(wrong.body()).contains("SHARE_PASSWORD_INVALID");

        // 正确密码：返回令牌并写入 HttpOnly Cookie
        HttpResponse<String> unlocked = unlock(code, "s3cret", null);
        assertThat(unlocked.statusCode()).isEqualTo(200);
        String token = extract(TOKEN_PATTERN, unlocked.body());
        assertThat(unlocked.body()).contains("\"expiresAt\"");
        String setCookie = unlocked.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(setCookie).contains("fh_share_" + code + "=" + token)
                .contains("Path=/d/" + code)
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .contains("Max-Age=300");
        assertThat(unlocked.headers().firstValue("Cache-Control")).hasValueSatisfying(
                value -> assertThat(value).contains("no-store"));

        // Cookie（浏览器方式）
        HttpResponse<byte[]> byCookie = raw("GET", "/d/" + code, "Cookie", "fh_share_" + code + "=" + token);
        assertThat(byCookie.statusCode()).isEqualTo(200);
        assertThat(new String(byCookie.body(), StandardCharsets.UTF_8)).isEqualTo(FILE_CONTENT);
        // 其他分享的 Cookie 不能混用
        HttpResponse<byte[]> wrongCookie = raw("GET", "/d/" + code, "Cookie", "fh_share_OTHER=abc");
        assertThat(wrongCookie.statusCode()).isEqualTo(401);

        // query token（外部播放器等）
        HttpResponse<byte[]> byQuery = raw("GET", "/d/" + code + "?token=" + encode(token), null, null);
        assertThat(byQuery.statusCode()).isEqualTo(200);
        assertThat(new String(byQuery.body(), StandardCharsets.UTF_8)).isEqualTo(FILE_CONTENT);

        // 请求头 token（客户端）
        HttpResponse<byte[]> byHeader = raw("GET", "/d/" + code, "X-Share-Token", token);
        assertThat(byHeader.statusCode()).isEqualTo(200);
        HttpResponse<byte[]> headByToken = raw("HEAD", "/d/" + code, "X-Share-Token", token);
        assertThat(headByToken.statusCode()).isEqualTo(200);
        assertThat(headByToken.headers().firstValue("Content-Length"))
                .contains(String.valueOf(FILE_CONTENT.length()));

        // 篡改令牌
        assertThat(raw("GET", "/d/" + code + "?token=" + encode(token + "x"), null, null).statusCode())
                .isEqualTo(401);
        assertThat(raw("GET", "/d/" + code + "?token=" + encode("9999999999999." + token.split("\\.")[1]),
                null, null).statusCode()).isEqualTo(401);

        // 另一条分享的令牌不能用于本分享
        HttpResponse<String> other = createShare(admin,
                "{\"root\":\"rootA\",\"path\":\"secret.txt\",\"ttlSeconds\":3600,\"password\":\"s3cret\"}");
        String otherCode = extract(CODE_PATTERN, other.body());
        String otherToken = extract(TOKEN_PATTERN, unlock(otherCode, "s3cret", null).body());
        assertThat(raw("GET", "/d/" + code + "?token=" + encode(otherToken), null, null).statusCode())
                .isEqualTo(401);

        // 密码长度校验
        assertThat(createShare(admin,
                "{\"root\":\"rootA\",\"path\":\"secret.txt\",\"password\":\"abc\"}").statusCode()).isEqualTo(400);
        assertThat(createShare(admin,
                "{\"root\":\"rootA\",\"path\":\"secret.txt\",\"password\":\"        \"}").statusCode()).isEqualTo(400);

        // 审计记录：创建带密码标记、解锁失败与成功
        HttpResponse<String> auditCreate = send("GET", "/api/admin/audit?action=SHARE_CREATE&keyword=" + code,
                admin, null);
        assertThat(auditCreate.body()).contains("password=yes");
        HttpResponse<String> auditDenied = send("GET",
                "/api/admin/audit?action=SHARE_UNLOCK&outcome=DENIED&keyword=" + code, admin, null);
        assertThat(auditDenied.body()).contains("password=invalid").contains(code);
        HttpResponse<String> auditSuccess = send("GET",
                "/api/admin/audit?action=SHARE_UNLOCK&outcome=SUCCESS&keyword=" + code, admin, null);
        assertThat(auditSuccess.body()).contains(code);
    }

    @Test
    void unlockIsThrottledAfterRepeatedFailuresPerIp() throws Exception {
        String admin = adminToken();
        String code = extract(CODE_PATTERN, createShare(admin,
                "{\"root\":\"rootA\",\"path\":\"secret.txt\",\"ttlSeconds\":3600,\"password\":\"s3cret\"}").body());
        for (int i = 0; i < 5; i++) {
            assertThat(unlock(code, "wrong-" + i, null).statusCode()).isEqualTo(401);
        }
        HttpResponse<String> locked = unlock(code, "s3cret", null);
        assertThat(locked.statusCode()).isEqualTo(429);
        assertThat(locked.body()).contains("TOO_MANY_ATTEMPTS");
        // 换一个 IP 不受影响
        HttpResponse<String> otherIp = unlock(code, "s3cret", "203.0.113.9");
        assertThat(otherIp.statusCode()).isEqualTo(200);
        // 解锁写 Cookie 与审计仍正常
        assertThat(locked.headers().firstValue("Set-Cookie")).isEmpty();
    }

    @Test
    void shareWithoutPasswordIsUnaffected() throws Exception {
        String admin = adminToken();
        HttpResponse<String> created = createShare(admin,
                "{\"root\":\"rootA\",\"path\":\"open.txt\",\"ttlSeconds\":3600}");
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(created.body()).contains("\"passwordProtected\":false");
        String code = extract(CODE_PATTERN, created.body());

        HttpResponse<byte[]> download = raw("GET", "/d/" + code, null, null);
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(new String(download.body(), StandardCharsets.UTF_8)).isEqualTo("public-content");

        HttpResponse<String> unlocked = unlock(code, "", null);
        assertThat(unlocked.statusCode()).isEqualTo(200);
        assertThat(unlocked.body()).contains("\"token\":null");
        assertThat(unlocked.headers().firstValue("Set-Cookie")).isEmpty();

        // 创建分享不带 password 字段的审计标记
        HttpResponse<String> audit = send("GET", "/api/admin/audit?action=SHARE_CREATE&keyword=" + code,
                admin, null);
        assertThat(audit.body()).contains("password=no");
    }

    @Test
    void unlockTokenExpiresAndCanBeReissued() throws Exception {
        String admin = adminToken();
        String code = extract(CODE_PATTERN, createShare(admin,
                "{\"root\":\"rootA\",\"path\":\"secret.txt\",\"ttlSeconds\":3600,\"password\":\"s3cret\"}").body());
        String token = extract(TOKEN_PATTERN, unlock(code, "s3cret", null).body());
        assertThat(raw("GET", "/d/" + code + "?token=" + encode(token), null, null).statusCode()).isEqualTo(200);

        // 超过 unlock-ttl（5 分钟）但分享本身（1 小时）仍有效：令牌失效，需重新输入密码
        clock.setInstant(clock.instant().plus(Duration.ofMinutes(6)));
        HttpResponse<byte[]> expired = raw("GET", "/d/" + code + "?token=" + encode(token), null, null);
        assertThat(expired.statusCode()).isEqualTo(401);
        assertThat(new String(expired.body(), StandardCharsets.UTF_8)).contains("SHARE_PASSWORD_REQUIRED");

        HttpResponse<String> reissued = unlock(code, "s3cret", null);
        assertThat(reissued.statusCode()).isEqualTo(200);
        String fresh = extract(TOKEN_PATTERN, reissued.body());
        assertThat(fresh).isNotEqualTo(token);
        assertThat(raw("GET", "/d/" + code + "?token=" + encode(fresh), null, null).statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> createShare(String token, String body) throws Exception {
        return send("POST", "/api/admin/shares", token, body);
    }

    private HttpResponse<String> unlock(String code, String password, String forwardedFor) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/shares/" + code + "/unlock"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"password\":\"" + password + "\"}",
                        StandardCharsets.UTF_8));
        if (forwardedFor != null) {
            builder.header("X-Forwarded-For", forwardedFor);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String adminToken() throws Exception {
        HttpResponse<String> login = send("POST", "/api/auth/login", null,
                "{\"username\":\"admin\",\"password\":\"admin-pass\"}");
        assertThat(login.statusCode()).isEqualTo(200);
        return extract(TOKEN_PATTERN, login.body());
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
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

    private HttpResponse<byte[]> raw(String method, String path, String headerName, String headerValue)
            throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (headerName != null) {
            builder.header(headerName, headerValue);
        }
        if ("HEAD".equals(method)) {
            builder.method("HEAD", HttpRequest.BodyPublishers.noBody());
        } else {
            builder.GET();
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static String extract(Pattern pattern, String body) {
        Matcher matcher = pattern.matcher(body);
        assertThat(matcher.find()).as("响应中应包含匹配内容: " + body).isTrue();
        return matcher.group(1);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-share-password-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}
