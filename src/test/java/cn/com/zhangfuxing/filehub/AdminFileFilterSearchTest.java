package cn.com.zhangfuxing.filehub;

import org.junit.jupiter.api.BeforeAll;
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
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false"
})
class AdminFileFilterSearchTest {

    private static final Pattern NAME_PATTERN = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"");
    private static final String API_BASE = "/api/admin";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT = WORK.resolve("rootF");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT.resolve("archive"));
        Files.createDirectories(ROOT.resolve("folder"));
        writeFile(ROOT.resolve("small.txt"), 10, 1000);
        writeFile(ROOT.resolve("medium.txt"), 100, 5000);
        writeFile(ROOT.resolve("large.txt"), 1000, 10000);
        writeFile(ROOT.resolve("photo.jpg"), 300, 6000);
        writeFile(ROOT.resolve("folder/child.txt"), 50, 3000);
        Files.setLastModifiedTime(ROOT.resolve("archive"), FileTime.fromMillis(2000));
        Files.setLastModifiedTime(ROOT.resolve("folder"), FileTime.fromMillis(4000));
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootF");
        registry.add("file-hub.roots[0].path", ROOT::toString);
    }

    @Test
    void filtersBySizeRangeAndKeepsDirectories() throws Exception {
        HttpResponse<String> response = get("/files?root=rootF&minSize=50&maxSize=300");
        assertThat(response.statusCode()).isEqualTo(200);
        // 目录不受大小筛选影响，仍在结果中
        assertThat(entryNames(response.body())).containsExactly("archive", "folder", "medium.txt", "photo.jpg");
        assertThat(longField(response.body(), "total")).isEqualTo(4);
        assertThat(longField(response.body(), "minSize")).isEqualTo(50);
        assertThat(longField(response.body(), "maxSize")).isEqualTo(300);

        HttpResponse<String> smallOnly = get("/files?root=rootF&maxSize=10");
        assertThat(entryNames(smallOnly.body())).containsExactly("archive", "folder", "small.txt");
    }

    @Test
    void filtersByModifiedTimeRange() throws Exception {
        HttpResponse<String> response = get("/files?root=rootF&modifiedAfter=2500&modifiedBefore=8000");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(entryNames(response.body())).containsExactly("archive", "folder", "medium.txt", "photo.jpg");
        assertThat(longField(response.body(), "modifiedAfter")).isEqualTo(2500);
        assertThat(longField(response.body(), "modifiedBefore")).isEqualTo(8000);
    }

    @Test
    void combinesKeywordTypeSizeAndTimeAcrossSubtree() throws Exception {
        HttpResponse<String> response = get(
                "/files?root=rootF&keyword=txt&scope=subtree&fileType=document&minSize=60&modifiedAfter=4000");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(entryNames(response.body())).containsExactly("large.txt", "medium.txt");

        HttpResponse<String> everything = get("/files?root=rootF&scope=all&minSize=200&maxSize=400");
        assertThat(everything.statusCode()).isEqualTo(200);
        assertThat(entryNames(everything.body()))
                .contains("photo.jpg")
                .doesNotContain("small.txt", "medium.txt", "large.txt", "child.txt");
    }

    @Test
    void rejectsInvalidFilters() throws Exception {
        assertThat(get("/files?root=rootF&minSize=-1").statusCode()).isEqualTo(400);
        assertThat(get("/files?root=rootF&minSize=500&maxSize=100").statusCode()).isEqualTo(400);
        assertThat(get("/files?root=rootF&modifiedAfter=8000&modifiedBefore=1000").statusCode()).isEqualTo(400);
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + API_BASE + path))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static List<String> entryNames(String json) {
        int start = json.indexOf("\"entries\":[");
        assertThat(start).as("响应应包含 entries 字段: %s", json).isGreaterThanOrEqualTo(0);
        int from = start + "\"entries\":[".length();
        int end = json.indexOf("],\"page\":", from);
        assertThat(end).as("响应应包含分页字段: %s", json).isGreaterThanOrEqualTo(from);
        String entries = json.substring(from, end);
        List<String> names = new ArrayList<>();
        Matcher matcher = NAME_PATTERN.matcher(entries);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    private static long longField(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*(-?\\d+)").matcher(json);
        assertThat(matcher.find()).as("JSON 应包含数字字段 %s: %s", field, json).isTrue();
        return Long.parseLong(matcher.group(1));
    }

    private static void writeFile(Path path, int size, long modifiedMillis) throws IOException {
        Files.write(path, new byte[size]);
        Files.setLastModifiedTime(path, FileTime.fromMillis(modifiedMillis));
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-filter-search-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
