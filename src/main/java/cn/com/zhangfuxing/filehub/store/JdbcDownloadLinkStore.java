package cn.com.zhangfuxing.filehub.store;

import cn.com.zhangfuxing.filehub.domain.DownloadLink;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * SQLite / H2 共用的 JDBC 存储实现。
 */
public class JdbcDownloadLinkStore implements DownloadLinkStore, InitializingBean {

    private static final String CREATE_TABLE_SQL = """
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
            """;

    private static final String CREATE_INDEX_SQL =
            "CREATE INDEX IF NOT EXISTS idx_download_link_expire_at ON download_link (expire_at)";

    private static final String CREATE_ROOT_INDEX_SQL =
            "CREATE INDEX IF NOT EXISTS idx_download_link_root ON download_link (root)";

    private static final String INSERT_SQL = """
            INSERT INTO download_link
                (code, root, rel_path, file_name, content_type, md5, file_size, created_at, expire_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT_SQL = """
            SELECT code, root, rel_path, file_name, content_type, md5, file_size, created_at, expire_at
            FROM download_link
            WHERE code = ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcDownloadLinkStore(DataSource dataSource) {
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Override
    public void afterPropertiesSet() {
        jdbcTemplate.execute(CREATE_TABLE_SQL);
        jdbcTemplate.execute(CREATE_INDEX_SQL);
        jdbcTemplate.execute(CREATE_ROOT_INDEX_SQL);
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
                    link.expireAt().toEpochMilli());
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
                Instant.ofEpochMilli(rs.getLong("expire_at"))), code);
        return links.stream().findFirst();
    }

    @Override
    public List<DownloadLink> findAll() {
        return jdbcTemplate.query("""
                SELECT code, root, rel_path, file_name, content_type, md5, file_size, created_at, expire_at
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
                Instant.ofEpochMilli(rs.getLong("expire_at"))));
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