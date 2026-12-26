package cn.com.zhangfuxing.filehub.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.util.unit.DataSize;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;

/**
 * 启动时快速失败校验 file-hub.* 配置。
 */
@Component
public class StartupConfigValidator implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(StartupConfigValidator.class);
    private static final Set<String> SUPPORTED_STORE_TYPES = Set.of("redis", "default");
    private static final Set<String> LEGACY_STORE_TYPES = Set.of("sqlite", "h2");
    private static final long MIN_BUFFER_BYTES = 1024L;
    private static final long MAX_BUFFER_BYTES = 8L * 1024 * 1024;

    private final FileHubProperties properties;

    public StartupConfigValidator(FileHubProperties properties) {
        this.properties = properties;
    }

    @Override
    public void afterPropertiesSet() {
        String storeType = properties.getStore().getType();
        if (storeType == null || !(SUPPORTED_STORE_TYPES.contains(storeType) || LEGACY_STORE_TYPES.contains(storeType))) {
            throw new IllegalStateException("file-hub.store.type 仅支持 default、redis（旧值 sqlite/h2 兼容接受，等价于 default），当前值: " + storeType);
        }
        if (storeType != null && LEGACY_STORE_TYPES.contains(storeType)) {
            log.warn("file-hub.store.type={} 为旧写法，等价于 default，建议改为 default（H2 独立存储已移除）", storeType);
        }

        FileHubProperties.RootMissingPolicy.from(properties.getRootsMissingPolicy());

        if (properties.getDynamicRoots().isEnabled()) {
            String dynamicFile = properties.getDynamicRoots().getFile();
            if (!StringUtils.hasText(dynamicFile)) {
                throw new IllegalStateException("file-hub.dynamic-roots.file 不能为空");
            }
            try {
                Path path = Path.of(dynamicFile.trim()).toAbsolutePath().normalize();
                if (Files.isDirectory(path)) {
                    throw new IllegalStateException("file-hub.dynamic-roots.file 不能是目录: " + path);
                }
            } catch (InvalidPathException e) {
                throw new IllegalStateException("file-hub.dynamic-roots.file 路径非法: " + dynamicFile);
            }
        }

        int codeLength = properties.getCode().getLength();
        if (codeLength < 4 || codeLength > 32) {
            throw new IllegalStateException("file-hub.code.length 必须在 4 到 32 之间，当前值: " + codeLength);
        }

        Duration defaultTtl = properties.getExpire().getDefaultTtl();
        Duration maxTtl = properties.getExpire().getMaxTtl();
        if (defaultTtl == null || defaultTtl.isZero() || defaultTtl.isNegative()) {
            throw new IllegalStateException("file-hub.expire.default-ttl 必须大于 0");
        }
        if (maxTtl == null || maxTtl.isZero() || maxTtl.isNegative()) {
            throw new IllegalStateException("file-hub.expire.max-ttl 必须大于 0");
        }
        if (defaultTtl.compareTo(maxTtl) > 0) {
            throw new IllegalStateException("file-hub.expire.default-ttl 不能大于 max-ttl");
        }

        DataSize bufferSize = properties.getStream().getBufferSize();
        if (bufferSize == null || bufferSize.toBytes() < MIN_BUFFER_BYTES || bufferSize.toBytes() > MAX_BUFFER_BYTES) {
            throw new IllegalStateException("file-hub.stream.buffer-size 必须在 1KB 到 8MB 之间");
        }
        long bytesPerSecond = properties.getStream().getBytesPerSecond();
        if (bytesPerSecond < 0) {
            throw new IllegalStateException("file-hub.stream.bytes-per-second 不能为负数");
        }
        if (properties.getStream().isEnableSpeedLimit() && bytesPerSecond == 0) {
            throw new IllegalStateException("开启 file-hub.stream.enable-speed-limit 时必须配置大于 0 的 bytes-per-second");
        }

        DataSize chunkSize = properties.getUpload().getChunkSize();
        if (chunkSize == null || chunkSize.toBytes() < 1024L * 1024L || chunkSize.toBytes() > 256L * 1024L * 1024L) {
            throw new IllegalStateException("file-hub.upload.chunk-size 必须在 1MB 到 256MB 之间");
        }
        DataSize maxFileSize = properties.getUpload().getMaxFileSize();
        if (maxFileSize == null || maxFileSize.toBytes() <= 0) {
            throw new IllegalStateException("file-hub.upload.max-file-size 必须大于 0");
        }
        if (maxFileSize.toBytes() < chunkSize.toBytes()) {
            throw new IllegalStateException("file-hub.upload.max-file-size 不能小于 chunk-size");
        }
        Duration sessionTtl = properties.getUpload().getSessionTtl();
        if (sessionTtl == null || sessionTtl.isZero() || sessionTtl.isNegative()) {
            throw new IllegalStateException("file-hub.upload.session-ttl 必须大于 0");
        }

        if (properties.getCleanup().isEnabled() && !CronExpression.isValidExpression(properties.getCleanup().getCron())) {
            throw new IllegalStateException("file-hub.cleanup.cron 不是合法的 cron 表达式: " + properties.getCleanup().getCron());
        }

        if (properties.getAuth().isEnabled()) {
            FileHubProperties.Auth auth = properties.getAuth();
            if (!StringUtils.hasText(auth.getBootstrapAdminUsername())) {
                throw new IllegalStateException("file-hub.auth.bootstrap-admin-username 不能为空");
            }
            if (!StringUtils.hasText(auth.getBootstrapAdminPassword())) {
                throw new IllegalStateException("开启认证时必须配置 file-hub.auth.bootstrap-admin-password（建议通过 FILE_HUB_ADMIN_PASSWORD 环境变量提供）");
            }
            Duration authSessionTtl = auth.getSessionTtl();
            if (authSessionTtl == null || authSessionTtl.isZero() || authSessionTtl.isNegative()) {
                throw new IllegalStateException("file-hub.auth.session-ttl 必须大于 0");
            }
            if (!StringUtils.hasText(auth.getDbPath())) {
                throw new IllegalStateException("file-hub.auth.db-path 不能为空");
            }
            try {
                Path path = Path.of(auth.getDbPath().trim()).toAbsolutePath().normalize();
                if (Files.isDirectory(path)) {
                    throw new IllegalStateException("file-hub.auth.db-path 不能是目录: " + path);
                }
            } catch (InvalidPathException e) {
                throw new IllegalStateException("file-hub.auth.db-path 路径非法: " + auth.getDbPath());
            }
        }

        if (!StringUtils.hasText(properties.getApiToken())) {
            log.warn("file-hub.api-token 未配置，注册接口将拒绝所有请求");
        }
    }
}