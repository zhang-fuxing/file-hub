package cn.com.zhangfuxing.filehub.db;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 一次性元数据迁移工具：把 SQLite 元数据源库的数据复制到当前配置的目标元数据库（SQLite 或 PostgreSQL）。
 * 目标库需先由 SchemaMigrator 建好表；若非空则拒绝迁移，避免重复写入。支持 dry-run 仅统计不写入。
 */
public final class MetadataMigrator {

    private MetadataMigrator() {
    }

    private record TableSpec(String table, List<String> columns, boolean resetIdentity) {
    }

    private static final List<TableSpec> TABLES = List.of(
            new TableSpec("auth_user", List.of("id", "username", "display_name", "password_hash", "role",
                    "enabled", "must_change_password", "created_at", "last_login_at"), true),
            new TableSpec("auth_root_permission", List.of("user_id", "root_name", "permission"), false),
            new TableSpec("auth_path_permission", List.of("user_id", "root_name", "path_prefix", "permission"),
                    false),
            new TableSpec("auth_user_key", List.of("id", "user_id", "name", "algorithm", "public_key",
                    "fingerprint", "created_at", "last_used_at"), true),
            new TableSpec("auth_session", List.of("token_hash", "user_id", "expires_at", "created_at",
                    "auth_method", "key_id"), false),
            new TableSpec("download_link", List.of("code", "root", "rel_path", "file_name", "content_type",
                    "md5", "file_size", "created_at", "expire_at", "password_hash"), false),
            new TableSpec("favorite", List.of("user_key", "root", "path", "name", "is_directory", "added_at"),
                    false),
            new TableSpec("trash_item", List.of("id", "root", "original_path", "name", "is_directory",
                    "deleted_at", "expires_at", "size"), false),
            new TableSpec("audit_log", List.of("id", "occurred_at", "actor", "actor_role", "action", "root",
                    "path", "target", "outcome", "detail", "client_ip"), true)
    );

    /**
     * @return 每张表从源库读取的行数（按固定表顺序）
     */
    public static Map<String, Integer> migrate(Path sourceSqlite, MetadataDatabase target, boolean dryRun)
            throws Exception {
        if (sourceSqlite == null || !Files.isRegularFile(sourceSqlite)) {
            throw new IllegalArgumentException("源 SQLite 元数据库不存在: " + sourceSqlite);
        }
        JdbcTemplate targetJdbc = target.jdbcTemplate();
        String url = "jdbc:sqlite:" + sourceSqlite.toAbsolutePath().normalize().toString().replace('\\', '/');
        try (Connection source = DriverManager.getConnection(url)) {
            Map<String, List<Object[]>> sourceRows = new LinkedHashMap<>();
            Map<String, Integer> counts = new LinkedHashMap<>();
            for (TableSpec spec : TABLES) {
                List<Object[]> rows = readRows(source, spec);
                sourceRows.put(spec.table(), rows);
                counts.put(spec.table(), rows.size());
            }
            if (dryRun) {
                return counts;
            }
            for (TableSpec spec : TABLES) {
                Integer existing = targetJdbc.queryForObject(
                        "SELECT COUNT(*) FROM " + spec.table(), Integer.class);
                if (existing != null && existing > 0) {
                    throw new IllegalStateException("目标库表 " + spec.table() + " 已有 " + existing
                            + " 条数据，拒绝重复迁移；请确认已连接空的元数据库");
                }
            }
            TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(target.dataSource()));
            tx.executeWithoutResult(status -> {
                for (TableSpec spec : TABLES) {
                    List<Object[]> rows = sourceRows.get(spec.table());
                    if (rows.isEmpty()) {
                        continue;
                    }
                    String placeholders = String.join(", ", java.util.Collections.nCopies(spec.columns().size(), "?"));
                    String sql = "INSERT INTO " + spec.table() + " (" + String.join(", ", spec.columns())
                            + ") VALUES (" + placeholders + ")";
                    List<Object[]> batchArgs = new ArrayList<>(rows.size());
                    for (Object[] row : rows) {
                        Object[] converted = new Object[row.length];
                        for (int i = 0; i < row.length; i++) {
                            Object value = row[i];
                            converted[i] = value instanceof Number number ? number.longValue() : value;
                        }
                        batchArgs.add(converted);
                    }
                    targetJdbc.batchUpdate(sql, batchArgs);
                }
                for (TableSpec spec : TABLES) {
                    if (spec.resetIdentity()) {
                        LegacyDataImporter.resetPostgresSequence(target, targetJdbc, spec.table());
                    }
                }
            });
            return counts;
        }
    }

    private static List<Object[]> readRows(Connection source, TableSpec spec) throws Exception {
        List<Object[]> rows = new ArrayList<>();
        try {
            Set<String> existing = readColumns(source, spec.table());
            if (existing.isEmpty()) {
                // 旧库没有该表
                return rows;
            }
            // 旧库可能缺少后续迁移新增的列，只查询存在的列，缺失列按 null 写入
            List<Integer> columnIndexes = new ArrayList<>();
            List<String> selectColumns = new ArrayList<>();
            for (int i = 0; i < spec.columns().size(); i++) {
                String column = spec.columns().get(i);
                if (existing.contains(column.toLowerCase(Locale.ROOT))) {
                    columnIndexes.add(i);
                    selectColumns.add(column);
                }
            }
            if (selectColumns.isEmpty()) {
                return rows;
            }
            try (PreparedStatement ps = source.prepareStatement(
                    "SELECT " + String.join(", ", selectColumns) + " FROM " + spec.table());
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Object[] row = new Object[spec.columns().size()];
                    for (int i = 0; i < columnIndexes.size(); i++) {
                        row[columnIndexes.get(i)] = rs.getObject(i + 1);
                    }
                    rows.add(row);
                }
            }
        } catch (java.sql.SQLException e) {
            // 旧库表结构异常时按空表处理
            rows.clear();
        }
        return rows;
    }

    private static Set<String> readColumns(Connection connection, String table) {
        Set<String> columns = new HashSet<>();
        try (ResultSet rs = connection.getMetaData().getColumns(null, null, null, null)) {
            while (rs.next()) {
                if (table.equalsIgnoreCase(rs.getString("TABLE_NAME"))) {
                    columns.add(rs.getString("COLUMN_NAME").toLowerCase(Locale.ROOT));
                }
            }
        } catch (java.sql.SQLException e) {
            return Set.of();
        }
        return columns;
    }
}
