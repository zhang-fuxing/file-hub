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
        "file-hub.archive.max-total-size=1KB"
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
    void extractsPasswordProtectedZipWithSevenZip() throws Exception {
        Path encDir = WORK.resolve("encsrc");
        Files.createDirectories(encDir);
        Files.writeString(encDir.resolve("secret.txt"), "top-secret");
        Path zip = ROOT_A.resolve("t8/secret.zip");
        Files.createDirectories(zip.getParent());
        Process process;
        try {
            process = new ProcessBuilder("7z", "a", "-tzip", "-psecret", zip.toString(), "secret.txt")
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

        HttpResponse<String> right = extract("rootA", "t8/secret.zip", "secret");
        assertThat(right.statusCode()).isEqualTo(200);
        assertThat(right.body()).contains("\"engine\":\"7z\"");
        assertThat(Files.readString(ROOT_A.resolve("t8/secret/secret.txt"))).isEqualTo("top-secret");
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
