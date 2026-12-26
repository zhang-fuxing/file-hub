package cn.com.zhangfuxing.filehub.web;

import java.util.List;

/**
 * 批量删除结果：逐项返回成功删除与失败原因（单项失败不影响其余条目，权限/参数校验失败仍整体返回 4xx）。
 */
public record BatchDeleteResponse(List<DeletedItem> deleted, List<FailedItem> failed) {

    public record DeletedItem(String root, String path) {
    }

    public record FailedItem(String root, String path, String code, String message) {
    }
}
