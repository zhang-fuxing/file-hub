package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.exception.OperationFailedException;
import jakarta.annotation.PreDestroy;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 压缩包解压：解压到压缩包同目录下的同名子文件夹（已存在时自动追加序号），保留原压缩包。
 * <ul>
 *   <li>zip/jar/war、tar、tar.gz/tgz 使用内置 Java 解析；</li>
 *   <li>rar、7z 以及带密码的压缩包调用 7-Zip 可执行文件（路径可配置，未找到时给出明确提示）；</li>
 *   <li>先解压到同目录临时目录，成功后整体改名为目标目录，失败不留半成品；</li>
 *   <li>防 zip slip（拒绝绝对路径/盘符/.. 路径段）与符号链接条目；限制条目数与解压后总大小防 zip bomb。</li>
 * </ul>
 */
@Service
public class ArchiveExtractService {

    private static final Logger log = LoggerFactory.getLogger(ArchiveExtractService.class);
    private static final int BUFFER_SIZE = 64 * 1024;
    private static final String STAGING_PREFIX = ".file-hub-extract-";

    /** 文件类型分类中属于压缩包的扩展名（与 FileTypes.ARCHIVE_EXTENSIONS 保持一致）。 */
    private static final Set<String> ARCHIVE_EXTENSIONS = Set.of(
            "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst", "iso", "cab", "jar", "war");

    /** 解压目标文件夹名需要剥离的压缩包后缀（按长度从长到短匹配）。 */
    private static final List<String> STRIP_SUFFIXES = List.of(
            ".tar.gz", ".tar.bz2", ".tar.xz", ".tar.zst", ".tgz",
            ".zip", ".rar", ".7z", ".tar", ".gz", ".jar", ".war", ".bz2", ".xz", ".zst", ".iso", ".cab");

    private static final int MAX_RETAINED_TASKS = 200;
    private static final long TASK_RETENTION_MILLIS = 30L * 60 * 1000;
    private static final long PROGRESS_POLL_INTERVAL_MILLIS = 250;

    private final RootPathRegistry rootPathRegistry;
    private final FileHubProperties properties;
    private final ImageThumbnailService imageThumbnailService;
    private final ConcurrentHashMap<String, ExtractTask> tasks = new ConcurrentHashMap<>();
    private final ExecutorService extractExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "archive-extract-worker");
        thread.setDaemon(true);
        return thread;
    });

    public ArchiveExtractService(RootPathRegistry rootPathRegistry, FileHubProperties properties,
                                 ImageThumbnailService imageThumbnailService) {
        this.rootPathRegistry = rootPathRegistry;
        this.properties = properties;
        this.imageThumbnailService = imageThumbnailService;
    }

    @PreDestroy
    public void shutdown() {
        extractExecutor.shutdownNow();
    }

    /** 同步解压（兼容旧接口/调用方）：不跟踪进度，直接返回结果。 */
    public ExtractResult extract(String root, String path, String password) {
        if (root == null || root.isBlank()) {
            throw new InvalidDownloadRequestException("root 不能为空");
        }
        if (path == null || path.isBlank()) {
            throw new InvalidDownloadRequestException("path 不能为空");
        }
        String rootName = root.trim();
        String pwd = password == null ? "" : password;
        return rootPathRegistry.withReadLock(() -> doExtract(rootName, path.trim(), pwd, null));
    }

    /**
     * 启动后台解压任务并立即返回任务快照；调用方通过 {@link #getTaskView(String)} 轮询进度与结果，
     * 或查看 {@link ExtractTaskView#state()}（RUNNING / SUCCESS / FAILED）。
     * 参数与文件校验在提交任务前同步完成，校验失败直接抛出对应异常（400/404）。
     */
    public ExtractTaskView startTask(String root, String path, String password,
                                     Consumer<ExtractResult> onSuccess, Consumer<String> onFailure) {
        if (root == null || root.isBlank()) {
            throw new InvalidDownloadRequestException("root 不能为空");
        }
        if (path == null || path.isBlank()) {
            throw new InvalidDownloadRequestException("path 不能为空");
        }
        String rootName = root.trim();
        String sourcePath = path.trim();
        String pwd = password == null ? "" : password;
        // 同步校验（路径存在、普通文件、格式支持），并决定初始进度分母
        long initialTotalBytes = rootPathRegistry.withReadLock(() -> {
            Path source = rootPathRegistry.resolveExisting(rootName, sourcePath);
            if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
                throw new DownloadLinkNotFoundException("压缩包不存在");
            }
            if (Files.isSymbolicLink(source) || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
                throw new InvalidDownloadRequestException("只能解压普通文件");
            }
            String format = detectFormat(source.getFileName().toString());
            if (format == null) {
                throw new InvalidDownloadRequestException("不支持的压缩格式：" + source.getFileName());
            }
            boolean javaCapable = switch (format) {
                case "zip", "tar", "tgz", "gz" -> true;
                default -> false;
            };
            if (!javaCapable || !pwd.isEmpty()) {
                return 0L; // 由 7-Zip 处理：等待预扫描得到解压后总大小
            }
            try {
                return Files.size(source);
            } catch (IOException e) {
                throw new InvalidDownloadRequestException("无法读取压缩包大小：" + safeIoMessage(e));
            }
        });
        purgeOldTasks();
        ExtractTask task = new ExtractTask(UUID.randomUUID().toString().replace("-", ""),
                rootName, sourcePath, initialTotalBytes);
        tasks.put(task.id, task);
        extractExecutor.submit(() -> {
            try {
                ExtractResult result = rootPathRegistry.withReadLock(
                        () -> doExtract(rootName, sourcePath, pwd, task));
                task.markSuccess(result);
                if (onSuccess != null) {
                    try {
                        onSuccess.accept(result);
                    } catch (RuntimeException e) {
                        log.warn("解压成功回调执行失败: task={}, error={}", task.id, e.toString());
                    }
                }
            } catch (Throwable e) {
                if (task.isCancelRequested()) {
                    String message = "解压已取消";
                    task.markCancelled(message);
                    log.info("解压任务已取消: root={}, path={}", rootName, sourcePath);
                    if (onFailure != null) {
                        try {
                            onFailure.accept(message);
                        } catch (RuntimeException ex) {
                            log.warn("解压取消回调执行失败: task={}, error={}", task.id, ex.toString());
                        }
                    }
                } else {
                    String message = extractErrorMessage(e);
                    task.markFailure(message);
                    log.info("解压任务失败: root={}, path={}, error={}", rootName, sourcePath, message);
                    if (onFailure != null) {
                        try {
                            onFailure.accept(message);
                        } catch (RuntimeException ex) {
                            log.warn("解压失败回调执行失败: task={}, error={}", task.id, ex.toString());
                        }
                    }
                }
            }
        });
        return task.toView();
    }

    /** 查询任务进度/结果快照；任务不存在或已清理时返回 null。 */
    public ExtractTaskView getTaskView(String taskId) {
        if (taskId == null || taskId.isBlank()) {
            return null;
        }
        ExtractTask task = tasks.get(taskId.trim());
        return task == null ? null : task.toView();
    }

    /** 请求取消运行中的解压任务（终止 7-Zip 进程或中断内置解压循环）；任务不存在或已过期时返回 null。 */
    public ExtractTaskView cancelTask(String taskId) {
        if (taskId == null || taskId.isBlank()) {
            return null;
        }
        ExtractTask task = tasks.get(taskId.trim());
        if (task == null) {
            return null;
        }
        task.requestCancel();
        return task.toView();
    }

    private void purgeOldTasks() {
        long now = System.currentTimeMillis();
        tasks.entrySet().removeIf(entry -> {
            ExtractTask task = entry.getValue();
            return task.finishedAt > 0 && now - task.finishedAt > TASK_RETENTION_MILLIS;
        });
        if (tasks.size() >= MAX_RETAINED_TASKS) {
            tasks.values().stream()
                    .filter(t -> t.finishedAt > 0)
                    .sorted((a, b) -> Long.compare(a.finishedAt, b.finishedAt))
                    .limit(Math.max(1, tasks.size() - MAX_RETAINED_TASKS + 1))
                    .forEach(t -> tasks.remove(t.id));
        }
    }

    private static String extractErrorMessage(Throwable e) {
        if (e instanceof InvalidDownloadRequestException || e instanceof OperationFailedException
                || e instanceof DownloadLinkNotFoundException) {
            return e.getMessage() == null ? "解压失败" : e.getMessage();
        }
        String message = e.getMessage();
        return "解压失败" + (message == null || message.isBlank() ? "" : "：" + message);
    }

    private ExtractResult doExtract(String rootName, String path, String password, ExtractTask task) {
        Path rootPath = rootPathRegistry.rootPath(rootName);
        Path source = rootPathRegistry.resolveExisting(rootName, path);
        if (!Files.exists(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new DownloadLinkNotFoundException("压缩包不存在");
        }
        if (Files.isSymbolicLink(source) || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            throw new InvalidDownloadRequestException("只能解压普通文件");
        }
        String fileName = source.getFileName().toString();
        String format = detectFormat(fileName);
        if (format == null) {
            throw new InvalidDownloadRequestException("不支持的压缩格式：" + fileName);
        }
        Path parent = source.getParent();
        if (parent == null || !parent.startsWith(rootPath)) {
            throw new InvalidDownloadRequestException("压缩包不在共享目录内");
        }
        String sourceRel = rootPathRegistry.relativePath(rootPath, source);
        String parentRel = rootPathRegistry.relativePath(rootPath, parent);
        String baseName = targetBaseName(fileName);
        String targetName = uniqueTargetName(parent, baseName);
        if (task != null) {
            task.targetName = targetName;
        }
        Path target = parent.resolve(targetName);
        Path staging = parent.resolve(STAGING_PREFIX + UUID.randomUUID());
        boolean moved = false;
        try {
            Files.createDirectory(staging);
            String engine = extractToStaging(format, source, staging, password, task);
            FileHubProperties.Archive cfg = properties.getArchive();
            TreeStats stats = validateTree(staging, cfg.getMaxEntries(), cfg.getMaxTotalSize().toBytes());
            Files.move(staging, target);
            moved = true;
            String targetRel = parentRel.isEmpty() ? targetName : parentRel + "/" + targetName;
            // 解压完成后台预生成其中的图片缩略图，避免随后浏览时大量 10MB+ 大图同时现场解码
            try {
                imageThumbnailService.prefetchDirectory(rootName, target);
            } catch (RuntimeException e) {
                log.debug("解压后触发缩略图预生成失败，已忽略: root={}, target={}, reason={}",
                        rootName, targetRel, e.getMessage());
            }
            return new ExtractResult(rootName, sourceRel, targetRel, targetName, stats.files, stats.bytes, engine);
        } catch (IOException e) {
            throw new InvalidDownloadRequestException("解压失败：" + safeIoMessage(e));
        } finally {
            if (!moved) {
                deleteQuietly(staging);
            }
        }
    }

    /** 返回内置格式标识（zip/tar/tgz/gz）或 7-Zip 处理的扩展名（rar/7z/bz2...）；null 表示不支持。 */
    private static String detectFormat(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".tar.gz") || lower.endsWith(".tgz")) {
            return "tgz";
        }
        int dot = lower.lastIndexOf('.');
        if (dot < 0 || dot == lower.length() - 1) {
            return null;
        }
        String ext = lower.substring(dot + 1);
        if (!ARCHIVE_EXTENSIONS.contains(ext)) {
            return null;
        }
        return switch (ext) {
            case "zip", "jar", "war" -> "zip";
            case "tar" -> "tar";
            case "gz" -> "gz";
            default -> ext;
        };
    }

    private static String targetBaseName(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        for (String suffix : STRIP_SUFFIXES) {
            if (lower.endsWith(suffix) && lower.length() > suffix.length()) {
                String base = fileName.substring(0, fileName.length() - suffix.length()).trim();
                if (!base.isEmpty() && !base.equals(".") && !base.equals("..")) {
                    return base;
                }
            }
        }
        return "archive";
    }

    private static String uniqueTargetName(Path parent, String baseName) {
        String candidate = baseName;
        int counter = 2;
        while (Files.exists(parent.resolve(candidate), LinkOption.NOFOLLOW_LINKS)) {
            candidate = baseName + " (" + counter + ")";
            counter++;
            if (counter > 10000) {
                throw new InvalidDownloadRequestException("目标目录存在过多同名文件夹，无法解压");
            }
        }
        return candidate;
    }

    private String extractToStaging(String format, Path source, Path staging, String password, ExtractTask task) {
        boolean javaCapable = switch (format) {
            case "zip", "tar", "tgz", "gz" -> true;
            default -> false;
        };
        if (javaCapable && password.isEmpty()) {
            try {
                extractWithJava(format, source, staging, task);
                return "java";
            } catch (InvalidDownloadRequestException e) {
                // 超限、zip slip、符号链接等安全校验失败：直接拒绝，不回退
                throw e;
            } catch (Exception e) {
                log.info("Java 解压失败，尝试回退 7-Zip: file={}, reason={}", source.getFileName(), e.toString());
                clearDirectory(staging);
            }
        }
        extractWithSevenZip(source, staging, password, task);
        return "7z";
    }

    // ------------------------------------------------------------------
    // 内置 Java 解析：zip / tar / tgz / gz
    // ------------------------------------------------------------------

    private void extractWithJava(String format, Path source, Path staging, ExtractTask task) throws IOException {
        FileHubProperties.Archive cfg = properties.getArchive();
        long maxBytes = cfg.getMaxTotalSize().toBytes();
        int maxEntries = cfg.getMaxEntries();
        Counters counters = new Counters();
        switch (format) {
            case "zip" -> {
                try (InputStream in = new BufferedInputStream(openSource(source, task), BUFFER_SIZE);
                     ZipArchiveInputStream zip = new ZipArchiveInputStream(in, "GBK", true, true)) {
                    ZipArchiveEntry entry;
                    while ((entry = zip.getNextEntry()) != null) {
                        checkCancelled(task);
                        countEntry(counters, maxEntries);
                        if (entry.isUnixSymlink()) {
                            throw symlinkError();
                        }
                        String rawName = entry.getName();
                        boolean directory = entry.isDirectory() || rawName.endsWith("/") || rawName.endsWith("\\");
                        Path dest = resolveEntryPath(staging, rawName);
                        if (dest == null) {
                            continue;
                        }
                        if (directory) {
                            Files.createDirectories(dest);
                            continue;
                        }
                        Files.createDirectories(dest.getParent());
                        copyToFile(zip, dest, counters, maxBytes, task);
                    }
                }
            }
            case "tar" -> {
                try (InputStream in = new BufferedInputStream(openSource(source, task), BUFFER_SIZE);
                     TarArchiveInputStream tar = new TarArchiveInputStream(in, "UTF-8")) {
                    extractTar(tar, staging, counters, maxEntries, maxBytes, task);
                }
            }
            case "tgz" -> {
                try (InputStream in = new BufferedInputStream(openSource(source, task), BUFFER_SIZE);
                     GzipCompressorInputStream gzip = new GzipCompressorInputStream(in);
                     TarArchiveInputStream tar = new TarArchiveInputStream(gzip, "UTF-8")) {
                    extractTar(tar, staging, counters, maxEntries, maxBytes, task);
                }
            }
            case "gz" -> {
                String innerName = stripGzSuffix(source.getFileName().toString());
                Path dest = staging.resolve(innerName);
                countEntry(counters, maxEntries);
                try (InputStream in = new BufferedInputStream(openSource(source, task), BUFFER_SIZE);
                     GzipCompressorInputStream gzip = new GzipCompressorInputStream(in)) {
                    copyToFile(gzip, dest, counters, maxBytes, task);
                }
            }
            default -> throw new InvalidDownloadRequestException("不支持的压缩格式");
        }
    }

    private void extractTar(TarArchiveInputStream tar, Path staging, Counters counters,
                            int maxEntries, long maxBytes, ExtractTask task) throws IOException {
        TarArchiveEntry entry;
        while ((entry = tar.getNextEntry()) != null) {
            checkCancelled(task);
            countEntry(counters, maxEntries);
            if (entry.isSymbolicLink() || entry.isLink()) {
                throw symlinkError();
            }
            if (entry.isCharacterDevice() || entry.isBlockDevice() || entry.isFIFO()) {
                throw new InvalidDownloadRequestException("压缩包包含特殊设备文件，已拒绝解压");
            }
            Path dest = resolveEntryPath(staging, entry.getName());
            if (dest == null) {
                continue;
            }
            if (entry.isDirectory()) {
                Files.createDirectories(dest);
                continue;
            }
            Files.createDirectories(dest.getParent());
            copyToFile(tar, dest, counters, maxBytes, task);
        }
    }

    private static void countEntry(Counters counters, int maxEntries) {
        counters.entries++;
        if (counters.entries > maxEntries) {
            throw new InvalidDownloadRequestException("压缩包条目数超过限制（" + maxEntries + "），已拒绝解压");
        }
    }

    private static void checkCancelled(ExtractTask task) {
        if (task != null && task.isCancelRequested()) {
            throw new InvalidDownloadRequestException("解压已取消");
        }
    }

    private static void copyToFile(InputStream in, Path dest, Counters counters, long maxBytes,
                                   ExtractTask task) throws IOException {
        long remaining = maxBytes - counters.bytes;
        if (remaining < 0) {
            throw sizeExceededError(maxBytes);
        }
        long written = 0;
        byte[] buffer = new byte[BUFFER_SIZE];
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(dest,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE), BUFFER_SIZE)) {
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (task != null && task.isCancelRequested()) {
                    throw new InvalidDownloadRequestException("解压已取消");
                }
                if (read == 0) {
                    continue;
                }
                written += read;
                if (written > remaining) {
                    throw sizeExceededError(maxBytes);
                }
                out.write(buffer, 0, read);
            }
        }
        counters.bytes += written;
        counters.files++;
        if (task != null) {
            task.addProcessedEntries(1);
        }
    }

    /** 包装压缩包原始输入流：Java 引擎按已读取的归档字节数上报进度（分母为压缩包大小）。 */
    private static InputStream openSource(Path source, ExtractTask task) throws IOException {
        InputStream raw = Files.newInputStream(source);
        return task == null ? raw : new CountingInputStream(raw, task);
    }

    private static final class CountingInputStream extends FilterInputStream {
        private final ExtractTask task;

        CountingInputStream(InputStream in, ExtractTask task) {
            super(in);
            this.task = task;
        }

        @Override
        public int read() throws IOException {
            int value = super.read();
            if (value >= 0) {
                task.addProcessedBytes(1);
            }
            return value;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            if (read > 0) {
                task.addProcessedBytes(read);
            }
            return read;
        }

        @Override
        public long skip(long count) throws IOException {
            long skipped = super.skip(count);
            if (skipped > 0) {
                task.addProcessedBytes(skipped);
            }
            return skipped;
        }
    }

    /**
     * 把压缩包条目名解析为 staging 内的安全路径。
     * 拒绝绝对路径、盘符、.. 路径段；条目为根路径（如 "."）时返回 null 表示跳过。
     */
    private static Path resolveEntryPath(Path staging, String rawName) {
        if (rawName == null) {
            throw invalidEntryNameError(rawName);
        }
        String name = rawName.replace('\\', '/');
        if (name.isBlank()) {
            return null;
        }
        if (name.startsWith("/") || name.contains(":")) {
            throw invalidEntryNameError(rawName);
        }
        Path result = staging;
        boolean hasSegment = false;
        for (String segment : name.split("/")) {
            if (segment.isEmpty() || segment.equals(".")) {
                continue;
            }
            if (segment.equals("..")) {
                throw invalidEntryNameError(rawName);
            }
            try {
                result = result.resolve(segment);
            } catch (InvalidPathException e) {
                throw invalidEntryNameError(rawName);
            }
            hasSegment = true;
        }
        Path normalized = result.normalize();
        if (!normalized.startsWith(staging)) {
            throw invalidEntryNameError(rawName);
        }
        return hasSegment ? normalized : null;
    }

    private static String stripGzSuffix(String fileName) {
        String base = fileName.length() > 3 && fileName.toLowerCase(Locale.ROOT).endsWith(".gz")
                ? fileName.substring(0, fileName.length() - 3) : fileName;
        base = base.replace('/', '_').replace('\\', '_').trim();
        if (base.isEmpty() || base.equals(".") || base.equals("..")) {
            return "data";
        }
        return base;
    }

    // ------------------------------------------------------------------
    // 7-Zip 命令行：rar / 7z / 加密 / 其他格式
    // ------------------------------------------------------------------

    private void extractWithSevenZip(Path source, Path staging, String password, ExtractTask task) {
        FileHubProperties.Archive cfg = properties.getArchive();
        long maxBytes = cfg.getMaxTotalSize().toBytes();
        int maxEntries = cfg.getMaxEntries();
        Duration timeout = cfg.getTimeout() == null || cfg.getTimeout().isZero()
                ? Duration.ofMinutes(10) : cfg.getTimeout();
        String pwdArg = "-p" + password;

        // 1) 预扫描：统计条目数、解压后总大小，识别符号链接（防 zip bomb，加密头需要密码）
        checkCancelled(task);
        SevenZipOutput listing = runSevenZip(List.of("l", "-slt", pwdArg, "--", source.toString()), timeout, task);
        if (listing.exitCode() != 0) {
            throw mapSevenZipError(listing, password);
        }
        ParseListingResult parsed = parseListing(listing.output(), maxEntries, maxBytes);
        if (parsed.symlink()) {
            throw symlinkError();
        }
        if (task != null) {
            task.setTotals(parsed.entries(), parsed.totalBytes());
        }

        // 2) 解压到 staging，同时轮询 staging 大小估算进度
        checkCancelled(task);
        ScheduledExecutorService monitor = null;
        if (task != null) {
            monitor = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r, "archive-extract-progress");
                thread.setDaemon(true);
                return thread;
            });
            monitor.scheduleAtFixedRate(() -> scanStaging(staging, task), 100,
                    PROGRESS_POLL_INTERVAL_MILLIS, TimeUnit.MILLISECONDS);
        }
        SevenZipOutput extract;
        try {
            extract = runSevenZip(
                    List.of("x", "-y", pwdArg, "-o" + staging, "--", source.toString()), timeout, task);
        } finally {
            if (monitor != null) {
                monitor.shutdownNow();
            }
        }
        if (extract.exitCode() != 0) {
            throw mapSevenZipError(extract, password);
        }
    }

    /** 7-Zip 解压过程中周期性扫描临时目录，按已写出条目数与文件大小估算进度。 */
    private static void scanStaging(Path staging, ExtractTask task) {
        if (!Files.isDirectory(staging)) {
            return;
        }
        long[] totals = new long[2];
        try {
            Files.walkFileTree(staging, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(staging)) {
                        totals[0]++;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    totals[0]++;
                    totals[1] += attrs.size();
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) {
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            return;
        }
        task.setProcessed(totals[0], totals[1]);
    }

    /** 按顺序尝试配置的 7-Zip 或常见安装位置；全部失败才报“未找到 7-Zip”。 */
    private SevenZipOutput runSevenZip(List<String> args, Duration timeout, ExtractTask task) {
        List<String> candidates = sevenZipCandidates();
        List<String> failures = new ArrayList<>();
        for (String exe : candidates) {
            List<String> command = new ArrayList<>(args.size() + 1);
            command.add(exe);
            command.addAll(args);
            Process process;
            try {
                process = new ProcessBuilder(command).redirectErrorStream(true).start();
            } catch (IOException e) {
                failures.add(exe);
                continue;
            }
            if (task != null) {
                task.attachProcess(process);
            }
            try {
                // 关闭 stdin：避免 7-Zip 在需要密码/确认时等待交互输入
                process.getOutputStream().close();
            } catch (IOException ignored) {
                // 忽略：进程已退出时关闭失败无影响
            }
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            Thread drain = drainAsync(process.getInputStream(), buffer);
            boolean finished;
            try {
                finished = process.waitFor(Math.max(1000, timeout.toMillis()), TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
                throw new OperationFailedException("解压被中断");
            } finally {
                if (task != null) {
                    task.clearProcess(process);
                }
            }
            if (task != null && task.isCancelRequested()
                    && (!finished || process.exitValue() != 0)) {
                process.destroyForcibly();
                throw new InvalidDownloadRequestException("解压已取消");
            }
            if (!finished) {
                process.destroyForcibly();
                try {
                    process.waitFor(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
                throw new InvalidDownloadRequestException("解压超时（超过 " + timeout.toMinutes() + " 分钟）");
            }
            try {
                drain.join(3000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            String output = decodeProcessOutput(buffer.toByteArray());
            return new SevenZipOutput(process.exitValue(), output);
        }
        log.warn("未找到 7-Zip，已尝试: {}", failures);
        throw new InvalidDownloadRequestException(
                "未找到 7-Zip 可执行文件，无法解压 rar/7z 或加密压缩包；请安装 7-Zip 或在配置中设置 file-hub.archive.seven-zip-executable");
    }

    private List<String> sevenZipCandidates() {
        String configured = properties.getArchive().getSevenZipExecutable();
        if (configured != null && !configured.isBlank()) {
            return List.of(configured.trim());
        }
        return List.of(
                "7z",
                "7z.exe",
                "C:\\Program Files\\7-Zip\\7z.exe",
                "C:\\Program Files (x86)\\7-Zip\\7z.exe",
                "/usr/bin/7z",
                "/usr/bin/7zz",
                "/usr/local/bin/7z",
                "7zz");
    }

    private static Thread drainAsync(InputStream in, ByteArrayOutputStream buffer) {
        Thread thread = new Thread(() -> {
            byte[] buf = new byte[8192];
            try (in) {
                int read;
                while ((read = in.read(buf)) >= 0) {
                    if (read > 0) {
                        buffer.write(buf, 0, read);
                    }
                }
            } catch (IOException ignored) {
                // 进程被终止或流关闭时忽略
            }
        }, "archive-7z-output");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static String decodeProcessOutput(byte[] data) {
        if (data.length == 0) {
            return "";
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data)).toString();
        } catch (CharacterCodingException e) {
            return new String(data, Charset.forName("GBK"));
        }
    }

    private static ParseListingResult parseListing(String output, int maxEntries, long maxBytes) {
        int entries = 0;
        long totalBytes = 0;
        boolean symlink = false;
        Map<String, String> fields = new HashMap<>();
        List<Map<String, String>> blocks = new ArrayList<>();
        for (String line : output.split("\\r?\\n")) {
            String trimmed = line.trim();
            // 7-Zip -slt 的条目之间以空行分隔，头部与条目之间以全 '-' 分隔线分隔；
            // 遇到新的 Path 字段也视为新块开始，兼容省略空行的版本/本地化输出。
            if (trimmed.isEmpty() || (trimmed.length() >= 2 && trimmed.chars().allMatch(ch -> ch == '-'))) {
                if (!fields.isEmpty()) {
                    blocks.add(fields);
                    fields = new HashMap<>();
                }
                continue;
            }
            int eq = line.indexOf(" = ");
            if (eq > 0) {
                String key = line.substring(0, eq).trim();
                String value = line.substring(eq + 3).trim();
                if ("Path".equals(key) && fields.containsKey("Path")) {
                    blocks.add(fields);
                    fields = new HashMap<>();
                }
                fields.put(key, value);
            }
        }
        if (!fields.isEmpty()) {
            blocks.add(fields);
        }
        for (Map<String, String> block : blocks) {
            if (!block.containsKey("Path")) {
                continue;
            }
            // 归档自身信息块（Type/Physical Size 等）没有 Folder/Attributes 字段
            boolean hasFolder = block.containsKey("Folder");
            boolean hasAttributes = block.containsKey("Attributes");
            if (!hasFolder && !hasAttributes) {
                continue;
            }
            entries++;
            if (entries > maxEntries) {
                throw new InvalidDownloadRequestException("压缩包条目数超过限制（" + maxEntries + "），已拒绝解压");
            }
            String link = block.get("Symbolic Link");
            if (link != null && !link.isEmpty()) {
                symlink = true;
            }
            boolean isDirectory = "+".equals(block.get("Folder"));
            if (!isDirectory) {
                long size = 0;
                try {
                    size = Long.parseLong(block.getOrDefault("Size", "0"));
                } catch (NumberFormatException ignored) {
                    // 大小字段异常时按 0 处理，解压后还会再校验实际大小
                }
                totalBytes += size;
                if (totalBytes > maxBytes) {
                    throw sizeExceededError(maxBytes);
                }
            }
        }
        return new ParseListingResult(symlink, entries, totalBytes);
    }

    private InvalidDownloadRequestException mapSevenZipError(SevenZipOutput out, String password) {
        String text = out.output() == null ? "" : out.output();
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("wrong password") || lower.contains("cannot open encrypted archive")
                || lower.contains("headers error") || lower.contains("password is incorrect")
                || lower.contains("enter password")) {
            return new InvalidDownloadRequestException(password.isEmpty()
                    ? "解压失败：压缩包已加密，请输入解压密码" : "解压失败：密码错误");
        }
        if (lower.contains("can not open the file as archive") || lower.contains("is not archive")
                || lower.contains("unexpected end of data") || lower.contains("unconfirmed start of archive")
                || lower.contains("can not open the file as") || lower.contains("unavailable start of archive")) {
            return new InvalidDownloadRequestException("解压失败：压缩包已损坏或格式不受支持");
        }
        String tail = lastNonEmptyLine(text);
        if (tail.length() > 200) {
            tail = tail.substring(0, 200) + "...";
        }
        return new InvalidDownloadRequestException("解压失败（7-Zip 退出码 " + out.exitCode() + "）"
                + (tail.isEmpty() ? "" : "：" + tail));
    }

    private static String lastNonEmptyLine(String text) {
        String[] lines = text.split("\\r?\\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i].trim();
            if (!line.isEmpty()) {
                return line;
            }
        }
        return "";
    }

    // ------------------------------------------------------------------
    // 解压结果校验与临时目录清理
    // ------------------------------------------------------------------

    /** 遍历解压结果：拒绝符号链接与非普通文件，统计文件数与总大小并再次校验限制。 */
    private static TreeStats validateTree(Path directory, int maxEntries, long maxBytes) throws IOException {
        TreeStats stats = new TreeStats();
        Files.walkFileTree(directory, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (attrs.isSymbolicLink() || Files.isSymbolicLink(dir)) {
                    throw symlinkError();
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isSymbolicLink() || Files.isSymbolicLink(file)) {
                    throw symlinkError();
                }
                if (!attrs.isRegularFile()) {
                    throw new InvalidDownloadRequestException("压缩包包含不支持的条目类型，已拒绝解压");
                }
                stats.entries++;
                if (stats.entries > maxEntries) {
                    throw new InvalidDownloadRequestException("压缩包条目数超过限制（" + maxEntries + "），已拒绝解压");
                }
                stats.files++;
                stats.bytes += attrs.size();
                if (stats.bytes > maxBytes) {
                    throw sizeExceededError(maxBytes);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return stats;
    }

    private static void clearDirectory(Path directory) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path child : stream) {
                deleteQuietly(child);
            }
        } catch (IOException e) {
            log.debug("清理临时解压目录失败: {} ({})", directory, e.toString());
        }
    }

    private static void deleteQuietly(Path path) {
        if (path == null || !Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try {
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
        } catch (IOException e) {
            log.debug("清理临时解压目录失败: {} ({})", path, e.toString());
        }
    }

    private static String safeIoMessage(IOException e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return message;
    }

    private static InvalidDownloadRequestException symlinkError() {
        return new InvalidDownloadRequestException("压缩包包含符号链接或链接条目，已拒绝解压");
    }

    private static InvalidDownloadRequestException sizeExceededError(long maxBytes) {
        return new InvalidDownloadRequestException("解压后总大小超过限制（上限 " + formatSize(maxBytes) + "），已拒绝解压");
    }

    private static String formatSize(long bytes) {
        long gb = 1024L * 1024 * 1024;
        long mb = 1024L * 1024;
        if (bytes >= gb && bytes % gb == 0) {
            return (bytes / gb) + "GB";
        }
        if (bytes >= mb && bytes % mb == 0) {
            return (bytes / mb) + "MB";
        }
        return bytes + "B";
    }

    private static InvalidDownloadRequestException invalidEntryNameError(String rawName) {
        return new InvalidDownloadRequestException("压缩包包含非法路径条目，已拒绝解压"
                + (rawName == null ? "" : "：" + rawName));
    }

    private static final class ExtractTask {
        private final String id;
        private final String root;
        private final String sourcePath;
        private final long createdAt = System.currentTimeMillis();
        private final AtomicLong processedBytes = new AtomicLong();
        private final AtomicLong processedEntries = new AtomicLong();
        private volatile String state = "RUNNING";
        private volatile long totalEntries;
        private volatile long totalBytes;
        private volatile long finishedAt;
        private volatile String targetName = "";
        private volatile ExtractResult result;
        private volatile String error;
        private volatile Process activeProcess;
        private volatile boolean cancelRequested;

        private ExtractTask(String id, String root, String sourcePath, long initialTotalBytes) {
            this.id = id;
            this.root = root;
            this.sourcePath = sourcePath;
            this.totalBytes = initialTotalBytes;
        }

        void addProcessedBytes(long bytes) {
            if (bytes > 0) {
                processedBytes.addAndGet(bytes);
            }
        }

        void addProcessedEntries(long entries) {
            if (entries > 0) {
                processedEntries.addAndGet(entries);
            }
        }

        void setTotals(long entries, long bytes) {
            this.totalEntries = entries;
            this.totalBytes = bytes;
        }

        void setProcessed(long entries, long bytes) {
            processedEntries.set(entries);
            processedBytes.set(bytes);
        }

        void markSuccess(ExtractResult result) {
            if (totalEntries <= 0) {
                totalEntries = result.fileCount();
            }
            if (totalBytes <= 0) {
                totalBytes = result.totalBytes();
            }
            processedEntries.set(totalEntries);
            processedBytes.set(totalBytes);
            this.result = result;
            this.finishedAt = System.currentTimeMillis();
            this.state = "SUCCESS";
        }

        void markFailure(String message) {
            this.error = message;
            this.finishedAt = System.currentTimeMillis();
            this.state = "FAILED";
        }

        void markCancelled(String message) {
            this.error = message;
            this.finishedAt = System.currentTimeMillis();
            this.state = "CANCELLED";
        }

        void requestCancel() {
            if (finishedAt > 0) {
                return;
            }
            cancelRequested = true;
            Process process = activeProcess;
            if (process != null) {
                process.destroyForcibly();
            }
        }

        boolean isCancelRequested() {
            return cancelRequested;
        }

        void attachProcess(Process process) {
            this.activeProcess = process;
            if (cancelRequested) {
                process.destroyForcibly();
            }
        }

        void clearProcess(Process process) {
            if (this.activeProcess == process) {
                this.activeProcess = null;
            }
        }

        ExtractTaskView toView() {
            long finished = finishedAt;
            long elapsed = Math.max(0, (finished > 0 ? finished : System.currentTimeMillis()) - createdAt);
            long doneBytes = processedBytes.get();
            long doneEntries = processedEntries.get();
            int percent;
            if ("SUCCESS".equals(state)) {
                percent = 100;
            } else if (totalBytes > 0) {
                percent = (int) Math.max(0, Math.min(99, doneBytes * 100 / totalBytes));
            } else if (totalEntries > 0) {
                percent = (int) Math.max(0, Math.min(99, doneEntries * 100 / totalEntries));
            } else {
                percent = 0;
            }
            return new ExtractTaskView(id, state, root, sourcePath, targetName, totalEntries, doneEntries,
                    totalBytes, doneBytes, percent, elapsed, result, error);
        }
    }

    private static final class Counters {
        long entries;
        long files;
        long bytes;
    }

    private static final class TreeStats {
        long entries;
        long files;
        long bytes;
    }

    private record SevenZipOutput(int exitCode, String output) {
    }

    private record ParseListingResult(boolean symlink, long entries, long totalBytes) {
    }

    public record ExtractResult(String root, String sourcePath, String targetPath, String targetName,
                                long fileCount, long totalBytes, String engine) {
    }

    public record ExtractTaskView(String taskId, String state, String root, String sourcePath, String targetName,
                                  long totalEntries, long processedEntries, long totalBytes, long processedBytes,
                                  int percent, long elapsedMillis, ExtractResult result, String error) {
    }
}
