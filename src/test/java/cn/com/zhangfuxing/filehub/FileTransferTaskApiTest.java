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
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.api-token=test-token",
        "file-hub.store.type=default",
        "file-hub.auth.enabled=false",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.thumbnail.scan-on-startup=false"
})
class FileTransferTaskApiTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");
    private static final Path THUMBNAILS = WORK.resolve("thumbnails");
    private static final Path IMAGE_METADATA_DB = THUMBNAILS.resolve("image-metadata.db");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(ROOT_A);
        Files.createDirectories(ROOT_B.resolve("sub"));
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/link.db").toString());
        registry.add("file-hub.auth.db-path", () -> WORK.resolve("db/auth.db").toString());
        registry.add("file-hub.favorites.file", () -> WORK.resolve("favorites.json").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.roots[1].name", () -> "rootB");
        registry.add("file-hub.roots[1].path", ROOT_B::toString);
        registry.add("file-hub.thumbnail.directory", THUMBNAILS::toString);
    }

    @Test
    void copyTaskCopiesDirectoryAndReportsResult() throws Exception {
        Path src = ROOT_A.resolve("copy-src");
        Files.createDirectories(src.resolve("nested"));
        Files.writeString(src.resolve("a.txt"), "alpha");
        Files.writeString(src.resolve("nested/b.txt"), "beta");

        HttpResponse<String> started = postJson("/api/admin/files/copy/tasks",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"copy-src\"}],\"targetRoot\":\"rootB\",\"targetPath\":\"sub\"}");
        assertThat(started.statusCode()).isEqualTo(200);
        assertThat(started.body()).contains("\"state\":\"RUNNING\"");
        assertThat(started.body()).contains("\"copy\":true");
        String taskId = extractString(started.body(), "taskId");
        String finished = awaitTask(taskId, "SUCCESS");
        assertThat(finished).contains("\"percent\":100");
        assertThat(finished).contains("\"totalItems\":1");
        assertThat(finished).contains("\"succeededItems\":1");
        assertThat(finished).contains("\"failedItems\":0");
        assertThat(finished).contains("\"totalEntries\":2");
        assertThat(finished).contains("\"targetRoot\":\"rootB\"");
        assertThat(finished).contains("\"path\":\"sub/copy-src\"");
        assertThat(finished).contains("\"failed\":[]");
        assertThat(Files.readString(ROOT_B.resolve("sub/copy-src/a.txt"))).isEqualTo("alpha");
        assertThat(Files.readString(ROOT_B.resolve("sub/copy-src/nested/b.txt"))).isEqualTo("beta");
        assertThat(Files.readString(ROOT_A.resolve("copy-src/a.txt"))).isEqualTo("alpha");
        assertThat(listStagingEntries(ROOT_B.resolve("sub"))).isEmpty();
    }

    @Test
    void moveTaskMovesItemsAndReportsPerItemFailures() throws Exception {
        Files.createDirectories(ROOT_A.resolve("move-src"));
        Files.writeString(ROOT_A.resolve("move-src/a.txt"), "move-a");
        Files.writeString(ROOT_A.resolve("move-src/conflict.txt"), "conflict-src");
        Files.writeString(ROOT_B.resolve("sub/conflict.txt"), "already-there");

        HttpResponse<String> started = postJson("/api/admin/files/move/tasks",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"move-src/a.txt\"},"
                        + "{\"root\":\"rootA\",\"path\":\"move-src/conflict.txt\"},"
                        + "{\"root\":\"rootA\",\"path\":\"move-src/missing.txt\"}],"
                        + "\"targetRoot\":\"rootB\",\"targetPath\":\"sub\"}");
        assertThat(started.statusCode()).isEqualTo(200);
        String taskId = extractString(started.body(), "taskId");
        String finished = awaitTask(taskId, "SUCCESS");
        assertThat(finished).contains("\"totalItems\":3");
        assertThat(finished).contains("\"succeededItems\":1");
        assertThat(finished).contains("\"failedItems\":2");
        assertThat(finished).contains("\"copy\":false");
        assertThat(finished).contains("\"code\":\"CONFLICT\"");
        assertThat(finished).contains("\"code\":\"NOT_FOUND\"");
        assertThat(Files.exists(ROOT_A.resolve("move-src/a.txt"))).isFalse();
        assertThat(Files.readString(ROOT_B.resolve("sub/a.txt"))).isEqualTo("move-a");
        assertThat(Files.readString(ROOT_A.resolve("move-src/conflict.txt"))).isEqualTo("conflict-src");
        assertThat(Files.readString(ROOT_B.resolve("sub/conflict.txt"))).isEqualTo("already-there");
        assertThat(listStagingEntries(ROOT_B.resolve("sub"))).isEmpty();
    }

    @Test
    void cancellingCopyTaskCleansStagingAndKeepsCompletedItems() throws Exception {
        Files.createDirectories(ROOT_A.resolve("cancel-src"));
        Files.writeString(ROOT_A.resolve("cancel-src/a-small.txt"), "small");
        Path big = ROOT_A.resolve("cancel-src/z-big.bin");
        createLargeFile(big, 256L * 1024 * 1024);

        HttpResponse<String> started = postJson("/api/admin/files/copy/tasks",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"cancel-src/a-small.txt\"},"
                        + "{\"root\":\"rootA\",\"path\":\"cancel-src/z-big.bin\"}],"
                        + "\"targetRoot\":\"rootB\",\"targetPath\":\"sub\"}");
        assertThat(started.statusCode()).isEqualTo(200);
        String taskId = extractString(started.body(), "taskId");

        // 等第一项复制完成、大文件开始复制后立刻取消
        long deadline = System.currentTimeMillis() + 15_000;
        String running = "";
        while (System.currentTimeMillis() < deadline) {
            running = get("/api/admin/files/transfer/tasks/" + taskId).body();
            if (!running.contains("\"state\":\"RUNNING\"")) {
                break;
            }
            if (extractLong(running, "processedItems") >= 1
                    && extractLong(running, "processedBytes") > 5) {
                break;
            }
            Thread.sleep(2);
        }
        assertThat(running).contains("\"state\":\"RUNNING\"");

        HttpResponse<String> cancel = postJson(
                "/api/admin/files/transfer/tasks/" + taskId + "/cancel", null);
        assertThat(cancel.statusCode()).isEqualTo(200);
        String finished = awaitTask(taskId, "CANCELLED");
        assertThat(finished).contains("\"state\":\"CANCELLED\"");
        assertThat(finished).contains("\"path\":\"sub/a-small.txt\"");
        assertThat(finished).doesNotContain("\"path\":\"sub/z-big.bin\"");
        assertThat(finished).contains("\"error\":\"已取消\"");

        assertThat(Files.readString(ROOT_B.resolve("sub/a-small.txt"))).isEqualTo("small");
        assertThat(ROOT_B.resolve("sub/z-big.bin")).doesNotExist();
        assertThat(listStagingEntries(ROOT_B.resolve("sub"))).isEmpty();
        assertThat(Files.exists(big)).isTrue();
        assertThat(Files.size(big)).isEqualTo(256L * 1024 * 1024);
        assertThat(Files.readString(ROOT_A.resolve("cancel-src/a-small.txt"))).isEqualTo("small");

        // 清理大文件，避免测试临时目录占用空间
        Files.deleteIfExists(big);
    }

    @Test
    void movingDirectoryInvalidatesOldThumbnailMetadata() throws Exception {
        Path album = ROOT_A.resolve("album");
        Path album2 = ROOT_A.resolve("album2");
        Files.createDirectories(album);
        Files.createDirectories(album2);
        writePng(album.resolve("pic.png"));
        writePng(album2.resolve("other.png"));

        for (String path : List.of("album/pic.png", "album2/other.png")) {
            HttpResponse<byte[]> thumb = HTTP.send(HttpRequest.newBuilder(
                            uri("/api/admin/files/thumbnail?root=rootA&path="
                                    + encode(path) + "&size=64"))
                    .GET().build(), HttpResponse.BodyHandlers.ofByteArray());
            assertThat(thumb.statusCode()).isEqualTo(200);
        }
        assertThat(imageMetadataCount("rootA", "album/pic.png")).isEqualTo(1);
        assertThat(imageMetadataCount("rootA", "album2/other.png")).isEqualTo(1);

        HttpResponse<String> started = postJson("/api/admin/files/move/tasks",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"album\"}],\"targetRoot\":\"rootB\",\"targetPath\":\"sub\"}");
        assertThat(started.statusCode()).isEqualTo(200);
        String finished = awaitTask(extractString(started.body(), "taskId"), "SUCCESS");
        assertThat(finished).contains("\"succeededItems\":1");

        assertThat(imageMetadataCount("rootA", "album/pic.png")).isZero();
        assertThat(imageMetadataCount("rootB", "sub/album/pic.png")).isZero();
        // 前缀相邻目录（album2）不应被误删
        assertThat(imageMetadataCount("rootA", "album2/other.png")).isEqualTo(1);
        assertThat(ROOT_B.resolve("sub/album/pic.png")).exists();
        assertThat(ROOT_A.resolve("album/pic.png")).doesNotExist();
    }

    private String awaitTask(String taskId, String expectedState) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        String body = "";
        while (System.currentTimeMillis() < deadline) {
            HttpResponse<String> response = get("/api/admin/files/transfer/tasks/" + taskId);
            assertThat(response.statusCode()).isEqualTo(200);
            body = response.body();
            if (body.contains("\"state\":\"" + expectedState + "\"")) {
                return body;
            }
            assertThat(body).doesNotContain("\"state\":\"FAILED\"");
            if (!"CANCELLED".equals(expectedState)) {
                assertThat(body).doesNotContain("\"state\":\"CANCELLED\"");
            }
            Thread.sleep(15);
        }
        throw new AssertionError("task did not reach " + expectedState + ": " + body);
    }

    private static void createLargeFile(Path file, long size) throws IOException {
        byte[] chunk = new byte[1024 * 1024];
        for (int i = 0; i < chunk.length; i++) {
            chunk[i] = (byte) (i * 31);
        }
        try (FileChannel channel = FileChannel.open(file,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.wrap(chunk);
            long remaining = size;
            while (remaining > 0) {
                buffer.clear();
                buffer.limit((int) Math.min(chunk.length, remaining));
                channel.write(buffer);
                remaining -= buffer.limit();
            }
        }
    }

    private static void writePng(Path file) throws IOException {
        BufferedImage image = new BufferedImage(400, 200, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.CYAN);
            graphics.fillRect(0, 0, 400, 200);
        } finally {
            graphics.dispose();
        }
        ImageIO.write(image, "png", file.toFile());
    }

    private static List<Path> listStagingEntries(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> stream = Files.list(dir)) {
            return stream.filter(p -> p.getFileName().toString().startsWith(".file-hub-transfer-")).toList();
        }
    }

    private static int imageMetadataCount(String root, String relPath) throws Exception {
        try (Connection connection = DriverManager.getConnection(
                "jdbc:sqlite:" + IMAGE_METADATA_DB.toString().replace('\\', '/'));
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

    private static String extractString(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(field) + "\":\"([^\"]*)\"").matcher(json);
        assertThat(matcher.find()).as("field %s in %s", field, json).isTrue();
        return matcher.group(1);
    }

    private static long extractLong(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(field) + "\":(\\d+)").matcher(json);
        assertThat(matcher.find()).as("field %s in %s", field, json).isTrue();
        return Long.parseLong(matcher.group(1));
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return send(HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10)).GET());
    }

    private HttpResponse<String> postJson(String path, String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10));
        if (json == null || json.isEmpty()) {
            builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8));
        }
        return send(builder);
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("filehub-transfer-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
