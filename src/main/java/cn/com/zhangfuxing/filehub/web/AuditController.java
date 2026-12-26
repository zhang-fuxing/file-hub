package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.service.AuditService;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 审计日志查询接口（仅管理员）：支持按操作、用户、根目录、结果、时间范围、关键字筛选与分页；
 * 支持按时间清空或全部清空（清空后补记一条清空日志）。
 */
@RestController
@RequestMapping("/api/admin/audit")
public class AuditController {

    private final AuditService auditService;
    private final PermissionService permissionService;

    public AuditController(AuditService auditService, PermissionService permissionService) {
        this.auditService = auditService;
        this.permissionService = permissionService;
    }

    @GetMapping
    public AuditService.AuditPage list(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String root,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) Long from,
            @RequestParam(required = false) Long to,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false, defaultValue = "1") int page,
            @RequestParam(required = false, defaultValue = "50") int size) {
        permissionService.requireAdmin();
        return auditService.page(action, actor, root, outcome, from, to, keyword, page, size);
    }

    @DeleteMapping
    public Map<String, Object> clear(@RequestParam(required = false) Long before) {
        permissionService.requireAdmin();
        int removed = auditService.deleteBefore(before);
        auditService.record("AUDIT_CLEAR", null, null, null, AuditService.SUCCESS,
                before == null ? "清空全部审计日志，删除 " + removed + " 条"
                        : "清空 " + before + " 之前的审计日志，删除 " + removed + " 条");
        return Map.of("removed", removed);
    }
}
