package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.db.MetadataDatabase;
import cn.com.zhangfuxing.filehub.db.TrashRepository;
import cn.com.zhangfuxing.filehub.db.TrashRepository.TrashRecord;
import cn.com.zhangfuxing.filehub.exception.ConflictException;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

/**
 * 回收站：删除的文件/目录移动到所属共享目录的 .file-hub/trash/&lt;id&gt;/payload，
 * 元数据保存在统一元数据库的 trash_item 表（旧升级前的 meta.json 自动导入，并继续同步写入一份作为降级备份），
 * 可按保留期自动清理并还原或永久删除。
 * 回收站目录位于 .file-hub 内部，浏览/搜索/缩略图扫描都不可见。
 */
@Service
public class TrashService {

    private static final Logger log = LoggerFactory.getLogger(TrashService.class);

    private static final String INTERNAL_DIR = ".file-hub";
    private static final String TRASH_DIR = "trash";
    private static final String META_FILE = "meta.json";
    private static final String PAYLOAD = "payload";
    private static final Pattern ID_PATTERN = Pattern.compile("[0-9]{8}-[0-9]{6}-[0-9a-f]{6}");
    private static final DateTimeFormatter ID_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter ID_TIME_LONG = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmssSSS");

    private final RootPathRegistry rootPathRegistry;
    private final FileHubProperties properties;
    private final VideoThumbnailService videoThumbnailService;
    private final ImageThumbnailService imageThumbnailService;
    private final FileBrowserService fileBrowserService;
    private final FavoriteService favoriteService;
    private final ObjectMapper objectMapper;
    private final TrashRepository repository;
    private final Set<String> syncedRoots = ConcurrentHashMap.newKeySet();
    private final SecureRandom random = new SecureRandom();
    private final ReentrantLock lock = new ReentrantLock();

    public TrashService(RootPathRegistry rootPathRegistry,
                        FileHubProperties properties,
                        VideoThumbnailService videoThumbnailService,
                        ImageThumbnailService imageThumbnailService,
                        FileBrowserService fileBrowserService,
                        FavoriteService favoriteService,
                        ObjectMapper objectMapper,
                        MetadataDatabase metadataDatabase) {
        this.rootPathRegistry = rootPathRegistry;
        this.properties = properties;
        this.videoThumbnailService = videoThumbnailService;
        this.imageThumbnailService = imageThumbnailService;
        this.fileBrowserService = fileBrowserService;
        this.favoriteService = favoriteService;
        this.objectMapper = objectMapper;
        this.repository = new TrashRepository(metadataDatabase);
    }

    public boolean isEnabled() {
        return properties.getTrash().isEnabled();
    }

    /**
     * 删除文件或目录（recursive=true 时允许删除非空目录）。开启回收站时移动到回收站，否则直接永久删除。
     */
    public void delete(String root, String path, boolean recursive) {
        if (!isEnabled()) {
            fileBrowserService.delete(root, path, recursive);
            cleanupFavoritesQuietly(root, path);
            return;
        }
        lock.lock();
        try {
            deleteLocked(root, path, recursive);
        } finally {
            lock.unlock();
        }
    }

    /** 删除后清理指向原路径（含子路径）的失效收藏，失败不影响删除结果。 */
    private void cleanupFavoritesQuietly(String root, String path) {
        try {
            favoriteService.removePath(root, path);
        } catch (RuntimeException e) {
            log.warn("清理失效收藏失败 root={} path={}: {}", root, path, e.getMessage());
        }
    }

    private void deleteLocked(String root, String path, boolean recursive) {
        if (root == null || root.isBlank()) {
            throw new InvalidDownloadRequestException("root 不能为空");
        }
        String rootName = root.trim();
        Path rootPath = rootPathRegistry.rootPath(rootName);
        Path target = rootPathRegistry.resolveExisting(rootName, path);
        String originalPath = rootPathRegistry.relativePath(rootPath, target);
        if (originalPath.isEmpty()) {
            throw new InvalidDownloadRequestException("不能删除共享目录本身");
        }
        boolean directory = Files.isDirectory(target);
        if (directory && !recursive) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(target)) {
                if (stream.iterator().hasNext()) {
                    throw new ConflictException("目录非空，请先删除目录内文件");
                }
            } catch (IOException e) {
                throw new IllegalStateException("读取目录失败: " + e.getMessage(), e);
            }
        }
        long size = directory ? 0L : readSize(target);
        String name = target.getFileName() == null ? originalPath : target.getFileName().toString();
        // 先记录需要失效的缩略图/封面旧路径，移动后清理，避免留下指向已删除路径的缓存
        List<String> relativeFiles = collectRelativeFiles(rootPath, target);
        Path trashRoot = rootPath.resolve(INTERNAL_DIR).resolve(TRASH_DIR);
        Instant now = Instant.now();
        Instant expiresAt = resolveExpiresAt(now);
        String id = newTrashId(now);
        Path entryDir = trashRoot.resolve(id);
        Path payload = entryDir.resolve(PAYLOAD);
        try {
            Files.createDirectories(entryDir);
            Files.move(target, payload);
        } catch (IOException e) {
            deleteDirectoryQuietly(entryDir);
            throw new IllegalStateException("删除失败: " + e.getMessage(), e);
        }
        TrashMeta meta = new TrashMeta(id, rootName, originalPath, name, directory, now, expiresAt, size);
        boolean stored = false;
        try {
            repository.insert(toRecord(meta));
            stored = true;
            // 同步写一份 meta.json 作为降级备份（读取以数据库为准）
            writeMeta(entryDir, meta);
        } catch (IOException | RuntimeException e) {
            if (stored) {
                repository.delete(id);
            }
            // 元数据写入失败时还原文件，避免条目无法还原且不可见
            try {
                Files.move(payload, target);
            } catch (IOException restoreError) {
                log.error("回收站元数据写入失败且无法还原文件，root={}，path={}", rootName, originalPath, restoreError);
            }
            deleteDirectoryQuietly(entryDir);
            throw new IllegalStateException("删除失败: " + e.getMessage(), e);
        }
        for (String relative : relativeFiles) {
            videoThumbnailService.deleteMetadata(rootName, relative);
            imageThumbnailService.deleteMetadata(rootName, relative);
        }
        cleanupFavoritesQuietly(rootName, originalPath);
    }

    private Instant resolveExpiresAt(Instant deletedAt) {
        int retentionDays = properties.getTrash().getRetentionDays();
        if (retentionDays <= 0) {
            return null;
        }
        return deletedAt.plus(Duration.ofDays(retentionDays));
    }

    private String newTrashId(Instant now) {
        LocalDateTime local = LocalDateTime.ofInstant(now, java.time.ZoneId.systemDefault());
        byte[] bytes = new byte[3];
        random.nextBytes(bytes);
        return ID_TIME.format(local) + "-" + HexFormat.of().formatHex(bytes);
    }

    public List<TrashItem> list(Set<String> allowedRoots) {
        lock.lock();
        try {
            syncLegacyRootsLocked();
            cleanupExpiredLocked();
            Set<String> knownRoots = new HashSet<>(rootPathRegistry.rootNames());
            List<TrashItem> items = new ArrayList<>();
            for (TrashRecord record : repository.findAll()) {
                if (allowedRoots != null && !allowedRoots.contains(record.root())) {
                    continue;
                }
                Path entry = entryDir(record.root(), record.id());
                if (entry == null || !Files.exists(entry.resolve(PAYLOAD))) {
                    repository.delete(record.id());
                    if (knownRoots.contains(record.root())) {
                        deleteDirectoryQuietly(entry);
                    }
                    continue;
                }
                items.add(toItem(record));
            }
            items.sort(Comparator.comparing(TrashItem::deletedAt).reversed());
            return items;
        } finally {
            lock.unlock();
        }
    }

    /** 按 id 查找回收站条目（用于权限校验），不存在返回 null。 */
    public TrashItem find(String id) {
        lock.lock();
        try {
            return findLocked(id);
        } finally {
            lock.unlock();
        }
    }

    private TrashItem findLocked(String id) {
        validateId(id);
        syncLegacyRootsLocked();
        TrashRecord record = repository.findById(id).orElse(null);
        if (record == null) {
            return null;
        }
        Path entry = entryDir(record.root(), id);
        if (entry == null || !Files.exists(entry.resolve(PAYLOAD))) {
            repository.delete(id);
            return null;
        }
        return toItem(record);
    }

    public TrashItem restore(String id) {
        lock.lock();
        try {
            validateId(id);
            TrashItem item = findLocked(id);
            if (item == null) {
                throw new DownloadLinkNotFoundException("回收站条目不存在");
            }
            Path rootPath = rootPathRegistry.rootPath(item.root());
            Path entryDir = trashDir(item.root()).resolve(id);
            Path payload = entryDir.resolve(PAYLOAD);
            String originalPath = item.originalPath();
            if (originalPath == null || originalPath.isBlank() || originalPath.startsWith("/")
                    || originalPath.contains("..") || originalPath.startsWith("\\")) {
                throw new InvalidDownloadRequestException("回收站条目的原始路径非法");
            }
            int slash = originalPath.lastIndexOf('/');
            String parentPath = slash < 0 ? "" : originalPath.substring(0, slash);
            String name = slash < 0 ? originalPath : originalPath.substring(slash + 1);
            Path parentDir = rootPathRegistry.resolveOrCreateDirectory(item.root(), parentPath);
            Path target = parentDir.resolve(name).normalize();
            if (!target.startsWith(rootPath.toRealPath())) {
                throw new InvalidDownloadRequestException("还原路径超出共享目录范围");
            }
            if (Files.exists(target)) {
                throw new ConflictException("原位置已存在同名文件或目录，无法还原");
            }
            try {
                Files.move(payload, target);
            } catch (IOException e) {
                throw new IllegalStateException("还原失败: " + e.getMessage(), e);
            }
            repository.delete(id);
            deleteDirectoryQuietly(entryDir);
            return item;
        } catch (IOException e) {
            throw new IllegalStateException("还原失败: " + e.getMessage(), e);
        } finally {
            lock.unlock();
        }
    }

    public void purge(String id) {
        lock.lock();
        try {
            validateId(id);
            TrashItem item = findLocked(id);
            if (item == null) {
                throw new DownloadLinkNotFoundException("回收站条目不存在");
            }
            deleteDirectoryQuietly(trashDir(item.root()).resolve(id));
            repository.delete(id);
        } finally {
            lock.unlock();
        }
    }

    /** 清空指定共享目录的回收站，返回清理条数。 */
    public int empty(String root) {
        if (root == null || root.isBlank()) {
            throw new InvalidDownloadRequestException("root 不能为空");
        }
        String rootName = root.trim();
        lock.lock();
        try {
            cleanupExpiredLocked();
            Path trashDir = trashDir(rootName);
            if (trashDir != null && Files.isDirectory(trashDir)) {
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(trashDir)) {
                    for (Path entry : stream) {
                        if (Files.isDirectory(entry)) {
                            deleteDirectoryQuietly(entry);
                        }
                    }
                } catch (IOException e) {
                    throw new IllegalStateException("清空回收站失败: " + e.getMessage(), e);
                }
            }
            return repository.deleteByRoot(rootName);
        } finally {
            lock.unlock();
        }
    }

    private void cleanupExpiredLocked() {
        Instant now = Instant.now();
        for (TrashRecord record : repository.findExpired(now.toEpochMilli())) {
            Path entry = entryDir(record.root(), record.id());
            if (entry != null) {
                deleteDirectoryQuietly(entry);
            }
            repository.delete(record.id());
        }
    }

    /**
     * 升级前回收站元数据在各自 meta.json 中：按根目录惰性扫描一次，把缺失的条目导入数据库。
     */
    private void syncLegacyRootsLocked() {
        for (String rootName : rootPathRegistry.rootNames()) {
            if (!syncedRoots.add(rootName)) {
                continue;
            }
            Path trashDir = trashDir(rootName);
            if (trashDir == null || !Files.isDirectory(trashDir)) {
                continue;
            }
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(trashDir)) {
                for (Path entry : stream) {
                    if (!Files.isDirectory(entry)) {
                        continue;
                    }
                    String id = entry.getFileName().toString();
                    if (!ID_PATTERN.matcher(id).matches() || repository.findById(id).isPresent()) {
                        continue;
                    }
                    TrashMeta meta = readMeta(entry.resolve(META_FILE));
                    if (meta == null) {
                        continue;
                    }
                    if (!Files.exists(entry.resolve(PAYLOAD))) {
                        deleteDirectoryQuietly(entry);
                        continue;
                    }
                    try {
                        repository.insert(toRecord(meta));
                    } catch (RuntimeException e) {
                        log.warn("导入旧回收站条目失败，id={}，error={}", id, e.getMessage());
                    }
                }
            } catch (IOException e) {
                log.warn("扫描旧回收站元数据失败，root={}，error={}", rootName, e.getMessage());
            }
        }
    }

    private Path entryDir(String rootName, String id) {
        Path trashDir = trashDir(rootName);
        return trashDir == null ? null : trashDir.resolve(id);
    }

    private Path trashDir(String rootName) {
        try {
            Path rootPath = rootPathRegistry.rootPath(rootName);
            return rootPath.resolve(INTERNAL_DIR).resolve(TRASH_DIR);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void validateId(String id) {
        if (id == null || !ID_PATTERN.matcher(id).matches()) {
            throw new InvalidDownloadRequestException("回收站条目编号非法");
        }
    }

    private TrashMeta readMeta(Path metaFile) {
        if (!Files.isRegularFile(metaFile)) {
            return null;
        }
        try {
            String json = Files.readString(metaFile, StandardCharsets.UTF_8);
            TrashMeta meta = objectMapper.readValue(json, TrashMeta.class);
            return meta != null && meta.id() != null && meta.root() != null && meta.originalPath() != null ? meta : null;
        } catch (RuntimeException | IOException e) {
            log.warn("回收站元数据损坏，file={}，error={}", metaFile, e.getMessage());
            return null;
        }
    }

    private void writeMeta(Path entryDir, TrashMeta meta) throws IOException {
        Path metaFile = entryDir.resolve(META_FILE);
        Path tmp = entryDir.resolve(META_FILE + ".tmp");
        Files.writeString(tmp, objectMapper.writeValueAsString(meta), StandardCharsets.UTF_8);
        Files.move(tmp, metaFile, StandardCopyOption.REPLACE_EXISTING);
    }

    private static TrashItem toItem(TrashMeta meta) {
        return new TrashItem(meta.id(), meta.root(), meta.originalPath(), meta.name(),
                meta.directory(), meta.deletedAt(), meta.expiresAt(), meta.size());
    }

    private static TrashItem toItem(TrashRecord record) {
        return new TrashItem(record.id(), record.root(), record.originalPath(), record.name(),
                record.directory(), record.deletedAt(), record.expiresAt(), record.size());
    }

    private static TrashRecord toRecord(TrashMeta meta) {
        return new TrashRecord(meta.id(), meta.root(), meta.originalPath(), meta.name(),
                meta.directory(), meta.deletedAt(), meta.expiresAt(), meta.size());
    }

    private static long readSize(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0L;
        }
    }

    private static List<String> collectRelativeFiles(Path rootPath, Path target) {
        List<String> relatives = new ArrayList<>();
        if (Files.isDirectory(target)) {
            try {
                Files.walkFileTree(target, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        relatives.add(relative(rootPath, file));
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                log.warn("收集回收目录内文件失败：{}", e.getMessage());
            }
        } else {
            relatives.add(relative(rootPath, target));
        }
        return relatives;
    }

    private static String relative(Path rootPath, Path path) {
        String value = rootPath.relativize(path).toString().replace('\\', '/');
        return ".".equals(value) ? "" : value;
    }

    private static void deleteDirectoryQuietly(Path dir) {
        if (dir == null || !Files.exists(dir)) {
            return;
        }
        try {
            Files.walkFileTree(dir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path directory, IOException exc) throws IOException {
                    Files.deleteIfExists(directory);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.warn("删除回收站条目失败，dir={}，error={}", dir, e.getMessage());
        }
    }

    public record TrashMeta(String id, String root, String originalPath, String name, boolean directory,
                            Instant deletedAt, Instant expiresAt, long size) {
    }

    public record TrashItem(String id, String root, String originalPath, String name, boolean directory,
                            Instant deletedAt, Instant expiresAt, long size) {
    }
}
