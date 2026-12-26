package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.service.AuditService;
import cn.com.zhangfuxing.filehub.service.BackupService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 元数据库备份管理（仅管理员）：查看备份列表、立即备份、删除备份文件。
 * 备份文件保存在 file-hub.backup.directory，定时备份由 BackupJob 按 file-hub.backup.cron 执行。
 */
@RestController
@RequestMapping("/api/admin/backups")
public class BackupController {

    private final BackupService backupService;
    private final PermissionService permissionService;
    private final AuditService auditService;

    public BackupController(BackupService backupService, PermissionService permissionService,
                            AuditService auditService) {
        this.backupService = backupService;
        this.permissionService = permissionService;
        this.auditService = auditService;
    }

    @GetMapping
    public List<BackupService.BackupFile> list() {
        permissionService.requireAdmin();
        return backupService.listBackups();
    }

    @PostMapping
    public ResponseEntity<BackupService.BackupFile> create() {
        permissionService.requireAdmin();
        BackupService.BackupFile created = backupService.createBackup("manual");
        auditService.record("BACKUP_CREATE", null, null, created.name(), AuditService.SUCCESS,
                "size=" + created.size());
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @DeleteMapping("/{name}")
    public ResponseEntity<Void> delete(@PathVariable String name) {
        permissionService.requireAdmin();
        backupService.deleteBackup(name);
        auditService.record("BACKUP_DELETE", null, null, name, AuditService.SUCCESS, null);
        return ResponseEntity.noContent().build();
    }
}
