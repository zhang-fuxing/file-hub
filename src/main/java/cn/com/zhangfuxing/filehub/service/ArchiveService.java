package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import org.springframework.stereotype.Service;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 多选批量下载：把选中的文件/目录流式打包为 ZIP，不落临时文件。
 * 多个共享目录混合打包时顶层加共享目录名前缀，避免同名冲突；目录递归包含子文件（不跟随符号链接）。
 */
@Service
public class ArchiveService {

    public static final int MAX_ITEMS = 500;
    private static final int MAX_FILES = 5000;
    private static final DateTimeFormatter NAME_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final RootPathRegistry rootPathRegistry;

    public ArchiveService(RootPathRegistry rootPathRegistry) {
        this.rootPathRegistry = rootPathRegistry;
    }

    /**
     * 校验并收集待打包的条目清单（全部在写响应前完成，权限由 controller 校验）。
     * allowedRoots 为 null 表示不限制共享目录。
     */
    public List<Entry> plan(List<Item> items, Set<String> allowedRoots) {
        if (items == null || items.isEmpty()) {
            throw new InvalidDownloadRequestException("items 不能为空");
        }
        if (items.size() > MAX_ITEMS) {
            throw new InvalidDownloadRequestException("单次打包最多 " + MAX_ITEMS + " 项");
        }
        Set<String> distinctRoots = new HashSet<>();
        List<ResolvedItem> resolved = new ArrayList<>();
        for (Item item : items) {
            if (item == null || item.root() == null || item.root().isBlank()
                    || item.path() == null || item.path().isBlank()) {
                throw new InvalidDownloadRequestException("每个打包项都需要 root 与 path");
            }
            String rootName = item.root().trim();
            if (allowedRoots != null && !allowedRoots.contains(rootName)) {
                throw new cn.com.zhangfuxing.filehub.exception.ForbiddenException("没有该共享目录的读取权限");
            }
            distinctRoots.add(rootName);
            Path source = rootPathRegistry.resolveExisting(rootName, item.path());
            if (!Files.exists(source)) {
                throw new DownloadLinkNotFoundException("文件或目录不存在");
            }
            resolved.add(new ResolvedItem(rootName, source));
        }
        boolean prefixWithRoot = distinctRoots.size() > 1;
        Set<String> usedTopNames = new HashSet<>();
        List<Entry> entries = new ArrayList<>();
        for (ResolvedItem item : resolved) {
            String baseName = item.source().getFileName() == null
                    ? item.root() : item.source().getFileName().toString();
            String topName = uniqueTopName(prefixWithRoot ? item.root() + "/" + baseName : baseName, usedTopNames);
            if (Files.isDirectory(item.source())) {
                collectDirectory(item.source(), topName, entries);
            } else {
                try {
                    entries.add(new Entry(topName, item.source(), Files.size(item.source())));
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("读取文件失败: " + e.getMessage(), e);
                }
            }
            if (entries.size() > MAX_FILES) {
                throw new InvalidDownloadRequestException("单次打包文件数不能超过 " + MAX_FILES + " 个，请分批下载");
            }
        }
        if (entries.isEmpty()) {
            throw new InvalidDownloadRequestException("所选内容中没有可打包的文件");
        }
        return entries;
    }

    public String archiveName() {
        return "filehub-" + NAME_TIME.format(LocalDateTime.now()) + ".zip";
    }

    /** 流式写出 ZIP；调用方负责设置响应头。 */
    public void write(List<Entry> entries, OutputStream out) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(out, 64 * 1024), StandardCharsets.UTF_8);
        zip.setLevel(Deflater.BEST_SPEED);
        byte[] buffer = new byte[64 * 1024];
        try {
            Set<String> written = new HashSet<>();
            for (Entry entry : entries) {
                String name = sanitizeEntryName(entry.entryName());
                if (name == null || !written.add(name)) {
                    continue;
                }
                ZipEntry zipEntry = new ZipEntry(name);
                zip.putNextEntry(zipEntry);
                try (InputStream in = Files.newInputStream(entry.file())) {
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        if (read > 0) {
                            zip.write(buffer, 0, read);
                        }
                    }
                }
                zip.closeEntry();
            }
        } finally {
            zip.finish();
            zip.flush();
        }
    }

    private static String uniqueTopName(String candidate, Set<String> used) {
        String name = candidate;
        int counter = 2;
        while (!used.add(name.toLowerCase(Locale.ROOT))) {
            name = candidate + " (" + counter + ")";
            counter++;
        }
        return name;
    }

    private static void collectDirectory(Path directory, String topName, List<Entry> entries) {
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (attrs.isSymbolicLink()) {
                        return FileVisitResult.CONTINUE;
                    }
                    String relative = directory.relativize(file).toString().replace('\\', '/');
                    entries.add(new Entry(topName + "/" + relative, file, attrs.size()));
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new IllegalStateException("读取目录失败: " + e.getMessage(), e);
        }
    }

    /** 防止 zip slip：去掉前导斜杠与盘符，拒绝包含 .. 路径段的条目名。 */
    private static String sanitizeEntryName(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String normalized = name.replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (normalized.isEmpty() || normalized.contains(":")) {
            return null;
        }
        for (String segment : normalized.split("/")) {
            if (segment.equals("..") || segment.equals(".") || segment.isEmpty()) {
                return null;
            }
        }
        return normalized;
    }

    private record ResolvedItem(String root, Path source) {
    }

    public record Item(String root, String path) {
    }

    public record Entry(String entryName, Path file, long size) {
    }
}
