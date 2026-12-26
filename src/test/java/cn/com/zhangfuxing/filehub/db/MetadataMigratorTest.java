package cn.com.zhangfuxing.filehub.db;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetadataMigratorTest {

    @Test
    void migratesAllTablesFromSourceSqliteAndRejectsNonEmptyTarget() throws Exception {
        Path work = Files.createTempDirectory("file-hub-metadata-migrate-");
        Path source = work.resolve("source.db");
        Path targetFile = work.resolve("target.db");
        createSource(source);

        FileHubProperties properties = new FileHubProperties();
        properties.getDatabase().getSqlite().setPath(targetFile.toString());
        HikariDataSource dataSource = new DatabaseConfiguration().metadataDataSource(properties);
        try (MetadataDatabase target = new MetadataDatabase(dataSource, DatabaseType.SQLITE)) {
            new SchemaMigrator(DatabaseType.SQLITE).migrate(dataSource);

            Map<String, Integer> dryRun = MetadataMigrator.migrate(source, target, true);
            assertThat(dryRun).containsEntry("auth_user", 1).containsEntry("download_link", 1)
                    .containsEntry("favorite", 1).containsEntry("trash_item", 1);
            assertThat(count(target, "auth_user")).isZero();

            Map<String, Integer> copied = MetadataMigrator.migrate(source, target, false);
            assertThat(copied.get("auth_root_permission")).isEqualTo(1);
            assertThat(count(target, "auth_user")).isEqualTo(1);
            assertThat(count(target, "favorite")).isEqualTo(1);
            assertThat(count(target, "trash_item")).isEqualTo(1);
            assertThat(target.jdbcTemplate().queryForObject(
                    "SELECT original_path FROM trash_item WHERE id = '20260101-120000-abcdef'", String.class))
                    .isEqualTo("old.txt");
            assertThat(target.jdbcTemplate().queryForObject(
                    "SELECT is_directory FROM favorite WHERE user_key = 'alice'", Integer.class)).isEqualTo(1);

            assertThatThrownBy(() -> MetadataMigrator.migrate(source, target, false))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("拒绝重复迁移");
        }
    }

    private static long count(MetadataDatabase database, String table) {
        Long value = database.jdbcTemplate().queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return value == null ? 0 : value;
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
