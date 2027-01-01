package cn.com.zhangfuxing.filehub;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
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
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.api-token=test-token",
        "file-hub.store.type=default",
        "file-hub.auth.enabled=false",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.archive.max-entries=6000",
        "file-hub.archive.max-total-size=10MB",
        "file-hub.thumbnail.scan-on-startup=false"
})
class ArchiveExtractCancelApiTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");

    static {
        try {
            Files.createDirectories(ROOT_A);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @LocalServerPort
    int port;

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
    void cancellingRunningTaskStopsExtractionAndCleansStaging() throws Exception {
        Path zip = ROOT_A.resolve("t1/many.zip");
        Files.createDirectories(zip.getParent());
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip), StandardCharsets.UTF_8)) {
            for (int i = 0; i < 5000; i++) {
                zos.putNextEntry(new ZipEntry("f" + i + ".txt"));
                zos.write('x');
                zos.closeEntry();
            }
        }

        HttpResponse<String> started = post("/api/admin/files/extract/tasks",
                "{\"root\":\"rootA\",\"path\":\"t1/many.zip\"}");
        assertThat(started.statusCode()).isEqualTo(200);
        String taskId = extractJson(started.body(), "taskId");

        // 等任务真正开始写出少量条目后立刻取消，避免取消发生在任务提交之前
        long deadline = System.currentTimeMillis() + 10_000;
        String running = "";
        while (System.currentTimeMillis() < deadline) {
            HttpResponse<String> view = get("/api/admin/files/extract/tasks/" + taskId);
            running = view.body();
            if (!running.contains("\"state\":\"RUNNING\"") || jsonLong(running, "processedEntries") > 0) {
                break;
            }
            Thread.sleep(10);
        }
        assertThat(running).contains("\"state\":\"RUNNING\"");

        HttpResponse<String> cancel = post("/api/admin/files/extract/tasks/" + taskId + "/cancel", "");
        assertThat(cancel.statusCode()).isEqualTo(200);
        assertThat(cancel.body()).contains("\"taskId\":\"" + taskId + "\"");

        String finalBody = awaitState(taskId, "CANCELLED");
        assertThat(finalBody).contains("\"state\":\"CANCELLED\"");
        assertThat(finalBody).contains("解压已取消");
        assertThat(finalBody).doesNotContain("\"state\":\"SUCCESS\"");
        assertThat(Files.exists(ROOT_A.resolve("t1/many"))).isFalse();
        assertThat(Files.exists(zip)).isTrue();
        try (var children = Files.list(ROOT_A.resolve("t1"))) {
            assertThat(children.map(p -> p.getFileName().toString()).toList())
                    .noneMatch(name -> name.startsWith(".file-hub-extract-"));
        }
    }

    @Test
    void cancellingFinishedTaskDoesNotChangeResult() throws Exception {
        Path zip = ROOT_A.resolve("t2/small.zip");
        Files.createDirectories(zip.getParent());
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(zip), StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("a.txt"));
            zos.write("alpha".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        HttpResponse<String> started = post("/api/admin/files/extract/tasks",
                "{\"root\":\"rootA\",\"path\":\"t2/small.zip\"}");
        assertThat(started.statusCode()).isEqualTo(200);
        String taskId = extractJson(started.body(), "taskId");
        String finished = awaitState(taskId, "SUCCESS");
        assertThat(finished).contains("\"state\":\"SUCCESS\"");

        HttpResponse<String> cancel = post("/api/admin/files/extract/tasks/" + taskId + "/cancel", "");
        assertThat(cancel.statusCode()).isEqualTo(200);
        assertThat(cancel.body()).contains("\"state\":\"SUCCESS\"");
        assertThat(Files.readString(ROOT_A.resolve("t2/small/a.txt"))).isEqualTo("alpha");
    }

    private String awaitState(String taskId, String expectedState) throws Exception {
        long deadline = System.currentTimeMillis() + 20_000;
        String body = "";
        while (System.currentTimeMillis() < deadline) {
            HttpResponse<String> view = get("/api/admin/files/extract/tasks/" + taskId);
            assertThat(view.statusCode()).isEqualTo(200);
            body = view.body();
            if (body.contains("\"state\":\"" + expectedState + "\"")
                    || (body.contains("\"state\":\"FAILED\"") && !"FAILED".equals(expectedState))) {
                return body;
            }
            Thread.sleep(30);
        }
        return body;
    }

    private HttpResponse<String> get(String path) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(uri(path))
                        .timeout(Duration.ofSeconds(10))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static String extractJson(String json, String field) {
        String marker = "\"" + field + "\":\"";
        int start = json.indexOf(marker);
        assertThat(start).isGreaterThanOrEqualTo(0);
        int valueStart = start + marker.length();
        int end = json.indexOf('"', valueStart);
        return json.substring(valueStart, end);
    }

    private static long jsonLong(String json, String field) {
        String marker = "\"" + field + "\":";
        int start = json.indexOf(marker);
        assertThat(start).isGreaterThanOrEqualTo(0);
        int valueStart = start + marker.length();
        int end = valueStart;
        while (end < json.length() && Character.isDigit(json.charAt(end))) {
            end++;
        }
        return Long.parseLong(json.substring(valueStart, end));
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("filehub-extract-cancel-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
