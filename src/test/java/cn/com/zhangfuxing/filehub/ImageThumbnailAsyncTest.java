package cn.com.zhangfuxing.filehub;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证大图缩略图的后台生成路径：请求等待超时返回 503 + Retry-After，后台生成完成后可命中缓存并支持 ETag 304；
 * 超大不支持格式不再下发原图。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.thumbnail.scan-on-startup=false",
        "file-hub.thumbnail.request-wait=0s",
        "file-hub.thumbnail.max-concurrency=1",
        "file-hub.thumbnail.fallback-max-bytes=2MB"
})
class ImageThumbnailAsyncTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT = WORK.resolve("media");
    private static final Path THUMBNAILS = WORK.resolve("thumbnails");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws Exception {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT);
        BufferedImage large = new BufferedImage(2400, 1600, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = large.createGraphics();
        try {
            for (int i = 0; i < 1600; i += 8) {
                graphics.setColor(new Color((i * 37) % 256, (i * 91) % 256, (i * 53) % 256));
                graphics.drawLine(0, i, 2400, i);
            }
        } finally {
            graphics.dispose();
        }
        ImageIO.write(large, "png", ROOT.resolve("large.png").toFile());
        Files.write(ROOT.resolve("huge-unsupported.webp"), new byte[3 * 1024 * 1024]);
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.roots[0].name", () -> "media");
        registry.add("file-hub.roots[0].path", ROOT::toString);
        registry.add("file-hub.thumbnail.directory", THUMBNAILS::toString);
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-thumb-async-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private URI uri(String pathAndQuery) {
        return URI.create("http://127.0.0.1:" + port + pathAndQuery);
    }

    private HttpResponse<byte[]> get(String pathAndQuery, String ifNoneMatch) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(pathAndQuery)).GET();
        if (ifNoneMatch != null) {
            builder.header("If-None-Match", ifNoneMatch);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<byte[]> awaitReady(String pathAndQuery) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        HttpResponse<byte[]> last = null;
        while (System.currentTimeMillis() < deadline) {
            last = get(pathAndQuery, null);
            if (last.statusCode() == 200) {
                return last;
            }
            assertThat(last.statusCode()).isEqualTo(503);
            assertThat(last.headers().firstValue("Retry-After")).hasValue("1");
            assertThat(last.headers().firstValue("X-Thumbnail-Status")).hasValue("pending");
            Thread.sleep(50);
        }
        throw new AssertionError("缩略图生成超时，最后一次状态=" + (last == null ? "无" : last.statusCode()));
    }

    @Test
    void largeImageReturnsPendingThenServesCachedThumbnailAndHonorsIfNoneMatch() throws Exception {
        String query = "/api/admin/files/thumbnail?root=media&path=large.png&size=160";
        HttpResponse<byte[]> first = get(query, null);
        // 请求等待时间为 0：首次请求应快速返回 503，由客户端稍后重试（若极端情况已生成完成则直接 200）
        assertThat(first.statusCode()).isIn(200, 503);
        if (first.statusCode() == 503) {
            assertThat(first.headers().firstValue("Retry-After")).hasValue("1");
            assertThat(first.headers().firstValue("X-Thumbnail-Status")).hasValue("pending");
            assertThat(first.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
        }

        HttpResponse<byte[]> ready = first.statusCode() == 200 ? first : awaitReady(query);
        assertThat(ready.statusCode()).isEqualTo(200);
        assertThat(ready.headers().firstValue("Content-Type")).hasValue("image/jpeg");
        BufferedImage thumbnail = ImageIO.read(new ByteArrayInputStream(ready.body()));
        assertThat(thumbnail).isNotNull();
        assertThat(thumbnail.getWidth()).isEqualTo(160);
        assertThat(thumbnail.getHeight()).isEqualTo(107);

        // 落盘的持久化缩略图限制在配置的 320px 内，原图未按 2400px 全尺寸写入
        try (var files = Files.list(THUMBNAILS.resolve("images"))) {
            Path stored = files.filter(Files::isRegularFile).findFirst().orElseThrow();
            BufferedImage persisted = ImageIO.read(stored.toFile());
            assertThat(persisted).isNotNull();
            assertThat(persisted.getWidth()).isEqualTo(320);
            assertThat(persisted.getHeight()).isBetween(212, 215);
        }

        String etag = ready.headers().firstValue("ETag").orElseThrow();
        HttpResponse<byte[]> notModified = get(query, etag);
        assertThat(notModified.statusCode()).isEqualTo(304);
        assertThat(notModified.body()).isEmpty();
        assertThat(notModified.headers().firstValue("ETag")).hasValue(etag);
    }

    @Test
    void hugeUnsupportedImageNoLongerFallsBackToOriginal() throws Exception {
        HttpResponse<byte[]> response = get(
                "/api/admin/files/thumbnail?root=media&path=huge-unsupported.webp&size=160", null);
        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(new String(response.body(), java.nio.charset.StandardCharsets.UTF_8))
                .contains("不支持为该格式生成缩略图");
    }
}
