package cn.com.zhangfuxing.filehub.auth;

import cn.com.zhangfuxing.filehub.db.MetadataDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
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
public class AuthStore {

    private final MetadataDatabase database;
    private final JdbcTemplate jdbcTemplate;

    public AuthStore(MetadataDatabase database) {
        this.database = database;
        this.jdbcTemplate = database.jdbcTemplate();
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
                FROM auth_user WHERE LOWER(username) = LOWER(?)
                """, (rs, rowNum) -> mapUserRow(rs), username);
        return rows.stream().findFirst();
    }

    public synchronized long insertUser(String username, String displayName, String passwordHash,
                                        String role, boolean enabled, boolean mustChangePassword, long createdAt) {
        return database.insertReturningId("""
                INSERT INTO auth_user
                    (username, display_name, password_hash, role, enabled, must_change_password, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                username, displayName, passwordHash, role, enabled ? 1 : 0, mustChangePassword ? 1 : 0, createdAt);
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
        jdbcTemplate.update("DELETE FROM auth_user_key WHERE user_id = ?", id);
        jdbcTemplate.update("DELETE FROM auth_root_permission WHERE user_id = ?", id);
        jdbcTemplate.update("DELETE FROM auth_path_permission WHERE user_id = ?", id);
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
        jdbcTemplate.update("DELETE FROM auth_path_permission WHERE root_name = ?", rootName);
    }

    /**
     * 读取用户的子目录权限规则：root -> (path_prefix -> permission mask)。
     */
    public synchronized Map<String, Map<String, Integer>> loadPathPermissions(long userId) {
        Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        jdbcTemplate.query("""
                SELECT root_name, path_prefix, permission
                FROM auth_path_permission
                WHERE user_id = ?
                ORDER BY root_name, path_prefix
                """, rs -> {
            String root = rs.getString("root_name");
            result.computeIfAbsent(root, key -> new LinkedHashMap<>())
                    .put(rs.getString("path_prefix"), rs.getInt("permission"));
        }, userId);
        return result;
    }

    public synchronized void replacePathPermissions(long userId, Map<String, Map<String, Integer>> rules) {
        jdbcTemplate.update("DELETE FROM auth_path_permission WHERE user_id = ?", userId);
        if (rules == null || rules.isEmpty()) {
            return;
        }
        List<Object[]> args = new ArrayList<>();
        for (Map.Entry<String, Map<String, Integer>> rootEntry : rules.entrySet()) {
            if (rootEntry.getKey() == null || rootEntry.getKey().isBlank() || rootEntry.getValue() == null) {
                continue;
            }
            for (Map.Entry<String, Integer> rule : rootEntry.getValue().entrySet()) {
                if (rule.getKey() == null || rule.getKey().isBlank()) {
                    continue;
                }
                int mask = rule.getValue() == null ? 0 : rule.getValue();
                args.add(new Object[]{userId, rootEntry.getKey(), rule.getKey(), mask});
            }
        }
        if (!args.isEmpty()) {
            jdbcTemplate.batchUpdate("""
                    INSERT INTO auth_path_permission (user_id, root_name, path_prefix, permission)
                    VALUES (?, ?, ?, ?)
                    """, args);
        }
    }

    public synchronized void insertSession(String tokenHash, long userId, long expiresAt, long createdAt) {
        insertSession(tokenHash, userId, expiresAt, createdAt, "PASSWORD", null);
    }

    public synchronized void insertSession(String tokenHash, long userId, long expiresAt, long createdAt,
                                           String authMethod, Long keyId) {
        jdbcTemplate.update(
                "INSERT INTO auth_session (token_hash, user_id, expires_at, created_at, auth_method, key_id) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                tokenHash, userId, expiresAt, createdAt,
                authMethod == null ? "PASSWORD" : authMethod, keyId);
    }

    public synchronized List<UserKeyRow> listUserKeys(long userId) {
        return jdbcTemplate.query("""
                SELECT id, user_id, name, algorithm, public_key, fingerprint, created_at, last_used_at
                FROM auth_user_key WHERE user_id = ? ORDER BY id ASC
                """, (rs, rowNum) -> mapUserKeyRow(rs), userId);
    }

    public synchronized Optional<UserKeyRow> findUserKeyById(long keyId) {
        List<UserKeyRow> rows = jdbcTemplate.query("""
                SELECT id, user_id, name, algorithm, public_key, fingerprint, created_at, last_used_at
                FROM auth_user_key WHERE id = ?
                """, (rs, rowNum) -> mapUserKeyRow(rs), keyId);
        return rows.stream().findFirst();
    }

    public synchronized Optional<UserKeyRow> findUserKeyForUser(long keyId, long userId) {
        List<UserKeyRow> rows = jdbcTemplate.query("""
                SELECT id, user_id, name, algorithm, public_key, fingerprint, created_at, last_used_at
                FROM auth_user_key WHERE id = ? AND user_id = ?
                """, (rs, rowNum) -> mapUserKeyRow(rs), keyId, userId);
        return rows.stream().findFirst();
    }

    public synchronized Optional<UserKeyRow> findUserKeyByFingerprint(String fingerprint) {
        List<UserKeyRow> rows = jdbcTemplate.query("""
                SELECT id, user_id, name, algorithm, public_key, fingerprint, created_at, last_used_at
                FROM auth_user_key WHERE fingerprint = ?
                """, (rs, rowNum) -> mapUserKeyRow(rs), fingerprint);
        return rows.stream().findFirst();
    }

    public synchronized int countUserKeys(long userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM auth_user_key WHERE user_id = ?", Integer.class, userId);
        return count == null ? 0 : count;
    }

    public synchronized long insertUserKey(long userId, String name, String algorithm, String publicKey,
                                           String fingerprint, long createdAt) {
        return database.insertReturningId("""
                INSERT INTO auth_user_key (user_id, name, algorithm, public_key, fingerprint, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                userId, name, algorithm, publicKey, fingerprint, createdAt);
    }

    public synchronized void updateUserKeyLastUsed(long keyId, long lastUsedAt) {
        jdbcTemplate.update("UPDATE auth_user_key SET last_used_at = ? WHERE id = ?", lastUsedAt, keyId);
    }

    /**
     * 删除密钥时同时使通过该密钥登录的会话失效；密码登录的会话不受影响。
     */
    public synchronized boolean deleteUserKey(long userId, long keyId) {
        int deleted = jdbcTemplate.update("DELETE FROM auth_user_key WHERE id = ? AND user_id = ?", keyId, userId);
        if (deleted > 0) {
            jdbcTemplate.update("DELETE FROM auth_session WHERE key_id = ?", keyId);
        }
        return deleted > 0;
    }

    public synchronized int deleteUserKeysForUser(long userId) {
        jdbcTemplate.update(
                "DELETE FROM auth_session WHERE user_id = ? AND auth_method = 'KEY'", userId);
        return jdbcTemplate.update("DELETE FROM auth_user_key WHERE user_id = ?", userId);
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
        Map<String, Map<String, Integer>> pathPermissions = loadPathPermissions(row.id());
        return Optional.of(new AuthUser(row.id(), row.username(), row.displayName(), row.role(),
                row.enabled(), row.mustChangePassword(), permissions, pathPermissions));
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

    private static UserKeyRow mapUserKeyRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        long lastUsedRaw = rs.getLong("last_used_at");
        Long lastUsedAt = rs.wasNull() ? null : lastUsedRaw;
        return new UserKeyRow(
                rs.getLong("id"),
                rs.getLong("user_id"),
                rs.getString("name"),
                rs.getString("algorithm"),
                rs.getString("public_key"),
                rs.getString("fingerprint"),
                Instant.ofEpochMilli(rs.getLong("created_at")),
                lastUsedAt == null ? null : Instant.ofEpochMilli(lastUsedAt));
    }

    public record UserKeyRow(
            long id,
            long userId,
            String name,
            String algorithm,
            String publicKey,
            String fingerprint,
            Instant createdAt,
            Instant lastUsedAt) {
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