package cn.com.kingshine.downloadservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时清理过期的未完成上传会话和临时文件。
 */
@Component
@ConditionalOnProperty(prefix = "download.cleanup", name = "enabled", havingValue = "true", matchIfMissing = true)
public class UploadCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(UploadCleanupJob.class);

    private final UploadService uploadService;

    public UploadCleanupJob(UploadService uploadService) {
        this.uploadService = uploadService;
    }

    @Scheduled(cron = "${download.cleanup.cron:0 */10 * * * *}")
    public void cleanupExpiredUploads() {
        try {
            int removed = uploadService.cleanupExpired();
            if (removed > 0) {
                log.info("清理过期上传会话 {} 个", removed);
            }
        } catch (Exception e) {
            log.error("清理过期上传会话失败", e);
        }
    }
}