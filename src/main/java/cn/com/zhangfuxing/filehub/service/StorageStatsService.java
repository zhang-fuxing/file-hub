package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.util.FileTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * 存储面板统计：遍历各共享目录计算总占用、文件/目录数、按类型分布、回收站占用、所在磁盘剩余空间与最大文件。
 * 统计结果按 file-hub.storage.cache-seconds 缓存（默认 60 秒），refresh=true 时强制重算。
 * 遍历时跳过各共享根目录下的 .file-hub（回收站等内部目录），回收站单独统计。
 */
@Service
public class StorageStatsService {

    private static final Logger log = LoggerFactory.getLogger(StorageStatsService.class);

    private static final int MAX_LARGEST_FILES = 10;
    private static final String INTERNAL_DIR = ".file-hub";
    private static final List<String> TYPE_ORDER = List.of(
            FileTypes.IMAGE, FileTypes.VIDEO, FileTypes.AUDIO, FileTypes.DOCUMENT, FileTypes.ARCHIVE, FileTypes.OTHER);

    private final RootPathRegistry rootPathRegistry;
    private final FileHubProperties properties;
    private final Object lock = new Object();
    private volatile Cached cached;

    public StorageStatsService(RootPathRegistry rootPathRegistry, FileHubProperties properties) {
        this.rootPathRegistry = rootPathRegistry;
        this.properties = properties;
    }

    public Overview overview(boolean refresh) {
        long now = System.currentTimeMillis();
        Cached current = cached;
        if (!refresh && current != null && now < current.expiresAt()) {
            return current.overview();
        }
        synchronized (lock) {
            now = System.currentTimeMillis();
            current = cached;
            if (!refresh && current != null && now < current.expiresAt()) {
                return current.overview();
            }
            Overview overview = compute();
            int cacheSeconds = Math.max(0, properties.getStorage().getCacheSeconds());
            cached = new Cached(overview, now + cacheSeconds * 1000L);
            return overview;
        }
    }

    private Overview compute() {
        List<RootStats> roots = new ArrayList<>();
        Map<String, long[]> totalTypes = emptyTypes();
        long totalSize = 0;
        long totalFiles = 0;
        long totalDirectories = 0;
        long totalTrashSize = 0;
        long totalTrashFiles = 0;
        PriorityQueue<FileInfo> largest = new PriorityQueue<>(Comparator.comparingLong(FileInfo::size));

        for (RootPathRegistry.RootInfo info : rootPathRegistry.rootInfos()) {
            String name = info.name();
            Path rootPath = rootPathRegistry.findRootPath(name).orElse(null);
            if (rootPath == null || !Files.isDirectory(rootPath)) {
                roots.add(new RootStats(name, info.path(), false, 0, 0, 0, 0, 0, 0, 0, typeStats(emptyTypes())));
                continue;
            }
            Map<String, long[]> types = emptyTypes();
            long[] counter = new long[2]; // 0 = files, 1 = directories
            long[] size = new long[1];
            String rootName = name;
            try {
                Files.walkFileTree(rootPath, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        if (dir.equals(rootPath)) {
                            return FileVisitResult.CONTINUE;
                        }
                        if (dir.getParent() != null && dir.getParent().equals(rootPath)
                                && INTERNAL_DIR.equals(dir.getFileName().toString())) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        counter[1]++;
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (!attrs.isRegularFile()) {
                            return FileVisitResult.CONTINUE;
                        }
                        long fileSize = attrs.size();
                        counter[0]++;
                        size[0] += fileSize;
                        String fileName = file.getFileName() == null ? "" : file.getFileName().toString();
                        String type = FileTypes.classify(fileName, false);
                        long[] bucket = types.computeIfAbsent(type, k -> new long[2]);
                        bucket[0]++;
                        bucket[1] += fileSize;
                        addLargest(largest, new FileInfo(rootName, relative(rootPath, file), fileName,
                                fileSize, type));
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                        log.debug("存储统计跳过不可访问路径：{}", file);
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                log.warn("统计共享目录失败：root={}，error={}", name, e.getMessage());
            }

            long[] trash = new long[2]; // 0 = files, 1 = size
            Path trashDir = rootPath.resolve(INTERNAL_DIR).resolve("trash");
            if (Files.isDirectory(trashDir)) {
                try {
                    Files.walkFileTree(trashDir, new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            if (attrs.isRegularFile()) {
                                trash[0]++;
                                trash[1] += attrs.size();
                            }
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException exc) {
                            return FileVisitResult.CONTINUE;
                        }
                    });
                } catch (IOException e) {
                    log.debug("统计回收站失败：root={}，error={}", name, e.getMessage());
                }
            }

            long freeSpace = 0;
            long totalSpace = 0;
            try {
                FileStore store = Files.getFileStore(rootPath);
                freeSpace = store.getUsableSpace();
                totalSpace = store.getTotalSpace();
            } catch (IOException e) {
                log.debug("读取磁盘空间失败：root={}，error={}", name, e.getMessage());
            }

            roots.add(new RootStats(name, info.path(), true, size[0], counter[0], counter[1],
                    trash[1], trash[0], freeSpace, totalSpace, typeStats(types)));

            totalSize += size[0];
            totalFiles += counter[0];
            totalDirectories += counter[1];
            totalTrashSize += trash[1];
            totalTrashFiles += trash[0];
            for (Map.Entry<String, long[]> entry : types.entrySet()) {
                long[] target = totalTypes.computeIfAbsent(entry.getKey(), k -> new long[2]);
                target[0] += entry.getValue()[0];
                target[1] += entry.getValue()[1];
            }
        }

        List<FileInfo> largestFiles = new ArrayList<>(largest);
        largestFiles.sort(Comparator.comparingLong(FileInfo::size).reversed());
        Totals totals = new Totals(totalSize, totalFiles, totalDirectories, totalTrashSize, totalTrashFiles,
                typeStats(totalTypes));
        return new Overview(Instant.now(), totals, roots, largestFiles);
    }

    private static void addLargest(PriorityQueue<FileInfo> queue, FileInfo candidate) {
        if (candidate.size() <= 0) {
            return;
        }
        if (queue.size() < MAX_LARGEST_FILES) {
            queue.add(candidate);
            return;
        }
        FileInfo smallest = queue.peek();
        if (smallest != null && candidate.size() > smallest.size()) {
            queue.poll();
            queue.add(candidate);
        }
    }

    private static String relative(Path root, Path file) {
        try {
            return root.relativize(file).toString().replace('\\', '/');
        } catch (RuntimeException e) {
            return file.getFileName() == null ? "" : file.getFileName().toString();
        }
    }

    private static Map<String, long[]> emptyTypes() {
        Map<String, long[]> map = new LinkedHashMap<>();
        for (String type : TYPE_ORDER) {
            map.put(type, new long[2]);
        }
        return map;
    }

    private static Map<String, TypeStat> typeStats(Map<String, long[]> raw) {
        Map<String, TypeStat> result = new LinkedHashMap<>();
        for (String type : TYPE_ORDER) {
            long[] bucket = raw.getOrDefault(type, new long[2]);
            result.put(type, new TypeStat(bucket[0], bucket[1]));
        }
        return result;
    }

    private record Cached(Overview overview, long expiresAt) {
    }

    public record Overview(Instant generatedAt, Totals totals, List<RootStats> roots,
                           List<FileInfo> largestFiles) {
    }

    public record Totals(long size, long files, long directories, long trashSize, long trashFiles,
                         Map<String, TypeStat> types) {
    }

    public record RootStats(String root, String path, boolean available, long size, long files, long directories,
                            long trashSize, long trashFiles, long freeSpace, long totalSpace,
                            Map<String, TypeStat> types) {
    }

    public record TypeStat(long count, long size) {
    }

    public record FileInfo(String root, String path, String name, long size, String type) {
    }
}
