package cn.com.zhangfuxing.filehub.web;

import java.time.Instant;

public record RegisterLinkResponse(
        String code,
        String url,
        Instant expireAt) {
}