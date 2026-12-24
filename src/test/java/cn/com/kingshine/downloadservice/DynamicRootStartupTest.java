package cn.com.kingshine.downloadservice;

import cn.com.kingshine.downloadservice.config.DownloadProperties;
import cn.com.kingshine.downloadservice.config.RootPathRegistry;
import cn.com.kingshine.downloadservice.config.StartupConfigValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DynamicRootStartupTest {

    @TempDir
    Path tempDir;

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withUserConfiguration(PropertiesConfig.class, RootPathRegistry.class, StartupConfigValidator.class);
    }

    @Test
    void persistedDynamicRootsAreLoadedOnStartup() throws IOException {
        Path staticRoot = Files.createDirectories(tempDir.resolve("static"));
        Path dynamicRoot = Files.createDirectories(tempDir.resolve("dynamic"));
        Path dynamicFile = tempDir.resolve("config/dynamic-roots.yml");
        Files.createDirectories(dynamicFile.getParent());
        Files.writeString(dynamicFile, """
                version: 1
                roots:
                  - name: persisted
                    path: "%s"
                    missing-policy: fail
                """.formatted(dynamicRoot.toString().replace("\\", "\\\\")));

        runner()
                .withPropertyValues(
                        "download.roots[0].name=staticRoot",
                        "download.roots[0].path=" + staticRoot,
                        "download.dynamic-roots.enabled=true",
                        "download.dynamic-roots.file=" + dynamicFile)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    RootPathRegistry registry = context.getBean(RootPathRegistry.class);
                    assertThat(registry.rootNames()).containsExactly("staticRoot", "persisted");
                    assertThat(registry.rootPath("persisted")).isEqualTo(dynamicRoot.toRealPath());
                    assertThat(registry.rootInfos())
                            .filteredOn(info -> info.name().equals("persisted"))
                            .singleElement()
                            .satisfies(info -> {
                                assertThat(info.source()).isEqualTo("dynamic");
                                assertThat(info.editable()).isTrue();
                                assertThat(info.missingPolicy()).isEqualTo("fail");
                            });
                });
    }

    @Test
    void dynamicRootWithFailPolicyFailsStartupWhenMissing() throws IOException {
        Path staticRoot = Files.createDirectories(tempDir.resolve("static"));
        Path missingDynamic = tempDir.resolve("missing-dynamic");
        Path dynamicFile = tempDir.resolve("config/dynamic-roots.yml");
        Files.createDirectories(dynamicFile.getParent());
        Files.writeString(dynamicFile, """
                version: 1
                roots:
                  - name: persisted
                    path: "%s"
                    missing-policy: fail
                """.formatted(missingDynamic.toString().replace("\\", "\\\\")));

        runner()
                .withPropertyValues(
                        "download.roots[0].name=staticRoot",
                        "download.roots[0].path=" + staticRoot,
                        "download.dynamic-roots.enabled=true",
                        "download.dynamic-roots.file=" + dynamicFile)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("共享目录不存在");
                    assertThat(missingDynamic).doesNotExist();
                });
    }

    @Test
    void dynamicRootWithIgnorePolicySkipsMissingAndKeepsOtherRoots() throws IOException {
        Path staticRoot = Files.createDirectories(tempDir.resolve("static"));
        Path existingDynamic = Files.createDirectories(tempDir.resolve("dynamic-existing"));
        Path missingDynamic = tempDir.resolve("dynamic-missing");
        Path dynamicFile = tempDir.resolve("config/dynamic-roots.yml");
        Files.createDirectories(dynamicFile.getParent());
        Files.writeString(dynamicFile, """
                version: 1
                roots:
                  - name: ignored
                    path: "%s"
                    missing-policy: ignore
                  - name: existing
                    path: "%s"
                    missing-policy: create
                """.formatted(missingDynamic.toString().replace("\\", "\\\\"),
                existingDynamic.toString().replace("\\", "\\\\")));

        runner()
                .withPropertyValues(
                        "download.roots[0].name=staticRoot",
                        "download.roots[0].path=" + staticRoot,
                        "download.dynamic-roots.enabled=true",
                        "download.dynamic-roots.file=" + dynamicFile)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    RootPathRegistry registry = context.getBean(RootPathRegistry.class);
                    assertThat(registry.rootNames()).containsExactly("staticRoot", "existing");
                    assertThat(missingDynamic).doesNotExist();
                    assertThat(registry.currentDynamicSpecs()).extracting("name").containsExactly("ignored", "existing");
                });
    }

    @Test
    void disabledSwitchIgnoresMalformedDynamicFile() throws IOException {
        Path staticRoot = Files.createDirectories(tempDir.resolve("static"));
        Path dynamicFile = tempDir.resolve("config/dynamic-roots.yml");
        Files.createDirectories(dynamicFile.getParent());
        Files.writeString(dynamicFile, "roots: [broken");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=staticRoot",
                        "download.roots[0].path=" + staticRoot,
                        "download.dynamic-roots.enabled=false",
                        "download.dynamic-roots.file=" + dynamicFile)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    RootPathRegistry registry = context.getBean(RootPathRegistry.class);
                    assertThat(registry.rootNames()).containsExactly("staticRoot");
                    assertThat(registry.isDynamicEnabled()).isFalse();
                });
    }

    @Test
    void dynamicOnlyDeploymentAllowsNoStaticRootsWhenEnabled() throws IOException {
        Path dynamicRoot = Files.createDirectories(tempDir.resolve("dynamic-only"));
        Path dynamicFile = tempDir.resolve("config/dynamic-roots.yml");
        Files.createDirectories(dynamicFile.getParent());
        Files.writeString(dynamicFile, """
                version: 1
                roots:
                  - name: onlyDynamic
                    path: "%s"
                    missing-policy: fail
                """.formatted(dynamicRoot.toString().replace("\\", "\\\\")));

        runner()
                .withPropertyValues(
                        "download.dynamic-roots.enabled=true",
                        "download.dynamic-roots.file=" + dynamicFile)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    RootPathRegistry registry = context.getBean(RootPathRegistry.class);
                    assertThat(registry.rootNames()).containsExactly("onlyDynamic");
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(DownloadProperties.class)
    static class PropertiesConfig {
    }
}