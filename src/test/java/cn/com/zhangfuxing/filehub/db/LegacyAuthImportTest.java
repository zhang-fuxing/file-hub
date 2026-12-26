package cn.com.zhangfuxing.filehub.db;

import cn.com.zhangfuxing.filehub.auth.AuthStore;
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
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class LegacyAuthImportTest {

    @Test
    void importsLegacyAuthDatabaseIdempotently() throws Exception {
        Path work = Files.createTempDirectory("file-hub-legacy-auth-");
        Path legacy = work.resolve("auth.db");
        createLegacyAuthDb(legacy);

        FileHubProperties properties = new FileHubProperties();
        properties.getAuth().setEnabled(true);
        properties.getAuth().setDbPath(legacy.toString());
        properties.getDatabase().getSqlite().setPath(work.resolve("meta.db").toString());

        DatabaseConfiguration configuration = new DatabaseConfiguration();
        HikariDataSource dataSource = configuration.metadataDataSource(properties);
        try (MetadataDatabase database = configuration.metadataDatabase(dataSource, properties, new ObjectMapper())) {
            assertThat(count(database, "auth_user")).isEqualTo(2);
            assertThat(count(database, "auth_root_permission")).isEqualTo(2);
            assertThat(count(database, "auth_user_key")).isEqualTo(1);
            assertThat(count(database, "auth_session")).isEqualTo(1);
            assertThat(database.jdbcTemplate().queryForObject(
                    "SELECT auth_method FROM auth_session WHERE token_hash = 'hash-1'", String.class))
                    .isEqualTo("PASSWORD");

            AuthStore authStore = new AuthStore(database);
            Optional<AuthStore.UserRow> found = authStore.findUserByUsername("ALICE");
            assertThat(found).isPresent();
            assertThat(found.get().id()).isEqualTo(10L);
            assertThat(authStore.loadRootPermissions(10L)).containsEntry("rootA", 7);
            assertThat(authStore.insertUser("bob", "Bob", "hash", "USER", true, false, 1000L))
                    .isGreaterThan(10L);

            // 再次导入应跳过，不重复插入
            LegacyDataImporter.importLegacyAuth(database, properties);
            assertThat(count(database, "auth_user")).isEqualTo(3);
        }
    }

    @Test
    void postgresAuthSchemaUsesPostgresDialect() {
        SchemaMigrator migrator = new SchemaMigrator(DatabaseType.POSTGRESQL);
        SchemaMigrator.Migration auth = migrator.migrations().stream()
                .filter(m -> "auth".equals(m.name())).findFirst().orElseThrow();
        String all = String.join("\n", auth.statements());
        assertThat(all).contains("BIGSERIAL PRIMARY KEY");
        assertThat(all).doesNotContain("AUTOINCREMENT");
        assertThat(all).doesNotContain("COLLATE NOCASE");
        assertThat(all).contains("LOWER(username)");
        SchemaMigrator sqlite = new SchemaMigrator(DatabaseType.SQLITE);
        String sqliteAll = String.join("\n", sqlite.migrations().stream()
                .filter(m -> "auth".equals(m.name())).findFirst().orElseThrow().statements());
        assertThat(sqliteAll).contains("INTEGER PRIMARY KEY AUTOINCREMENT");
        assertThat(sqliteAll).doesNotContain("BIGSERIAL");
    }

    private static long count(MetadataDatabase database, String table) {
        Long value = database.jdbcTemplate().queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return value == null ? 0 : value;
    }

    private static void createLegacyAuthDb(Path file) throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + file.toString().replace('\\', '/'));
             Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE auth_user (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        username VARCHAR(128) NOT NULL COLLATE NOCASE UNIQUE,
                        display_name VARCHAR(128) NOT NULL DEFAULT '',
                        password_hash VARCHAR(256) NOT NULL,
                        role VARCHAR(16) NOT NULL,
                        enabled INTEGER NOT NULL DEFAULT 1,
                        must_change_password INTEGER NOT NULL DEFAULT 0,
                        created_at BIGINT NOT NULL,
                        last_login_at BIGINT
                    )
                    """);
            st.execute("""
                    CREATE TABLE auth_root_permission (
                        user_id INTEGER NOT NULL,
                        root_name VARCHAR(128) NOT NULL,
                        permission INTEGER NOT NULL,
                        PRIMARY KEY (user_id, root_name)
                    )
                    """);
            // 旧版 auth_session 没有 auth_method / key_id 列
            st.execute("""
                    CREATE TABLE auth_session (
                        token_hash VARCHAR(64) PRIMARY KEY,
                        user_id INTEGER NOT NULL,
                        expires_at BIGINT NOT NULL,
                        created_at BIGINT NOT NULL
                    )
                    """);
            st.execute("""
                    CREATE TABLE auth_user_key (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        user_id INTEGER NOT NULL,
                        name VARCHAR(128) NOT NULL,
                        algorithm VARCHAR(32) NOT NULL,
                        public_key TEXT NOT NULL,
                        fingerprint VARCHAR(64) NOT NULL UNIQUE,
                        created_at BIGINT NOT NULL,
                        last_used_at BIGINT
                    )
                    """);
            st.execute("INSERT INTO auth_user (id, username, display_name, password_hash, role, enabled, must_change_password, created_at) "
                    + "VALUES (10, 'alice', 'Alice', 'hash-a', 'ADMIN', 1, 0, 100)");
            st.execute("INSERT INTO auth_user (id, username, display_name, password_hash, role, enabled, must_change_password, created_at) "
                    + "VALUES (11, 'carol', 'Carol', 'hash-c', 'USER', 1, 1, 200)");
            st.execute("INSERT INTO auth_root_permission VALUES (10, 'rootA', 7)");
            st.execute("INSERT INTO auth_root_permission VALUES (11, 'rootB', 1)");
            st.execute("INSERT INTO auth_session VALUES ('hash-1', 10, 9999999999999, 500)");
            st.execute("INSERT INTO auth_user_key (id, user_id, name, algorithm, public_key, fingerprint, created_at) "
                    + "VALUES (5, 10, 'laptop', 'ED25519', 'pub', 'fp-1', 600)");
        }
    }
}
