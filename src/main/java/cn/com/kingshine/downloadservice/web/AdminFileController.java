package cn.com.kingshine.downloadservice.web;

import cn.com.kingshine.downloadservice.config.RootPathRegistry;
import cn.com.kingshine.downloadservice.exception.DownloadLinkNotFoundException;
import cn.com.kingshine.downloadservice.service.DownloadStreamer;
import cn.com.kingshine.downloadservice.service.FileBrowserService;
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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 管理页面的共享目录浏览、目录创建/删除与直接文件下载（无认证，仅用于内网/受信任环境）。
 */
@RestController
@RequestMapping("/api/admin")
public class AdminFileController {

    private static final MediaType DEFAULT_MEDIA_TYPE = MediaType.APPLICATION_OCTET_STREAM;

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
        RootPathRegistry.ResolvedFile file = rootPathRegistry.resolve(root, path);
        try {
            HttpHeaders headers = buildBaseHeaders(file);
            headers.setContentLength(Files.size(file.realPath()));
            return ResponseEntity.ok().headers(headers).build();
        } catch (IOException e) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
    }

    @GetMapping("/files/download")
    public void download(
            @RequestParam String root,
            @RequestParam String path,
            @RequestHeader(value = "Range", required = false) String rangeHeader,
            @RequestHeader(value = "If-Range", required = false) String ifRangeHeader,
            HttpServletResponse response) throws IOException {
        RootPathRegistry.ResolvedFile file = rootPathRegistry.resolve(root, path);
        long totalSize;
        Instant lastModified;
        try {
            totalSize = Files.size(file.realPath());
            lastModified = Files.getLastModifiedTime(file.realPath()).toInstant();
        } catch (IOException e) {
            throw new DownloadLinkNotFoundException("文件不存在");
        }
        HttpHeaders headers = buildBaseHeaders(file, totalSize, lastModified);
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

    private HttpHeaders buildBaseHeaders(RootPathRegistry.ResolvedFile file) throws IOException {
        long size = Files.size(file.realPath());
        Instant lastModified = Files.getLastModifiedTime(file.realPath()).toInstant();
        return buildBaseHeaders(file, size, lastModified);
    }

    private HttpHeaders buildBaseHeaders(RootPathRegistry.ResolvedFile file, long size, Instant lastModified) {
        HttpHeaders headers = new HttpHeaders();
        headers.set("Accept-Ranges", "bytes");
        headers.setContentType(MediaTypeFactory.getMediaType(file.fileName()).orElse(DEFAULT_MEDIA_TYPE));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8)
                .build());
        String etag = "\"" + Long.toHexString(size) + "-" + Long.toHexString(lastModified.toEpochMilli()) + "\"";
        headers.setETag(etag);
        headers.setLastModified(lastModified.toEpochMilli());
        headers.setCacheControl(CacheControl.noStore());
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