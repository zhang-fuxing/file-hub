package cn.com.kingshine.downloadservice.config;

import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 动态共享目录配置文件（默认 ./config/dynamic-roots.yml）的读写。
 * 文件由管理页面维护，采用临时文件 + 原子替换的方式写入。
 */
public class DynamicRootFileStore {

    private static final int FORMAT_VERSION = 1;

    private final Path filePath;

    public DynamicRootFileStore(DownloadProperties properties) {
        String configured = properties.getDynamicRoots().getFile();
        if (configured == null || configured.isBlank()) {
            throw new IllegalStateException("download.dynamic-roots.file 不能为空");
        }
        try {
            this.filePath = Path.of(configured.trim()).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            throw new IllegalStateException("download.dynamic-roots.file 路径非法: " + configured, e);
        }
        if (Files.isDirectory(filePath)) {
            throw new IllegalStateException("download.dynamic-roots.file 不能是目录: " + filePath);
        }
    }

    public Path filePath() {
        return filePath;
    }

    public List<DynamicRootSpec> load() {
        if (!Files.exists(filePath)) {
            return List.of();
        }
        String content;
        try {
            content = Files.readString(filePath, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("读取动态共享目录配置文件失败: " + filePath, e);
        }
        if (content.isBlank()) {
            return List.of();
        }
        Object loaded;
        try {
            LoaderOptions options = new LoaderOptions();
            options.setCodePointLimit(1_000_000);
            loaded = new Yaml(new SafeConstructor(options)).load(content);
        } catch (RuntimeException e) {
            throw new IllegalStateException("动态共享目录配置文件格式错误: " + filePath + " - " + e.getMessage(), e);
        }
        if (loaded == null) {
            return List.of();
        }
        if (!(loaded instanceof Map<?, ?> rootMap)) {
            throw new IllegalStateException("动态共享目录配置文件格式错误: 根节点必须是对象 - " + filePath);
        }
        Object version = rootMap.get("version");
        if (version != null) {
            if (!(version instanceof Number number) || number.intValue() != FORMAT_VERSION) {
                throw new IllegalStateException("动态共享目录配置文件 version 不支持: " + version + " - " + filePath);
            }
        }
        Object rootsValue = rootMap.get("roots");
        if (rootsValue == null) {
            return List.of();
        }
        if (!(rootsValue instanceof List<?> rootList)) {
            throw new IllegalStateException("动态共享目录配置文件格式错误: roots 必须是列表 - " + filePath);
        }
        List<DynamicRootSpec> result = new ArrayList<>(rootList.size());
        for (int i = 0; i < rootList.size(); i++) {
            Object item = rootList.get(i);
            if (!(item instanceof Map<?, ?> itemMap)) {
                throw new IllegalStateException("动态共享目录配置文件格式错误: roots[" + i + "] 必须是对象 - " + filePath);
            }
            String name = stringValue(itemMap.get("name"));
            String path = stringValue(itemMap.get("path"));
            String policy = stringValue(itemMap.get("missing-policy"));
            if (policy == null) {
                policy = stringValue(itemMap.get("missingPolicy"));
            }
            if (name == null || name.isBlank()) {
                throw new IllegalStateException("动态共享目录配置文件格式错误: roots[" + i + "].name 不能为空 - " + filePath);
            }
            if (path == null || path.isBlank()) {
                throw new IllegalStateException("动态共享目录配置文件格式错误: roots[" + i + "].path 不能为空 - " + filePath);
            }
            result.add(new DynamicRootSpec(name.trim(), path.trim(), policy == null ? "fail" : policy.trim()));
        }
        return List.copyOf(result);
    }

    public void save(List<DynamicRootSpec> specs) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("version", FORMAT_VERSION);
        List<Map<String, Object>> roots = new ArrayList<>(specs.size());
        for (DynamicRootSpec spec : specs) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", spec.name());
            item.put("path", spec.path());
            item.put("missing-policy", spec.missingPolicy());
            roots.add(item);
        }
        data.put("roots", roots);

        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setPrettyFlow(true);
        options.setIndent(4);
        options.setIndicatorIndent(2);
        options.setSplitLines(false);
        String yaml = new Yaml(options).dump(data);
        String content = "# 此文件由 download-service 管理页面维护，请勿在服务运行时手工修改\n" + yaml;

        Path parent = filePath.getParent();
        Path temp = null;
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (parent != null) {
                temp = Files.createTempFile(parent, filePath.getFileName().toString(), ".tmp");
            } else {
                temp = Files.createTempFile(filePath.getParent(), "dynamic-roots", ".tmp");
            }
            Files.writeString(temp, content, StandardCharsets.UTF_8);
            try {
                Files.move(temp, filePath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, filePath, StandardCopyOption.REPLACE_EXISTING);
            }
            temp = null;
        } catch (IOException e) {
            throw new IllegalStateException("保存动态共享目录配置文件失败: " + filePath, e);
        } finally {
            if (temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // 临时文件清理失败不覆盖原始异常
                }
            }
        }
    }

    private static String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String string) {
            return string;
        }
        return null;
    }
}