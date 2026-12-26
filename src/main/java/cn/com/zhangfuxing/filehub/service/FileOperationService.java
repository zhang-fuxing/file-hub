package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.ConflictException;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.ForbiddenException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.util.FileTypes;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 文件管理基础操作：重命名、移动（支持跨共享目录）、复制（支持目录递归与跨共享目录）。
 * 移动/重命名/复制后原路径的缩略图与视频封面元数据必须失效，新路径由后续访问重新生成。
 */
@Service
public class FileOperationService {

    private static final int MAX_BATCH_ITEMS = 500;
    private static final int MAX_NAME_LENGTH = 255;

    private final RootPathRegistry rootPathRegistry;
    private final VideoThumbnailService videoThumbnailService;
    private final ImageThumbnailService imageThumbnailService;

    public FileOperationService(RootPathRegistry rootPathRegistry,
                                VideoThumbnailService videoThumbnailService,
                                ImageThumbnailService imageThumbnailService) {
        this.rootPathRegistry = rootPathRegistry;
        this.videoThumbnailService = videoThumbnailService;
        this.imageThumbnailService = imageThumbnailService;
    }

    public FileBrowserService.FileEntry rename(String root, String path, String newName) {
        return rootPathRegistry.withReadLock(() -> {
            if (root == null || root.isBlank()) {
                throw new InvalidDownloadRequestException("root 不能为空");
            }
            String rootName = root.trim();
            String name = normalizeName(newName);
            Path rootPath = rootPathRegistry.rootPath(rootName);
            Path source = rootPathRegistry.resolveExisting(rootName, path);
            String oldRelative = rootPathRegistry.relativePath(rootPath, source);
            if (oldRelative.isEmpty()) {
                throw new InvalidDownloadRequestException("不能重命名共享目录");
            }
            String oldName = source.getFileName().toString();
            if (oldName.equals(name)) {
                try {
                    return toEntry(rootName, rootPath, source);
                } catch (IOException e) {
                    throw new IllegalStateException("读取文件信息失败: " + e.getMessage(), e);
                }
            }
            Path parent = source.getParent();
            Path target = parent.resolve(name).normalize();
            if (!target.startsWith(rootPath) || !parent.equals(target.getParent())) {
                throw new InvalidDownloadRequestException("名称不能包含路径分隔符");
            }
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                if (!isSameFile(source, target)) {
                    throw new ConflictException("目标位置已存在同名文件或目录: " + name);
                }
                // 仅大小写不同的重命名（大小写不敏感文件系统）：先改成临时名再改成目标名
                Path temp = parent.resolve(".rename-" + UUID.randomUUID());
                try {
                    Files.move(source, temp);
                    Files.move(temp, target);
                } catch (IOException e) {
                    try {
                        if (Files.exists(temp, LinkOption.NOFOLLOW_LINKS)) {
                            Files.move(temp, source);
                        }
                    } catch (IOException ignored) {
                        // 回滚失败时保持原始异常
                    }
                    throw new IllegalStateException("重命名失败: " + e.getMessage(), e);
                }
            } else {
                List<String> oldFiles = collectRelativeFiles(rootPath, source);
                try {
                    Files.move(source, target);
                } catch (IOException e) {
                    throw new IllegalStateException("重命名失败: " + e.getMessage(), e);
                }
                invalidateMetadata(rootName, oldFiles);
            }
            try {
                return toEntry(rootName, rootPath, target);
            } catch (IOException e) {
                throw new IllegalStateException("读取文件信息失败: " + e.getMessage(), e);
            }
        });
    }

    public OperationResult move(List<Item> items, String targetRoot, String targetPath) {
        return rootPathRegistry.withReadLock(() -> executeBatch(items, targetRoot, targetPath, false));
    }

    public OperationResult copy(List<Item> items, String targetRoot, String targetPath) {
        return rootPathRegistry.withReadLock(() -> executeBatch(items, targetRoot, targetPath, true));
    }

    private OperationResult executeBatch(List<Item> items, String targetRootInput, String targetPathInput, boolean copy) {
        if (items == null || items.isEmpty()) {
            throw new InvalidDownloadRequestException("items 不能为空");
        }
        if (items.size() > MAX_BATCH_ITEMS) {
            throw new InvalidDownloadRequestException("单次批量操作最多 " + MAX_BATCH_ITEMS + " 项");
        }
        if (targetRootInput == null || targetRootInput.isBlank()) {
            throw new InvalidDownloadRequestException("目标共享目录不能为空");
        }
        String targetRootName = targetRootInput.trim();
        Path targetRootPath = rootPathRegistry.rootPath(targetRootName);
        Path targetDir = rootPathRegistry.resolveDirectory(targetRootName, targetPathInput);
        List<CompletedItem> completed = new ArrayList<>();
        List<FailedItem> failed = new ArrayList<>();
        Set<String> usedTargets = new HashSet<>();
        for (Item item : items) {
            String itemRoot = item == null || item.root() == null ? "" : item.root().trim();
            String itemPath = item == null || item.path() == null ? "" : item.path().trim();
            if (itemRoot.isEmpty() || itemPath.isEmpty()) {
                failed.add(new FailedItem(itemRoot, itemPath, "BAD_REQUEST", "每个操作项都需要 root 与 path"));
                continue;
            }
            try {
                Path sourceRootPath = rootPathRegistry.rootPath(itemRoot);
                Path source = rootPathRegistry.resolveExisting(itemRoot, itemPath);
                String sourceRelative = rootPathRegistry.relativePath(sourceRootPath, source);
                if (sourceRelative.isEmpty()) {
                    throw new InvalidDownloadRequestException("不能操作共享目录本身");
                }
                boolean directory = Files.isDirectory(source);
                if (directory && targetDir.startsWith(source)) {
                    throw new InvalidDownloadRequestException(copy
                            ? "不能将目录复制到自身或其子目录中" : "不能将目录移动到自身或其子目录中");
                }
                String name = source.getFileName().toString();
                Path target = targetDir.resolve(name).normalize();
                if (!target.startsWith(targetRootPath.toRealPath()) || !targetDir.equals(target.getParent())) {
                    throw new InvalidDownloadRequestException("目标路径超出共享目录范围");
                }
                String targetRelative = rootPathRegistry.relativePath(targetRootPath, target);
                String usedKey = targetRootName + "\u0000" + targetRelative.toLowerCase(Locale.ROOT);
                if (!usedTargets.add(usedKey)) {
                    throw new ConflictException("批量操作中存在同名目标: " + name);
                }
                if (target.equals(source)) {
                    if (copy) {
                        throw new ConflictException("目标位置已存在同名文件或目录: " + name);
                    }
                    completed.add(new CompletedItem(targetRootName, targetRelative, name, directory));
                    continue;
                }
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    throw new ConflictException("目标位置已存在同名文件或目录: " + name);
                }
                if (copy) {
                    copyPath(source, target, directory);
                } else {
                    List<String> oldFiles = collectRelativeFiles(sourceRootPath, source);
                    movePath(source, target);
                    invalidateMetadata(itemRoot, oldFiles);
                }
                completed.add(new CompletedItem(targetRootName, targetRelative, name, directory));
            } catch (IOException e) {
                String message = e.getMessage() == null || e.getMessage().isBlank() ? "操作失败" : e.getMessage();
                failed.add(new FailedItem(itemRoot, itemPath, "OPERATION_FAILED", message));
            } catch (RuntimeException e) {
                failed.add(new FailedItem(itemRoot, itemPath, errorCode(e), errorMessage(e)));
            }
        }
        return new OperationResult(completed, failed);
    }

    private static void movePath(Path source, Path target) throws IOException {
        try {
            Files.move(source, target);
        } catch (IOException moveError) {
            // 跨共享目录且不在同一存储卷时，退化为复制后删除源
            boolean directory = Files.isDirectory(source);
            boolean targetCreated = false;
            try {
                copyPath(source, target, directory);
                targetCreated = true;
                deletePath(source);
            } catch (IOException fallbackError) {
                if (targetCreated) {
                    deleteQuietly(target);
                }
                throw fallbackError;
            }
        }
    }

    private static void copyPath(Path source, Path target, boolean directory) throws IOException {
        if (!directory) {
            try {
                Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
            } catch (IOException e) {
                Files.deleteIfExists(target);
                throw e;
            }
            return;
        }
        try {
            Files.walkFileTree(source, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    Path dest = target.resolve(source.relativize(dir).toString());
                    Files.createDirectories(dest);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (attrs.isSymbolicLink()) {
                        return FileVisitResult.CONTINUE;
                    }
                    Path dest = target.resolve(source.relativize(file).toString());
                    Files.copy(file, dest, StandardCopyOption.COPY_ATTRIBUTES);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            deleteQuietly(target);
            throw e;
        }
    }

    private static void deletePath(Path path) throws IOException {
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            Files.deleteIfExists(path);
            return;
        }
        Files.walkFileTree(path, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.deleteIfExists(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteQuietly(Path path) {
        try {
            if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                deletePath(path);
            }
        } catch (IOException ignored) {
            // 清理部分失败不影响主流程返回结果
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
            } catch (IOException ignored) {
                // 无法遍历时仅清理能收集到的部分
            }
        } else {
            relatives.add(relative(rootPath, target));
        }
        return relatives;
    }

    private void invalidateMetadata(String rootName, List<String> relativeFiles) {
        for (String relative : relativeFiles) {
            if (relative.isEmpty()) {
                continue;
            }
            videoThumbnailService.deleteMetadata(rootName, relative);
            imageThumbnailService.deleteMetadata(rootName, relative);
        }
    }

    private static String relative(Path rootPath, Path path) {
        String value = rootPath.relativize(path).toString().replace('\\', '/');
        return ".".equals(value) ? "" : value;
    }

    private static boolean isSameFile(Path a, Path b) {
        try {
            return Files.isSameFile(a, b);
        } catch (IOException e) {
            return false;
        }
    }

    private static String normalizeName(String input) {
        if (input == null) {
            throw new InvalidDownloadRequestException("名称不能为空");
        }
        String name = input.trim();
        if (name.isEmpty()) {
            throw new InvalidDownloadRequestException("名称不能为空");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw new InvalidDownloadRequestException("名称过长（最多 " + MAX_NAME_LENGTH + " 个字符）");
        }
        if (name.equals(".") || name.equals("..")) {
            throw new InvalidDownloadRequestException("名称非法");
        }
        if (name.equals(RootPathRegistry.INTERNAL_DIR_NAME)) {
            throw new InvalidDownloadRequestException("名称非法");
        }
        if (name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0) {
            throw new InvalidDownloadRequestException("名称不能包含路径分隔符");
        }
        for (int i = 0; i < name.length(); i++) {
            if (name.charAt(i) < 0x20) {
                throw new InvalidDownloadRequestException("名称包含非法字符");
            }
        }
        return name;
    }

    private FileBrowserService.FileEntry toEntry(String rootName, Path rootPath, Path file) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        boolean directory = attributes.isDirectory();
        String name = file.getFileName().toString();
        return new FileBrowserService.FileEntry(
                rootName,
                name,
                rootPathRegistry.relativePath(rootPath, file),
                directory ? "directory" : "file",
                directory ? 0L : attributes.size(),
                attributes.lastModifiedTime().toInstant(),
                FileTypes.classify(name, directory),
                directory ? "" : FileTypes.extension(name));
    }

    private static String errorCode(RuntimeException e) {
        if (e instanceof ConflictException) {
            return "CONFLICT";
        }
        if (e instanceof DownloadLinkNotFoundException) {
            return "NOT_FOUND";
        }
        if (e instanceof InvalidDownloadRequestException) {
            return "BAD_REQUEST";
        }
        if (e instanceof ForbiddenException) {
            return "FORBIDDEN";
        }
        return "OPERATION_FAILED";
    }

    private static String errorMessage(RuntimeException e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? "操作失败" : message;
    }

    public record Item(String root, String path) {
    }

    public record CompletedItem(String root, String path, String name, boolean directory) {
    }

    public record FailedItem(String root, String path, String code, String message) {
    }

    public record OperationResult(List<CompletedItem> completed, List<FailedItem> failed) {
    }
}
