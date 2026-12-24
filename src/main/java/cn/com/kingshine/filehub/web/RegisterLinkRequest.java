package cn.com.kingshine.filehub.web;

public record RegisterLinkRequest(
        String root,
        String path,
        String fileName,
        String md5,
        Long ttlSeconds) {
}