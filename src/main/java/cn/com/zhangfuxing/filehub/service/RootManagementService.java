package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import cn.com.zhangfuxing.filehub.config.DynamicRootFileStore;
import cn.com.zhangfuxing.filehub.config.DynamicRootSpec;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.ForbiddenException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.exception.OperationFailedException;
import cn.com.zhangfuxing.filehub.store.DownloadLinkStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 动态共享目录的增删改管理。
 * application.yml 中的静态目录只读；动态目录变更时按以下顺序执行：
 * 校验并规划全部配置 -> 删除旧下载映射 -> 清理旧目录内未完成上传临时文件 -> 原子写配置文件 -> 切换内存目录快照。
 * 整个过程持有 RootPathRegistry 写锁，阻塞新的登记、打开、浏览和上传操作；已开始的下载流不受影响。
 */
@Service
public class RootManagementService {

    private static final Logger log = LoggerFactory.getLogger(RootManagementService.class);

    private final RootPathRegistry rootPathRegistry;
    private final DownloadLinkStore downloadLinkStore;
    private final UploadService uploadService;
    private final VideoThumbnailService videoThumbnailService;
    private final ImageThumbnailService imageThumbnailService;
    private final AuthService authService;

    public RootManagementService(RootPathRegistry rootPathRegistry,
                                 DownloadLinkStore downloadLinkStore,
                                 UploadService uploadService,
                                 VideoThumbnailService videoThumbnailService,
                                 ImageThumbnailService imageThumbnailService,
                                 AuthService authService) {
        this.rootPathRegistry = rootPathRegistry;
        this.downloadLinkStore = downloadLinkStore;
        this.uploadService = uploadService;
        this.videoThumbnailService = videoThumbnailService;
        this.imageThumbnailService = imageThumbnailService;
        this.authService = authService;
    }

    public RootOptions options() {
        return new RootOptions(rootPathRegistry.isDynamicEnabled(), rootPathRegistry.dynamicRootsFile());
    }

    public RootChangeResult add(String name, String path, String missingPolicy) {
        requireDynamicEnabled();
        return rootPathRegistry.withWriteLock(() -> {
            List<DynamicRootSpec> specs = new ArrayList<>(rootPathRegistry.currentDynamicSpecs());
            specs.add(new DynamicRootSpec(name, path, normalizePolicy(missingPolicy)));
            RootPathRegistry.DynamicRootsPlan plan =
                    rootPathRegistry.planDynamicRoots(specs, name == null ? null : name.trim());

            saveConfig(plan);
            rootPathRegistry.applyDynamicRoots(plan);

            String normalizedName = plan.specs().get(plan.specs().size() - 1).name();
            RootPathRegistry.RootInfo info = rootPathRegistry.findRootInfo(normalizedName).orElse(null);
            log.info("动态共享目录新增成功: root={}, path={}, missingPolicy={}",
                    normalizedName, info == null ? path : info.path(), info == null ? null : info.missingPolicy());
            return new RootChangeResult(normalizedName, "created", info, 0, 0, List.of());
        });
    }

    public RootChangeResult update(String name, String path, String missingPolicy) {
        requireDynamicEnabled();
        String rootName = name == null ? "" : name.trim();
        if (rootName.isEmpty()) {
            throw new InvalidDownloadRequestException("共享目录名称不能为空");
        }
        if (rootPathRegistry.isStaticRootName(rootName)) {
            throw new ForbiddenException("静态共享目录由 application.yml 配置，不允许修改: " + rootName);
        }
        return rootPathRegistry.withWriteLock(() -> {
            List<DynamicRootSpec> specs = new ArrayList<>(rootPathRegistry.currentDynamicSpecs());
            int index = indexOfSpec(specs, rootName);
            if (index < 0) {
                throw new DownloadLinkNotFoundException("共享目录不存在: " + rootName);
            }
            DynamicRootSpec oldSpec = specs.get(index);
            Path oldActivePath = rootPathRegistry.findRootPath(rootName).orElse(null);
            Path oldConfiguredPath = configuredPath(oldSpec.path());
            specs.set(index, new DynamicRootSpec(rootName, path, normalizePolicy(missingPolicy)));

            RootPathRegistry.DynamicRootsPlan plan = rootPathRegistry.planDynamicRoots(specs, rootName);
            int invalidatedLinks = downloadLinkStore.deleteByRoot(rootName);
            UploadService.DiscardResult cleanup = cleanupOldUploads(oldActivePath, oldConfiguredPath);

            saveConfig(plan);
            rootPathRegistry.applyDynamicRoots(plan);
            int removedThumbnails = videoThumbnailService.deleteByRoot(rootName)
                    + imageThumbnailService.deleteByRoot(rootName);

            RootPathRegistry.RootInfo info = rootPathRegistry.findRootInfo(rootName).orElse(null);
            log.info("动态共享目录修改成功: root={}, oldPath={}, newPath={}, invalidatedLinks={}, removedUploadSessions={}, removedThumbnails={}",
                    rootName, oldActivePath == null ? oldConfiguredPath : oldActivePath,
                    info == null ? path : info.path(), invalidatedLinks, cleanup.removedSessions(),
                    removedThumbnails);
            return new RootChangeResult(rootName, "updated", info, invalidatedLinks,
                    cleanup.removedSessions(), cleanup.warnings());
        });
    }

    public RootChangeResult delete(String name) {
        requireDynamicEnabled();
        String rootName = name == null ? "" : name.trim();
        if (rootName.isEmpty()) {
            throw new InvalidDownloadRequestException("共享目录名称不能为空");
        }
        if (rootPathRegistry.isStaticRootName(rootName)) {
            throw new ForbiddenException("静态共享目录由 application.yml 配置，不允许删除: " + rootName);
        }
        return rootPathRegistry.withWriteLock(() -> {
            List<DynamicRootSpec> specs = new ArrayList<>(rootPathRegistry.currentDynamicSpecs());
            int index = indexOfSpec(specs, rootName);
            if (index < 0) {
                throw new DownloadLinkNotFoundException("共享目录不存在: " + rootName);
            }
            DynamicRootSpec oldSpec = specs.remove(index);
            Path oldActivePath = rootPathRegistry.findRootPath(rootName).orElse(null);
            Path oldConfiguredPath = configuredPath(oldSpec.path());

            RootPathRegistry.DynamicRootsPlan plan = rootPathRegistry.planDynamicRoots(specs, null);
            int invalidatedLinks = downloadLinkStore.deleteByRoot(rootName);
            UploadService.DiscardResult cleanup = cleanupOldUploads(oldActivePath, oldConfiguredPath);

            saveConfig(plan);
            rootPathRegistry.applyDynamicRoots(plan);
            authService.removeRootPermissions(rootName);
            int removedThumbnails = videoThumbnailService.deleteByRoot(rootName)
                    + imageThumbnailService.deleteByRoot(rootName);

            log.info("动态共享目录删除成功: root={}, path={}, invalidatedLinks={}, removedUploadSessions={}, removedThumbnails={}",
                    rootName, oldActivePath == null ? oldConfiguredPath : oldActivePath,
                    invalidatedLinks, cleanup.removedSessions(), removedThumbnails);
            return new RootChangeResult(rootName, "deleted", null, invalidatedLinks,
                    cleanup.removedSessions(), cleanup.warnings());
        });
    }

    private void requireDynamicEnabled() {
        if (!rootPathRegistry.isDynamicEnabled()) {
            throw new ForbiddenException("动态共享目录功能未启用，请先在 application.yml 中开启 file-hub.dynamic-roots.enabled");
        }
    }

    private void saveConfig(RootPathRegistry.DynamicRootsPlan plan) {
        DynamicRootFileStore store = rootPathRegistry.dynamicRootFileStore();
        if (store == null) {
            throw new ForbiddenException("动态共享目录功能未启用");
        }
        try {
            store.save(plan.specs());
        } catch (RuntimeException e) {
            throw new OperationFailedException("保存动态共享目录配置失败: " + e.getMessage(), e);
        }
    }

    private UploadService.DiscardResult cleanupOldUploads(Path oldActivePath, Path oldConfiguredPath) {
        Path target = oldActivePath != null ? oldActivePath : oldConfiguredPath;
        if (target == null) {
            return new UploadService.DiscardResult(0, List.of());
        }
        return uploadService.discardSessionsForRoot(target);
    }

    private static Path configuredPath(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        try {
            return Path.of(path.trim()).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static int indexOfSpec(List<DynamicRootSpec> specs, String name) {
        for (int i = 0; i < specs.size(); i++) {
            DynamicRootSpec spec = specs.get(i);
            if (spec.name() != null && name.equals(spec.name().trim())) {
                return i;
            }
        }
        return -1;
    }

    private static String normalizePolicy(String missingPolicy) {
        return missingPolicy == null || missingPolicy.isBlank() ? "fail" : missingPolicy.trim();
    }

    public record RootOptions(boolean dynamicEnabled, String dynamicRootsFile) {
    }

    public record RootChangeResult(String name, String action, RootPathRegistry.RootInfo root,
                                   int invalidatedLinks, int removedUploadSessions, List<String> warnings) {
    }
}