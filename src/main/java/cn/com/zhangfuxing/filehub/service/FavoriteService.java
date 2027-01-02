package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.db.MetadataDatabase;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 收藏 / 常用目录：按用户保存在统一元数据库的 favorite 表（旧 favorites.json 启动时自动导入）；
 * 认证关闭时所有访问共用 default 用户。
 */
@Service
public class FavoriteService {

    private static final String DEFAULT_USER = "default";

    private final AuthService authService;
    private final RootPathRegistry rootPathRegistry;
    private final JdbcTemplate jdbcTemplate;

    public FavoriteService(AuthService authService, RootPathRegistry rootPathRegistry,
                           MetadataDatabase metadataDatabase) {
        this.authService = authService;
        this.rootPathRegistry = rootPathRegistry;
        this.jdbcTemplate = metadataDatabase.jdbcTemplate();
    }

    public List<Favorite> list(Set<String> allowedRoots) {
        String user = currentUserKey();
        List<Favorite> all = jdbcTemplate.query("""
                SELECT root, path, name, is_directory, added_at FROM favorite
                WHERE user_key = ? ORDER BY added_at ASC
                """,
                (rs, rowNum) -> new Favorite(
                        rs.getString("root"), rs.getString("path"), rs.getString("name"),
                        rs.getInt("is_directory") != 0, Instant.ofEpochMilli(rs.getLong("added_at"))),
                user);
        if (allowedRoots == null) {
            return all;
        }
        List<Favorite> result = new ArrayList<>();
        for (Favorite favorite : all) {
            if (allowedRoots.contains(favorite.root())) {
                result.add(favorite);
            }
        }
        return result;
    }

    public Favorite add(String rootInput, String pathInput) {
        if (rootInput == null || rootInput.isBlank()) {
            throw new InvalidDownloadRequestException("root 不能为空");
        }
        String rootName = rootInput.trim();
        Path rootPath = rootPathRegistry.rootPath(rootName);
        Path target = rootPathRegistry.resolveExisting(rootName, pathInput);
        String relative = rootPathRegistry.relativePath(rootPath, target);
        if (relative.isEmpty()) {
            throw new InvalidDownloadRequestException("不能收藏共享目录根目录");
        }
        boolean directory = Files.isDirectory(target);
        String name = target.getFileName() == null ? relative : target.getFileName().toString();
        String user = currentUserKey();
        List<FavoriteEntry> existing = findEntries(user, rootName, relative);
        if (!existing.isEmpty()) {
            FavoriteEntry entry = existing.get(0);
            return new Favorite(entry.root(), entry.path(), entry.name(), entry.directory(), entry.addedAt());
        }
        FavoriteEntry created = new FavoriteEntry(user, rootName, relative, name, directory, Instant.now());
        jdbcTemplate.update("""
                INSERT INTO favorite (user_key, root, path, name, is_directory, added_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, created.user(), created.root(), created.path(), created.name(),
                created.directory() ? 1 : 0, created.addedAt().toEpochMilli());
        return new Favorite(created.root(), created.path(), created.name(), created.directory(), created.addedAt());
    }

    private List<FavoriteEntry> findEntries(String user, String root, String path) {
        return jdbcTemplate.query("""
                SELECT user_key, root, path, name, is_directory, added_at FROM favorite
                WHERE user_key = ? AND root = ? AND LOWER(path) = LOWER(?)
                """,
                (rs, rowNum) -> new FavoriteEntry(
                        rs.getString("user_key"), rs.getString("root"), rs.getString("path"),
                        rs.getString("name"), rs.getInt("is_directory") != 0,
                        Instant.ofEpochMilli(rs.getLong("added_at"))),
                user, root, normalizePath(path));
    }

    public boolean remove(String rootInput, String pathInput) {
        if (rootInput == null || rootInput.isBlank() || pathInput == null || pathInput.isBlank()) {
            throw new InvalidDownloadRequestException("root 与 path 不能为空");
        }
        String rootName = rootInput.trim();
        String normalized = normalizePath(pathInput);
        String user = currentUserKey();
        int deleted = jdbcTemplate.update(
                "DELETE FROM favorite WHERE user_key = ? AND root = ? AND LOWER(path) = LOWER(?)",
                user, rootName, normalized);
        return deleted > 0;
    }

    /** 共享目录被删除时清理该目录的收藏。 */
    public void removeByRoot(String rootName) {
        if (rootName == null || rootName.isBlank()) {
            return;
        }
        jdbcTemplate.update("DELETE FROM favorite WHERE root = ?", rootName.trim());
    }

    /**
     * 重命名/移动后迁移收藏路径（覆盖所有用户，可在后台任务线程调用）：
     * 精确匹配的收藏项更新路径与显示名称，目录下的子项按前缀替换路径，跨共享目录移动时同时更新 root。
     *
     * @return 受影响的收藏数量
     */
    public int migratePath(String fromRootInput, String fromPathInput,
                           String toRootInput, String toPathInput) {
        if (fromRootInput == null || fromRootInput.isBlank()
                || fromPathInput == null || fromPathInput.isBlank()
                || toRootInput == null || toRootInput.isBlank()
                || toPathInput == null || toPathInput.isBlank()) {
            return 0;
        }
        String fromRoot = fromRootInput.trim();
        String toRoot = toRootInput.trim();
        String from = trimPath(fromPathInput);
        String to = trimPath(toPathInput);
        if (from.isEmpty() || to.isEmpty()) {
            return 0;
        }
        if (fromRoot.equals(toRoot) && from.equals(to)) {
            return 0;
        }
        String fromLower = from.toLowerCase(Locale.ROOT);
        String childPrefixLower = fromLower + "/";
        String toName = lastSegment(to);
        List<FavoriteEntry> rows = loadRootFavorites(fromRoot);
        int updated = 0;
        for (FavoriteEntry row : rows) {
            String path = row.path();
            String lower = path.toLowerCase(Locale.ROOT);
            String newPath;
            String newName = row.name();
            if (lower.equals(fromLower)) {
                newPath = to;
                newName = toName;
            } else if (lower.startsWith(childPrefixLower)) {
                newPath = to + path.substring(from.length());
            } else {
                continue;
            }
            updated += jdbcTemplate.update("""
                    UPDATE favorite SET root = ?, path = ?, name = ?
                    WHERE user_key = ? AND root = ? AND path = ?
                    """, toRoot, newPath, newName, row.user(), fromRoot, path);
        }
        return updated;
    }

    /** 删除文件/目录后清理指向该路径（及其子路径）的失效收藏。 */
    public int removePath(String rootInput, String pathInput) {
        if (rootInput == null || rootInput.isBlank() || pathInput == null || pathInput.isBlank()) {
            return 0;
        }
        String rootName = rootInput.trim();
        String target = trimPath(pathInput);
        if (target.isEmpty()) {
            return 0;
        }
        String lower = target.toLowerCase(Locale.ROOT);
        String childPrefix = lower + "/";
        List<FavoriteEntry> rows = loadRootFavorites(rootName);
        int removed = 0;
        for (FavoriteEntry row : rows) {
            String rowLower = row.path().toLowerCase(Locale.ROOT);
            if (!rowLower.equals(lower) && !rowLower.startsWith(childPrefix)) {
                continue;
            }
            removed += jdbcTemplate.update(
                    "DELETE FROM favorite WHERE user_key = ? AND root = ? AND path = ?",
                    row.user(), rootName, row.path());
        }
        return removed;
    }

    private List<FavoriteEntry> loadRootFavorites(String rootName) {
        return jdbcTemplate.query("""
                SELECT user_key, root, path, name, is_directory, added_at FROM favorite
                WHERE root = ?
                """,
                (rs, rowNum) -> new FavoriteEntry(
                        rs.getString("user_key"), rs.getString("root"), rs.getString("path"),
                        rs.getString("name"), rs.getInt("is_directory") != 0,
                        Instant.ofEpochMilli(rs.getLong("added_at"))),
                rootName);
    }

    private static String trimPath(String path) {
        String value = path.trim().replace('\\', '/');
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        while (value.endsWith("/") && value.length() > 1) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }

    private static String lastSegment(String path) {
        int index = path.lastIndexOf('/');
        return index >= 0 ? path.substring(index + 1) : path;
    }

    private String currentUserKey() {
        if (!authService.isEnabled()) {
            return DEFAULT_USER;
        }
        return authService.currentUser().username();
    }

    private static String normalizePath(String path) {
        String value = path.trim().replace('\\', '/');
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value.toLowerCase(Locale.ROOT);
    }

    public record FavoriteEntry(String user, String root, String path, String name, boolean directory,
                                Instant addedAt) {
    }

    public record Favorite(String root, String path, String name, boolean directory, Instant addedAt) {
    }
}
