package cn.com.kingshine.downloadservice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import cn.com.kingshine.downloadservice.store.DownloadLinkStore;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "download.store.type=h2",
        "download.api-token=test-token",
        "download.cleanup.enabled=false",
        "download.upload.chunk-size=1MB",
        "download.upload.max-file-size=2GB",
        "download.dynamic-roots.enabled=true"
})
class DynamicRootApiTest {

    private static final String API_BASE = "/api/admin";
    private static final Pattern CODE_PATTERN = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern UPLOAD_ID_PATTERN = Pattern.compile("\"uploadId\"\\s*:\\s*\"([0-9a-f]{32})\"");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path STATIC_ROOT = WORK.resolve("static-root");
    private static final Path CONFIG_FILE = WORK.resolve("config/dynamic-roots.yml").toAbsolutePath().normalize();

    static {
        try {
            Files.createDirectories(STATIC_ROOT);
            Files.createDirectories(WORK.resolve("db"));
            Files.writeString(STATIC_ROOT.resolve("static.txt"), "static");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @LocalServerPort
    int port;

    @Autowired
    DownloadLinkStore store;

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("download.store.h2.path", () -> WORK.resolve("db/download").toString());
        registry.add("download.roots[0].name", () -> "rootA");
        registry.add("download.roots[0].path", STATIC_ROOT::toString);
        registry.add("download.dynamic-roots.file", CONFIG_FILE::toString);
    }

    @Test
    void dynamicRootLifecyclePersistsInvalidatesLinksAndCleansUploads() throws Exception {
        String mediaRoot = "media" + (System.nanoTime() % 100_000_000L);
        Path one = Files.createTempDirectory(WORK, "dynamic-one-");
        Path two = Files.createTempDirectory(WORK, "dynamic-two-");
        byte[] oneContent = "content-one".getBytes(StandardCharsets.UTF_8);
        byte[] twoContent = "content-two".getBytes(StandardCharsets.UTF_8);
        Files.write(one.resolve("data.bin"), oneContent);
        Files.write(two.resolve("data2.bin"), twoContent);

        // 静态目录只读；可查询动态配置开关与文件位置
        HttpResponse<String> options = send("GET", API_BASE + "/roots/options", null);
        assertThat(options.statusCode()).isEqualTo(200);
        assertThat(options.body()).contains("\"dynamicEnabled\":true");
        assertThat(options.body()).contains(escapeJson(CONFIG_FILE.toString()));

        HttpResponse<String> initialRoots = send("GET", API_BASE + "/roots", null);
        assertThat(initialRoots.statusCode()).isEqualTo(200);
        assertThat(initialRoots.body()).contains("\"name\":\"rootA\"");
        assertThat(initialRoots.body()).contains("\"source\":\"static\"");
        assertThat(initialRoots.body()).contains("\"editable\":false");

        assertThat(send("PUT", API_BASE + "/roots/rootA", "{\"path\":\"" + escapeJson(two.toString()) + "\"}").statusCode())
                .isEqualTo(403);
        assertThat(send("DELETE", API_BASE + "/roots/rootA", null).statusCode()).isEqualTo(403);

        // 新增动态目录并持久化到 ./config 下的配置文件
        HttpResponse<String> add = send("POST", API_BASE + "/roots",
                "{\"name\":\"" + mediaRoot + "\",\"path\":\"" + escapeJson(one.toString())
                        + "\",\"missingPolicy\":\"fail\"}");
        assertThat(add.statusCode()).as("新增动态目录响应: %s", add.body()).isEqualTo(201);
        assertThat(add.body()).contains("\"action\":\"created\"");
        assertThat(add.body()).contains("\"source\":\"dynamic\"");
        assertThat(add.body()).contains("\"editable\":true");
        assertThat(add.body()).contains("\"missingPolicy\":\"fail\"");
        assertThat(Files.isRegularFile(CONFIG_FILE)).isTrue();
        assertThat(Files.readString(CONFIG_FILE)).contains(mediaRoot);

        HttpResponse<String> rootsAfterAdd = send("GET", API_BASE + "/roots", null);
        assertThat(rootsAfterAdd.body()).contains("\"name\":\"" + mediaRoot + "\"");
        HttpResponse<String> browse = send("GET", API_BASE + "/files?root=" + mediaRoot + "&path=", null);
        assertThat(browse.statusCode()).isEqualTo(200);
        assertThat(browse.body()).contains("data.bin");

        String oldCode = registerLink(mediaRoot, "data.bin");
        HttpResponse<byte[]> oldDownload = getBytes("/d/" + oldCode);
        assertThat(oldDownload.statusCode()).isEqualTo(200);
        assertThat(oldDownload.body()).isEqualTo(oneContent);

        // 在旧目录创建一个未完成上传任务
        HttpResponse<String> initUpload = send("POST", API_BASE + "/uploads",
                "{\"root\":\"" + mediaRoot + "\",\"targetPath\":\"pending\",\"fileName\":\"unfinished.bin\",\"size\":2097152}");
        assertThat(initUpload.statusCode()).isEqualTo(201);
        String oldUploadId = extract(UPLOAD_ID_PATTERN, initUpload.body());
        byte[] firstPart = new byte[1024 * 1024];
        Arrays.fill(firstPart, (byte) 7);
        HttpResponse<String> uploadPart = sendBytes("PUT",
                API_BASE + "/uploads/" + oldUploadId + "/parts/0", firstPart, null, null);
        assertThat(uploadPart.statusCode()).isEqualTo(200);
        assertThat(Files.isDirectory(one.resolve(".download-service/uploads/" + oldUploadId))).isTrue();

        // 修改路径：旧链接立即失效，映射删除，旧目录上传临时文件清理，业务文件保留
        HttpResponse<String> update = send("PUT", API_BASE + "/roots/" + mediaRoot,
                "{\"path\":\"" + escapeJson(two.toString()) + "\",\"missingPolicy\":\"create\"}");
        assertThat(update.statusCode()).isEqualTo(200);
        assertThat(update.body()).contains("\"action\":\"updated\"");
        assertThat(extractInt(update.body(), "invalidatedLinks")).isGreaterThanOrEqualTo(1);
        assertThat(extractInt(update.body(), "removedUploadSessions")).isGreaterThanOrEqualTo(1);
        assertThat(update.body()).contains("warnings\":[]");
        assertThat(update.body()).contains("\"missingPolicy\":\"create\"");
        assertThat(update.body()).contains(escapeJson(two.toRealPath().toString()));

        assertThat(store.find(oldCode)).isEmpty();
        assertThat(getBytes("/d/" + oldCode).statusCode()).isEqualTo(404);
        assertThat(send("GET", API_BASE + "/uploads/" + oldUploadId, null).statusCode()).isEqualTo(404);
        assertThat(Files.exists(one.resolve(".download-service/uploads"))).isFalse();
        assertThat(Files.readAllBytes(one.resolve("data.bin"))).isEqualTo(oneContent);

        HttpResponse<String> rootsAfterUpdate = send("GET", API_BASE + "/roots", null);
        assertThat(rootsAfterUpdate.body()).contains("\"name\":\"" + mediaRoot + "\"");
        assertThat(rootsAfterUpdate.body()).contains(escapeJson(two.toRealPath().toString()));
        HttpResponse<String> browseAfterUpdate = send("GET", API_BASE + "/files?root=" + mediaRoot + "&path=", null);
        assertThat(browseAfterUpdate.statusCode()).isEqualTo(200);
        assertThat(browseAfterUpdate.body()).contains("data2.bin");
        assertThat(browseAfterUpdate.body()).doesNotContain("data.bin");
        assertThat(Files.readString(CONFIG_FILE)).contains(mediaRoot);

        String newCode = registerLink(mediaRoot, "data2.bin");
        HttpResponse<byte[]> newDownload = getBytes("/d/" + newCode);
        assertThat(newDownload.statusCode()).isEqualTo(200);
        assertThat(newDownload.body()).isEqualTo(twoContent);

        // 新路径也创建一个未完成上传任务，随后删除动态目录
        HttpResponse<String> initUpload2 = send("POST", API_BASE + "/uploads",
                "{\"root\":\"" + mediaRoot + "\",\"targetPath\":\"pending2\",\"fileName\":\"unfinished2.bin\",\"size\":1024}");
        assertThat(initUpload2.statusCode()).isEqualTo(201);
        String newUploadId = extract(UPLOAD_ID_PATTERN, initUpload2.body());
        assertThat(Files.isDirectory(two.resolve(".download-service/uploads/" + newUploadId))).isTrue();

        HttpResponse<String> delete = send("DELETE", API_BASE + "/roots/" + mediaRoot, null);
        assertThat(delete.statusCode()).isEqualTo(200);
        assertThat(delete.body()).contains("\"action\":\"deleted\"");
        assertThat(delete.body()).contains("\"root\":null");
        assertThat(extractInt(delete.body(), "invalidatedLinks")).isGreaterThanOrEqualTo(1);
        assertThat(extractInt(delete.body(), "removedUploadSessions")).isGreaterThanOrEqualTo(1);
        assertThat(delete.body()).contains("warnings\":[]");

        assertThat(store.find(newCode)).isEmpty();
        assertThat(getBytes("/d/" + newCode).statusCode()).isEqualTo(404);
        assertThat(send("GET", API_BASE + "/uploads/" + newUploadId, null).statusCode()).isEqualTo(404);
        assertThat(Files.exists(two.resolve(".download-service/uploads"))).isFalse();
        assertThat(Files.readAllBytes(two.resolve("data2.bin"))).isEqualTo(twoContent);

        HttpResponse<String> rootsAfterDelete = send("GET", API_BASE + "/roots", null);
        assertThat(rootsAfterDelete.body()).doesNotContain("\"name\":\"" + mediaRoot + "\"");
        assertThat(send("GET", API_BASE + "/files?root=" + mediaRoot + "&path=", null).statusCode()).isEqualTo(400);
        assertThat(Files.readString(CONFIG_FILE)).doesNotContain(mediaRoot);
    }

    @Test
    void dynamicRootValidationAndFailurePathsKeepExistingState() throws Exception {
        String validRoot = "valid" + (System.nanoTime() % 100_000_000L);
        Path existing = Files.createTempDirectory(WORK, "validation-valid-");
        Files.writeString(existing.resolve("keep.txt"), "keep");
        Path missing = WORK.resolve("validation-missing-" + System.nanoTime());

        // 缺失目录策略：fail / ignore 拒绝新增；create 自动创建
        assertThat(send("POST", API_BASE + "/roots",
                "{\"name\":\"missingFail\",\"path\":\"" + escapeJson(missing.toString()) + "\",\"missingPolicy\":\"fail\"}").statusCode())
                .isEqualTo(400);
        assertThat(send("POST", API_BASE + "/roots",
                "{\"name\":\"missingIgnore\",\"path\":\"" + escapeJson(missing.toString()) + "\",\"missingPolicy\":\"ignore\"}").statusCode())
                .isEqualTo(400);
        assertThat(missing).doesNotExist();

        HttpResponse<String> created = send("POST", API_BASE + "/roots",
                "{\"name\":\"createdRoot\",\"path\":\"" + escapeJson(missing.toString()) + "\",\"missingPolicy\":\"create\"}");
        assertThat(created.statusCode()).isEqualTo(201);
        assertThat(missing).isDirectory();
        assertThat(send("DELETE", API_BASE + "/roots/createdRoot", null).statusCode()).isEqualTo(200);
        assertThat(missing).isDirectory(); // 删除动态目录配置不会删除共享目录下的业务目录

        // 非法参数与冲突
        assertThat(send("POST", API_BASE + "/roots",
                "{\"name\":\"badPolicy\",\"path\":\"" + escapeJson(existing.toString()) + "\",\"missingPolicy\":\"skip\"}").statusCode())
                .isEqualTo(400);
        assertThat(send("POST", API_BASE + "/roots",
                "{\"name\":\"rootA\",\"path\":\"" + escapeJson(existing.toString()) + "\",\"missingPolicy\":\"fail\"}").statusCode())
                .isEqualTo(409);
        assertThat(send("POST", API_BASE + "/roots",
                "{\"name\":\"bad/name\",\"path\":\"" + escapeJson(existing.toString()) + "\",\"missingPolicy\":\"fail\"}").statusCode())
                .isEqualTo(400);
        assertThat(send("POST", API_BASE + "/roots", "{\"name\":\"\",\"path\":\"\",\"missingPolicy\":\"fail\"}").statusCode())
                .isEqualTo(400);
        assertThat(send("PUT", API_BASE + "/roots/notExists",
                "{\"path\":\"" + escapeJson(existing.toString()) + "\",\"missingPolicy\":\"fail\"}").statusCode())
                .isEqualTo(404);
        assertThat(send("DELETE", API_BASE + "/roots/notExists", null).statusCode()).isEqualTo(404);

        HttpResponse<String> add = send("POST", API_BASE + "/roots",
                "{\"name\":\"" + validRoot + "\",\"path\":\"" + escapeJson(existing.toString()) + "\",\"missingPolicy\":\"fail\"}");
        assertThat(add.statusCode()).isEqualTo(201);
        assertThat(send("POST", API_BASE + "/roots",
                "{\"name\":\"" + validRoot + "\",\"path\":\"" + escapeJson(existing.toString()) + "\",\"missingPolicy\":\"fail\"}").statusCode())
                .isEqualTo(409);
        Path another = Files.createTempDirectory(WORK, "validation-another-");
        assertThat(send("POST", API_BASE + "/roots",
                "{\"name\":\"" + validRoot + "x\",\"path\":\"" + escapeJson(existing.toString()) + "\",\"missingPolicy\":\"fail\"}").statusCode())
                .isEqualTo(409);

        // 修改失败时保留旧配置和旧链接（目标目录不存在时即使 ignore 也拒绝）
        Path stillMissing = WORK.resolve("validation-still-missing-" + System.nanoTime());
        String code = registerLink(validRoot, "keep.txt");
        assertThat(getBytes("/d/" + code).statusCode()).isEqualTo(200);
        HttpResponse<String> badUpdate = send("PUT", API_BASE + "/roots/" + validRoot,
                "{\"path\":\"" + escapeJson(stillMissing.toString()) + "\",\"missingPolicy\":\"ignore\"}");
        assertThat(badUpdate.statusCode()).as("修改失败响应: %s", badUpdate.body()).isEqualTo(400);

        assertThat(store.find(code)).isPresent();
        assertThat(getBytes("/d/" + code).statusCode()).isEqualTo(200);
        HttpResponse<String> roots = send("GET", API_BASE + "/roots", null);
        assertThat(roots.body()).contains("\"name\":\"" + validRoot + "\"");
        assertThat(roots.body()).contains(escapeJson(existing.toRealPath().toString()));
        assertThat(Files.readString(CONFIG_FILE)).contains(validRoot);

        // 清理动态目录及其链接
        assertThat(send("DELETE", API_BASE + "/roots/" + validRoot, null).statusCode()).isEqualTo(200);
        assertThat(store.find(code)).isEmpty();
        assertThat(another).isDirectory();
    }

    private String registerLink(String root, String path) throws Exception {
        String body = "{\"root\":\"" + escapeJson(root) + "\",\"path\":\"" + escapeJson(path) + "\"}";
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + "/api/download-links"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("X-API-Key", "test-token")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).as("注册链接响应: %s", response.body()).isEqualTo(201);
        return extract(CODE_PATTERN, response.body());
    }

    private HttpResponse<String> send(String method, String path, String jsonBody) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(15));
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

    private HttpResponse<String> sendBytes(String method, String path, byte[] body, String header, String value) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(15))
                .method(method, HttpRequest.BodyPublishers.ofByteArray(body));
        if (header != null) {
            builder.header(header, value);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<byte[]> getBytes(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + port;
    }

    private static String extract(Pattern pattern, String json) {
        Matcher matcher = pattern.matcher(json);
        assertThat(matcher.find()).as("JSON 中应匹配 %s: %s", pattern, json).isTrue();
        return matcher.group(1);
    }

    private static int extractInt(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*(\\d+)").matcher(json);
        assertThat(matcher.find()).as("JSON 中应包含整数 %s: %s", field, json).isTrue();
        return Integer.parseInt(matcher.group(1));
    }

    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("download-service-dynamic-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}