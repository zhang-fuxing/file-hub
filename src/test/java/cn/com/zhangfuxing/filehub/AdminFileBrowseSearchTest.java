package cn.com.zhangfuxing.filehub;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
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
class AdminFileBrowseSearchTest {

    private static final Pattern NAME_PATTERN = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"");
    private static final String API_BASE = "/api/admin";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");
    private static final Path ROOT_C = WORK.resolve("rootC");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT_A.resolve("archive"));
        Files.createDirectories(ROOT_A.resolve("docs/2026"));
        Files.createDirectories(ROOT_A.resolve("docs/.file-hub"));
        Files.createDirectories(ROOT_B.resolve("reports"));

        writeFile(ROOT_A.resolve("alpha.txt"), 30, 3000);
        writeFile(ROOT_A.resolve("beta.log"), 10, 1000);
        writeFile(ROOT_A.resolve("gamma.txt"), 20, 2000);
        writeFile(ROOT_A.resolve("archive/old.txt"), 5, 500);
        writeFile(ROOT_A.resolve("docs/readme.md"), 50, 1500);
        writeFile(ROOT_A.resolve("docs/notes.txt"), 20, 1200);
        writeFile(ROOT_A.resolve("docs/2026/report.txt"), 70, 900);
        writeFile(ROOT_A.resolve("docs/2026/summary.pdf"), 40, 800);
        writeFile(ROOT_A.resolve("docs/.file-hub/hidden.txt"), 1, 700);

        writeFile(ROOT_B.resolve("data.bin"), 80, 400);
        writeFile(ROOT_B.resolve("other.txt"), 25, 600);
        writeFile(ROOT_B.resolve("reports/q1.txt"), 15, 300);
        writeFile(ROOT_B.resolve("reports/april.txt"), 18, 200);

        Files.createDirectories(ROOT_C.resolve("folder1"));
        writeFile(ROOT_C.resolve("pic.jpg"), 80, 1000);
        writeFile(ROOT_C.resolve("photo.png"), 120, 2000);
        writeFile(ROOT_C.resolve("movie.mp4"), 500, 3000);
        writeFile(ROOT_C.resolve("song.mp3"), 300, 4000);
        writeFile(ROOT_C.resolve("book.pdf"), 200, 5000);
        writeFile(ROOT_C.resolve("manual.doc"), 60, 6000);
        writeFile(ROOT_C.resolve("bundle.zip"), 400, 7000);
        writeFile(ROOT_C.resolve("mystery.bin"), 60, 8000);
        writeFile(ROOT_C.resolve("noext"), 10, 9000);
        writeFile(ROOT_C.resolve("folder1/inside.bin"), 5, 10000);
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.roots[1].name", () -> "rootB");
        registry.add("file-hub.roots[1].path", ROOT_B::toString);
        registry.add("file-hub.roots[2].name", () -> "rootC");
        registry.add("file-hub.roots[2].path", ROOT_C::toString);
    }

    @Test
    void paginationAndSortingWorkForDirectory() throws Exception {
        HttpResponse<String> firstPage = get("/files?root=rootA&path=&page=0&size=2&sort=name&order=asc");
        assertThat(firstPage.statusCode()).isEqualTo(200);
        assertThat(entryNames(firstPage.body())).containsExactly("archive", "docs");
        assertThat(intField(firstPage.body(), "page")).isEqualTo(0);
        assertThat(intField(firstPage.body(), "size")).isEqualTo(2);
        assertThat(longField(firstPage.body(), "total")).isEqualTo(5);
        assertThat(boolField(firstPage.body(), "hasMore")).isTrue();

        HttpResponse<String> secondPage = get("/files?root=rootA&path=&page=1&size=2&sort=name&order=asc");
        assertThat(secondPage.statusCode()).isEqualTo(200);
        assertThat(entryNames(secondPage.body())).containsExactly("alpha.txt", "beta.log");
        assertThat(intField(secondPage.body(), "page")).isEqualTo(1);
        assertThat(boolField(secondPage.body(), "hasMore")).isTrue();

        HttpResponse<String> thirdPage = get("/files?root=rootA&path=&page=2&size=2&sort=name&order=asc");
        assertThat(thirdPage.statusCode()).isEqualTo(200);
        assertThat(entryNames(thirdPage.body())).containsExactly("gamma.txt");
        assertThat(boolField(thirdPage.body(), "hasMore")).isFalse();

        HttpResponse<String> sizeDesc = get("/files?root=rootA&path=&keyword=.&page=0&size=3&sort=size&order=desc");
        assertThat(sizeDesc.statusCode()).isEqualTo(200);
        assertThat(entryNames(sizeDesc.body())).containsExactly("alpha.txt", "gamma.txt", "beta.log");
        assertThat(boolField(sizeDesc.body(), "hasMore")).isFalse();

        HttpResponse<String> timeDesc = get("/files?root=rootA&path=&keyword=.&page=0&size=3&sort=lastModified&order=desc");
        assertThat(timeDesc.statusCode()).isEqualTo(200);
        assertThat(entryNames(timeDesc.body())).containsExactly("alpha.txt", "gamma.txt", "beta.log");

        HttpResponse<String> timeAsc = get("/files?root=rootA&path=&keyword=.&page=0&size=3&sort=lastModified&order=asc");
        assertThat(timeAsc.statusCode()).isEqualTo(200);
        assertThat(entryNames(timeAsc.body())).containsExactly("beta.log", "gamma.txt", "alpha.txt");

        // 兼容旧调用：不传分页/搜索/排序参数时仍返回第一页结构
        HttpResponse<String> legacyCall = get("/files?root=rootA&path=");
        assertThat(legacyCall.statusCode()).isEqualTo(200);
        assertThat(entryNames(legacyCall.body())).contains("docs");
        assertThat(longField(legacyCall.body(), "total")).isEqualTo(5);
        assertThat(boolField(legacyCall.body(), "hasMore")).isFalse();
        assertThat(legacyCall.body()).contains("\"root\":\"rootA\"", "\"page\":0", "\"size\":200");
    }

    @Test
    void keywordSearchSupportsDirectorySubtreeAndAllRootsScopes() throws Exception {
        HttpResponse<String> directorySearch = get("/files?root=rootA&path=docs&keyword=read&scope=directory");
        assertThat(directorySearch.statusCode()).isEqualTo(200);
        assertThat(entryNames(directorySearch.body())).containsExactly("readme.md");

        HttpResponse<String> directoryMiss = get("/files?root=rootA&path=&keyword=report&scope=directory");
        assertThat(directoryMiss.statusCode()).isEqualTo(200);
        assertThat(longField(directoryMiss.body(), "total")).isZero();
        assertThat(entryNames(directoryMiss.body())).isEmpty();

        HttpResponse<String> subtreeFile = get("/files?root=rootA&path=&keyword=report&scope=subtree");
        assertThat(subtreeFile.statusCode()).isEqualTo(200);
        assertThat(entryNames(subtreeFile.body())).containsExactly("report.txt");
        assertThat(subtreeFile.body()).contains("\"root\":\"rootA\"", "\"path\":\"docs/2026/report.txt\"", "\"scope\":\"subtree\"");

        HttpResponse<String> subtreeDirectory = get("/files?root=rootA&path=&keyword=2026&scope=subtree");
        assertThat(subtreeDirectory.statusCode()).isEqualTo(200);
        assertThat(entryNames(subtreeDirectory.body())).containsExactly("2026");
        assertThat(subtreeDirectory.body()).contains("\"type\":\"directory\"", "\"path\":\"docs/2026\"");

        HttpResponse<String> hidden = get("/files?root=rootA&path=&keyword=hidden&scope=subtree");
        assertThat(hidden.statusCode()).isEqualTo(200);
        assertThat(longField(hidden.body(), "total")).isZero();

        HttpResponse<String> allRootsPage0 = get("/files?scope=all&keyword=txt&page=0&size=3&sort=name&order=asc");
        assertThat(allRootsPage0.statusCode()).isEqualTo(200);
        assertThat(entryNames(allRootsPage0.body())).containsExactly("alpha.txt", "april.txt", "gamma.txt");
        assertThat(longField(allRootsPage0.body(), "total")).isEqualTo(8);
        assertThat(boolField(allRootsPage0.body(), "hasMore")).isTrue();
        assertThat(allRootsPage0.body()).contains("\"scope\":\"all\"", "\"root\":\"rootA\"", "\"root\":\"rootB\"");

        HttpResponse<String> allRootsPage2 = get("/files?scope=all&keyword=txt&page=2&size=3&sort=name&order=asc");
        assertThat(allRootsPage2.statusCode()).isEqualTo(200);
        assertThat(entryNames(allRootsPage2.body())).containsExactly("q1.txt", "report.txt");
        assertThat(boolField(allRootsPage2.body(), "hasMore")).isFalse();
        assertThat(allRootsPage2.body()).contains("\"root\":\"rootA\"", "\"path\":\"docs/2026/report.txt\"",
                "\"root\":\"rootB\"", "\"path\":\"reports/q1.txt\"");

        // 大小写不敏感
        HttpResponse<String> caseInsensitive = get("/files?root=rootA&path=&keyword=REPORT&scope=subtree");
        assertThat(caseInsensitive.statusCode()).isEqualTo(200);
        assertThat(entryNames(caseInsensitive.body())).containsExactly("report.txt");
    }

    @Test
    void fileTypeIsReturnedAndCanBeFilteredAndSorted() throws Exception {
        HttpResponse<String> entriesWithType = get("/files?root=rootA&path=&keyword=alpha.txt");
        assertThat(entriesWithType.statusCode()).isEqualTo(200);
        assertThat(entriesWithType.body()).contains("\"fileType\":\"document\"", "\"extension\":\"txt\"");

        HttpResponse<String> typeAsc = get("/files?root=rootC&path=&sort=type&order=asc&size=50");
        assertThat(typeAsc.statusCode()).isEqualTo(200);
        assertThat(entryNames(typeAsc.body())).containsExactly(
                "folder1", "pic.jpg", "photo.png", "movie.mp4", "song.mp3",
                "manual.doc", "book.pdf", "bundle.zip", "noext", "mystery.bin");
        assertThat(typeAsc.body()).contains("\"sort\":\"type\"", "\"fileType\":\"\"");

        HttpResponse<String> typeDesc = get("/files?root=rootC&path=&sort=type&order=desc&size=50");
        assertThat(typeDesc.statusCode()).isEqualTo(200);
        assertThat(entryNames(typeDesc.body())).containsExactly(
                "folder1", "mystery.bin", "noext", "bundle.zip", "book.pdf",
                "manual.doc", "song.mp3", "movie.mp4", "photo.png", "pic.jpg");

        HttpResponse<String> aliasSort = get("/files?root=rootC&path=&sort=fileType&order=asc&size=50");
        assertThat(aliasSort.statusCode()).isEqualTo(200);
        assertThat(entryNames(aliasSort.body())).containsExactly(
                "folder1", "pic.jpg", "photo.png", "movie.mp4", "song.mp3",
                "manual.doc", "book.pdf", "bundle.zip", "noext", "mystery.bin");

        HttpResponse<String> images = get("/files?root=rootC&path=&fileType=image&sort=type&order=asc");
        assertThat(images.statusCode()).isEqualTo(200);
        assertThat(entryNames(images.body())).containsExactly("pic.jpg", "photo.png");
        assertThat(longField(images.body(), "total")).isEqualTo(2);
        assertThat(images.body()).contains("\"fileType\":\"image\"", "\"extension\":\"jpg\"", "\"extension\":\"png\"");

        HttpResponse<String> documents = get("/files?root=rootC&path=&fileType=document&sort=type&order=asc");
        assertThat(documents.statusCode()).isEqualTo(200);
        assertThat(entryNames(documents.body())).containsExactly("manual.doc", "book.pdf");

        HttpResponse<String> others = get("/files?root=rootC&path=&fileType=other&sort=type&order=asc");
        assertThat(others.statusCode()).isEqualTo(200);
        assertThat(entryNames(others.body())).containsExactly("noext", "mystery.bin");
        assertThat(others.body()).contains("\"extension\":\"\"");

        HttpResponse<String> directories = get("/files?root=rootC&path=&fileType=directory");
        assertThat(directories.statusCode()).isEqualTo(200);
        assertThat(entryNames(directories.body())).containsExactly("folder1");
        assertThat(directories.body()).contains("\"fileType\":\"directory\"");

        HttpResponse<String> allTypes = get("/files?root=rootC&path=&fileType=all&size=50");
        assertThat(allTypes.statusCode()).isEqualTo(200);
        assertThat(longField(allTypes.body(), "total")).isEqualTo(10);

        // 关键字、范围与类型筛选可组合
        HttpResponse<String> combined = get("/files?root=rootC&path=&keyword=p&fileType=image&sort=type&order=asc");
        assertThat(combined.statusCode()).isEqualTo(200);
        assertThat(entryNames(combined.body())).containsExactly("pic.jpg", "photo.png");

        HttpResponse<String> subtreeDocument = get("/files?root=rootC&path=&scope=subtree&keyword=manual&fileType=document");
        assertThat(subtreeDocument.statusCode()).isEqualTo(200);
        assertThat(entryNames(subtreeDocument.body())).containsExactly("manual.doc");
        assertThat(subtreeDocument.body()).contains("\"path\":\"manual.doc\"");

        // 全局搜索按类型筛选只返回匹配类型的条目
        HttpResponse<String> allRootImages = get("/files?scope=all&fileType=image&sort=type&order=asc");
        assertThat(allRootImages.statusCode()).isEqualTo(200);
        assertThat(entryNames(allRootImages.body())).containsExactly("pic.jpg", "photo.png");
        assertThat(longField(allRootImages.body(), "total")).isEqualTo(2);
        assertThat(allRootImages.body()).contains("\"fileType\":\"image\"");

        // 类型筛选与分页兼容：先筛后分页
        HttpResponse<String> paged = get("/files?root=rootC&path=&fileType=document&sort=type&order=asc&page=1&size=1");
        assertThat(paged.statusCode()).isEqualTo(200);
        assertThat(entryNames(paged.body())).containsExactly("book.pdf");
        assertThat(longField(paged.body(), "total")).isEqualTo(2);
        assertThat(boolField(paged.body(), "hasMore")).isFalse();
    }

    @Test
    void invalidQueryParametersReturnBadRequest() throws Exception {
        assertThat(get("/files?root=rootA&page=-1").statusCode()).isEqualTo(400);
        assertThat(get("/files?root=rootA&size=0").statusCode()).isEqualTo(400);
        assertThat(get("/files?root=rootA&size=501").statusCode()).isEqualTo(400);
        assertThat(get("/files?root=rootA&scope=unknown").statusCode()).isEqualTo(400);
        assertThat(get("/files?root=rootA&sort=unknown").statusCode()).isEqualTo(400);
        assertThat(get("/files?root=rootA&fileType=unknown").statusCode()).isEqualTo(400);
        assertThat(get("/files?root=rootA&order=random").statusCode()).isEqualTo(400);
        assertThat(get("/files?scope=directory&keyword=x").statusCode()).isEqualTo(400);
        assertThat(get("/files?root=rootA&path=" + encode("../outside")).statusCode()).isEqualTo(400);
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
        String entries = entriesJson(json);
        List<String> names = new ArrayList<>();
        Matcher matcher = NAME_PATTERN.matcher(entries);
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    private static String entriesJson(String json) {
        int start = json.indexOf("\"entries\":[");
        assertThat(start).as("响应应包含 entries 字段: %s", json).isGreaterThanOrEqualTo(0);
        int from = start + "\"entries\":[".length();
        int end = json.indexOf("],\"page\":", from);
        assertThat(end).as("响应应包含分页字段: %s", json).isGreaterThanOrEqualTo(from);
        return json.substring(from, end);
    }

    private static int intField(String json, String field) {
        return Integer.parseInt(topLevelStringField(json, field));
    }

    private static long longField(String json, String field) {
        return Long.parseLong(topLevelStringField(json, field));
    }

    private static boolean boolField(String json, String field) {
        return Boolean.parseBoolean(topLevelStringField(json, field));
    }

    private static String topLevelStringField(String json, String field) {
        int pageStart = json.indexOf("],\"page\":");
        assertThat(pageStart).as("响应应包含分页字段: %s", json).isGreaterThanOrEqualTo(0);
        return stringField(json.substring(pageStart), field);
    }

    private static String stringField(String json, String field) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*(\"[^\"]*\"|[^,}\\s]+)").matcher(json);
        assertThat(matcher.find()).as("JSON 应包含字段 %s: %s", field, json).isTrue();
        String raw = matcher.group(1);
        return raw.startsWith("\"") ? raw.substring(1, raw.length() - 1) : raw;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void writeFile(Path path, int size, long modifiedMillis) throws IOException {
        Files.write(path, new byte[size]);
        Files.setLastModifiedTime(path, FileTime.fromMillis(modifiedMillis));
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("download-browse-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}