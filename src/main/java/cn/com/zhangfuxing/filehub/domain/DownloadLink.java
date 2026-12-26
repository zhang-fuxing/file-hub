package cn.com.zhangfuxing.filehub.domain;

import java.time.Instant;

public record DownloadLink(
        String code,
        String root,
        String relativePath,
        String fileName,
        String contentType,
        String md5,
        long fileSize,
        Instant createdAt,
        Instant expireAt,
        String passwordHash) {

    public boolean passwordProtected() {
        return passwordHash != null && !passwordHash.isBlank();
    }
}