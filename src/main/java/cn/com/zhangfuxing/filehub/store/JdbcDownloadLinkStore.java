package cn.com.zhangfuxing.filehub.store;

import cn.com.zhangfuxing.filehub.domain.DownloadLink;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 元数据库（SQLite / PostgreSQL；H2 配置下同样落到统一元数据库）的 JDBC 存储实现，
 * 表结构由 {@code SchemaMigrator} 维护。
 */
public class JdbcDownloadLinkStore implements DownloadLinkStore {

    private static final String INSERT_SQL = """
            INSERT INTO download_link
                (code, root, rel_path, file_name, content_type, md5, file_size, created_at, expire_at,
                 password_hash)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_SQL = """
            SELECT code, root, rel_path, file_name, content_type, md5, file_size, created_at, expire_at,
                   password_hash
            FROM download_link
            WHERE code = ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcDownloadLinkStore(DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Override
    public boolean saveIfAbsent(DownloadLink link) {
        try {
            jdbcTemplate.update(INSERT_SQL,
                    link.code(),
                    link.root(),
                    link.relativePath(),
                    link.fileName(),
                    link.contentType(),
                    link.md5(),
                    link.fileSize(),
                    link.createdAt().toEpochMilli(),
                    link.expireAt().toEpochMilli(),
                    link.passwordHash());
            return true;
        } catch (DataAccessException e) {
            // 不同数据库的主键冲突异常翻译不完全一致，以短码是否已存在判定冲突
            if (find(link.code()).isPresent()) {
                return false;
            }
            throw e;
        }
    }

    @Override
    public Optional<DownloadLink> find(String code) {
        List<DownloadLink> links = jdbcTemplate.query(SELECT_SQL, (rs, rowNum) -> new DownloadLink(
                rs.getString("code"),
                rs.getString("root"),
                rs.getString("rel_path"),
                rs.getString("file_name"),
                rs.getString("content_type"),
                rs.getString("md5"),
                rs.getLong("file_size"),
                Instant.ofEpochMilli(rs.getLong("created_at")),
                Instant.ofEpochMilli(rs.getLong("expire_at")),
                rs.getString("password_hash")), code);
        return links.stream().findFirst();
    }

    @Override
    public List<DownloadLink> findAll() {
        return jdbcTemplate.query("""
                SELECT code, root, rel_path, file_name, content_type, md5, file_size, created_at, expire_at,
                       password_hash
                FROM download_link
                ORDER BY created_at DESC
                """, (rs, rowNum) -> new DownloadLink(
                rs.getString("code"),
                rs.getString("root"),
                rs.getString("rel_path"),
                rs.getString("file_name"),
                rs.getString("content_type"),
                rs.getString("md5"),
                rs.getLong("file_size"),
                Instant.ofEpochMilli(rs.getLong("created_at")),
                Instant.ofEpochMilli(rs.getLong("expire_at")),
                rs.getString("password_hash")));
    }

    @Override
    public boolean delete(String code) {
        return jdbcTemplate.update("DELETE FROM download_link WHERE code = ?", code) > 0;
    }

    @Override
    public int deleteByRoot(String root) {
        if (root == null || root.isBlank()) {
            return 0;
        }
        return jdbcTemplate.update("DELETE FROM download_link WHERE root = ?", root.trim());
    }

    @Override
    public int deleteExpired(Instant now) {
        return jdbcTemplate.update("DELETE FROM download_link WHERE expire_at <= ?", now.toEpochMilli());
    }
}