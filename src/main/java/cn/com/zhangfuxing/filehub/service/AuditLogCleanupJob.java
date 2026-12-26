package cn.com.zhangfuxing.filehub.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时按保留期清理过期审计日志；由 file-hub.cleanup.enabled / cron 控制。
 */
@Component
@ConditionalOnProperty(prefix = "file-hub.cleanup", name = "enabled", havingValue = "true", matchIfMissing = true)
public class AuditLogCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(AuditLogCleanupJob.class);

    private final AuditService auditService;

    public AuditLogCleanupJob(AuditService auditService) {
        this.auditService = auditService;
    }

    @Scheduled(cron = "${file-hub.cleanup.cron:0 */10 * * * *}")
    public void cleanupExpiredAuditLogs() {
        try {
            int removed = auditService.cleanupExpired();
            if (removed > 0) {
                log.info("清理过期审计日志 {} 条", removed);
            }
        } catch (Exception e) {
            log.error("清理过期审计日志失败", e);
        }
    }
}
