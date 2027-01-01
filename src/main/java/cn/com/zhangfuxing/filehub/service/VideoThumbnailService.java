package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.store.VideoThumbnailMetadataStore;
import cn.com.zhangfuxing.filehub.store.VideoThumbnailMetadataStore.Metadata;
import jakarta.annotation.PreDestroy;
import org.jcodec.api.awt.AWTFrameGrab;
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
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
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
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.HashSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.stream.Collectors;

/**
 * 视频封面持久化服务。
 * <p>
 * 封面图片保存在 file-hub.thumbnail.directory/covers 下（文件名由 root + 相对路径的 SHA-256 计算），
 * 元数据保存在同目录 metadata.db（SQLite），记录原视频大小、修改时间、封面文件、尺寸与生成状态。
 * 相同大小与修改时间的请求直接复用磁盘封面，不再重复抽帧；视频被删除或失效时清理元数据与封面文件。
 */
@Service
public class VideoThumbnailService {

    private static final Logger log = LoggerFactory.getLogger(VideoThumbnailService.class);

    public static final Set<String> VIDEO_THUMBNAIL_EXTENSIONS = Set.of(
            "mp4", "m4v", "mov", "mkv", "webm", "3gp", "avi", "flv", "ts", "mpg", "mpeg", "wmv");

    private static final int VIDEO_THUMBNAIL_CONCURRENCY = 2;
    private static final int KEY_LOCK_STRIPES = 64;
    private static final long DEFAULT_FRAME_TIME_MS = 1000L;
    private static final long MAX_FRAME_TIME_MS = 30L * 24 * 3600 * 1000;

    static final String EXTRACTOR_FFMPEG = "ffmpeg";
    static final String EXTRACTOR_JCODEC = "jcodec";
    /** 旧版本只有 JCodec，历史元数据 extractor 为 NULL 时按 JCodec 处理，避免无意义地反复重试失败封面。 */
    private static final String LEGACY_EXTRACTOR_TAG = EXTRACTOR_JCODEC;

    private final FileHubProperties properties;
    private final RootPathRegistry rootPathRegistry;
    private final Path thumbnailDirectory;
    private final Path coversDirectory;
    private final Path metadataFile;
    private final List<String> extractorPriority;
    private final FfmpegFrameExtractor ffmpegExtractor;

    private final Object initLock = new Object();
    private final Object[] keyLocks = new Object[KEY_LOCK_STRIPES];
    private final ReentrantReadWriteLock cleanupLock = new ReentrantReadWriteLock();
    private final Semaphore extractionSemaphore = new Semaphore(VIDEO_THUMBNAIL_CONCURRENCY, true);
    private final ExecutorService uploadExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "video-thumbnail-upload");
        thread.setDaemon(true);
        return thread;
    });

    private volatile VideoThumbnailMetadataStore metadataStore;

    public VideoThumbnailService(FileHubProperties properties, RootPathRegistry rootPathRegistry) {
        this.properties = properties;
        this.rootPathRegistry = rootPathRegistry;
        this.thumbnailDirectory = Path.of(properties.getThumbnail().getDirectory()).toAbsolutePath().normalize();
        this.coversDirectory = thumbnailDirectory.resolve("covers");
        this.metadataFile = thumbnailDirectory.resolve("metadata.db");
        this.extractorPriority = resolveExtractorPriority(properties.getThumbnail());
        this.ffmpegExtractor = extractorPriority.contains(EXTRACTOR_FFMPEG)
                ? new FfmpegFrameExtractor(properties.getThumbnail().getFfmpeg().getExecutable(),
                properties.getThumbnail().getFfmpeg().getTimeout())
                : null;
        if (ffmpegExtractor != null) {
            log.info("视频封面抽帧工具已启用 ffmpeg: executable={}, priority={}, timeout={}ms",
                    ffmpegExtractor.executable(), extractorPriority, ffmpegExtractor.timeoutMillis());
        }
        for (int i = 0; i < keyLocks.length; i++) {
            keyLocks[i] = new Object();
        }
    }

    /**
     * 解析抽帧工具优先级：关闭 ffmpeg 时固定使用内置 JCodec；启用时按配置顺序调用 ffmpeg / jcodec，
     * 前一个失败会继续尝试后一个。配置了未知工具名或空列表时在启动阶段报错。
     */
    private static List<String> resolveExtractorPriority(FileHubProperties.Thumbnail thumbnail) {
        if (!thumbnail.getFfmpeg().isEnabled()) {
            return List.of(EXTRACTOR_JCODEC);
        }
        LinkedHashSet<String> ordered = new LinkedHashSet<>();
        List<String> configured = thumbnail.getFfmpeg().getPriority();
        if (configured != null) {
            for (String item : configured) {
                if (item == null) {
                    continue;
                }
                for (String part : item.split(",")) {
                    String name = part.trim().toLowerCase(Locale.ROOT);
                    if (name.isEmpty()) {
                        continue;
                    }
                    if (!EXTRACTOR_FFMPEG.equals(name) && !EXTRACTOR_JCODEC.equals(name)) {
                        throw new IllegalStateException(
                                "file-hub.thumbnail.ffmpeg.priority 仅支持 ffmpeg、jcodec，当前值: " + item);
                    }
                    ordered.add(name);
                }
            }
        }
        if (ordered.isEmpty()) {
            throw new IllegalStateException(
                    "file-hub.thumbnail.ffmpeg.enabled=true 时 priority 至少需要包含 ffmpeg 或 jcodec 之一");
        }
        return List.copyOf(ordered);
    }

    private String extractorTag() {
        return String.join("+", extractorPriority);
    }

    private static String legacyAwareExtractorTag(String storedExtractor) {
        return storedExtractor == null || storedExtractor.isBlank()
                ? LEGACY_EXTRACTOR_TAG
                : storedExtractor;
    }

    public boolean isEnabled() {
        return properties.getThumbnail().isEnabled();
    }

    public boolean isScanOnStartup() {
        return properties.getThumbnail().isScanOnStartup();
    }

    public static boolean isVideoFileName(String fileName) {
        if (fileName == null) {
            return false;
        }
        int index = fileName.lastIndexOf('.');
        if (index < 0 || index == fileName.length() - 1) {
            return false;
        }
        return VIDEO_THUMBNAIL_EXTENSIONS.contains(fileName.substring(index + 1).toLowerCase(Locale.ROOT));
    }

    /**
     * 读取已持久化的视频封面；不存在、已过期（源视频大小/修改时间变化）或封面文件丢失时重新抽帧并落盘。
     * 如果元数据带有用户指定的抽帧时间，源视频变化后会继续按该时间重抽。
     */
    public ThumbnailResult getOrGenerate(String root, String relativePath, Path videoPath, int targetSize) throws IOException {
        if (!isEnabled()) {
            throw new InvalidDownloadRequestException("视频封面功能未启用");
        }
        BasicFileAttributes attributes = readVideoAttributes(videoPath);
        long sourceSize = attributes.size();
        long sourceMtime = attributes.lastModifiedTime().toMillis();
        int normalizedTarget = Math.max(64, Math.min(targetSize, 1024));
        VideoThumbnailMetadataStore store = storeOrInitialize();

        cleanupLock.readLock().lock();
        try {
            synchronized (lockFor(root, relativePath)) {
                EnsureResult result = ensureMetadataLocked(
                        store, root, relativePath, videoPath, sourceSize, sourceMtime);
                Metadata metadata = result.metadata();
                if (!metadata.ready()) {
                    throw new InvalidDownloadRequestException(defaultExtractionFailureMessage());
                }
                Path coverFile = resolveCoverFile(metadata.thumbnailFile());
                if (coverFile == null || !Files.isRegularFile(coverFile)) {
                    throw new InvalidDownloadRequestException("视频封面文件不存在，请稍后重试");
                }
                byte[] storedBytes = Files.readAllBytes(coverFile);
                byte[] scaled = scaleForRequest(storedBytes, metadata.width(), metadata.height(), normalizedTarget);
                return new ThumbnailResult(scaled, metadata.generatedAt(),
                        metadata.frameTimeMs(), metadata.customTime());
            }
        } finally {
            cleanupLock.readLock().unlock();
        }
    }

    /**
     * 强制重新抽帧并覆盖已有封面。timeSeconds 为 null 时按系统默认时间（约 1 秒处，失败回退首帧）抽帧；
     * 指定时间时严格在该时间点抽帧，抽帧失败不会破坏已有可用封面，但会抛出 400 告知调用方。
     */
    public ThumbnailInfo refresh(String root, String relativePath, Path videoPath, Double timeSeconds) throws IOException {
        if (!isEnabled()) {
            throw new InvalidDownloadRequestException("视频封面功能未启用");
        }
        ExtractionRequest request = buildRefreshRequest(timeSeconds);
        BasicFileAttributes attributes = readVideoAttributes(videoPath);
        long sourceSize = attributes.size();
        long sourceMtime = attributes.lastModifiedTime().toMillis();
        VideoThumbnailMetadataStore store = storeOrInitialize();

        cleanupLock.readLock().lock();
        try {
            synchronized (lockFor(root, relativePath)) {
                Optional<Metadata> existingOpt = store.find(root, relativePath);
                EnsureResult result = extractAndStoreLocked(store, root, relativePath, videoPath,
                        sourceSize, sourceMtime, existingOpt, request, true);
                Metadata metadata = result.metadata();
                if (!metadata.ready()) {
                    throw new InvalidDownloadRequestException(extractionFailureMessage(request));
                }
                return toInfo(metadata);
            }
        } finally {
            cleanupLock.readLock().unlock();
        }
    }

    /**
     * 查询当前视频封面元数据；未生成或没有记录时返回 MISSING。
     */
    public ThumbnailInfo getInfo(String root, String relativePath) {
        if (!isEnabled()) {
            throw new InvalidDownloadRequestException("视频封面功能未启用");
        }
        VideoThumbnailMetadataStore store = storeOrInitialize();
        cleanupLock.readLock().lock();
        try {
            synchronized (lockFor(root, relativePath)) {
                return store.find(root, relativePath)
                        .map(VideoThumbnailService::toInfo)
                        .orElse(new ThumbnailInfo(ThumbnailInfo.STATUS_MISSING, 0, 0, null, false, 0));
            }
        } finally {
            cleanupLock.readLock().unlock();
        }
    }

    /**
     * 视频上传完成后在后台队列中自动抽帧并持久化封面，不阻塞上传完成响应。
     * 非视频文件直接忽略；抽帧失败只记录日志与 FAILED 元数据，不影响上传结果。
     */
    public void generateForUpload(String root, String relativePath, Path videoPath) {
        if (!isEnabled() || root == null || relativePath == null || videoPath == null) {
            return;
        }
        if (!isVideoFileName(videoPath.getFileName().toString())) {
            return;
        }
        try {
            uploadExecutor.execute(() -> generateForUploadTask(root, relativePath, videoPath));
        } catch (RejectedExecutionException e) {
            log.debug("视频封面生成队列已关闭，跳过上传后抽帧: root={}, path={}", root, relativePath);
        }
    }

    private void generateForUploadTask(String root, String relativePath, Path videoPath) {
        long start = System.currentTimeMillis();
        try {
            BasicFileAttributes attrs = Files.readAttributes(videoPath, BasicFileAttributes.class);
            VideoThumbnailMetadataStore store = storeOrInitialize();
            EnsureResult result;
            cleanupLock.readLock().lock();
            try {
                synchronized (lockFor(root, relativePath)) {
                    result = ensureMetadataLocked(store, root, relativePath, videoPath,
                            attrs.size(), attrs.lastModifiedTime().toMillis());
                }
            } finally {
                cleanupLock.readLock().unlock();
            }
            long duration = System.currentTimeMillis() - start;
            if (result.metadata().ready()) {
                log.info("上传视频封面生成成功: root={}, path={}, size={}x{}, 耗时={}ms",
                        root, relativePath, result.metadata().width(), result.metadata().height(), duration);
            } else {
                log.warn("上传视频无法抽帧，已记录失败元数据: root={}, path={}, 耗时={}ms",
                        root, relativePath, duration);
            }
        } catch (NoSuchFileException e) {
            log.debug("上传视频已不存在，跳过封面生成: root={}, path={}", root, relativePath);
        } catch (Throwable e) {
            log.warn("上传视频封面生成失败: root={}, path={}, reason={}", root, relativePath, e.getMessage());
        }
    }

    /**
     * 删除单个视频对应的封面元数据与封面文件；源视频由管理接口删除时调用。
     */
    public void deleteMetadata(String root, String relativePath) {
        VideoThumbnailMetadataStore store = metadataStore;
        if (!isEnabled() || store == null || root == null || relativePath == null) {
            return;
        }
        cleanupLock.writeLock().lock();
        try {
            synchronized (lockFor(root, relativePath)) {
                Optional<Metadata> removed = store.delete(root, relativePath);
                removed.ifPresent(row -> deleteCoverQuietly(row.thumbnailFile()));
            }
        } catch (RuntimeException e) {
            log.warn("清理视频封面元数据失败: root={}, path={}, reason={}", root, relativePath, e.getMessage());
        } finally {
            cleanupLock.writeLock().unlock();
        }
    }

    /**
     * 清理某个目录及其全部子路径对应的视频封面元数据与封面文件；移动或重命名目录时调用。
     * 使用一条前缀 SQL 批量清理，避免对目录内每个文件逐条查询数据库。
     */
    public void deleteMetadataTree(String root, String relativeDir) {
        VideoThumbnailMetadataStore store = metadataStore;
        if (!isEnabled() || store == null || root == null || relativeDir == null || relativeDir.isEmpty()) {
            return;
        }
        String prefix = relativeDir.endsWith("/") ? relativeDir : relativeDir + "/";
        cleanupLock.writeLock().lock();
        try {
            store.deleteByPrefix(root, prefix).forEach(row -> deleteCoverQuietly(row.thumbnailFile()));
        } catch (RuntimeException e) {
            log.warn("批量清理视频封面元数据失败: root={}, path={}, reason={}", root, relativeDir, e.getMessage());
        } finally {
            cleanupLock.writeLock().unlock();
        }
    }

    /**
     * 清理某个共享目录下全部视频封面元数据与封面文件；动态共享目录修改或删除时调用。
     */
    public int deleteByRoot(String root) {
        VideoThumbnailMetadataStore store = metadataStore;
        if (!isEnabled() || store == null || root == null) {
            return 0;
        }
        cleanupLock.writeLock().lock();
        try {
            List<Metadata> removed = store.deleteByRoot(root);
            removed.forEach(row -> deleteCoverQuietly(row.thumbnailFile()));
            return removed.size();
        } catch (RuntimeException e) {
            log.warn("按共享目录清理视频封面元数据失败: root={}, reason={}", root, e.getMessage());
            return 0;
        } finally {
            cleanupLock.writeLock().unlock();
        }
    }

    /**
     * 扫描所有共享目录：为缺失或过期的视频生成封面，清理已删除视频的无效元数据与孤立封面文件。
     * 由启动后台线程调用，也可在测试或管理操作中直接调用；单线程执行，遇到中断会尽快停止。
     */
    public ScanSummary scanAndClean() {
        long start = System.currentTimeMillis();
        if (!isEnabled()) {
            log.info("视频封面功能已关闭，跳过启动扫描");
            return new ScanSummary(0, 0, 0, 0, 0, 0);
        }
        VideoThumbnailMetadataStore store = storeOrInitialize();
        int scannedVideos = 0;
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
                log.debug("视频封面扫描跳过不存在的共享目录: root={}, path={}", rootName, rootPath);
                continue;
            }
            List<Path> videoFiles = collectVideoFiles(rootName, rootPath);
            for (Path videoPath : videoFiles) {
                if (Thread.currentThread().isInterrupted()) {
                    interrupted = true;
                    break;
                }
                String relativePath = rootPathRegistry.relativePath(rootPath, videoPath);
                seenKeys.add(key(rootName, relativePath));
                scannedVideos++;
                try {
                    BasicFileAttributes attrs = Files.readAttributes(videoPath, BasicFileAttributes.class);
                    EnsureResult result;
                    cleanupLock.readLock().lock();
                    try {
                        synchronized (lockFor(rootName, relativePath)) {
                            result = ensureMetadataLocked(
                                    store, rootName, relativePath, videoPath, attrs.size(),
                                    attrs.lastModifiedTime().toMillis());
                        }
                    } finally {
                        cleanupLock.readLock().unlock();
                    }
                    if (result.extracted()) {
                        if (result.metadata().ready()) {
                            generated++;
                        } else {
                            failed++;
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    failed++;
                    log.warn("扫描视频封面失败，已跳过: root={}, path={}, reason={}",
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
                // 扫描期间可能新建了文件，确认源视频仍存在时保留，等请求时按需刷新
                if (isCurrentVideoFile(row.root(), row.relPath())) {
                    continue;
                }
                invalidRows.add(row);
            }
            cleanupLock.writeLock().lock();
            try {
                for (Metadata row : invalidRows) {
                    Optional<Metadata> removed = store.delete(row.root(), row.relPath());
                    if (removed.isPresent()) {
                        deleteCoverQuietly(removed.get().thumbnailFile());
                        cleanedMetadata++;
                    }
                }
                cleanedOrphanFiles = deleteOrphanCoverFiles(store);
            } finally {
                cleanupLock.writeLock().unlock();
            }
        }

        long durationMillis = System.currentTimeMillis() - start;
        ScanSummary summary = new ScanSummary(scannedVideos, generated, failed, cleanedMetadata,
                cleanedOrphanFiles, durationMillis);
        log.info("视频封面扫描{}: 视频={}, 新生成={}, 失败={}, 清理无效元数据={}, 清理孤立封面文件={}, 耗时={}ms",
                interrupted ? "被中断" : "完成", scannedVideos, generated, failed, cleanedMetadata,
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

    private VideoThumbnailMetadataStore storeOrInitialize() {
        VideoThumbnailMetadataStore current = metadataStore;
        if (current != null) {
            return current;
        }
        synchronized (initLock) {
            if (metadataStore == null) {
                try {
                    Files.createDirectories(coversDirectory);
                } catch (IOException e) {
                    throw new IllegalStateException("无法创建视频封面目录: " + coversDirectory, e);
                }
                metadataStore = new VideoThumbnailMetadataStore(metadataFile);
                log.info("视频封面持久化目录初始化完成: directory={}", thumbnailDirectory);
            }
            return metadataStore;
        }
    }

    private BasicFileAttributes readVideoAttributes(Path videoPath) throws IOException {
        try {
            return Files.readAttributes(videoPath, BasicFileAttributes.class);
        } catch (NoSuchFileException e) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
    }

    private ExtractionRequest buildRefreshRequest(Double timeSeconds) {
        if (timeSeconds == null) {
            return new ExtractionRequest(null, false);
        }
        if (!Double.isFinite(timeSeconds) || timeSeconds < 0) {
            throw new InvalidDownloadRequestException("抽帧时间必须为不小于 0 的秒数");
        }
        if (timeSeconds > MAX_FRAME_TIME_MS / 1000.0) {
            throw new InvalidDownloadRequestException("抽帧时间不能超过 2592000 秒（30 天）");
        }
        long timeMs = Math.round(timeSeconds * 1000.0);
        if (timeMs > MAX_FRAME_TIME_MS) {
            throw new InvalidDownloadRequestException("抽帧时间不能超过 2592000 秒（30 天）");
        }
        return new ExtractionRequest(timeMs, true);
    }

    private String defaultExtractionFailureMessage() {
        if (ffmpegExtractor != null) {
            return "无法为该视频生成封面，请检查视频文件是否损坏或稍后重试";
        }
        return "无法为该视频生成封面，当前支持 H.264 编码的 MP4/MOV/MKV 等常见格式";
    }

    private String extractionFailureMessage(ExtractionRequest request) {
        if (request.custom() && request.timeMs() != null) {
            String suffix = ffmpegExtractor != null
                    ? ""
                    : "（当前仅支持 H.264 编码的 MP4/MOV/MKV 等常见格式）";
            return "无法在 " + formatFrameTime(request.timeMs())
                    + " 秒处抽取视频帧，请尝试其他时间点" + suffix;
        }
        return defaultExtractionFailureMessage();
    }

    private static String formatFrameTime(long timeMs) {
        return BigDecimal.valueOf(timeMs).movePointLeft(3).stripTrailingZeros().toPlainString();
    }

    private static ThumbnailInfo toInfo(Metadata metadata) {
        return new ThumbnailInfo(metadata.status(), metadata.width(), metadata.height(),
                metadata.frameTimeMs(), metadata.customTime(), metadata.generatedAt());
    }

    private EnsureResult ensureMetadataLocked(VideoThumbnailMetadataStore store,
                                              String root,
                                              String relativePath,
                                              Path videoPath,
                                              long sourceSize,
                                              long sourceMtime) throws IOException {
        Optional<Metadata> existingOpt = store.find(root, relativePath);
        if (existingOpt.isPresent()) {
            Metadata existing = existingOpt.get();
            if (existing.matchesSource(sourceSize, sourceMtime)) {
                if (!existing.ready()) {
                    if (Objects.equals(legacyAwareExtractorTag(existing.extractor()), extractorTag())) {
                        return new EnsureResult(existing, false);
                    }
                    // 抽帧方案已变化（如从仅 JCodec 切换为启用 ffmpeg），此前的失败记录重新尝试一次
                } else {
                    Path coverFile = resolveCoverFile(existing.thumbnailFile());
                    if (coverFile != null && Files.isRegularFile(coverFile)) {
                        return new EnsureResult(existing, false);
                    }
                }
            }
        }

        ExtractionRequest request = new ExtractionRequest(null, false);
        if (existingOpt.isPresent()) {
            Metadata existing = existingOpt.get();
            if (existing.customTime() && existing.frameTimeMs() != null) {
                request = new ExtractionRequest(existing.frameTimeMs(), true);
            }
        }
        return extractAndStoreLocked(store, root, relativePath, videoPath,
                sourceSize, sourceMtime, existingOpt, request, false);
    }

    private EnsureResult extractAndStoreLocked(VideoThumbnailMetadataStore store,
                                               String root,
                                               String relativePath,
                                               Path videoPath,
                                               long sourceSize,
                                               long sourceMtime,
                                               Optional<Metadata> existingOpt,
                                               ExtractionRequest request,
                                               boolean preserveExistingOnFailure) throws IOException {
        String coverName = coverFileName(root, relativePath);
        Path coverFile = coversDirectory.resolve(coverName);
        ExtractedFrame extracted = extractVideoFrameWithPermit(videoPath, request);
        EncodedImage encoded = null;
        if (extracted != null && extracted.image().getWidth() > 0 && extracted.image().getHeight() > 0) {
            encoded = encodeScaledJpeg(extracted.image(), configuredSize());
        }

        if (encoded == null) {
            if (preserveExistingOnFailure && hasUsableCover(existingOpt, sourceSize, sourceMtime)) {
                throw new InvalidDownloadRequestException(extractionFailureMessage(request));
            }
            deleteExistingCovers(existingOpt, coverName);
            deleteCoverQuietly(coverName);
            Metadata failedRow = new Metadata(root, relativePath, sourceSize, sourceMtime,
                    null, 0, 0, VideoThumbnailMetadataStore.STATUS_FAILED, nextGeneratedAt(existingOpt),
                    request.custom() ? request.timeMs() : null, request.custom(), extractorTag());
            store.upsert(failedRow);
            return new EnsureResult(failedRow, true);
        }

        try {
            Files.createDirectories(coversDirectory);
            writeAtomically(coverFile, encoded.bytes());
            Metadata ready = new Metadata(root, relativePath, sourceSize, sourceMtime,
                    coverName, encoded.width(), encoded.height(),
                    VideoThumbnailMetadataStore.STATUS_READY, nextGeneratedAt(existingOpt),
                    extracted.timeMs(), request.custom(), extractorTag());
            store.upsert(ready);
            deleteExistingCovers(existingOpt, coverName);
            return new EnsureResult(ready, true);
        } catch (IOException | RuntimeException e) {
            deleteCoverQuietly(coverName);
            throw e;
        }
    }

    private boolean hasUsableCover(Optional<Metadata> existingOpt, long sourceSize, long sourceMtime) {
        if (existingOpt.isEmpty()) {
            return false;
        }
        Metadata existing = existingOpt.get();
        if (!existing.ready() || !existing.matchesSource(sourceSize, sourceMtime)) {
            return false;
        }
        Path coverFile = resolveCoverFile(existing.thumbnailFile());
        return coverFile != null && Files.isRegularFile(coverFile);
    }

    private static long nextGeneratedAt(Optional<Metadata> existingOpt) {
        long now = System.currentTimeMillis();
        return existingOpt.map(Metadata::generatedAt)
                .map(previous -> Math.max(now, previous + 1))
                .orElse(now);
    }

    private void deleteExistingCovers(Optional<Metadata> existingOpt, String currentCoverName) {
        existingOpt.ifPresent(existing -> {
            if (existing.thumbnailFile() != null && !existing.thumbnailFile().equals(currentCoverName)) {
                deleteCoverQuietly(existing.thumbnailFile());
            }
        });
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

    private ExtractedFrame extractVideoFrameWithPermit(Path videoPath, ExtractionRequest request) {
        boolean acquired = false;
        try {
            extractionSemaphore.acquire();
            acquired = true;
            return extractVideoFrame(videoPath, request);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (acquired) {
                extractionSemaphore.release();
            }
        }
    }

    private ExtractedFrame extractVideoFrame(Path videoPath, ExtractionRequest request) {
        for (String extractor : extractorPriority) {
            ExtractedFrame frame = switch (extractor) {
                case EXTRACTOR_FFMPEG -> extractVideoFrameWithFfmpeg(videoPath, request);
                case EXTRACTOR_JCODEC -> extractVideoFrameWithJCodec(videoPath, request);
                default -> null;
            };
            if (frame != null) {
                return frame;
            }
        }
        return null;
    }

    /**
     * 通过外部 ffmpeg 抽帧：自动模式先取 1 秒处，失败（如视频不足 1 秒）回退首帧；
     * 指定时间模式严格按该时间点抽帧，失败返回 null 由优先级中的下一个工具继续尝试。
     */
    private ExtractedFrame extractVideoFrameWithFfmpeg(Path videoPath, ExtractionRequest request) {
        int targetSize = configuredSize();
        if (request.custom() && request.timeMs() != null) {
            BufferedImage frame = ffmpegExtractor.extractFrame(videoPath, request.timeMs(), targetSize);
            return frame == null ? null : new ExtractedFrame(frame, request.timeMs());
        }
        BufferedImage frame = ffmpegExtractor.extractFrame(videoPath, DEFAULT_FRAME_TIME_MS, targetSize);
        if (frame != null) {
            return new ExtractedFrame(frame, DEFAULT_FRAME_TIME_MS);
        }
        frame = ffmpegExtractor.extractFrame(videoPath, 0L, targetSize);
        return frame == null ? null : new ExtractedFrame(frame, 0L);
    }

    private ExtractedFrame extractVideoFrameWithJCodec(Path videoPath, ExtractionRequest request) {
        File file = videoPath.toFile();
        if (request.custom() && request.timeMs() != null) {
            try {
                BufferedImage frame = AWTFrameGrab.getFrame(file, request.timeMs() / 1000.0);
                if (frame != null) {
                    return new ExtractedFrame(frame, request.timeMs());
                }
            } catch (Throwable ignored) {
                return null;
            }
            return null;
        }
        try {
            BufferedImage frame = AWTFrameGrab.getFrame(file, DEFAULT_FRAME_TIME_MS / 1000.0);
            if (frame != null) {
                return new ExtractedFrame(frame, DEFAULT_FRAME_TIME_MS);
            }
        } catch (Throwable ignored) {
            // 视频短于 1 秒或抽帧失败时回退到首帧
        }
        try {
            BufferedImage frame = AWTFrameGrab.getFrame(file, 0.0);
            if (frame != null) {
                return new ExtractedFrame(frame, 0L);
            }
        } catch (Throwable ignored) {
            return null;
        }
        return null;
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
                    log.warn("读取共享目录失败，已跳过封面扫描: root={}, reason={}", name, e.getMessage());
                }
            }
            return result;
        });
    }

    private List<Path> collectVideoFiles(String rootName, Path rootPath) {
        List<Path> videoFiles = new ArrayList<>();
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
                            && isVideoFileName(file.getFileName().toString())) {
                        videoFiles.add(file);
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
        return videoFiles;
    }

    private boolean isCurrentVideoFile(String root, String relativePath) {
        try {
            RootPathRegistry.ResolvedFile resolved = rootPathRegistry.resolve(root, relativePath);
            return isVideoFileName(resolved.fileName());
        } catch (RuntimeException e) {
            return false;
        }
    }

    private int deleteOrphanCoverFiles(VideoThumbnailMetadataStore store) {
        if (!Files.isDirectory(coversDirectory)) {
            return 0;
        }
        Set<String> referenced = store.findAll().stream()
                .map(Metadata::thumbnailFile)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        int deleted = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(coversDirectory)) {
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
                    log.warn("清理孤立视频封面文件失败: file={}, reason={}", file, e.getMessage());
                }
            }
        } catch (IOException e) {
            log.warn("列举视频封面目录失败: dir={}, reason={}", coversDirectory, e.getMessage());
        }
        return deleted;
    }

    private void writeAtomically(Path target, byte[] bytes) throws IOException {
        Path temp = Files.createTempFile(coversDirectory, "thumb-", ".tmp");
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

    private void deleteCoverQuietly(String coverName) {
        Path coverFile = resolveCoverFile(coverName);
        if (coverFile == null) {
            return;
        }
        try {
            Files.deleteIfExists(coverFile);
        } catch (IOException e) {
            log.warn("删除视频封面文件失败: file={}, reason={}", coverFile, e.getMessage());
        }
    }

    private Path resolveCoverFile(String coverName) {
        if (coverName == null || coverName.isBlank()) {
            return null;
        }
        Path candidate = coversDirectory.resolve(coverName).normalize();
        return candidate.startsWith(coversDirectory) ? candidate : null;
    }

    private Object lockFor(String root, String relativePath) {
        int hash = Objects.hash(root, relativePath);
        return keyLocks[(hash & 0x7fffffff) % keyLocks.length];
    }

    private static String key(String root, String relativePath) {
        return root + "\u0000" + relativePath;
    }

    private static String coverFileName(String root, String relativePath) {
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

    private record EnsureResult(Metadata metadata, boolean extracted) {
    }

    private record ExtractionRequest(Long timeMs, boolean custom) {
    }

    private record ExtractedFrame(BufferedImage image, long timeMs) {
    }

    private record EncodedImage(byte[] bytes, int width, int height) {
    }

    public record ThumbnailResult(byte[] bytes, long generatedAt, Long frameTimeMs, boolean customTime) {
    }

    public record ThumbnailInfo(String status,
                                int width,
                                int height,
                                Long frameTimeMs,
                                boolean customTime,
                                long generatedAt) {

        public static final String STATUS_MISSING = "MISSING";
    }

    public record ScanSummary(int scannedVideos,
                              int generated,
                              int failed,
                              int cleanedMetadata,
                              int cleanedOrphanFiles,
                              long durationMillis) {
    }
}