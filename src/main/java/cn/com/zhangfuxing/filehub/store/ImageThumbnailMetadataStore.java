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
 * 图片缩略图（以及大图预览变体）元数据的独立 SQLite 存储。
 * <p>
 * 缩略图元数据固定保存在缩略图目录下的 image-metadata.db（表 image_thumbnail），
 * 大图预览元数据保存在同目录的 preview-metadata.db（表 image_preview），均不依赖 file-hub.store.type；
 * 变体文件分别保存在缩略图目录的 images / previews 子目录下，记录原图大小与修改时间用于判断是否过期。
 */
public class ImageThumbnailMetadataStore implements AutoCloseable {

    public static final String STATUS_READY = "READY";
    public static final String STATUS_FAILED = "FAILED";

    public static final String DEFAULT_TABLE = "image_thumbnail";
    public static final String PREVIEW_TABLE = "image_preview";

    private final String createTableSql;
    private final String selectColumns;
    private final String updateSql;
    private final String insertSql;
    private final String deleteSql;
    private final String deleteByRootSql;
    private final String selectColumnsByRoot;
    private final String selectColumnsByPrefix;
    private final String deleteByPrefixSql;

    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    public ImageThumbnailMetadataStore(Path dbFile) {
        this(dbFile, "file-hub-image-thumbnail-sqlite", DEFAULT_TABLE);
    }

    public ImageThumbnailMetadataStore(Path dbFile, String poolName, String tableName) {
        if (!DEFAULT_TABLE.equals(tableName) && !PREVIEW_TABLE.equals(tableName)) {
            throw new IllegalArgumentException("不支持的表名: " + tableName);
        }
        this.createTableSql = """
                CREATE TABLE IF NOT EXISTS %s (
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
                """.formatted(tableName);
        this.selectColumns = """
                SELECT root, rel_path, source_size, source_mtime, thumbnail_file,
                       width, height, status, generated_at
                FROM %s
                """.formatted(tableName);
        this.selectColumnsByRoot = selectColumns + " WHERE root = ?";
        this.selectColumnsByPrefix = selectColumns
                + " WHERE root = ? AND substr(rel_path, 1, ?) = ?";
        this.deleteByPrefixSql = "DELETE FROM " + tableName
                + " WHERE root = ? AND substr(rel_path, 1, ?) = ?";
        this.updateSql = """
                UPDATE %s
                SET source_size = ?, source_mtime = ?, thumbnail_file = ?,
                    width = ?, height = ?, status = ?, generated_at = ?
                WHERE root = ? AND rel_path = ?
                """.formatted(tableName);
        this.insertSql = """
                INSERT INTO %s
                    (root, rel_path, source_size, source_mtime, thumbnail_file,
                     width, height, status, generated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.formatted(tableName);
        this.deleteSql = "DELETE FROM " + tableName + " WHERE root = ? AND rel_path = ?";
        this.deleteByRootSql = "DELETE FROM " + tableName + " WHERE root = ?";
        ensureParentDirectory(dbFile);
        HikariConfig config = new HikariConfig();
        config.setPoolName(poolName);
        config.setDriverClassName("org.sqlite.JDBC");
        config.setJdbcUrl("jdbc:sqlite:" + dbFile.toString().replace('\\', '/'));
        // SQLite 单文件写入串行化，元数据读写量很小，单连接可避免 SQLITE_BUSY
        config.setMaximumPoolSize(1);
        config.setConnectionTimeout(10_000);
        this.dataSource = new HikariDataSource(config);
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        this.jdbcTemplate.execute(createTableSql);
    }

    public synchronized Optional<Metadata> find(String root, String relPath) {
        List<Metadata> rows = jdbcTemplate.query(
                selectColumns + " WHERE root = ? AND rel_path = ?",
                (rs, rowNum) -> mapRow(rs), root, relPath);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public synchronized List<Metadata> findAll() {
        return jdbcTemplate.query(selectColumns, (rs, rowNum) -> mapRow(rs));
    }

    public synchronized void upsert(Metadata metadata) {
        int updated = jdbcTemplate.update(updateSql,
                metadata.sourceSize(), metadata.sourceMtime(), metadata.thumbnailFile(),
                metadata.width(), metadata.height(), metadata.status(), metadata.generatedAt(),
                metadata.root(), metadata.relPath());
        if (updated > 0) {
            return;
        }
        jdbcTemplate.update(insertSql,
                metadata.root(), metadata.relPath(), metadata.sourceSize(), metadata.sourceMtime(),
                metadata.thumbnailFile(), metadata.width(), metadata.height(), metadata.status(),
                metadata.generatedAt());
    }

    public synchronized Optional<Metadata> delete(String root, String relPath) {
        Optional<Metadata> existing = find(root, relPath);
        existing.ifPresent(row -> jdbcTemplate.update(deleteSql, root, relPath));
        return existing;
    }

    public synchronized List<Metadata> deleteByRoot(String root) {
        List<Metadata> existing = jdbcTemplate.query(
                selectColumnsByRoot, (rs, rowNum) -> mapRow(rs), root);
        if (!existing.isEmpty()) {
            jdbcTemplate.update(deleteByRootSql, root);
        }
        return existing;
    }

    /**
     * 按相对路径前缀（目录树干，需带结尾斜杠，如 {@code dir/}）删除整棵子树的元数据。
     * 使用 substr 精确比较前缀，避免 LIKE 的通配符与大小写不敏感问题。
     */
    public synchronized List<Metadata> deleteByPrefix(String root, String relPathPrefix) {
        if (root == null || relPathPrefix == null || relPathPrefix.isEmpty()) {
            return List.of();
        }
        int length = relPathPrefix.length();
        List<Metadata> existing = jdbcTemplate.query(
                selectColumnsByPrefix, (rs, rowNum) -> mapRow(rs), root, length, relPathPrefix);
        if (!existing.isEmpty()) {
            jdbcTemplate.update(deleteByPrefixSql, root, length, relPathPrefix);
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