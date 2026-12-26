package cn.com.zhangfuxing.filehub.db;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 回收站元数据（trash_item 表）访问。文件 payload 仍保存在各共享目录的 .file-hub/trash 下。
 */
public class TrashRepository {

    private static final RowMapper<TrashRecord> MAPPER = TrashRepository::map;

    private final JdbcTemplate jdbcTemplate;

    public TrashRepository(MetadataDatabase database) {
        this.jdbcTemplate = database.jdbcTemplate();
    }

    public void insert(TrashRecord record) {
        jdbcTemplate.update("""
                INSERT INTO trash_item (id, root, original_path, name, is_directory, deleted_at, expires_at, size)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                record.id(), record.root(), record.originalPath(), record.name(), record.directory() ? 1 : 0,
                record.deletedAt().toEpochMilli(),
                record.expiresAt() == null ? null : record.expiresAt().toEpochMilli(),
                record.size());
    }

    public Optional<TrashRecord> findById(String id) {
        List<TrashRecord> rows = jdbcTemplate.query(
                "SELECT id, root, original_path, name, is_directory, deleted_at, expires_at, size "
                        + "FROM trash_item WHERE id = ?", MAPPER, id);
        return rows.stream().findFirst();
    }

    public List<TrashRecord> findAll() {
        return jdbcTemplate.query(
                "SELECT id, root, original_path, name, is_directory, deleted_at, expires_at, size "
                        + "FROM trash_item ORDER BY deleted_at DESC", MAPPER);
    }

    public List<TrashRecord> findExpired(long nowMillis) {
        return jdbcTemplate.query(
                "SELECT id, root, original_path, name, is_directory, deleted_at, expires_at, size "
                        + "FROM trash_item WHERE expires_at IS NOT NULL AND expires_at <= ?", MAPPER, nowMillis);
    }

    public boolean delete(String id) {
        return jdbcTemplate.update("DELETE FROM trash_item WHERE id = ?", id) > 0;
    }

    public int deleteByRoot(String root) {
        return jdbcTemplate.update("DELETE FROM trash_item WHERE root = ?", root);
    }

    public int count() {
        Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM trash_item", Integer.class);
        return count == null ? 0 : count;
    }

    private static TrashRecord map(ResultSet rs, int rowNum) throws SQLException {
        long expiresRaw = rs.getLong("expires_at");
        Instant expiresAt = rs.wasNull() ? null : Instant.ofEpochMilli(expiresRaw);
        return new TrashRecord(
                rs.getString("id"),
                rs.getString("root"),
                rs.getString("original_path"),
                rs.getString("name"),
                rs.getInt("is_directory") != 0,
                Instant.ofEpochMilli(rs.getLong("deleted_at")),
                expiresAt,
                rs.getLong("size"));
    }

    public record TrashRecord(String id, String root, String originalPath, String name, boolean directory,
                              Instant deletedAt, Instant expiresAt, long size) {
    }
}
