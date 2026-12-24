package cn.com.kingshine.downloadservice;

import cn.com.kingshine.downloadservice.domain.DownloadLink;
import cn.com.kingshine.downloadservice.store.DownloadLinkStore;
import cn.com.kingshine.downloadservice.support.MutableClock;
import cn.com.kingshine.downloadservice.support.TestClockConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "download.api-token=test-token",
        "download.base-url=https://files.example.test/",
        "download.expire.default-ttl=2h",
        "download.expire.max-ttl=6h",
        "download.cleanup.enabled=false",
        "download.stream.enable-speed-limit=false"
})
@Import(TestClockConfig.class)
abstract class AbstractDownloadApiTest {

    private static final Pattern CODE_PATTERN = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");
    private static final String API_KEY = "test-token";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @LocalServerPort
    protected int port;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected DownloadLinkStore store;

    protected abstract Path rootA();

    protected abstract Path rootB();

    protected abstract boolean physicallyDeletesExpiredRecords();

    @BeforeEach
    void resetClock() {
        clock.setInstant(Instant.now());
    }

    @Test
    void registerAndDownloadFullFile() throws Exception {
        byte[] content = deterministicBytes(4096);
        Path file = writeFile(rootA(), "docs/年度报告.txt", content);
        String md5 = md5Hex(content);

        HttpResponse<String> registerResponse = register(API_KEY,
                registerBody("rootA", "docs/年度报告.txt", "年度报告.txt", md5, 3600L));
        assertThat(registerResponse.statusCode()).isEqualTo(201);
        String code = extractCode(registerResponse.body());
        assertThat(code).matches("[0-9A-Za-z]{10}");
        assertThat(registerResponse.body()).contains("\"url\":\"https://files.example.test/d/" + code + "\"");

        DownloadLink saved = store.find(code).orElseThrow();
        assertThat(saved.root()).isEqualTo("rootA");
        assertThat(saved.relativePath()).isEqualTo("docs/年度报告.txt");
        assertThat(saved.md5()).isEqualTo(md5);
        assertThat(saved.fileSize()).isEqualTo(content.length);
        assertThat(saved.expireAt()).isEqualTo(clock.instant().truncatedTo(ChronoUnit.MILLIS).plusSeconds(3600));

        HttpResponse<byte[]> download = get("/d/" + code);
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).isEqualTo(content);
        assertThat(download.headers().firstValue("Content-Length")).contains(String.valueOf(content.length));
        assertThat(download.headers().firstValue("Accept-Ranges")).contains("bytes");
        assertThat(download.headers().firstValue("ETag")).contains("\"" + md5 + "\"");
        assertThat(download.headers().firstValue("Cache-Control")).hasValueSatisfying(v -> assertThat(v).contains("no-store"));
        assertThat(download.headers().firstValue("X-Content-Type-Options")).contains("nosniff");
        assertThat(download.headers().firstValue("Content-Disposition")).hasValueSatisfying(v -> {
            assertThat(v).startsWith("attachment");
            assertThat(v).contains("filename*=UTF-8''");
            assertThat(v).contains("%E5%B9%B4%E5%BA%A6%E6%8A%A5%E5%91%8A.txt");
        });
        assertThat(Files.exists(file)).isTrue();
    }

    @Test
    void headReturnsHeadersWithoutBody() throws Exception {
        byte[] content = deterministicBytes(1500);
        writeFile(rootA(), "head.bin", content);
        String code = registerOk("rootA", "head.bin", null, null);

        HttpResponse<byte[]> head = head("/d/" + code);
        assertThat(head.statusCode()).isEqualTo(200);
        assertThat(head.body()).isEmpty();
        assertThat(head.headers().firstValue("Content-Length")).contains("1500");
        assertThat(head.headers().firstValue("Accept-Ranges")).contains("bytes");
        assertThat(head.headers().firstValue("Content-Disposition")).isPresent();
    }

    @Test
    void rangeRequestsSupportResume() throws Exception {
        byte[] content = deterministicBytes(1000);
        writeFile(rootA(), "range.bin", content);
        String etag = "\"" + md5Hex(content) + "\"";
        HttpResponse<String> registered = register(API_KEY,
                registerBody("rootA", "range.bin", null, md5Hex(content), null));
        assertThat(registered.statusCode()).isEqualTo(201);
        String code = extractCode(registered.body());
        String path = "/d/" + code;

        assertRange(path, "bytes=0-99", 206, 0, 99, content, null, null);
        assertRange(path, "bytes=100-199", 206, 100, 199, content, null, null);
        assertRange(path, "bytes=900-", 206, 900, 999, content, null, null);
        assertRange(path, "bytes=-50", 206, 950, 999, content, null, null);
        assertRange(path, "bytes=990-2000", 206, 990, 999, content, null, null);
        assertRange(path, "bytes=0-99", 206, 0, 99, content, "If-Range", etag);

        HttpResponse<byte[]> unsatisfiable = get(path, "Range", "bytes=1000-");
        assertThat(unsatisfiable.statusCode()).isEqualTo(416);
        assertThat(unsatisfiable.headers().firstValue("Content-Range")).contains("bytes */1000");

        HttpResponse<byte[]> invalidRange = get(path, "Range", "bytes=abc");
        assertThat(invalidRange.statusCode()).isEqualTo(200);
        assertThat(invalidRange.body()).isEqualTo(content);

        HttpResponse<byte[]> multiRange = get(path, "Range", "bytes=0-9,20-29");
        assertThat(multiRange.statusCode()).isEqualTo(200);
        assertThat(multiRange.body()).isEqualTo(content);

        HttpResponse<byte[]> staleIfRange = get(path, "Range", "bytes=0-99", "If-Range", "\"stale-etag\"");
        assertThat(staleIfRange.statusCode()).isEqualTo(200);
        assertThat(staleIfRange.body()).isEqualTo(content);
    }

    @Test
    void multipleConfiguredRootsAreResolvable() throws Exception {
        byte[] content = deterministicBytes(300);
        writeFile(rootB(), "nested/from-b.dat", content);
        String code = registerOk("rootB", "nested/from-b.dat", null, null);

        HttpResponse<byte[]> download = get("/d/" + code);
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).isEqualTo(content);

        // 配置了多个 root 时不允许省略 root
        HttpResponse<String> missingRoot = register(API_KEY, registerBody(null, "nested/from-b.dat", null, null, null));
        assertThat(missingRoot.statusCode()).isEqualTo(400);
    }

    @Test
    void deleteByRootOnlyInvalidatesLinksOfThatRoot() throws Exception {
        writeFile(rootA(), "by-root-a.bin", deterministicBytes(128));
        writeFile(rootB(), "by-root-b.bin", deterministicBytes(256));
        String codeA = registerOk("rootA", "by-root-a.bin", null, null);
        String codeB = registerOk("rootB", "by-root-b.bin", null, null);

        int removed = store.deleteByRoot("rootA");
        assertThat(removed).isGreaterThanOrEqualTo(1);
        assertThat(store.find(codeA)).isEmpty();
        assertThat(store.find(codeB)).isPresent();
        assertThat(get("/d/" + codeA).statusCode()).isEqualTo(404);
        assertThat(get("/d/" + codeB).statusCode()).isEqualTo(200);

        store.delete(codeB);
    }

    @Test
    void registrationValidatesAuthPathFileAndParameters() throws Exception {
        byte[] content = deterministicBytes(64);
        writeFile(rootA(), "ok.bin", content);
        Path outside = rootA().getParent().resolve("outside.txt");
        Files.write(outside, content);

        assertThat(register(null, registerBody("rootA", "ok.bin", null, null, null)).statusCode()).isEqualTo(401);
        assertThat(register("wrong", registerBody("rootA", "ok.bin", null, null, null)).statusCode()).isEqualTo(401);
        assertThat(register(API_KEY, registerBody("rootA", "../outside.txt", null, null, null)).statusCode()).isEqualTo(400);
        assertThat(register(API_KEY, registerBody("rootA", outside.toAbsolutePath().toString(), null, null, null)).statusCode()).isEqualTo(400);
        assertThat(register(API_KEY, registerBody("rootX", "ok.bin", null, null, null)).statusCode()).isEqualTo(400);
        assertThat(register(API_KEY, registerBody("rootA", "missing.bin", null, null, null)).statusCode()).isEqualTo(404);
        assertThat(register(API_KEY, registerBody("rootA", "docs", null, null, null)).statusCode()).isEqualTo(404);
        assertThat(register(API_KEY, registerBody("rootA", "ok.bin", null, "not-md5", null)).statusCode()).isEqualTo(400);
        assertThat(register(API_KEY, registerBody("rootA", "ok.bin", null, null, 0L)).statusCode()).isEqualTo(400);
        assertThat(register(API_KEY, "{}").statusCode()).isEqualTo(400);
        assertThat(register(API_KEY, "{invalid json").statusCode()).isEqualTo(400);
        assertThat(register(API_KEY, registerBody("rootA", "ok.bin", null, null, null)).statusCode()).isEqualTo(201);
        // 路径不存在或越界的登记失败不能留下记录
        assertThat(get("/d/AAAAAAAAAA").statusCode()).isEqualTo(404);
        assertThat(get("/d/abc").statusCode()).isEqualTo(404);
    }

    @Test
    void expiryIsConfigurableDefaultedAndCapped() throws Exception {
        byte[] content = deterministicBytes(10);
        writeFile(rootA(), "ttl.bin", content);

        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        HttpResponse<String> defaultTtl = register(API_KEY, registerBody("rootA", "ttl.bin", null, null, null));
        assertThat(defaultTtl.statusCode()).isEqualTo(201);
        DownloadLink defaultLink = store.find(extractCode(defaultTtl.body())).orElseThrow();
        assertThat(defaultLink.expireAt()).isEqualTo(now.plus(Duration.ofHours(2)));

        HttpResponse<String> overMaxTtl = register(API_KEY, registerBody("rootA", "ttl.bin", null, null, 999_999L));
        assertThat(overMaxTtl.statusCode()).isEqualTo(201);
        DownloadLink cappedLink = store.find(extractCode(overMaxTtl.body())).orElseThrow();
        assertThat(cappedLink.expireAt()).isEqualTo(now.plus(Duration.ofHours(6)));
    }

    @Test
    void expiredLinkReturns404AndJdbcRecordsCanBeCleanedUp() throws Exception {
        byte[] content = deterministicBytes(20);
        writeFile(rootA(), "expire.bin", content);
        HttpResponse<String> registered = register(API_KEY, registerBody("rootA", "expire.bin", null, null, 60L));
        assertThat(registered.statusCode()).isEqualTo(201);
        String code = extractCode(registered.body());

        assertThat(get("/d/" + code).statusCode()).isEqualTo(200);

        clock.advance(Duration.ofSeconds(61));
        assertThat(get("/d/" + code).statusCode()).isEqualTo(404);
        assertThat(head("/d/" + code).statusCode()).isEqualTo(404);

        int removed = store.deleteExpired(clock.instant());
        if (physicallyDeletesExpiredRecords()) {
            assertThat(removed).isGreaterThanOrEqualTo(1);
            assertThat(store.find(code)).isEmpty();
        } else {
            assertThat(removed).isZero();
        }
    }

    @Test
    void fileChangedAfterRegistrationReturns410() throws Exception {
        writeFile(rootA(), "changing.bin", deterministicBytes(100));
        HttpResponse<String> registered = register(API_KEY, registerBody("rootA", "changing.bin", null, null, null));
        assertThat(registered.statusCode()).isEqualTo(201);
        String code = extractCode(registered.body());

        writeFile(rootA(), "changing.bin", deterministicBytes(120));
        HttpResponse<String> response = getString("/d/" + code);
        assertThat(response.statusCode()).isEqualTo(410);
        assertThat(response.body()).contains("FILE_CHANGED");
    }

    @Test
    void optionalMd5FallsBackToFileBasedEtag() throws Exception {
        byte[] content = deterministicBytes(321);
        writeFile(rootA(), "no-md5.bin", content);
        String code = registerOk("rootA", "no-md5.bin", null, null);

        HttpResponse<byte[]> download = get("/d/" + code);
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.headers().firstValue("ETag")).isPresent();
        assertThat(download.headers().firstValue("ETag").orElseThrow()).matches("\"[0-9a-f]+-[0-9a-f]+\"");
    }

    @Test
    void unknownCodeReturns404() throws Exception {
        assertThat(get("/d/ZZZZZZZZZZ").statusCode()).isEqualTo(404);
        assertThat(getString("/d/ZZZZZZZZZZ").body()).contains("NOT_FOUND");
    }

    private void assertRange(String path, String range, int expectedStatus, int start, int end,
                             byte[] fullContent, String extraHeader, String extraValue) throws Exception {
        HttpResponse<byte[]> response;
        if (extraHeader == null) {
            response = get(path, "Range", range);
        } else {
            response = get(path, "Range", range, extraHeader, extraValue);
        }
        assertThat(response.statusCode()).isEqualTo(expectedStatus);
        assertThat(response.headers().firstValue("Content-Range"))
                .contains("bytes " + start + "-" + end + "/" + fullContent.length);
        assertThat(response.headers().firstValue("Content-Length")).contains(String.valueOf(end - start + 1));
        assertThat(response.body()).isEqualTo(java.util.Arrays.copyOfRange(fullContent, start, end + 1));
    }

    protected String registerOk(String root, String path, String fileName, Long ttlSeconds) throws Exception {
        HttpResponse<String> response = register(API_KEY, registerBody(root, path, fileName, null, ttlSeconds));
        assertThat(response.statusCode()).isEqualTo(201);
        return extractCode(response.body());
    }

    private static String registerBody(String root, String path, String fileName, String md5, Long ttlSeconds) {
        StringBuilder json = new StringBuilder("{");
        if (root != null) {
            appendField(json, "root", root);
            json.append(',');
        }
        appendField(json, "path", path);
        if (fileName != null) {
            json.append(',');
            appendField(json, "fileName", fileName);
        }
        if (md5 != null) {
            json.append(',');
            appendField(json, "md5", md5);
        }
        if (ttlSeconds != null) {
            json.append(",\"ttlSeconds\":").append(ttlSeconds);
        }
        return json.append('}').toString();
    }

    private static StringBuilder appendField(StringBuilder json, String name, String value) {
        json.append('"').append(name).append("\":\"").append(escapeJson(value)).append('"');
        return json;
    }

    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String extractCode(String body) {
        Matcher matcher = CODE_PATTERN.matcher(body);
        assertThat(matcher.find()).as("响应中应包含 code: %s", body).isTrue();
        return matcher.group(1);
    }

    protected HttpResponse<String> register(String apiKey, String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + "/api/download-links"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        if (apiKey != null) {
            builder.header("X-API-Key", apiKey);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    protected HttpResponse<byte[]> get(String path, String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(10))
                .GET();
        addHeaders(builder, headers);
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    protected HttpResponse<String> getString(String path, String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(10))
                .GET();
        addHeaders(builder, headers);
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    protected HttpResponse<byte[]> head(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(10))
                .method("HEAD", HttpRequest.BodyPublishers.noBody())
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    private static void addHeaders(HttpRequest.Builder builder, String... headers) {
        for (int i = 0; i + 1 < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
    }

    protected String baseUrl() {
        return "http://127.0.0.1:" + port;
    }

    protected static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("download-service-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    protected static Path writeFile(Path root, String relativePath, byte[] content) throws IOException {
        Path file = root.resolve(relativePath);
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Files.write(file, content);
        return file;
    }

    protected static byte[] deterministicBytes(int length) {
        byte[] data = new byte[length];
        for (int i = 0; i < length; i++) {
            data[i] = (byte) (i * 31 + 7);
        }
        return data;
    }

    protected static String md5Hex(byte[] content) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(content));
    }
}