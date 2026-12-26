package cn.com.zhangfuxing.filehub.db;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 轻量内置 schema 迁移器：按版本号顺序执行幂等 DDL，并把已执行版本记录在 metadata_schema_version。
 * 不依赖外部迁移框架，同一套 SQL 兼容 SQLite 与 PostgreSQL（方言差异通过 DatabaseType 处理）。
 */
public class SchemaMigrator {

    private static final Logger log = LoggerFactory.getLogger(SchemaMigrator.class);

    private static final String CREATE_VERSION_TABLE = """
            CREATE TABLE IF NOT EXISTS metadata_schema_version (
                version    INTEGER      PRIMARY KEY,
                name       VARCHAR(128) NOT NULL,
                applied_at BIGINT       NOT NULL
            )
            """;

    private final DatabaseType type;

    public SchemaMigrator(DatabaseType type) {
        this.type = type;
    }

    public void migrate(DataSource dataSource) {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.execute(CREATE_VERSION_TABLE);
        Set<Integer> applied = new HashSet<>(jdbc.queryForList(
                "SELECT version FROM metadata_schema_version", Integer.class));
        for (Migration migration : migrations()) {
            if (applied.contains(migration.version())) {
                continue;
            }
            for (String sql : migration.statements()) {
                jdbc.execute(sql);
            }
            for (ColumnPatch patch : migration.columnPatches()) {
                if (!columnExists(dataSource, patch.table(), patch.column())) {
                    jdbc.execute(patch.ddl());
                }
            }
            jdbc.update("INSERT INTO metadata_schema_version (version, name, applied_at) VALUES (?, ?, ?)",
                    migration.version(), migration.name(), System.currentTimeMillis());
            log.info("元数据库迁移完成：v{} {}", migration.version(), migration.name());
        }
    }

    public DatabaseType type() {
        return type;
    }

    public List<Migration> migrations() {
        List<Migration> list = new ArrayList<>();
        list.add(new Migration(1, "baseline", List.of()));
        list.add(new Migration(2, "auth", authStatements(type), List.of(
                new ColumnPatch("auth_session", "auth_method",
                        "ALTER TABLE auth_session ADD COLUMN auth_method VARCHAR(16) NOT NULL DEFAULT 'PASSWORD'"),
                new ColumnPatch("auth_session", "key_id",
                        "ALTER TABLE auth_session ADD COLUMN key_id BIGINT")
        )));
        list.add(new Migration(3, "download_link", List.of(
                """
                CREATE TABLE IF NOT EXISTS download_link (
                    code         VARCHAR(32)   PRIMARY KEY,
                    root         VARCHAR(64)   NOT NULL,
                    rel_path     VARCHAR(1024) NOT NULL,
                    file_name    VARCHAR(255),
                    content_type VARCHAR(128),
                    md5          VARCHAR(32),
                    file_size    BIGINT        NOT NULL,
                    created_at   BIGINT        NOT NULL,
                    expire_at    BIGINT        NOT NULL
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_download_link_expire_at ON download_link (expire_at)",
                "CREATE INDEX IF NOT EXISTS idx_download_link_root ON download_link (root)"
        )));
        list.add(new Migration(4, "favorites_and_trash", List.of(
                """
                CREATE TABLE IF NOT EXISTS favorite (
                    user_key     VARCHAR(128)  NOT NULL,
                    root         VARCHAR(128)  NOT NULL,
                    path         VARCHAR(1024) NOT NULL,
                    name         VARCHAR(512)  NOT NULL,
                    is_directory INTEGER       NOT NULL DEFAULT 0,
                    added_at     BIGINT        NOT NULL,
                    PRIMARY KEY (user_key, root, path)
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_favorite_root ON favorite (root)",
                """
                CREATE TABLE IF NOT EXISTS trash_item (
                    id            VARCHAR(64)   PRIMARY KEY,
                    root          VARCHAR(128)  NOT NULL,
                    original_path VARCHAR(1024) NOT NULL,
                    name          VARCHAR(512)  NOT NULL,
                    is_directory  INTEGER       NOT NULL DEFAULT 0,
                    deleted_at    BIGINT        NOT NULL,
                    expires_at    BIGINT,
                    size          BIGINT        NOT NULL DEFAULT 0
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_trash_item_root ON trash_item (root)",
                "CREATE INDEX IF NOT EXISTS idx_trash_item_expires_at ON trash_item (expires_at)"
        )));
        list.add(new Migration(5, "audit_log", List.of(
                """
                CREATE TABLE IF NOT EXISTS audit_log (
                    id          %s,
                    occurred_at BIGINT        NOT NULL,
                    actor       VARCHAR(128)  NOT NULL,
                    actor_role  VARCHAR(32),
                    action      VARCHAR(64)   NOT NULL,
                    root        VARCHAR(128),
                    path        VARCHAR(1024),
                    target      VARCHAR(1024),
                    outcome     VARCHAR(16)   NOT NULL,
                    detail      VARCHAR(1024),
                    client_ip   VARCHAR(64)
                )
                """.formatted(type.identityPrimaryKey()),
                "CREATE INDEX IF NOT EXISTS idx_audit_log_occurred_at ON audit_log (occurred_at)",
                "CREATE INDEX IF NOT EXISTS idx_audit_log_action ON audit_log (action)",
                "CREATE INDEX IF NOT EXISTS idx_audit_log_actor ON audit_log (actor)",
                "CREATE INDEX IF NOT EXISTS idx_audit_log_root ON audit_log (root)"
        )));
        list.add(new Migration(6, "share_password", List.of(), List.of(
                new ColumnPatch("download_link", "password_hash",
                        "ALTER TABLE download_link ADD COLUMN password_hash VARCHAR(256)")
        )));
        list.add(new Migration(7, "path_permissions", List.of(
                """
                CREATE TABLE IF NOT EXISTS auth_path_permission (
                    user_id     BIGINT        NOT NULL,
                    root_name   VARCHAR(128)  NOT NULL,
                    path_prefix VARCHAR(1024) NOT NULL,
                    permission  INTEGER       NOT NULL,
                    PRIMARY KEY (user_id, root_name, path_prefix),
                    FOREIGN KEY (user_id) REFERENCES auth_user(id) ON DELETE CASCADE
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_auth_path_permission_root ON auth_path_permission (root_name)"
        )));
        return list;
    }

    private static List<String> authStatements(DatabaseType type) {
        String id = type.identityPrimaryKey();
        return List.of(
                """
                CREATE TABLE IF NOT EXISTS auth_user (
                    id                   %s,
                    username             VARCHAR(128) NOT NULL,
                    display_name         VARCHAR(128) NOT NULL DEFAULT '',
                    password_hash        VARCHAR(256) NOT NULL,
                    role                 VARCHAR(16)  NOT NULL,
                    enabled              INTEGER      NOT NULL DEFAULT 1,
                    must_change_password INTEGER      NOT NULL DEFAULT 0,
                    created_at           BIGINT       NOT NULL,
                    last_login_at        BIGINT
                )
                """.formatted(id),
                "CREATE UNIQUE INDEX IF NOT EXISTS ux_auth_user_username_lower ON auth_user (LOWER(username))",
                """
                CREATE TABLE IF NOT EXISTS auth_root_permission (
                    user_id    BIGINT       NOT NULL,
                    root_name  VARCHAR(128) NOT NULL,
                    permission INTEGER      NOT NULL,
                    PRIMARY KEY (user_id, root_name),
                    FOREIGN KEY (user_id) REFERENCES auth_user(id) ON DELETE CASCADE
                )
                """,
                """
                CREATE TABLE IF NOT EXISTS auth_session (
                    token_hash  VARCHAR(64) PRIMARY KEY,
                    user_id     BIGINT      NOT NULL,
                    expires_at  BIGINT      NOT NULL,
                    created_at  BIGINT      NOT NULL,
                    auth_method VARCHAR(16) NOT NULL DEFAULT 'PASSWORD',
                    key_id      BIGINT,
                    FOREIGN KEY (user_id) REFERENCES auth_user(id) ON DELETE CASCADE
                )
                """,
                "CREATE INDEX IF NOT EXISTS idx_auth_session_user_id ON auth_session (user_id)",
                "CREATE INDEX IF NOT EXISTS idx_auth_session_expires_at ON auth_session (expires_at)",
                """
                CREATE TABLE IF NOT EXISTS auth_user_key (
                    id           %s,
                    user_id      BIGINT       NOT NULL,
                    name         VARCHAR(128) NOT NULL,
                    algorithm    VARCHAR(32)  NOT NULL,
                    public_key   TEXT         NOT NULL,
                    fingerprint  VARCHAR(64)  NOT NULL UNIQUE,
                    created_at   BIGINT       NOT NULL,
                    last_used_at BIGINT
                )
                """.formatted(id),
                "CREATE INDEX IF NOT EXISTS idx_auth_user_key_user_id ON auth_user_key (user_id)"
        );
    }

    private static boolean columnExists(DataSource dataSource, String table, String column) {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData meta = connection.getMetaData();
            for (String candidate : new String[]{table, table.toUpperCase(), table.toLowerCase()}) {
                try (ResultSet rs = meta.getColumns(null, null, candidate, null)) {
                    while (rs.next()) {
                        if (column.equalsIgnoreCase(rs.getString("COLUMN_NAME"))) {
                            return true;
                        }
                    }
                }
            }
            return false;
        } catch (Exception e) {
            log.debug("检查列是否存在失败，table={}，column={}，error={}", table, column, e.getMessage());
            return false;
        }
    }

    public record Migration(int version, String name, List<String> statements, List<ColumnPatch> columnPatches) {
        public Migration(int version, String name, List<String> statements) {
            this(version, name, statements, List.of());
        }
    }

    public record ColumnPatch(String table, String column, String ddl) {
    }
}
