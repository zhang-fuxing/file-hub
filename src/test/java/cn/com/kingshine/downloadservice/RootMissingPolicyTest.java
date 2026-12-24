package cn.com.kingshine.downloadservice;

import cn.com.kingshine.downloadservice.config.DownloadProperties;
import cn.com.kingshine.downloadservice.config.RootPathRegistry;
import cn.com.kingshine.downloadservice.config.StartupConfigValidator;
import cn.com.kingshine.downloadservice.exception.InvalidDownloadRequestException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RootMissingPolicyTest {

    @TempDir
    Path tempDir;

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                .withUserConfiguration(PropertiesConfig.class, RootPathRegistry.class, StartupConfigValidator.class);
    }

    @Test
    void defaultPolicyFailsStartupWithoutCreatingMissingRoot() {
        Path missing = tempDir.resolve("shared/default-missing");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=shared",
                        "download.roots[0].path=" + missing)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("共享目录不存在");
                    assertThat(missing).doesNotExist();
                });
    }

    @Test
    void explicitFailPolicyFailsStartupWithoutCreatingMissingRoot() {
        Path missing = tempDir.resolve("shared/fail-missing");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=shared",
                        "download.roots[0].path=" + missing,
                        "download.roots-missing-policy=fail")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("共享目录不存在");
                    assertThat(missing).doesNotExist();
                });
    }

    @Test
    void createPolicyCreatesMissingRootAndAllowsFileResolution() throws IOException {
        Path missing = tempDir.resolve("shared/create-missing/nested");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=shared",
                        "download.roots[0].path=" + missing,
                        "download.roots-missing-policy=create")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(missing).isDirectory();

                    Path file = missing.resolve("docs/file.txt");
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, "hello");
                    RootPathRegistry.ResolvedFile resolved =
                            context.getBean(RootPathRegistry.class).resolve("shared", "docs/file.txt");
                    assertThat(resolved.realPath()).isEqualTo(file.toRealPath());
                    assertThat(resolved.relativePath()).isEqualTo("docs/file.txt");
                });
    }

    @Test
    void ignorePolicySkipsMissingRootAndKeepsOtherRoots() throws IOException {
        Path missing = tempDir.resolve("shared/ignored-missing");
        Path existing = tempDir.resolve("shared/existing");
        Files.createDirectories(existing);
        Files.writeString(existing.resolve("ok.txt"), "ok");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=ignored",
                        "download.roots[0].path=" + missing,
                        "download.roots[1].name=existing",
                        "download.roots[1].path=" + existing,
                        "download.roots-missing-policy=ignore")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(missing).doesNotExist();

                    RootPathRegistry registry = context.getBean(RootPathRegistry.class);
                    assertThat(registry.defaultRootName()).isEqualTo("existing");
                    assertThat(registry.resolve("existing", "ok.txt").relativePath()).isEqualTo("ok.txt");
                    assertThatThrownBy(() -> registry.resolve("ignored", "ok.txt"))
                            .isInstanceOf(InvalidDownloadRequestException.class)
                            .hasMessageContaining("未知的共享目录");
                });
    }

    @Test
    void ignorePolicyAllowsStartupWhenAllRootsMissing() {
        Path missing = tempDir.resolve("shared/all-missing");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=shared",
                        "download.roots[0].path=" + missing,
                        "download.roots-missing-policy=ignore")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(missing).doesNotExist();

                    RootPathRegistry registry = context.getBean(RootPathRegistry.class);
                    assertThat(registry.defaultRootName()).isNull();
                    assertThatThrownBy(() -> registry.resolve("shared", "ok.txt"))
                            .isInstanceOf(InvalidDownloadRequestException.class)
                            .hasMessageContaining("未知的共享目录");
                });
    }

    @Test
    void existingFilePathIsRejectedForEveryPolicy() throws IOException {
        Path file = tempDir.resolve("shared/not-a-directory");
        Files.createDirectories(file.getParent());
        Files.writeString(file, "not a directory");

        for (String policy : new String[]{"fail", "create", "ignore"}) {
            runner()
                    .withPropertyValues(
                            "download.roots[0].name=shared",
                            "download.roots[0].path=" + file,
                            "download.roots-missing-policy=" + policy)
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure()).hasStackTraceContaining("不是目录");
                    });
        }
        assertThat(file).isRegularFile();
    }

    @Test
    void invalidPolicyFailsStartupWithoutCreatingMissingRoot() {
        Path missing = tempDir.resolve("shared/invalid-policy-missing");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=shared",
                        "download.roots[0].path=" + missing,
                        "download.roots-missing-policy=skip")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("download.roots-missing-policy 仅支持 fail、create、ignore");
                    assertThat(missing).doesNotExist();
                });
    }

    @Test
    void perRootCreateOverridesGlobalFail() throws IOException {
        Path missing = tempDir.resolve("shared/per-root-create");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=shared",
                        "download.roots[0].path=" + missing,
                        "download.roots[0].missing-policy=create")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(missing).isDirectory();

                    Path file = missing.resolve("ok.txt");
                    Files.writeString(file, "ok");
                    assertThat(context.getBean(RootPathRegistry.class).resolve("shared", "ok.txt").realPath())
                            .isEqualTo(file.toRealPath());
                });
    }

    @Test
    void perRootIgnoreOverridesGlobalFail() throws IOException {
        Path missing = tempDir.resolve("shared/per-root-ignore");
        Path existing = tempDir.resolve("shared/per-root-existing");
        Files.createDirectories(existing);
        Files.writeString(existing.resolve("ok.txt"), "ok");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=ignored",
                        "download.roots[0].path=" + missing,
                        "download.roots[0].missing-policy=ignore",
                        "download.roots[1].name=existing",
                        "download.roots[1].path=" + existing)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(missing).doesNotExist();

                    RootPathRegistry registry = context.getBean(RootPathRegistry.class);
                    assertThat(registry.defaultRootName()).isEqualTo("existing");
                    assertThat(registry.resolve("existing", "ok.txt").relativePath()).isEqualTo("ok.txt");
                    assertThatThrownBy(() -> registry.resolve("ignored", "ok.txt"))
                            .isInstanceOf(InvalidDownloadRequestException.class)
                            .hasMessageContaining("未知的共享目录");
                });
    }

    @Test
    void perRootFailOverridesGlobalIgnore() {
        Path missing = tempDir.resolve("shared/per-root-fail");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=shared",
                        "download.roots[0].path=" + missing,
                        "download.roots[0].missing-policy=fail",
                        "download.roots-missing-policy=ignore")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure()).hasStackTraceContaining("共享目录不存在");
                    assertThat(missing).doesNotExist();
                });
    }

    @Test
    void perRootIgnoreOverridesGlobalCreate() {
        Path missing = tempDir.resolve("shared/per-root-ignore-global-create");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=shared",
                        "download.roots[0].path=" + missing,
                        "download.roots[0].missing-policy=ignore",
                        "download.roots-missing-policy=create")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(missing).doesNotExist();
                    assertThat(context.getBean(RootPathRegistry.class).isEmpty()).isTrue();
                });
    }

    @Test
    void invalidPerRootPolicyFailsBeforeCreatingEarlierRoots() {
        Path earlier = tempDir.resolve("shared/earlier-create-root");
        Path invalid = tempDir.resolve("shared/invalid-per-root");

        runner()
                .withPropertyValues(
                        "download.roots[0].name=earlier",
                        "download.roots[0].path=" + earlier,
                        "download.roots[0].missing-policy=create",
                        "download.roots[1].name=invalid",
                        "download.roots[1].path=" + invalid,
                        "download.roots[1].missing-policy=skip")
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasStackTraceContaining("download.roots[1].missing-policy 仅支持 fail、create、ignore");
                    assertThat(earlier).doesNotExist();
                    assertThat(invalid).doesNotExist();
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(DownloadProperties.class)
    static class PropertiesConfig {
    }
}