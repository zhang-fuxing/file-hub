package cn.com.zhangfuxing.filehub;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.info.BuildProperties;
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
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.api-token=test-token",
        "file-hub.base-url=https://files.example.test/",
        "file-hub.cleanup.enabled=false",
        "file-hub.auth.enabled=true",
        "file-hub.auth.bootstrap-admin-username=admin",
        "file-hub.auth.bootstrap-admin-password=admin-pass",
        "file-hub.auth.session-ttl=1h"
})
class AuthApiTest {

    private static final Pattern TOKEN_PATTERN = Pattern.compile("\"token\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern ID_PATTERN = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");
    private static final Pattern CODE_PATTERN = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");
    private static final String API_BASE = "/api/admin";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");

    @LocalServerPort
    int port;

    @Autowired
    BuildProperties buildProperties;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT_A.resolve("docs"));
        Files.createDirectories(ROOT_B.resolve("docs"));
        Files.writeString(ROOT_A.resolve("docs/needle-a.txt"), "needle-a");
        Files.writeString(ROOT_B.resolve("docs/needle-b.txt"), "needle-b");
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.auth.db-path", () -> WORK.resolve("db/auth.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.roots[1].name", () -> "rootB");
        registry.add("file-hub.roots[1].path", ROOT_B::toString);
    }

    @Test
    void unauthenticatedRequestsAreRejectedAndAdminCanLogin() throws Exception {
        HttpResponse<String> status = send("GET", "/api/auth/status", null, null);
        assertThat(status.statusCode()).isEqualTo(200);
        assertThat(status.body()).contains("\"enabled\":true");
        assertThat(status.body()).contains("\"authenticated\":false");

        // 服务端版本信息在开启认证时也可匿名读取，且版本号来自 Maven 构建信息
        HttpResponse<String> serverInfo = send("GET", "/api/server-info", null, null);
        assertThat(serverInfo.statusCode()).isEqualTo(200);
        assertThat(serverInfo.body())
                .contains("\"name\":\"FileHub\"")
                .contains("\"version\":\"" + escapeJson(buildProperties.getVersion()) + "\"")
                .contains("\"buildTime\":\"");

        assertThat(send("GET", API_BASE + "/roots", null, null).statusCode()).isEqualTo(401);
        assertThat(send("GET", API_BASE + "/files?root=rootA&path=", null, null).statusCode()).isEqualTo(401);
        assertThat(send("POST", "/api/auth/login", null, "{\"username\":\"admin\",\"password\":\"wrong\"}")
                .statusCode()).isEqualTo(401);

        HttpResponse<String> login = login("admin", "admin-pass");
        assertThat(login.statusCode()).isEqualTo(200);
        assertThat(login.headers().firstValue("Set-Cookie")).hasValueSatisfying(cookie -> {
            assertThat(cookie).contains("FILE_HUB_SESSION=");
            assertThat(cookie).contains("HttpOnly");
            assertThat(cookie).contains("SameSite=Lax");
        });
        String token = extractToken(login.body());

        HttpResponse<String> authStatus = send("GET", "/api/auth/status", token, null);
        assertThat(authStatus.body()).contains("\"enabled\":true").contains("\"authenticated\":true");

        HttpResponse<String> cookieStatus = sendWithHeaders("GET", "/api/auth/status", null, null,
                "Cookie", "FILE_HUB_SESSION=" + token);
        assertThat(cookieStatus.body()).contains("\"authenticated\":true");

        HttpResponse<String> roots = send("GET", API_BASE + "/roots", token, null);
        assertThat(roots.statusCode()).isEqualTo(200);
        assertThat(roots.body()).contains("\"name\":\"rootA\"").contains("\"name\":\"rootB\"");
        assertThat(roots.body()).contains("\"permissions\":[\"READ\",\"WRITE\",\"DELETE\"]");
        assertThat(roots.body()).contains(escapeJson(ROOT_A.toRealPath().toString()));

        assertThat(send("POST", "/api/auth/logout", token, null).statusCode()).isEqualTo(204);
        assertThat(send("GET", "/api/auth/me", token, null).statusCode()).isEqualTo(401);
    }

    @Test
    void directoryPermissionsFilterRootsSearchAndOperations() throws Exception {
        String adminToken = adminToken();
        String suffix = String.valueOf(System.nanoTime() % 100_000_000L);
        String reader = "reader" + suffix;
        String writer = "writer" + suffix;
        long readerId = createUser(adminToken, reader, "reader-pass", "{\"rootA\":[\"READ\"]}");
        long writerId = createUser(adminToken, writer, "writer-pass", "{\"rootA\":[\"READ\",\"WRITE\"]}");
        assertThat(writerId).isPositive();
        String readerToken = extractToken(login(reader, "reader-pass").body());
        String writerToken = extractToken(login(writer, "writer-pass").body());

        // 本机媒体播放器可通过 query token 读取只读媒体端点，其它接口仍不接受 query token
        assertThat(send("GET", API_BASE + "/files/content?root=rootA&path=docs/needle-a.txt&access_token="
                + encode(readerToken), null, null).statusCode()).isEqualTo(200);
        assertThat(send("GET", API_BASE + "/roots?access_token=" + encode(readerToken), null, null).statusCode())
                .isEqualTo(401);

        HttpResponse<String> roots = send("GET", API_BASE + "/roots", readerToken, null);
        assertThat(roots.statusCode()).isEqualTo(200);
        assertThat(roots.body()).contains("\"name\":\"rootA\"");
        assertThat(roots.body()).doesNotContain("\"name\":\"rootB\"");
        assertThat(roots.body()).contains("\"permissions\":[\"READ\"]");
        assertThat(roots.body()).doesNotContain(escapeJson(ROOT_A.toString()));

        assertThat(send("GET", API_BASE + "/roots/options", readerToken, null).statusCode()).isEqualTo(403);
        assertThat(send("GET", API_BASE + "/files?root=rootB&path=", readerToken, null).statusCode()).isEqualTo(403);
        HttpResponse<String> search = send("GET", API_BASE + "/files?root=&path=&keyword=needle&scope=all",
                readerToken, null);
        assertThat(search.statusCode()).isEqualTo(200);
        assertThat(search.body()).contains("needle-a.txt").doesNotContain("needle-b.txt");

        assertThat(send("POST", API_BASE + "/directories", readerToken,
                "{\"root\":\"rootA\",\"path\":\"reader-denied\"}").statusCode()).isEqualTo(403);
        assertThat(send("DELETE", API_BASE + "/files?root=rootA&path=" + encode("docs/needle-a.txt"),
                readerToken, null).statusCode()).isEqualTo(403);
        assertThat(send("POST", API_BASE + "/uploads", readerToken,
                "{\"root\":\"rootA\",\"targetPath\":\"\",\"fileName\":\"denied.bin\",\"size\":1,\"overwrite\":false}")
                .statusCode()).isEqualTo(403);
        assertThat(send("POST", API_BASE + "/files/thumbnail/refresh", readerToken,
                "{\"root\":\"rootA\",\"path\":\"docs/needle-a.txt\"}").statusCode()).isEqualTo(403);

        // 有 READ 权限的用户可登记 rootA 短链，短链下载保持免登录
        HttpResponse<String> register = send("POST", "/api/download-links", readerToken,
                "{\"root\":\"rootA\",\"path\":\"docs/needle-a.txt\",\"ttlSeconds\":600}");
        assertThat(register.statusCode()).isEqualTo(201);
        String code = extractCode(register.body());
        HttpResponse<String> anonymousDownload = send("GET", "/d/" + code, null, null);
        assertThat(anonymousDownload.statusCode()).isEqualTo(200);
        assertThat(anonymousDownload.body()).isEqualTo("needle-a");

        // 无 rootB 权限不能登记 rootB 短链；可信 API Key 仍可登记
        assertThat(send("POST", "/api/download-links", readerToken,
                "{\"root\":\"rootB\",\"path\":\"docs/needle-b.txt\",\"ttlSeconds\":600}").statusCode()).isEqualTo(403);
        HttpResponse<String> apiKeyRegister = sendWithHeaders("POST", "/api/download-links", null,
                "{\"root\":\"rootB\",\"path\":\"docs/needle-b.txt\",\"ttlSeconds\":600}",
                "X-API-Key", "test-token");
        assertThat(apiKeyRegister.statusCode()).isEqualTo(201);

        // 读写用户可建目录、初始化上传；只读用户不能访问上传会话
        HttpResponse<String> madeDir = send("POST", API_BASE + "/directories", writerToken,
                "{\"root\":\"rootA\",\"path\":\"writer-dir-" + suffix + "\"}");
        assertThat(madeDir.statusCode()).isEqualTo(201);
        assertThat(send("DELETE", API_BASE + "/files?root=rootA&path=" + encode("writer-dir-" + suffix),
                writerToken, null).statusCode()).isEqualTo(403);

        HttpResponse<String> initUpload = send("POST", API_BASE + "/uploads", writerToken,
                "{\"root\":\"rootA\",\"targetPath\":\"\",\"fileName\":\"u.bin\",\"size\":4,\"overwrite\":false}");
        assertThat(initUpload.statusCode()).isEqualTo(201);
        Matcher uploadIdMatcher = Pattern.compile("\"uploadId\"\\s*:\\s*\"([^\"]+)\"").matcher(initUpload.body());
        assertThat(uploadIdMatcher.find()).isTrue();
        String uploadId = uploadIdMatcher.group(1);
        assertThat(send("GET", API_BASE + "/uploads/" + uploadId, readerToken, null).statusCode()).isEqualTo(403);
        assertThat(send("GET", API_BASE + "/uploads/" + uploadId, writerToken, null).statusCode()).isEqualTo(200);
        assertThat(send("DELETE", API_BASE + "/uploads/" + uploadId, writerToken, null).statusCode()).isEqualTo(204);

        // 权限修改即时生效，禁用账号后旧 token 失效
        HttpResponse<String> grant = send("PUT", API_BASE + "/users/" + readerId + "/permissions", adminToken,
                "{\"permissions\":{\"rootA\":[\"READ\",\"WRITE\"]}}");
        assertThat(grant.statusCode()).isEqualTo(200);
        assertThat(grant.body()).contains("\"rootA\"").contains("\"WRITE\"");
        assertThat(send("POST", API_BASE + "/directories", readerToken,
                "{\"root\":\"rootA\",\"path\":\"reader-now-allowed\"}").statusCode()).isEqualTo(201);

        HttpResponse<String> disable = send("PUT", API_BASE + "/users/" + readerId, adminToken,
                "{\"displayName\":\"读者\",\"role\":\"USER\",\"enabled\":false}");
        assertThat(disable.statusCode()).isEqualTo(200);
        assertThat(send("GET", API_BASE + "/roots", readerToken, null).statusCode()).isEqualTo(401);
    }

    @Test
    void batchAndRecursiveDeleteRequireDeletePermission() throws Exception {
        String adminToken = adminToken();
        String suffix = String.valueOf(System.nanoTime() % 100_000_000L);
        String username = "deleter" + suffix;
        String dir = "perm-delete-" + suffix;
        Files.createDirectories(ROOT_A.resolve(dir + "/sub"));
        Files.writeString(ROOT_A.resolve(dir + "/sub/file.txt"), "data");

        long userId = createUser(adminToken, username, "delete-pass", "{\"rootA\":[\"READ\"]}");
        String token = extractToken(login(username, "delete-pass").body());

        // 只有 READ 权限时单条递归删除与批量删除都被拒绝
        assertThat(send("DELETE", API_BASE + "/files?root=rootA&path=" + encode(dir) + "&recursive=true",
                token, null).statusCode()).isEqualTo(403);
        assertThat(send("POST", API_BASE + "/files/batch-delete", token,
                "{\"recursive\":true,\"items\":[{\"root\":\"rootA\",\"path\":\"" + dir + "\"}]}").statusCode())
                .isEqualTo(403);
        assertThat(Files.exists(ROOT_A.resolve(dir + "/sub/file.txt"))).isTrue();

        // 授予 rootA 的 DELETE；跨目录请求中只要有一项无权限就整体 403 且不删除任何条目
        HttpResponse<String> grant = send("PUT", API_BASE + "/users/" + userId + "/permissions", adminToken,
                "{\"permissions\":{\"rootA\":[\"READ\",\"DELETE\"]}}");
        assertThat(grant.statusCode()).isEqualTo(200);
        Files.createDirectories(ROOT_B.resolve(dir));
        Files.writeString(ROOT_B.resolve(dir + "/b.txt"), "b");
        assertThat(send("POST", API_BASE + "/files/batch-delete", token,
                "{\"recursive\":true,\"items\":[{\"root\":\"rootA\",\"path\":\"" + dir + "\"},"
                        + "{\"root\":\"rootB\",\"path\":\"" + dir + "\"}]}").statusCode()).isEqualTo(403);
        assertThat(Files.exists(ROOT_A.resolve(dir + "/sub/file.txt"))).isTrue();
        assertThat(Files.exists(ROOT_B.resolve(dir + "/b.txt"))).isTrue();

        // 仅操作 rootA 时递归批量删除成功
        HttpResponse<String> ok = send("POST", API_BASE + "/files/batch-delete", token,
                "{\"recursive\":true,\"items\":[{\"root\":\"rootA\",\"path\":\"" + dir + "\"}]}");
        assertThat(ok.statusCode()).isEqualTo(200);
        assertThat(ok.body()).contains("\"failed\":[]");
        assertThat(Files.exists(ROOT_A.resolve(dir))).isFalse();
        assertThat(Files.exists(ROOT_B.resolve(dir + "/b.txt"))).isTrue();
    }

    @Test
    void userManagementGuardsAndPasswordFlowsWork() throws Exception {
        String adminToken = adminToken();
        long adminId = currentUserId(adminToken);
        assertThat(send("DELETE", API_BASE + "/users/" + adminId, adminToken, null).statusCode()).isEqualTo(409);
        assertThat(send("PUT", API_BASE + "/users/" + adminId, adminToken,
                "{\"displayName\":\"管理员\",\"role\":\"USER\",\"enabled\":true}").statusCode()).isEqualTo(409);
        assertThat(send("PUT", API_BASE + "/users/" + adminId, adminToken,
                "{\"displayName\":\"管理员\",\"role\":\"ADMIN\",\"enabled\":false}").statusCode()).isEqualTo(409);

        String suffix = String.valueOf(System.nanoTime() % 100_000_000L);
        String username = "pwd" + suffix;
        long userId = createUser(adminToken, username, "old-pass", "{\"rootA\":[\"READ\"]}");
        String oldToken = extractToken(login(username, "old-pass").body());

        assertThat(send("POST", API_BASE + "/users/" + userId + "/reset-password", adminToken,
                "{\"password\":\"reset-pass\"}").statusCode()).isEqualTo(204);
        assertThat(send("GET", "/api/auth/me", oldToken, null).statusCode()).isEqualTo(401);
        assertThat(login(username, "old-pass").statusCode()).isEqualTo(401);
        String resetToken = extractToken(login(username, "reset-pass").body());

        assertThat(send("POST", "/api/auth/change-password", resetToken,
                "{\"currentPassword\":\"reset-pass\",\"newPassword\":\"changed-pass\"}").statusCode()).isEqualTo(204);
        assertThat(login(username, "reset-pass").statusCode()).isEqualTo(401);
        assertThat(login(username, "changed-pass").statusCode()).isEqualTo(200);

        HttpResponse<String> invalidPerm = send("PUT", API_BASE + "/users/" + userId + "/permissions", adminToken,
                "{\"permissions\":{\"missingRoot\":[\"READ\"]}}");
        assertThat(invalidPerm.statusCode()).isEqualTo(400);
        assertThat(send("POST", API_BASE + "/users", adminToken,
                "{\"username\":\"x\",\"password\":\"1234\"}").statusCode()).isEqualTo(400);
        assertThat(send("POST", API_BASE + "/users", adminToken,
                "{\"username\":\"" + username + "\",\"password\":\"1234\"}").statusCode()).isEqualTo(409);
    }

    @Test
    void publicKeyEnrollmentAndChallengeLoginWork() throws Exception {
        String adminToken = adminToken();
        String suffix = String.valueOf(System.nanoTime() % 100_000_000L);
        String username = "keyuser" + suffix;
        long userId = createUser(adminToken, username, "key-pass", "{\"rootA\":[\"READ\"]}");
        String passwordToken = extractToken(login(username, "key-pass").body());

        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair keyPair = generator.generateKeyPair();
        String publicKey = Base64.getEncoder().encodeToString(keyPair.getPublic().getEncoded());

        // 未登录不能绑定密钥；非法公钥返回 400
        assertThat(send("POST", "/api/auth/keys", null,
                "{\"name\":\"pc\",\"publicKey\":\"" + publicKey + "\"}").statusCode()).isEqualTo(401);
        assertThat(send("POST", "/api/auth/keys", passwordToken,
                "{\"name\":\"bad\",\"publicKey\":\"AAAA\"}").statusCode()).isEqualTo(400);

        HttpResponse<String> registered = send("POST", "/api/auth/keys", passwordToken,
                "{\"name\":\"测试电脑\",\"publicKey\":\"" + publicKey + "\"}");
        assertThat(registered.statusCode()).isEqualTo(201);
        assertThat(registered.body())
                .contains("\"name\":\"测试电脑\"")
                .contains("\"algorithm\":\"EC-P256-SHA256\"")
                .doesNotContain(publicKey);
        long keyId = extractLong(registered.body(), "id");
        assertThat(extractString(registered.body(), "fingerprint")).hasSize(64);
        assertThat(send("POST", "/api/auth/keys", passwordToken,
                "{\"name\":\"duplicate\",\"publicKey\":\"" + publicKey + "\"}").statusCode()).isEqualTo(409);
        assertThat(send("GET", "/api/auth/keys", passwordToken, null).body()).contains("\"id\":" + keyId);

        // 其他用户不能绑定同一个公钥
        String other = "keyother" + suffix;
        createUser(adminToken, other, "other-pass", "{\"rootA\":[\"READ\"]}");
        String otherToken = extractToken(login(other, "other-pass").body());
        assertThat(send("POST", "/api/auth/keys", otherToken,
                "{\"name\":\"steal\",\"publicKey\":\"" + publicKey + "\"}").statusCode()).isEqualTo(409);
        assertThat(send("GET", "/api/auth/keys", otherToken, null).body()).isEqualTo("[]");

        // 错误签名不能登录，且挑战会被消耗
        String wrongBody = signedKeyLoginBody(username, keyId, keyPair.getPrivate(), "wrong-signature");
        assertThat(send("POST", "/api/auth/keys/login", null, wrongBody).statusCode()).isEqualTo(401);

        // 正确签名登录成功，挑战不可重放
        String loginBody = signedKeyLoginBody(username, keyId, keyPair.getPrivate(), null);
        HttpResponse<String> keyLogin = send("POST", "/api/auth/keys/login", null, loginBody);
        assertThat(keyLogin.statusCode()).isEqualTo(200);
        String keyToken = extractToken(keyLogin.body());
        assertThat(send("GET", "/api/auth/me", keyToken, null).statusCode()).isEqualTo(200);
        assertThat(send("POST", "/api/auth/keys/login", null, loginBody).statusCode()).isEqualTo(401);

        // 删除密钥：该密钥登录的会话立即失效，密码会话保留
        assertThat(send("DELETE", "/api/auth/keys/" + keyId, passwordToken, null).statusCode()).isEqualTo(204);
        assertThat(send("GET", "/api/auth/me", keyToken, null).statusCode()).isEqualTo(401);
        assertThat(send("GET", "/api/auth/me", passwordToken, null).statusCode()).isEqualTo(200);

        // 重新绑定后管理员可清除该用户全部密钥，普通用户无权清除
        HttpResponse<String> reRegistered = send("POST", "/api/auth/keys", passwordToken,
                "{\"name\":\"测试电脑 2\",\"publicKey\":\"" + publicKey + "\"}");
        assertThat(reRegistered.statusCode()).isEqualTo(201);
        long secondKeyId = extractLong(reRegistered.body(), "id");
        assertThat(send("DELETE", API_BASE + "/users/" + userId + "/keys", passwordToken, null).statusCode())
                .isEqualTo(403);
        assertThat(send("DELETE", API_BASE + "/users/" + userId + "/keys", adminToken, null).statusCode())
                .isEqualTo(204);
        assertThat(send("GET", "/api/auth/keys", passwordToken, null).body()).isEqualTo("[]");

        // 禁用用户后即使密钥正确也不能登录
        long thirdKeyId = extractLong(send("POST", "/api/auth/keys", passwordToken,
                "{\"name\":\"测试电脑 3\",\"publicKey\":\"" + publicKey + "\"}").body(), "id");
        assertThat(thirdKeyId).isPositive();
        assertThat(send("PUT", API_BASE + "/users/" + userId, adminToken,
                "{\"displayName\":\"" + username + "\",\"role\":\"USER\",\"enabled\":false}")
                .statusCode()).isEqualTo(200);
        String disabledLoginBody = signedKeyLoginBody(username, thirdKeyId, keyPair.getPrivate(), null);
        assertThat(send("POST", "/api/auth/keys/login", null, disabledLoginBody).statusCode()).isEqualTo(403);
        assertThat(secondKeyId).isPositive();
    }

    @Test
    void auditLogAndStorageOverviewAreAdminOnlyAndLoginOutcomesAreAudited() throws Exception {
        String adminToken = adminToken();
        String suffix = String.valueOf(System.nanoTime() % 100_000_000L);
        String reader = "auditreader" + suffix;
        createUser(adminToken, reader, "reader-pass", "{\"rootA\":[\"READ\"]}");
        String readerToken = extractToken(login(reader, "reader-pass").body());

        // 普通用户不能查看审计日志与存储面板
        assertThat(send("GET", API_BASE + "/audit", readerToken, null).statusCode()).isEqualTo(403);
        assertThat(send("GET", API_BASE + "/storage/overview", readerToken, null).statusCode()).isEqualTo(403);

        // 失败登录与成功登录都应写入审计日志
        assertThat(login(reader, "wrong-pass").statusCode()).isEqualTo(401);
        HttpResponse<String> audit = send("GET", API_BASE + "/audit?action=LOGIN&actor=" + reader, adminToken, null);
        assertThat(audit.statusCode()).isEqualTo(200);
        assertThat(audit.body())
                .contains("\"action\":\"LOGIN\"")
                .contains("\"outcome\":\"SUCCESS\"")
                .contains("\"outcome\":\"FAILURE\"")
                .contains("\"actor\":\"" + reader + "\"");

        // 管理员可访问存储面板
        HttpResponse<String> storage = send("GET", API_BASE + "/storage/overview", adminToken, null);
        assertThat(storage.statusCode()).isEqualTo(200);
        assertThat(storage.body()).contains("\"roots\"").contains("\"totals\"");
    }

    private String signedKeyLoginBody(String username, long keyId, PrivateKey privateKey, String forcedSignature)
            throws Exception {
        HttpResponse<String> challengeResp = send("POST", "/api/auth/keys/challenge", null,
                "{\"username\":\"" + username + "\",\"keyId\":" + keyId + "}");
        assertThat(challengeResp.statusCode()).isEqualTo(200);
        String challengeId = extractString(challengeResp.body(), "challengeId");
        String challenge = extractString(challengeResp.body(), "challenge");
        String signature;
        if (forcedSignature != null) {
            signature = forcedSignature;
        } else {
            Signature signer = Signature.getInstance("SHA256withECDSA");
            signer.initSign(privateKey);
            signer.update(AuthService.keyLoginPayload(challengeId, challenge));
            signature = Base64.getEncoder().encodeToString(signer.sign());
        }
        return "{\"username\":\"" + username + "\",\"keyId\":" + keyId
                + ",\"challengeId\":\"" + challengeId + "\",\"signature\":\"" + signature + "\"}";
    }

    private String adminToken() throws Exception {
        return extractToken(login("admin", "admin-pass").body());
    }

    private long createUser(String adminToken, String username, String password, String permissionsJson) throws Exception {
        HttpResponse<String> created = send("POST", API_BASE + "/users", adminToken,
                "{\"username\":\"" + username + "\",\"displayName\":\"" + username
                        + "\",\"password\":\"" + password + "\",\"role\":\"USER\",\"enabled\":true,"
                        + "\"permissions\":" + permissionsJson + "}");
        assertThat(created.statusCode()).isEqualTo(201);
        Matcher matcher = ID_PATTERN.matcher(created.body());
        assertThat(matcher.find()).isTrue();
        return Long.parseLong(matcher.group(1));
    }

    private long currentUserId(String token) throws Exception {
        HttpResponse<String> me = send("GET", "/api/auth/me", token, null);
        Matcher matcher = ID_PATTERN.matcher(me.body());
        assertThat(matcher.find()).isTrue();
        return Long.parseLong(matcher.group(1));
    }

    private HttpResponse<String> login(String username, String password) throws Exception {
        return send("POST", "/api/auth/login", null,
                "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        return sendWithHeaders(method, path, token, body);
    }

    private HttpResponse<String> sendWithHeaders(String method, String path, String token, String body,
                                                 String... extraHeaders) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        for (int i = 0; i + 1 < extraHeaders.length; i += 2) {
            builder.header(extraHeaders[i], extraHeaders[i + 1]);
        }
        if (body != null) {
            builder.header("Content-Type", "application/json");
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        } else {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String extractToken(String body) {
        Matcher matcher = TOKEN_PATTERN.matcher(body);
        assertThat(matcher.find()).as("响应中应包含 token: " + body).isTrue();
        return matcher.group(1);
    }

    private static String extractString(String body, String field) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
        assertThat(matcher.find()).as("响应中应包含字段 " + field + ": " + body).isTrue();
        return matcher.group(1);
    }

    private static long extractLong(String body, String field) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*(\\d+)").matcher(body);
        assertThat(matcher.find()).as("响应中应包含数字字段 " + field + ": " + body).isTrue();
        return Long.parseLong(matcher.group(1));
    }

    private static String extractCode(String body) {
        Matcher matcher = CODE_PATTERN.matcher(body);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-auth-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}