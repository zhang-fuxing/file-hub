package cn.com.zhangfuxing.filehub.domain;

import java.nio.file.Path;
import java.time.Instant;

public record DownloadTarget(
        DownloadLink link,
        Path path,
        long size,
        Instant lastModified) {
}