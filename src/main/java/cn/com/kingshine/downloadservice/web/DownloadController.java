package cn.com.kingshine.downloadservice.web;

import cn.com.kingshine.downloadservice.domain.DownloadLink;
import cn.com.kingshine.downloadservice.domain.DownloadTarget;
import cn.com.kingshine.downloadservice.service.DownloadLinkService;
import cn.com.kingshine.downloadservice.service.DownloadStreamer;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

@RestController
public class DownloadController {

    private static final MediaType DEFAULT_MEDIA_TYPE = MediaType.APPLICATION_OCTET_STREAM;

    private final DownloadLinkService service;

    private final DownloadStreamer streamer;

    public DownloadController(DownloadLinkService service, DownloadStreamer streamer) {
        this.service = service;
        this.streamer = streamer;
    }

    @RequestMapping(path = "/d/{code}", method = RequestMethod.HEAD)
    public ResponseEntity<Void> head(@PathVariable String code) {
        DownloadTarget target = service.open(code);
        HttpHeaders headers = buildBaseHeaders(target);
        headers.setContentLength(target.size());
        return ResponseEntity.ok().headers(headers).build();
    }

    @GetMapping("/d/{code}")
    public void download(
            @PathVariable String code,
            @RequestHeader(value = "Range", required = false) String rangeHeader,
            @RequestHeader(value = "If-Range", required = false) String ifRangeHeader,
            HttpServletResponse response) throws IOException {
        DownloadTarget target = service.open(code);
        long totalSize = target.size();
        HttpHeaders headers = buildBaseHeaders(target);
        ResolvedRange range = resolveRange(rangeHeader, ifRangeHeader, target, headers);

        if (range.kind() == RangeKind.UNSATISFIABLE) {
            headers.set("Content-Range", "bytes */" + totalSize);
            response.setStatus(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE.value());
            applyHeaders(response, headers);
            response.setContentLengthLong(0);
            return;
        }
        if (range.kind() == RangeKind.FULL) {
            writeFile(response, headers, HttpStatus.OK, totalSize, target, 0L, totalSize);
            return;
        }

        long length = range.end() - range.start() + 1;
        headers.set("Content-Range", "bytes " + range.start() + "-" + range.end() + "/" + totalSize);
        writeFile(response, headers, HttpStatus.PARTIAL_CONTENT, length, target, range.start(), length);
    }

    private void writeFile(HttpServletResponse response, HttpHeaders headers, HttpStatus status,
                           long contentLength, DownloadTarget target, long start, long length) throws IOException {
        response.setStatus(status.value());
        applyHeaders(response, headers);
        response.setContentLengthLong(contentLength);
        // 同步写出：当前请求线程（启用虚拟线程后为虚拟线程）阻塞在 socket 写时自动让出载体线程
        streamer.write(target.path(), start, length, response.getOutputStream());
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

    private HttpHeaders buildBaseHeaders(DownloadTarget target) {
        DownloadLink link = target.link();
        HttpHeaders headers = new HttpHeaders();
        headers.set("Accept-Ranges", "bytes");
        headers.setContentType(resolveMediaType(link.contentType()));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(link.fileName(), StandardCharsets.UTF_8)
                .build());
        headers.setETag(buildEtag(target));
        headers.setLastModified(target.lastModified().toEpochMilli());
        headers.setCacheControl(CacheControl.noStore());
        headers.set("X-Content-Type-Options", "nosniff");
        return headers;
    }

    private static MediaType resolveMediaType(String contentType) {
        if (!StringUtils.hasText(contentType)) {
            return DEFAULT_MEDIA_TYPE;
        }
        try {
            return MediaType.parseMediaType(contentType);
        } catch (InvalidMediaTypeException e) {
            return DEFAULT_MEDIA_TYPE;
        }
    }

    private static String buildEtag(DownloadTarget target) {
        DownloadLink link = target.link();
        String raw;
        if (StringUtils.hasText(link.md5())) {
            raw = link.md5();
        } else {
            raw = Long.toHexString(target.size()) + "-" + Long.toHexString(target.lastModified().toEpochMilli());
        }
        return "\"" + raw + "\"";
    }

    private ResolvedRange resolveRange(String rangeHeader, String ifRangeHeader, DownloadTarget target,
                                       HttpHeaders headers) {
        if (!StringUtils.hasText(rangeHeader)) {
            return ResolvedRange.full();
        }
        if (!isIfRangeSatisfied(ifRangeHeader, headers)) {
            return ResolvedRange.full();
        }
        List<HttpRange> ranges;
        try {
            ranges = HttpRange.parseRanges(rangeHeader);
        } catch (IllegalArgumentException e) {
            // 语法不合法的 Range 按 RFC 忽略，返回完整文件
            return ResolvedRange.full();
        }
        if (ranges.size() != 1) {
            // 只支持单段 Range，多段按忽略处理，返回完整文件
            return ResolvedRange.full();
        }
        long totalSize = target.size();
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

    private static boolean isIfRangeSatisfied(String ifRangeHeader, HttpHeaders headers) {
        if (!StringUtils.hasText(ifRangeHeader)) {
            return true;
        }
        String candidate = ifRangeHeader.trim();
        String etag = headers.getETag();
        if (etag != null && etag.equals(candidate)) {
            return true;
        }
        try {
            Instant ifRangeInstant = ZonedDateTime.parse(candidate, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
            long lastModified = headers.getLastModified();
            return lastModified > 0 && ifRangeInstant.toEpochMilli() / 1000 == lastModified / 1000;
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
}