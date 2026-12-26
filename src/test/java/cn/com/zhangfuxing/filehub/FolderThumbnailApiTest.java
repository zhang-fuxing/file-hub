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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.thumbnail.scan-on-startup=false",
        "file-hub.thumbnail.folder.enabled=true",
        "file-hub.thumbnail.folder.recursive=true"
})
class FolderThumbnailApiTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT = WORK.resolve("share");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT);
        createImage(ROOT.resolve("album/a.png"), Color.RED);
        createImage(ROOT.resolve("album/b.png"), Color.BLUE);
        createImage(ROOT.resolve("nested/sub/cover.png"), Color.GREEN);
        Files.createDirectories(ROOT.resolve("empty"));
        Files.writeString(ROOT.resolve("empty/note.txt"), "no image");
        Files.createDirectories(ROOT.resolve("hidden"));
        createImage(ROOT.resolve("hidden/.file-hub/secret.png"), Color.YELLOW);
        Files.writeString(ROOT.resolve("hidden/note.txt"), "only hidden image");
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.roots[0].name", () -> "share");
        registry.add("file-hub.roots[0].path", ROOT::toString);
        registry.add("file-hub.thumbnail.directory", () -> WORK.resolve("thumbnails").toString());
    }

    private static void createImage(Path file, Color color) throws IOException {
        Files.createDirectories(file.getParent());
        BufferedImage image = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, 400, 200);
        } finally {
            graphics.dispose();
        }
        ImageIO.write(image, "png", file.toFile());
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-folder-thumb-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private HttpResponse<byte[]> getBytes(String pathAndQuery) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + pathAndQuery)).GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void folderThumbnailUsesFirstImageInNaturalOrder() throws Exception {
        HttpResponse<byte[]> response = getBytes("/api/admin/files/thumbnail?root=share&path=album&size=64");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("image/jpeg");
        assertThat(response.headers().firstValue("Cache-Control").orElse("")).contains("max-age=600");
        BufferedImage thumbnail = ImageIO.read(new ByteArrayInputStream(response.body()));
        assertThat(thumbnail).isNotNull();
        assertThat(thumbnail.getWidth()).isEqualTo(64);
        assertThat(thumbnail.getHeight()).isEqualTo(32);
        Color center = new Color(thumbnail.getRGB(32, 16));
        assertThat(center.getRed()).isGreaterThan(180);
        assertThat(center.getBlue()).isLessThan(80);
    }

    @Test
    void folderThumbnailFindsImageInSubdirectory() throws Exception {
        HttpResponse<byte[]> response = getBytes("/api/admin/files/thumbnail?root=share&path=nested&size=64");
        assertThat(response.statusCode()).isEqualTo(200);
        BufferedImage thumbnail = ImageIO.read(new ByteArrayInputStream(response.body()));
        Color center = new Color(thumbnail.getRGB(32, 16));
        assertThat(center.getGreen()).isGreaterThan(150);
        assertThat(center.getRed()).isLessThan(100);
    }

    @Test
    void folderWithoutImageReturnsNotFoundAndClientFallsBackToIcon() throws Exception {
        HttpResponse<byte[]> empty = getBytes("/api/admin/files/thumbnail?root=share&path=empty&size=64");
        assertThat(empty.statusCode()).isEqualTo(404);
        HttpResponse<byte[]> hiddenOnly = getBytes("/api/admin/files/thumbnail?root=share&path=hidden&size=64");
        assertThat(hiddenOnly.statusCode()).isEqualTo(404);
    }

    @Test
    void browseResponseReportsFolderThumbnailsEnabled() throws Exception {
        HttpResponse<byte[]> browse = getBytes("/api/admin/files?root=share&path=&page=0&size=20");
        assertThat(browse.statusCode()).isEqualTo(200);
        assertThat(new String(browse.body(), StandardCharsets.UTF_8))
                .contains("\"folderThumbnailsEnabled\":true", "\"name\":\"album\"");
    }
}
