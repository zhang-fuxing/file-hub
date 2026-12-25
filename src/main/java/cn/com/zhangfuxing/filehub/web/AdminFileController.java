package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.auth.RootPermission;
import cn.com.zhangfuxing.filehub.config.RootPathRegistry;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.service.DownloadStreamer;
import cn.com.zhangfuxing.filehub.service.FileBrowserService;
import cn.com.zhangfuxing.filehub.service.FolderThumbnailService;
import cn.com.zhangfuxing.filehub.service.VideoThumbnailService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 管理页面的共享目录浏览、目录创建/删除、媒体访问与直接文件下载。
 * 认证关闭时保持开放；认证开启时按共享目录 READ/WRITE/DELETE 权限校验。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminFileController {

    private static final MediaType DEFAULT_MEDIA_TYPE = MediaType.APPLICATION_OCTET_STREAM;
    private static final Set<String> THUMBNAIL_EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif", "bmp");
    private static final long THUMBNAIL_FALLBACK_MAX_BYTES = 50L * 1024 * 1024;
    private static final int THUMBNAIL_CACHE_CAPACITY = 256;
    private static final MediaType IMAGE_JPEG = MediaType.IMAGE_JPEG;

    private final Map<String, byte[]> thumbnailCache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > THUMBNAIL_CACHE_CAPACITY;
        }
    };

    private final RootPathRegistry rootPathRegistry;
    private final FileBrowserService fileBrowserService;
    private final DownloadStreamer streamer;
    private final VideoThumbnailService videoThumbnailService;
    private final FolderThumbnailService folderThumbnailService;
    private final PermissionService permissionService;

    public AdminFileController(RootPathRegistry rootPathRegistry,
                               FileBrowserService fileBrowserService,
                               DownloadStreamer streamer,
                               VideoThumbnailService videoThumbnailService,
                               FolderThumbnailService folderThumbnailService,
                               PermissionService permissionService) {
        this.rootPathRegistry = rootPathRegistry;
        this.fileBrowserService = fileBrowserService;
        this.streamer = streamer;
        this.videoThumbnailService = videoThumbnailService;
        this.folderThumbnailService = folderThumbnailService;
        this.permissionService = permissionService;
    }

    @GetMapping("/files")
    public FileBrowserService.BrowseResponse browse(
            @RequestParam(required = false, defaultValue = "") String root,
            @RequestParam(required = false, defaultValue = "") String path,
            @RequestParam(required = false, defaultValue = "") String keyword,
            @RequestParam(required = false, defaultValue = "directory") String scope,
            @RequestParam(required = false, defaultValue = "name") String sort,
            @RequestParam(required = false, defaultValue = "asc") String order,
            @RequestParam(required = false, defaultValue = "0") int page,
            @RequestParam(required = false, defaultValue = "200") int size) {
        boolean allRoots = "all".equalsIgnoreCase(scope == null ? "" : scope.trim());
        Set<String> allowedRoots = allRoots ? permissionService.rootsWithPermission(RootPermission.READ) : null;
        if (!allRoots) {
            permissionService.requireRoot(root, RootPermission.READ);
        }
        return fileBrowserService.browse(root, path, keyword, scope, sort, order, page, size, allowedRoots);
    }

    @PostMapping("/directories")
    public ResponseEntity<FileBrowserService.FileEntry> createDirectory(@RequestBody DirectoryRequest request) {
        if (request == null) {
            throw new cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException("请求体不能为空");
        }
        permissionService.requireRoot(request.root(), RootPermission.WRITE);
        FileBrowserService.FileEntry entry = fileBrowserService.createDirectory(request.root(), request.path());
        return ResponseEntity.status(HttpStatus.CREATED).body(entry);
    }

    @DeleteMapping("/files")
    public ResponseEntity<Void> delete(@RequestParam String root, @RequestParam String path) {
        permissionService.requireRoot(root, RootPermission.DELETE);
        fileBrowserService.delete(root, path);
        return ResponseEntity.noContent().build();
    }

    @RequestMapping(path = "/files/download", method = RequestMethod.HEAD)
    public ResponseEntity<Void> head(@RequestParam String root, @RequestParam String path) {
        return buildHeadResponse(root, path, true);
    }

    @GetMapping("/files/download")
    public void download(
            @RequestParam String root,
            @RequestParam String path,
            @RequestHeader(value = "Range", required = false) String rangeHeader,
            @RequestHeader(value = "If-Range", required = false) String ifRangeHeader,
            HttpServletResponse response) throws IOException {
        streamFile(root, path, rangeHeader, ifRangeHeader, response, true);
    }

    /**
     * 媒体内联访问接口：用于 Android 客户端/播放器/图片查看器，返回 inline Content-Disposition 并允许私有缓存。
     */
    @RequestMapping(path = "/files/content", method = RequestMethod.HEAD)
    public ResponseEntity<Void> headContent(@RequestParam String root, @RequestParam String path) {
        return buildHeadResponse(root, path, false);
    }

    @GetMapping("/files/content")
    public void content(
            @RequestParam String root,
            @RequestParam String path,
            @RequestHeader(value = "Range", required = false) String rangeHeader,
            @RequestHeader(value = "If-Range", required = false) String ifRangeHeader,
            HttpServletResponse response) throws IOException {
        streamFile(root, path, rangeHeader, ifRangeHeader, response, false);
    }

    private ResponseEntity<Void> buildHeadResponse(String root, String path, boolean download) {
        permissionService.requireRoot(root, RootPermission.READ);
        RootPathRegistry.ResolvedFile file = rootPathRegistry.resolve(root, path);
        try {
            HttpHeaders headers = buildBaseHeaders(file, download);
            headers.setContentLength(Files.size(file.realPath()));
            return ResponseEntity.ok().headers(headers).build();
        } catch (IOException e) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
    }

    private void streamFile(String root, String path, String rangeHeader, String ifRangeHeader,
                            HttpServletResponse response, boolean download) throws IOException {
        permissionService.requireRoot(root, RootPermission.READ);
        RootPathRegistry.ResolvedFile file = rootPathRegistry.resolve(root, path);
        long totalSize;
        Instant lastModified;
        try {
            totalSize = Files.size(file.realPath());
            lastModified = Files.getLastModifiedTime(file.realPath()).toInstant();
        } catch (IOException e) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
        HttpHeaders headers = buildBaseHeaders(file, totalSize, lastModified, download);
        ResolvedRange range = resolveRange(rangeHeader, ifRangeHeader, totalSize, lastModified, headers);
        if (range.kind() == RangeKind.UNSATISFIABLE) {
            headers.set("Content-Range", "bytes */" + totalSize);
            response.setStatus(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE.value());
            applyHeaders(response, headers);
            response.setContentLengthLong(0);
            return;
        }
        if (range.kind() == RangeKind.FULL) {
            writeFile(response, headers, HttpStatus.OK, totalSize, file.realPath(), 0L, totalSize);
            return;
        }
        long length = range.end() - range.start() + 1;
        headers.set("Content-Range", "bytes " + range.start() + "-" + range.end() + "/" + totalSize);
        writeFile(response, headers, HttpStatus.PARTIAL_CONTENT, length, file.realPath(), range.start(), length);
    }

    /**
     * 缩略图接口：图片按比例缩放为 JPEG；视频封面持久化到磁盘与 SQLite 元数据（按原视频大小/修改时间复用，
     * 支持 H.264 的常见容器）；不支持的图片格式回退原图（不超过 50MB），视频无法抽帧时返回 400 由客户端展示占位图标。
     * 开启 file-hub.thumbnail.folder.enabled 后也支持传入文件夹路径，返回文件夹内第一张图片的缩略图。
     */
    @GetMapping("/files/thumbnail")
    public ResponseEntity<byte[]> thumbnail(
            @RequestParam String root,
            @RequestParam String path,
            @RequestParam(required = false, defaultValue = "320") int size) throws IOException {
        String rootName = root == null ? "" : root.trim();
        if (!StringUtils.hasText(rootName) || !StringUtils.hasText(path)) {
            throw new InvalidDownloadRequestException("root 和 path 不能为空");
        }
        permissionService.requireRoot(rootName, RootPermission.READ);
        Path rootPath = rootPathRegistry.rootPath(rootName);
        Path realPath = rootPathRegistry.resolveExisting(rootName, path);
        int target = Math.max(64, Math.min(size, 1024));

        if (Files.isDirectory(realPath)) {
            return folderThumbnail(rootName, rootPath, realPath, target);
        }
        if (!Files.isRegularFile(realPath)) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
        String relativePath = rootPathRegistry.relativePath(rootPath, realPath);
        return fileThumbnail(rootName, relativePath, realPath, target);
    }

    private ResponseEntity<byte[]> folderThumbnail(String rootName, Path rootPath, Path folderPath, int target)
            throws IOException {
        if (!folderThumbnailService.isEnabled()) {
            throw new DownloadLinkNotFoundException("未开启文件夹缩略图");
        }
        String relativePath = rootPathRegistry.relativePath(rootPath, folderPath);
        Path cover = folderThumbnailService.findCoverImage(rootPath, folderPath)
                .orElseThrow(() -> new DownloadLinkNotFoundException("文件夹内没有可用图片"));
        try {
            return imageThumbnail("folder|" + rootName + "|" + relativePath, cover, target);
        } catch (NoSuchFileException e) {
            folderThumbnailService.invalidate(folderPath);
            throw new DownloadLinkNotFoundException("文件夹内没有可用图片");
        }
    }

    private ResponseEntity<byte[]> fileThumbnail(String rootName, String relativePath, Path realPath, int target)
            throws IOException {
        long fileSize = Files.size(realPath);
        Instant lastModified = Files.getLastModifiedTime(realPath).toInstant();
        String fileName = realPath.getFileName().toString();

        if (videoThumbnailService.isVideoFileName(fileName)) {
            VideoThumbnailService.ThumbnailResult result =
                    videoThumbnailService.getOrGenerate(rootName, relativePath, realPath, target);
            String cacheKey = "video|" + rootName + "|" + relativePath + "|"
                    + fileSize + "|" + lastModified.toEpochMilli() + "|" + target
                    + "|" + result.generatedAt();
            return jpegResponse(result.bytes(), cacheKey);
        }
        return imageThumbnail("image|" + rootName + "|" + relativePath, realPath, target);
    }

    private ResponseEntity<byte[]> imageThumbnail(String cachePrefix, Path realPath, int target) throws IOException {
        long fileSize = Files.size(realPath);
        Instant lastModified = Files.getLastModifiedTime(realPath).toInstant();
        String fileName = realPath.getFileName().toString();
        String extension = extensionOf(fileName);

        if (!THUMBNAIL_EXTENSIONS.contains(extension)) {
            if (fileSize > THUMBNAIL_FALLBACK_MAX_BYTES) {
                throw new InvalidDownloadRequestException("不支持为该格式生成缩略图: " + extension);
            }
            return originalFileResponse(realPath, fileName, fileSize);
        }

        String cacheKey = cachePrefix + "|" + realPath + "|" + fileSize + "|"
                + lastModified.toEpochMilli() + "|" + target;
        byte[] cached = cachedThumbnail(cacheKey);
        if (cached == null) {
            cached = generateImageThumbnail(realPath, target);
            cacheThumbnail(cacheKey, cached);
        }
        if (cached == null) {
            if (fileSize > THUMBNAIL_FALLBACK_MAX_BYTES) {
                throw new InvalidDownloadRequestException("图片过大，无法生成缩略图");
            }
            return originalFileResponse(realPath, fileName, fileSize);
        }
        return jpegResponse(cached, cacheKey);
    }

    private static ResponseEntity<byte[]> originalFileResponse(Path realPath, String fileName, long fileSize)
            throws IOException {
        return ResponseEntity.ok()
                .contentType(MediaTypeFactory.getMediaType(fileName).orElse(DEFAULT_MEDIA_TYPE))
                .contentLength(fileSize)
                .header("Cache-Control", "private, max-age=300")
                .body(Files.readAllBytes(realPath));
    }

    /**
     * 查询视频封面当前元数据（状态、尺寸、抽帧时间、是否手动指定时间）；未生成过返回 status=MISSING。
     */
    @GetMapping("/files/thumbnail/meta")
    public ThumbnailInfoResponse thumbnailMeta(
            @RequestParam String root,
            @RequestParam String path) {
        permissionService.requireRoot(root, RootPermission.READ);
        RootPathRegistry.ResolvedFile file = resolveVideoFile(root, path);
        return toThumbnailInfoResponse(
                videoThumbnailService.getInfo(root.trim(), file.relativePath()));
    }

    /**
     * 重新抽取视频封面。timeSeconds 为空时恢复系统自动选帧；指定非负秒数则按该时间点抽帧并持久化。
     * 指定时间抽帧失败时不会覆盖已有可用封面。
     */
    @PostMapping("/files/thumbnail/refresh")
    public ThumbnailInfoResponse refreshThumbnail(@RequestBody RefreshThumbnailRequest request) throws IOException {
        if (request == null || !StringUtils.hasText(request.root()) || !StringUtils.hasText(request.path())) {
            throw new InvalidDownloadRequestException("root 和 path 不能为空");
        }
        permissionService.requireRoot(request.root(), RootPermission.WRITE);
        RootPathRegistry.ResolvedFile file = resolveVideoFile(request.root(), request.path());
        VideoThumbnailService.ThumbnailInfo info = videoThumbnailService.refresh(
                request.root().trim(), file.relativePath(), file.realPath(), request.timeSeconds());
        return toThumbnailInfoResponse(info);
    }

    private RootPathRegistry.ResolvedFile resolveVideoFile(String root, String path) {
        if (!StringUtils.hasText(root) || !StringUtils.hasText(path)) {
            throw new InvalidDownloadRequestException("root 和 path 不能为空");
        }
        RootPathRegistry.ResolvedFile file = rootPathRegistry.resolve(root.trim(), path);
        if (!Files.isRegularFile(file.realPath())) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
        if (!videoThumbnailService.isVideoFileName(file.fileName())) {
            throw new InvalidDownloadRequestException("仅视频文件支持调整封面");
        }
        return file;
    }

    private static ThumbnailInfoResponse toThumbnailInfoResponse(VideoThumbnailService.ThumbnailInfo info) {
        Double frameTimeSeconds = info.frameTimeMs() == null ? null : info.frameTimeMs() / 1000.0;
        return new ThumbnailInfoResponse(info.status(), info.width(), info.height(),
                frameTimeSeconds, info.customTime(), info.generatedAt());
    }

    private ResponseEntity<byte[]> jpegResponse(byte[] bytes, String cacheKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(IMAGE_JPEG);
        headers.setContentLength(bytes.length);
        headers.setCacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePrivate());
        headers.setETag("\"" + Integer.toHexString(cacheKey.hashCode()) + "\"");
        headers.set("X-Content-Type-Options", "nosniff");
        return ResponseEntity.ok().headers(headers).body(bytes);
    }

    private byte[] cachedThumbnail(String cacheKey) {
        synchronized (thumbnailCache) {
            return thumbnailCache.get(cacheKey);
        }
    }

    private void cacheThumbnail(String cacheKey, byte[] bytes) {
        if (bytes == null) {
            return;
        }
        synchronized (thumbnailCache) {
            thumbnailCache.put(cacheKey, bytes);
        }
    }

    private byte[] generateImageThumbnail(Path realPath, int targetSize) {
        try {
            BufferedImage source = ImageIO.read(realPath.toFile());
            if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
                return null;
            }
            return encodeScaledJpeg(source, targetSize);
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] encodeScaledJpeg(BufferedImage source, int targetSize) throws IOException {
        double scale = Math.min(1.0, (double) targetSize / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage thumbnail = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = thumbnail.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(thumbnail, "jpg", output)) {
            return null;
        }
        return output.toByteArray();
    }

    private static String extensionOf(String fileName) {
        int index = fileName.lastIndexOf('.');
        return index < 0 ? "" : fileName.substring(index + 1).toLowerCase(java.util.Locale.ROOT);
    }

    private void writeFile(HttpServletResponse response, HttpHeaders headers, HttpStatus status,
                           long contentLength, Path path, long start, long length) throws IOException {
        response.setStatus(status.value());
        applyHeaders(response, headers);
        response.setContentLengthLong(contentLength);
        streamer.write(path, start, length, response.getOutputStream());
    }

    private static void applyHeaders(HttpServletResponse response, HttpHeaders headers) {
        headers.forEach((name, values) -> {
            if (values == null || values.isEmpty()) {
                return;
            }
            response.setHeader(name, values.get(0));
            for (int i = 1; i < values.size(); i++) {
                response.addHeader(name, values.get(i));
            }
        });
    }

    private HttpHeaders buildBaseHeaders(RootPathRegistry.ResolvedFile file, boolean download) throws IOException {
        long size = Files.size(file.realPath());
        Instant lastModified = Files.getLastModifiedTime(file.realPath()).toInstant();
        return buildBaseHeaders(file, size, lastModified, download);
    }

    private HttpHeaders buildBaseHeaders(RootPathRegistry.ResolvedFile file, long size, Instant lastModified) {
        return buildBaseHeaders(file, size, lastModified, true);
    }

    private HttpHeaders buildBaseHeaders(RootPathRegistry.ResolvedFile file, long size, Instant lastModified,
                                         boolean download) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Accept-Ranges", "bytes");
        headers.setContentType(MediaTypeFactory.getMediaType(file.fileName()).orElse(DEFAULT_MEDIA_TYPE));
        ContentDisposition.Builder disposition = download ? ContentDisposition.attachment() : ContentDisposition.inline();
        headers.setContentDisposition(disposition
                .filename(file.fileName(), StandardCharsets.UTF_8)
                .build());
        String etag = "\"" + Long.toHexString(size) + "-" + Long.toHexString(lastModified.toEpochMilli()) + "\"";
        headers.setETag(etag);
        headers.setLastModified(lastModified.toEpochMilli());
        headers.setCacheControl(download ? CacheControl.noStore() : CacheControl.noCache().cachePrivate());
        headers.set("X-Content-Type-Options", "nosniff");
        return headers;
    }

    private static ResolvedRange resolveRange(String rangeHeader, String ifRangeHeader, long totalSize,
                                              Instant lastModified, HttpHeaders headers) {
        if (!StringUtils.hasText(rangeHeader)) {
            return ResolvedRange.full();
        }
        if (!isIfRangeSatisfied(ifRangeHeader, headers.getETag(), lastModified.toEpochMilli())) {
            return ResolvedRange.full();
        }
        List<HttpRange> ranges;
        try {
            ranges = HttpRange.parseRanges(rangeHeader);
        } catch (IllegalArgumentException e) {
            return ResolvedRange.full();
        }
        if (ranges.size() != 1) {
            return ResolvedRange.full();
        }
        long start;
        long end;
        try {
            HttpRange range = ranges.get(0);
            start = range.getRangeStart(totalSize);
            end = range.getRangeEnd(totalSize);
        } catch (IllegalArgumentException e) {
            return ResolvedRange.full();
        }
        if (start >= totalSize || end < start) {
            return ResolvedRange.unsatisfiable();
        }
        if (end >= totalSize) {
            end = totalSize - 1;
        }
        return ResolvedRange.partial(start, end);
    }

    private static boolean isIfRangeSatisfied(String ifRangeHeader, String etag, long lastModifiedMillis) {
        if (!StringUtils.hasText(ifRangeHeader)) {
            return true;
        }
        String candidate = ifRangeHeader.trim();
        if (etag != null && etag.equals(candidate)) {
            return true;
        }
        try {
            Instant ifRangeInstant = ZonedDateTime.parse(candidate, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            return ifRangeInstant.toEpochMilli() / 1000 == lastModifiedMillis / 1000;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private enum RangeKind {
        FULL, PARTIAL, UNSATISFIABLE
    }

    private record ResolvedRange(RangeKind kind, long start, long end) {
        static ResolvedRange full() {
            return new ResolvedRange(RangeKind.FULL, 0, -1);
        }

        static ResolvedRange unsatisfiable() {
            return new ResolvedRange(RangeKind.UNSATISFIABLE, 0, -1);
        }

        static ResolvedRange partial(long start, long end) {
            return new ResolvedRange(RangeKind.PARTIAL, start, end);
        }
    }

    public record DirectoryRequest(String root, String path) {
    }
}