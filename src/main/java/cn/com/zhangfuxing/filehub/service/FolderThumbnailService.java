package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.util.NaturalOrder;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 文件夹缩略图封面解析：按名称自然排序找到目录内第一张可解码图片作为文件夹封面。
 * 默认关闭；开启后可选择是否递归查找子目录（直接子文件优先，其次按名称顺序递归子目录）。
 */
@Service
public class FolderThumbnailService {

    public static final Set<String> SUPPORTED_IMAGE_EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif", "bmp");

    private static final long CACHE_TTL_MILLIS = 30_000L;
    private static final int MAX_CACHE_ENTRIES = 1024;

    private final FileHubProperties properties;
    private final Map<Path, CacheEntry> coverCache = new ConcurrentHashMap<>();

    public FolderThumbnailService(FileHubProperties properties) {
        this.properties = properties;
    }

    public boolean isEnabled() {
        return properties.getThumbnail().getFolder().isEnabled();
    }

    public boolean isRecursive() {
        return properties.getThumbnail().getFolder().isRecursive();
    }

    /**
     * 查找文件夹封面图片，找不到时返回空。
     * 命中缓存但图片已被删除时会重新查找，避免返回失效路径。
     */
    public Optional<Path> findCoverImage(Path rootPath, Path folderPath) {
        if (!isEnabled() || rootPath == null || folderPath == null) {
            return Optional.empty();
        }
        Path normalizedRoot = rootPath.toAbsolutePath().normalize();
        Path normalizedFolder = folderPath.toAbsolutePath().normalize();
        long now = System.currentTimeMillis();
        CacheEntry cached = coverCache.get(normalizedFolder);
        if (cached != null && cached.expiresAtMillis() > now) {
            if (cached.cover() == null) {
                return Optional.empty();
            }
            if (Files.isRegularFile(cached.cover())) {
                return Optional.of(cached.cover());
            }
            coverCache.remove(normalizedFolder);
        }
        Optional<Path> found = search(normalizedRoot, normalizedFolder, isRecursive());
        if (coverCache.size() >= MAX_CACHE_ENTRIES) {
            coverCache.clear();
        }
        coverCache.put(normalizedFolder, new CacheEntry(found.orElse(null), now + CACHE_TTL_MILLIS));
        return found;
    }

    public void invalidate(Path folderPath) {
        if (folderPath != null) {
            coverCache.remove(folderPath.toAbsolutePath().normalize());
        }
    }

    /**
     * 统一使用真实路径，避免 Windows 8.3 短路径与 toRealPath() 长路径比较失效。
     */
    private static Path realOrNormalized(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize();
        }
    }

    private Optional<Path> search(Path rootPath, Path folderPath, boolean recursive) {
        if (!folderPath.startsWith(rootPath)) {
            return Optional.empty();
        }
        Path realRoot = realOrNormalized(rootPath);
        List<Path> children = listChildren(folderPath);
        for (Path child : children) {
            if (Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS) && isSupportedImage(child)) {
                return Optional.of(child);
            }
        }
        if (!recursive) {
            return Optional.empty();
        }
        for (Path child : children) {
            if (!Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            try {
                if (!child.toRealPath().startsWith(realRoot)) {
                    continue;
                }
            } catch (IOException e) {
                continue;
            }
            Optional<Path> nested = search(rootPath, child, true);
            if (nested.isPresent()) {
                return nested;
            }
        }
        return Optional.empty();
    }

    private static List<Path> listChildren(Path directory) {
        List<Path> children = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (Path child : stream) {
                Path fileName = child.getFileName();
                if (fileName == null) {
                    continue;
                }
                if (RootPathRegistry.INTERNAL_DIR_NAME.equals(fileName.toString())) {
                    continue;
                }
                children.add(child);
            }
        } catch (IOException e) {
            return children;
        }
        children.sort(Comparator.comparing(child -> child.getFileName().toString(), NaturalOrder.COMPARATOR));
        return children;
    }

    public static boolean isSupportedImage(Path file) {
        Path fileName = file.getFileName();
        if (fileName == null) {
            return false;
        }
        String name = fileName.toString();
        int index = name.lastIndexOf('.');
        if (index < 0 || index == name.length() - 1) {
            return false;
        }
        return SUPPORTED_IMAGE_EXTENSIONS.contains(name.substring(index + 1).toLowerCase(Locale.ROOT));
    }

    private record CacheEntry(Path cover, long expiresAtMillis) {
    }
}
