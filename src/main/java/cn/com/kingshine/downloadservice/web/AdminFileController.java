package cn.com.kingshine.downloadservice.web;

import cn.com.kingshine.downloadservice.config.RootPathRegistry;
import cn.com.kingshine.downloadservice.exception.DownloadLinkNotFoundException;
import cn.com.kingshine.downloadservice.service.DownloadStreamer;
import cn.com.kingshine.downloadservice.service.FileBrowserService;
import jakarta.servlet.http.HttpServletResponse;
import org.jcodec.api.awt.AWTFrameGrab;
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
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;

/**
 * 管理页面的共享目录浏览、目录创建/删除与直接文件下载（无认证，仅用于内网/受信任环境）。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminFileController {

    private static final MediaType DEFAULT_MEDIA_TYPE = MediaType.APPLICATION_OCTET_STREAM;
    private static final Set<String> THUMBNAIL_EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif", "bmp");
    private static final Set<String> VIDEO_THUMBNAIL_EXTENSIONS = Set.of(
            "mp4", "m4v", "mov", "mkv", "webm", "3gp", "avi", "flv", "ts", "mpg", "mpeg", "wmv");
    private static final long THUMBNAIL_FALLBACK_MAX_BYTES = 50L * 1024 * 1024;
    private static final int THUMBNAIL_CACHE_CAPACITY = 256;
    private static final int VIDEO_THUMBNAIL_CONCURRENCY = 2;
    private static final MediaType IMAGE_JPEG = MediaType.IMAGE_JPEG;

    private final Map<String, byte[]> thumbnailCache = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
            return size() > THUMBNAIL_CACHE_CAPACITY;
        }
    };

    private final Set<String> failedVideoThumbnailCache = Collections.newSetFromMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > THUMBNAIL_CACHE_CAPACITY;
                }
            });

    private final Semaphore videoThumbnailSemaphore = new Semaphore(VIDEO_THUMBNAIL_CONCURRENCY, true);

    private final RootPathRegistry rootPathRegistry;
    private final FileBrowserService fileBrowserService;
    private final DownloadStreamer streamer;

    public AdminFileController(RootPathRegistry rootPathRegistry,
                               FileBrowserService fileBrowserService,
                               DownloadStreamer streamer) {
        this.rootPathRegistry = rootPathRegistry;
        this.fileBrowserService = fileBrowserService;
        this.streamer = streamer;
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
        return fileBrowserService.browse(root, path, keyword, scope, sort, order, page, size);
    }

    @PostMapping("/directories")
    public ResponseEntity<FileBrowserService.FileEntry> createDirectory(@RequestBody DirectoryRequest request) {
        if (request == null) {
            throw new cn.com.kingshine.downloadservice.exception.InvalidDownloadRequestException("请求体不能为空");
        }
        FileBrowserService.FileEntry entry = fileBrowserService.createDirectory(request.root(), request.path());
        return ResponseEntity.status(HttpStatus.CREATED).body(entry);
    }

    @DeleteMapping("/files")
    public ResponseEntity<Void> delete(@RequestParam String root, @RequestParam String path) {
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
     * 缩略图接口：图片按比例缩放为 JPEG；视频抽取首帧生成 JPEG 封面（纯 Java JCodec，支持 H.264 的常见容器）；
     * 不支持的图片格式回退原图（不超过 50MB），视频无法抽帧时返回 400 由客户端展示占位图标。
     */
    @GetMapping("/files/thumbnail")
    public ResponseEntity<byte[]> thumbnail(
            @RequestParam String root,
            @RequestParam String path,
            @RequestParam(required = false, defaultValue = "320") int size) throws IOException {
        RootPathRegistry.ResolvedFile file = rootPathRegistry.resolve(root, path);
        Path realPath = file.realPath();
        if (!Files.isRegularFile(realPath)) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
        int target = Math.max(64, Math.min(size, 1024));
        long fileSize = Files.size(realPath);
        Instant lastModified = Files.getLastModifiedTime(realPath).toInstant();
        String extension = extensionOf(file.fileName());

        if (VIDEO_THUMBNAIL_EXTENSIONS.contains(extension)) {
            return videoThumbnail(realPath, fileSize, lastModified, target);
        }

        if (!THUMBNAIL_EXTENSIONS.contains(extension)) {
            if (fileSize > THUMBNAIL_FALLBACK_MAX_BYTES) {
                throw new cn.com.kingshine.downloadservice.exception.InvalidDownloadRequestException(
                        "不支持为该格式生成缩略图: " + extension);
            }
            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(MediaTypeFactory.getMediaType(file.fileName()).orElse(DEFAULT_MEDIA_TYPE))
                    .contentLength(fileSize)
                    .header("Cache-Control", "private, max-age=300");
            return builder.body(Files.readAllBytes(realPath));
        }

        String cacheKey = realPath + "|" + fileSize + "|" + lastModified.toEpochMilli() + "|" + target;
        byte[] cached = cachedThumbnail(cacheKey);
        if (cached == null) {
            cached = generateImageThumbnail(realPath, target);
            cacheThumbnail(cacheKey, cached);
        }
        if (cached == null) {
            if (fileSize > THUMBNAIL_FALLBACK_MAX_BYTES) {
                throw new cn.com.kingshine.downloadservice.exception.InvalidDownloadRequestException("图片过大，无法生成缩略图");
            }
            ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                    .contentType(MediaTypeFactory.getMediaType(file.fileName()).orElse(DEFAULT_MEDIA_TYPE))
                    .contentLength(fileSize)
                    .header("Cache-Control", "private, max-age=300");
            return builder.body(Files.readAllBytes(realPath));
        }
        return jpegResponse(cached, cacheKey);
    }

    private ResponseEntity<byte[]> videoThumbnail(Path realPath, long fileSize, Instant lastModified, int target) {
        String cacheKey = "video|" + realPath + "|" + fileSize + "|" + lastModified.toEpochMilli() + "|" + target;
        byte[] cached = cachedThumbnail(cacheKey);
        if (cached == null) {
            boolean failed;
            synchronized (failedVideoThumbnailCache) {
                failed = failedVideoThumbnailCache.contains(cacheKey);
            }
            if (!failed) {
                cached = generateVideoThumbnail(realPath, target);
                if (cached != null) {
                    cacheThumbnail(cacheKey, cached);
                } else {
                    synchronized (failedVideoThumbnailCache) {
                        failedVideoThumbnailCache.add(cacheKey);
                    }
                }
            }
        }
        if (cached == null) {
            throw new cn.com.kingshine.downloadservice.exception.InvalidDownloadRequestException(
                    "无法为该视频生成封面，当前支持 H.264 编码的 MP4/MOV/MKV 等常见格式");
        }
        return jpegResponse(cached, cacheKey);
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

    private ResponseEntity<byte[]> jpegResponse(byte[] bytes, String cacheKey) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(IMAGE_JPEG);
        headers.setContentLength(bytes.length);
        headers.setCacheControl(CacheControl.maxAge(Duration.ofMinutes(10)).cachePrivate());
        headers.setETag("\"" + Integer.toHexString(cacheKey.hashCode()) + "\"");
        headers.set("X-Content-Type-Options", "nosniff");
        return ResponseEntity.ok().headers(headers).body(bytes);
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

    private byte[] generateVideoThumbnail(Path realPath, int targetSize) {
        boolean acquired = false;
        try {
            videoThumbnailSemaphore.acquire();
            acquired = true;
            BufferedImage frame = extractVideoFrame(realPath);
            if (frame == null || frame.getWidth() <= 0 || frame.getHeight() <= 0) {
                return null;
            }
            return encodeScaledJpeg(frame, targetSize);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Throwable e) {
            return null;
        } finally {
            if (acquired) {
                videoThumbnailSemaphore.release();
            }
        }
    }

    private BufferedImage extractVideoFrame(Path realPath) {
        File file = realPath.toFile();
        try {
            BufferedImage frame = AWTFrameGrab.getFrame(file, 1.0);
            if (frame != null) {
                return frame;
            }
        } catch (Throwable ignored) {
            // 视频短于 1 秒或抽帧失败时回退到首帧
        }
        try {
            return AWTFrameGrab.getFrame(file, 0.0);
        } catch (Throwable ignored) {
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