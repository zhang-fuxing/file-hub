package cn.com.kingshine.downloadservice.web;

public record RegisterLinkRequest(
        String root,
        String path,
        String fileName,
        String md5,
        Long ttlSeconds) {
}