package cn.com.kingshine.downloadservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时在独立后台线程扫描所有共享目录，预生成视频封面并清理无效元数据，不阻塞应用启动。
 */
@Component
public class VideoThumbnailStartupScanner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(VideoThumbnailStartupScanner.class);

    private final VideoThumbnailService videoThumbnailService;

    public VideoThumbnailStartupScanner(VideoThumbnailService videoThumbnailService) {
        this.videoThumbnailService = videoThumbnailService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!videoThumbnailService.isEnabled()) {
            log.info("视频封面功能已关闭，不启动启动扫描线程");
            return;
        }
        if (!videoThumbnailService.isScanOnStartup()) {
            log.info("download.thumbnail.scan-on-startup=false，不启动启动扫描线程");
            return;
        }
        Thread scanner = new Thread(() -> {
            try {
                videoThumbnailService.scanAndClean();
            } catch (Throwable e) {
                log.warn("启动视频封面扫描线程执行失败: reason={}", e.getMessage(), e);
            }
        }, "video-thumbnail-scanner");
        scanner.setDaemon(true);
        scanner.start();
        log.info("已启动后台线程扫描共享目录视频封面: thread={}", scanner.getName());
    }
}