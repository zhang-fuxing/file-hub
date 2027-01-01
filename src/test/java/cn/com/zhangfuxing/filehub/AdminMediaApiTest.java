package cn.com.zhangfuxing.filehub;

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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false"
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
    private static final Path IMAGES = THUMBNAILS.resolve("images");
    private static final Path IMAGE_METADATA_DB = THUMBNAILS.resolve("image-metadata.db");
    private static final Path PREVIEWS = THUMBNAILS.resolve("previews");
    private static final Path PREVIEW_METADATA_DB = THUMBNAILS.resolve("preview-metadata.db");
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
        createNoisyJpeg(ROOT.resolve("big-photo.jpg"), 3200, 1600);
        createTestVideo(ROOT.resolve("video.mp4"));
        Files.copy(ROOT.resolve("video.mp4"), ROOT.resolve("deletable.mp4"));
        createColoredTestVideo(ROOT.resolve("colored.mp4"));
        createColoredTestVideo(ROOT.resolve("refresh-fail.mp4"));
    }

    /** 生成带随机噪点的大尺寸 JPEG（体积接近真实相机大图，压缩率低）。 */
    private static void createNoisyJpeg(Path file, int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        java.util.Random random = new java.util.Random(42L);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, random.nextInt(0xFFFFFF));
            }
        }
        ImageIO.write(image, "jpg", file.toFile());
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

    private static void createColoredTestVideo(Path file) throws IOException {
        Color[] colors = {Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW};
        try (SeekableByteChannel channel = NIOUtils.writableChannel(file.toFile())) {
            AWTSequenceEncoder encoder = new AWTSequenceEncoder(channel, Rational.R(2, 1));
            for (Color color : colors) {
                BufferedImage frame = new BufferedImage(160, 90, BufferedImage.TYPE_INT_RGB);
                Graphics2D graphics = frame.createGraphics();
                try {
                    graphics.setColor(color);
                    graphics.fillRect(0, 0, 160, 90);
                } finally {
                    graphics.dispose();
                }
                encoder.encodeImage(frame);
            }
            encoder.finish();
        } catch (Exception e) {
            throw new IOException("无法生成彩色测试视频", e);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.roots[0].name", () -> "media");
        registry.add("file-hub.roots[0].path", ROOT::toString);
        registry.add("file-hub.thumbnail.directory", THUMBNAILS::toString);
        registry.add("file-hub.thumbnail.scan-on-startup", () -> "false");
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-media-test-");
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

    private HttpResponse<byte[]> postJson(String pathAndQuery, String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri(pathAndQuery))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofByteArray());
    }

    private Color centerColor(byte[] jpegBytes) throws IOException {
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpegBytes));
        assertThat(image).isNotNull();
        return new Color(image.getRGB(image.getWidth() / 2, image.getHeight() / 2));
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
    void thumbnailEndpointScalesImageAndPersistsThumbnail() throws Exception {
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

        Path thumbnailFile = IMAGES.resolve(coverFileName("media", "photo.png"));
        assertThat(thumbnailFile).exists();
        BufferedImage persisted = ImageIO.read(thumbnailFile.toFile());
        assertThat(persisted).isNotNull();
        assertThat(persisted.getWidth()).isEqualTo(320);
        assertThat(persisted.getHeight()).isEqualTo(160);
        long persistedModified = Files.getLastModifiedTime(thumbnailFile).toMillis();
        try (Connection connection = openImageMetadataDb();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT status, width, height, thumbnail_file, source_size
                     FROM image_thumbnail WHERE root = ? AND rel_path = ?
                     """)) {
            statement.setString(1, "media");
            statement.setString(2, "photo.png");
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("status")).isEqualTo("READY");
                assertThat(rs.getInt("width")).isEqualTo(320);
                assertThat(rs.getInt("height")).isEqualTo(160);
                assertThat(rs.getString("thumbnail_file")).isEqualTo(thumbnailFile.getFileName().toString());
                assertThat(rs.getLong("source_size")).isEqualTo(Files.size(ROOT.resolve("photo.png")));
            }
        }

        HttpResponse<byte[]> second = getBytes("/api/admin/files/thumbnail?root=media&path=photo.png&size=64", null);
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(second.body()).isEqualTo(first.body());
        // 原图未变化时直接复用已落盘缩略图，不会重新生成覆盖文件
        assertThat(Files.getLastModifiedTime(thumbnailFile).toMillis()).isEqualTo(persistedModified);
    }

    @Test
    void imageThumbnailRegeneratesWhenSourceChanges() throws Exception {
        Path source = ROOT.resolve("mutable.png");
        BufferedImage firstImage = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D firstGraphics = firstImage.createGraphics();
        try {
            firstGraphics.setColor(Color.BLUE);
            firstGraphics.fillRect(0, 0, 400, 200);
        } finally {
            firstGraphics.dispose();
        }
        ImageIO.write(firstImage, "png", source.toFile());
        long firstSize = Files.size(source);
        HttpResponse<byte[]> first = getBytes("/api/admin/files/thumbnail?root=media&path=mutable.png&size=64", null);
        assertThat(first.statusCode()).isEqualTo(200);
        Path thumbnailFile = IMAGES.resolve(coverFileName("media", "mutable.png"));
        assertThat(thumbnailFile).exists();
        long firstGeneratedAt = imageMetadataLong("generated_at", "media", "mutable.png");

        BufferedImage secondImage = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D secondGraphics = secondImage.createGraphics();
        try {
            secondGraphics.setColor(Color.GREEN);
            secondGraphics.fillRect(0, 0, 200, 200);
        } finally {
            secondGraphics.dispose();
        }
        ImageIO.write(secondImage, "png", source.toFile());
        Files.setLastModifiedTime(source,
                java.nio.file.attribute.FileTime.fromMillis(Files.getLastModifiedTime(source).toMillis() + 2000L));
        assertThat(Files.size(source)).isNotEqualTo(firstSize);

        HttpResponse<byte[]> second = getBytes("/api/admin/files/thumbnail?root=media&path=mutable.png&size=64", null);
        assertThat(second.statusCode()).isEqualTo(200);
        BufferedImage resized = ImageIO.read(new ByteArrayInputStream(second.body()));
        assertThat(resized).isNotNull();
        assertThat(resized.getWidth()).isEqualTo(64);
        assertThat(resized.getHeight()).isEqualTo(64);
        Color center = new Color(resized.getRGB(32, 32));
        assertThat(center.getGreen()).isGreaterThan(150);
        assertThat(center.getBlue()).isLessThan(100);
        assertThat(imageMetadataLong("generated_at", "media", "mutable.png")).isGreaterThan(firstGeneratedAt);
        assertThat(imageMetadataLong("source_size", "media", "mutable.png")).isEqualTo(Files.size(source));
        BufferedImage persisted = ImageIO.read(thumbnailFile.toFile());
        assertThat(persisted).isNotNull();
        assertThat(persisted.getWidth()).isEqualTo(200);
        assertThat(persisted.getHeight()).isEqualTo(200);
    }

    @Test
    void previewEndpointGeneratesAndCachesScreenSizedVariant() throws Exception {
        long originalSize = Files.size(ROOT.resolve("big-photo.jpg"));
        HttpResponse<byte[]> first = getBytes(
                "/api/admin/files/preview?root=media&path=big-photo.jpg&size=2560", null);
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.headers().firstValue("Content-Type")).hasValue("image/jpeg");
        assertThat(first.headers().firstValue("Cache-Control").orElse("")).contains("max-age=600").contains("private");
        BufferedImage preview = ImageIO.read(new ByteArrayInputStream(first.body()));
        assertThat(preview).isNotNull();
        assertThat(preview.getWidth()).isEqualTo(2560);
        assertThat(preview.getHeight()).isEqualTo(1280);
        // 预览图应显著小于 3200x1600 的原图，适合作为查看器/轮播的默认加载源
        assertThat((long) first.body().length).isLessThan(originalSize);

        Path previewFile = PREVIEWS.resolve(previewFileName("media", "big-photo.jpg", 2560));
        assertThat(previewFile).exists();
        BufferedImage persisted = ImageIO.read(previewFile.toFile());
        assertThat(persisted).isNotNull();
        assertThat(persisted.getWidth()).isEqualTo(2560);
        assertThat(previewMetadataString("status", "media", "big-photo.jpg")).isEqualTo("READY");
        long persistedModified = Files.getLastModifiedTime(previewFile).toMillis();

        HttpResponse<byte[]> second = getBytes(
                "/api/admin/files/preview?root=media&path=big-photo.jpg&size=2560", null);
        assertThat(second.statusCode()).isEqualTo(200);
        assertThat(second.body()).isEqualTo(first.body());
        // 原图未变化时直接复用已落盘的预览变体，不会重新生成覆盖
        assertThat(Files.getLastModifiedTime(previewFile).toMillis()).isEqualTo(persistedModified);

        String etag = first.headers().firstValue("ETag").orElseThrow();
        HttpRequest conditional = HttpRequest.newBuilder(
                        uri("/api/admin/files/preview?root=media&path=big-photo.jpg&size=2560"))
                .header("If-None-Match", etag).GET().build();
        HttpResponse<byte[]> notModified = HTTP.send(conditional, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(notModified.statusCode()).isEqualTo(304);

        // 请求更小尺寸时由持久化的基准变体缩放返回，不重新生成文件
        HttpResponse<byte[]> smaller = getBytes(
                "/api/admin/files/preview?root=media&path=big-photo.jpg&size=640", null);
        assertThat(smaller.statusCode()).isEqualTo(200);
        BufferedImage small = ImageIO.read(new ByteArrayInputStream(smaller.body()));
        assertThat(small).isNotNull();
        assertThat(small.getWidth()).isEqualTo(640);
        assertThat(small.getHeight()).isEqualTo(320);
        assertThat(smaller.body().length).isLessThan(first.body().length);
        assertThat(Files.getLastModifiedTime(previewFile).toMillis()).isEqualTo(persistedModified);
    }

    @Test
    void previewEndpointRejectsUnsupportedAndMissingFiles() throws Exception {
        HttpResponse<byte[]> unsupported = getBytes(
                "/api/admin/files/preview?root=media&path=dummy.webp", null);
        assertThat(unsupported.statusCode()).isEqualTo(400);
        HttpResponse<byte[]> missing = getBytes(
                "/api/admin/files/preview?root=media&path=not-exists.jpg", null);
        assertThat(missing.statusCode()).isEqualTo(404);
        HttpResponse<byte[]> blankPath = getBytes("/api/admin/files/preview?root=media&path=", null);
        assertThat(blankPath.statusCode()).isEqualTo(400);
        assertThat(Files.exists(PREVIEWS.resolve(previewFileName("media", "dummy.webp", 2560)))).isFalse();
    }

    @Test
    void deletingImageRemovesPersistedPreviewVariant() throws Exception {
        Path source = ROOT.resolve("deletable-preview.jpg");
        BufferedImage image = new BufferedImage(800, 400, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.MAGENTA);
            graphics.fillRect(0, 0, 800, 400);
        } finally {
            graphics.dispose();
        }
        ImageIO.write(image, "jpg", source.toFile());
        HttpResponse<byte[]> preview = getBytes(
                "/api/admin/files/preview?root=media&path=deletable-preview.jpg&size=2560", null);
        assertThat(preview.statusCode()).isEqualTo(200);
        Path previewFile = PREVIEWS.resolve(previewFileName("media", "deletable-preview.jpg", 2560));
        assertThat(previewFile).exists();
        assertThat(previewMetadataCount("media", "deletable-preview.jpg")).isEqualTo(1);

        HttpResponse<byte[]> deleted = HTTP.send(HttpRequest.newBuilder(
                        uri("/api/admin/files?root=media&path=deletable-preview.jpg"))
                .DELETE().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(source).doesNotExist();
        assertThat(previewFile).doesNotExist();
        assertThat(previewMetadataCount("media", "deletable-preview.jpg")).isZero();
    }

    @Test
    void deletingImageRemovesPersistedThumbnailAndMetadata() throws Exception {
        Path source = ROOT.resolve("deletable-image.png");
        BufferedImage image = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.CYAN);
            graphics.fillRect(0, 0, 400, 200);
        } finally {
            graphics.dispose();
        }
        ImageIO.write(image, "png", source.toFile());
        HttpResponse<byte[]> thumbnail = getBytes(
                "/api/admin/files/thumbnail?root=media&path=deletable-image.png&size=64", null);
        assertThat(thumbnail.statusCode()).isEqualTo(200);
        Path thumbnailFile = IMAGES.resolve(coverFileName("media", "deletable-image.png"));
        assertThat(thumbnailFile).exists();
        assertThat(imageMetadataCount("media", "deletable-image.png")).isEqualTo(1);

        HttpResponse<byte[]> deleted = HTTP.send(HttpRequest.newBuilder(
                        uri("/api/admin/files?root=media&path=deletable-image.png"))
                .DELETE().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(source).doesNotExist();
        assertThat(thumbnailFile).doesNotExist();
        assertThat(imageMetadataCount("media", "deletable-image.png")).isZero();
    }

    @Test
    void unreadableImageRecordsFailedMetadataAndFallsBackToOriginal() throws Exception {
        Path broken = ROOT.resolve("broken-image.png");
        byte[] raw = new byte[]{9, 8, 7, 6, 5, 4};
        Files.write(broken, raw);
        HttpResponse<byte[]> response = getBytes(
                "/api/admin/files/thumbnail?root=media&path=broken-image.png&size=64", null);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).containsExactly(raw);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).isEqualTo("image/png");
        assertThat(imageMetadataString("status", "media", "broken-image.png")).isEqualTo("FAILED");
        assertThat(IMAGES.resolve(coverFileName("media", "broken-image.png"))).doesNotExist();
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
    void recursiveDirectoryDeleteRemovesNestedThumbnailsAndMetadata() throws Exception {
        Path folder = Files.createDirectories(ROOT.resolve("recursive-cleanup/sub"));
        Files.copy(ROOT.resolve("photo.png"), folder.resolve("pic.png"));
        Files.copy(ROOT.resolve("video.mp4"), folder.resolve("v.mp4"));
        String imagePath = "recursive-cleanup/sub/pic.png";
        String videoPath = "recursive-cleanup/sub/v.mp4";
        assertThat(getBytes("/api/admin/files/thumbnail?root=media&path=" + imagePath + "&size=64", null)
                .statusCode()).isEqualTo(200);
        assertThat(getBytes("/api/admin/files/thumbnail?root=media&path=" + videoPath + "&size=64", null)
                .statusCode()).isEqualTo(200);
        Path thumbnailFile = IMAGES.resolve(coverFileName("media", imagePath));
        Path coverFile = COVERS.resolve(coverFileName("media", videoPath));
        assertThat(thumbnailFile).exists();
        assertThat(coverFile).exists();
        assertThat(imageMetadataCount("media", imagePath)).isEqualTo(1);
        assertThat(metadataCount("media", videoPath)).isEqualTo(1);

        // 非递归删除非空目录失败，不影响元数据；递归删除后缩略图/封面与元数据同步清理
        HttpResponse<byte[]> rejected = HTTP.send(HttpRequest.newBuilder(
                        uri("/api/admin/files?root=media&path=recursive-cleanup"))
                .DELETE().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(rejected.statusCode()).isEqualTo(409);
        HttpResponse<byte[]> deleted = HTTP.send(HttpRequest.newBuilder(
                        uri("/api/admin/files?root=media&path=recursive-cleanup&recursive=true"))
                .DELETE().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(ROOT.resolve("recursive-cleanup")).doesNotExist();
        assertThat(thumbnailFile).doesNotExist();
        assertThat(coverFile).doesNotExist();
        assertThat(imageMetadataCount("media", imagePath)).isZero();
        assertThat(metadataCount("media", videoPath)).isZero();
    }

    @Test
    void folderThumbnailsAreDisabledByDefault() throws Exception {
        Path folder = Files.createDirectories(ROOT.resolve("album-disabled"));
        Files.copy(ROOT.resolve("photo.png"), folder.resolve("cover.png"));
        HttpResponse<byte[]> thumbnail = getBytes(
                "/api/admin/files/thumbnail?root=media&path=album-disabled&size=64", null);
        assertThat(thumbnail.statusCode()).isEqualTo(404);

        HttpRequest browseRequest = HttpRequest.newBuilder(
                uri("/api/admin/files?root=media&path=&page=0&size=20")).GET().build();
        HttpResponse<byte[]> browse = HTTP.send(browseRequest, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(browse.statusCode()).isEqualTo(200);
        assertThat(new String(browse.body(), StandardCharsets.UTF_8))
                .contains("\"folderThumbnailsEnabled\":false", "\"name\":\"album-disabled\"");
    }

    @Test
    void thumbnailEndpointRejectsUnreadableVideo() throws Exception {
        HttpResponse<byte[]> broken = getBytes("/api/admin/files/thumbnail?root=media&path=clip.mp4&size=64", null);
        assertThat(broken.statusCode()).isEqualTo(400);
        assertThat(metadataStatus("media", "clip.mp4")).isEqualTo("FAILED");

        HttpResponse<byte[]> again = getBytes("/api/admin/files/thumbnail?root=media&path=clip.mp4&size=64", null);
        assertThat(again.statusCode()).isEqualTo(400);
    }

    @Test
    void thumbnailMetadataReportsMissingThenReadyAndRefreshAtChosenTime() throws Exception {
        HttpResponse<byte[]> missingMeta = getBytes("/api/admin/files/thumbnail/meta?root=media&path=colored.mp4", null);
        assertThat(missingMeta.statusCode()).isEqualTo(200);
        assertThat(new String(missingMeta.body(), StandardCharsets.UTF_8))
                .contains("\"status\":\"MISSING\"", "\"customTime\":false");

        HttpResponse<byte[]> initial = getBytes("/api/admin/files/thumbnail?root=media&path=colored.mp4&size=90", null);
        assertThat(initial.statusCode()).isEqualTo(200);
        String initialEtag = initial.headers().firstValue("ETag").orElse("");
        assertThat(initialEtag).isNotBlank();

        HttpResponse<byte[]> refreshedAtZero = postJson("/api/admin/files/thumbnail/refresh",
                "{\"root\":\"media\",\"path\":\"colored.mp4\",\"timeSeconds\":0}");
        assertThat(refreshedAtZero.statusCode()).isEqualTo(200);
        String zeroBody = new String(refreshedAtZero.body(), StandardCharsets.UTF_8);
        assertThat(zeroBody).contains("\"status\":\"READY\"", "\"customTime\":true",
                "\"frameTimeSeconds\":0.0", "\"width\":160", "\"height\":90");
        assertThat(metadataValue("frame_time_ms", "media", "colored.mp4")).isEqualTo("0");
        assertThat(metadataValue("custom_time", "media", "colored.mp4")).isEqualTo("1");

        HttpResponse<byte[]> zeroCover = getBytes("/api/admin/files/thumbnail?root=media&path=colored.mp4&size=90", null);
        assertThat(zeroCover.statusCode()).isEqualTo(200);
        assertThat(zeroCover.headers().firstValue("ETag").orElse("")).isNotEqualTo(initialEtag);
        Color zeroCenter = centerColor(zeroCover.body());
        assertThat(zeroCenter.getRed()).isGreaterThan(150);
        assertThat(zeroCenter.getGreen()).isLessThan(100);
        assertThat(zeroCenter.getBlue()).isLessThan(100);

        HttpResponse<byte[]> refreshedAtOne = postJson("/api/admin/files/thumbnail/refresh",
                "{\"root\":\"media\",\"path\":\"colored.mp4\",\"timeSeconds\":1.0}");
        assertThat(refreshedAtOne.statusCode()).isEqualTo(200);
        assertThat(new String(refreshedAtOne.body(), StandardCharsets.UTF_8))
                .contains("\"status\":\"READY\"", "\"customTime\":true", "\"frameTimeSeconds\":1.0");
        assertThat(metadataValue("frame_time_ms", "media", "colored.mp4")).isEqualTo("1000");
        HttpResponse<byte[]> oneCover = getBytes("/api/admin/files/thumbnail?root=media&path=colored.mp4&size=90", null);
        assertThat(oneCover.statusCode()).isEqualTo(200);
        assertThat(oneCover.body()).isNotEqualTo(zeroCover.body());
        Color oneCenter = centerColor(oneCover.body());
        assertThat(oneCenter.getRed() < 100 || oneCenter.getGreen() > 150 || oneCenter.getBlue() > 150).isTrue();

        HttpResponse<byte[]> refreshedAuto = postJson("/api/admin/files/thumbnail/refresh",
                "{\"root\":\"media\",\"path\":\"colored.mp4\"}");
        assertThat(refreshedAuto.statusCode()).isEqualTo(200);
        assertThat(new String(refreshedAuto.body(), StandardCharsets.UTF_8))
                .contains("\"status\":\"READY\"", "\"customTime\":false");
        assertThat(metadataValue("custom_time", "media", "colored.mp4")).isEqualTo("0");

        HttpResponse<byte[]> meta = getBytes("/api/admin/files/thumbnail/meta?root=media&path=colored.mp4", null);
        assertThat(meta.statusCode()).isEqualTo(200);
        assertThat(new String(meta.body(), StandardCharsets.UTF_8))
                .contains("\"status\":\"READY\"", "\"customTime\":false");
    }

    @Test
    void refreshVideoCoverRejectsInvalidInputAndKeepsExistingCover() throws Exception {
        HttpResponse<byte[]> initial = getBytes("/api/admin/files/thumbnail?root=media&path=refresh-fail.mp4&size=90", null);
        assertThat(initial.statusCode()).isEqualTo(200);
        String initialEtag = initial.headers().firstValue("ETag").orElse("");

        HttpResponse<byte[]> negative = postJson("/api/admin/files/thumbnail/refresh",
                "{\"root\":\"media\",\"path\":\"refresh-fail.mp4\",\"timeSeconds\":-1}");
        assertThat(negative.statusCode()).isEqualTo(400);
        assertThat(new String(negative.body(), StandardCharsets.UTF_8)).contains("抽帧时间必须为不小于 0 的秒数");

        HttpResponse<byte[]> tooLarge = postJson("/api/admin/files/thumbnail/refresh",
                "{\"root\":\"media\",\"path\":\"refresh-fail.mp4\",\"timeSeconds\":2592001}");
        assertThat(tooLarge.statusCode()).isEqualTo(400);
        assertThat(new String(tooLarge.body(), StandardCharsets.UTF_8)).contains("2592000");

        HttpResponse<byte[]> nonVideo = postJson("/api/admin/files/thumbnail/refresh",
                "{\"root\":\"media\",\"path\":\"photo.png\",\"timeSeconds\":0}");
        assertThat(nonVideo.statusCode()).isEqualTo(400);
        assertThat(new String(nonVideo.body(), StandardCharsets.UTF_8)).contains("仅视频文件支持调整封面");

        HttpResponse<byte[]> missing = postJson("/api/admin/files/thumbnail/refresh",
                "{\"root\":\"media\",\"path\":\"not-found.mp4\",\"timeSeconds\":0}");
        assertThat(missing.statusCode()).isEqualTo(404);

        HttpResponse<byte[]> stillThere = getBytes("/api/admin/files/thumbnail?root=media&path=refresh-fail.mp4&size=90", null);
        assertThat(stillThere.statusCode()).isEqualTo(200);
        assertThat(stillThere.body()).isEqualTo(initial.body());
        assertThat(stillThere.headers().firstValue("ETag").orElse("")).isEqualTo(initialEtag);
    }

    @Test
    void refreshUnsupportedVideoMarksFailed() throws Exception {
        HttpResponse<byte[]> refresh = postJson("/api/admin/files/thumbnail/refresh",
                "{\"root\":\"media\",\"path\":\"clip.mp4\",\"timeSeconds\":0.5}");
        assertThat(refresh.statusCode()).isEqualTo(400);
        assertThat(metadataStatus("media", "clip.mp4")).isEqualTo("FAILED");
        assertThat(metadataValue("custom_time", "media", "clip.mp4")).isEqualTo("1");
        assertThat(metadataValue("frame_time_ms", "media", "clip.mp4")).isEqualTo("500");
    }

    private static Connection openMetadataDb() throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + METADATA_DB.toString().replace('\\', '/'));
    }

    private static Connection openImageMetadataDb() throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + IMAGE_METADATA_DB.toString().replace('\\', '/'));
    }

    private static int imageMetadataCount(String root, String relPath) throws Exception {
        try (Connection connection = openImageMetadataDb();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM image_thumbnail WHERE root = ? AND rel_path = ?")) {
            statement.setString(1, root);
            statement.setString(2, relPath);
            try (ResultSet rs = statement.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static long imageMetadataLong(String column, String root, String relPath) throws Exception {
        if (!Set.of("source_size", "generated_at").contains(column)) {
            throw new IllegalArgumentException("unsupported column: " + column);
        }
        try (Connection connection = openImageMetadataDb();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT " + column + " FROM image_thumbnail WHERE root = ? AND rel_path = ?")) {
            statement.setString(1, root);
            statement.setString(2, relPath);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).isTrue();
                return rs.getLong(1);
            }
        }
    }

    private static String imageMetadataString(String column, String root, String relPath) throws Exception {
        if (!Set.of("status").contains(column)) {
            throw new IllegalArgumentException("unsupported column: " + column);
        }
        try (Connection connection = openImageMetadataDb();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT " + column + " FROM image_thumbnail WHERE root = ? AND rel_path = ?")) {
            statement.setString(1, root);
            statement.setString(2, relPath);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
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
        return metadataValue("status", root, relPath);
    }

    private static String metadataValue(String column, String root, String relPath) throws Exception {
        if (!Set.of("status", "frame_time_ms", "custom_time").contains(column)) {
            throw new IllegalArgumentException("unsupported column: " + column);
        }
        try (Connection connection = openMetadataDb();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT " + column + " FROM video_thumbnail WHERE root = ? AND rel_path = ?")) {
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

    private static String previewFileName(String root, String relPath, int previewSize) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest((root + "\u0000" + relPath + "|preview|" + previewSize)
                .getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash) + ".jpg";
    }

    private static Connection openPreviewMetadataDb() throws Exception {
        return DriverManager.getConnection("jdbc:sqlite:" + PREVIEW_METADATA_DB);
    }

    private static String previewMetadataString(String column, String root, String relPath) throws Exception {
        try (Connection connection = openPreviewMetadataDb();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT " + column + " FROM image_preview WHERE root = ? AND rel_path = ?")) {
            statement.setString(1, root);
            statement.setString(2, relPath);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static int previewMetadataCount(String root, String relPath) throws Exception {
        try (Connection connection = openPreviewMetadataDb();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT COUNT(*) FROM image_preview WHERE root = ? AND rel_path = ?")) {
            statement.setString(1, root);
            statement.setString(2, relPath);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).isTrue();
                return rs.getInt(1);
            }
        }
    }
}