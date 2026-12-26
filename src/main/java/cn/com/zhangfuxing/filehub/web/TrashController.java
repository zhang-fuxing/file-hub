package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.auth.RootPermission;
import cn.com.zhangfuxing.filehub.exception.DownloadLinkNotFoundException;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.service.AuditService;
import cn.com.zhangfuxing.filehub.service.TrashService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 回收站接口：列出已删除条目（按 DELETE 权限过滤共享目录）、还原、永久删除、清空某个共享目录的回收站。
 */
@RestController
@RequestMapping("/api/admin/trash")
public class TrashController {

    private final TrashService trashService;
    private final PermissionService permissionService;
    private final AuditService auditService;

    public TrashController(TrashService trashService, PermissionService permissionService,
                           AuditService auditService) {
        this.trashService = trashService;
        this.permissionService = permissionService;
        this.auditService = auditService;
    }

    @GetMapping
    public List<TrashService.TrashItem> list() {
        Set<String> allowedRoots = permissionService.rootsWithPermission(RootPermission.DELETE);
        List<TrashService.TrashItem> items = trashService.list(allowedRoots);
        if (!permissionService.isAuthEnabled()) {
            return items;
        }
        return items.stream()
                .filter(item -> permissionService.hasPathPermission(item.root(), item.originalPath(),
                        RootPermission.DELETE))
                .toList();
    }

    @PostMapping("/{id}/restore")
    public TrashService.TrashItem restore(@PathVariable String id) {
        TrashService.TrashItem item = requireItem(id);
        permissionService.requirePathTree(item.root(), item.originalPath(), RootPermission.WRITE);
        TrashService.TrashItem restored = trashService.restore(id);
        auditService.record("TRASH_RESTORE", item.root(), item.originalPath(), id, AuditService.SUCCESS, null);
        return restored;
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> purge(@PathVariable String id) {
        TrashService.TrashItem item = requireItem(id);
        permissionService.requirePathTree(item.root(), item.originalPath(), RootPermission.DELETE);
        trashService.purge(id);
        auditService.record("TRASH_PURGE", item.root(), item.originalPath(), id, AuditService.SUCCESS, null);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/empty")
    public Map<String, Object> empty(@RequestBody EmptyRequest request) {
        if (request == null || request.root() == null || request.root().isBlank()) {
            throw new InvalidDownloadRequestException("root 不能为空");
        }
        String rootName = request.root().trim();
        permissionService.requireRoot(rootName, RootPermission.DELETE);
        int removed = trashService.empty(rootName);
        auditService.record("TRASH_EMPTY", rootName, null, null, AuditService.SUCCESS, "removed=" + removed);
        return Map.of("root", rootName, "removed", removed);
    }

    private TrashService.TrashItem requireItem(String id) {
        TrashService.TrashItem item = trashService.find(id);
        if (item == null) {
            throw new DownloadLinkNotFoundException("回收站条目不存在");
        }
        return item;
    }

    public record EmptyRequest(String root) {
    }
}
