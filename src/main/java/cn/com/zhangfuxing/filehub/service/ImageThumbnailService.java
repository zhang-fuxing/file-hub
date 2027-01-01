package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.OperationFailedException;
import cn.com.zhangfuxing.filehub.store.ImageThumbnailMetadataStore;
import cn.com.zhangfuxing.filehub.store.ImageThumbnailMetadataStore.Metadata;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.unit.DataSize;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.FileImageInputStream;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
    private static final int MIN_PREVIEW_SIZE = 512;
    private static final int MAX_PREVIEW_SIZE = 4096;
    private static final int KEY_LOCK_STRIPES = 64;
    private static final int VARIANT_CACHE_SIZE = 512;
    private static final long MAX_SOURCE_PIXELS = 300_000_000L;

    /** 缩略图查询状态：就绪 / 仍在后台生成（客户端稍后重试）/ 无法解码。 */
    public enum LookupStatus { READY, PENDING, FAILED }

    public record ThumbnailLookup(LookupStatus status, ThumbnailResult result) {
        public boolean ready() {
            return status == LookupStatus.READY && result != null;
        }
    }

    private final FileHubProperties properties;
    private final RootPathRegistry rootPathRegistry;
    private final Path thumbnailDirectory;
    private final Path imagesDirectory;
    private final Path metadataFile;
    private final Path previewDirectory;
    private final Path previewMetadataFile;
    private final Object initLock = new Object();
    private final Object[] keyLocks = new Object[KEY_LOCK_STRIPES];
    private final ReentrantReadWriteLock cleanupLock = new ReentrantReadWriteLock();
    private final Map<String, byte[]> variantCache = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
                    return size() > VARIANT_CACHE_SIZE;
                }
            });
    private final ConcurrentHashMap<String, CompletableFuture<Optional<StoredThumbnail>>> inflightRequests =
            new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CompletableFuture<Optional<StoredThumbnail>>> previewInflightRequests =
            new ConcurrentHashMap<>();
    private final int requestPoolSize;
    private final ExecutorService requestExecutor;
    private final ExecutorService previewExecutor;
    private final ExecutorService prefetchExecutor;
    /** 启用外部 ffmpeg 时用于快速缩放 JPEG 缩略图/预览图；未启用或非 JPEG 时走内置 ImageIO。 */
    private final FfmpegImageScaler ffmpegScaler;
    private final ExecutorService uploadExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "image-thumbnail-upload");
        thread.setDaemon(true);
        return thread;
    });

    private volatile ImageThumbnailMetadataStore metadataStore;
    private volatile ImageThumbnailMetadataStore previewMetadataStore;

    public ImageThumbnailService(FileHubProperties properties, RootPathRegistry rootPathRegistry) {
        this.properties = properties;
        this.rootPathRegistry = rootPathRegistry;
        this.thumbnailDirectory = Path.of(properties.getThumbnail().getDirectory()).toAbsolutePath().normalize();
        this.imagesDirectory = thumbnailDirectory.resolve("images");
        this.metadataFile = thumbnailDirectory.resolve("image-metadata.db");
        this.previewDirectory = thumbnailDirectory.resolve("previews");
        this.previewMetadataFile = thumbnailDirectory.resolve("preview-metadata.db");
        for (int i = 0; i < keyLocks.length; i++) {
            keyLocks[i] = new Object();
        }
        this.requestPoolSize = Math.max(1, Math.min(8, properties.getThumbnail().getMaxConcurrency()));
        this.requestExecutor = Executors.newFixedThreadPool(requestPoolSize, runnable -> {
            Thread thread = new Thread(runnable, "image-thumbnail-worker");
            thread.setDaemon(true);
            return thread;
        });
        this.prefetchExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "image-thumbnail-prefetch");
            thread.setDaemon(true);
            return thread;
        });
        int previewPoolSize = Math.max(1, Math.min(8, properties.getThumbnail().getPreview().getMaxConcurrency()));
        // 预览生成队列按后进先出处理：快速滑动会连续提交多张图片的预览请求，
        // 最新停留页面的请求应优先出队生成，而不是排在已划过页面的请求后面长时间等待。
        LinkedBlockingDeque<Runnable> lifoPreviewQueue = new LinkedBlockingDeque<>() {
            @Override
            public boolean offer(Runnable task) {
                return offerFirst(task);
            }
        };
        this.previewExecutor = new ThreadPoolExecutor(previewPoolSize, previewPoolSize, 0L,
                TimeUnit.MILLISECONDS, lifoPreviewQueue, runnable -> {
                    Thread thread = new Thread(runnable, "image-preview-worker");
                    thread.setDaemon(true);
                    return thread;
                });
        FileHubProperties.Ffmpeg ffmpeg = properties.getThumbnail().getFfmpeg();
        if (ffmpeg != null && ffmpeg.isEnabled()) {
            this.ffmpegScaler = new FfmpegImageScaler(ffmpeg.getExecutable(), ffmpeg.getTimeout());
            log.info("图片缩略图/大图预览已启用外部 ffmpeg 快速缩放 JPEG: executable={}, timeout={}ms",
                    ffmpegScaler.executable(), ffmpegScaler.timeoutMillis());
        } else {
            this.ffmpegScaler = null;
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
     * 同步读取或生成缩略图（兼容旧调用/内部直接调用）：在调用线程完成生成，返回按请求尺寸缩放后的 JPEG。
     * 不存在、已过期（原图大小/修改时间变化）或缩略图文件丢失时重新生成并落盘；
     * 无法解码的图片会记录 FAILED 元数据并返回空，由调用方决定是否回退原图。
     */
    public Optional<ThumbnailResult> getOrGenerate(String root, String relativePath, Path imagePath, int targetSize)
            throws IOException {
        int normalizedTarget = normalizeTargetSize(targetSize);
        return loadOrGenerateStored(metadataStoreOrInitialize(), imagesDirectory, root, relativePath,
                imagePath, configuredSize(), 0f)
                .map(stored -> scaleResult(stored, normalizedTarget, 0f));
    }

    /**
     * 非阻塞优先的缩略图请求（列表页缩略图入口）：
     * 1) 已是最新缓存直接返回 READY；
     * 2) 缺少缓存或原图已变化时提交到固定并发的后台线程池，同一路径的并发请求合并为一次生成，
     *    请求线程最多等待 file-hub.thumbnail.request-wait，超时返回 PENDING（由客户端稍后重试）；
     * 3) 无法解码的图片返回 FAILED，避免每次浏览都重复解码损坏文件。
     */
    public ThumbnailLookup requestThumbnail(String root, String relativePath, Path imagePath, int targetSize)
            throws IOException {
        BasicFileAttributes attributes = readImageAttributes(imagePath);
        long sourceSize = attributes.size();
        long sourceMtime = attributes.lastModifiedTime().toMillis();
        int normalizedTarget = normalizeTargetSize(targetSize);
        ImageThumbnailMetadataStore store = storeOrInitialize();
        CachedLookup cached = lookupCached(store, imagesDirectory, root, relativePath, sourceSize, sourceMtime);
        if (cached.stored() != null) {
            return readyLookup(cached.stored(), normalizedTarget, 0f);
        }
        if (cached.failed()) {
            return new ThumbnailLookup(LookupStatus.FAILED, null);
        }
        String key = key(root, relativePath);
        CompletableFuture<Optional<StoredThumbnail>> created = new CompletableFuture<>();
        CompletableFuture<Optional<StoredThumbnail>> existing = inflightRequests.putIfAbsent(key, created);
        CompletableFuture<Optional<StoredThumbnail>> future = existing != null ? existing : created;
        if (existing == null) {
            try {
                requestExecutor.execute(() -> {
                    try {
                        created.complete(loadOrGenerateStored(store, imagesDirectory, root, relativePath,
                                imagePath, configuredSize(), 0f));
                    } catch (Throwable e) {
                        created.completeExceptionally(e);
                    } finally {
                        inflightRequests.remove(key, created);
                    }
                });
            } catch (RejectedExecutionException e) {
                inflightRequests.remove(key, created);
                throw new OperationFailedException("缩略图生成队列已关闭");
            }
        }
        try {
            long waitMillis = Math.max(0L, requestWait().toMillis());
            Optional<StoredThumbnail> generated = future.get(waitMillis, TimeUnit.MILLISECONDS);
            if (generated.isEmpty()) {
                return new ThumbnailLookup(LookupStatus.FAILED, null);
            }
            return readyLookup(generated.get(), normalizedTarget, 0f);
        } catch (TimeoutException e) {
            return new ThumbnailLookup(LookupStatus.PENDING, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ThumbnailLookup(LookupStatus.PENDING, null);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IOException("缩略图生成失败", cause);
        }
    }

    /**
     * 解压完成后在后台（单线程）预生成目录内全部受支持图片的缩略图，
     * 使用户随后浏览列表时直接命中缓存，不再临时解码大量原图。
     */
    public void prefetchDirectory(String root, Path directory) {
        if (!isEnabled() || root == null || directory == null) {
            return;
        }
        try {
            prefetchExecutor.execute(() -> prefetchTask(root, directory));
        } catch (RejectedExecutionException e) {
            log.debug("缩略图预生成队列已关闭，跳过: root={}, dir={}", root, directory);
        }
    }

    /** 不支持/无法生成缩略图时允许回退原图的最大字节数（超过则由接口返回错误，避免列表下发大图）。 */
    public long getFallbackMaxBytes() {
        DataSize configured = properties.getThumbnail().getFallbackMaxBytes();
        if (configured == null || configured.isNegative()) {
            return 0L;
        }
        return configured.toBytes();
    }

    private void prefetchTask(String root, Path directory) {
        if (!isEnabled() || !Files.isDirectory(directory)) {
            return;
        }
        long start = System.currentTimeMillis();
        int scanned = 0;
        int generated = 0;
        try {
            Path rootPath;
            try {
                rootPath = rootPathRegistry.rootPath(root);
            } catch (RuntimeException e) {
                log.debug("跳过图片缩略图预生成，无法解析共享目录: root={}, reason={}", root, e.getMessage());
                return;
            }
            List<Path> images = new ArrayList<>();
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(directory)
                            && RootPathRegistry.INTERNAL_DIR_NAME.equals(dir.getFileName().toString())) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (attrs.isRegularFile() && !attrs.isSymbolicLink()
                            && file.startsWith(directory)
                            && isSupportedImageFileName(file.getFileName().toString())) {
                        images.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
            for (Path image : images) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
                scanned++;
                try {
                    String relativePath = rootPathRegistry.relativePath(rootPath, image);
                    if (generateIfNeeded(root, relativePath, image)) {
                        generated++;
                    }
                } catch (IOException | RuntimeException e) {
                    log.debug("预生成图片缩略图失败，已跳过: root={}, file={}, reason={}",
                            root, image, e.getMessage());
                }
            }
            if (scanned > 0) {
                log.info("目录图片缩略图预生成完成: root={}, dir={}, 图片={}, 新生成={}, 耗时={}ms",
                        root, directory, scanned, generated, System.currentTimeMillis() - start);
            }
        } catch (IOException | RuntimeException e) {
            log.warn("目录图片缩略图预生成异常: root={}, dir={}, reason={}", root, directory, e.getMessage());
        }
    }

    private boolean generateIfNeeded(String root, String relativePath, Path imagePath) throws IOException {
        BasicFileAttributes attrs = Files.readAttributes(imagePath, BasicFileAttributes.class);
        ImageThumbnailMetadataStore store = storeOrInitialize();
        cleanupLock.readLock().lock();
        try {
            synchronized (lockFor(root, relativePath)) {
                EnsureResult result = ensureMetadataLocked(store, imagesDirectory, root, relativePath, imagePath,
                        attrs.size(), attrs.lastModifiedTime().toMillis(), configuredSize(), 0f);
                return result.generated() && result.metadata().ready();
            }
        } finally {
            cleanupLock.readLock().unlock();
        }
    }

    private CachedLookup lookupCached(ImageThumbnailMetadataStore store, Path directory, String root,
                                      String relativePath, long sourceSize, long sourceMtime) throws IOException {
        cleanupLock.readLock().lock();
        try {
            synchronized (lockFor(root, relativePath)) {
                Optional<Metadata> existingOpt = store.find(root, relativePath);
                if (existingOpt.isEmpty()) {
                    return CachedLookup.MISS;
                }
                Metadata existing = existingOpt.get();
                if (!existing.matchesSource(sourceSize, sourceMtime)) {
                    return CachedLookup.MISS;
                }
                if (!existing.ready()) {
                    return CachedLookup.FAILED;
                }
                Path thumbnailFile = resolveThumbnailFile(directory, existing.thumbnailFile());
                if (thumbnailFile == null || !Files.isRegularFile(thumbnailFile)) {
                    return CachedLookup.MISS;
                }
                byte[] bytes = Files.readAllBytes(thumbnailFile);
                return new CachedLookup(new StoredThumbnail(bytes, existing.width(), existing.height(),
                        existing.generatedAt(), cacheId(directory, existing.thumbnailFile())), false);
            }
        } finally {
            cleanupLock.readLock().unlock();
        }
    }

    private Optional<StoredThumbnail> loadOrGenerateStored(ImageThumbnailMetadataStore store, Path directory,
                                                           String root, String relativePath, Path imagePath,
                                                           int targetSize, float quality) throws IOException {
        BasicFileAttributes attributes = readImageAttributes(imagePath);
        long sourceSize = attributes.size();
        long sourceMtime = attributes.lastModifiedTime().toMillis();
        cleanupLock.readLock().lock();
        try {
            synchronized (lockFor(root, relativePath)) {
                EnsureResult result = ensureMetadataLocked(store, directory, root, relativePath, imagePath,
                        sourceSize, sourceMtime, targetSize, quality);
                Metadata metadata = result.metadata();
                if (!metadata.ready()) {
                    return Optional.empty();
                }
                Path thumbnailFile = resolveThumbnailFile(directory, metadata.thumbnailFile());
                if (thumbnailFile == null || !Files.isRegularFile(thumbnailFile)) {
                    return Optional.empty();
                }
                byte[] bytes = Files.readAllBytes(thumbnailFile);
                return Optional.of(new StoredThumbnail(bytes, metadata.width(), metadata.height(),
                        metadata.generatedAt(), cacheId(directory, metadata.thumbnailFile())));
            }
        } finally {
            cleanupLock.readLock().unlock();
        }
    }

    private ThumbnailLookup readyLookup(StoredThumbnail stored, int targetSize, float quality) {
        return new ThumbnailLookup(LookupStatus.READY, scaleResult(stored, targetSize, quality));
    }

    private ThumbnailResult scaleResult(StoredThumbnail stored, int targetSize, float quality) {
        if (targetSize >= Math.max(stored.width(), stored.height())) {
            return new ThumbnailResult(stored.bytes(), stored.generatedAt());
        }
        String cacheKey = stored.cacheId() + "|" + targetSize + "|" + quality + "|" + stored.generatedAt();
        byte[] scaled = variantCache.get(cacheKey);
        if (scaled == null) {
            scaled = scaleForRequest(stored.bytes(), stored.width(), stored.height(), targetSize, quality);
            variantCache.put(cacheKey, scaled);
        }
        return new ThumbnailResult(scaled, stored.generatedAt());
    }

    /** 是否启用大图预览变体（缩略图总开关也必须开启）。 */
    public boolean isPreviewEnabled() {
        return isEnabled() && properties.getThumbnail().getPreview().isEnabled();
    }

    /** 预览变体持久化的最大边长（像素），限制在 512~4096。 */
    public int configuredPreviewSize() {
        return Math.max(MIN_PREVIEW_SIZE, Math.min(properties.getThumbnail().getPreview().getSize(), MAX_PREVIEW_SIZE));
    }

    private float previewQuality() {
        float quality = properties.getThumbnail().getPreview().getQuality();
        return quality > 0f && quality <= 1f ? quality : 0.85f;
    }

    /**
     * 非阻塞优先的大图预览请求（图片查看器/轮播入口）：与缩略图逻辑一致，
     * 首次按 configuredPreviewSize() 降采样解码并持久化到 previews 目录，后续命中缓存直接返回；
     * 请求尺寸小于基准尺寸时由基准文件即时缩放（内存变体缓存），大于基准尺寸时按基准尺寸返回。
     * 返回 READY（JPEG 字节）、PENDING（后台仍在生成，客户端稍后重试）或 FAILED（无法解码，客户端回退原图）。
     */
    public ThumbnailLookup requestPreview(String root, String relativePath, Path imagePath, int targetSize)
            throws IOException {
        BasicFileAttributes attributes = readImageAttributes(imagePath);
        long sourceSize = attributes.size();
        long sourceMtime = attributes.lastModifiedTime().toMillis();
        int baseSize = configuredPreviewSize();
        int normalizedTarget = Math.max(MIN_PREVIEW_SIZE,
                Math.min(targetSize <= 0 ? baseSize : targetSize, baseSize));
        float quality = previewQuality();
        ImageThumbnailMetadataStore store = previewStoreOrInitialize();
        CachedLookup cached = lookupCached(store, previewDirectory, root, relativePath, sourceSize, sourceMtime);
        if (cached.stored() != null) {
            return readyLookup(cached.stored(), normalizedTarget, quality);
        }
        if (cached.failed()) {
            return new ThumbnailLookup(LookupStatus.FAILED, null);
        }
        String key = "preview|" + key(root, relativePath);
        CompletableFuture<Optional<StoredThumbnail>> created = new CompletableFuture<>();
        CompletableFuture<Optional<StoredThumbnail>> existing = previewInflightRequests.putIfAbsent(key, created);
        CompletableFuture<Optional<StoredThumbnail>> future = existing != null ? existing : created;
        if (existing == null) {
            try {
                previewExecutor.execute(() -> {
                    try {
                        created.complete(loadOrGenerateStored(store, previewDirectory, root, relativePath,
                                imagePath, baseSize, quality));
                    } catch (Throwable e) {
                        created.completeExceptionally(e);
                    } finally {
                        previewInflightRequests.remove(key, created);
                    }
                });
            } catch (RejectedExecutionException e) {
                previewInflightRequests.remove(key, created);
                throw new OperationFailedException("缩略图生成队列已关闭");
            }
        }
        try {
            long waitMillis = Math.max(0L, previewWait().toMillis());
            Optional<StoredThumbnail> generated = future.get(waitMillis, TimeUnit.MILLISECONDS);
            if (generated.isEmpty()) {
                return new ThumbnailLookup(LookupStatus.FAILED, null);
            }
            return readyLookup(generated.get(), normalizedTarget, quality);
        } catch (TimeoutException e) {
            return new ThumbnailLookup(LookupStatus.PENDING, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ThumbnailLookup(LookupStatus.PENDING, null);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IOException("预览图生成失败", cause);
        }
    }

    private static int normalizeTargetSize(int targetSize) {
        return Math.max(MIN_TARGET_SIZE, Math.min(targetSize, MAX_TARGET_SIZE));
    }

    private Duration requestWait() {
        Duration configured = properties.getThumbnail().getRequestWait();
        return configured == null || configured.isNegative() ? Duration.ZERO : configured;
    }

    private Duration previewWait() {
        Duration configured = properties.getThumbnail().getPreview().getRequestWait();
        return configured == null || configured.isNegative() ? Duration.ZERO : configured;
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
                    result = ensureMetadataLocked(store, imagesDirectory, root, relativePath, imagePath,
                            attrs.size(), attrs.lastModifiedTime().toMillis(), configuredSize(), 0f);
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
        if (!isEnabled() || root == null || relativePath == null) {
            return;
        }
        ImageThumbnailMetadataStore store = metadataStore;
        ImageThumbnailMetadataStore previewStore = previewMetadataStore;
        if (store == null && previewStore == null) {
            return;
        }
        cleanupLock.writeLock().lock();
        try {
            synchronized (lockFor(root, relativePath)) {
                if (store != null) {
                    store.delete(root, relativePath).ifPresent(
                            row -> deleteThumbnailQuietly(imagesDirectory, row.thumbnailFile()));
                }
                if (previewStore != null) {
                    previewStore.delete(root, relativePath).ifPresent(
                            row -> deleteThumbnailQuietly(previewDirectory, row.thumbnailFile()));
                }
            }
        } catch (RuntimeException e) {
            log.warn("清理图片缩略图元数据失败: root={}, path={}, reason={}", root, relativePath, e.getMessage());
        } finally {
            cleanupLock.writeLock().unlock();
        }
    }

    /**
     * 清理某个目录及其全部子路径对应的缩略图与大图预览元数据/文件；移动或重命名目录时调用。
     * 使用一条前缀 SQL 批量清理，避免对目录内每个文件逐条查询数据库。
     */
    public void deleteMetadataTree(String root, String relativeDir) {
        if (!isEnabled() || root == null || relativeDir == null || relativeDir.isEmpty()) {
            return;
        }
        ImageThumbnailMetadataStore store = metadataStore;
        ImageThumbnailMetadataStore previewStore = previewMetadataStore;
        if (store == null && previewStore == null) {
            return;
        }
        String prefix = relativeDir.endsWith("/") ? relativeDir : relativeDir + "/";
        cleanupLock.writeLock().lock();
        try {
            if (store != null) {
                store.deleteByPrefix(root, prefix).forEach(
                        row -> deleteThumbnailQuietly(imagesDirectory, row.thumbnailFile()));
            }
            if (previewStore != null) {
                previewStore.deleteByPrefix(root, prefix).forEach(
                        row -> deleteThumbnailQuietly(previewDirectory, row.thumbnailFile()));
            }
        } catch (RuntimeException e) {
            log.warn("批量清理图片缩略图元数据失败: root={}, path={}, reason={}", root, relativeDir, e.getMessage());
        } finally {
            cleanupLock.writeLock().unlock();
        }
    }

    /**
     * 清理某个共享目录下全部图片缩略图元数据与缩略图文件；动态共享目录修改或删除时调用。
     */
    public int deleteByRoot(String root) {
        if (!isEnabled() || root == null) {
            return 0;
        }
        ImageThumbnailMetadataStore store = metadataStore;
        ImageThumbnailMetadataStore previewStore = previewMetadataStore;
        if (store == null && previewStore == null) {
            return 0;
        }
        cleanupLock.writeLock().lock();
        try {
            int removedCount = 0;
            if (store != null) {
                List<Metadata> removed = store.deleteByRoot(root);
                removed.forEach(row -> deleteThumbnailQuietly(imagesDirectory, row.thumbnailFile()));
                removedCount = removed.size();
            }
            if (previewStore != null) {
                previewStore.deleteByRoot(root).forEach(
                        row -> deleteThumbnailQuietly(previewDirectory, row.thumbnailFile()));
            }
            return removedCount;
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
                                    store, imagesDirectory, rootName, relativePath, imagePath, attrs.size(),
                                    attrs.lastModifiedTime().toMillis(), configuredSize(), 0f);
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
                        deleteThumbnailQuietly(imagesDirectory, removed.get().thumbnailFile());
                        cleanedMetadata++;
                    }
                }
                cleanedOrphanFiles = deleteOrphanThumbnailFiles(store, imagesDirectory);
                ImageThumbnailMetadataStore previewStore = previewMetadataStore;
                if (previewStore != null) {
                    for (Metadata row : previewStore.findAll()) {
                        if (seenKeys.contains(key(row.root(), row.relPath()))) {
                            continue;
                        }
                        if (isCurrentImageFile(row.root(), row.relPath())) {
                            continue;
                        }
                        previewStore.delete(row.root(), row.relPath()).ifPresent(removed -> {
                            deleteThumbnailQuietly(previewDirectory, removed.thumbnailFile());
                        });
                    }
                    cleanedOrphanFiles += deleteOrphanThumbnailFiles(previewStore, previewDirectory);
                }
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
        requestExecutor.shutdownNow();
        previewExecutor.shutdownNow();
        prefetchExecutor.shutdownNow();
        uploadExecutor.shutdownNow();
        try {
            requestExecutor.awaitTermination(2, TimeUnit.SECONDS);
            previewExecutor.awaitTermination(2, TimeUnit.SECONDS);
            prefetchExecutor.awaitTermination(1, TimeUnit.SECONDS);
            uploadExecutor.awaitTermination(1, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        synchronized (initLock) {
            if (metadataStore != null) {
                metadataStore.close();
                metadataStore = null;
            }
            if (previewMetadataStore != null) {
                previewMetadataStore.close();
                previewMetadataStore = null;
            }
        }
    }

    private ImageThumbnailMetadataStore previewStoreOrInitialize() {
        ImageThumbnailMetadataStore current = previewMetadataStore;
        if (current != null) {
            return current;
        }
        synchronized (initLock) {
            if (previewMetadataStore == null) {
                try {
                    Files.createDirectories(previewDirectory);
                } catch (IOException e) {
                    throw new IllegalStateException("无法创建图片预览目录: " + previewDirectory, e);
                }
                previewMetadataStore = new ImageThumbnailMetadataStore(previewMetadataFile,
                        "file-hub-image-preview-sqlite", ImageThumbnailMetadataStore.PREVIEW_TABLE);
                log.info("图片大图预览持久化目录初始化完成: directory={}", previewDirectory);
            }
            return previewMetadataStore;
        }
    }

    private ImageThumbnailMetadataStore metadataStoreOrInitialize() {
        return storeOrInitialize();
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
                                              Path directory,
                                              String root,
                                              String relativePath,
                                              Path imagePath,
                                              long sourceSize,
                                              long sourceMtime,
                                              int targetSize,
                                              float quality) throws IOException {
        Optional<Metadata> existingOpt = store.find(root, relativePath);
        if (existingOpt.isPresent()) {
            Metadata existing = existingOpt.get();
            if (existing.matchesSource(sourceSize, sourceMtime)) {
                if (!existing.ready()) {
                    return new EnsureResult(existing, false);
                }
                Path thumbnailFile = resolveThumbnailFile(directory, existing.thumbnailFile());
                if (thumbnailFile != null && Files.isRegularFile(thumbnailFile)) {
                    return new EnsureResult(existing, false);
                }
            }
        }
        return generateAndStoreLocked(store, directory, root, relativePath, imagePath,
                sourceSize, sourceMtime, existingOpt, targetSize, quality);
    }

    private EnsureResult generateAndStoreLocked(ImageThumbnailMetadataStore store,
                                                Path directory,
                                                String root,
                                                String relativePath,
                                                Path imagePath,
                                                long sourceSize,
                                                long sourceMtime,
                                                Optional<Metadata> existingOpt,
                                                int targetSize,
                                                float quality) throws IOException {
        boolean preview = directory == previewDirectory;
        String thumbnailName = preview
                ? previewFileName(root, relativePath, targetSize)
                : thumbnailFileName(root, relativePath);
        Path thumbnailFile = directory.resolve(thumbnailName);
        EncodedImage encoded = encodeImageFile(imagePath, targetSize, quality, preview);
        if (encoded == null) {
            deleteExistingThumbnails(directory, existingOpt, thumbnailName);
            deleteThumbnailQuietly(directory, thumbnailName);
            Metadata failedRow = new Metadata(root, relativePath, sourceSize, sourceMtime,
                    null, 0, 0, ImageThumbnailMetadataStore.STATUS_FAILED, nextGeneratedAt(existingOpt));
            store.upsert(failedRow);
            return new EnsureResult(failedRow, true);
        }
        try {
            Files.createDirectories(directory);
            writeAtomically(directory, thumbnailFile, encoded.bytes());
            Metadata ready = new Metadata(root, relativePath, sourceSize, sourceMtime,
                    thumbnailName, encoded.width(), encoded.height(),
                    ImageThumbnailMetadataStore.STATUS_READY, nextGeneratedAt(existingOpt));
            store.upsert(ready);
            deleteExistingThumbnails(directory, existingOpt, thumbnailName);
            return new EnsureResult(ready, true);
        } catch (IOException | RuntimeException e) {
            deleteThumbnailQuietly(directory, thumbnailName);
            throw e;
        }
    }

    /**
     * 解码并生成缩略图：先读取原图尺寸，再按目标边长计算采样因子交给 ImageReader 直接降采样解码，
     * 避免把 10MB+ 大图按原始分辨率完整解码进内存（例如 6000x4000 解码后约 96MB，降采样后仅几 MB）。
     */
    private EncodedImage encodeImageFile(Path imagePath, int targetSize, float quality, boolean preview) {
        if (ffmpegScaler != null) {
            Path fileName = imagePath.getFileName();
            if (fileName != null && FfmpegImageScaler.isJpegFileName(fileName.toString())) {
                // 超大 JPEG（如 8000x12000、4:4:4 采样）用 ImageIO 解码需 8~10 秒，ffmpeg 约 1.4 秒；
                // 失败（超时、可执行文件缺失、输出异常）时回退内置 ImageIO 解码。
                FfmpegImageScaler.ScaledJpeg fast = ffmpegScaler.scaleJpeg(imagePath, targetSize, quality);
                if (fast != null) {
                    return new EncodedImage(fast.bytes(), fast.width(), fast.height());
                }
            }
        }
        return encodeImageFileWithImageIo(imagePath, targetSize, quality, preview);
    }

    private EncodedImage encodeImageFileWithImageIo(Path imagePath, int targetSize, float quality, boolean preview) {
        try (ImageInputStream stream = new FileImageInputStream(imagePath.toFile())) {
            ImageReader reader = null;
            try {
                Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
                if (!readers.hasNext()) {
                    return null;
                }
                reader = readers.next();
                reader.setInput(stream, false, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_SOURCE_PIXELS) {
                    return null;
                }
                int maxDimension = Math.max(width, height);
                // 缩略图按 2 倍目标边长降采样后再双线性缩小以获得更平滑的结果；
                // 大图预览目标边长较大（默认 2560），改为按最接近目标尺寸的采样因子降采样，
                // 使解码位图边长落在目标尺寸的 0.75~1.5 倍以内：既保留接近目标尺寸的清晰度，
                // 又避免 30~40MB 的超大原图按原始分辨率完整解码进内存（一张 8000x12000 图约 380MB）。
                int subsample = preview
                        ? Math.max(1, (int) Math.round((double) maxDimension / Math.max(1, targetSize)))
                        : Math.max(1, maxDimension / Math.max(1, targetSize * 2));
                ImageReadParam param = reader.getDefaultReadParam();
                if (subsample > 1) {
                    param.setSourceSubsampling(subsample, subsample, 0, 0);
                }
                BufferedImage source = reader.read(0, param);
                if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
                    return null;
                }
                return encodeScaledJpeg(source, targetSize, quality);
            } finally {
                if (reader != null) {
                    reader.dispose();
                }
            }
        } catch (Exception e) {
            return null;
        }
    }

    private EncodedImage encodeScaledJpeg(BufferedImage source, int targetSize, float quality) throws IOException {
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
        byte[] bytes = quality > 0f ? encodeJpegWithQuality(thumbnail, quality) : encodeJpegDefault(thumbnail);
        if (bytes == null) {
            return null;
        }
        return new EncodedImage(bytes, width, height);
    }

    private static byte[] encodeJpegDefault(BufferedImage image) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "jpg", output)) {
            return null;
        }
        return output.toByteArray();
    }

    private static byte[] encodeJpegWithQuality(BufferedImage image, float quality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) {
            return encodeJpegDefault(image);
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(buffer)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.setOutput(output);
            writer.write(null, new IIOImage(image, null, null), param);
            output.flush();
            return buffer.toByteArray();
        } catch (IOException | RuntimeException e) {
            return encodeJpegDefault(image);
        } finally {
            writer.dispose();
        }
    }

    private byte[] scaleForRequest(byte[] storedBytes, int storedWidth, int storedHeight, int targetSize,
                                   float quality) {
        int maxDimension = Math.max(storedWidth, storedHeight);
        if (targetSize >= maxDimension || maxDimension <= 0) {
            return storedBytes;
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(storedBytes));
            if (image == null) {
                return storedBytes;
            }
            EncodedImage scaled = encodeScaledJpeg(image, targetSize, quality);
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

    private void deleteExistingThumbnails(Path directory, Optional<Metadata> existingOpt,
                                           String currentThumbnailName) {
        existingOpt.ifPresent(existing -> {
            if (existing.thumbnailFile() != null && !existing.thumbnailFile().equals(currentThumbnailName)) {
                deleteThumbnailQuietly(directory, existing.thumbnailFile());
            }
        });
    }

    /** 内存变体缓存 key 前缀：缩略图与预览图分别存放在不同目录，文件名可能相同，缓存里需区分。 */
    private String cacheId(Path directory, String fileName) {
        return (directory == previewDirectory ? "p:" : "") + fileName;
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

    private int deleteOrphanThumbnailFiles(ImageThumbnailMetadataStore store, Path directory) {
        if (!Files.isDirectory(directory)) {
            return 0;
        }
        Set<String> referenced = store.findAll().stream()
                .map(Metadata::thumbnailFile)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        int deleted = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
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
            log.warn("列举图片缩略图目录失败: dir={}, reason={}", directory, e.getMessage());
        }
        return deleted;
    }

    private void writeAtomically(Path directory, Path target, byte[] bytes) throws IOException {
        Path temp = Files.createTempFile(directory, "thumb-", ".tmp");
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

    private void deleteThumbnailQuietly(Path directory, String thumbnailName) {
        Path file = resolveThumbnailFile(directory, thumbnailName);
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("删除图片缩略图文件失败: file={}, reason={}", file, e.getMessage());
        }
    }

    private Path resolveThumbnailFile(Path directory, String thumbnailName) {
        if (thumbnailName == null || thumbnailName.isBlank()) {
            return null;
        }
        Path candidate = directory.resolve(thumbnailName).normalize();
        return candidate.startsWith(directory) ? candidate : null;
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

    private static String previewFileName(String root, String relativePath, int targetSize) {
        return sha256Hex(key(root, relativePath) + "|preview|" + targetSize) + ".jpg";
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

    private record StoredThumbnail(byte[] bytes, int width, int height, long generatedAt, String cacheId) {
    }

    private record CachedLookup(StoredThumbnail stored, boolean failed) {
        private static final CachedLookup MISS = new CachedLookup(null, false);
        private static final CachedLookup FAILED = new CachedLookup(null, true);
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