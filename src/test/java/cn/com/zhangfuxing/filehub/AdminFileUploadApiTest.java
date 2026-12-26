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
import java.net.URLEncoder;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.chunk-size=1MB",
        "file-hub.upload.max-file-size=2GB"
})
class AdminFileUploadApiTest {

    private static final Pattern UPLOAD_ID_PATTERN = Pattern.compile("\"uploadId\"\\s*:\\s*\"([0-9a-f]{32})\"");
    private static final Pattern NAME_PATTERN = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"");
    private static final String API_BASE = "/api/admin";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT = WORK.resolve("root");
    private static final Path THUMBNAILS = WORK.resolve("thumbnails");
    private static final Path COVERS = THUMBNAILS.resolve("covers");
    private static final Path METADATA_DB = THUMBNAILS.resolve("metadata.db");
    private static final Path IMAGES = THUMBNAILS.resolve("images");
    private static final Path IMAGE_METADATA_DB = THUMBNAILS.resolve("image-metadata.db");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(ROOT.resolve("docs"));
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT.resolve(".file-hub/hidden"));
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT::toString);
        registry.add("file-hub.thumbnail.directory", THUMBNAILS::toString);
        registry.add("file-hub.thumbnail.scan-on-startup", () -> "false");
    }

    @Test
    void rootsBrowseMkdirAndDeleteWork() throws Exception {
        Files.createDirectories(ROOT.resolve("browse-docs"));
        Files.writeString(ROOT.resolve("browse-docs/readme.txt"), "hello");
        Files.writeString(ROOT.resolve(".file-hub/hidden/secret.txt"), "hidden");

        HttpResponse<String> roots = send("GET", API_BASE + "/roots", null, null);
        assertThat(roots.statusCode()).isEqualTo(200);
        assertThat(roots.body()).contains("\"name\":\"rootA\"");

        HttpResponse<String> browseRoot = send("GET", API_BASE + "/files?root=rootA&path=", null, null);
        assertThat(browseRoot.statusCode()).isEqualTo(200);
        assertThat(namesIn(browseRoot.body()))
                .contains("browse-docs")
                .doesNotContain(".file-hub");

        HttpResponse<String> browseDocs = send("GET", API_BASE + "/files?root=rootA&path=browse-docs", null, null);
        assertThat(browseDocs.statusCode()).isEqualTo(200);
        assertThat(namesIn(browseDocs.body())).contains("readme.txt");

        HttpResponse<String> mkdir = postJson(API_BASE + "/directories", "{\"root\":\"rootA\",\"path\":\"new/nested\"}");
        assertThat(mkdir.statusCode()).isEqualTo(201);
        assertThat(Files.isDirectory(ROOT.resolve("new/nested"))).isTrue();
        HttpResponse<String> mkdirAgain = postJson(API_BASE + "/directories", "{\"root\":\"rootA\",\"path\":\"new/nested\"}");
        assertThat(mkdirAgain.statusCode()).isEqualTo(409);

        HttpResponse<String> nonEmpty = delete(API_BASE + "/files?root=rootA&path=browse-docs");
        assertThat(nonEmpty.statusCode()).isEqualTo(409);
        HttpResponse<String> deleteFile = delete(API_BASE + "/files?root=rootA&path=browse-docs/readme.txt");
        assertThat(deleteFile.statusCode()).isEqualTo(204);
        assertThat(Files.exists(ROOT.resolve("browse-docs/readme.txt"))).isFalse();
        HttpResponse<String> deleteEmpty = delete(API_BASE + "/files?root=rootA&path=browse-docs");
        assertThat(deleteEmpty.statusCode()).isEqualTo(204);

        HttpResponse<String> traversal = send("GET", API_BASE + "/files?root=rootA&path=" + encode("../outside"), null, null);
        assertThat(traversal.statusCode()).isEqualTo(400);
        HttpResponse<String> internal = send("GET", API_BASE + "/files?root=rootA&path=" + encode(".file-hub"), null, null);
        assertThat(internal.statusCode()).isEqualTo(400);
    }

    @Test
    void recursiveDeleteAndBatchDeleteWork() throws Exception {
        Path tree = ROOT.resolve("delete-tree");
        Files.createDirectories(tree.resolve("nested/empty"));
        Files.writeString(tree.resolve("a.txt"), "a");
        Files.writeString(tree.resolve("nested/b.txt"), "b");

        // 非递归删除非空目录仍返回 409
        assertThat(delete(API_BASE + "/files?root=rootA&path=delete-tree").statusCode()).isEqualTo(409);
        // 递归删除目录及其全部内容
        HttpResponse<String> recursive = delete(API_BASE + "/files?root=rootA&path=delete-tree&recursive=true");
        assertThat(recursive.statusCode()).isEqualTo(204);
        assertThat(Files.exists(tree)).isFalse();
        // 共享目录本身与内部目录不能被递归删除
        assertThat(delete(API_BASE + "/files?root=rootA&path=&recursive=true").statusCode()).isEqualTo(400);
        assertThat(delete(API_BASE + "/files?root=rootA&path=" + encode(".file-hub") + "&recursive=true").statusCode())
                .isEqualTo(400);
        assertThat(delete(API_BASE + "/files?root=rootA&path=" + encode("../outside") + "&recursive=true").statusCode())
                .isEqualTo(400);
        assertThat(Files.isDirectory(ROOT)).isTrue();
        assertThat(Files.isDirectory(ROOT.resolve(".file-hub"))).isTrue();

        // 批量删除（不递归）：文件与空目录成功，非空目录 CONFLICT、不存在 NOT_FOUND
        Files.createDirectories(ROOT.resolve("batch/empty"));
        Files.createDirectories(ROOT.resolve("batch/full/sub"));
        Files.writeString(ROOT.resolve("batch/full/sub/c.txt"), "c");
        Files.writeString(ROOT.resolve("batch/f1.txt"), "1");
        HttpResponse<String> partial = postJson(API_BASE + "/files/batch-delete",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"batch/f1.txt\"},{\"root\":\"rootA\",\"path\":\"batch/empty\"},"
                        + "{\"root\":\"rootA\",\"path\":\"batch/full\"},{\"root\":\"rootA\",\"path\":\"batch/missing.txt\"}]}");
        assertThat(partial.statusCode()).as(partial.body()).isEqualTo(200);
        assertThat(partial.body()).contains("\"deleted\"").contains("batch/f1.txt").contains("batch/empty");
        assertThat(partial.body()).contains("\"code\":\"CONFLICT\"").contains("\"code\":\"NOT_FOUND\"");
        assertThat(Files.exists(ROOT.resolve("batch/f1.txt"))).isFalse();
        assertThat(Files.exists(ROOT.resolve("batch/empty"))).isFalse();
        assertThat(Files.exists(ROOT.resolve("batch/full/sub/c.txt"))).isTrue();

        // 递归批量删除：同时选中父目录、子文件与重复项也能全部成功
        HttpResponse<String> recursiveBatch = postJson(API_BASE + "/files/batch-delete",
                "{\"recursive\":true,\"items\":[{\"root\":\"rootA\",\"path\":\"batch/full\"},"
                        + "{\"root\":\"rootA\",\"path\":\"batch/full/sub/c.txt\"},{\"root\":\"rootA\",\"path\":\"batch/full\"}]}");
        assertThat(recursiveBatch.statusCode()).isEqualTo(200);
        assertThat(recursiveBatch.body()).contains("\"failed\":[]");
        assertThat(Files.exists(ROOT.resolve("batch/full"))).isFalse();

        // 参数校验
        assertThat(postJson(API_BASE + "/files/batch-delete", "{\"items\":[]}").statusCode()).isEqualTo(400);
        assertThat(postJson(API_BASE + "/files/batch-delete", "{\"items\":[{\"root\":\"\",\"path\":\"x\"}]}").statusCode())
                .isEqualTo(400);
        HttpResponse<String> traversalBatch = postJson(API_BASE + "/files/batch-delete",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"../outside\"}]}");
        assertThat(traversalBatch.statusCode()).isEqualTo(200);
        assertThat(traversalBatch.body()).contains("\"code\":\"BAD_REQUEST\"");
    }

    @Test
    void directDownloadSupportsHeadAndRange() throws Exception {
        byte[] content = deterministicBytes(4096);
        Files.createDirectories(ROOT.resolve("download-docs"));
        Path file = ROOT.resolve("download-docs/direct.bin");
        Files.write(file, content);

        String url = API_BASE + "/files/download?root=rootA&path=" + encode("download-docs/direct.bin");
        HttpResponse<byte[]> full = sendBytes("GET", url, null, null);
        assertThat(full.statusCode()).isEqualTo(200);
        assertThat(full.body()).isEqualTo(content);
        assertThat(full.headers().firstValue("Content-Disposition")).isPresent();
        assertThat(full.headers().firstValue("Accept-Ranges")).contains("bytes");

        HttpResponse<byte[]> part = sendBytes("GET", url, "Range", "bytes=100-199");
        assertThat(part.statusCode()).isEqualTo(206);
        assertThat(part.body()).isEqualTo(Arrays.copyOfRange(content, 100, 200));
        assertThat(part.headers().firstValue("Content-Range")).contains("bytes 100-199/4096");

        HttpResponse<byte[]> head = sendBytes("HEAD", url, null, null);
        assertThat(head.statusCode()).isEqualTo(200);
        assertThat(head.headers().firstValue("Content-Length")).contains("4096");
        assertThat(head.body()).isEmpty();

        HttpResponse<byte[]> unsatisfiable = sendBytes("GET", url, "Range", "bytes=5000-");
        assertThat(unsatisfiable.statusCode()).isEqualTo(416);
    }

    @Test
    void resumableChunkUploadSupportsOutOfOrderAndDuplicateParts() throws Exception {
        byte[] content = deterministicBytes(2 * 1024 * 1024 + 500);
        String targetDir = "uploads/" + System.nanoTime();
        String initBody = "{\"root\":\"rootA\",\"targetPath\":\"" + targetDir
                + "\",\"fileName\":\"large.bin\",\"size\":" + content.length + "}";
        HttpResponse<String> init = postJson(API_BASE + "/uploads", initBody);
        assertThat(init.statusCode()).isEqualTo(201);
        String uploadId = extract(uploadIdPattern(), init.body());
        assertThat(uploadId).matches("[0-9a-f]{32}");
        assertThat(extractInt(init.body(), "totalParts")).isEqualTo(3);
        assertThat(extractInt(init.body(), "chunkSize")).isEqualTo(1024 * 1024);
        assertThat(Files.isDirectory(ROOT.resolve(targetDir))).isTrue();

        // 乱序上传最后一个分片
        HttpResponse<String> part2 = putPart(uploadId, 2, Arrays.copyOfRange(content, 2 * 1024 * 1024, content.length));
        assertThat(part2.statusCode()).isEqualTo(200);
        assertThat(extractInt(part2.body(), "uploadedPartsCount")).isEqualTo(1);

        // 同一分片重复上传保持幂等
        byte[] part0 = Arrays.copyOfRange(content, 0, 1024 * 1024);
        assertThat(putPart(uploadId, 0, part0).statusCode()).isEqualTo(200);
        HttpResponse<String> duplicate = putPart(uploadId, 0, part0);
        assertThat(duplicate.statusCode()).isEqualTo(200);
        assertThat(extractInt(duplicate.body(), "uploadedPartsCount")).isEqualTo(2);

        HttpResponse<String> status = send("GET", API_BASE + "/uploads/" + uploadId, null, null);
        assertThat(status.statusCode()).isEqualTo(200);
        assertThat(uploadedParts(status.body())).isEqualTo("[0,2]");

        // 缺失分片时不能直接完成
        HttpResponse<String> earlyComplete = postJson(API_BASE + "/uploads/" + uploadId + "/complete", "{}");
        assertThat(earlyComplete.statusCode()).isEqualTo(409);

        // 分片长度不足不写入进度
        byte[] part1 = Arrays.copyOfRange(content, 1024 * 1024, 2 * 1024 * 1024);
        HttpResponse<String> shortPart = putPart(uploadId, 1, Arrays.copyOf(part1, 100));
        assertThat(shortPart.statusCode()).isEqualTo(400);
        assertThat(uploadedParts(send("GET", API_BASE + "/uploads/" + uploadId, null, null).body())).isEqualTo("[0,2]");

        HttpResponse<String> part1Response = putPart(uploadId, 1, part1);
        assertThat(part1Response.statusCode()).isEqualTo(200);
        assertThat(extractInt(part1Response.body(), "uploadedPartsCount")).isEqualTo(3);

        HttpResponse<String> complete = postJson(API_BASE + "/uploads/" + uploadId + "/complete", "{}");
        assertThat(complete.statusCode()).isEqualTo(200);
        assertThat(text(complete.body(), "path")).isEqualTo(targetDir + "/large.bin");
        assertThat(Files.readAllBytes(ROOT.resolve(targetDir + "/large.bin"))).isEqualTo(content);

        HttpResponse<String> afterComplete = send("GET", API_BASE + "/uploads/" + uploadId, null, null);
        assertThat(afterComplete.statusCode()).isEqualTo(404);
    }

    @Test
    void uploadSupportsOverwriteCancelAndConflict() throws Exception {
        byte[] first = deterministicBytes(2048);
        String targetDir = "overwrite/" + System.nanoTime();
        Path finalFile = ROOT.resolve(targetDir + "/same.bin");
        Files.createDirectories(finalFile.getParent());
        Files.write(finalFile, new byte[]{1, 2, 3});

        String initBody = "{\"root\":\"rootA\",\"targetPath\":\"" + targetDir
                + "\",\"fileName\":\"same.bin\",\"size\":" + first.length + "}";
        assertThat(postJson(API_BASE + "/uploads", initBody).statusCode()).isEqualTo(409);

        HttpResponse<String> overwriteInit = postJson(API_BASE + "/uploads",
                "{\"root\":\"rootA\",\"targetPath\":\"" + targetDir
                        + "\",\"fileName\":\"same.bin\",\"size\":" + first.length + ",\"overwrite\":true}");
        assertThat(overwriteInit.statusCode()).isEqualTo(201);
        String uploadId = extract(uploadIdPattern(), overwriteInit.body());
        assertThat(putPart(uploadId, 0, first).statusCode()).isEqualTo(200);
        assertThat(postJson(API_BASE + "/uploads/" + uploadId + "/complete", "{}").statusCode()).isEqualTo(200);
        assertThat(Files.readAllBytes(finalFile)).isEqualTo(first);

        HttpResponse<String> cancelInit = postJson(API_BASE + "/uploads", initBody.replace("same.bin", "cancel.bin"));
        assertThat(cancelInit.statusCode()).isEqualTo(201);
        String cancelId = extract(uploadIdPattern(), cancelInit.body());
        assertThat(delete(API_BASE + "/uploads/" + cancelId).statusCode()).isEqualTo(204);
        assertThat(send("GET", API_BASE + "/uploads/" + cancelId, null, null).statusCode()).isEqualTo(404);
    }

    @Test
    void uploadingVideoAutomaticallyGeneratesCover() throws Exception {
        Path sourceVideo = WORK.resolve("upload-source.mp4");
        createTestVideo(sourceVideo);
        byte[] videoBytes = Files.readAllBytes(sourceVideo);
        String targetDir = "video-uploads/" + System.nanoTime();
        String initBody = "{\"root\":\"rootA\",\"targetPath\":\"" + targetDir
                + "\",\"fileName\":\"uploaded.mp4\",\"size\":" + videoBytes.length + "}";
        HttpResponse<String> init = postJson(API_BASE + "/uploads", initBody);
        assertThat(init.statusCode()).isEqualTo(201);
        String uploadId = extract(uploadIdPattern(), init.body());
        assertThat(putPart(uploadId, 0, videoBytes).statusCode()).isEqualTo(200);
        HttpResponse<String> complete = postJson(API_BASE + "/uploads/" + uploadId + "/complete", "{}");
        assertThat(complete.statusCode()).isEqualTo(200);
        assertThat(text(complete.body(), "path")).isEqualTo(targetDir + "/uploaded.mp4");

        Path coverFile = COVERS.resolve(coverFileName("rootA", targetDir + "/uploaded.mp4"));
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline && !Files.isRegularFile(coverFile)) {
            Thread.sleep(100);
        }
        assertThat(coverFile).exists();
        BufferedImage cover = ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(coverFile)));
        assertThat(cover).isNotNull();
        assertThat(cover.getWidth()).isEqualTo(160);
        assertThat(cover.getHeight()).isEqualTo(90);

        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + METADATA_DB.toString().replace('\\', '/'));
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT status, thumbnail_file, width, height
                     FROM video_thumbnail WHERE root = ? AND rel_path = ?
                     """)) {
            statement.setString(1, "rootA");
            statement.setString(2, targetDir + "/uploaded.mp4");
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("status")).isEqualTo("READY");
                assertThat(rs.getString("thumbnail_file")).isEqualTo(coverFile.getFileName().toString());
                assertThat(rs.getInt("width")).isEqualTo(160);
                assertThat(rs.getInt("height")).isEqualTo(90);
            }
        }
    }

    @Test
    void uploadingImageAutomaticallyGeneratesPersistedThumbnail() throws Exception {
        BufferedImage image = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.ORANGE);
            graphics.fillRect(0, 0, 400, 200);
        } finally {
            graphics.dispose();
        }
        Path sourceImage = WORK.resolve("upload-source.png");
        ImageIO.write(image, "png", sourceImage.toFile());
        byte[] imageBytes = Files.readAllBytes(sourceImage);
        String targetDir = "image-uploads/" + System.nanoTime();
        String initBody = "{\"root\":\"rootA\",\"targetPath\":\"" + targetDir
                + "\",\"fileName\":\"uploaded.png\",\"size\":" + imageBytes.length + "}";
        HttpResponse<String> init = postJson(API_BASE + "/uploads", initBody);
        assertThat(init.statusCode()).isEqualTo(201);
        String uploadId = extract(uploadIdPattern(), init.body());
        assertThat(putPart(uploadId, 0, imageBytes).statusCode()).isEqualTo(200);
        HttpResponse<String> complete = postJson(API_BASE + "/uploads/" + uploadId + "/complete", "{}");
        assertThat(complete.statusCode()).isEqualTo(200);
        String relativePath = targetDir + "/uploaded.png";
        assertThat(text(complete.body(), "path")).isEqualTo(relativePath);

        Path thumbnailFile = IMAGES.resolve(coverFileName("rootA", relativePath));
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline && !Files.isRegularFile(thumbnailFile)) {
            Thread.sleep(100);
        }
        assertThat(thumbnailFile).exists();
        BufferedImage thumbnail = ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(thumbnailFile)));
        assertThat(thumbnail).isNotNull();
        assertThat(thumbnail.getWidth()).isEqualTo(320);
        assertThat(thumbnail.getHeight()).isEqualTo(160);

        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + IMAGE_METADATA_DB.toString().replace('\\', '/'));
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT status, thumbnail_file, width, height, source_size
                     FROM image_thumbnail WHERE root = ? AND rel_path = ?
                     """)) {
            statement.setString(1, "rootA");
            statement.setString(2, relativePath);
            try (ResultSet rs = statement.executeQuery()) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString("status")).isEqualTo("READY");
                assertThat(rs.getString("thumbnail_file")).isEqualTo(thumbnailFile.getFileName().toString());
                assertThat(rs.getInt("width")).isEqualTo(320);
                assertThat(rs.getInt("height")).isEqualTo(160);
                assertThat(rs.getLong("source_size")).isEqualTo(imageBytes.length);
            }
        }
    }

    private static void createTestVideo(Path file) throws IOException {
        BufferedImage frame = new BufferedImage(160, 90, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = frame.createGraphics();
        try {
            graphics.setColor(Color.MAGENTA);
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

    private static String coverFileName(String root, String relPath) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest((root + "\u0000" + relPath).getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash) + ".jpg";
    }

    private static Pattern uploadIdPattern() {
        return UPLOAD_ID_PATTERN;
    }

    private static String extract(Pattern pattern, String json) {
        Matcher matcher = pattern.matcher(json);
        assertThat(matcher.find()).as("JSON 中应匹配 %s: %s", pattern, json).isTrue();
        return matcher.group(1);
    }

    private static int extractInt(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*(\\d+)").matcher(json);
        assertThat(matcher.find()).as("JSON 中应包含字段 %s: %s", field, json).isTrue();
        return Integer.parseInt(matcher.group(1));
    }

    private static String text(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        assertThat(matcher.find()).as("JSON 中应包含字段 %s: %s", field, json).isTrue();
        return matcher.group(1);
    }

    private static List<String> namesIn(String json) {
        List<String> names = new ArrayList<>();
        Matcher matcher = NAME_PATTERN.matcher(json);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    private static String uploadedParts(String json) {
        Matcher matcher = Pattern.compile("\"uploadedParts\"\\s*:\\s*\\[([^\\]]*)]").matcher(json);
        assertThat(matcher.find()).as("JSON 中应包含 uploadedParts: %s", json).isTrue();
        return "[" + matcher.group(1).replaceAll("\\s+", "") + "]";
    }

    private HttpResponse<String> putPart(String uploadId, int partNumber, byte[] body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + API_BASE + "/uploads/" + uploadId
                        + "/parts/" + partNumber))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/octet-stream")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> postJson(String path, String json) throws Exception {
        return send("POST", path, "application/json", json);
    }

    private HttpResponse<String> delete(String path) throws Exception {
        return send("DELETE", path, null, null);
    }

    private HttpResponse<String> send(String method, String path, String contentType, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(30));
        if (contentType != null) {
            builder.header("Content-Type", contentType);
        }
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<byte[]> sendBytes(String method, String path, String headerName, String headerValue) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .timeout(Duration.ofSeconds(30));
        if (headerName != null) {
            builder.header(headerName, headerValue);
        }
        if ("HEAD".equals(method)) {
            builder.method("HEAD", HttpRequest.BodyPublishers.noBody());
        } else {
            builder.GET();
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + port;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("download-admin-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static byte[] deterministicBytes(int length) {
        byte[] data = new byte[length];
        for (int i = 0; i < length; i++) {
            data[i] = (byte) (i * 31 + 7);
        }
        return data;
    }
}