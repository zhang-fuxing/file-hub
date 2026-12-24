package cn.com.kingshine.downloadservice.web;

import java.time.Instant;

public record RegisterLinkResponse(
        String code,
        String url,
        Instant expireAt) {
}