package cn.com.zhangfuxing.filehub.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时自动备份元数据库；由 file-hub.backup.enabled / cron 控制，默认关闭。
 */
@Component
@ConditionalOnProperty(prefix = "file-hub.backup", name = "enabled", havingValue = "true")
public class BackupJob {

    private static final Logger log = LoggerFactory.getLogger(BackupJob.class);

    private final BackupService backupService;

    public BackupJob(BackupService backupService) {
        this.backupService = backupService;
    }

    @Scheduled(cron = "${file-hub.backup.cron:0 30 3 * * *}")
    public void scheduledBackup() {
        try {
            backupService.createBackup("scheduled");
        } catch (Exception e) {
            log.error("定时备份元数据库失败：{}", e.getMessage(), e);
        }
    }
}
