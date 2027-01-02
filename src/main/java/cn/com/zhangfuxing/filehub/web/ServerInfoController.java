package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.FileHubApplication;
import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 服务端基础信息（公开只读，不含敏感配置）。
 * version/buildTime 来自 Maven build-info；gitCommit 可通过启动参数
 * -Dfile-hub.build.git-commit 或环境变量 FILE_HUB_BUILD_GIT_COMMIT 注入，未注入时为空。
 */
@RestController
public class ServerInfoController {

    private static final String APP_NAME = "FileHub";

    private final ObjectProvider<BuildProperties> buildPropertiesProvider;
    private final FileHubProperties properties;

    public ServerInfoController(ObjectProvider<BuildProperties> buildPropertiesProvider,
                                FileHubProperties properties) {
        this.buildPropertiesProvider = buildPropertiesProvider;
        this.properties = properties;
    }

    @GetMapping("/api/server-info")
    public ServerInfoView info() {
        BuildProperties build = buildPropertiesProvider.getIfAvailable();
        String version = build != null ? build.getVersion() : fallbackVersion();
        String buildTime = build != null && build.getTime() != null ? build.getTime().toString() : null;
        boolean trashEnabled = properties.getTrash().isEnabled();
        return new ServerInfoView(APP_NAME, version, buildTime, resolveGitCommit(), trashEnabled);
    }

    private static String fallbackVersion() {
        Package pkg = FileHubApplication.class.getPackage();
        String version = pkg != null ? pkg.getImplementationVersion() : null;
        return version == null || version.isBlank() ? "dev" : version;
    }

    private static String resolveGitCommit() {
        String value = System.getProperty("file-hub.build.git-commit");
        if (value == null || value.isBlank()) {
            value = System.getenv("FILE_HUB_BUILD_GIT_COMMIT");
        }
        return value == null || value.isBlank() ? null : value.trim();
    }

    public record ServerInfoView(String name, String version, String buildTime, String gitCommit,
                                 boolean trashEnabled) {
    }
}