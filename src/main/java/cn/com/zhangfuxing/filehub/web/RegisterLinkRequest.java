package cn.com.zhangfuxing.filehub.web;

public record RegisterLinkRequest(
        String root,
        String path,
        String fileName,
        String md5,
        Long ttlSeconds,
        String password) {
}