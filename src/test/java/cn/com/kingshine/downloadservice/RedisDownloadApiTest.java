package cn.com.kingshine.downloadservice;

import cn.com.kingshine.downloadservice.support.TestClockConfig;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * 需要可连接的 Redis：默认连接 127.0.0.1:6380 的 DB 15，通过 -Ddownload.test.redis=true 启用，
 * 可通过 -Ddownload.test.redis.port 修改端口，通过 -Ddownload.test.redis.password 指定密码。
 */
@EnabledIfSystemProperty(named = "download.test.redis", matches = "true")
@Import(TestClockConfig.class)
class RedisDownloadApiTest extends AbstractDownloadApiTest {

    private static final Path WORK = createWorkDirectory();
    private static final Path ROOT_A = WORK.resolve("rootA");
    private static final Path ROOT_B = WORK.resolve("rootB");
    private static final String KEY_PREFIX = "download:test:" + UUID.randomUUID() + ":";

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
        registry.add("download.store.type", () -> "redis");
        registry.add("download.store.redis.key-prefix", () -> KEY_PREFIX);
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> System.getProperty("download.test.redis.port", "6380"));
        registry.add("spring.data.redis.database", () -> "15");
        String password = System.getProperty("download.test.redis.password");
        if (password != null && !password.isBlank()) {
            registry.add("spring.data.redis.password", () -> password);
        }
        registry.add("download.roots[0].name", () -> "rootA");
        registry.add("download.roots[0].path", () -> ROOT_A.toString());
        registry.add("download.roots[1].name", () -> "rootB");
        registry.add("download.roots[1].path", () -> ROOT_B.toString());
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
        return false;
    }
}