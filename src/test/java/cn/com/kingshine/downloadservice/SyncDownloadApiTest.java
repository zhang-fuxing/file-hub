package cn.com.kingshine.downloadservice;

import cn.com.kingshine.downloadservice.config.DownloadProperties;
import cn.com.kingshine.downloadservice.support.TestClockConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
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
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证下载接口是同步流式写出：即使下载耗时超过 Spring MVC 异步请求超时时间，也不会被截断。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "download.api-token=test-token",
        "download.base-url=https://files.example.test/",
        "download.expire.default-ttl=2h",
        "download.expire.max-ttl=6h",
        "download.cleanup.enabled=false",
        "download.stream.enable-speed-limit=true",
        "download.stream.bytes-per-second=2000",
        "download.stream.buffer-size=1024B",
        "spring.mvc.async.request-timeout=50ms"
})
@Import(TestClockConfig.class)
class SyncDownloadApiTest {

    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT = WORK.resolve("syncRoot");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private static final Pattern CODE_PATTERN = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");

    @LocalServerPort
    private int port;

    @Autowired
    private DownloadProperties properties;

    static {
        try {
            Files.createDirectories(ROOT);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("download.store.type", () -> "sqlite");
        registry.add("download.store.sqlite.path", () -> WORK.resolve("db/download.db").toString());
        registry.add("download.roots[0].name", () -> "syncRoot");
        registry.add("download.roots[0].path", () -> ROOT.toString());
    }

    @Test
    void slowDownloadIsNotInterruptedByAsyncRequestTimeout() throws Exception {
        byte[] content = new byte[2048];
        for (int i = 0; i < content.length; i++) {
            content[i] = (byte) (i * 13 + 5);
        }
        Files.write(ROOT.resolve("slow.bin"), content);
        assertThat(properties.getStream().isEnableSpeedLimit()).isTrue();
        assertThat(properties.getStream().getBytesPerSecond()).isEqualTo(2000L);
        assertThat(properties.getStream().getBufferSize().toBytes()).isEqualTo(1024L);

        HttpRequest registerRequest = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/download-links"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .header("X-API-Key", "test-token")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"root\":\"syncRoot\",\"path\":\"slow.bin\",\"ttlSeconds\":600}",
                        StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> registered = HTTP.send(registerRequest,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(registered.statusCode()).isEqualTo(201);
        String code = extractCode(registered.body());

        long startNanos = System.nanoTime();
        HttpRequest downloadRequest = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/d/" + code))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        HttpResponse<byte[]> downloaded = HTTP.send(downloadRequest,
                HttpResponse.BodyHandlers.ofByteArray());
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        // 2048 字节按 1024B 分块、2000 B/s 限速：首块写出后需等待约 512ms 才发送第二块，明显超过 50ms 的异步超时配置
        assertThat(downloaded.statusCode())
                .as("body=%s", new String(downloaded.body(), StandardCharsets.UTF_8))
                .isEqualTo(200);
        assertThat(downloaded.body()).isEqualTo(content);
        assertThat(elapsedMillis).isGreaterThanOrEqualTo(300);
    }

    private static String extractCode(String body) {
        Matcher matcher = CODE_PATTERN.matcher(body);
        assertThat(matcher.find()).as("响应中应包含 code: %s", body).isTrue();
        return matcher.group(1);
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("download-service-sync-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }
}