package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 收藏 / 常用目录：按用户保存在 file-hub.favorites.file（默认 ./metadata/favorites.json）；
 * 认证关闭时所有访问共用 default 用户。
 */
@Service
public class FavoriteService {

    private static final Logger log = LoggerFactory.getLogger(FavoriteService.class);
    private static final String DEFAULT_USER = "default";

    private final AuthService authService;
    private final RootPathRegistry rootPathRegistry;
    private final ObjectMapper objectMapper;
    private final Path file;
    private final Object lock = new Object();

    public FavoriteService(AuthService authService, RootPathRegistry rootPathRegistry,
                           FileHubProperties properties, ObjectMapper objectMapper) {
        this.authService = authService;
        this.rootPathRegistry = rootPathRegistry;
        this.objectMapper = objectMapper;
        String configured = properties.getFavorites().getFile();
        String path = configured == null || configured.isBlank() ? "./metadata/favorites.json" : configured.trim();
        this.file = Path.of(path).toAbsolutePath().normalize();
    }

    public Path favoritesFile() {
        return file;
    }

    public List<Favorite> list(Set<String> allowedRoots) {
        String user = currentUserKey();
        List<FavoriteEntry> entries;
        synchronized (lock) {
            entries = load().favorites();
        }
        List<Favorite> result = new ArrayList<>();
        entries.stream()
                .filter(entry -> user.equals(entry.user()))
                .filter(entry -> allowedRoots == null || allowedRoots.contains(entry.root()))
                .sorted(Comparator.comparing(FavoriteEntry::addedAt))
                .forEach(entry -> result.add(new Favorite(entry.root(), entry.path(), entry.name(),
                        entry.directory(), entry.addedAt())));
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
        synchronized (lock) {
            FavoritesDb db = load();
            for (FavoriteEntry entry : db.favorites()) {
                if (entry.user().equals(user) && entry.root().equals(rootName)
                        && normalizePath(entry.path()).equalsIgnoreCase(normalizePath(relative))) {
                    return new Favorite(entry.root(), entry.path(), entry.name(), entry.directory(), entry.addedAt());
                }
            }
            FavoriteEntry created = new FavoriteEntry(user, rootName, relative, name, directory, Instant.now());
            List<FavoriteEntry> updated = new ArrayList<>(db.favorites());
            updated.add(created);
            save(new FavoritesDb(updated));
            return new Favorite(created.root(), created.path(), created.name(), created.directory(), created.addedAt());
        }
    }

    public boolean remove(String rootInput, String pathInput) {
        if (rootInput == null || rootInput.isBlank() || pathInput == null || pathInput.isBlank()) {
            throw new InvalidDownloadRequestException("root 与 path 不能为空");
        }
        String rootName = rootInput.trim();
        String normalized = normalizePath(pathInput);
        String user = currentUserKey();
        synchronized (lock) {
            FavoritesDb db = load();
            List<FavoriteEntry> updated = new ArrayList<>();
            boolean removed = false;
            for (FavoriteEntry entry : db.favorites()) {
                if (!removed && entry.user().equals(user) && entry.root().equals(rootName)
                        && normalizePath(entry.path()).equalsIgnoreCase(normalized)) {
                    removed = true;
                    continue;
                }
                updated.add(entry);
            }
            if (removed) {
                save(new FavoritesDb(updated));
            }
            return removed;
        }
    }

    /** 共享目录被删除时清理该目录的收藏。 */
    public void removeByRoot(String rootName) {
        if (rootName == null || rootName.isBlank()) {
            return;
        }
        String trimmed = rootName.trim();
        synchronized (lock) {
            FavoritesDb db = load();
            List<FavoriteEntry> updated = new ArrayList<>();
            boolean changed = false;
            for (FavoriteEntry entry : db.favorites()) {
                if (entry.root().equals(trimmed)) {
                    changed = true;
                    continue;
                }
                updated.add(entry);
            }
            if (changed) {
                save(new FavoritesDb(updated));
            }
        }
    }

    private String currentUserKey() {
        if (!authService.isEnabled()) {
            return DEFAULT_USER;
        }
        return authService.currentUser().username();
    }

    private FavoritesDb load() {
        if (!Files.isRegularFile(file)) {
            return new FavoritesDb(List.of());
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            FavoritesDb db = objectMapper.readValue(json, FavoritesDb.class);
            if (db == null || db.favorites() == null) {
                return new FavoritesDb(List.of());
            }
            List<FavoriteEntry> valid = new ArrayList<>();
            for (FavoriteEntry entry : db.favorites()) {
                if (entry != null && entry.user() != null && entry.root() != null && entry.path() != null
                        && !entry.path().isBlank()) {
                    valid.add(entry);
                }
            }
            return new FavoritesDb(valid);
        } catch (IOException | RuntimeException e) {
            log.warn("读取收藏失败，file={}，error={}", file, e.getMessage());
            return new FavoritesDb(List.of());
        }
    }

    private void save(FavoritesDb db) {
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, objectMapper.writeValueAsString(db), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("保存收藏失败: " + e.getMessage(), e);
        }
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

    public record FavoritesDb(List<FavoriteEntry> favorites) {
    }

    public record FavoriteEntry(String user, String root, String path, String name, boolean directory,
                                Instant addedAt) {
    }

    public record Favorite(String root, String path, String name, boolean directory, Instant addedAt) {
    }
}
