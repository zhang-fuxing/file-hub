package cn.com.zhangfuxing.filehub;

import cn.com.zhangfuxing.filehub.support.TestClockConfig;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@Import(TestClockConfig.class)
class SqliteFileHubApiTest extends AbstractFileHubApiTest {

    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");

    static {
        try {
            Files.createDirectories(ROOT_A);
            Files.createDirectories(ROOT_B);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("file-hub.store.type", () -> "default");
        registry.add("file-hub.store.sqlite.path", () -> WORK.resolve("db/file-hub.db").toString());
        registry.add("file-hub.roots[0].name", () -> "rootA");
        registry.add("file-hub.roots[0].path", () -> ROOT_A.toString());
        registry.add("file-hub.roots[1].name", () -> "rootB");
        registry.add("file-hub.roots[1].path", () -> ROOT_B.toString());
    }

    @Override
    protected Path rootA() {
        return ROOT_A;
    }

    @Override
    protected Path rootB() {
        return ROOT_B;
    }

    @Override
    protected boolean physicallyDeletesExpiredRecords() {
        return true;
    }
}