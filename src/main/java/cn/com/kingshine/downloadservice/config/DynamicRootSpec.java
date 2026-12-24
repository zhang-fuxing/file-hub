package cn.com.kingshine.downloadservice.config;

/**
 * 管理页面维护的动态共享目录配置项。
 */
public record DynamicRootSpec(String name, String path, String missingPolicy) {
}