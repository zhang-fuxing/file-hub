package cn.com.zhangfuxing.filehub;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.junit.jupiter.api.Assumptions;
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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.api-token=test-token",
        "file-hub.store.type=default",
        "file-hub.auth.enabled=false",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.archive.max-entries=4",
        "file-hub.archive.max-total-size=1KB",
        "file-hub.thumbnail.scan-on-startup=false"
})
class ArchiveExtractApiTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws Exception {
        Files.createDirectories(ROOT_A);
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/link.db").toString());
        registry.add("file-hub.auth.db-path", () -> WORK.resolve("db/auth.db").toString());
        registry.add("file-hub.favorites.file", () -> WORK.resolve("favorites.json").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.thumbnail.directory", () -> WORK.resolve("thumbnails").toString());
    }

    @Test
    void extractsZipToSiblingFolderAndKeepsArchive() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("a.txt", "alpha");
        entries.put("sub/b.txt", "beta");
        Path zip = writeZip(ROOT_A.resolve("t1/pack.zip"), entries);

        HttpResponse<String> response = extract("rootA", "t1/pack.zip", null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"targetName\":\"pack\"");
        assertThat(response.body()).contains("\"targetPath\":\"t1/pack\"");
        assertThat(response.body()).contains("\"engine\":\"java\"");
        assertThat(response.body()).contains("\"fileCount\":2");
        assertThat(Files.readString(ROOT_A.resolve("t1/pack/a.txt"))).isEqualTo("alpha");
        assertThat(Files.readString(ROOT_A.resolve("t1/pack/sub/b.txt"))).isEqualTo("beta");
        assertThat(Files.exists(zip)).isTrue();
    }

    @Test
    void conflictTargetFolderGetsNumberedSuffix() throws Exception {
        writeZip(ROOT_A.resolve("t2/pack.zip"), Map.of("a.txt", "alpha"));
        Files.createDirectories(ROOT_A.resolve("t2/pack"));
        Files.writeString(ROOT_A.resolve("t2/pack/existing.txt"), "keep");

        HttpResponse<String> response = extract("rootA", "t2/pack.zip", null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"targetName\":\"pack (2)\"");
        assertThat(Files.readString(ROOT_A.resolve("t2/pack (2)/a.txt"))).isEqualTo("alpha");
        assertThat(Files.readString(ROOT_A.resolve("t2/pack/existing.txt"))).isEqualTo("keep");
    }

    @Test
    void rejectsZipSlipEntryAndLeavesNothingBehind() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("../evil.txt", "evil");
        entries.put("ok.txt", "ok");
        writeZip(ROOT_A.resolve("t3/slip.zip"), entries);

        HttpResponse<String> response = extract("rootA", "t3/slip.zip", null);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("非法路径");
        assertThat(Files.exists(ROOT_A.resolve("t3/evil.txt"))).isFalse();
        assertThat(Files.exists(ROOT_A.resolve("evil.txt"))).isFalse();
        assertThat(Files.exists(ROOT_A.resolve("t3/slip"))).isFalse();
        try (var children = Files.list(ROOT_A.resolve("t3"))) {
            assertThat(children.map(p -> p.getFileName().toString()).toList())
                    .noneMatch(name -> name.startsWith(".file-hub-extract-"));
        }
    }

    @Test
    void extractsTarGz() throws Exception {
        Path tgz = ROOT_A.resolve("t4/kit.tar.gz");
        Files.createDirectories(tgz.getParent());
        ByteArrayOutputStream tarBytes = new ByteArrayOutputStream();
        try (TarArchiveOutputStream tar = new TarArchiveOutputStream(tarBytes)) {
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            writeTarEntry(tar, "dir/a.txt", "alpha");
            writeTarEntry(tar, "b.txt", "beta");
        }
        try (GZIPOutputStream gz = new GZIPOutputStream(Files.newOutputStream(tgz))) {
            tarBytes.writeTo(gz);
        }

        HttpResponse<String> response = extract("rootA", "t4/kit.tar.gz", null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"targetName\":\"kit\"");
        assertThat(response.body()).contains("\"engine\":\"java\"");
        assertThat(Files.readString(ROOT_A.resolve("t4/kit/dir/a.txt"))).isEqualTo("alpha");
        assertThat(Files.readString(ROOT_A.resolve("t4/kit/b.txt"))).isEqualTo("beta");
    }

    @Test
    void extractsGbkEncodedZipNames() throws Exception {
        Path zip = ROOT_A.resolve("t5/gbk.zip");
        Files.createDirectories(zip.getParent());
        try (ZipArchiveOutputStream zos = new ZipArchiveOutputStream(Files.newOutputStream(zip))) {
            zos.setEncoding("GBK");
            zos.setCreateUnicodeExtraFields(ZipArchiveOutputStream.UnicodeExtraFieldPolicy.NEVER);
            ZipArchiveEntry entry = new ZipArchiveEntry("资料/说明.txt");
            zos.putArchiveEntry(entry);
            zos.write("你好".getBytes(StandardCharsets.UTF_8));
            zos.closeArchiveEntry();
        }

        HttpResponse<String> response = extract("rootA", "t5/gbk.zip", null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(Files.readString(ROOT_A.resolve("t5/gbk/资料/说明.txt"))).isEqualTo("你好");
    }

    @Test
    void rejectsTooManyEntries() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        for (int i = 1; i <= 6; i++) {
            entries.put("f" + i + ".txt", "x");
        }
        writeZip(ROOT_A.resolve("t6/many.zip"), entries);

        HttpResponse<String> response = extract("rootA", "t6/many.zip", null);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("条目数超过限制");
        assertThat(Files.exists(ROOT_A.resolve("t6/many"))).isFalse();
    }

    @Test
    void rejectsTooLargeExtractedSize() throws Exception {
        writeZip(ROOT_A.resolve("t7/big.zip"), Map.of("big.txt", "x".repeat(2048)));

        HttpResponse<String> response = extract("rootA", "t7/big.zip", null);

        assertThat(response.statusCode()).isEqualTo(400);
        assertThat(response.body()).contains("总大小超过限制");
        assertThat(Files.exists(ROOT_A.resolve("t7/big"))).isFalse();
    }

    @Test
    void extractionPrefetchesImageThumbnailsInBackground() throws Exception {
        BufferedImage image = new BufferedImage(160, 100, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.ORANGE);
            graphics.fillRect(0, 0, 160, 100);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);
        assertThat(png.size()).isLessThanOrEqualTo(1024);

        Path zip = ROOT_A.resolve("t11/photos.zip");
        Files.createDirectories(zip.getParent());
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip), StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("album/photo.png"));
            zos.write(png.toByteArray());
            zos.closeEntry();
        }

        HttpResponse<String> response = extract("rootA", "t11/photos.zip", null);
        assertThat(response.statusCode()).isEqualTo(200);

        Path imagesDir = WORK.resolve("thumbnails/images");
        long deadline = System.currentTimeMillis() + 10_000;
        long generated = 0;
        while (System.currentTimeMillis() < deadline) {
            if (Files.isDirectory(imagesDir)) {
                try (var files = Files.list(imagesDir)) {
                    generated = files.filter(Files::isRegularFile).count();
                }
            }
            if (generated > 0) {
                break;
            }
            Thread.sleep(50);
        }
        assertThat(generated).isGreaterThan(0);
    }

    @Test
    void extractsPasswordProtectedZipWithSevenZip() throws Exception {
        Path encDir = WORK.resolve("encsrc");
        Files.createDirectories(encDir);
        Files.writeString(encDir.resolve("secret.txt"), "top-secret");
        Files.writeString(encDir.resolve("second.txt"), "second-file");
        Path zip = ROOT_A.resolve("t8/secret.zip");
        Files.createDirectories(zip.getParent());
        Process process;
        try {
            process = new ProcessBuilder("7z", "a", "-tzip", "-psecret", zip.toString(),
                    "secret.txt", "second.txt")
                    .directory(encDir.toFile())
                    .redirectErrorStream(true)
                    .start();
        } catch (IOException e) {
            Assumptions.assumeTrue(false, "7z not available: " + e.getMessage());
            return;
        }
        process.getOutputStream().close();
        process.getInputStream().readAllBytes();
        Assumptions.assumeTrue(process.waitFor() == 0, "7z failed to create test archive");

        HttpResponse<String> wrong = extract("rootA", "t8/secret.zip", "wrong-password");
        assertThat(wrong.statusCode()).isEqualTo(400);
        assertThat(wrong.body()).contains("密码");

        HttpResponse<String> started = startExtractTask("rootA", "t8/secret.zip", "secret");
        assertThat(started.statusCode()).isEqualTo(200);
        String body = awaitExtractTask(extractJson(started.body(), "taskId"), "SUCCESS");
        assertThat(body).contains("\"state\":\"SUCCESS\"");
        assertThat(body).contains("\"engine\":\"7z\"");
        assertThat(body).contains("\"percent\":100");
        // 7-Zip 列表输出按条目逐块统计，不能把多个条目合并成一个导致进度总量错误
        assertThat(body).contains("\"totalEntries\":2");
        assertThat(body).contains("\"processedEntries\":2");
        assertThat(body).contains("\"totalBytes\":21");
        assertThat(Files.readString(ROOT_A.resolve("t8/secret/secret.txt"))).isEqualTo("top-secret");
        assertThat(Files.readString(ROOT_A.resolve("t8/secret/second.txt"))).isEqualTo("second-file");
    }

    @Test
    void asyncExtractTaskReportsProgressAndCompletes() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("a.txt", "alpha");
        entries.put("sub/b.txt", "beta");
        writeZip(ROOT_A.resolve("t9/async.zip"), entries);

        HttpResponse<String> started = startExtractTask("rootA", "t9/async.zip", null);
        assertThat(started.statusCode()).isEqualTo(200);
        assertThat(started.body()).contains("\"state\":");
        String taskId = extractJson(started.body(), "taskId");
        assertThat(taskId).isNotBlank();

        String finalBody = awaitExtractTask(taskId, "SUCCESS");
        assertThat(finalBody).contains("\"state\":\"SUCCESS\"");
        assertThat(finalBody).contains("\"percent\":100");
        assertThat(finalBody).contains("\"processedBytes\":");
        assertThat(finalBody).contains("\"totalBytes\":");
        assertThat(finalBody).contains("\"elapsedMillis\":");
        assertThat(finalBody).contains("\"targetName\":\"async\"");
        assertThat(finalBody).contains("\"targetPath\":\"t9/async\"");
        assertThat(finalBody).contains("\"fileCount\":2");
        assertThat(finalBody).contains("\"engine\":\"java\"");
        assertThat(Files.readString(ROOT_A.resolve("t9/async/a.txt"))).isEqualTo("alpha");
        assertThat(Files.readString(ROOT_A.resolve("t9/async/sub/b.txt"))).isEqualTo("beta");
    }

    @Test
    void asyncExtractTaskFailureIsReported() throws Exception {
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("../evil.txt", "evil");
        writeZip(ROOT_A.resolve("t10/bad.zip"), entries);

        HttpResponse<String> started = startExtractTask("rootA", "t10/bad.zip", null);
        assertThat(started.statusCode()).isEqualTo(200);
        String taskId = extractJson(started.body(), "taskId");

        String finalBody = awaitExtractTask(taskId, "FAILED");
        assertThat(finalBody).contains("\"state\":\"FAILED\"");
        assertThat(finalBody).contains("非法路径");
        assertThat(Files.exists(ROOT_A.resolve("t10/bad"))).isFalse();
    }

    @Test
    void unknownExtractTaskReturns404() throws Exception {
        HttpResponse<String> response = HTTP.send(
                HttpRequest.newBuilder(uri("/api/admin/files/extract/tasks/not-exist"))
                        .timeout(Duration.ofSeconds(10)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(response.statusCode()).isEqualTo(404);

        HttpResponse<String> cancel = HTTP.send(
                HttpRequest.newBuilder(uri("/api/admin/files/extract/tasks/not-exist/cancel"))
                        .timeout(Duration.ofSeconds(10))
                        .POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertThat(cancel.statusCode()).isEqualTo(404);
        assertThat(cancel.body()).contains("解压任务不存在");
    }

    private HttpResponse<String> startExtractTask(String root, String path, String password) throws Exception {
        String json = "{\"root\":\"" + root + "\",\"path\":\"" + path + "\""
                + (password == null ? "" : ",\"password\":\"" + password + "\"") + "}";
        HttpRequest request = HttpRequest.newBuilder(uri("/api/admin/files/extract/tasks"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String awaitExtractTask(String taskId, String expectedState) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        String body = "";
        while (System.currentTimeMillis() < deadline) {
            HttpResponse<String> response = HTTP.send(
                    HttpRequest.newBuilder(uri("/api/admin/files/extract/tasks/" + taskId))
                            .timeout(Duration.ofSeconds(10)).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            assertThat(response.statusCode()).isEqualTo(200);
            body = response.body();
            if (body.contains("\"state\":\"" + expectedState + "\"") || body.contains("\"state\":\"FAILED\"")) {
                return body;
            }
            Thread.sleep(30);
        }
        return body;
    }

    private static String extractJson(String json, String field) {
        String marker = "\"" + field + "\":\"";
        int start = json.indexOf(marker);
        assertThat(start).isGreaterThanOrEqualTo(0);
        int valueStart = start + marker.length();
        int end = json.indexOf('"', valueStart);
        return json.substring(valueStart, end);
    }

    private HttpResponse<String> extract(String root, String path, String password) throws Exception {
        String json = "{\"root\":\"" + root + "\",\"path\":\"" + path + "\""
                + (password == null ? "" : ",\"password\":\"" + password + "\"") + "}";
        HttpRequest request = HttpRequest.newBuilder(uri("/api/admin/files/extract"))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static Path writeZip(Path zip, Map<String, String> entries) throws IOException {
        Files.createDirectories(zip.getParent());
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(entry.getKey()));
                zos.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return zip;
    }

    private static void writeTarEntry(TarArchiveOutputStream tar, String name, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        TarArchiveEntry entry = new TarArchiveEntry(name);
        entry.setSize(bytes.length);
        tar.putArchiveEntry(entry);
        tar.write(bytes);
        tar.closeArchiveEntry();
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("filehub-extract-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
