package cn.com.zhangfuxing.filehub.db;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 旧数据自动导入：把升级前的 auth.db、下载链接库、favorites.json 等一次性导入统一元数据库。
 * 所有导入都幂等：目标表已有数据时跳过，原文件保留作为备份。
 */
public final class LegacyDataImporter {

    private static final Logger log = LoggerFactory.getLogger(LegacyDataImporter.class);

    private LegacyDataImporter() {
    }

    public static void importAll(MetadataDatabase db, FileHubProperties properties, ObjectMapper objectMapper) {
        importLegacyAuth(db, properties);
        importLegacyDownloadLinks(db, properties);
        importLegacyFavorites(db, properties, objectMapper);
    }

    /**
     * 从旧 SQLite auth.db 导入用户、权限、会话、公钥。目标 auth_user 非空时跳过。
     */
    public static void importLegacyAuth(MetadataDatabase db, FileHubProperties properties) {
        String configured = properties.getAuth().getDbPath();
        if (configured == null || configured.isBlank()) {
            return;
        }
        Path legacyPath = Path.of(configured.trim()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(legacyPath)) {
            return;
        }
        if (db.type() == DatabaseType.SQLITE) {
            Path current = DatabaseConfiguration.resolveSqlitePath(properties);
            if (current.equals(legacyPath)) {
                return;
            }
        }
        JdbcTemplate jdbc = db.jdbcTemplate();
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM auth_user", Integer.class);
        if (existing != null && existing > 0) {
            return;
        }
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + legacyPath.toString().replace('\\', '/'))) {
            if (!tableExists(conn, "auth_user")) {
                return;
            }
            Set<String> sessionColumns = columns(conn, "auth_session");
            List<Object[]> users = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT id, username, display_name, password_hash, role, enabled, must_change_password,
                           created_at, last_login_at
                    FROM auth_user ORDER BY id
                    """);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    users.add(new Object[]{
                            rs.getLong("id"), rs.getString("username"), rs.getString("display_name"),
                            rs.getString("password_hash"), rs.getString("role"), rs.getInt("enabled"),
                            rs.getInt("must_change_password"), rs.getLong("created_at"),
                            nullableLong(rs, "last_login_at")
                    });
                }
            }
            List<Object[]> permissions = new ArrayList<>();
            if (tableExists(conn, "auth_root_permission")) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT user_id, root_name, permission FROM auth_root_permission");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        permissions.add(new Object[]{rs.getLong("user_id"), rs.getString("root_name"),
                                rs.getInt("permission")});
                    }
                }
            }
            List<Object[]> keys = new ArrayList<>();
            if (tableExists(conn, "auth_user_key")) {
                try (PreparedStatement ps = conn.prepareStatement("""
                        SELECT id, user_id, name, algorithm, public_key, fingerprint, created_at, last_used_at
                        FROM auth_user_key ORDER BY id
                        """); ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        keys.add(new Object[]{
                                rs.getLong("id"), rs.getLong("user_id"), rs.getString("name"),
                                rs.getString("algorithm"), rs.getString("public_key"), rs.getString("fingerprint"),
                                rs.getLong("created_at"), nullableLong(rs, "last_used_at")
                        });
                    }
                }
            }
            List<Object[]> sessions = new ArrayList<>();
            if (sessionColumns.contains("token_hash")) {
                boolean hasMethod = sessionColumns.contains("auth_method");
                boolean hasKeyId = sessionColumns.contains("key_id");
                String sql = "SELECT token_hash, user_id, expires_at, created_at"
                        + (hasMethod ? ", auth_method" : "") + (hasKeyId ? ", key_id" : "")
                        + " FROM auth_session";
                try (PreparedStatement ps = conn.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        sessions.add(new Object[]{
                                rs.getString("token_hash"), rs.getLong("user_id"), rs.getLong("expires_at"),
                                rs.getLong("created_at"),
                                hasMethod ? rs.getString("auth_method") : "PASSWORD",
                                hasKeyId ? nullableLong(rs, "key_id") : null
                        });
                    }
                }
            }
            if (users.isEmpty()) {
                return;
            }
            TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(db.dataSource()));
            tx.executeWithoutResult(status -> {
                for (Object[] u : users) {
                    jdbc.update("""
                            INSERT INTO auth_user (id, username, display_name, password_hash, role, enabled,
                                                   must_change_password, created_at, last_login_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """, u);
                }
                for (Object[] p : permissions) {
                    jdbc.update("INSERT INTO auth_root_permission (user_id, root_name, permission) VALUES (?, ?, ?)", p);
                }
                for (Object[] k : keys) {
                    jdbc.update("""
                            INSERT INTO auth_user_key (id, user_id, name, algorithm, public_key, fingerprint,
                                                       created_at, last_used_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                            """, k);
                }
                for (Object[] s : sessions) {
                    jdbc.update("""
                            INSERT INTO auth_session (token_hash, user_id, expires_at, created_at, auth_method, key_id)
                            VALUES (?, ?, ?, ?, ?, ?)
                            """, s);
                }
                resetPostgresSequence(db, jdbc, "auth_user");
                resetPostgresSequence(db, jdbc, "auth_user_key");
            });
            log.info("已从旧认证库导入元数据：users={}，permissions={}，sessions={}，keys={}",
                    users.size(), permissions.size(), sessions.size(), keys.size());
        } catch (Exception e) {
            log.warn("导入旧 auth.db 失败（已保留原文件，可修复后重启重试）：path={}，error={}",
                    legacyPath, e.getMessage());
        }
    }

    /**
     * 从旧下载链接库（store.type=sqlite 的 SQLite 文件或 store.type=h2 的 H2 文件）导入 download_link。
     * 目标表非空或旧文件不存在时跳过。
     */
    public static void importLegacyDownloadLinks(MetadataDatabase db, FileHubProperties properties) {
        String storeType = properties.getStore().getType() == null
                ? "" : properties.getStore().getType().trim().toLowerCase();
        String jdbcUrl;
        String label;
        if ("sqlite".equals(storeType)) {
            String configured = properties.getStore().getSqlite().getPath();
            if (configured == null || configured.isBlank()) {
                return;
            }
            Path legacyPath = Path.of(configured.trim()).toAbsolutePath().normalize();
            if (!Files.isRegularFile(legacyPath)) {
                return;
            }
            if (db.type() == DatabaseType.SQLITE
                    && DatabaseConfiguration.resolveSqlitePath(properties).equals(legacyPath)) {
                return;
            }
            jdbcUrl = "jdbc:sqlite:" + legacyPath.toString().replace('\\', '/');
            label = legacyPath.toString();
        } else if ("h2".equals(storeType)) {
            String configured = properties.getStore().getH2().getPath();
            if (configured == null || configured.isBlank()) {
                return;
            }
            Path base = Path.of(configured.trim()).toAbsolutePath().normalize();
            if (!Files.isRegularFile(Path.of(base + ".mv.db"))) {
                return;
            }
            jdbcUrl = "jdbc:h2:file:" + base.toString().replace('\\', '/') + ";DB_CLOSE_DELAY=-1;WRITE_DELAY=0";
            label = base.toString();
        } else {
            return;
        }
        JdbcTemplate jdbc = db.jdbcTemplate();
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM download_link", Integer.class);
        if (existing != null && existing > 0) {
            return;
        }
        try (Connection conn = DriverManager.getConnection(jdbcUrl)) {
            if (!tableExistsGeneric(conn, "download_link")) {
                return;
            }
            List<Object[]> rows = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement("""
                    SELECT code, root, rel_path, file_name, content_type, md5, file_size, created_at, expire_at
                    FROM download_link
                    """); ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    rows.add(new Object[]{
                            rs.getString("code"), rs.getString("root"), rs.getString("rel_path"),
                            rs.getString("file_name"), rs.getString("content_type"), rs.getString("md5"),
                            rs.getLong("file_size"), rs.getLong("created_at"), rs.getLong("expire_at")
                    });
                }
            }
            if (rows.isEmpty()) {
                return;
            }
            TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(db.dataSource()));
            tx.executeWithoutResult(status -> {
                for (Object[] r : rows) {
                    jdbc.update("""
                            INSERT INTO download_link
                                (code, root, rel_path, file_name, content_type, md5, file_size, created_at, expire_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                            """, r);
                }
            });
            log.info("已从旧下载链接库导入 {} 条记录：{}", rows.size(), label);
        } catch (Exception e) {
            log.warn("导入旧下载链接库失败（已保留原文件，可修复后重启重试）：path={}，error={}", label, e.getMessage());
        }
    }

    private static boolean tableExistsGeneric(Connection conn, String table) throws Exception {
        var meta = conn.getMetaData();
        try (ResultSet rs = meta.getTables(null, null, null, new String[]{"TABLE"})) {
            while (rs.next()) {
                String name = rs.getString("TABLE_NAME");
                if (name != null && name.equalsIgnoreCase(table)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 从旧 favorites.json 导入收藏到 favorite 表。目标表非空或文件不存在时跳过。
     * 解析按字段容错，避免单个坏条目导致启动失败。
     */
    public static void importLegacyFavorites(MetadataDatabase db, FileHubProperties properties,
                                             ObjectMapper objectMapper) {
        String configured = properties.getFavorites().getFile();
        if (configured == null || configured.isBlank()) {
            return;
        }
        Path legacy = Path.of(configured.trim()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(legacy)) {
            return;
        }
        JdbcTemplate jdbc = db.jdbcTemplate();
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM favorite", Integer.class);
        if (existing != null && existing > 0) {
            return;
        }
        try {
            JsonNode root = objectMapper.readTree(Files.readString(legacy, StandardCharsets.UTF_8));
            JsonNode favorites = root == null ? null : root.get("favorites");
            if (favorites == null || !favorites.isArray()) {
                return;
            }
            List<Object[]> rows = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (JsonNode node : favorites) {
                if (node == null || !node.isObject()) {
                    continue;
                }
                String user = text(node, "user");
                String rootName = text(node, "root");
                String path = text(node, "path");
                if (user == null || user.isBlank() || rootName == null || rootName.isBlank()
                        || path == null || path.isBlank()) {
                    continue;
                }
                String name = text(node, "name");
                if (name == null || name.isBlank()) {
                    name = path;
                }
                boolean directory = Boolean.parseBoolean(text(node, "directory"));
                Instant addedAt = Instant.now();
                String added = text(node, "addedAt");
                if (added != null && !added.isBlank()) {
                    try {
                        addedAt = Instant.parse(added);
                    } catch (RuntimeException ignored) {
                        // 保持当前时间作为导入时间
                    }
                }
                String key = user + "\u0000" + rootName + "\u0000" + path.toLowerCase(java.util.Locale.ROOT);
                if (!seen.add(key)) {
                    continue;
                }
                rows.add(new Object[]{user, rootName, path, name, directory ? 1 : 0, addedAt.toEpochMilli()});
            }
            if (rows.isEmpty()) {
                return;
            }
            TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(db.dataSource()));
            tx.executeWithoutResult(status -> {
                for (Object[] row : rows) {
                    jdbc.update("""
                            INSERT INTO favorite (user_key, root, path, name, is_directory, added_at)
                            VALUES (?, ?, ?, ?, ?, ?)
                            """, row);
                }
            });
            log.info("已从旧 favorites.json 导入 {} 条收藏：{}", rows.size(), legacy);
        } catch (Exception e) {
            log.warn("导入旧 favorites.json 失败（已保留原文件，可修复后重启重试）：path={}，error={}",
                    legacy, e.getMessage());
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        return value.isString() ? value.asString() : value.toString();
    }

    public static void resetPostgresSequence(MetadataDatabase db, JdbcTemplate jdbc, String table) {
        if (!db.type().isPostgres()) {
            return;
        }
        jdbc.execute("SELECT setval(pg_get_serial_sequence('" + table + "', 'id'), "
                + "COALESCE(MAX(id), 1), MAX(id) IS NOT NULL) FROM " + table);
    }

    private static boolean tableExists(Connection conn, String table) throws Exception {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?")) {
            ps.setString(1, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static Set<String> columns(Connection conn, String table) throws Exception {
        Set<String> result = new HashSet<>();
        try (PreparedStatement ps = conn.prepareStatement("PRAGMA table_info(" + table + ")");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(rs.getString("name").toLowerCase());
            }
        }
        return result;
    }

    private static Long nullableLong(ResultSet rs, String column) throws Exception {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
