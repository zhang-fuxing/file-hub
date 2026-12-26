package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.ConflictException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.util.FileTypes;
import cn.com.zhangfuxing.filehub.util.NaturalOrder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 管理页面使用的目录浏览、搜索、创建目录和删除操作。
 * 浏览/搜索支持分页、范围（当前目录、当前目录及子目录、所有共享目录及子目录）、关键字过滤和排序。
 */
@Service
public class FileBrowserService {

    private static final Logger log = LoggerFactory.getLogger(FileBrowserService.class);

    public static final int DEFAULT_PAGE_SIZE = 200;
    public static final int MAX_PAGE_SIZE = 500;

    private static final Set<String> SCOPES = Set.of("directory", "subtree", "all");
    private static final Set<String> SORTS = Set.of("name", "size", "lastModified", "type");
    private static final Set<String> ORDERS = Set.of("asc", "desc");

    private final RootPathRegistry rootPathRegistry;
    private final VideoThumbnailService videoThumbnailService;
    private final ImageThumbnailService imageThumbnailService;
    private final FolderThumbnailService folderThumbnailService;

    public FileBrowserService(RootPathRegistry rootPathRegistry,
                              VideoThumbnailService videoThumbnailService,
                              ImageThumbnailService imageThumbnailService,
                              FolderThumbnailService folderThumbnailService) {
        this.rootPathRegistry = rootPathRegistry;
        this.videoThumbnailService = videoThumbnailService;
        this.imageThumbnailService = imageThumbnailService;
        this.folderThumbnailService = folderThumbnailService;
    }

    /**
     * 兼容旧调用的默认浏览：当前目录、不搜索、按名称升序、第一页。
     */
    public BrowseResponse browse(String root, String path) {
        return browse(root, path, "", "directory", "name", "asc", 0, DEFAULT_PAGE_SIZE);
    }

    public BrowseResponse browse(String root, String path, String keyword, String scope,
                                 String sort, String order, int page, int size) {
        return browse(root, path, keyword, scope, sort, order, page, size, null);
    }

    /**
     * allowedRoots 为 null 表示不限制共享目录；否则仅在这些共享目录内浏览/全局搜索。
     */
    public BrowseResponse browse(String root, String path, String keyword, String scope,
                                 String sort, String order, int page, int size,
                                 java.util.Set<String> allowedRoots) {
        return browse(root, path, keyword, scope, sort, order, "", page, size, allowedRoots);
    }

    /**
     * fileType 为空表示不按文件类型筛选；否则仅返回该类型（directory/image/video/audio/document/archive/other）的条目。
     */
    public BrowseResponse browse(String root, String path, String keyword, String scope,
                                 String sort, String order, String fileType, int page, int size,
                                 java.util.Set<String> allowedRoots) {
        return browse(root, path, keyword, scope, sort, order, fileType, page, size, allowedRoots, null);
    }

    /**
     * entryFilter 为 null 表示不按路径过滤；否则结果中仅保留 visible 为 true 的条目（在筛选、排序、分页前执行）。
     */
    public BrowseResponse browse(String root, String path, String keyword, String scope,
                                 String sort, String order, String fileType, int page, int size,
                                 java.util.Set<String> allowedRoots, EntryFilter entryFilter) {
        return browse(root, path, keyword, scope, sort, order,
                new BrowseFilter(fileType, null, null, null, null), page, size, allowedRoots, entryFilter);
    }

    /**
     * filter 为空等同于不筛选；大小与修改时间筛选只作用于文件，目录始终保留以便继续导航。
     */
    public BrowseResponse browse(String root, String path, String keyword, String scope,
                                 String sort, String order, BrowseFilter filter, int page, int size,
                                 java.util.Set<String> allowedRoots, EntryFilter entryFilter) {
        return rootPathRegistry.withReadLock(
                () -> browseLocked(root, path, keyword, scope, sort, order, filter, page, size, allowedRoots,
                        entryFilter));
    }

    private BrowseResponse browseLocked(String root, String path, String keyword, String scope,
                                        String sort, String order, BrowseFilter filter, int page, int size,
                                        java.util.Set<String> allowedRoots, EntryFilter entryFilter) {
        String normalizedScope = normalizeScope(scope);
        String normalizedSort = normalizeSort(sort);
        String normalizedOrder = normalizeOrder(order);
        String normalizedFileType = normalizeFileType(filter == null ? "" : filter.fileType());
        Long minSize = normalizeNonNegative(filter == null ? null : filter.minSize(), "minSize");
        Long maxSize = normalizeNonNegative(filter == null ? null : filter.maxSize(), "maxSize");
        Long modifiedAfter = normalizeNonNegative(
                filter == null ? null : filter.modifiedAfter(), "modifiedAfter");
        Long modifiedBefore = normalizeNonNegative(
                filter == null ? null : filter.modifiedBefore(), "modifiedBefore");
        if (minSize != null && maxSize != null && minSize > maxSize) {
            throw new InvalidDownloadRequestException("minSize 不能大于 maxSize");
        }
        if (modifiedAfter != null && modifiedBefore != null && modifiedAfter > modifiedBefore) {
            throw new InvalidDownloadRequestException("modifiedAfter 不能大于 modifiedBefore");
        }
        if (page < 0) {
            throw new InvalidDownloadRequestException("page 不能小于 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidDownloadRequestException("size 必须在 1 到 " + MAX_PAGE_SIZE + " 之间");
        }
        String trimmedKeyword = keyword == null ? "" : keyword.trim();
        String keywordLower = trimmedKeyword.toLowerCase(Locale.ROOT);

        List<FileEntry> entries = new ArrayList<>();
        String responseRoot;
        String responsePath;

        if ("all".equals(normalizedScope)) {
            responseRoot = "";
            responsePath = "";
            for (String rootName : rootPathRegistry.rootNames()) {
                if (allowedRoots != null && !allowedRoots.contains(rootName)) {
                    continue;
                }
                Path rootPath = rootPathRegistry.rootPath(rootName);
                collectRecursive(rootName, rootPath, rootPath, keywordLower, entries);
            }
        } else {
            if (root == null || root.isBlank()) {
                throw new InvalidDownloadRequestException("root 不能为空");
            }
            responseRoot = root.trim();
            Path rootPath = rootPathRegistry.rootPath(responseRoot);
            Path directory = rootPathRegistry.resolveDirectory(responseRoot, path);
            responsePath = rootPathRegistry.relativePath(rootPath, directory);
            if ("subtree".equals(normalizedScope)) {
                collectRecursive(responseRoot, rootPath, directory, keywordLower, entries);
            } else {
                collectDirectory(responseRoot, rootPath, directory, keywordLower, entries);
            }
        }

        if (entryFilter != null) {
            entries.removeIf(entry -> !entryFilter.visible(entry.root(), entry.path(),
                    "directory".equals(entry.type())));
        }
        if (!normalizedFileType.isEmpty() || minSize != null || maxSize != null
                || modifiedAfter != null || modifiedBefore != null) {
            entries.removeIf(entry -> {
                if (!normalizedFileType.isEmpty() && !normalizedFileType.equals(entry.fileType())) {
                    return true;
                }
                if ("directory".equals(entry.type())) {
                    return false;
                }
                if (minSize != null && entry.size() < minSize) {
                    return true;
                }
                if (maxSize != null && entry.size() > maxSize) {
                    return true;
                }
                long modified = entry.lastModified().toEpochMilli();
                if (modifiedAfter != null && modified < modifiedAfter) {
                    return true;
                }
                return modifiedBefore != null && modified > modifiedBefore;
            });
        }
        entries.sort(buildComparator(normalizedSort, normalizedOrder));
        long total = entries.size();
        long offset = (long) page * size;
        int from = offset >= entries.size() ? entries.size() : (int) offset;
        int to = Math.min(from + size, entries.size());
        List<FileEntry> paged = List.copyOf(entries.subList(from, to));
        boolean hasMore = to < entries.size();

        return new BrowseResponse(responseRoot, responsePath, paged, page, size, total, hasMore,
                trimmedKeyword, normalizedScope, normalizedSort, normalizedOrder, normalizedFileType,
                folderThumbnailService.isEnabled(), minSize, maxSize, modifiedAfter, modifiedBefore);
    }

    private void collectDirectory(String rootName, Path rootPath, Path directory,
                                  String keywordLower, List<FileEntry> entries) {
        String relativeDir = rootPathRegistry.relativePath(rootPath, directory);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path child : stream) {
                String name = child.getFileName().toString();
                if (RootPathRegistry.INTERNAL_DIR_NAME.equals(name)) {
                    continue;
                }
                if (!keywordLower.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(keywordLower)) {
                    continue;
                }
                try {
                    BasicFileAttributes attributes = Files.readAttributes(
                            child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (attributes.isSymbolicLink()) {
                        Path realChild = child.toRealPath();
                        if (!realChild.startsWith(rootPath)) {
                            continue;
                        }
                        attributes = Files.readAttributes(realChild, BasicFileAttributes.class);
                    }
                    boolean isDirectory = attributes.isDirectory();
                    // 目录额外校验真实路径，防止 Windows junction 等链接逃出共享目录；普通文件无需额外系统调用
                    if (isDirectory && !child.toRealPath().startsWith(rootPath)) {
                        continue;
                    }
                    String relativePath = relativeDir.isEmpty() ? name : relativeDir + "/" + name;
                    entries.add(new FileEntry(rootName, name, relativePath,
                            isDirectory ? "directory" : "file",
                            isDirectory ? 0L : attributes.size(),
                            attributes.lastModifiedTime().toInstant(),
                            FileTypes.classify(name, isDirectory),
                            isDirectory ? "" : FileTypes.extension(name)));
                } catch (IOException e) {
                    // 跳过损坏的符号链接或读取失败的条目
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("读取目录失败: " + e.getMessage(), e);
        }
    }

    private void collectRecursive(String rootName, Path rootPath, Path startDirectory,
                                   String keywordLower, List<FileEntry> entries) {
        try {
            Files.walkFileTree(startDirectory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (dir.equals(startDirectory)) {
                        return FileVisitResult.CONTINUE;
                    }
                    String name = dir.getFileName().toString();
                    if (RootPathRegistry.INTERNAL_DIR_NAME.equals(name)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    if (attrs.isSymbolicLink()) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    try {
                        if (!dir.toRealPath().startsWith(rootPath)) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                    } catch (IOException e) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    if (keywordLower.isEmpty() || name.toLowerCase(Locale.ROOT).contains(keywordLower)) {
                        entries.add(new FileEntry(rootName, name, rootPathRegistry.relativePath(rootPath, dir),
                                "directory", 0L, attrs.lastModifiedTime().toInstant(),
                                FileTypes.DIRECTORY, ""));
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isSymbolicLink() || !file.startsWith(rootPath)) {
                        return FileVisitResult.CONTINUE;
                    }
                    String name = file.getFileName().toString();
                    if (!keywordLower.isEmpty() && !name.toLowerCase(Locale.ROOT).contains(keywordLower)) {
                        return FileVisitResult.CONTINUE;
                    }
                    entries.add(new FileEntry(rootName, name, rootPathRegistry.relativePath(rootPath, file),
                            "file", attrs.size(), attrs.lastModifiedTime().toInstant(),
                            FileTypes.classify(name, false), FileTypes.extension(name)));
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    // 单个条目无权限或读取失败时继续搜索其他条目
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.warn("搜索目录失败，已跳过: root={}, directory={}, reason={}", rootName, startDirectory, e.getMessage());
        }
    }

    private static String normalizeScope(String scope) {
        String value = scope == null || scope.isBlank() ? "directory" : scope.trim().toLowerCase(Locale.ROOT);
        if (!SCOPES.contains(value)) {
            throw new InvalidDownloadRequestException("scope 仅支持 directory、subtree、all");
        }
        return value;
    }

    private static String normalizeSort(String sort) {
        String value = sort == null || sort.isBlank() ? "name" : sort.trim();
        String canonical = switch (value.toLowerCase(Locale.ROOT)) {
            case "name" -> "name";
            case "size" -> "size";
            case "lastmodified", "modified", "time" -> "lastModified";
            case "type", "filetype", "file-type", "file_type" -> "type";
            default -> null;
        };
        if (canonical == null || !SORTS.contains(canonical)) {
            throw new InvalidDownloadRequestException("sort 仅支持 name、size、lastModified、type");
        }
        return canonical;
    }

    private static Long normalizeNonNegative(Long value, String name) {
        if (value == null) {
            return null;
        }
        if (value < 0) {
            throw new InvalidDownloadRequestException(name + " 不能小于 0");
        }
        return value;
    }

    private static String normalizeFileType(String fileType) {
        String value = fileType == null ? "" : fileType.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty() || "all".equals(value)) {
            return "";
        }
        if (!FileTypes.isValidFilter(value)) {
            throw new InvalidDownloadRequestException("fileType 仅支持 " + String.join("、", FileTypes.ALL));
        }
        return value;
    }

    private static String normalizeOrder(String order) {
        String value = order == null || order.isBlank() ? "asc" : order.trim().toLowerCase(Locale.ROOT);
        if (!ORDERS.contains(value)) {
            throw new InvalidDownloadRequestException("order 仅支持 asc、desc");
        }
        return value;
    }

    private static Comparator<FileEntry> buildComparator(String sort, String order) {
        Comparator<FileEntry> directoryFirst = Comparator.comparingInt(
                entry -> "directory".equals(entry.type()) ? 0 : 1);
        Comparator<FileEntry> primary = switch (sort) {
            case "size" -> Comparator.comparingLong(FileEntry::size);
            case "lastModified" -> Comparator.comparing(FileEntry::lastModified);
            case "type" -> Comparator
                    .comparingInt((FileEntry entry) -> FileTypes.sortRank(entry.fileType()))
                    .thenComparing(FileEntry::extension)
                    .thenComparing(FileEntry::name, NaturalOrder.COMPARATOR);
            // 按名称排序使用自然排序：c1, c2, c3, c12, c23, c33
            default -> Comparator.comparing(FileEntry::name, NaturalOrder.COMPARATOR);
        };
        Comparator<FileEntry> tieBreaker = Comparator
                .comparing(FileEntry::name, NaturalOrder.COMPARATOR)
                .thenComparing(entry -> entry.root().toLowerCase(Locale.ROOT))
                .thenComparing(FileEntry::path);
        if ("desc".equals(order)) {
            primary = primary.reversed();
            tieBreaker = tieBreaker.reversed();
        }
        return directoryFirst.thenComparing(primary).thenComparing(tieBreaker);
    }

    public FileEntry createDirectory(String root, String path) {
        return rootPathRegistry.withReadLock(() -> createDirectoryLocked(root, path));
    }

    private FileEntry createDirectoryLocked(String root, String path) {
        if (root == null || root.isBlank()) {
            throw new InvalidDownloadRequestException("root 不能为空");
        }
        String rootName = root.trim();
        Path rootPath = rootPathRegistry.rootPath(rootName);
        Path created = rootPathRegistry.createDirectory(rootName, path);
        try {
            BasicFileAttributes attributes = Files.readAttributes(created, BasicFileAttributes.class);
            return new FileEntry(rootName, created.getFileName().toString(),
                    rootPathRegistry.relativePath(rootPath, created),
                    "directory", 0L, attributes.lastModifiedTime().toInstant(),
                    FileTypes.DIRECTORY, "");
        } catch (IOException e) {
            throw new IllegalStateException("读取目录信息失败: " + e.getMessage(), e);
        }
    }

    public void delete(String root, String path) {
        delete(root, path, false);
    }

    /**
     * 删除文件或目录。recursive=true 时递归删除非空目录内的全部内容（不跟随目录内的符号链接）。
     */
    public void delete(String root, String path, boolean recursive) {
        rootPathRegistry.withReadLock(() -> {
            deleteLocked(root, path, recursive);
            return null;
        });
    }

    private void deleteLocked(String root, String path, boolean recursive) {
        if (root == null || root.isBlank()) {
            throw new InvalidDownloadRequestException("root 不能为空");
        }
        String rootName = root.trim();
        Path target = rootPathRegistry.resolveExisting(rootName, path);
        Path rootPath = rootPathRegistry.rootPath(rootName);
        boolean directory = Files.isDirectory(target);
        if (directory) {
            if (recursive) {
                deleteDirectoryRecursively(rootName, rootPath, target);
                return;
            }
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(target)) {
                if (stream.iterator().hasNext()) {
                    throw new ConflictException("目录非空，请先删除目录内文件");
                }
            } catch (IOException e) {
                throw new IllegalStateException("读取目录失败: " + e.getMessage(), e);
            }
        }
        String relativePath = directory ? null : rootPathRegistry.relativePath(rootPath, target);
        try {
            Files.delete(target);
        } catch (IOException e) {
            throw new IllegalStateException("删除失败: " + e.getMessage(), e);
        }
        if (relativePath != null) {
            // 文件被删除后立即清理对应的封面/缩略图元数据与文件，避免留下无效记录
            videoThumbnailService.deleteMetadata(rootName, relativePath);
            imageThumbnailService.deleteMetadata(rootName, relativePath);
        }
    }

    private void deleteDirectoryRecursively(String rootName, Path rootPath, Path directory) {
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.delete(file);
                    // 每个文件删除后立即清理对应封面/缩略图元数据，失败中断时也不会留下指向已删除文件的记录
                    String relativePath = rootPathRegistry.relativePath(rootPath, file);
                    videoThumbnailService.deleteMetadata(rootName, relativePath);
                    imageThumbnailService.deleteMetadata(rootName, relativePath);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    if (exc != null) {
                        throw exc;
                    }
                    Files.delete(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new IllegalStateException("删除失败: " + e.getMessage(), e);
        }
    }

    public record BrowseResponse(String root, String path, List<FileEntry> entries,
                                 int page, int size, long total, boolean hasMore,
                                 String keyword, String scope, String sort, String order,
                                 String fileType, boolean folderThumbnailsEnabled,
                                 Long minSize, Long maxSize, Long modifiedAfter, Long modifiedBefore) {
    }

    /**
     * 浏览/搜索筛选条件：文件类型 + 文件大小范围（字节，含边界）+ 修改时间范围（epoch 毫秒，含边界）。
     * 各字段为空表示不限制；大小与修改时间只过滤文件，目录不受影响。
     */
    public record BrowseFilter(String fileType, Long minSize, Long maxSize,
                               Long modifiedAfter, Long modifiedBefore) {
        public static BrowseFilter none() {
            return new BrowseFilter(null, null, null, null, null);
        }
    }

    public record FileEntry(String root, String name, String path, String type, long size, Instant lastModified,
                            String fileType, String extension) {
    }

    /** 浏览条目可见性过滤（按当前用户子目录权限规则）。 */
    public interface EntryFilter {
        boolean visible(String root, String path, boolean directory);
    }
}