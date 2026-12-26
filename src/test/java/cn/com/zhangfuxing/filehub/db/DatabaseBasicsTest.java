package cn.com.zhangfuxing.filehub.db;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DatabaseBasicsTest {

    @Test
    void dialectFromParsesSupportedTypes() {
        assertThat(DatabaseType.from(null)).isEqualTo(DatabaseType.SQLITE);
        assertThat(DatabaseType.from(" ")).isEqualTo(DatabaseType.SQLITE);
        assertThat(DatabaseType.from("SQLite")).isEqualTo(DatabaseType.SQLITE);
        assertThat(DatabaseType.from("postgresql")).isEqualTo(DatabaseType.POSTGRESQL);
        assertThat(DatabaseType.from("postgres")).isEqualTo(DatabaseType.POSTGRESQL);
        assertThatThrownBy(() -> DatabaseType.from("mysql")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("file-hub.database.type");
    }

    @Test
    void dialectGeneratesExpectedSql() {
        assertThat(DatabaseType.SQLITE.identityPrimaryKey()).isEqualTo("INTEGER PRIMARY KEY AUTOINCREMENT");
        assertThat(DatabaseType.SQLITE.insertReturningId("INSERT INTO t (a) VALUES (?)"))
                .isEqualTo("INSERT INTO t (a) VALUES (?)");
        assertThat(DatabaseType.SQLITE.driverClassName()).isEqualTo("org.sqlite.JDBC");
        assertThat(DatabaseType.POSTGRESQL.identityPrimaryKey()).isEqualTo("BIGSERIAL PRIMARY KEY");
        assertThat(DatabaseType.POSTGRESQL.insertReturningId("INSERT INTO t (a) VALUES (?)"))
                .isEqualTo("INSERT INTO t (a) VALUES (?) RETURNING id");
        assertThat(DatabaseType.POSTGRESQL.driverClassName()).isEqualTo("org.postgresql.Driver");
    }

    @Test
    void sqlitePathResolutionPrefersExplicitThenLegacyStorePaths() throws Exception {
        Path work = Files.createTempDirectory("file-hub-db-path-");
        FileHubProperties explicit = new FileHubProperties();
        explicit.getDatabase().getSqlite().setPath(work.resolve("explicit.db").toString());
        assertThat(DatabaseConfiguration.resolveSqlitePath(explicit))
                .isEqualTo(work.resolve("explicit.db").toAbsolutePath().normalize());

        FileHubProperties legacySqlite = new FileHubProperties();
        legacySqlite.getStore().setType("sqlite");
        legacySqlite.getStore().getSqlite().setPath(work.resolve("legacy.db").toString());
        assertThat(DatabaseConfiguration.resolveSqlitePath(legacySqlite))
                .isEqualTo(work.resolve("legacy.db").toAbsolutePath().normalize());

        FileHubProperties defaultType = new FileHubProperties();
        defaultType.getStore().setType("default");
        defaultType.getStore().getSqlite().setPath(work.resolve("legacy.db").toString());
        assertThat(DatabaseConfiguration.resolveSqlitePath(defaultType))
                .isEqualTo(work.resolve("legacy.db").toAbsolutePath().normalize());

        // 旧值 h2 兼容：等价于 default，不再有独立 H2 存储
        FileHubProperties legacyH2 = new FileHubProperties();
        legacyH2.getStore().setType("h2");
        legacyH2.getStore().getSqlite().setPath(work.resolve("legacy.db").toString());
        assertThat(DatabaseConfiguration.resolveSqlitePath(legacyH2))
                .isEqualTo(work.resolve("legacy.db").toAbsolutePath().normalize());
    }

    @Test
    void sqliteMetadataDatabaseEnablesWalAndAppliesBaselineMigration() throws Exception {
        Path work = Files.createTempDirectory("file-hub-db-init-");
        FileHubProperties properties = new FileHubProperties();
        properties.getDatabase().getSqlite().setPath(work.resolve("meta.db").toString());
        DatabaseConfiguration configuration = new DatabaseConfiguration();
        HikariDataSource dataSource = configuration.metadataDataSource(properties);
        try (MetadataDatabase database = configuration.metadataDatabase(dataSource, properties, new tools.jackson.databind.ObjectMapper())) {
            assertThat(database.type()).isEqualTo(DatabaseType.SQLITE);
            String journalMode = database.jdbcTemplate().queryForObject("PRAGMA journal_mode", String.class);
            assertThat(journalMode).isEqualToIgnoringCase("wal");
            Integer busyTimeout = database.jdbcTemplate().queryForObject("PRAGMA busy_timeout", Integer.class);
            assertThat(busyTimeout).isEqualTo(5000);
            List<Integer> versions = database.jdbcTemplate().queryForList(
                    "SELECT version FROM metadata_schema_version ORDER BY version", Integer.class);
            assertThat(versions).contains(1);
            // 再次执行迁移保持幂等
            new SchemaMigrator(DatabaseType.SQLITE).migrate(dataSource);
            Integer rows = database.jdbcTemplate().queryForObject(
                    "SELECT COUNT(*) FROM metadata_schema_version WHERE version = 1", Integer.class);
            assertThat(rows).isEqualTo(1);
        }
    }
}
