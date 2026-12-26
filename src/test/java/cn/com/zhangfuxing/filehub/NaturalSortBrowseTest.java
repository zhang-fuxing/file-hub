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
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "file-hub.store.type=default",
        "file-hub.cleanup.enabled=false",
        "file-hub.upload.enabled=false",
        "file-hub.thumbnail.scan-on-startup=false"
})
class NaturalSortBrowseTest {

    private static final Pattern NAME_PATTERN = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"");
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT = WORK.resolve("numbers");

    @LocalServerPort
    int port;

    @BeforeAll
    static void prepare() throws IOException {
        Files.createDirectories(WORK.resolve("db"));
        Files.createDirectories(ROOT);
        for (String name : List.of("c1", "c2", "c3", "c12", "c23", "c33")) {
            Files.writeString(ROOT.resolve(name), name);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/ds-link.db").toString());
        registry.add("file-hub.roots[0].name", () -> "numbers");
        registry.add("file-hub.roots[0].path", ROOT::toString);
    }

    private static Path createWorkDirectory() {
        try {
            return Files.createTempDirectory("file-hub-natural-sort-test-");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private HttpResponse<String> get(String pathAndQuery) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + pathAndQuery)).GET().build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static List<String> names(String body) {
        Matcher matcher = NAME_PATTERN.matcher(body);
        List<String> names = new ArrayList<>();
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        return names;
    }

    @Test
    void nameSortIsNaturalInBothDirections() throws Exception {
        HttpResponse<String> asc = get("/api/admin/files?root=numbers&path=&sort=name&order=asc");
        assertThat(asc.statusCode()).isEqualTo(200);
        assertThat(names(asc.body())).containsExactly("c1", "c2", "c3", "c12", "c23", "c33");

        HttpResponse<String> desc = get("/api/admin/files?root=numbers&path=&sort=name&order=desc");
        assertThat(desc.statusCode()).isEqualTo(200);
        assertThat(names(desc.body())).containsExactly("c33", "c23", "c12", "c3", "c2", "c1");
    }
}
