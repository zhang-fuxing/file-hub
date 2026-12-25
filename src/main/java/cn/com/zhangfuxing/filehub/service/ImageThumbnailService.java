package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.store.ImageThumbnailMetadataStore;
import cn.com.zhangfuxing.filehub.store.ImageThumbnailMetadataStore.Metadata;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

/**
 * 图片缩略图持久化服务：与视频封面一致，缩略图文件落盘到 file-hub.thumbnail.directory/images，
 * 元数据保存在同目录的 image-metadata.db（SQLite），按原图大小/修改时间判断是否复用；
 * 原图变化时重新生成，删除原图或共享目录时清理对应缩略图与元数据，启动扫描补齐缺失缩略图并清理无效记录。
 */
@Service
public class ImageThumbnailService {

    private static final Logger log = LoggerFactory.getLogger(ImageThumbnailService.class);

    public static final Set<String> SUPPORTED_IMAGE_EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif", "bmp");

    private static final int MIN_TARGET_SIZE = 64;
    private static final int MAX_TARGET_SIZE = 1024;
    private static final int KEY_LOCK_STRIPES = 64;

    private final FileHubProperties properties;
    private final RootPathRegistry rootPathRegistry;
    private final Path thumbnailDirectory;
    private final Path imagesDirectory;
    private final Path metadataFile;
    private final Object initLock = new Object();
    private final Object[] keyLocks = new Object[KEY_LOCK_STRIPES];
    private final ReentrantReadWriteLock cleanupLock = new ReentrantReadWriteLock();
    private final ExecutorService uploadExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "image-thumbnail-upload");
        thread.setDaemon(true);
        return thread;
    });

    private volatile ImageThumbnailMetadataStore metadataStore;

    public ImageThumbnailService(FileHubProperties properties, RootPathRegistry rootPathRegistry) {
        this.properties = properties;
        this.rootPathRegistry = rootPathRegistry;
        this.thumbnailDirectory = Path.of(properties.getThumbnail().getDirectory()).toAbsolutePath().normalize();
        this.imagesDirectory = thumbnailDirectory.resolve("images");
        this.metadataFile = thumbnailDirectory.resolve("image-metadata.db");
        for (int i = 0; i < keyLocks.length; i++) {
            keyLocks[i] = new Object();
        }
    }

    public boolean isEnabled() {
        return properties.getThumbnail().isEnabled();
    }

    public boolean isScanOnStartup() {
        return properties.getThumbnail().isScanOnStartup();
    }

    public static boolean isSupportedImageFileName(String fileName) {
        if (fileName == null) {
            return false;
        }
        int index = fileName.lastIndexOf('.');
        if (index < 0 || index == fileName.length() - 1) {
            return false;
        }
        return SUPPORTED_IMAGE_EXTENSIONS.contains(fileName.substring(index + 1).toLowerCase(Locale.ROOT));
    }

    /**
     * 读取已持久化的图片缩略图；不存在、已过期（原图大小/修改时间变化）或缩略图文件丢失时重新生成并落盘。
     * 无法解码的图片会记录 FAILED 元数据并返回空，由调用方决定是否回退原图。
     */
    public Optional<ThumbnailResult> getOrGenerate(String root, String relativePath, Path imagePath, int targetSize)
            throws IOException {
        BasicFileAttributes attributes = readImageAttributes(imagePath);
        long sourceSize = attributes.size();
        long sourceMtime = attributes.lastModifiedTime().toMillis();
        int normalizedTarget = Math.max(MIN_TARGET_SIZE, Math.min(targetSize, MAX_TARGET_SIZE));
        ImageThumbnailMetadataStore store = storeOrInitialize();

        cleanupLock.readLock().lock();
        try {
            synchronized (lockFor(root, relativePath)) {
                EnsureResult result = ensureMetadataLocked(
                        store, root, relativePath, imagePath, sourceSize, sourceMtime);
                Metadata metadata = result.metadata();
                if (!metadata.ready()) {
                    return Optional.empty();
                }
                Path thumbnailFile = resolveThumbnailFile(metadata.thumbnailFile());
                if (thumbnailFile == null || !Files.isRegularFile(thumbnailFile)) {
                    return Optional.empty();
                }
                byte[] storedBytes = Files.readAllBytes(thumbnailFile);
                byte[] scaled = scaleForRequest(storedBytes, metadata.width(), metadata.height(), normalizedTarget);
                return Optional.of(new ThumbnailResult(scaled, metadata.generatedAt()));
            }
        } finally {
            cleanupLock.readLock().unlock();
        }
    }

    /**
     * 图片上传完成后在后台队列中自动生成并持久化缩略图，不阻塞上传完成响应。
     * 非支持图片格式直接忽略；解码失败只记录日志与 FAILED 元数据，不影响上传结果。
     */
    public void generateForUpload(String root, String relativePath, Path imagePath) {
        if (!isEnabled() || root == null || relativePath == null || imagePath == null) {
            return;
        }
        Path fileName = imagePath.getFileName();
        if (fileName == null || !isSupportedImageFileName(fileName.toString())) {
            return;
        }
        try {
            uploadExecutor.execute(() -> generateForUploadTask(root, relativePath, imagePath));
        } catch (RejectedExecutionException e) {
            log.debug("图片缩略图生成队列已关闭，跳过上传后生成: root={}, path={}", root, relativePath);
        }
    }

    private void generateForUploadTask(String root, String relativePath, Path imagePath) {
        long start = System.currentTimeMillis();
        try {
            BasicFileAttributes attrs = Files.readAttributes(imagePath, BasicFileAttributes.class);
            ImageThumbnailMetadataStore store = storeOrInitialize();
            EnsureResult result;
            cleanupLock.readLock().lock();
            try {
                synchronized (lockFor(root, relativePath)) {
                    result = ensureMetadataLocked(store, root, relativePath, imagePath,
                            attrs.size(), attrs.lastModifiedTime().toMillis());
                }
            } finally {
                cleanupLock.readLock().unlock();
            }
            long duration = System.currentTimeMillis() - start;
            if (result.metadata().ready()) {
                log.info("上传图片缩略图生成成功: root={}, path={}, size={}x{}, 耗时={}ms",
                        root, relativePath, result.metadata().width(), result.metadata().height(), duration);
            } else {
                log.warn("上传图片缩略图生成失败: root={}, path={}, 耗时={}ms", root, relativePath, duration);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("上传图片缩略图任务异常: root={}, path={}, reason={}", root, relativePath, e.getMessage());
        }
    }

    /**
     * 删除单张图片对应的缩略图元数据与缩略图文件；原图由管理接口删除时调用。
     */
    public void deleteMetadata(String root, String relativePath) {
        ImageThumbnailMetadataStore store = metadataStore;
        if (!isEnabled() || store == null || root == null || relativePath == null) {
            return;
        }
        cleanupLock.writeLock().lock();
        try {
            synchronized (lockFor(root, relativePath)) {
                Optional<Metadata> removed = store.delete(root, relativePath);
                removed.ifPresent(row -> deleteThumbnailQuietly(row.thumbnailFile()));
            }
        } catch (RuntimeException e) {
            log.warn("清理图片缩略图元数据失败: root={}, path={}, reason={}", root, relativePath, e.getMessage());
        } finally {
            cleanupLock.writeLock().unlock();
        }
    }

    /**
     * 清理某个共享目录下全部图片缩略图元数据与缩略图文件；动态共享目录修改或删除时调用。
     */
    public int deleteByRoot(String root) {
        ImageThumbnailMetadataStore store = metadataStore;
        if (!isEnabled() || store == null || root == null) {
            return 0;
        }
        cleanupLock.writeLock().lock();
        try {
            List<Metadata> removed = store.deleteByRoot(root);
            removed.forEach(row -> deleteThumbnailQuietly(row.thumbnailFile()));
            return removed.size();
        } catch (RuntimeException e) {
            log.warn("按共享目录清理图片缩略图元数据失败: root={}, reason={}", root, e.getMessage());
            return 0;
        } finally {
            cleanupLock.writeLock().unlock();
        }
    }

    /**
     * 扫描所有共享目录：为缺失或过期的图片生成缩略图，清理已删除图片的无效元数据与孤立缩略图文件。
     * 由启动后台线程调用，也可在测试或管理操作中直接调用；单线程执行，遇到中断会尽快停止。
     */
    public ScanSummary scanAndClean() {
        long start = System.currentTimeMillis();
        if (!isEnabled()) {
            log.info("缩略图功能已关闭，跳过图片缩略图启动扫描");
            return new ScanSummary(0, 0, 0, 0, 0, 0);
        }
        ImageThumbnailMetadataStore store = storeOrInitialize();
        int scannedImages = 0;
        int generated = 0;
        int failed = 0;
        int cleanedMetadata = 0;
        int cleanedOrphanFiles = 0;
        boolean interrupted = false;

        Map<String, Path> roots = snapshotRoots();
        Set<String> seenKeys = new HashSet<>();
        for (Map.Entry<String, Path> rootEntry : roots.entrySet()) {
            if (interrupted || Thread.currentThread().isInterrupted()) {
                interrupted = true;
                break;
            }
            String rootName = rootEntry.getKey();
            Path rootPath = rootEntry.getValue();
            if (!Files.isDirectory(rootPath)) {
                log.debug("图片缩略图扫描跳过不存在的共享目录: root={}, path={}", rootName, rootPath);
                continue;
            }
            List<Path> imageFiles = collectImageFiles(rootName, rootPath);
            for (Path imagePath : imageFiles) {
                if (Thread.currentThread().isInterrupted()) {
                    interrupted = true;
                    break;
                }
                String relativePath = rootPathRegistry.relativePath(rootPath, imagePath);
                seenKeys.add(key(rootName, relativePath));
                scannedImages++;
                try {
                    BasicFileAttributes attrs = Files.readAttributes(imagePath, BasicFileAttributes.class);
                    EnsureResult result;
                    cleanupLock.readLock().lock();
                    try {
                        synchronized (lockFor(rootName, relativePath)) {
                            result = ensureMetadataLocked(
                                    store, rootName, relativePath, imagePath, attrs.size(),
                                    attrs.lastModifiedTime().toMillis());
                        }
                    } finally {
                        cleanupLock.readLock().unlock();
                    }
                    if (result.generated()) {
                        if (result.metadata().ready()) {
                            generated++;
                        } else {
                            failed++;
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    failed++;
                    log.warn("扫描图片缩略图失败，已跳过: root={}, path={}, reason={}",
                            rootName, relativePath, e.getMessage());
                }
            }
        }

        if (!interrupted) {
            // 先在无清理锁时校验源文件，避免与 RootPathRegistry 写锁形成锁顺序反转
            List<Metadata> invalidRows = new ArrayList<>();
            for (Metadata row : store.findAll()) {
                if (seenKeys.contains(key(row.root(), row.relPath()))) {
                    continue;
                }
                // 扫描期间可能新建了文件，确认源图片仍存在时保留，等请求时按需刷新
                if (isCurrentImageFile(row.root(), row.relPath())) {
                    continue;
                }
                invalidRows.add(row);
            }
            cleanupLock.writeLock().lock();
            try {
                for (Metadata row : invalidRows) {
                    Optional<Metadata> removed = store.delete(row.root(), row.relPath());
                    if (removed.isPresent()) {
                        deleteThumbnailQuietly(removed.get().thumbnailFile());
                        cleanedMetadata++;
                    }
                }
                cleanedOrphanFiles = deleteOrphanThumbnailFiles(store);
            } finally {
                cleanupLock.writeLock().unlock();
            }
        }

        long durationMillis = System.currentTimeMillis() - start;
        ScanSummary summary = new ScanSummary(scannedImages, generated, failed, cleanedMetadata,
                cleanedOrphanFiles, durationMillis);
        log.info("图片缩略图扫描{}: 图片={}, 新生成={}, 失败={}, 清理无效元数据={}, 清理孤立缩略图文件={}, 耗时={}ms",
                interrupted ? "被中断" : "完成", scannedImages, generated, failed, cleanedMetadata,
                cleanedOrphanFiles, durationMillis);
        return summary;
    }

    @PreDestroy
    public void close() {
        uploadExecutor.shutdownNow();
        try {
            uploadExecutor.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        synchronized (initLock) {
            if (metadataStore != null) {
                metadataStore.close();
                metadataStore = null;
            }
        }
    }

    private ImageThumbnailMetadataStore storeOrInitialize() {
        ImageThumbnailMetadataStore current = metadataStore;
        if (current != null) {
            return current;
        }
        synchronized (initLock) {
            if (metadataStore == null) {
                try {
                    Files.createDirectories(imagesDirectory);
                } catch (IOException e) {
                    throw new IllegalStateException("无法创建图片缩略图目录: " + imagesDirectory, e);
                }
                metadataStore = new ImageThumbnailMetadataStore(metadataFile);
                log.info("图片缩略图持久化目录初始化完成: directory={}", thumbnailDirectory);
            }
            return metadataStore;
        }
    }

    private BasicFileAttributes readImageAttributes(Path imagePath) throws IOException {
        try {
            return Files.readAttributes(imagePath, BasicFileAttributes.class);
        } catch (NoSuchFileException e) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
    }

    private EnsureResult ensureMetadataLocked(ImageThumbnailMetadataStore store,
                                              String root,
                                              String relativePath,
                                              Path imagePath,
                                              long sourceSize,
                                              long sourceMtime) throws IOException {
        Optional<Metadata> existingOpt = store.find(root, relativePath);
        if (existingOpt.isPresent()) {
            Metadata existing = existingOpt.get();
            if (existing.matchesSource(sourceSize, sourceMtime)) {
                if (!existing.ready()) {
                    return new EnsureResult(existing, false);
                }
                Path thumbnailFile = resolveThumbnailFile(existing.thumbnailFile());
                if (thumbnailFile != null && Files.isRegularFile(thumbnailFile)) {
                    return new EnsureResult(existing, false);
                }
            }
        }
        return generateAndStoreLocked(store, root, relativePath, imagePath,
                sourceSize, sourceMtime, existingOpt);
    }

    private EnsureResult generateAndStoreLocked(ImageThumbnailMetadataStore store,
                                                String root,
                                                String relativePath,
                                                Path imagePath,
                                                long sourceSize,
                                                long sourceMtime,
                                                Optional<Metadata> existingOpt) throws IOException {
        String thumbnailName = thumbnailFileName(root, relativePath);
        Path thumbnailFile = imagesDirectory.resolve(thumbnailName);
        EncodedImage encoded = encodeImageFile(imagePath, configuredSize());
        if (encoded == null) {
            deleteExistingThumbnails(existingOpt, thumbnailName);
            deleteThumbnailQuietly(thumbnailName);
            Metadata failedRow = new Metadata(root, relativePath, sourceSize, sourceMtime,
                    null, 0, 0, ImageThumbnailMetadataStore.STATUS_FAILED, nextGeneratedAt(existingOpt));
            store.upsert(failedRow);
            return new EnsureResult(failedRow, true);
        }
        try {
            Files.createDirectories(imagesDirectory);
            writeAtomically(thumbnailFile, encoded.bytes());
            Metadata ready = new Metadata(root, relativePath, sourceSize, sourceMtime,
                    thumbnailName, encoded.width(), encoded.height(),
                    ImageThumbnailMetadataStore.STATUS_READY, nextGeneratedAt(existingOpt));
            store.upsert(ready);
            deleteExistingThumbnails(existingOpt, thumbnailName);
            return new EnsureResult(ready, true);
        } catch (IOException | RuntimeException e) {
            deleteThumbnailQuietly(thumbnailName);
            throw e;
        }
    }

    private EncodedImage encodeImageFile(Path imagePath, int targetSize) {
        try {
            BufferedImage source = ImageIO.read(imagePath.toFile());
            if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
                return null;
            }
            return encodeScaledJpeg(source, targetSize);
        } catch (Exception e) {
            return null;
        }
    }

    private EncodedImage encodeScaledJpeg(BufferedImage source, int targetSize) throws IOException {
        double scale = Math.min(1.0, (double) targetSize / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage thumbnail = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = thumbnail.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(thumbnail, "jpg", output)) {
            return null;
        }
        return new EncodedImage(output.toByteArray(), width, height);
    }

    private byte[] scaleForRequest(byte[] storedBytes, int storedWidth, int storedHeight, int targetSize) {
        int maxDimension = Math.max(storedWidth, storedHeight);
        if (targetSize >= maxDimension || maxDimension <= 0) {
            return storedBytes;
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(storedBytes));
            if (image == null) {
                return storedBytes;
            }
            EncodedImage scaled = encodeScaledJpeg(image, targetSize);
            return scaled == null ? storedBytes : scaled.bytes();
        } catch (IOException e) {
            return storedBytes;
        }
    }

    private static long nextGeneratedAt(Optional<Metadata> existingOpt) {
        long now = System.currentTimeMillis();
        return existingOpt.map(Metadata::generatedAt)
                .map(previous -> Math.max(now, previous + 1))
                .orElse(now);
    }

    private void deleteExistingThumbnails(Optional<Metadata> existingOpt, String currentThumbnailName) {
        existingOpt.ifPresent(existing -> {
            if (existing.thumbnailFile() != null && !existing.thumbnailFile().equals(currentThumbnailName)) {
                deleteThumbnailQuietly(existing.thumbnailFile());
            }
        });
    }

    private int configuredSize() {
        return Math.max(64, Math.min(properties.getThumbnail().getSize(), 1024));
    }

    private Map<String, Path> snapshotRoots() {
        return rootPathRegistry.withReadLock(() -> {
            Map<String, Path> result = new LinkedHashMap<>();
            for (String name : rootPathRegistry.rootNames()) {
                try {
                    result.put(name, rootPathRegistry.rootPath(name));
                } catch (RuntimeException e) {
                    log.warn("读取共享目录失败，已跳过图片缩略图扫描: root={}, reason={}", name, e.getMessage());
                }
            }
            return result;
        });
    }

    private List<Path> collectImageFiles(String rootName, Path rootPath) {
        List<Path> imageFiles = new ArrayList<>();
        try {
            Files.walkFileTree(rootPath, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (dir.equals(rootPath)) {
                        return FileVisitResult.CONTINUE;
                    }
                    if (RootPathRegistry.INTERNAL_DIR_NAME.equals(dir.getFileName().toString())) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && !attrs.isSymbolicLink()
                            && file.startsWith(rootPath)
                            && isSupportedImageFileName(file.getFileName().toString())) {
                        imageFiles.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    log.debug("扫描目录条目失败，已跳过: root={}, file={}, reason={}",
                            rootName, file, exc.getMessage());
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.warn("扫描共享目录失败，已跳过: root={}, path={}, reason={}", rootName, rootPath, e.getMessage());
        }
        return imageFiles;
    }

    private boolean isCurrentImageFile(String root, String relativePath) {
        try {
            RootPathRegistry.ResolvedFile resolved = rootPathRegistry.resolve(root, relativePath);
            return isSupportedImageFileName(resolved.fileName());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private int deleteOrphanThumbnailFiles(ImageThumbnailMetadataStore store) {
        if (!Files.isDirectory(imagesDirectory)) {
            return 0;
        }
        Set<String> referenced = store.findAll().stream()
                .map(Metadata::thumbnailFile)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        int deleted = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(imagesDirectory)) {
            for (Path file : stream) {
                String name = file.getFileName().toString();
                if (!Files.isRegularFile(file) || referenced.contains(name)) {
                    continue;
                }
                try {
                    if (Files.deleteIfExists(file)) {
                        deleted++;
                    }
                } catch (IOException e) {
                    log.warn("清理孤立图片缩略图文件失败: file={}, reason={}", file, e.getMessage());
                }
            }
        } catch (IOException e) {
            log.warn("列举图片缩略图目录失败: dir={}, reason={}", imagesDirectory, e.getMessage());
        }
        return deleted;
    }

    private void writeAtomically(Path target, byte[] bytes) throws IOException {
        Path temp = Files.createTempFile(imagesDirectory, "thumb-", ".tmp");
        try {
            Files.write(temp, bytes);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private void deleteThumbnailQuietly(String thumbnailName) {
        Path file = resolveThumbnailFile(thumbnailName);
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("删除图片缩略图文件失败: file={}, reason={}", file, e.getMessage());
        }
    }

    private Path resolveThumbnailFile(String thumbnailName) {
        if (thumbnailName == null || thumbnailName.isBlank()) {
            return null;
        }
        Path candidate = imagesDirectory.resolve(thumbnailName).normalize();
        return candidate.startsWith(imagesDirectory) ? candidate : null;
    }

    private Object lockFor(String root, String relativePath) {
        int hash = Objects.hash(root, relativePath);
        return keyLocks[(hash & 0x7fffffff) % keyLocks.length];
    }

    private static String key(String root, String relativePath) {
        return root + "\u0000" + relativePath;
    }

    private static String thumbnailFileName(String root, String relativePath) {
        return sha256Hex(key(root, relativePath)) + ".jpg";
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private record EnsureResult(Metadata metadata, boolean generated) {
    }

    private record EncodedImage(byte[] bytes, int width, int height) {
    }

    public record ThumbnailResult(byte[] bytes, long generatedAt) {
    }

    public record ScanSummary(int scannedImages,
                              int generated,
                              int failed,
                              int cleanedMetadata,
                              int cleanedOrphanFiles,
                              long durationMillis) {
    }
}