package cn.com.zhangfuxing.filehub;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.api-token=test-token",
        "file-hub.store.type=default",
        "file-hub.auth.enabled=false",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.expire.default-ttl=2h",
        "file-hub.expire.max-ttl=6h",
        "file-hub.trash.enabled=true",
        "file-hub.trash.retention-days=7"
})
class FileManagementApiTest {

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");
    private static final Path UPDATES_DIR = WORK.resolve("updates");
    private static final Path FAVORITES_FILE = WORK.resolve("favorites.json");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(ROOT_A.resolve("docs"));
        Files.createDirectories(ROOT_A.resolve("work/sub"));
        Files.createDirectories(ROOT_B.resolve("sub"));
        writeFile(ROOT_A.resolve("docs/note.txt"), "root-a-docs-note");
        writeFile(ROOT_A.resolve("work/sub/deep.txt"), "deep-content");
        writeFile(ROOT_B.resolve("check.txt"), "root-b-check");
        writeFile(ROOT_A.resolve("one.txt"), "root-a-one");
        writeFile(ROOT_A.resolve("dup.txt"), "root-a-dup");
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", ROOT_A::toString);
        registry.add("file-hub.roots[1].name", () -> "rootB");
        registry.add("file-hub.roots[1].path", ROOT_B::toString);
        registry.add("file-hub.updates.directory", UPDATES_DIR::toString);
        registry.add("file-hub.favorites.file", FAVORITES_FILE::toString);
    }

    @Test
    void renameMoveAndCopyWork() throws Exception {
        writeFile(ROOT_A.resolve("docs/rename-me.txt"), "rename-content");
        // 重命名
        HttpResponse<String> renamed = postJson("/api/admin/files/rename",
                "{\"root\":\"rootA\",\"path\":\"docs/rename-me.txt\",\"newName\":\"renamed.txt\"}");
        assertThat(renamed.statusCode()).isEqualTo(200);
        assertThat(renamed.body()).contains("\"name\":\"renamed.txt\"");
        assertThat(Files.exists(ROOT_A.resolve("docs/renamed.txt"))).isTrue();
        assertThat(Files.exists(ROOT_A.resolve("docs/rename-me.txt"))).isFalse();
        // 冲突
        assertThat(postJson("/api/admin/files/rename",
                "{\"root\":\"rootA\",\"path\":\"docs/renamed.txt\",\"newName\":\"note.txt\"}").statusCode())
                .isEqualTo(409);
        // 非法名称
        assertThat(postJson("/api/admin/files/rename",
                "{\"root\":\"rootA\",\"path\":\"docs/renamed.txt\",\"newName\":\"../escape.txt\"}").statusCode())
                .isEqualTo(400);
        assertThat(postJson("/api/admin/files/rename",
                "{\"root\":\"rootA\",\"path\":\"docs/renamed.txt\",\"newName\":\".file-hub\"}").statusCode())
                .isEqualTo(400);

        // 复制文件到另一个共享目录
        HttpResponse<String> copied = postJson("/api/admin/files/copy",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"docs/renamed.txt\"}],\"targetRoot\":\"rootB\",\"targetPath\":\"sub\"}");
        assertThat(copied.statusCode()).isEqualTo(200);
        assertThat(copied.body()).contains("\"failed\":[]");
        assertThat(Files.readString(ROOT_B.resolve("sub/renamed.txt"))).isEqualTo("rename-content");
        assertThat(Files.exists(ROOT_A.resolve("docs/renamed.txt"))).isTrue();

        // 同目标再次复制冲突，源仍在
        HttpResponse<String> copyAgain = postJson("/api/admin/files/copy",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"docs/renamed.txt\"}],\"targetRoot\":\"rootB\",\"targetPath\":\"sub\"}");
        assertThat(copyAgain.statusCode()).isEqualTo(200);
        assertThat(copyAgain.body()).contains("\"code\":\"CONFLICT\"");

        // 跨共享目录移动回 rootA
        HttpResponse<String> moved = postJson("/api/admin/files/move",
                "{\"items\":[{\"root\":\"rootB\",\"path\":\"sub/renamed.txt\"}],\"targetRoot\":\"rootA\",\"targetPath\":\"work\"}");
        assertThat(moved.statusCode()).isEqualTo(200);
        assertThat(moved.body()).contains("\"failed\":[]");
        assertThat(Files.exists(ROOT_A.resolve("work/renamed.txt"))).isTrue();
        assertThat(Files.exists(ROOT_B.resolve("sub/renamed.txt"))).isFalse();

        // 复制目录（递归）
        HttpResponse<String> copyDir = postJson("/api/admin/files/copy",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"work\"}],\"targetRoot\":\"rootB\",\"targetPath\":\"sub\"}");
        assertThat(copyDir.statusCode()).isEqualTo(200);
        assertThat(copyDir.body()).contains("\"failed\":[]");
        assertThat(Files.readString(ROOT_B.resolve("sub/work/sub/deep.txt"))).isEqualTo("deep-content");

        // 目录复制到自身子目录被拒绝
        HttpResponse<String> copyIntoSelf = postJson("/api/admin/files/copy",
                "{\"items\":[{\"root\":\"rootB\",\"path\":\"sub/work\"}],\"targetRoot\":\"rootB\",\"targetPath\":\"sub/work/sub\"}");
        assertThat(copyIntoSelf.statusCode()).isEqualTo(200);
        assertThat(copyIntoSelf.body()).contains("\"code\":\"BAD_REQUEST\"");

        // 移动目录到目标已有同名项时失败
        Files.createDirectories(ROOT_A.resolve("work/work"));
        HttpResponse<String> moveConflict = postJson("/api/admin/files/move",
                "{\"items\":[{\"root\":\"rootB\",\"path\":\"sub/work\"}],\"targetRoot\":\"rootA\",\"targetPath\":\"work\"}");
        assertThat(moveConflict.statusCode()).isEqualTo(200);
        assertThat(moveConflict.body()).contains("\"code\":\"CONFLICT\"");
        assertThat(Files.exists(ROOT_B.resolve("sub/work"))).isTrue();

        // 不存在的目标目录
        assertThat(postJson("/api/admin/files/move",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"docs/renamed.txt\"}],\"targetRoot\":\"rootA\",\"targetPath\":\"no-such-dir\"}").statusCode())
                .isEqualTo(404);
        // 空 items
        assertThat(postJson("/api/admin/files/move",
                "{\"items\":[],\"targetRoot\":\"rootA\",\"targetPath\":\"\"}").statusCode())
                .isEqualTo(400);
    }

    @Test
    void archivePacksSelectedFilesAndDirectories() throws Exception {
        writeFile(ROOT_A.resolve("docs/archive-a.txt"), "archive-a");
        writeFile(ROOT_A.resolve("docs/archive-b.txt"), "archive-b");
        writeFile(ROOT_A.resolve("solo.txt"), "solo-file");
        writeFile(ROOT_B.resolve("other.txt"), "other-root");

        HttpResponse<byte[]> response = postBytes("/api/admin/files/archive",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"docs\"},{\"root\":\"rootA\",\"path\":\"solo.txt\"}]}");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).contains("application/zip");
        assertThat(response.headers().firstValue("Content-Disposition").orElse("")).contains("attachment");
        Map<String, String> entries = unzip(response.body());
        assertThat(entries).containsEntry("docs/archive-a.txt", "archive-a");
        assertThat(entries).containsEntry("docs/archive-b.txt", "archive-b");
        assertThat(entries).containsEntry("solo.txt", "solo-file");

        // 多个共享目录混合打包时顶层带共享目录名
        HttpResponse<byte[]> multiRoot = postBytes("/api/admin/files/archive",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"docs/archive-a.txt\"},{\"root\":\"rootB\",\"path\":\"other.txt\"}]}");
        assertThat(multiRoot.statusCode()).isEqualTo(200);
        Map<String, String> multiEntries = unzip(multiRoot.body());
        assertThat(multiEntries).containsEntry("rootA/archive-a.txt", "archive-a");
        assertThat(multiEntries).containsEntry("rootB/other.txt", "other-root");

        // 同名顶层项自动加序号
        writeFile(ROOT_A.resolve("docs/archive-a.txt"), "archive-a");
        HttpResponse<byte[]> duplicate = postBytes("/api/admin/files/archive",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"docs/archive-a.txt\"},{\"root\":\"rootA\",\"path\":\"solo.txt\"}]}");
        assertThat(duplicate.statusCode()).isEqualTo(200);
        Map<String, String> dupEntries = unzip(duplicate.body());
        assertThat(dupEntries.keySet()).contains("archive-a.txt", "solo.txt");

        assertThat(postBytes("/api/admin/files/archive", "{\"items\":[]}").statusCode()).isEqualTo(400);
        assertThat(postBytes("/api/admin/files/archive",
                "{\"items\":[{\"root\":\"rootA\",\"path\":\"missing-file.txt\"}]}").statusCode()).isEqualTo(404);
    }

    @Test
    void trashDeleteRestorePurgeAndEmptyFlow() throws Exception {
        // 删除文件进入回收站
        writeFile(ROOT_A.resolve("trash-me.txt"), "trash-content");
        assertThat(delete("/api/admin/files?root=rootA&path=trash-me.txt").statusCode()).isEqualTo(204);
        assertThat(Files.exists(ROOT_A.resolve("trash-me.txt"))).isFalse();
        assertThat(Files.exists(ROOT_A.resolve(".file-hub/trash"))).isTrue();

        // 列表不显示内部目录
        HttpResponse<String> browsed = get("/api/admin/files?root=rootA&path=&keyword=trash-me");
        assertThat(browsed.statusCode()).isEqualTo(200);
        assertThat(browsed.body()).doesNotContain("trash-me.txt");

        // 回收站列表包含该条目
        HttpResponse<String> trashList = get("/api/admin/trash");
        assertThat(trashList.statusCode()).isEqualTo(200);
        assertThat(trashList.body()).contains("\"name\":\"trash-me.txt\"").contains("\"root\":\"rootA\"");
        String id = firstTrashIdFor(trashList.body(), "trash-me.txt");
        assertThat(trashList.body()).contains("\"originalPath\":\"trash-me.txt\"");

        // 还原
        HttpResponse<String> restored = postJson("/api/admin/trash/" + id + "/restore", "");
        assertThat(restored.statusCode()).isEqualTo(200);
        assertThat(Files.readString(ROOT_A.resolve("trash-me.txt"))).isEqualTo("trash-content");
        assertThat(get("/api/admin/trash").body()).doesNotContain("trash-me.txt");

        // 非空目录不开启递归时拒绝，开启递归后进入回收站并可还原
        writeFile(ROOT_A.resolve("tree-trash/child.txt"), "tree-child");
        assertThat(delete("/api/admin/files?root=rootA&path=tree-trash&recursive=false").statusCode()).isEqualTo(409);
        assertThat(delete("/api/admin/files?root=rootA&path=tree-trash&recursive=true").statusCode()).isEqualTo(204);
        assertThat(Files.exists(ROOT_A.resolve("tree-trash"))).isFalse();
        String treeId = firstTrashIdFor(get("/api/admin/trash").body(), "tree-trash");
        assertThat(postJson("/api/admin/trash/" + treeId + "/restore", "").statusCode()).isEqualTo(200);
        assertThat(Files.readString(ROOT_A.resolve("tree-trash/child.txt"))).isEqualTo("tree-child");

        // 还原冲突：原位置被占用
        writeFile(ROOT_A.resolve("conflict-trash.txt"), "v1");
        assertThat(delete("/api/admin/files?root=rootA&path=conflict-trash.txt").statusCode()).isEqualTo(204);
        writeFile(ROOT_A.resolve("conflict-trash.txt"), "v2");
        String conflictId = firstTrashIdFor(get("/api/admin/trash").body(), "conflict-trash.txt");
        assertThat(postJson("/api/admin/trash/" + conflictId + "/restore", "").statusCode()).isEqualTo(409);

        // 永久删除
        assertThat(delete("/api/admin/trash/" + conflictId).statusCode()).isEqualTo(204);
        assertThat(get("/api/admin/trash").body()).doesNotContain("conflict-trash.txt");
        assertThat(Files.exists(ROOT_A.resolve("conflict-trash.txt"))).isTrue();

        // 清空回收站（需先清理其它测试留在 rootA 的条目不影响断言，只检查 removed >= 1）
        Files.deleteIfExists(ROOT_A.resolve("conflict-trash.txt"));
        writeFile(ROOT_A.resolve("to-empty-1.txt"), "e1");
        writeFile(ROOT_A.resolve("to-empty-2.txt"), "e2");
        assertThat(delete("/api/admin/files?root=rootA&path=to-empty-1.txt").statusCode()).isEqualTo(204);
        assertThat(delete("/api/admin/files?root=rootA&path=to-empty-2.txt").statusCode()).isEqualTo(204);
        HttpResponse<String> emptied = postJson("/api/admin/trash/empty", "{\"root\":\"rootA\"}");
        assertThat(emptied.statusCode()).isEqualTo(200);
        assertThat(emptied.body()).contains("\"root\":\"rootA\"");
        assertThat(get("/api/admin/trash").body()).doesNotContain("to-empty-1.txt").doesNotContain("to-empty-2.txt");

        // 非法编号
        assertThat(postJson("/api/admin/trash/bad-id/restore", "").statusCode()).isEqualTo(400);
        assertThat(delete("/api/admin/trash/bad-id").statusCode()).isEqualTo(400);
    }

    @Test
    void favoritesAndSharesWork() throws Exception {
        // 收藏目录
        HttpResponse<String> added = postJson("/api/admin/favorites", "{\"root\":\"rootA\",\"path\":\"docs\"}");
        assertThat(added.statusCode()).isEqualTo(200);
        assertThat(added.body()).contains("\"name\":\"docs\"").contains("\"directory\":true").contains("\"path\":\"docs\"");
        // 重复收藏幂等
        assertThat(postJson("/api/admin/favorites", "{\"root\":\"rootA\",\"path\":\"docs\"}").statusCode()).isEqualTo(200);
        HttpResponse<String> favorites = get("/api/admin/favorites");
        assertThat(favorites.statusCode()).isEqualTo(200);
        assertThat(favorites.body().split("\"root\":\"rootA\"", -1).length - 1).isEqualTo(1);
        // 不存在的路径 / 共享目录根
        assertThat(postJson("/api/admin/favorites", "{\"root\":\"rootA\",\"path\":\"no-such\"}").statusCode()).isEqualTo(404);
        assertThat(postJson("/api/admin/favorites", "{\"root\":\"rootA\",\"path\":\"\"}").statusCode()).isEqualTo(400);
        // 移除收藏
        assertThat(delete("/api/admin/favorites?root=rootA&path=docs").statusCode()).isEqualTo(204);
        assertThat(get("/api/admin/favorites").body()).doesNotContain("\"name\":\"docs\"");

        // 分享文件
        HttpResponse<String> created = postJson("/api/admin/shares",
                "{\"root\":\"rootA\",\"path\":\"docs/note.txt\",\"ttlSeconds\":3600}");
        assertThat(created.statusCode()).isEqualTo(201);
        String code = field(created.body(), "code");
        assertThat(created.body()).contains("\"root\":\"rootA\"").contains("\"fileName\":\"note.txt\"")
                .contains("\"expired\":false");
        assertThat(code).isNotBlank();
        // 列表包含
        assertThat(get("/api/admin/shares").body()).contains("\"code\":\"" + code + "\"");
        // 短链可访问
        HttpResponse<String> download = getRaw("/d/" + code);
        assertThat(download.statusCode()).isEqualTo(200);
        assertThat(download.body()).isEqualTo("root-a-docs-note");
        // 目录不能分享
        assertThat(postJson("/api/admin/shares", "{\"root\":\"rootA\",\"path\":\"docs\"}").statusCode()).isEqualTo(400);
        // ttl 非法
        assertThat(postJson("/api/admin/shares",
                "{\"root\":\"rootA\",\"path\":\"docs/note.txt\",\"ttlSeconds\":0}").statusCode()).isEqualTo(400);
        // 撤销
        assertThat(delete("/api/admin/shares/" + code).statusCode()).isEqualTo(204);
        assertThat(get("/api/admin/shares").body()).doesNotContain("\"code\":\"" + code + "\"");
        assertThat(getRaw("/d/" + code).statusCode()).isEqualTo(404);
        // 撤销不存在的分享
        assertThat(delete("/api/admin/shares/NotExistsCode").statusCode()).isEqualTo(404);
    }

    @Test
    void appUpdatesPublishDownloadMetaAndDelete() throws Exception {
        assertThat(get("/api/app-updates/android").statusCode()).isEqualTo(404);

        byte[] apkBytes = "FAKE-APK-BYTES-1.27.0".getBytes(StandardCharsets.UTF_8);
        String uploadPath = "/api/admin/app-updates/android?versionName=1.27.0&versionCode=31&fileName="
                + encode("file-hub-client-v1.27.0.apk") + "&notes=" + encode("修复若干问题");
        HttpResponse<String> uploaded = send(HttpRequest.newBuilder(uri(uploadPath))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/octet-stream")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(apkBytes)));
        assertThat(uploaded.statusCode()).isEqualTo(200);
        assertThat(uploaded.body()).contains("\"versionName\":\"1.27.0\"").contains("\"versionCode\":31")
                .contains("\"fileName\":\"file-hub-client-v1.27.0.apk\"").contains("\"size\":" + apkBytes.length)
                .contains("\"notes\":\"修复若干问题\"");
        String sha256 = field(uploaded.body(), "sha256");
        assertThat(sha256).hasSize(64);
        assertThat(Files.exists(UPDATES_DIR.resolve("android.json"))).isTrue();
        assertThat(Files.exists(UPDATES_DIR.resolve("android/file-hub-client-v1.27.0.apk"))).isTrue();

        // 公开查询
        HttpResponse<String> latest = get("/api/app-updates/android");
        assertThat(latest.statusCode()).isEqualTo(200);
        assertThat(latest.body()).contains("\"versionName\":\"1.27.0\"").contains("\"versionCode\":31")
                .contains("\"downloadUrl\":\"/api/app-updates/android/download\"");
        // 公开下载
        HttpResponse<byte[]> artifact = sendBytes(HttpRequest.newBuilder(uri("/api/app-updates/android/download")).GET());
        assertThat(artifact.statusCode()).isEqualTo(200);
        assertThat(artifact.body()).isEqualTo(apkBytes);
        assertThat(artifact.headers().firstValue("Content-Disposition").orElse(""))
                .contains("file-hub-client-v1.27.0.apk");

        // 只更新元数据
        HttpResponse<String> meta = send(HttpRequest.newBuilder(uri("/api/admin/app-updates/android/meta"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(
                        "{\"versionName\":\"1.27.1\",\"versionCode\":32,\"notes\":\"新说明\"}", StandardCharsets.UTF_8)));
        assertThat(meta.statusCode()).isEqualTo(200);
        assertThat(meta.body()).contains("\"versionName\":\"1.27.1\"").contains("\"versionCode\":32")
                .contains("\"fileName\":\"file-hub-client-v1.27.0.apk\"");
        assertThat(get("/api/app-updates/android").body()).contains("\"versionName\":\"1.27.1\"");
        assertThat(sendBytes(HttpRequest.newBuilder(uri("/api/app-updates/android/download")).GET()).statusCode())
                .isEqualTo(200);

        // 管理员列表
        assertThat(get("/api/admin/app-updates").body()).contains("\"platform\":\"android\"");
        // 非法平台
        assertThat(send(HttpRequest.newBuilder(uri("/api/admin/app-updates/Bad%20Platform?versionName=1.0&fileName=a.apk"))
                .header("Content-Type", "application/octet-stream")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(new byte[]{1, 2, 3}))).statusCode()).isEqualTo(400);
        // 空文件
        assertThat(send(HttpRequest.newBuilder(uri("/api/admin/app-updates/desktop?versionName=1.0&fileName=a.zip"))
                .header("Content-Type", "application/octet-stream")
                .PUT(HttpRequest.BodyPublishers.noBody())).statusCode()).isEqualTo(400);
        // 未上传就改元数据
        assertThat(send(HttpRequest.newBuilder(uri("/api/admin/app-updates/desktop/meta"))
                .header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString("{\"versionName\":\"1.0\",\"versionCode\":1}"))).statusCode())
                .isEqualTo(400);

        // 删除
        HttpResponse<String> deleted = send(HttpRequest.newBuilder(uri("/api/admin/app-updates/android")).DELETE());
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(get("/api/app-updates/android").statusCode()).isEqualTo(404);
        assertThat(Files.exists(UPDATES_DIR.resolve("android.json"))).isFalse();
        assertThat(Files.exists(UPDATES_DIR.resolve("android/file-hub-client-v1.27.0.apk"))).isFalse();
    }

    private static String firstTrashIdFor(String trashJson, String name) {
        Pattern pattern = Pattern.compile("\\{\"id\":\"([^\"]+)\"[^}]*?\"name\":\"" + Pattern.quote(name) + "\"");
        Matcher matcher = pattern.matcher(trashJson);
        assertThat(matcher.find()).as("回收站应包含条目 %s: %s", name, trashJson).isTrue();
        return matcher.group(1);
    }

    private static String field(String json, String name) {
        Matcher matcher = Pattern.compile("\"" + Pattern.quote(name) + "\"\\s*:\\s*\"([^\"]*)\"").matcher(json);
        assertThat(matcher.find()).as("JSON 应包含字段 %s: %s", name, json).isTrue();
        return matcher.group(1);
    }

    private static Map<String, String> unzip(byte[] bytes) throws IOException {
        Map<String, String> result = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            byte[] buffer = new byte[4096];
            while ((entry = zip.getNextEntry()) != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                int read;
                while ((read = zip.read(buffer)) >= 0) {
                    out.write(buffer, 0, read);
                }
                result.put(entry.getName(), out.toString(StandardCharsets.UTF_8));
            }
        }
        return result;
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private HttpResponse<String> get(String path) throws Exception {
        return send(HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10)).GET());
    }

    private HttpResponse<String> getRaw(String path) throws Exception {
        return get(path);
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

    private HttpResponse<byte[]> postBytes(String path, String json) throws Exception {
        return sendBytes(HttpRequest.newBuilder(uri(path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8)));
    }

    private HttpResponse<String> delete(String path) throws Exception {
        return send(HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10)).DELETE());
    }

    private HttpResponse<String> send(HttpRequest.Builder builder) throws Exception {
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<byte[]> sendBytes(HttpRequest.Builder builder) throws Exception {
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static void writeFile(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("filehub-management-test-");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
