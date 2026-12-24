package cn.com.kingshine.downloadservice;

import org.jcodec.api.awt.AWTSequenceEncoder;
import org.jcodec.common.io.NIOUtils;
import org.jcodec.common.io.SeekableByteChannel;
import org.jcodec.common.model.Rational;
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
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "download.store.type=h2",
        "download.cleanup.enabled=false",
        "download.upload.enabled=false"
})
class AdminMediaApiTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT = WORK.resolve("media");
    private static final Path THUMBNAILS = WORK.resolve("thumbnails");
    private static final Path COVERS = THUMBNAILS.resolve("covers");
    private static final Path METADATA_DB = THUMBNAILS.resolve("metadata.db");
    private static final byte[] VIDEO_BYTES = new byte[256];

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT);
        for (int i = 0; i < VIDEO_BYTES.length; i++) {
            VIDEO_BYTES[i] = (byte) i;
        }
        Files.write(ROOT.resolve("clip.mp4"), VIDEO_BYTES);
        BufferedImage image = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.BLUE);
            graphics.fillRect(0, 0, 400, 200);
            graphics.setColor(Color.YELLOW);
            graphics.fillOval(50, 20, 300, 160);
        } finally {
            graphics.dispose();
        }
        ImageIO.write(image, "png", ROOT.resolve("photo.png").toFile());
        Files.write(ROOT.resolve("dummy.webp"), new byte[]{1, 2, 3, 4, 5});
        createTestVideo(ROOT.resolve("video.mp4"));
        Files.copy(ROOT.resolve("video.mp4"), ROOT.resolve("deletable.mp4"));
    }

    private static void createTestVideo(Path file) throws IOException {
        BufferedImage frame = new BufferedImage(160, 90, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = frame.createGraphics();
        try {
            graphics.setColor(Color.ORANGE);
            graphics.fillRect(0, 0, 160, 90);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(40, 20, 80, 50);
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
        registry.add("download.roots[0].name", () -> "media");
        registry.add("download.roots[0].path", ROOT::toString);
        registry.add("download.thumbnail.directory", THUMBNAILS::toString);
        registry.add("download.thumbnail.scan-on-startup", () -> "false");
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("download-service-media-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private URI uri(String pathAndQuery) {
        return URI.create("http://127.0.0.1:" + port + pathAndQuery);
    }

    private HttpResponse<byte[]> getBytes(String pathAndQuery, String range) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(pathAndQuery)).GET();
        if (range != null) {
            builder.header("Range", range);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void contentEndpointSupportsHeadInlineHeadersAndRange() throws Exception {
        HttpRequest headRequest = HttpRequest.newBuilder(
                uri("/api/admin/files/content?root=media&path=clip.mp4")).method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
        HttpResponse<Void> head = HTTP.send(headRequest, HttpResponse.BodyHandlers.discarding());
        assertThat(head.statusCode()).isEqualTo(200);
        assertThat(head.headers().firstValue("Content-Type")).hasValue("video/mp4");
        assertThat(head.headers().firstValue("Accept-Ranges")).hasValue("bytes");
        assertThat(head.headers().firstValue("Content-Length")).hasValue("256");
        assertThat(head.headers().firstValue("Content-Disposition").orElse("")).startsWith("inline;");
        assertThat(head.headers().firstValue("Cache-Control").orElse("")).contains("no-cache").contains("private");

        HttpResponse<byte[]> full = getBytes("/api/admin/files/content?root=media&path=clip.mp4", null);
        assertThat(full.statusCode()).isEqualTo(200);
        assertThat(full.body()).isEqualTo(VIDEO_BYTES);
        assertThat(full.headers().firstValue("Content-Disposition").orElse("")).startsWith("inline;");

        HttpResponse<byte[]> partial = getBytes("/api/admin/files/content?root=media&path=clip.mp4", "bytes=10-19");
        assertThat(partial.statusCode()).isEqualTo(206);
        assertThat(partial.headers().firstValue("Content-Range")).hasValue("bytes 10-19/256");
        assertThat(partial.body()).hasSize(10);
        for (int i = 0; i < 10; i++) {
            assertThat(partial.body()[i]).isEqualTo(VIDEO_BYTES[10 + i]);
        }
    }

    @Test
    void downloadEndpointStillUsesAttachmentDisposition() throws Exception {
        HttpResponse<byte[]> download = getBytes("/api/admin/files/download?root=media&path=clip.mp4", null);
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.headers().firstValue("Content-Disposition").orElse("")).startsWith("attachment;");
        assertThat(download.headers().firstValue("Cache-Control").orElse("")).contains("no-store");
    }

    @Test
    void thumbnailEndpointScalesImageAndCaches() throws Exception {
        HttpResponse<byte[]> first = getBytes("/api/admin/files/thumbnail?root=media&path=photo.png&size=64", null);
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.headers().firstValue("Content-Type")).hasValue("image/jpeg");
        assertThat(first.headers().firstValue("Cache-Control").orElse("")).contains("max-age=600").contains("private");
        BufferedImage thumbnail = ImageIO.read(new ByteArrayInputStream(first.body()));
        assertThat(thumbnail).isNotNull();
        assertThat(thumbnail.getWidth()).isLessThanOrEqualTo(64);
        assertThat(thumbnail.getHeight()).isLessThanOrEqualTo(64);
        assertThat(thumbnail.getWidth()).isEqualTo(64);
        assertThat(thumbnail.getHeight()).isEqualTo(32);

        HttpResponse<byte[]> second = getBytes("/api/admin/files/thumbnail?root=media&path=photo.png&size=64", null);
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(second.body()).isEqualTo(first.body());
    }

    @Test
    void thumbnailEndpointFallsBackForUnsupportedFormat() throws Exception {
        HttpResponse<byte[]> fallback = getBytes("/api/admin/files/thumbnail?root=media&path=dummy.webp&size=64", null);
        assertThat(fallback.statusCode()).isEqualTo(200);
        assertThat(fallback.body()).containsExactly(1, 2, 3, 4, 5);
        assertThat(fallback.headers().firstValue("Content-Type").orElse("")).isEqualTo("image/webp");
    }

    @Test
    void thumbnailEndpointGeneratesVideoCoverAndCaches() throws Exception {
        HttpResponse<byte[]> first = getBytes("/api/admin/files/thumbnail?root=media&path=video.mp4&size=90", null);
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.headers().firstValue("Content-Type")).hasValue("image/jpeg");
        assertThat(first.headers().firstValue("Cache-Control").orElse("")).contains("max-age=600").contains("private");
        BufferedImage cover = ImageIO.read(new ByteArrayInputStream(first.body()));
        assertThat(cover).isNotNull();
        assertThat(cover.getWidth()).isEqualTo(90);
        assertThat(cover.getHeight()).isEqualTo(51);
        Color center = new Color(cover.getRGB(45, 25));
        assertThat(center.getBlue()).isGreaterThan(150);
        assertThat(center.getRed()).isLessThan(100);

        Path coverFile = COVERS.resolve(coverFileName("media", "video.mp4"));
        assertThat(coverFile).exists();
        long coverModified = Files.getLastModifiedTime(coverFile).toMillis();
        try (Connection connection = openMetadataDb()) {
            try (PreparedStatement statement = connection.prepareStatement("""
                    SELECT status, width, height, thumbnail_file, source_size
                    FROM video_thumbnail WHERE root = ? AND rel_path = ?
                    """)) {
                statement.setString(1, "media");
                statement.setString(2, "video.mp4");
                try (ResultSet rs = statement.executeQuery()) {
                    assertThat(rs.next()).isTrue();
                    assertThat(rs.getString("status")).isEqualTo("READY");
                    assertThat(rs.getInt("width")).isEqualTo(160);
                    assertThat(rs.getInt("height")).isEqualTo(90);
                    assertThat(rs.getString("thumbnail_file")).isEqualTo(coverFile.getFileName().toString());
                    assertThat(rs.getLong("source_size")).isEqualTo(Files.size(ROOT.resolve("video.mp4")));
                }
            }
        }

        HttpResponse<byte[]> second = getBytes("/api/admin/files/thumbnail?root=media&path=video.mp4&size=90", null);
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(second.body()).isEqualTo(first.body());
        // 相同原视频大小/修改时间直接复用持久化封面，不会重新抽帧覆盖文件
        assertThat(Files.getLastModifiedTime(coverFile).toMillis()).isEqualTo(coverModified);
    }

    @Test
    void deletingVideoRemovesPersistedCoverAndMetadata() throws Exception {
        HttpResponse<byte[]> cover = getBytes("/api/admin/files/thumbnail?root=media&path=deletable.mp4&size=90", null);
        assertThat(cover.statusCode()).isEqualTo(200);
        Path coverFile = COVERS.resolve(coverFileName("media", "deletable.mp4"));
        assertThat(coverFile).exists();
        assertThat(metadataCount("media", "deletable.mp4")).isEqualTo(1);

        HttpResponse<byte[]> deleted = HTTP.send(HttpRequest.newBuilder(
                        uri("/api/admin/files?root=media&path=deletable.mp4"))
                .DELETE().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(ROOT.resolve("deletable.mp4")).doesNotExist();
        assertThat(coverFile).doesNotExist();
        assertThat(metadataCount("media", "deletable.mp4")).isZero();
    }

    @Test
    void thumbnailEndpointRejectsUnreadableVideo() throws Exception {
        HttpResponse<byte[]> broken = getBytes("/api/admin/files/thumbnail?root=media&path=clip.mp4&size=64", null);
        assertThat(broken.statusCode()).isEqualTo(400);
        assertThat(metadataStatus("media", "clip.mp4")).isEqualTo("FAILED");

        HttpResponse<byte[]> again = getBytes("/api/admin/files/thumbnail?root=media&path=clip.mp4&size=64", null);
        assertThat(again.statusCode()).isEqualTo(400);
    }

    private static Connection openMetadataDb() throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + METADATA_DB.toString().replace('\\', '/'));
    }

    private static int metadataCount(String root, String relPath) throws Exception {
        try (Connection connection = openMetadataDb();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM video_thumbnail WHERE root = ? AND rel_path = ?")) {
            statement.setString(1, root);
            statement.setString(2, relPath);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static String metadataStatus(String root, String relPath) throws Exception {
        try (Connection connection = openMetadataDb();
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