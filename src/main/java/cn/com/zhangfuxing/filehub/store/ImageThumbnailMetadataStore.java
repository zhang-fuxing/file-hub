package cn.com.zhangfuxing.filehub.store;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * 图片缩略图元数据的独立 SQLite 存储。
 * <p>
 * 元数据固定保存在缩略图目录下的 image-metadata.db，不依赖 file-hub.store.type；
 * 缩略图文件保存在同目录 images 下，记录原图大小与修改时间用于判断是否过期。
 */
public class ImageThumbnailMetadataStore implements AutoCloseable {

    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    private static final String CREATE_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS image_thumbnail (
                root           VARCHAR(128)  NOT NULL,
                rel_path       VARCHAR(2048) NOT NULL,
                source_size    BIGINT        NOT NULL,
                source_mtime   BIGINT        NOT NULL,
                thumbnail_file VARCHAR(255),
                width          INTEGER       NOT NULL,
                height         INTEGER       NOT NULL,
                status         VARCHAR(16)   NOT NULL,
                generated_at   BIGINT        NOT NULL,
                PRIMARY KEY (root, rel_path)
            )
            """;

    private static final String SELECT_COLUMNS = """
            SELECT root, rel_path, source_size, source_mtime, thumbnail_file,
                   width, height, status, generated_at
            FROM image_thumbnail
            """;

    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    public ImageThumbnailMetadataStore(Path dbFile) {
        ensureParentDirectory(dbFile);
        HikariConfig config = new HikariConfig();
        config.setPoolName("file-hub-image-thumbnail-sqlite");
        config.setDriverClassName("org.sqlite.JDBC");
        config.setJdbcUrl("jdbc:sqlite:" + dbFile.toString().replace('\\', '/'));
        // SQLite 单文件写入串行化，元数据读写量很小，单连接可避免 SQLITE_BUSY
        config.setMaximumPoolSize(1);
        config.setConnectionTimeout(10_000);
        this.dataSource = new HikariDataSource(config);
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        this.jdbcTemplate.execute(CREATE_TABLE_SQL);
    }

    public synchronized Optional<Metadata> find(String root, String relPath) {
        List<Metadata> rows = jdbcTemplate.query(
                SELECT_COLUMNS + " WHERE root = ? AND rel_path = ?",
                (rs, rowNum) -> mapRow(rs), root, relPath);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public synchronized List<Metadata> findAll() {
        return jdbcTemplate.query(SELECT_COLUMNS, (rs, rowNum) -> mapRow(rs));
    }

    public synchronized void upsert(Metadata metadata) {
        int updated = jdbcTemplate.update("""
                        UPDATE image_thumbnail
                        SET source_size = ?, source_mtime = ?, thumbnail_file = ?,
                            width = ?, height = ?, status = ?, generated_at = ?
                        WHERE root = ? AND rel_path = ?
                        """,
                metadata.sourceSize(), metadata.sourceMtime(), metadata.thumbnailFile(),
                metadata.width(), metadata.height(), metadata.status(), metadata.generatedAt(),
                metadata.root(), metadata.relPath());
        if (updated > 0) {
            return;
        }
        jdbcTemplate.update("""
                        INSERT INTO image_thumbnail
                            (root, rel_path, source_size, source_mtime, thumbnail_file,
                             width, height, status, generated_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                metadata.root(), metadata.relPath(), metadata.sourceSize(), metadata.sourceMtime(),
                metadata.thumbnailFile(), metadata.width(), metadata.height(), metadata.status(),
                metadata.generatedAt());
    }

    public synchronized Optional<Metadata> delete(String root, String relPath) {
        Optional<Metadata> existing = find(root, relPath);
        existing.ifPresent(row -> jdbcTemplate.update(
                "DELETE FROM image_thumbnail WHERE root = ? AND rel_path = ?", root, relPath));
        return existing;
    }

    public synchronized List<Metadata> deleteByRoot(String root) {
        List<Metadata> existing = jdbcTemplate.query(
                SELECT_COLUMNS + " WHERE root = ?",
                (rs, rowNum) -> mapRow(rs), root);
        if (!existing.isEmpty()) {
            jdbcTemplate.update("DELETE FROM image_thumbnail WHERE root = ?", root);
        }
        return existing;
    }

    public synchronized boolean isOpen() {
        return !dataSource.isClosed();
    }

    @Override
    public synchronized void close() {
        dataSource.close();
    }

    private static Metadata mapRow(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Metadata(
                rs.getString("root"),
                rs.getString("rel_path"),
                rs.getLong("source_size"),
                rs.getLong("source_mtime"),
                rs.getString("thumbnail_file"),
                rs.getInt("width"),
                rs.getInt("height"),
                rs.getString("status"),
                rs.getLong("generated_at"));
    }

    private static void ensureParentDirectory(Path filePath) {
        Path parent = filePath.getParent();
        if (parent == null) {
            return;
        }
        try {
            Files.createDirectories(parent);
        } catch (IOException e) {
            throw new IllegalStateException("无法创建图片缩略图元数据目录: " + parent, e);
        }
    }

    public record Metadata(String root,
                           String relPath,
                           long sourceSize,
                           long sourceMtime,
                           String thumbnailFile,
                           int width,
                           int height,
                           String status,
                           long generatedAt) {

        public boolean ready() {
            return STATUS_READY.equals(status);
        }

        public boolean matchesSource(long size, long mtimeMillis) {
            return sourceSize == size && sourceMtime == mtimeMillis;
        }
    }
}