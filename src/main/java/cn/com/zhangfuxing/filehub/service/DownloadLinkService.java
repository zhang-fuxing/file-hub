package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.domain.DownloadLink;
import cn.com.zhangfuxing.filehub.domain.DownloadTarget;
import cn.com.zhangfuxing.filehub.exception.DocumentChangedException;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.store.DownloadLinkStore;
import cn.com.zhangfuxing.filehub.web.RegisterLinkRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

@Service
public class DownloadLinkService {

    private static final Logger log = LoggerFactory.getLogger(DownloadLinkService.class);
    private static final String BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final Pattern CODE_PATTERN = Pattern.compile("[0-9A-Za-z]{4,32}");
    private static final Pattern MD5_PATTERN = Pattern.compile("[0-9a-fA-F]{32}");
    private static final int MAX_CODE_ATTEMPTS = 10;
    private static final int MAX_FILE_NAME_LENGTH = 255;

    private final DownloadLinkStore store;

    private final FileHubProperties properties;

    private final RootPathRegistry rootPathRegistry;

    private final Clock clock;

    private final SharePasswordService sharePasswordService;

    private final SecureRandom secureRandom = new SecureRandom();

    public DownloadLinkService(DownloadLinkStore store,
                               FileHubProperties properties,
                               RootPathRegistry rootPathRegistry,
                               Clock clock,
                               SharePasswordService sharePasswordService) {
        this.store = store;
        this.properties = properties;
        this.rootPathRegistry = rootPathRegistry;
        this.clock = clock;
        this.sharePasswordService = sharePasswordService;
    }

    public DownloadLink register(RegisterLinkRequest request) {
        return rootPathRegistry.withReadLock(() -> registerLocked(request));
    }

    private DownloadLink registerLocked(RegisterLinkRequest request) {
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        String rootName = trimToNull(request.root());
        if (rootName == null) {
            rootName = rootPathRegistry.defaultRootName();
            if (rootName == null) {
                if (rootPathRegistry.isEmpty()) {
                    throw new InvalidDownloadRequestException("当前没有可用的共享目录");
                }
                throw new InvalidDownloadRequestException("存在多个共享目录时必须指定 root");
            }
        }
        RootPathRegistry.ResolvedFile file = rootPathRegistry.resolve(rootName, request.path());
        // 存储统一使用毫秒精度，避免 Redis/JDBC 回读时与接口返回值不一致
        Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
        Duration ttl = resolveTtl(request.ttlSeconds());
        Instant expireAt = now.plus(ttl);
        String fileName = sanitizeFileName(request.fileName(), file.fileName());
        String md5 = normalizeMd5(request.md5());
        String passwordHash = sharePasswordService.hashForStorage(request.password());
        long fileSize;
        try {
            fileSize = Files.size(file.realPath());
        } catch (IOException e) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
        String contentType = MediaTypeFactory.getMediaType(fileName)
                .orElse(MediaType.APPLICATION_OCTET_STREAM)
                .toString();

        for (int attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
            String code = generateCode(properties.getCode().getLength());
            DownloadLink link = new DownloadLink(code, rootName, file.relativePath(), fileName, contentType, md5,
                    fileSize, now, expireAt, passwordHash);
            if (store.saveIfAbsent(link)) {
                log.info("登记下载链接成功，code={}，root={}，file={}，expireAt={}",
                        maskCode(code), rootName, file.relativePath(), expireAt);
                return link;
            }
        }
        throw new IllegalStateException("生成唯一短码失败，请检查 file-hub.code.length 配置");
    }

    public DownloadTarget open(String code) {
        return rootPathRegistry.withReadLock(() -> openLocked(code));
    }

    /**
     * 查询仍有效的下载链接（短码格式合法且未过期），供下载入口判断是否需要提取密码。
     */
    public DownloadLink findActive(String code) {
        if (code == null || !CODE_PATTERN.matcher(code).matches()) {
            throw notFound();
        }
        DownloadLink link = store.find(code).orElseThrow(DownloadLinkService::notFound);
        if (!link.expireAt().isAfter(clock.instant())) {
            throw notFound();
        }
        return link;
    }

    private DownloadTarget openLocked(String code) {
        DownloadLink link = findActive(code);
        RootPathRegistry.ResolvedFile file;
        try {
            file = rootPathRegistry.resolve(link.root(), link.relativePath());
        } catch (InvalidDownloadRequestException | DownloadLinkNotFoundException e) {
            throw notFound();
        }
        try {
            long actualSize = Files.size(file.realPath());
            if (actualSize != link.fileSize()) {
                throw new DocumentChangedException("文件大小与登记时不一致，请重新登记下载链接");
            }
            Instant lastModified = Files.getLastModifiedTime(file.realPath()).toInstant();
            return new DownloadTarget(link, file.realPath(), actualSize, lastModified);
        } catch (IOException e) {
            throw notFound();
        }
    }

    private Duration resolveTtl(Long ttlSeconds) {
        Duration ttl;
        if (ttlSeconds == null) {
            ttl = properties.getExpire().getDefaultTtl();
        } else {
            if (ttlSeconds <= 0) {
                throw new InvalidDownloadRequestException("ttlSeconds 必须大于 0");
            }
            ttl = Duration.ofSeconds(ttlSeconds);
        }
        Duration maxTtl = properties.getExpire().getMaxTtl();
        if (ttl.compareTo(maxTtl) > 0) {
            ttl = maxTtl;
        }
        return ttl;
    }

    private String generateCode(int length) {
        StringBuilder builder = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            builder.append(BASE62.charAt(secureRandom.nextInt(BASE62.length())));
        }
        return builder.toString();
    }

    private static String sanitizeFileName(String requested, String fallback) {
        String candidate = trimToNull(requested);
        if (candidate == null) {
            candidate = fallback;
        }
        candidate = candidate.replaceAll("[\\p{Cntrl}]", "").replace('/', '_').replace('\\', '_').trim();
        if (candidate.isEmpty()) {
            candidate = trimToNull(fallback) == null ? "download" : fallback;
        }
        if (candidate.length() > MAX_FILE_NAME_LENGTH) {
            candidate = candidate.substring(0, MAX_FILE_NAME_LENGTH);
        }
        return candidate;
    }

    private static String normalizeMd5(String md5) {
        String candidate = trimToNull(md5);
        if (candidate == null) {
            return null;
        }
        if (!MD5_PATTERN.matcher(candidate).matches()) {
            throw new InvalidDownloadRequestException("md5 必须是 32 位十六进制字符串");
        }
        return candidate.toLowerCase();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String maskCode(String code) {
        if (code.length() <= 2) {
            return "**";
        }
        return code.substring(0, 2) + "******";
    }

    private static DownloadLinkNotFoundException notFound() {
        return new DownloadLinkNotFoundException("下载链接不存在或已过期");
    }
}