package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.service.StorageStatsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 存储面板接口（仅管理员）：统计各共享目录容量、文件数、类型分布、回收站占用与最大文件。
 */
@RestController
@RequestMapping("/api/admin/storage")
public class StorageController {

    private final StorageStatsService storageStatsService;
    private final PermissionService permissionService;

    public StorageController(StorageStatsService storageStatsService, PermissionService permissionService) {
        this.storageStatsService = storageStatsService;
        this.permissionService = permissionService;
    }

    @GetMapping("/overview")
    public StorageStatsService.Overview overview(
            @RequestParam(required = false, defaultValue = "false") boolean refresh) {
        permissionService.requireAdmin();
        return storageStatsService.overview(refresh);
    }
}
