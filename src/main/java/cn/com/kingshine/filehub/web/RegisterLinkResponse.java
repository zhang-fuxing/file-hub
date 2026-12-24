package cn.com.kingshine.filehub.web;

import java.time.Instant;

public record RegisterLinkResponse(
        String code,
        String url,
        Instant expireAt) {
}