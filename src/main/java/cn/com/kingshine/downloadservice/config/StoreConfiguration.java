package cn.com.kingshine.downloadservice.config;

import cn.com.kingshine.downloadservice.store.DownloadLinkStore;
import cn.com.kingshine.downloadservice.store.JdbcDownloadLinkStore;
import cn.com.kingshine.downloadservice.store.RedisDownloadLinkStore;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 根据 download.store.type 装配 Redis / SQLite / H2 存储实现。
 */
@Configuration(proxyBeanMethods = false)
public class StoreConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "download.store", name = "type", havingValue = "redis")
    DownloadLinkStore redisDownloadLinkStore(StringRedisTemplate redisTemplate, DownloadProperties properties) {
        return new RedisDownloadLinkStore(redisTemplate, properties.getStore().getRedis().getKeyPrefix());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "download.store", name = "type", havingValue = "sqlite")
    static class SqliteStoreConfiguration {

        @Bean(destroyMethod = "close")
        HikariDataSource sqliteDataSource(DownloadProperties properties) {
            Path dbPath = Path.of(properties.getStore().getSqlite().getPath()).toAbsolutePath().normalize();
            ensureParentDirectory(dbPath);
            HikariConfig config = new HikariConfig();
            config.setPoolName("download-sqlite");
            config.setDriverClassName("org.sqlite.JDBC");
            config.setJdbcUrl("jdbc:sqlite:" + dbPath.toString().replace('\\', '/'));
            // SQLite 单文件写入串行化，元数据读写量很小，单连接可避免 SQLITE_BUSY
            config.setMaximumPoolSize(1);
            config.setConnectionTimeout(10_000);
            return new HikariDataSource(config);
        }

        @Bean
        DownloadLinkStore sqliteDownloadLinkStore(HikariDataSource sqliteDataSource) {
            return new JdbcDownloadLinkStore(sqliteDataSource);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "download.store", name = "type", havingValue = "h2")
    static class H2StoreConfiguration {

        @Bean(destroyMethod = "close")
        HikariDataSource h2DataSource(DownloadProperties properties) {
            Path dbPath = Path.of(properties.getStore().getH2().getPath()).toAbsolutePath().normalize();
            ensureParentDirectory(dbPath);
            HikariConfig config = new HikariConfig();
            config.setPoolName("download-h2");
            config.setDriverClassName("org.h2.Driver");
            config.setJdbcUrl("jdbc:h2:file:" + dbPath.toString().replace('\\', '/')
                    // WRITE_DELAY=0：提交同步刷盘，避免进程被强杀时丢失最近 500ms 的登记记录
                    + ";DB_CLOSE_DELAY=-1;WRITE_DELAY=0");
            config.setMaximumPoolSize(5);
            config.setConnectionTimeout(10_000);
            return new HikariDataSource(config);
        }

        @Bean
        DownloadLinkStore h2DownloadLinkStore(HikariDataSource h2DataSource) {
            return new JdbcDownloadLinkStore(h2DataSource);
        }
    }

    private static void ensureParentDirectory(Path filePath) {
        Path parent = filePath.getParent();
        if (parent == null) {
            return;
        }
        try {
            Files.createDirectories(parent);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建存储目录: " + parent, e);
        }
    }
}