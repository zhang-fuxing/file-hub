package cn.com.zhangfuxing.filehub;

import cn.com.zhangfuxing.filehub.service.ImageThumbnailService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证启动后台线程扫描所有共享目录生成图片缩略图，并清理无效元数据与孤立缩略图文件。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false"
})
class ImageThumbnailScanTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");
    private static final Path THUMBNAILS = WORK.resolve("thumbnails");
    private static final Path IMAGES = THUMBNAILS.resolve("images");
    private static final Path METADATA_DB = THUMBNAILS.resolve("image-metadata.db");

    @LocalServerPort
    int port;

    @Autowired
    ImageThumbnailService imageThumbnailService;

    @BeforeAll
    static void prepare() throws Exception {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT_A.resolve("nested"));
        Files.createDirectories(ROOT_B);
        Files.createDirectories(IMAGES);
        createTestImage(ROOT_A.resolve("nested/generated.png"));
        Files.write(ROOT_B.resolve("broken.png"), new byte[]{1, 2, 3, 4, 5, 6, 7, 8});

        // 预置一条无效元数据与两个孤立缩略图文件，验证启动扫描会一并清理
        Files.write(IMAGES.resolve("stale.jpg"), new byte[]{9, 8, 7});
        Files.write(IMAGES.resolve("orphan.jpg"), new byte[]{6, 5, 4});
        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + METADATA_DB.toString().replace('\\', '/'));
             PreparedStatement statement = connection.prepareStatement("""
                     CREATE TABLE IF NOT EXISTS image_thumbnail (
                         root           VARCHAR(128)  NOT NULL,
                         rel_path       VARCHAR(2048) NOT NULL,
                         source_size    BIGINT        NOT NULL,
                         source_mtime   BIGINT        NOT NULL,
                         thumbnail_file VARCHAR(255),
                         width          INTEGER       NOT NULL,
                         height         INTEGER       NOT NULL,
                         status         VARCHAR(16)   NOT NULL,
                         generated_at   BIGINT        NOT NULL,
                         PRIMARY KEY (root, rel_path)
                     )
                     """)) {
            statement.execute();
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO image_thumbnail
                        (root, rel_path, source_size, source_mtime, thumbnail_file,
                         width, height, status, generated_at)
                    VALUES ('rootA', 'nested/missing.png', 123, 456, 'stale.jpg', 160, 90, 'READY', 789)
                    """)) {
                insert.executeUpdate();
            }
        }
    }

    private static void createTestImage(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        BufferedImage image = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.GREEN);
            graphics.fillRect(0, 0, 400, 200);
        } finally {
            graphics.dispose();
        }
        ImageIO.write(image, "png", file.toFile());
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.roots[1].name", () -> "rootB");
        registry.add("file-hub.roots[1].path", ROOT_B::toString);
        registry.add("file-hub.thumbnail.directory", THUMBNAILS::toString);
        registry.add("file-hub.thumbnail.scan-on-startup", () -> "true");
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-image-thumb-scan-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private URI uri(String pathAndQuery) {
        return URI.create("http://127.0.0.1:" + port + pathAndQuery);
    }

    @Test
    void startupScannerGeneratesImageThumbnailsAndCleansInvalidMetadata() throws Exception {
        Path generatedThumbnail = IMAGES.resolve(thumbnailFileName("rootA", "nested/generated.png"));
        Path brokenThumbnail = IMAGES.resolve(thumbnailFileName("rootB", "broken.png"));
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline && !startupScanFinished(generatedThumbnail, brokenThumbnail)) {
            Thread.sleep(100);
        }

        assertThat(generatedThumbnail).exists();
        BufferedImage thumbnail = ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(generatedThumbnail)));
        assertThat(thumbnail).isNotNull();
        assertThat(thumbnail.getWidth()).isEqualTo(320);
        assertThat(thumbnail.getHeight()).isEqualTo(160);
        assertThat(brokenThumbnail).doesNotExist();
        assertThat(metadataStatus("rootA", "nested/generated.png")).isEqualTo("READY");
        assertThat(metadataStatus("rootB", "broken.png")).isEqualTo("FAILED");
        assertThat(metadataStatus("rootA", "nested/missing.png")).isNull();
        assertThat(IMAGES.resolve("stale.jpg")).doesNotExist();
        assertThat(IMAGES.resolve("orphan.jpg")).doesNotExist();

        // 外部直接删除图片后，再次扫描应清理对应有效元数据与缩略图文件
        Path runtimeImage = ROOT_A.resolve("runtime.png");
        Files.copy(ROOT_A.resolve("nested/generated.png"), runtimeImage);
        HttpResponse<byte[]> response = HTTP.send(HttpRequest.newBuilder(
                        uri("/api/admin/files/thumbnail?root=rootA&path=runtime.png&size=90")).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        Path runtimeThumbnail = IMAGES.resolve(thumbnailFileName("rootA", "runtime.png"));
        assertThat(runtimeThumbnail).exists();
        assertThat(metadataStatus("rootA", "runtime.png")).isEqualTo("READY");

        Files.delete(runtimeImage);
        ImageThumbnailService.ScanSummary summary = imageThumbnailService.scanAndClean();
        assertThat(summary.cleanedMetadata()).isGreaterThanOrEqualTo(1);
        assertThat(runtimeThumbnail).doesNotExist();
        assertThat(metadataStatus("rootA", "runtime.png")).isNull();
    }

    private static boolean startupScanFinished(Path generatedThumbnail, Path brokenThumbnail) throws Exception {
        return Files.isRegularFile(generatedThumbnail)
                && !Files.exists(brokenThumbnail)
                && "READY".equals(metadataStatus("rootA", "nested/generated.png"))
                && "FAILED".equals(metadataStatus("rootB", "broken.png"))
                && metadataStatus("rootA", "nested/missing.png") == null
                && !Files.exists(IMAGES.resolve("stale.jpg"))
                && !Files.exists(IMAGES.resolve("orphan.jpg"));
    }

    private static String metadataStatus(String root, String relPath) throws Exception {
        if (!Files.exists(METADATA_DB)) {
            return null;
        }
        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + METADATA_DB.toString().replace('\\', '/'));
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT status FROM image_thumbnail WHERE root = ? AND rel_path = ?")) {
            statement.setString(1, root);
            statement.setString(2, relPath);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static String thumbnailFileName(String root, String relPath) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest((root + "\u0000" + relPath).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash) + ".jpg";
    }
}