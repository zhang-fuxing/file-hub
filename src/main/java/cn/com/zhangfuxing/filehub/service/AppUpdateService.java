package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 客户端更新：更新资源与元数据统一保存在 file-hub.updates.directory（默认 ./metadata/updates）下。
 * 元数据：&lt;directory&gt;/&lt;platform&gt;.json；资源：&lt;directory&gt;/&lt;platform&gt;/&lt;fileName&gt;。
 * 也可直接手写元数据文件（字段：platform/versionName/versionCode/fileName/size/sha256/notes/publishedAt），
 * 并把手动放置的资源文件放到对应目录即可被读取。
 */
@Service
public class AppUpdateService {

    private static final Logger log = LoggerFactory.getLogger(AppUpdateService.class);

    private static final Pattern PLATFORM_PATTERN = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");
    private static final int MAX_FILE_NAME_LENGTH = 160;

    private final FileHubProperties properties;
    private final ObjectMapper objectMapper;

    public AppUpdateService(FileHubProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public Path updatesDirectory() {
        String configured = properties.getUpdates().getDirectory();
        String dir = configured == null || configured.isBlank() ? "./metadata/updates" : configured.trim();
        return Path.of(dir).toAbsolutePath().normalize();
    }

    public synchronized List<AppUpdateView> list() {
        Path dir = updatesDirectory();
        List<AppUpdateView> views = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return views;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.json")) {
            for (Path metaFile : stream) {
                StoredUpdate update = readMeta(metaFile);
                if (update != null && artifactFile(update) != null) {
                    views.add(toView(update));
                }
            }
        } catch (IOException e) {
            log.warn("读取更新元数据目录失败：{}", e.getMessage());
        }
        views.sort(Comparator.comparing(AppUpdateView::platform));
        return views;
    }

    public synchronized Optional<AppUpdateView> latest(String platformInput) {
        String platform = normalizePlatform(platformInput);
        StoredUpdate stored = readMeta(metaFile(platform));
        if (stored == null || artifactFile(stored) == null) {
            return Optional.empty();
        }
        return Optional.of(toView(stored));
    }

    /** 发布或覆盖更新包：写入资源文件、计算 SHA-256/大小并保存元数据。 */
    public synchronized AppUpdateView publish(String platformInput, String versionNameInput, Integer versionCode,
                                              String notes, String originalFileName, InputStream body) throws IOException {
        String platform = normalizePlatform(platformInput);
        String versionName = normalizeVersionName(versionNameInput);
        String fileName = sanitizeFileName(originalFileName, platform);
        String safeNotes = notes == null ? "" : notes.trim();
        if (safeNotes.length() > 4000) {
            safeNotes = safeNotes.substring(0, 4000);
        }
        Path dir = updatesDirectory();
        Path platformDir = dir.resolve(platform).normalize();
        if (!platformDir.startsWith(dir)) {
            throw new InvalidDownloadRequestException("更新平台非法");
        }
        Files.createDirectories(platformDir);
        Path artifact = platformDir.resolve(fileName).normalize();
        if (!artifact.startsWith(platformDir)) {
            throw new InvalidDownloadRequestException("更新包文件名非法");
        }
        Path tmp = platformDir.resolve(".upload-" + UUID.randomUUID() + ".tmp");
        long size;
        String sha256;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (DigestInputStream digestIn = new DigestInputStream(body, digest)) {
                Files.copy(digestIn, tmp, StandardCopyOption.REPLACE_EXISTING);
            }
            size = Files.size(tmp);
            if (size <= 0) {
                throw new InvalidDownloadRequestException("更新包内容不能为空");
            }
            sha256 = HexFormat.of().formatHex(digest.digest());
            StoredUpdate previous = readMeta(metaFile(platform));
            Files.move(tmp, artifact, StandardCopyOption.REPLACE_EXISTING);
            if (previous != null && previous.fileName() != null && !previous.fileName().equals(fileName)) {
                deleteArtifactQuietly(platformDir, previous.fileName());
            }
            StoredUpdate stored = new StoredUpdate(platform, versionName, versionCode, fileName, size, sha256,
                    safeNotes, Instant.now());
            writeMeta(stored);
            return toView(stored);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** 只更新元数据（版本号/说明），要求已存在上传过的更新包记录。 */
    public synchronized AppUpdateView saveMeta(String platformInput, String versionNameInput, Integer versionCode,
                                               String notes) {
        String platform = normalizePlatform(platformInput);
        StoredUpdate previous = readMeta(metaFile(platform));
        if (previous == null || artifactFile(previous) == null) {
            throw new InvalidDownloadRequestException("尚未上传该平台的更新包");
        }
        String versionName = normalizeVersionName(versionNameInput);
        String safeNotes = notes == null ? "" : notes.trim();
        if (safeNotes.length() > 4000) {
            safeNotes = safeNotes.substring(0, 4000);
        }
        StoredUpdate updated = new StoredUpdate(platform, versionName, versionCode, previous.fileName(),
                previous.size(), previous.sha256(), safeNotes, Instant.now());
        try {
            writeMeta(updated);
        } catch (IOException e) {
            throw new IllegalStateException("保存更新元数据失败: " + e.getMessage(), e);
        }
        return toView(updated);
    }

    public synchronized void delete(String platformInput) {
        String platform = normalizePlatform(platformInput);
        StoredUpdate stored = readMeta(metaFile(platform));
        Path dir = updatesDirectory();
        Path platformDir = dir.resolve(platform);
        if (stored != null) {
            deleteArtifactQuietly(platformDir, stored.fileName());
        }
        try {
            Files.deleteIfExists(metaFile(platform));
            if (Files.isDirectory(platformDir)) {
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(platformDir)) {
                    if (!stream.iterator().hasNext()) {
                        Files.deleteIfExists(platformDir);
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("删除更新包失败: " + e.getMessage(), e);
        }
    }

    /** 打开更新包资源用于下载；返回文件名与路径。 */
    public synchronized Artifact openArtifact(String platformInput) {
        String platform = normalizePlatform(platformInput);
        StoredUpdate stored = readMeta(metaFile(platform));
        if (stored == null) {
            throw new DownloadLinkNotFoundException("该平台暂无更新包");
        }
        Path artifact = artifactFile(stored);
        if (artifact == null) {
            throw new DownloadLinkNotFoundException("更新包文件不存在");
        }
        return new Artifact(stored.fileName(), artifact, stored.size());
    }

    public static void copyArtifact(Path file, OutputStream out) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            in.transferTo(out);
        }
    }

    private Path metaFile(String platform) {
        return updatesDirectory().resolve(platform + ".json");
    }

    private Path artifactFile(StoredUpdate update) {
        if (update == null || update.fileName() == null || update.fileName().isBlank()) {
            return null;
        }
        Path dir = updatesDirectory();
        Path platformDir = dir.resolve(update.platform() == null ? "" : update.platform()).normalize();
        Path file = platformDir.resolve(update.fileName()).normalize();
        if (!platformDir.startsWith(dir) || !file.startsWith(platformDir)) {
            return null;
        }
        return Files.isRegularFile(file) ? file : null;
    }

    private StoredUpdate readMeta(Path metaFile) {
        if (!Files.isRegularFile(metaFile)) {
            return null;
        }
        try {
            String json = Files.readString(metaFile, StandardCharsets.UTF_8);
            StoredUpdate stored = objectMapper.readValue(json, StoredUpdate.class);
            if (stored == null || stored.versionName() == null || stored.versionName().isBlank()
                    || stored.fileName() == null || stored.fileName().isBlank()) {
                return null;
            }
            String platform = stored.platform() == null || stored.platform().isBlank()
                    ? metaFile.getFileName().toString().replaceFirst("\\.json$", "")
                    : stored.platform();
            if (!PLATFORM_PATTERN.matcher(platform).matches() || stored.fileName().contains("/")
                    || stored.fileName().contains("\\") || stored.fileName().equals(".")
                    || stored.fileName().equals("..")) {
                return null;
            }
            return new StoredUpdate(platform, stored.versionName(), stored.versionCode(), stored.fileName(),
                    stored.size(), stored.sha256(), stored.notes(), stored.publishedAt());
        } catch (IOException | RuntimeException e) {
            log.warn("读取更新元数据失败，file={}，error={}", metaFile, e.getMessage());
            return null;
        }
    }

    private void writeMeta(StoredUpdate stored) throws IOException {
        Path dir = updatesDirectory();
        Files.createDirectories(dir);
        Path target = metaFile(stored.platform());
        Path tmp = dir.resolve("." + stored.platform() + ".json.tmp");
        Files.writeString(tmp, objectMapper.writeValueAsString(stored), StandardCharsets.UTF_8);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private void deleteArtifactQuietly(Path platformDir, String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return;
        }
        Path file = platformDir.resolve(fileName).normalize();
        if (!file.startsWith(platformDir)) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("删除旧更新包失败，file={}，error={}", file, e.getMessage());
        }
    }

    private static AppUpdateView toView(StoredUpdate stored) {
        return new AppUpdateView(stored.platform(), stored.versionName(), stored.versionCode(), stored.fileName(),
                stored.size(), stored.sha256(), stored.notes() == null ? "" : stored.notes(), stored.publishedAt(),
                "/api/app-updates/" + stored.platform() + "/download");
    }

    private static String normalizePlatform(String input) {
        String platform = input == null ? "" : input.trim().toLowerCase(Locale.ROOT);
        if (!PLATFORM_PATTERN.matcher(platform).matches()) {
            throw new InvalidDownloadRequestException("platform 非法（仅支持小写字母、数字、-、_）");
        }
        return platform;
    }

    private static String normalizeVersionName(String input) {
        String version = input == null ? "" : input.trim();
        if (version.isEmpty()) {
            throw new InvalidDownloadRequestException("versionName 不能为空");
        }
        if (version.length() > 64) {
            throw new InvalidDownloadRequestException("versionName 过长（最多 64 个字符）");
        }
        for (int i = 0; i < version.length(); i++) {
            char c = version.charAt(i);
            if (c < 0x20 || c == '/' || c == '\\') {
                throw new InvalidDownloadRequestException("versionName 包含非法字符");
            }
        }
        return version;
    }

    private static String sanitizeFileName(String input, String fallbackPrefix) {
        String name = input == null ? "" : input.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        StringBuilder clean = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c >= 0x20 && c != '/' && c != '\\' && c != ':' && c != '*' && c != '?' && c != '"'
                    && c != '<' && c != '>' && c != '|') {
                clean.append(c);
            }
        }
        name = clean.toString().trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            name = fallbackPrefix + "-update.bin";
        }
        if (name.length() > MAX_FILE_NAME_LENGTH) {
            String extension = "";
            int dot = name.lastIndexOf('.');
            if (dot > 0 && name.length() - dot <= 16) {
                extension = name.substring(dot);
            }
            name = name.substring(0, MAX_FILE_NAME_LENGTH - extension.length()) + extension;
        }
        return name;
    }

    public record StoredUpdate(String platform, String versionName, Integer versionCode, String fileName,
                               long size, String sha256, String notes, Instant publishedAt) {
    }

    public record AppUpdateView(String platform, String versionName, Integer versionCode, String fileName,
                                long size, String sha256, String notes, Instant publishedAt, String downloadUrl) {
    }

    public record Artifact(String fileName, Path path, long size) {
    }
}
