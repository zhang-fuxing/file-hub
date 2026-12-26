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
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.auth.enabled=false",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.storage.cache-seconds=60"
})
class StorageOverviewApiTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        writeBytes(ROOT_A.resolve("img.png"), 1000);
        writeBytes(ROOT_A.resolve("docs/report.txt"), 300);
        writeBytes(ROOT_A.resolve("video.mp4"), 5000);
        // 回收站文件：不计入主统计，单独统计
        writeBytes(ROOT_A.resolve(".file-hub/trash/20260101-120000-abcdef/payload"), 777);

        writeBytes(ROOT_B.resolve("song.mp3"), 2000);
        writeBytes(ROOT_B.resolve("bundle.zip"), 400);
        writeBytes(ROOT_B.resolve("unknown.bin"), 50);
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.database.sqlite.path", () -> WORK.resolve("meta/file-hub-meta.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.roots[1].name", () -> "rootB");
        registry.add("file-hub.roots[1].path", ROOT_B::toString);
    }

    @Test
    void overviewCountsRootsTypesTrashLargestFilesAndRespectsCache() throws Exception {
        HttpResponse<String> first = get("/api/admin/storage/overview");
        assertThat(first.statusCode()).isEqualTo(200);
        String body = first.body();

        assertThat(body)
                .contains("\"root\":\"rootA\"")
                .contains("\"size\":6300")
                .contains("\"files\":3")
                .contains("\"directories\":1")
                .contains("\"trashSize\":777")
                .contains("\"trashFiles\":1");
        assertThat(body)
                .contains("\"root\":\"rootB\"")
                .contains("\"size\":2450")
                .contains("\"files\":3");
        // 汇总：6300 + 2450 = 8750，6 个文件、1 个子目录
        assertThat(body).contains("\"totals\":{\"size\":8750,\"files\":6,\"directories\":1,"
                + "\"trashSize\":777,\"trashFiles\":1");
        // 类型分布（按 图片/视频/音频/文档/压缩包/其他 顺序输出）
        assertThat(body).contains("\"image\":{\"count\":1,\"size\":1000}");
        assertThat(body).contains("\"video\":{\"count\":1,\"size\":5000}");
        assertThat(body).contains("\"audio\":{\"count\":1,\"size\":2000}");
        assertThat(body).contains("\"document\":{\"count\":1,\"size\":300}");
        assertThat(body).contains("\"archive\":{\"count\":1,\"size\":400}");
        assertThat(body).contains("\"other\":{\"count\":1,\"size\":50}");
        // 最大文件：video.mp4 排第一
        int videoIndex = body.indexOf("\"largestFiles\":[{\"root\":\"rootA\",\"path\":\"video.mp4\"");
        assertThat(videoIndex).as("最大文件应以 video.mp4 开头: " + body).isGreaterThanOrEqualTo(0);

        // 缓存生效：新增文件后不带 refresh 仍返回缓存
        writeBytes(ROOT_B.resolve("extra.bin"), 123);
        HttpResponse<String> cached = get("/api/admin/storage/overview");
        assertThat(cached.body()).contains("\"totals\":{\"size\":8750");

        // refresh=true 强制重算
        HttpResponse<String> refreshed = get("/api/admin/storage/overview?refresh=true");
        assertThat(refreshed.body()).contains("\"totals\":{\"size\":8873,\"files\":7");
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return HTTP.send(HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(15)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static void writeBytes(Path path, int size) throws IOException {
        Files.createDirectories(path.getParent());
        Files.write(path, new byte[size]);
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("filehub-storage-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
