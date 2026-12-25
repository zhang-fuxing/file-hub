package cn.com.zhangfuxing.filehub.auth;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 认证数据独立存放在 SQLite auth.db，不依赖文件映射使用的 Redis / SQLite / H2 存储类型。
 * 支持单实例部署；若将来多实例共享认证，应改为共享数据库。
 */
public class AuthStore implements AutoCloseable {

    private static final String CREATE_USER_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS auth_user (
                id                   INTEGER PRIMARY KEY AUTOINCREMENT,
                username             VARCHAR(128) NOT NULL COLLATE NOCASE UNIQUE,
                display_name         VARCHAR(128) NOT NULL DEFAULT '',
                password_hash        VARCHAR(256) NOT NULL,
                role                 VARCHAR(16)  NOT NULL,
                enabled              INTEGER      NOT NULL DEFAULT 1,
                must_change_password INTEGER      NOT NULL DEFAULT 0,
                created_at           BIGINT       NOT NULL,
                last_login_at        BIGINT
            )
            """;

    private static final String CREATE_PERMISSION_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS auth_root_permission (
                user_id    INTEGER      NOT NULL,
                root_name  VARCHAR(128) NOT NULL,
                permission INTEGER      NOT NULL,
                PRIMARY KEY (user_id, root_name),
                FOREIGN KEY (user_id) REFERENCES auth_user(id) ON DELETE CASCADE
            )
            """;

    private static final String CREATE_SESSION_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS auth_session (
                token_hash VARCHAR(64) PRIMARY KEY,
                user_id    INTEGER     NOT NULL,
                expires_at BIGINT      NOT NULL,
                created_at BIGINT      NOT NULL,
                FOREIGN KEY (user_id) REFERENCES auth_user(id) ON DELETE CASCADE
            )
            """;

    private static final String CREATE_SESSION_INDEX_SQL =
            "CREATE INDEX IF NOT EXISTS idx_auth_session_user_id ON auth_session (user_id)";

    private static final String CREATE_SESSION_EXPIRES_INDEX_SQL =
            "CREATE INDEX IF NOT EXISTS idx_auth_session_expires_at ON auth_session (expires_at)";

    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    public AuthStore(Path dbFile) {
        ensureParentDirectory(dbFile);
        HikariConfig config = new HikariConfig();
        config.setPoolName("file-hub-auth-sqlite");
        config.setDriverClassName("org.sqlite.JDBC");
        config.setJdbcUrl("jdbc:sqlite:" + dbFile.toString().replace('\\', '/'));
        config.setMaximumPoolSize(1);
        config.setConnectionTimeout(10_000);
        this.dataSource = new HikariDataSource(config);
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        this.jdbcTemplate.execute("PRAGMA foreign_keys = ON");
        this.jdbcTemplate.execute(CREATE_USER_TABLE_SQL);
        this.jdbcTemplate.execute(CREATE_PERMISSION_TABLE_SQL);
        this.jdbcTemplate.execute(CREATE_SESSION_TABLE_SQL);
        this.jdbcTemplate.execute(CREATE_SESSION_INDEX_SQL);
        this.jdbcTemplate.execute(CREATE_SESSION_EXPIRES_INDEX_SQL);
    }

    private static void ensureParentDirectory(Path dbFile) {
        try {
            Path parent = dbFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (Exception e) {
            throw new IllegalStateException("无法创建认证数据库目录: " + dbFile, e);
        }
    }

    public synchronized int countUsers() {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM auth_user", Integer.class);
        return count == null ? 0 : count;
    }

    public synchronized int countEnabledAdmins() {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM auth_user WHERE role = ? AND enabled = 1",
                Integer.class, AuthUser.ROLE_ADMIN);
        return count == null ? 0 : count;
    }

    public synchronized List<UserRow> listUsers() {
        return jdbcTemplate.query("""
                SELECT id, username, display_name, password_hash, role, enabled, must_change_password,
                       created_at, last_login_at
                FROM auth_user
                ORDER BY id ASC
                """, (rs, rowNum) -> mapUserRow(rs));
    }

    public synchronized Optional<UserRow> findUserById(long id) {
        List<UserRow> rows = jdbcTemplate.query("""
                SELECT id, username, display_name, password_hash, role, enabled, must_change_password,
                       created_at, last_login_at
                FROM auth_user WHERE id = ?
                """, (rs, rowNum) -> mapUserRow(rs), id);
        return rows.stream().findFirst();
    }

    public synchronized Optional<UserRow> findUserByUsername(String username) {
        List<UserRow> rows = jdbcTemplate.query("""
                SELECT id, username, display_name, password_hash, role, enabled, must_change_password,
                       created_at, last_login_at
                FROM auth_user WHERE username = ?
                """, (rs, rowNum) -> mapUserRow(rs), username);
        return rows.stream().findFirst();
    }

    public synchronized long insertUser(String username, String displayName, String passwordHash,
                                        String role, boolean enabled, boolean mustChangePassword, long createdAt) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    INSERT INTO auth_user
                        (username, display_name, password_hash, role, enabled, must_change_password, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, username);
            ps.setString(2, displayName);
            ps.setString(3, passwordHash);
            ps.setString(4, role);
            ps.setInt(5, enabled ? 1 : 0);
            ps.setInt(6, mustChangePassword ? 1 : 0);
            ps.setLong(7, createdAt);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        if (key != null) {
            return key.longValue();
        }
        Long id = jdbcTemplate.queryForObject("SELECT last_insert_rowid()", Long.class);
        return id == null ? 0L : id;
    }

    public synchronized void updateUser(long id, String displayName, String role, boolean enabled) {
        jdbcTemplate.update(
                "UPDATE auth_user SET display_name = ?, role = ?, enabled = ? WHERE id = ?",
                displayName, role, enabled ? 1 : 0, id);
    }

    public synchronized void updatePassword(long id, String passwordHash) {
        jdbcTemplate.update("UPDATE auth_user SET password_hash = ? WHERE id = ?", passwordHash, id);
    }

    public synchronized void updateLastLogin(long id, long loginAt) {
        jdbcTemplate.update("UPDATE auth_user SET last_login_at = ? WHERE id = ?", loginAt, id);
    }

    public synchronized void deleteUser(long id) {
        jdbcTemplate.update("DELETE FROM auth_session WHERE user_id = ?", id);
        jdbcTemplate.update("DELETE FROM auth_root_permission WHERE user_id = ?", id);
        jdbcTemplate.update("DELETE FROM auth_user WHERE id = ?", id);
    }

    public synchronized Map<String, Integer> loadRootPermissions(long userId) {
        Map<String, Integer> result = new LinkedHashMap<>();
        jdbcTemplate.query(
                "SELECT root_name, permission FROM auth_root_permission WHERE user_id = ? ORDER BY root_name",
                rs -> {
                    int mask = rs.getInt("permission");
                    if (mask != 0) {
                        result.put(rs.getString("root_name"), mask);
                    }
                }, userId);
        return result;
    }

    public synchronized void replaceRootPermissions(long userId, Map<String, Integer> permissions) {
        jdbcTemplate.update("DELETE FROM auth_root_permission WHERE user_id = ?", userId);
        if (permissions == null || permissions.isEmpty()) {
            return;
        }
        List<Object[]> args = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : permissions.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isBlank()) {
                continue;
            }
            int mask = entry.getValue() == null ? 0 : entry.getValue();
            if (mask == 0) {
                continue;
            }
            args.add(new Object[]{userId, entry.getKey(), mask});
        }
        if (!args.isEmpty()) {
            jdbcTemplate.batchUpdate(
                    "INSERT INTO auth_root_permission (user_id, root_name, permission) VALUES (?, ?, ?)", args);
        }
    }

    public synchronized void deleteRootPermissions(String rootName) {
        jdbcTemplate.update("DELETE FROM auth_root_permission WHERE root_name = ?", rootName);
    }

    public synchronized void insertSession(String tokenHash, long userId, long expiresAt, long createdAt) {
        jdbcTemplate.update(
                "INSERT INTO auth_session (token_hash, user_id, expires_at, created_at) VALUES (?, ?, ?, ?)",
                tokenHash, userId, expiresAt, createdAt);
    }

    public synchronized Optional<AuthUser> findUserBySessionHash(String tokenHash, long now) {
        List<SessionUserRow> rows = jdbcTemplate.query("""
                SELECT u.id, u.username, u.display_name, u.role, u.enabled, u.must_change_password, s.expires_at
                FROM auth_session s
                JOIN auth_user u ON u.id = s.user_id
                WHERE s.token_hash = ?
                """, (rs, rowNum) -> new SessionUserRow(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("display_name"),
                rs.getString("role"),
                rs.getInt("enabled") != 0,
                rs.getInt("must_change_password") != 0,
                rs.getLong("expires_at")), tokenHash);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        SessionUserRow row = rows.get(0);
        if (row.expiresAt() <= now || !row.enabled()) {
            deleteSession(tokenHash);
            return Optional.empty();
        }
        Map<String, Integer> permissions = loadRootPermissions(row.id());
        return Optional.of(new AuthUser(row.id(), row.username(), row.displayName(), row.role(),
                row.enabled(), row.mustChangePassword(), permissions));
    }

    public synchronized void deleteSession(String tokenHash) {
        jdbcTemplate.update("DELETE FROM auth_session WHERE token_hash = ?", tokenHash);
    }

    public synchronized void deleteSessionsForUser(long userId) {
        jdbcTemplate.update("DELETE FROM auth_session WHERE user_id = ?", userId);
    }

    public synchronized void deleteExpiredSessions(long now) {
        jdbcTemplate.update("DELETE FROM auth_session WHERE expires_at <= ?", now);
    }

    @Override
    public void close() {
        dataSource.close();
    }

    private static UserRow mapUserRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        long lastLoginRaw = rs.getLong("last_login_at");
        Long lastLoginAt = rs.wasNull() ? null : lastLoginRaw;
        return new UserRow(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("display_name"),
                rs.getString("password_hash"),
                rs.getString("role"),
                rs.getInt("enabled") != 0,
                rs.getInt("must_change_password") != 0,
                Instant.ofEpochMilli(rs.getLong("created_at")),
                lastLoginAt == null ? null : Instant.ofEpochMilli(lastLoginAt));
    }

    public record UserRow(
            long id,
            String username,
            String displayName,
            String passwordHash,
            String role,
            boolean enabled,
            boolean mustChangePassword,
            Instant createdAt,
            Instant lastLoginAt) {
    }

    private record SessionUserRow(
            long id,
            String username,
            String displayName,
            String role,
            boolean enabled,
            boolean mustChangePassword,
            long expiresAt) {
    }
}