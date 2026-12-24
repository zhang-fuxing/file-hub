package cn.com.kingshine.downloadservice.config;

import cn.com.kingshine.downloadservice.exception.ConflictException;
import cn.com.kingshine.downloadservice.exception.DownloadLinkNotFoundException;
import cn.com.kingshine.downloadservice.exception.InvalidDownloadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * 共享目录注册表。
 * <p>
 * application.yml 中 download.roots 配置的静态目录启动时解析，运行期只读；
 * 当 download.dynamic-roots.enabled=true 时，额外加载并维护本地配置文件中由管理页面增删改的动态目录。
 * 目录列表通过 volatile 不可变快照发布，修改动态目录时使用读写锁保证链接、上传与目录切换的一致性。
 */
@Component
public class RootPathRegistry {

    /**
     * 共享目录内使用的内部临时目录名（上传临时文件），浏览和文件操作均不可见。
     */
    public static final String INTERNAL_DIR_NAME = ".download-service";

    private static final Logger log = LoggerFactory.getLogger(RootPathRegistry.class);
    private static final Pattern DYNAMIC_NAME_PATTERN = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}_.-]{0,63}");

    private final DownloadProperties properties;
    private final boolean dynamicEnabled;
    private final DynamicRootFileStore dynamicRootFileStore;
    private final Map<String, RootEntry> staticRoots;
    private final Set<String> staticRootNames;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private volatile RootState state;

    public RootPathRegistry(DownloadProperties properties) {
        this.properties = properties;
        this.dynamicEnabled = properties.getDynamicRoots().isEnabled();
        this.dynamicRootFileStore = dynamicEnabled ? new DynamicRootFileStore(properties) : null;

        Set<String> configuredStaticNames = new HashSet<>();
        if (properties.getRoots() != null) {
            for (DownloadProperties.Root root : properties.getRoots()) {
                if (root != null && root.getName() != null && !root.getName().isBlank()) {
                    configuredStaticNames.add(root.getName().trim());
                }
            }
        }
        this.staticRootNames = Collections.unmodifiableSet(configuredStaticNames);

        Map<String, RootEntry> resolvedStatic = resolveStaticRoots(properties);
        this.staticRoots = Collections.unmodifiableMap(resolvedStatic);

        Map<String, RootEntry> allRoots = new LinkedHashMap<>(resolvedStatic);
        List<DynamicRootSpec> dynamicSpecs = List.of();
        if (dynamicEnabled) {
            List<DynamicRootSpec> loaded = dynamicRootFileStore.load();
            try {
                DynamicRootsPlan plan = planDynamicRootsInternal(loaded, null);
                allRoots.putAll(plan.entries);
                dynamicSpecs = plan.specs;
                if (!loaded.isEmpty()) {
                    log.info("已加载动态共享目录配置: file={}, configured={}, active={}",
                            dynamicRootFileStore.filePath(), loaded.size(), plan.entries.size());
                }
            } catch (RuntimeException e) {
                throw new IllegalStateException("加载动态共享目录配置失败: " + e.getMessage(), e);
            }
        }
        if (allRoots.isEmpty()) {
            log.warn("没有可用的共享目录，登记接口将返回参数错误");
        }
        this.state = new RootState(Collections.unmodifiableMap(allRoots), dynamicSpecs);
    }

    private Map<String, RootEntry> resolveStaticRoots(DownloadProperties properties) {
        DownloadProperties.RootMissingPolicy globalPolicy =
                DownloadProperties.RootMissingPolicy.from(properties.getRootsMissingPolicy());
        List<DownloadProperties.Root> configuredRoots = properties.getRoots();
        if (configuredRoots == null || configuredRoots.isEmpty()) {
            if (dynamicEnabled) {
                return new LinkedHashMap<>();
            }
            throw new IllegalStateException("download.roots 至少需要配置一个共享目录");
        }

        // 先完成所有目录配置校验（名称、路径、各自策略），再执行创建目录等副作用，
        // 避免后面的配置非法时前面的目录已经被创建。
        List<RootDefinition> definitions = new ArrayList<>();
        Set<String> seenNames = new HashSet<>();
        for (int i = 0; i < configuredRoots.size(); i++) {
            DownloadProperties.Root root = configuredRoots.get(i);
            String name = root.getName() == null ? "" : root.getName().trim();
            if (name.isEmpty()) {
                throw new IllegalStateException("download.roots 中存在未配置 name 的共享目录");
            }
            if (!seenNames.add(name)) {
                throw new IllegalStateException("download.roots 中目录 name 重复: " + name);
            }
            if (root.getPath() == null || root.getPath().isBlank()) {
                throw new IllegalStateException("download.roots 中目录未配置 path: " + name);
            }
            Path configured = Path.of(root.getPath()).toAbsolutePath().normalize();
            DownloadProperties.RootMissingPolicy policy = resolvePolicy(root, globalPolicy, i);
            definitions.add(new RootDefinition(name, configured, policy));
        }

        Map<String, RootEntry> resolved = new LinkedHashMap<>();
        for (RootDefinition definition : definitions) {
            String name = definition.name();
            Path configured = definition.configured();
            DownloadProperties.RootMissingPolicy missingPolicy = definition.missingPolicy();
            if (!Files.exists(configured)) {
                if (missingPolicy == DownloadProperties.RootMissingPolicy.IGNORE) {
                    log.warn("共享目录不存在，已按缺失策略 ignore 忽略: {} -> {}", name, configured);
                    continue;
                }
                if (missingPolicy == DownloadProperties.RootMissingPolicy.CREATE) {
                    try {
                        Files.createDirectories(configured);
                        log.info("共享目录不存在，已按缺失策略 create 创建: {} -> {}", name, configured);
                    } catch (IOException e) {
                        throw new IllegalStateException("共享目录不存在且创建失败: " + name + " -> " + configured, e);
                    }
                } else {
                    throw new IllegalStateException("共享目录不存在: " + name + " -> " + configured);
                }
            }
            if (!Files.isDirectory(configured)) {
                throw new IllegalStateException("共享目录路径存在但不是目录: " + name + " -> " + configured);
            }
            try {
                resolved.put(name, new RootEntry(name, configured.toRealPath(), configured, missingPolicy, RootSource.STATIC));
            } catch (IOException e) {
                throw new IllegalStateException("无法解析共享目录真实路径: " + name + " -> " + configured, e);
            }
        }
        if (resolved.isEmpty()) {
            log.warn("没有可用的静态共享目录");
        }
        return resolved;
    }

    private static DownloadProperties.RootMissingPolicy resolvePolicy(DownloadProperties.Root root,
                                                                      DownloadProperties.RootMissingPolicy globalPolicy,
                                                                      int index) {
        String perRoot = root.getMissingPolicy();
        if (perRoot == null || perRoot.isBlank()) {
            return globalPolicy;
        }
        return DownloadProperties.RootMissingPolicy.from(perRoot, "download.roots[" + index + "].missing-policy");
    }

    private record RootDefinition(String name, Path configured,
                                  DownloadProperties.RootMissingPolicy missingPolicy) {
    }

    /**
     * 规划动态共享目录变更：校验全部配置并处理缺失目录策略，返回待应用的不可变计划。
     * requiredRootName 指定的目录（本次新增或修改的目录）必须立即可用，即使其 missingPolicy=ignore 也不允许缺失；
     * 其它已有目录在 missingPolicy=ignore 且缺失时仍按忽略处理。requiredRootName 为 null 时不要求任何目录立即可用。
     * 要求调用方（或本方法自身）持有写锁，避免规划与应用之间目录快照变化。
     */
    public DynamicRootsPlan planDynamicRoots(List<DynamicRootSpec> specs, String requiredRootName) {
        return withWriteLock(() -> planDynamicRootsInternal(specs, requiredRootName));
    }

    private DynamicRootsPlan planDynamicRootsInternal(List<DynamicRootSpec> input, String requiredRootName) {
        List<DynamicRootSpec> safeInput = input == null ? List.of() : input;
        String requiredName = requiredRootName == null ? null : requiredRootName.trim();
        Set<String> names = new HashSet<>(staticRootNames);
        Set<Path> configuredPaths = new HashSet<>();
        Set<Path> realPaths = new HashSet<>();
        for (RootEntry entry : staticRoots.values()) {
            configuredPaths.add(entry.configuredPath());
            realPaths.add(entry.path());
        }

        List<NormalizedDynamicRoot> pending = new ArrayList<>(safeInput.size());
        List<DynamicRootSpec> normalizedSpecs = new ArrayList<>(safeInput.size());
        for (int i = 0; i < safeInput.size(); i++) {
            DynamicRootSpec spec = safeInput.get(i);
            if (spec == null) {
                throw new InvalidDownloadRequestException("动态共享目录配置项不能为空");
            }
            String name = spec.name() == null ? "" : spec.name().trim();
            if (name.isEmpty()) {
                throw new InvalidDownloadRequestException("共享目录名称不能为空");
            }
            if (!DYNAMIC_NAME_PATTERN.matcher(name).matches()) {
                throw new InvalidDownloadRequestException(
                        "共享目录名称仅支持字母、数字、中文、点、短横线和下划线，长度 1-64，且必须以字母、数字或中文开头: " + name);
            }
            if (!names.add(name)) {
                if (staticRootNames.contains(name)) {
                    throw new ConflictException("共享目录名称已存在，且为 application.yml 中的静态目录: " + name);
                }
                throw new ConflictException("共享目录名称重复: " + name);
            }
            if (spec.path() == null || spec.path().isBlank()) {
                throw new InvalidDownloadRequestException("共享目录路径不能为空: " + name);
            }
            Path configured;
            try {
                configured = Path.of(spec.path().trim()).toAbsolutePath().normalize();
            } catch (InvalidPathException e) {
                throw new InvalidDownloadRequestException("共享目录路径非法: " + spec.path());
            }
            for (Path part : configured) {
                if (INTERNAL_DIR_NAME.equals(part.toString())) {
                    throw new InvalidDownloadRequestException("共享目录路径不能包含内部目录名 " + INTERNAL_DIR_NAME);
                }
            }
            if (configuredPaths.contains(configured)) {
                throw new ConflictException("共享目录路径重复: " + configured);
            }
            configuredPaths.add(configured);

            DownloadProperties.RootMissingPolicy policy;
            try {
                policy = DownloadProperties.RootMissingPolicy.from(
                        spec.missingPolicy() == null || spec.missingPolicy().isBlank() ? "fail" : spec.missingPolicy(),
                        "missing-policy");
            } catch (IllegalStateException e) {
                throw new InvalidDownloadRequestException(e.getMessage());
            }
            pending.add(new NormalizedDynamicRoot(name, configured, policy));
            normalizedSpecs.add(new DynamicRootSpec(name, configured.toString(),
                    policy.name().toLowerCase(Locale.ROOT)));
        }

        Map<String, RootEntry> entries = new LinkedHashMap<>();
        for (NormalizedDynamicRoot root : pending) {
            String name = root.name();
            Path configured = root.configured();
            DownloadProperties.RootMissingPolicy missingPolicy = root.missingPolicy();
            if (!Files.exists(configured)) {
                if (missingPolicy == DownloadProperties.RootMissingPolicy.IGNORE) {
                    boolean required = requiredName != null && requiredName.equals(name);
                    if (required) {
                        throw new InvalidDownloadRequestException(
                                "共享目录不存在，missingPolicy=ignore 无法使目录立即可用: " + name + " -> " + configured);
                    }
                    log.warn("动态共享目录不存在，已按缺失策略 ignore 忽略: {} -> {}", name, configured);
                    continue;
                }
                if (missingPolicy == DownloadProperties.RootMissingPolicy.CREATE) {
                    try {
                        Files.createDirectories(configured);
                        log.info("动态共享目录不存在，已按缺失策略 create 创建: {} -> {}", name, configured);
                    } catch (IOException e) {
                        throw new InvalidDownloadRequestException(
                                "共享目录不存在且创建失败: " + name + " -> " + configured);
                    }
                } else {
                    throw new InvalidDownloadRequestException("共享目录不存在: " + name + " -> " + configured);
                }
            }
            if (!Files.isDirectory(configured)) {
                throw new InvalidDownloadRequestException("共享目录路径存在但不是目录: " + name + " -> " + configured);
            }
            Path realPath;
            try {
                realPath = configured.toRealPath();
            } catch (IOException e) {
                throw new InvalidDownloadRequestException("无法解析共享目录真实路径: " + name + " -> " + configured);
            }
            if (realPaths.contains(realPath)) {
                throw new ConflictException("共享目录路径与已有共享目录相同: " + realPath);
            }
            realPaths.add(realPath);
            entries.put(name, new RootEntry(name, realPath, configured, missingPolicy, RootSource.DYNAMIC));
        }
        return new DynamicRootsPlan(List.copyOf(normalizedSpecs), entries);
    }

    /**
     * 应用已规划好的动态目录列表并原子切换内存快照。
     */
    public void applyDynamicRoots(DynamicRootsPlan plan) {
        withWriteLock(() -> {
            Map<String, RootEntry> merged = new LinkedHashMap<>(staticRoots);
            merged.putAll(plan.entries);
            this.state = new RootState(Collections.unmodifiableMap(merged), plan.specs);
            return null;
        });
    }

    public boolean isDynamicEnabled() {
        return dynamicEnabled;
    }

    public boolean isStaticRootName(String name) {
        return name != null && staticRootNames.contains(name.trim());
    }

    public String dynamicRootsFile() {
        if (dynamicRootFileStore != null) {
            return dynamicRootFileStore.filePath().toString();
        }
        String configured = properties.getDynamicRoots().getFile();
        return configured == null ? "" : configured.trim();
    }

    public DynamicRootFileStore dynamicRootFileStore() {
        return dynamicRootFileStore;
    }

    public List<DynamicRootSpec> currentDynamicSpecs() {
        return state.dynamicSpecs;
    }

    public Optional<Path> findRootPath(String rootName) {
        if (rootName == null) {
            return Optional.empty();
        }
        return withReadLock(() -> {
            RootEntry entry = state.roots.get(rootName.trim());
            return entry == null ? Optional.empty() : Optional.of(entry.path());
        });
    }

    public Optional<RootInfo> findRootInfo(String rootName) {
        if (rootName == null) {
            return Optional.empty();
        }
        return withReadLock(() -> {
            RootEntry entry = state.roots.get(rootName.trim());
            return entry == null ? Optional.empty() : Optional.of(toRootInfo(entry));
        });
    }

    public <T> T withReadLock(Supplier<T> action) {
        lock.readLock().lock();
        try {
            return action.get();
        } finally {
            lock.readLock().unlock();
        }
    }

    public <T> T withWriteLock(Supplier<T> action) {
        lock.writeLock().lock();
        try {
            return action.get();
        } finally {
            lock.writeLock().unlock();
        }
    }

    public boolean isEmpty() {
        return withReadLock(() -> state.roots.isEmpty());
    }

    /**
     * 仅配置了一个共享目录时返回其名称，否则返回 null。
     */
    public String defaultRootName() {
        return withReadLock(() -> {
            if (state.roots.size() != 1) {
                return null;
            }
            return state.roots.keySet().iterator().next();
        });
    }

    public List<RootInfo> rootInfos() {
        return withReadLock(() -> {
            List<RootInfo> result = new ArrayList<>(state.roots.size());
            state.roots.values().forEach(entry -> result.add(toRootInfo(entry)));
            return result;
        });
    }

    private static RootInfo toRootInfo(RootEntry entry) {
        return new RootInfo(entry.name(), entry.path().toString(), entry.source().value(),
                entry.source() == RootSource.DYNAMIC, entry.missingPolicy().name().toLowerCase(Locale.ROOT));
    }

    public List<String> rootNames() {
        return withReadLock(() -> List.copyOf(state.roots.keySet()));
    }

    public Collection<Path> rootPaths() {
        return withReadLock(() -> {
            List<Path> paths = new ArrayList<>(state.roots.size());
            state.roots.values().forEach(entry -> paths.add(entry.path()));
            return Collections.unmodifiableList(paths);
        });
    }

    public Path rootPath(String rootName) {
        if (rootName == null || rootName.isBlank()) {
            throw new InvalidDownloadRequestException("root 不能为空");
        }
        return withReadLock(() -> {
            RootEntry entry = state.roots.get(rootName.trim());
            if (entry == null) {
                throw new InvalidDownloadRequestException("未知的共享目录: " + rootName);
            }
            return entry.path();
        });
    }

    /**
     * 解析共享目录内已存在的目录，用于文件浏览。
     */
    public Path resolveDirectory(String rootName, String relativePath) {
        return withReadLock(() -> {
            Path rootPath = rootPath(rootName);
            Path candidate = resolvePathWithinRoot(rootPath, relativePath);
            if (isInsideInternalDir(rootPath, candidate)) {
                throw new InvalidDownloadRequestException("禁止访问内部目录");
            }
            if (!Files.exists(candidate)) {
                throw new DownloadLinkNotFoundException("目录不存在");
            }
            Path realPath = toRealPath(candidate);
            if (!realPath.startsWith(rootPath)) {
                throw new InvalidDownloadRequestException("path 通过符号链接超出了共享目录范围");
            }
            if (!Files.isDirectory(realPath)) {
                throw new DownloadLinkNotFoundException("路径不是目录");
            }
            return realPath;
        });
    }

    /**
     * 解析共享目录内的目录；不存在时自动创建多级目录（上传目标目录使用）。
     */
    public Path resolveOrCreateDirectory(String rootName, String relativePath) {
        return withReadLock(() -> {
            Path rootPath = rootPath(rootName);
            Path candidate = resolvePathWithinRoot(rootPath, relativePath);
            if (isInsideInternalDir(rootPath, candidate)) {
                throw new InvalidDownloadRequestException("禁止访问内部目录");
            }
            if (Files.exists(candidate)) {
                Path realPath = toRealPath(candidate);
                ensureInsideRoot(realPath, rootPath);
                if (!Files.isDirectory(realPath)) {
                    throw new InvalidDownloadRequestException("路径不是目录");
                }
                return realPath;
            }
            ensureExistingAncestorInsideRoot(rootPath, candidate);
            try {
                Files.createDirectories(candidate);
                Path realPath = candidate.toRealPath();
                ensureInsideRoot(realPath, rootPath);
                if (!Files.isDirectory(realPath)) {
                    throw new InvalidDownloadRequestException("路径不是目录");
                }
                return realPath;
            } catch (IOException e) {
                throw new InvalidDownloadRequestException("创建目录失败: " + e.getMessage());
            }
        });
    }

    /**
     * 创建目录；目录已存在时返回 409 冲突。
     */
    public Path createDirectory(String rootName, String relativePath) {
        return withReadLock(() -> {
            Path rootPath = rootPath(rootName);
            if (isBlankOrSlash(relativePath)) {
                throw new InvalidDownloadRequestException("目录路径不能为空");
            }
            Path candidate = resolvePathWithinRoot(rootPath, relativePath);
            if (candidate.equals(rootPath)) {
                throw new InvalidDownloadRequestException("目录路径不能为空");
            }
            if (isInsideInternalDir(rootPath, candidate)) {
                throw new InvalidDownloadRequestException("禁止操作内部目录");
            }
            if (Files.exists(candidate)) {
                throw new ConflictException("目录或文件已存在: " + relativePath.trim());
            }
            ensureExistingAncestorInsideRoot(rootPath, candidate);
            try {
                Files.createDirectories(candidate);
                Path realPath = candidate.toRealPath();
                ensureInsideRoot(realPath, rootPath);
                return realPath;
            } catch (IOException e) {
                throw new InvalidDownloadRequestException("创建目录失败: " + e.getMessage());
            }
        });
    }

    /**
     * 解析共享目录内已存在的文件或目录（删除操作使用）。
     */
    public Path resolveExisting(String rootName, String relativePath) {
        return withReadLock(() -> {
            Path rootPath = rootPath(rootName);
            if (isBlankOrSlash(relativePath)) {
                throw new InvalidDownloadRequestException("path 不能为空");
            }
            Path candidate = resolvePathWithinRoot(rootPath, relativePath);
            if (candidate.equals(rootPath)) {
                throw new InvalidDownloadRequestException("path 不能指向共享目录本身");
            }
            if (isInsideInternalDir(rootPath, candidate)) {
                throw new InvalidDownloadRequestException("禁止操作内部目录");
            }
            if (!Files.exists(candidate)) {
                throw new DownloadLinkNotFoundException("文件或目录不存在");
            }
            Path realPath = toRealPath(candidate);
            ensureInsideRoot(realPath, rootPath);
            return realPath;
        });
    }

    public String relativePath(Path rootPath, Path path) {
        Path relative = rootPath.relativize(path);
        String value = relative.toString().replace('\\', '/');
        return ".".equals(value) ? "" : value;
    }

    public ResolvedFile resolve(String rootName, String relativePath) {
        return withReadLock(() -> {
            Path rootPath = rootPath(rootName);
            if (isBlankOrSlash(relativePath)) {
                throw new InvalidDownloadRequestException("path 不能为空");
            }
            Path candidate = resolvePathWithinRoot(rootPath, relativePath);
            if (isInsideInternalDir(rootPath, candidate)) {
                throw new DownloadLinkNotFoundException("文件不存在");
            }
            if (candidate.equals(rootPath)) {
                throw new InvalidDownloadRequestException("path 必须指向文件");
            }
            Path realPath;
            try {
                realPath = candidate.toRealPath();
            } catch (IOException e) {
                throw new DownloadLinkNotFoundException("文件不存在");
            }
            if (!realPath.startsWith(rootPath)) {
                throw new InvalidDownloadRequestException("path 通过符号链接超出了共享目录范围");
            }
            if (!Files.isRegularFile(realPath)) {
                throw new DownloadLinkNotFoundException("目标不是普通文件");
            }
            String normalizedRelative = relativePath(rootPath, realPath);
            return new ResolvedFile(realPath, normalizedRelative, realPath.getFileName().toString());
        });
    }

    private Path resolvePathWithinRoot(Path rootPath, String relativePath) {
        if (isBlankOrSlash(relativePath)) {
            return rootPath;
        }
        Path relative;
        try {
            relative = Path.of(relativePath);
        } catch (InvalidPathException e) {
            throw new InvalidDownloadRequestException("path 非法");
        }
        if (relative.isAbsolute()) {
            throw new InvalidDownloadRequestException("path 必须是相对共享目录的路径");
        }
        Path candidate = rootPath.resolve(relative).normalize();
        if (!candidate.startsWith(rootPath)) {
            throw new InvalidDownloadRequestException("path 超出共享目录范围");
        }
        return candidate;
    }

    private static boolean isBlankOrSlash(String value) {
        if (value == null || value.isBlank()) {
            return true;
        }
        String trimmed = value.trim();
        return "/".equals(trimmed) || "\\".equals(trimmed);
    }

    private static boolean isInsideInternalDir(Path rootPath, Path candidate) {
        if (candidate.equals(rootPath)) {
            return false;
        }
        for (Path part : rootPath.relativize(candidate)) {
            if (INTERNAL_DIR_NAME.equals(part.toString())) {
                return true;
            }
        }
        return false;
    }

    private static void ensureInsideRoot(Path realPath, Path rootPath) {
        if (!realPath.startsWith(rootPath)) {
            throw new InvalidDownloadRequestException("path 通过符号链接超出了共享目录范围");
        }
    }

    private static void ensureExistingAncestorInsideRoot(Path rootPath, Path candidate) {
        Path existing = candidate;
        while (existing != null && !Files.exists(existing)) {
            existing = existing.getParent();
        }
        if (existing == null) {
            throw new InvalidDownloadRequestException("目录不存在");
        }
        Path existingReal = toRealPath(existing);
        ensureInsideRoot(existingReal, rootPath);
        if (!Files.isDirectory(existingReal)) {
            throw new InvalidDownloadRequestException("路径不是目录");
        }
    }

    private static Path toRealPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            throw new DownloadLinkNotFoundException("路径不存在");
        }
    }

    public enum RootSource {
        STATIC("static"),
        DYNAMIC("dynamic");

        private final String value;

        RootSource(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    private record RootEntry(String name, Path path, Path configuredPath,
                             DownloadProperties.RootMissingPolicy missingPolicy, RootSource source) {
    }

    private record NormalizedDynamicRoot(String name, Path configured,
                                         DownloadProperties.RootMissingPolicy missingPolicy) {
    }

    private record RootState(Map<String, RootEntry> roots, List<DynamicRootSpec> dynamicSpecs) {
    }

    /**
     * 动态目录变更的规划结果，包含规范化配置与解析后的目录条目。
     */
    public static final class DynamicRootsPlan {

        private final List<DynamicRootSpec> specs;
        private final Map<String, RootEntry> entries;

        private DynamicRootsPlan(List<DynamicRootSpec> specs, Map<String, RootEntry> entries) {
            this.specs = specs;
            this.entries = entries;
        }

        public List<DynamicRootSpec> specs() {
            return specs;
        }
    }

    public record RootInfo(String name, String path, String source, boolean editable, String missingPolicy) {
    }

    public record ResolvedFile(Path realPath, String relativePath, String fileName) {
    }
}