package cn.com.kingshine.downloadservice;

import cn.com.kingshine.downloadservice.service.VideoThumbnailService;
import org.jcodec.api.awt.AWTSequenceEncoder;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;
import org.jcodec.common.model.Rational;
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
 * 验证启动后台线程扫描所有共享目录生成视频封面，并清理无效元数据与孤立封面文件。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "download.store.type=h2",
        "download.cleanup.enabled=false",
        "download.upload.enabled=false"
})
class VideoThumbnailScanTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");
    private static final Path THUMBNAILS = WORK.resolve("thumbnails");
    private static final Path COVERS = THUMBNAILS.resolve("covers");
    private static final Path METADATA_DB = THUMBNAILS.resolve("metadata.db");

    @LocalServerPort
    int port;

    @Autowired
    VideoThumbnailService videoThumbnailService;

    @BeforeAll
    static void prepare() throws Exception {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT_A.resolve("nested"));
        Files.createDirectories(ROOT_B);
        Files.createDirectories(COVERS);
        createTestVideo(ROOT_A.resolve("nested/generated.mp4"));
        Files.write(ROOT_B.resolve("broken.mp4"), new byte[]{1, 2, 3, 4, 5, 6, 7, 8});

        // 预置一条无效元数据与两个孤立封面文件，验证启动扫描会一并清理
        Files.write(COVERS.resolve("stale.jpg"), new byte[]{9, 8, 7});
        Files.write(COVERS.resolve("orphan.jpg"), new byte[]{6, 5, 4});
        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + METADATA_DB.toString().replace('\\', '/'));
             PreparedStatement statement = connection.prepareStatement("""
                     CREATE TABLE IF NOT EXISTS video_thumbnail (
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
                    INSERT INTO video_thumbnail
                        (root, rel_path, source_size, source_mtime, thumbnail_file,
                         width, height, status, generated_at)
                    VALUES ('rootA', 'nested/missing.mp4', 123, 456, 'stale.jpg', 160, 90, 'READY', 789)
                    """)) {
                insert.executeUpdate();
            }
        }
    }

    private static void createTestVideo(Path file) throws IOException {
        BufferedImage frame = new BufferedImage(160, 90, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = frame.createGraphics();
        try {
            graphics.setColor(Color.GREEN);
            graphics.fillRect(0, 0, 160, 90);
        } finally {
            graphics.dispose();
        }
        try (SeekableByteChannel channel = NIOUtils.writableChannel(file.toFile())) {
            AWTSequenceEncoder encoder = new AWTSequenceEncoder(channel, Rational.R(2, 1));
            for (int i = 0; i < 4; i++) {
                encoder.encodeImage(frame);
            }
            encoder.finish();
        } catch (Exception e) {
            throw new IOException("无法生成测试视频", e);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("download.store.h2.path", () -> WORK.resolve("db/download").toString());
        registry.add("download.roots[0].name", () -> "rootA");
        registry.add("download.roots[0].path", ROOT_A::toString);
        registry.add("download.roots[1].name", () -> "rootB");
        registry.add("download.roots[1].path", ROOT_B::toString);
        registry.add("download.thumbnail.directory", THUMBNAILS::toString);
        registry.add("download.thumbnail.scan-on-startup", () -> "true");
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("download-service-thumb-scan-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private URI uri(String pathAndQuery) {
        return URI.create("http://127.0.0.1:" + port + pathAndQuery);
    }

    @Test
    void startupScannerGeneratesCoversForAllRootsAndCleansInvalidMetadata() throws Exception {
        Path generatedCover = COVERS.resolve(coverFileName("rootA", "nested/generated.mp4"));
        Path brokenCover = COVERS.resolve(coverFileName("rootB", "broken.mp4"));
        long deadline = System.currentTimeMillis() + 20_000;
        while (System.currentTimeMillis() < deadline && !startupScanFinished(generatedCover, brokenCover)) {
            Thread.sleep(100);
        }

        assertThat(generatedCover).exists();
        BufferedImage cover = ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(generatedCover)));
        assertThat(cover).isNotNull();
        assertThat(cover.getWidth()).isEqualTo(160);
        assertThat(cover.getHeight()).isEqualTo(90);
        assertThat(brokenCover).doesNotExist();
        assertThat(metadataStatus("rootA", "nested/generated.mp4")).isEqualTo("READY");
        assertThat(metadataStatus("rootB", "broken.mp4")).isEqualTo("FAILED");
        assertThat(metadataStatus("rootA", "nested/missing.mp4")).isNull();
        assertThat(COVERS.resolve("stale.jpg")).doesNotExist();
        assertThat(COVERS.resolve("orphan.jpg")).doesNotExist();

        // 外部直接删除视频后，再次扫描应清理对应有效封面元数据与文件
        Path runtimeVideo = ROOT_A.resolve("runtime.mp4");
        Files.copy(ROOT_A.resolve("nested/generated.mp4"), runtimeVideo);
        HttpResponse<byte[]> response = HTTP.send(HttpRequest.newBuilder(
                        uri("/api/admin/files/thumbnail?root=rootA&path=runtime.mp4&size=90")).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).isEqualTo(200);
        Path runtimeCover = COVERS.resolve(coverFileName("rootA", "runtime.mp4"));
        assertThat(runtimeCover).exists();
        assertThat(metadataStatus("rootA", "runtime.mp4")).isEqualTo("READY");

        Files.delete(runtimeVideo);
        VideoThumbnailService.ScanSummary summary = videoThumbnailService.scanAndClean();
        assertThat(summary.cleanedMetadata()).isGreaterThanOrEqualTo(1);
        assertThat(runtimeCover).doesNotExist();
        assertThat(metadataStatus("rootA", "runtime.mp4")).isNull();
    }

    private static boolean startupScanFinished(Path generatedCover, Path brokenCover) throws Exception {
        return Files.isRegularFile(generatedCover)
                && !Files.exists(brokenCover)
                && "READY".equals(metadataStatus("rootA", "nested/generated.mp4"))
                && "FAILED".equals(metadataStatus("rootB", "broken.mp4"))
                && metadataStatus("rootA", "nested/missing.mp4") == null
                && !Files.exists(COVERS.resolve("stale.jpg"))
                && !Files.exists(COVERS.resolve("orphan.jpg"));
    }

    private static String metadataStatus(String root, String relPath) throws Exception {
        if (!Files.exists(METADATA_DB)) {
            return null;
        }
        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + METADATA_DB.toString().replace('\\', '/'));
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT status FROM video_thumbnail WHERE root = ? AND rel_path = ?")) {
            statement.setString(1, root);
            statement.setString(2, relPath);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static String coverFileName(String root, String relPath) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest((root + "\u0000" + relPath).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash) + ".jpg";
    }
}