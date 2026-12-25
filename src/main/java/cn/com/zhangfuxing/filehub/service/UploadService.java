package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.ConflictException;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.exception.PayloadTooLargeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.StringJoiner;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;

/**
 * 分片断点上传：每个上传会话在目标共享目录的 .file-hub/uploads/{uploadId} 下保存
 * meta.properties 和按偏移写入的 data.part，全部分片完成后原子移动到最终目标路径。
 */
@Service
public class UploadService {

    private static final Logger log = LoggerFactory.getLogger(UploadService.class);
    private static final Pattern UPLOAD_ID_PATTERN = Pattern.compile("[0-9a-f]{32}");
    private static final String UPLOADS_DIR = "uploads";
    private static final String META_FILE = "meta.properties";
    private static final String DATA_FILE = "data.part";
    private static final int COPY_BUFFER_SIZE = 64 * 1024;
    private static final long MIN_FREE_SPACE_MARGIN = 16L * 1024 * 1024;

    private final FileHubProperties properties;
    private final RootPathRegistry rootPathRegistry;
    private final Clock clock;
    private final VideoThumbnailService videoThumbnailService;
    private final ImageThumbnailService imageThumbnailService;
    private final ConcurrentHashMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();

    public UploadService(FileHubProperties properties, RootPathRegistry rootPathRegistry, Clock clock,
                         VideoThumbnailService videoThumbnailService,
                         ImageThumbnailService imageThumbnailService) {
        this.properties = properties;
        this.rootPathRegistry = rootPathRegistry;
        this.clock = clock;
        this.videoThumbnailService = videoThumbnailService;
        this.imageThumbnailService = imageThumbnailService;
    }

    public UploadSessionInfo init(String root, String targetPath, String fileName, Long size, Boolean overwrite) {
        if (!properties.getUpload().isEnabled()) {
            throw new InvalidDownloadRequestException("上传功能未启用");
        }
        return rootPathRegistry.withReadLock(
                () -> initLocked(root, targetPath, fileName, size, overwrite));
    }

    private UploadSessionInfo initLocked(String root, String targetPath, String fileName, Long size, Boolean overwrite) {
        if (root == null || root.isBlank()) {
            throw new InvalidDownloadRequestException("root 不能为空");
        }
        String rootName = root.trim();
        Path rootPath = rootPathRegistry.rootPath(rootName);
        if (size == null || size < 0) {
            throw new InvalidDownloadRequestException("size 不能为空且不能为负数");
        }
        long maxFileSize = properties.getUpload().getMaxFileSize().toBytes();
        if (size > maxFileSize) {
            throw new PayloadTooLargeException("文件大小超过上限 " + maxFileSize + " 字节");
        }
        String normalizedFileName = validateFileName(fileName);
        boolean overwriteFlag = Boolean.TRUE.equals(overwrite);

        Path targetDir = rootPathRegistry.resolveOrCreateDirectory(rootName, targetPath);
        Path target = targetDir.resolve(normalizedFileName).normalize();
        if (!target.startsWith(rootPath)) {
            throw new InvalidDownloadRequestException("目标路径超出共享目录范围");
        }
        if (Files.exists(target)) {
            if (!overwriteFlag) {
                throw new ConflictException("目标文件已存在: " + rootPathRegistry.relativePath(rootPath, target));
            }
            if (Files.isDirectory(target)) {
                throw new ConflictException("目标路径是目录: " + rootPathRegistry.relativePath(rootPath, target));
            }
        }

        int chunkSize = Math.toIntExact(properties.getUpload().getChunkSize().toBytes());
        long totalPartsLong = size == 0 ? 0 : (size / chunkSize) + (size % chunkSize == 0 ? 0 : 1);
        if (totalPartsLong > 100_000L) {
            throw new PayloadTooLargeException("分片数量过多，请增大 file-hub.upload.chunk-size");
        }
        int totalParts = (int) totalPartsLong;

        checkUsableSpace(targetDir, size);

        String uploadId = UUID.randomUUID().toString().replace("-", "");
        Path sessionDir = uploadsRoot(rootPath).resolve(uploadId);
        try {
            Files.createDirectories(sessionDir);
            Files.createFile(sessionDir.resolve(DATA_FILE));
            SessionState state = new SessionState();
            state.uploadId = uploadId;
            state.root = rootName;
            state.targetPath = rootPathRegistry.relativePath(rootPath, targetDir);
            state.fileName = normalizedFileName;
            state.totalSize = size;
            state.chunkSize = chunkSize;
            state.totalParts = totalParts;
            state.overwrite = overwriteFlag;
            state.createdAt = clock.millis();
            state.updatedAt = state.createdAt;
            state.completedParts = new LinkedHashSet<>();
            saveSession(sessionDir, state);
            return toInfo(state);
        } catch (IOException e) {
            deleteQuietly(sessionDir);
            throw new IllegalStateException("创建上传会话失败: " + e.getMessage(), e);
        }
    }

    public UploadSessionInfo getSession(String uploadId) {
        return rootPathRegistry.withReadLock(() -> toInfo(findSession(uploadId).state()));
    }

    public UploadPartResult writePart(String uploadId, int partNumber, InputStream inputStream) {
        return rootPathRegistry.withReadLock(() -> writePartLocked(uploadId, partNumber, inputStream));
    }

    private UploadPartResult writePartLocked(String uploadId, int partNumber, InputStream inputStream) {
        ReentrantLock lock = lockFor(uploadId);
        lock.lock();
        try {
            SessionLocation location = findSession(uploadId);
            SessionState state = location.state();
            ensureNotExpired(state);
            if (partNumber < 0 || partNumber >= state.totalParts) {
                throw new InvalidDownloadRequestException("partNumber 超出范围: " + partNumber);
            }
            if (state.completedParts.contains(partNumber)) {
                return new UploadPartResult(uploadId, partNumber, state.completedParts.size(), state.totalParts);
            }
            long offset = (long) partNumber * state.chunkSize;
            long expected = Math.min(state.chunkSize, state.totalSize - offset);
            Path dataFile = location.sessionDir().resolve(DATA_FILE);
            byte[] buffer = new byte[(int) Math.min(COPY_BUFFER_SIZE, expected)];
            long written = 0L;
            try (FileChannel channel = FileChannel.open(dataFile, StandardOpenOption.WRITE)) {
                while (written < expected) {
                    int toRead = (int) Math.min(buffer.length, expected - written);
                    int read = inputStream.read(buffer, 0, toRead);
                    if (read < 0) {
                        break;
                    }
                    if (read == 0) {
                        continue;
                    }
                    ByteBuffer byteBuffer = ByteBuffer.wrap(buffer, 0, read);
                    long position = offset + written;
                    while (byteBuffer.hasRemaining()) {
                        position += channel.write(byteBuffer, position);
                    }
                    written += read;
                }
                if (written != expected) {
                    throw new InvalidDownloadRequestException(
                            "分片大小不正确，期望 " + expected + " 字节，实际 " + written + " 字节");
                }
                if (inputStream.read() != -1) {
                    throw new InvalidDownloadRequestException("分片大小超过期望值 " + expected + " 字节");
                }
            } catch (IOException e) {
                throw new IllegalStateException("写入分片失败: " + e.getMessage(), e);
            }
            state.completedParts.add(partNumber);
            state.updatedAt = clock.millis();
            saveSession(location.sessionDir(), state);
            return new UploadPartResult(uploadId, partNumber, state.completedParts.size(), state.totalParts);
        } finally {
            lock.unlock();
        }
    }

    public UploadedFileInfo complete(String uploadId) {
        return rootPathRegistry.withReadLock(() -> completeLocked(uploadId));
    }

    private UploadedFileInfo completeLocked(String uploadId) {
        ReentrantLock lock = lockFor(uploadId);
        lock.lock();
        try {
            SessionLocation location = findSession(uploadId);
            SessionState state = location.state();
            ensureNotExpired(state);
            if (state.completedParts.size() != state.totalParts) {
                int missing = state.totalParts - state.completedParts.size();
                throw new ConflictException("仍有 " + missing + " 个分片未上传");
            }
            Path rootPath = rootPathRegistry.rootPath(state.root);
            Path targetDir = rootPathRegistry.resolveOrCreateDirectory(state.root, state.targetPath);
            Path target = targetDir.resolve(state.fileName).normalize();
            if (!target.startsWith(rootPath)) {
                throw new InvalidDownloadRequestException("目标路径超出共享目录范围");
            }
            if (Files.exists(target)) {
                if (!state.overwrite) {
                    throw new ConflictException("目标文件已存在: " + rootPathRegistry.relativePath(rootPath, target));
                }
                if (Files.isDirectory(target)) {
                    throw new ConflictException("目标路径是目录: " + rootPathRegistry.relativePath(rootPath, target));
                }
            }
            Path dataFile = location.sessionDir().resolve(DATA_FILE);
            if (!Files.isRegularFile(dataFile)) {
                throw new IllegalStateException("上传临时文件不存在，请取消后重新上传");
            }
            try {
                if (Files.size(dataFile) != state.totalSize) {
                    throw new ConflictException("临时文件大小与声明不一致，请取消后重新上传");
                }
                try (FileChannel channel = FileChannel.open(dataFile, StandardOpenOption.WRITE)) {
                    channel.force(true);
                }
            } catch (IOException e) {
                throw new IllegalStateException("校验上传临时文件失败: " + e.getMessage(), e);
            }
            try {
                moveCompletedFile(dataFile, target, state.overwrite);
            } catch (IOException e) {
                throw new IllegalStateException("移动上传文件到目标路径失败: " + e.getMessage(), e);
            }
            deleteQuietly(location.sessionDir());
            locks.remove(uploadId, lock);
            Instant lastModified = Files.getLastModifiedTime(target).toInstant();
            String relativePath = rootPathRegistry.relativePath(rootPath, target);
            // 视频/图片完成上传后由后台队列自动生成并持久化封面或缩略图，不阻塞 complete 响应
            videoThumbnailService.generateForUpload(state.root, relativePath, target);
            imageThumbnailService.generateForUpload(state.root, relativePath, target);
            return new UploadedFileInfo(state.root, relativePath,
                    state.fileName, state.totalSize, lastModified);
        } catch (IOException e) {
            throw new IllegalStateException("读取上传文件信息失败: " + e.getMessage(), e);
        } finally {
            lock.unlock();
        }
    }

    public void cancel(String uploadId) {
        rootPathRegistry.withReadLock(() -> {
            cancelLocked(uploadId);
            return null;
        });
    }

    private void cancelLocked(String uploadId) {
        ReentrantLock lock = lockFor(uploadId);
        lock.lock();
        try {
            SessionLocation location = findSession(uploadId);
            deleteQuietly(location.sessionDir());
            locks.remove(uploadId, lock);
        } finally {
            lock.unlock();
        }
    }

    public int cleanupExpired() {
        return rootPathRegistry.withReadLock(this::cleanupExpiredLocked);
    }

    private int cleanupExpiredLocked() {
        int removed = 0;
        Instant now = clock.instant();
        Duration ttl = properties.getUpload().getSessionTtl();
        for (Path rootPath : rootPathRegistry.rootPaths()) {
            Path uploadsDir = uploadsRoot(rootPath);
            if (!Files.isDirectory(uploadsDir)) {
                continue;
            }
            List<Path> sessionDirs = new ArrayList<>();
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(uploadsDir)) {
                for (Path child : stream) {
                    if (Files.isDirectory(child)) {
                        sessionDirs.add(child);
                    }
                }
            } catch (IOException e) {
                log.warn("扫描过期上传会话失败: {}", uploadsDir, e);
                continue;
            }
            for (Path sessionDir : sessionDirs) {
                String uploadId = sessionDir.getFileName().toString();
                if (!UPLOAD_ID_PATTERN.matcher(uploadId).matches()) {
                    continue;
                }
                ReentrantLock lock = lockFor(uploadId);
                lock.lock();
                try {
                    if (!Files.isDirectory(sessionDir)) {
                        continue;
                    }
                    SessionState state;
                    try {
                        state = loadSession(sessionDir);
                    } catch (DownloadLinkNotFoundException e) {
                        // 元数据缺失或损坏，按最后修改时间兜底清理
                        try {
                            Instant lastModified = Files.getLastModifiedTime(sessionDir).toInstant();
                            if (lastModified.plus(ttl).isBefore(now)) {
                                deleteQuietly(sessionDir);
                                removed++;
                            }
                        } catch (IOException ignored) {
                            // ignore
                        }
                        continue;
                    }
                    if (Instant.ofEpochMilli(state.updatedAt).plus(ttl).isBefore(now)) {
                        deleteQuietly(sessionDir);
                        locks.remove(uploadId, lock);
                        removed++;
                    }
                } finally {
                    lock.unlock();
                }
            }
        }
        return removed;
    }

    /**
     * 清理某个已下线共享目录中未完成的上传临时文件（.file-hub/uploads 下的会话目录）。
     * 只清理服务内部上传目录，不删除共享目录中的任何业务文件。
     * 调用方（动态目录修改/删除）必须已持有 RootPathRegistry 写锁，避免与正在写入的分片并发。
     */
    public DiscardResult discardSessionsForRoot(Path rootPath) {
        if (rootPath == null) {
            return new DiscardResult(0, List.of());
        }
        Path uploadsDir = uploadsRoot(rootPath);
        if (!Files.isDirectory(uploadsDir, LinkOption.NOFOLLOW_LINKS)) {
            return new DiscardResult(0, List.of());
        }
        List<String> warnings = new ArrayList<>();
        List<Path> children = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(uploadsDir)) {
            for (Path child : stream) {
                children.add(child);
            }
        } catch (IOException e) {
            warnings.add("扫描上传临时目录失败: " + uploadsDir + " - " + e.getMessage());
            return new DiscardResult(0, List.copyOf(warnings));
        }

        int removed = 0;
        for (Path child : children) {
            String name = child.getFileName().toString();
            boolean sessionDir = Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)
                    && UPLOAD_ID_PATTERN.matcher(name).matches();
            if (deleteRecursively(child, warnings) && sessionDir) {
                removed++;
            }
        }
        if (warnings.isEmpty()) {
            try {
                Files.deleteIfExists(uploadsDir);
            } catch (IOException e) {
                warnings.add("删除上传临时目录失败: " + uploadsDir + " - " + e.getMessage());
            }
        }
        if (warnings.isEmpty()) {
            Path internalDir = rootPath.resolve(RootPathRegistry.INTERNAL_DIR_NAME);
            try {
                if (Files.isDirectory(internalDir, LinkOption.NOFOLLOW_LINKS)) {
                    Files.deleteIfExists(internalDir);
                }
            } catch (IOException ignored) {
                // 内部目录仍有其它文件时保留
            }
        }
        return new DiscardResult(removed, List.copyOf(warnings));
    }

    private static boolean deleteRecursively(Path path, List<String> warnings) {
        try {
            Files.walkFileTree(path, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                    if (exc != null) {
                        throw exc;
                    }
                    Files.deleteIfExists(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
            return true;
        } catch (IOException e) {
            warnings.add("删除上传临时文件失败: " + path + " - " + e.getMessage());
            return false;
        }
    }

    private void moveCompletedFile(Path dataFile, Path target, boolean overwrite) throws IOException {
        if (overwrite) {
            try {
                Files.move(dataFile, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(dataFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } else {
            try {
                Files.move(dataFile, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(dataFile, target);
            }
        }
    }

    private void checkUsableSpace(Path targetDir, long size) {
        try {
            long usable = Files.getFileStore(targetDir).getUsableSpace();
            if (usable > 0 && usable < size + MIN_FREE_SPACE_MARGIN) {
                throw new InvalidDownloadRequestException("共享目录可用空间不足，需要约 " + (size + MIN_FREE_SPACE_MARGIN) + " 字节，可用 " + usable + " 字节");
            }
        } catch (IOException e) {
            log.warn("检查共享目录可用空间失败: {}", targetDir, e);
        }
    }

    private SessionLocation findSession(String uploadId) {
        validateUploadId(uploadId);
        for (Path rootPath : rootPathRegistry.rootPaths()) {
            Path sessionDir = uploadsRoot(rootPath).resolve(uploadId);
            if (Files.isRegularFile(sessionDir.resolve(META_FILE))) {
                SessionState state = loadSession(sessionDir);
                return new SessionLocation(rootPath, sessionDir, state);
            }
        }
        throw new DownloadLinkNotFoundException("上传会话不存在或已过期");
    }

    private void ensureNotExpired(SessionState state) {
        Duration ttl = properties.getUpload().getSessionTtl();
        if (Instant.ofEpochMilli(state.updatedAt).plus(ttl).isBefore(clock.instant())) {
            throw new DownloadLinkNotFoundException("上传会话已过期，请重新创建上传任务");
        }
    }

    private Path uploadsRoot(Path rootPath) {
        return rootPath.resolve(RootPathRegistry.INTERNAL_DIR_NAME).resolve(UPLOADS_DIR);
    }

    private ReentrantLock lockFor(String uploadId) {
        validateUploadId(uploadId);
        return locks.computeIfAbsent(uploadId, ignored -> new ReentrantLock());
    }

    private static void validateUploadId(String uploadId) {
        if (uploadId == null || !UPLOAD_ID_PATTERN.matcher(uploadId).matches()) {
            throw new DownloadLinkNotFoundException("上传会话不存在或已过期");
        }
    }

    private static String validateFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new InvalidDownloadRequestException("fileName 不能为空");
        }
        String candidate = fileName.trim();
        if (".".equals(candidate) || "..".equals(candidate)) {
            throw new InvalidDownloadRequestException("fileName 非法");
        }
        if (candidate.indexOf('/') >= 0 || candidate.indexOf('\\') >= 0 || candidate.indexOf('\0') >= 0) {
            throw new InvalidDownloadRequestException("fileName 不能包含路径分隔符");
        }
        if (candidate.length() > 255) {
            throw new InvalidDownloadRequestException("fileName 长度不能超过 255");
        }
        return candidate;
    }

    private UploadSessionInfo toInfo(SessionState state) {
        List<Integer> uploadedParts = new ArrayList<>(state.completedParts);
        Collections.sort(uploadedParts);
        Instant updatedAt = Instant.ofEpochMilli(state.updatedAt);
        Instant expireAt = updatedAt.plus(properties.getUpload().getSessionTtl());
        return new UploadSessionInfo(state.uploadId, state.root, state.targetPath, state.fileName,
                state.totalSize, state.chunkSize, state.totalParts, List.copyOf(uploadedParts),
                state.overwrite, Instant.ofEpochMilli(state.createdAt), updatedAt, expireAt);
    }

    private SessionState loadSession(Path sessionDir) {
        Properties props = new Properties();
        Path metaFile = sessionDir.resolve(META_FILE);
        try (InputStream in = Files.newInputStream(metaFile)) {
            props.load(in);
        } catch (IOException e) {
            throw new DownloadLinkNotFoundException("上传会话不存在或已过期");
        }
        try {
            SessionState state = new SessionState();
            state.uploadId = props.getProperty("uploadId");
            state.root = props.getProperty("root");
            state.targetPath = props.getProperty("targetPath", "");
            state.fileName = props.getProperty("fileName");
            state.totalSize = Long.parseLong(props.getProperty("totalSize"));
            state.chunkSize = Integer.parseInt(props.getProperty("chunkSize"));
            state.totalParts = Integer.parseInt(props.getProperty("totalParts"));
            state.overwrite = Boolean.parseBoolean(props.getProperty("overwrite", "false"));
            state.createdAt = Long.parseLong(props.getProperty("createdAt"));
            state.updatedAt = Long.parseLong(props.getProperty("updatedAt"));
            Set<Integer> parts = new LinkedHashSet<>();
            String completed = props.getProperty("completedParts", "").trim();
            if (!completed.isEmpty()) {
                for (String part : completed.split(",")) {
                    if (!part.isBlank()) {
                        parts.add(Integer.parseInt(part.trim()));
                    }
                }
            }
            state.completedParts = parts;
            if (state.uploadId == null || state.root == null || state.fileName == null) {
                throw new IllegalArgumentException("incomplete meta");
            }
            return state;
        } catch (RuntimeException e) {
            log.warn("上传会话元数据损坏: {}", metaFile);
            throw new DownloadLinkNotFoundException("上传会话不存在或已过期");
        }
    }

    private void saveSession(Path sessionDir, SessionState state) {
        Properties props = new Properties();
        props.setProperty("uploadId", state.uploadId);
        props.setProperty("root", state.root);
        props.setProperty("targetPath", state.targetPath == null ? "" : state.targetPath);
        props.setProperty("fileName", state.fileName);
        props.setProperty("totalSize", Long.toString(state.totalSize));
        props.setProperty("chunkSize", Integer.toString(state.chunkSize));
        props.setProperty("totalParts", Integer.toString(state.totalParts));
        props.setProperty("overwrite", Boolean.toString(state.overwrite));
        props.setProperty("createdAt", Long.toString(state.createdAt));
        props.setProperty("updatedAt", Long.toString(state.updatedAt));
        StringJoiner joiner = new StringJoiner(",");
        state.completedParts.stream().sorted(Comparator.naturalOrder()).forEach(part -> joiner.add(Integer.toString(part)));
        props.setProperty("completedParts", joiner.toString());
        Path metaFile = sessionDir.resolve(META_FILE);
        Path tempFile = sessionDir.resolve(META_FILE + ".tmp");
        try (OutputStream out = Files.newOutputStream(tempFile, StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
            props.store(out, "upload session");
        } catch (IOException e) {
            throw new IllegalStateException("保存上传会话失败: " + e.getMessage(), e);
        }
        try {
            try {
                Files.move(tempFile, metaFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempFile, metaFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalStateException("保存上传会话失败: " + e.getMessage(), e);
        }
    }

    private static void deleteQuietly(Path directory) {
        if (directory == null || !Files.exists(directory)) {
            return;
        }
        try (var paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // ignore
                }
            });
        } catch (IOException ignored) {
            // ignore
        }
    }

    private static final class SessionState {
        private String uploadId;
        private String root;
        private String targetPath;
        private String fileName;
        private long totalSize;
        private int chunkSize;
        private int totalParts;
        private boolean overwrite;
        private long createdAt;
        private long updatedAt;
        private Set<Integer> completedParts;
    }

    private record SessionLocation(Path rootPath, Path sessionDir, SessionState state) {
    }

    public record UploadSessionInfo(String uploadId, String root, String targetPath, String fileName,
                                    long totalSize, int chunkSize, int totalParts, List<Integer> uploadedParts,
                                    boolean overwrite, Instant createdAt, Instant updatedAt, Instant expireAt) {
    }

    public record UploadPartResult(String uploadId, int partNumber, int uploadedPartsCount, int totalParts) {
    }

    public record DiscardResult(int removedSessions, List<String> warnings) {
    }

    public record UploadedFileInfo(String root, String path, String fileName, long size, Instant lastModified) {
    }
}