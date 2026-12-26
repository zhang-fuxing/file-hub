package cn.com.zhangfuxing.filehub.db;

import cn.com.zhangfuxing.filehub.auth.AuthStore;
import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 可选 PostgreSQL 实机迁移测试：验证 SQLite 元数据迁移到 PostgreSQL schema，
 * 以及显式 id 导入后 PostgreSQL 自增序列被正确重置。
 */
@EnabledIfSystemProperty(named = "file-hub.test.postgres", matches = "true")
class PostgresMigrationTest {

    private static final String BASE_URL = System.getProperty("file-hub.test.postgres.url",
            "jdbc:postgresql://127.0.0.1:5432/file_hub");
    private static final String USERNAME = System.getProperty("file-hub.test.postgres.username", "file_hub");
    private static final String PASSWORD = System.getProperty("file-hub.test.postgres.password", "filehub");
    private static final String SCHEMA = "file_hub_it_migrate";

    @Test
    void migratesSqliteMetadataIntoPostgresAndResetsSequences() throws Exception {
        try (Connection conn = DriverManager.getConnection(BASE_URL, USERNAME, PASSWORD);
             Statement st = conn.createStatement()) {
            st.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
            st.execute("CREATE SCHEMA " + SCHEMA);
        }
        Path work = Files.createTempDirectory("file-hub-pg-migrate-");
        Path source = work.resolve("source.db");
        createSource(source);

        FileHubProperties properties = new FileHubProperties();
        properties.getDatabase().setType("postgresql");
        properties.getDatabase().setUrl(BASE_URL + (BASE_URL.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA);
        properties.getDatabase().setUsername(USERNAME);
        properties.getDatabase().setPassword(PASSWORD);
        properties.getDatabase().setMaximumPoolSize(3);
        DatabaseConfiguration configuration = new DatabaseConfiguration();
        HikariDataSource dataSource = configuration.metadataDataSource(properties);
        try (MetadataDatabase target = configuration.metadataDatabase(dataSource, properties,
                new ObjectMapper())) {
            Map<String, Integer> counts = MetadataMigrator.migrate(source, target, false);
            assertThat(counts).containsEntry("auth_user", 1).containsEntry("download_link", 1)
                    .containsEntry("favorite", 1).containsEntry("trash_item", 1);
            assertThat(target.jdbcTemplate().queryForObject(
                    "SELECT COUNT(*) FROM auth_user", Integer.class)).isEqualTo(1);
            assertThat(target.jdbcTemplate().queryForObject(
                    "SELECT original_path FROM trash_item", String.class)).isEqualTo("old.txt");

            AuthStore authStore = new AuthStore(target);
            long newId = authStore.insertUser("new-user", "New", "hash", "USER", true, false, 900L);
            assertThat(newId).isGreaterThan(7L);
            assertThat(authStore.findUserByUsername("NEW-USER")).isPresent();
        }
    }

    private static void createSource(Path file) throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + file.toString().replace('\\', '/'));
             Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE auth_user (
                        id INTEGER PRIMARY KEY AUTOINCREMENT, username VARCHAR(128) NOT NULL,
                        display_name VARCHAR(128) NOT NULL DEFAULT '', password_hash VARCHAR(256) NOT NULL,
                        role VARCHAR(16) NOT NULL, enabled INTEGER NOT NULL DEFAULT 1,
                        must_change_password INTEGER NOT NULL DEFAULT 0, created_at BIGINT NOT NULL,
                        last_login_at BIGINT)
                    """);
            st.execute("""
                    CREATE TABLE auth_root_permission (
                        user_id INTEGER NOT NULL, root_name VARCHAR(128) NOT NULL,
                        permission INTEGER NOT NULL, PRIMARY KEY (user_id, root_name))
                    """);
            st.execute("""
                    CREATE TABLE download_link (
                        code VARCHAR(32) PRIMARY KEY, root VARCHAR(64) NOT NULL, rel_path VARCHAR(1024) NOT NULL,
                        file_name VARCHAR(255), content_type VARCHAR(128), md5 VARCHAR(32),
                        file_size BIGINT NOT NULL, created_at BIGINT NOT NULL, expire_at BIGINT NOT NULL)
                    """);
            st.execute("""
                    CREATE TABLE favorite (
                        user_key VARCHAR(128) NOT NULL, root VARCHAR(128) NOT NULL, path VARCHAR(1024) NOT NULL,
                        name VARCHAR(512) NOT NULL, is_directory INTEGER NOT NULL DEFAULT 0,
                        added_at BIGINT NOT NULL, PRIMARY KEY (user_key, root, path))
                    """);
            st.execute("""
                    CREATE TABLE trash_item (
                        id VARCHAR(64) PRIMARY KEY, root VARCHAR(128) NOT NULL,
                        original_path VARCHAR(1024) NOT NULL, name VARCHAR(512) NOT NULL,
                        is_directory INTEGER NOT NULL DEFAULT 0, deleted_at BIGINT NOT NULL,
                        expires_at BIGINT, size BIGINT NOT NULL DEFAULT 0)
                    """);
            st.execute("INSERT INTO auth_user (id, username, password_hash, role, created_at) "
                    + "VALUES (7, 'alice', 'hash', 'ADMIN', 100)");
            st.execute("INSERT INTO auth_root_permission VALUES (7, 'rootA', 7)");
            st.execute("INSERT INTO download_link VALUES ('CODE1', 'rootA', 'a.txt', 'a.txt', 'text/plain', "
                    + "'md5', 10, 100, 9999999999999)");
            st.execute("INSERT INTO favorite VALUES ('alice', 'rootA', 'docs', 'docs', 1, 200)");
            st.execute("INSERT INTO trash_item VALUES ('20260101-120000-abcdef', 'rootA', 'old.txt', 'old.txt', "
                    + "0, 300, NULL, 5)");
        }
    }
}
