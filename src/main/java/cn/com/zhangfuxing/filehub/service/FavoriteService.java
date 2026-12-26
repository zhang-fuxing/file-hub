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
