package cn.com.zhangfuxing.filehub.db;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;

/**
 * 统一元数据库配置：默认 SQLite，file-hub.database.type=postgresql 时切换 PostgreSQL。
 */
@Configuration(proxyBeanMethods = false)
public class DatabaseConfiguration {

    @Bean(destroyMethod = "close")
    public HikariDataSource metadataDataSource(FileHubProperties properties) {
        DatabaseType type = DatabaseType.from(properties.getDatabase().getType());
        if (type.isPostgres()) {
            return createPostgresDataSource(properties);
        }
        return createSqliteDataSource(properties);
    }

    @Bean(destroyMethod = "")
    public MetadataDatabase metadataDatabase(HikariDataSource metadataDataSource, FileHubProperties properties,
                                             ObjectMapper objectMapper) {
        DatabaseType type = DatabaseType.from(properties.getDatabase().getType());
        if (type.isPostgres()) {
            verifyPostgresConfig(properties);
        }
        configureSqlite(metadataDataSource, type);
        new SchemaMigrator(type).migrate(metadataDataSource);
        MetadataDatabase database = new MetadataDatabase(metadataDataSource, type);
        LegacyDataImporter.importAll(database, properties, objectMapper);
        return database;
    }

    private static HikariDataSource createSqliteDataSource(FileHubProperties properties) {
        Path dbPath = resolveSqlitePath(properties);
        ensureParentDirectory(dbPath);
        HikariConfig config = new HikariConfig();
        config.setPoolName("metadata-sqlite");
        config.setDriverClassName(DatabaseType.SQLITE.driverClassName());
        config.setJdbcUrl("jdbc:sqlite:" + dbPath.toString().replace('\\', '/'));
        // SQLite 单文件写入串行化，元数据读写量较小，单连接避免 SQLITE_BUSY
        config.setMaximumPoolSize(1);
        config.setConnectionTimeout(10_000);
        config.setConnectionInitSql("PRAGMA busy_timeout = 5000");
        return new HikariDataSource(config);
    }

    private static void configureSqlite(HikariDataSource dataSource, DatabaseType type) {
        if (type.isPostgres()) {
            return;
        }
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA journal_mode=WAL");
            statement.execute("PRAGMA synchronous=NORMAL");
            statement.execute("PRAGMA busy_timeout=5000");
            statement.execute("PRAGMA foreign_keys=ON");
        } catch (Exception e) {
            throw new IllegalStateException("初始化 SQLite 元数据库参数失败: " + e.getMessage(), e);
        }
    }

    private static HikariDataSource createPostgresDataSource(FileHubProperties properties) {
        verifyPostgresConfig(properties);
        HikariConfig config = new HikariConfig();
        config.setPoolName("metadata-postgresql");
        config.setDriverClassName(DatabaseType.POSTGRESQL.driverClassName());
        config.setJdbcUrl(properties.getDatabase().getUrl().trim());
        config.setUsername(properties.getDatabase().getUsername());
        config.setPassword(properties.getDatabase().getPassword());
        config.setMaximumPoolSize(Math.max(1, properties.getDatabase().getMaximumPoolSize()));
        config.setConnectionTimeout(10_000);
        return new HikariDataSource(config);
    }

    private static void verifyPostgresConfig(FileHubProperties properties) {
        if (properties.getDatabase().getUrl() == null || properties.getDatabase().getUrl().isBlank()) {
            throw new IllegalStateException("file-hub.database.type=postgresql 时必须配置 file-hub.database.url");
        }
    }

    /**
     * 解析 SQLite 元数据库路径：
     * 1) file-hub.database.sqlite.path 显式配置优先；
     * 2) 兼容旧配置：store.type=sqlite 沿用 store.sqlite.path；
     * 3) store.type=h2 使用 store.h2.path + "-meta.db"；
     * 4) 默认 ./metadata/file-hub-meta.db。
     */
    public static Path resolveSqlitePath(FileHubProperties properties) {
        String explicit = properties.getDatabase().getSqlite().getPath();
        if (explicit != null && !explicit.isBlank()) {
            return Path.of(explicit.trim()).toAbsolutePath().normalize();
        }
        String storeType = properties.getStore().getType() == null ? "" : properties.getStore().getType().trim();
        if ("sqlite".equalsIgnoreCase(storeType)) {
            String legacy = properties.getStore().getSqlite().getPath();
            if (legacy != null && !legacy.isBlank()) {
                return Path.of(legacy.trim()).toAbsolutePath().normalize();
            }
        }
        if ("h2".equalsIgnoreCase(storeType)) {
            String h2 = properties.getStore().getH2().getPath();
            if (h2 != null && !h2.isBlank()) {
                return Path.of(h2.trim() + "-meta.db").toAbsolutePath().normalize();
            }
        }
        return Path.of("./metadata/file-hub-meta.db").toAbsolutePath().normalize();
    }

    private static void ensureParentDirectory(Path filePath) {
        Path parent = filePath.getParent();
        if (parent == null) {
            return;
        }
        try {
            Files.createDirectories(parent);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建元数据库目录: " + parent, e);
        }
    }
}
