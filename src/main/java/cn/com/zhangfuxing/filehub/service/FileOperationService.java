package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.ConflictException;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.ForbiddenException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.util.FileTypes;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * 文件管理基础操作：重命名、移动（支持跨共享目录/跨存储卷）、复制（支持目录递归与跨共享目录）。
 * 移动/重命名/复制后原路径的缩略图与视频封面元数据必须失效，新路径由后续访问重新生成。
 * <p>
 * 大目录的移动/复制通过后台任务执行（{@link #startTransfer}）：任务立即返回，客户端轮询进度，
 * 支持取消与分项结果；若复制/移动中途失败或取消，临时暂存目录会被清理，不留下半成品。
 * 同卷移动直接使用原子重命名，仅批量失效旧路径的缩略图元数据，不遍历目录内文件。
 */
@Service
public class FileOperationService {

    private static final Logger log = LoggerFactory.getLogger(FileOperationService.class);
    private static final int MAX_BATCH_ITEMS = 500;
    private static final int MAX_NAME_LENGTH = 255;
    private static final int COPY_BUFFER_SIZE = 1024 * 1024;
    private static final int MAX_RETAINED_TASKS = 200;
    private static final long TASK_RETENTION_MILLIS = 30L * 60 * 1000;
    private static final String TRANSFER_STAGING_PREFIX = ".file-hub-transfer-";

    private final RootPathRegistry rootPathRegistry;
    private final VideoThumbnailService videoThumbnailService;
    private final ImageThumbnailService imageThumbnailService;
    private final FavoriteService favoriteService;
    private final ConcurrentHashMap<String, TransferTask> transferTasks = new ConcurrentHashMap<>();
    private final ExecutorService transferExecutor = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "file-transfer-worker");
        thread.setDaemon(true);
        return thread;
    });

    public FileOperationService(RootPathRegistry rootPathRegistry,
                                VideoThumbnailService videoThumbnailService,
                                ImageThumbnailService imageThumbnailService,
                                FavoriteService favoriteService) {
        this.rootPathRegistry = rootPathRegistry;
        this.videoThumbnailService = videoThumbnailService;
        this.imageThumbnailService = imageThumbnailService;
        this.favoriteService = favoriteService;
    }

    @PreDestroy
    public void shutdown() {
        transferExecutor.shutdownNow();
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
            boolean directory = Files.isDirectory(source);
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
                invalidateMetadata(rootName, oldRelative, directory);
            } else {
                try {
                    Files.move(source, target);
                } catch (IOException e) {
                    throw new IllegalStateException("重命名失败: " + e.getMessage(), e);
                }
                invalidateMetadata(rootName, oldRelative, directory);
            }
            String newRelative = rootPathRegistry.relativePath(rootPath, target);
            try {
                favoriteService.migratePath(rootName, oldRelative, rootName, newRelative);
            } catch (RuntimeException e) {
                log.warn("迁移收藏路径失败 root={} from={} to={}: {}", rootName, oldRelative, newRelative, e.getMessage());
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

    /**
     * 启动后台移动/复制任务并立即返回任务快照；通过 {@link #getTransferTask(String)} 轮询进度与结果。
     * 参数与目标目录校验在提交前同步完成（校验失败直接抛出 400/404）；源条目存在性与冲突在任务中逐项处理。
     */
    public TransferTaskView startTransfer(boolean copy, List<Item> items, String targetRootInput,
                                          String targetPathInput, Consumer<OperationResult> onFinished) {
        validateBatchArguments(items, targetRootInput);
        String targetRootName = targetRootInput.trim();
        String targetPath = targetPathInput == null ? "" : targetPathInput;
        // 同步校验目标共享目录与目标目录存在，避免创建必然失败的任务
        rootPathRegistry.withReadLock(() -> {
            rootPathRegistry.rootPath(targetRootName);
            rootPathRegistry.resolveDirectory(targetRootName, targetPath);
            return null;
        });
        purgeOldTransferTasks();
        TransferTask task = new TransferTask(
                UUID.randomUUID().toString().replace("-", ""), copy, targetRootName, targetPath,
                new ArrayList<>(items));
        transferTasks.put(task.id, task);
        transferExecutor.submit(() -> runTransferTask(task, onFinished));
        return task.toView();
    }

    /** 查询移动/复制任务进度与结果；任务不存在或已过期时返回 null。 */
    public TransferTaskView getTransferTask(String taskId) {
        if (taskId == null || taskId.isBlank()) {
            return null;
        }
        TransferTask task = transferTasks.get(taskId.trim());
        return task == null ? null : task.toView();
    }

    /** 查询任务对应的校验信息（用于轮询/取消时重新校验权限）。 */
    public TransferTaskAccess getTransferTaskAccess(String taskId) {
        if (taskId == null || taskId.isBlank()) {
            return null;
        }
        TransferTask task = transferTasks.get(taskId.trim());
        if (task == null) {
            return null;
        }
        return new TransferTaskAccess(task.copy, task.targetRoot, task.targetPath, task.items);
    }

    /** 请求取消运行中或排队中的移动/复制任务；任务不存在或已过期时返回 null。 */
    public TransferTaskView cancelTransferTask(String taskId) {
        if (taskId == null || taskId.isBlank()) {
            return null;
        }
        TransferTask task = transferTasks.get(taskId.trim());
        if (task == null) {
            return null;
        }
        task.requestCancel();
        return task.toView();
    }

    private void runTransferTask(TransferTask task, Consumer<OperationResult> onFinished) {
        if (!task.isCancelRequested()) {
            task.stage = "PREPARING";
        }
        try {
            rootPathRegistry.withReadLock(() -> {
                executeTransferTask(task);
                return null;
            });
            task.markFinished("SUCCESS", null);
        } catch (TransferCancelledException e) {
            task.markFinished("CANCELLED", "已取消");
            log.info("文件传输任务已取消: copy={}, target={}/{}, task={}",
                    task.copy, task.targetRoot, task.targetPath, task.id);
        } catch (Throwable e) {
            String message;
            if (e instanceof IOException io) {
                message = ioMessage(io);
            } else if (e instanceof RuntimeException runtime) {
                message = errorMessage(runtime);
            } else {
                message = "操作失败";
            }
            task.markFinished("FAILED", message);
            log.warn("文件传输任务失败: copy={}, target={}/{}, task={}, error={}",
                    task.copy, task.targetRoot, task.targetPath, task.id, message);
        } finally {
            if (onFinished != null) {
                try {
                    onFinished.accept(task.resultSnapshot());
                } catch (RuntimeException e) {
                    log.warn("文件传输结果回调执行失败: task={}, error={}", task.id, e.toString());
                }
            }
        }
    }

    private void executeTransferTask(TransferTask task) {
        Path targetRootPath = rootPathRegistry.rootPath(task.targetRoot);
        Path targetDir = rootPathRegistry.resolveDirectory(task.targetRoot, task.targetPath);
        Set<String> usedTargets = new HashSet<>();
        List<PlannedItem> planned = new ArrayList<>();

        // 1) 预校验并统计总量：同卷移动不需要遍历目录内容（重命名是原子的），
        //    复制和跨卷移动先统计文件数/字节数，作为进度分母。
        for (Item item : task.items) {
            checkCancelled(task);
            String itemRoot = normalizedRoot(item);
            String itemPath = normalizedPath(item);
            task.currentName = leafName(itemRoot, itemPath);
            if (itemRoot.isEmpty() || itemPath.isEmpty()) {
                task.addFailed(new FailedItem(itemRoot, itemPath, "BAD_REQUEST", "每个操作项都需要 root 与 path"));
                continue;
            }
            try {
                PlannedItem plan = planItem(itemRoot, itemPath, task.copy, task.targetRoot,
                        targetRootPath, targetDir, usedTargets);
                if (plan.noop()) {
                    task.addCompleted(new CompletedItem(task.targetRoot, plan.targetRelative(),
                            plan.name(), plan.directory()));
                    continue;
                }
                if (task.copy || !plan.sameStore()) {
                    TreeScan scan = scanTree(plan.source(), plan.directory(), task);
                    task.addTotals(scan.entries(), scan.bytes());
                    plan = plan.withTotalsScanned();
                }
                planned.add(plan);
            } catch (TransferCancelledException e) {
                throw e;
            } catch (IOException e) {
                task.addFailed(new FailedItem(itemRoot, itemPath, "OPERATION_FAILED", ioMessage(e)));
            } catch (RuntimeException e) {
                task.addFailed(new FailedItem(itemRoot, itemPath, errorCode(e), errorMessage(e)));
            }
        }

        // 2) 逐项执行：每一项先写入目标目录中的隐藏暂存路径，成功后原子改名为最终名称，
        //    失败/取消只清理暂存，不留下半成品。
        task.currentName = "";
        task.stage = task.copy ? "COPYING" : "MOVING";
        for (PlannedItem plan : planned) {
            checkCancelled(task);
            task.currentName = plan.name();
            ItemProgress progress = new ItemProgress(task);
            try {
                if (task.copy) {
                    task.stage = "COPYING";
                    copyToStaging(plan, task, progress);
                } else {
                    executeMove(plan, task, progress);
                }
                task.addCompleted(new CompletedItem(task.targetRoot, plan.targetRelative(),
                        plan.name(), plan.directory()));
            } catch (TransferCancelledException e) {
                throw e;
            } catch (IOException e) {
                progress.rollback();
                task.addFailed(new FailedItem(plan.itemRoot(), plan.itemPath(), "OPERATION_FAILED", ioMessage(e)));
            } catch (RuntimeException e) {
                progress.rollback();
                task.addFailed(new FailedItem(plan.itemRoot(), plan.itemPath(), errorCode(e), errorMessage(e)));
            }
        }
        task.currentName = "";
    }

    private OperationResult executeBatch(List<Item> items, String targetRootInput, String targetPathInput, boolean copy) {
        validateBatchArguments(items, targetRootInput);
        String targetRootName = targetRootInput.trim();
        Path targetRootPath = rootPathRegistry.rootPath(targetRootName);
        Path targetDir = rootPathRegistry.resolveDirectory(targetRootName, targetPathInput);
        List<CompletedItem> completed = new ArrayList<>();
        List<FailedItem> failed = new ArrayList<>();
        Set<String> usedTargets = new HashSet<>();
        for (Item item : items) {
            String itemRoot = normalizedRoot(item);
            String itemPath = normalizedPath(item);
            if (itemRoot.isEmpty() || itemPath.isEmpty()) {
                failed.add(new FailedItem(itemRoot, itemPath, "BAD_REQUEST", "每个操作项都需要 root 与 path"));
                continue;
            }
            PlannedItem plan;
            try {
                plan = planItem(itemRoot, itemPath, copy, targetRootName, targetRootPath, targetDir, usedTargets);
            } catch (IOException e) {
                failed.add(new FailedItem(itemRoot, itemPath, "OPERATION_FAILED", ioMessage(e)));
                continue;
            } catch (RuntimeException e) {
                failed.add(new FailedItem(itemRoot, itemPath, errorCode(e), errorMessage(e)));
                continue;
            }
            try {
                if (!plan.noop()) {
                    if (copy) {
                        copyTree(plan.source(), plan.target(), plan.directory(), null, new ItemProgress(null));
                    } else {
                        executeMove(plan, null, new ItemProgress(null));
                    }
                }
                completed.add(new CompletedItem(targetRootName, plan.targetRelative(), plan.name(), plan.directory()));
            } catch (IOException e) {
                failed.add(new FailedItem(itemRoot, itemPath, "OPERATION_FAILED", ioMessage(e)));
            } catch (RuntimeException e) {
                failed.add(new FailedItem(itemRoot, itemPath, errorCode(e), errorMessage(e)));
            }
        }
        return new OperationResult(completed, failed);
    }

    private static void validateBatchArguments(List<Item> items, String targetRootInput) {
        if (items == null || items.isEmpty()) {
            throw new InvalidDownloadRequestException("items 不能为空");
        }
        if (items.size() > MAX_BATCH_ITEMS) {
            throw new InvalidDownloadRequestException("单次批量操作最多 " + MAX_BATCH_ITEMS + " 项");
        }
        if (targetRootInput == null || targetRootInput.isBlank()) {
            throw new InvalidDownloadRequestException("目标共享目录不能为空");
        }
    }

    /**
     * 校验单个操作项并计算源/目标路径（不做传输）。校验失败抛出对应运行时异常。
     */
    private PlannedItem planItem(String itemRoot, String itemPath, boolean copy, String targetRootName,
                                 Path targetRootPath, Path targetDir, Set<String> usedTargets) throws IOException {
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
        boolean noop = target.equals(source);
        if (noop) {
            if (copy) {
                throw new ConflictException("目标位置已存在同名文件或目录: " + name);
            }
            return new PlannedItem(itemRoot, itemPath, source, targetRootPath, targetDir, target,
                    targetRootName, targetRelative, sourceRelative, name, directory, true, false, false);
        }
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            throw new ConflictException("目标位置已存在同名文件或目录: " + name);
        }
        boolean sameStore = !copy && isSameStore(source, targetDir);
        return new PlannedItem(itemRoot, itemPath, source, targetRootPath, targetDir, target,
                targetRootName, targetRelative, sourceRelative, name, directory, false, sameStore, false);
    }

    private static boolean isSameStore(Path source, Path targetDir) {
        try {
            return Files.getFileStore(source).equals(Files.getFileStore(targetDir));
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * 执行移动：同卷优先原子重命名；跨卷（或重命名失败但源仍在）复制到暂存、改名并删除源。
     */
    private void executeMove(PlannedItem plan, TransferTask task, ItemProgress progress) throws IOException {
        if (plan.sameStore()) {
            try {
                Files.move(plan.source(), plan.target());
                invalidateMetadata(plan.itemRoot(), plan.sourceRelative(), plan.directory());
                migrateFavorites(plan);
                return;
            } catch (IOException moveError) {
                if (!Files.exists(plan.source(), LinkOption.NOFOLLOW_LINKS)) {
                    throw moveError;
                }
                // 同卷判断失败或其他可降级错误：退回逐字节复制，并为后台任务补上进度总量
                if (task != null && !plan.totalsScanned()) {
                    TreeScan scan = scanTree(plan.source(), plan.directory(), task);
                    task.addTotals(scan.entries(), scan.bytes());
                }
            }
        }
        copyToStaging(plan, task, progress);
        if (task != null) {
            task.stage = "DELETING";
        }
        deleteSourceAfterCopy(plan);
        invalidateMetadata(plan.itemRoot(), plan.sourceRelative(), plan.directory());
        migrateFavorites(plan);
    }

    /** 移动完成后同步迁移收藏路径（失败不影响主流程）。 */
    private void migrateFavorites(PlannedItem plan) {
        try {
            favoriteService.migratePath(plan.itemRoot(), plan.sourceRelative(),
                    plan.targetRootName(), plan.targetRelative());
        } catch (RuntimeException e) {
            log.warn("迁移收藏路径失败 root={} from={} to={}/{}: {}",
                    plan.itemRoot(), plan.sourceRelative(), plan.targetRootName(), plan.targetRelative(),
                    e.getMessage());
        }
    }

    private void copyToStaging(PlannedItem plan, TransferTask task, ItemProgress progress) throws IOException {
        Path staging = plan.targetDir().resolve(TRANSFER_STAGING_PREFIX + UUID.randomUUID());
        boolean moved = false;
        try {
            copyTree(plan.source(), staging, plan.directory(), task, progress);
            if (Files.exists(plan.target(), LinkOption.NOFOLLOW_LINKS)) {
                throw new ConflictException("目标位置已存在同名文件或目录: " + plan.name());
            }
            try {
                Files.move(staging, plan.target());
            } catch (FileAlreadyExistsException | DirectoryNotEmptyException e) {
                throw new ConflictException("目标位置已存在同名文件或目录: " + plan.name());
            } catch (IOException e) {
                if (Files.exists(plan.target(), LinkOption.NOFOLLOW_LINKS)) {
                    throw new ConflictException("目标位置已存在同名文件或目录: " + plan.name());
                }
                throw e;
            }
            moved = true;
        } finally {
            if (!moved) {
                deleteQuietly(staging);
            }
        }
    }

    private void deleteSourceAfterCopy(PlannedItem plan) throws IOException {
        try {
            deletePath(plan.source());
        } catch (IOException e) {
            // 不删除目标：源可能已被部分删除，删除目标会造成数据丢失；保留完整目标并明确报错。
            throw new IOException("已复制到目标位置，但删除源文件失败：" + ioMessage(e)
                    + "（目标文件已完整保留，请检查后手动清理源）", e);
        }
    }

    /**
     * 复制单个文件或目录到 target；失败或取消时清理已写入的 target，避免留下半成品。
     */
    private void copyTree(Path source, Path target, boolean directory, TransferTask task, ItemProgress progress)
            throws IOException {
        try {
            if (!directory) {
                copySingleFile(source, target, task, progress);
                progress.addEntry();
                return;
            }
            Files.walkFileTree(source, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    checkCancelled(task);
                    Path dest = dir.equals(source) ? target : target.resolve(source.relativize(dir).toString());
                    Files.createDirectories(dest);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    checkCancelled(task);
                    if (attrs.isSymbolicLink()) {
                        return FileVisitResult.CONTINUE;
                    }
                    Path dest = target.resolve(source.relativize(file).toString());
                    copySingleFile(file, dest, task, progress);
                    progress.addEntry();
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                    throw exc;
                }
            });
        } catch (IOException | RuntimeException e) {
            deleteQuietly(target);
            throw e;
        }
    }

    private static void copySingleFile(Path source, Path target, TransferTask task, ItemProgress progress)
            throws IOException {
        try (FileChannel in = FileChannel.open(source, StandardOpenOption.READ);
             FileChannel out = FileChannel.open(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            ByteBuffer buffer = ByteBuffer.allocateDirect(COPY_BUFFER_SIZE);
            while (true) {
                checkCancelled(task);
                buffer.clear();
                int read = in.read(buffer);
                if (read < 0) {
                    break;
                }
                if (read == 0) {
                    continue;
                }
                buffer.flip();
                while (buffer.hasRemaining()) {
                    out.write(buffer);
                }
                progress.addBytes(read);
            }
        }
        try {
            Files.setLastModifiedTime(target, Files.getLastModifiedTime(source));
        } catch (IOException ignored) {
            // 修改时间保留失败不影响内容复制
        }
    }

    private static TreeScan scanTree(Path source, boolean directory, TransferTask task) throws IOException {
        if (!directory) {
            BasicFileAttributes attrs = Files.readAttributes(
                    source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return new TreeScan(1, attrs.isRegularFile() ? attrs.size() : 0);
        }
        TreeScanCounter counter = new TreeScanCounter();
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                checkCancelled(task);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                checkCancelled(task);
                if (attrs.isSymbolicLink()) {
                    return FileVisitResult.CONTINUE;
                }
                counter.entries++;
                if (attrs.isRegularFile()) {
                    counter.bytes += attrs.size();
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path file, IOException exc) throws IOException {
                throw exc;
            }
        });
        return new TreeScan(counter.entries, counter.bytes);
    }

    private static void checkCancelled(TransferTask task) {
        if (Thread.currentThread().isInterrupted() || (task != null && task.isCancelRequested())) {
            throw new TransferCancelledException();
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

    private void invalidateMetadata(String rootName, String relative, boolean directory) {
        if (relative == null || relative.isEmpty()) {
            return;
        }
        if (directory) {
            videoThumbnailService.deleteMetadataTree(rootName, relative);
            imageThumbnailService.deleteMetadataTree(rootName, relative);
        } else {
            videoThumbnailService.deleteMetadata(rootName, relative);
            imageThumbnailService.deleteMetadata(rootName, relative);
        }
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

    private static String normalizedRoot(Item item) {
        return item == null || item.root() == null ? "" : item.root().trim();
    }

    private static String normalizedPath(Item item) {
        return item == null || item.path() == null ? "" : item.path().trim();
    }

    private static String leafName(String itemRoot, String itemPath) {
        if (itemPath == null || itemPath.isEmpty()) {
            return itemRoot == null ? "" : itemRoot;
        }
        String normalized = itemPath.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        return slash >= 0 ? normalized.substring(slash + 1) : normalized;
    }

    private static String ioMessage(IOException e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? "操作失败" : message;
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

    private void purgeOldTransferTasks() {
        long now = System.currentTimeMillis();
        transferTasks.entrySet().removeIf(entry -> {
            TransferTask task = entry.getValue();
            return task.finishedAt > 0 && now - task.finishedAt > TASK_RETENTION_MILLIS;
        });
        if (transferTasks.size() >= MAX_RETAINED_TASKS) {
            transferTasks.values().stream()
                    .filter(t -> t.finishedAt > 0)
                    .sorted((a, b) -> Long.compare(a.finishedAt, b.finishedAt))
                    .limit(Math.max(1, transferTasks.size() - MAX_RETAINED_TASKS + 1))
                    .forEach(t -> transferTasks.remove(t.id));
        }
    }

    private static final class TransferTask {
        private final String id;
        private final boolean copy;
        private final String targetRoot;
        private final String targetPath;
        private final List<Item> items;
        private final long createdAt = System.currentTimeMillis();
        private final AtomicInteger succeededItems = new AtomicInteger();
        private final AtomicInteger failedItems = new AtomicInteger();
        private final AtomicLong totalEntries = new AtomicLong();
        private final AtomicLong totalBytes = new AtomicLong();
        private final AtomicLong processedEntries = new AtomicLong();
        private final AtomicLong processedBytes = new AtomicLong();
        private final List<CompletedItem> completed = new ArrayList<>();
        private final List<FailedItem> failed = new ArrayList<>();
        private volatile String state = "RUNNING";
        private volatile String stage = "QUEUED";
        private volatile String currentName = "";
        private volatile long finishedAt;
        private volatile String error;
        private volatile boolean cancelRequested;

        private TransferTask(String id, boolean copy, String targetRoot, String targetPath, List<Item> items) {
            this.id = id;
            this.copy = copy;
            this.targetRoot = targetRoot;
            this.targetPath = targetPath;
            this.items = items;
        }

        synchronized void addCompleted(CompletedItem item) {
            completed.add(item);
            succeededItems.incrementAndGet();
        }

        synchronized void addFailed(FailedItem item) {
            failed.add(item);
            failedItems.incrementAndGet();
        }

        synchronized OperationResult resultSnapshot() {
            return new OperationResult(List.copyOf(completed), List.copyOf(failed));
        }

        void addTotals(long entries, long bytes) {
            if (entries > 0) {
                totalEntries.addAndGet(entries);
            }
            if (bytes > 0) {
                totalBytes.addAndGet(bytes);
            }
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

        void adjustProcessedBytes(long delta) {
            if (delta != 0) {
                processedBytes.updateAndGet(value -> Math.max(0, value + delta));
            }
        }

        void adjustProcessedEntries(long delta) {
            if (delta != 0) {
                processedEntries.updateAndGet(value -> Math.max(0, value + delta));
            }
        }

        void markFinished(String state, String error) {
            this.error = error;
            this.currentName = "";
            this.stage = "DONE";
            this.finishedAt = System.currentTimeMillis();
            this.state = state;
        }

        void requestCancel() {
            if (finishedAt > 0) {
                return;
            }
            cancelRequested = true;
        }

        boolean isCancelRequested() {
            return cancelRequested;
        }

        TransferTaskView toView() {
            String currentState = state;
            long finished = finishedAt;
            long elapsed = Math.max(0, (finished > 0 ? finished : System.currentTimeMillis()) - createdAt);
            long totalBytesValue = totalBytes.get();
            long processedBytesValue = processedBytes.get();
            long totalEntriesValue = totalEntries.get();
            long processedEntriesValue = processedEntries.get();
            int succeeded = succeededItems.get();
            int failedCount = failedItems.get();
            int totalItemsValue = items.size();
            int processedItemsValue = Math.min(totalItemsValue, succeeded + failedCount);
            int percent;
            if ("SUCCESS".equals(currentState)) {
                percent = 100;
            } else if (totalBytesValue > 0) {
                percent = (int) Math.max(0, Math.min(99, processedBytesValue * 100 / totalBytesValue));
            } else if (totalEntriesValue > 0) {
                percent = (int) Math.max(0, Math.min(99, processedEntriesValue * 100 / totalEntriesValue));
            } else if (totalItemsValue > 0) {
                percent = Math.max(0, Math.min(99, processedItemsValue * 100 / totalItemsValue));
            } else {
                percent = 0;
            }
            OperationResult snapshot = finished > 0 ? resultSnapshot() : null;
            return new TransferTaskView(id, currentState, copy, targetRoot, targetPath, stage, currentName,
                    totalItemsValue, processedItemsValue, succeeded, failedCount,
                    totalEntriesValue, processedEntriesValue, totalBytesValue, processedBytesValue,
                    percent, elapsed, snapshot, error);
        }
    }

    private static final class ItemProgress {
        private final TransferTask task;
        private long bytes;
        private long entries;

        private ItemProgress(TransferTask task) {
            this.task = task;
        }

        void addBytes(long amount) {
            if (amount <= 0) {
                return;
            }
            bytes += amount;
            if (task != null) {
                task.addProcessedBytes(amount);
            }
        }

        void addEntry() {
            entries++;
            if (task != null) {
                task.addProcessedEntries(1);
            }
        }

        void rollback() {
            if (task != null) {
                if (bytes > 0) {
                    task.adjustProcessedBytes(-bytes);
                }
                if (entries > 0) {
                    task.adjustProcessedEntries(-entries);
                }
            }
            bytes = 0;
            entries = 0;
        }
    }

    private static final class TreeScanCounter {
        long entries;
        long bytes;
    }

    private record TreeScan(long entries, long bytes) {
    }

    private record PlannedItem(String itemRoot, String itemPath, Path source, Path targetRootPath, Path targetDir,
                               Path target, String targetRootName, String targetRelative, String sourceRelative,
                               String name, boolean directory, boolean noop, boolean sameStore,
                               boolean totalsScanned) {
        PlannedItem withTotalsScanned() {
            return new PlannedItem(itemRoot, itemPath, source, targetRootPath, targetDir, target, targetRootName,
                    targetRelative, sourceRelative, name, directory, noop, sameStore, true);
        }
    }

    private static final class TransferCancelledException extends RuntimeException {
        private TransferCancelledException() {
            super("传输已取消");
        }
    }

    public record Item(String root, String path) {
    }

    public record CompletedItem(String root, String path, String name, boolean directory) {
    }

    public record FailedItem(String root, String path, String code, String message) {
    }

    public record OperationResult(List<CompletedItem> completed, List<FailedItem> failed) {
    }

    public record TransferTaskAccess(boolean copy, String targetRoot, String targetPath, List<Item> items) {
    }

    public record TransferTaskView(String taskId, String state, boolean copy, String targetRoot, String targetPath,
                                   String stage, String currentName,
                                   int totalItems, int processedItems, int succeededItems, int failedItems,
                                   long totalEntries, long processedEntries, long totalBytes, long processedBytes,
                                   int percent, long elapsedMillis, OperationResult result, String error) {
    }
}
