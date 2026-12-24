package cn.com.kingshine.downloadservice.service;

import cn.com.kingshine.downloadservice.store.DownloadLinkStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 定时清理 SQLite / H2 中已过期的映射记录；Redis 依赖 key TTL。
 */
@Component
@ConditionalOnProperty(prefix = "download.cleanup", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DownloadLinkCleanupJob {

    private static final Logger log = LoggerFactory.getLogger(DownloadLinkCleanupJob.class);

    private final DownloadLinkStore store;

    private final Clock clock;

    public DownloadLinkCleanupJob(DownloadLinkStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Scheduled(cron = "${download.cleanup.cron:0 */10 * * * *}")
    public void cleanupExpiredLinks() {
        try {
            int removed = store.deleteExpired(clock.instant());
            if (removed > 0) {
                log.info("清理过期下载链接 {} 条", removed);
            }
        } catch (Exception e) {
            log.error("清理过期下载链接失败", e);
        }
    }
}