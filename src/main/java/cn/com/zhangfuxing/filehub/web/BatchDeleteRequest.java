package cn.com.zhangfuxing.filehub.web;

import java.util.List;

/**
 * 批量删除请求体。recursive=true 时目录递归删除（包含非空目录及其中全部内容）；未传或 false 时仍只允许删除空目录。
 * 使用 Boolean 包装类型以兼容 Jackson 3 对缺失基本类型字段默认报错的严格模式。
 */
public record BatchDeleteRequest(List<Item> items, Boolean recursive) {

    public boolean recursiveEnabled() {
        return Boolean.TRUE.equals(recursive);
    }

    public record Item(String root, String path) {
    }
}
