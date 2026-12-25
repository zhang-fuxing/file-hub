package cn.com.zhangfuxing.filehub.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * 启动时在独立后台线程扫描所有共享目录，预生成图片缩略图并清理无效元数据与孤立缩略图文件，不阻塞应用启动。
 */
@Component
public class ImageThumbnailStartupScanner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(ImageThumbnailStartupScanner.class);

    private final ImageThumbnailService imageThumbnailService;

    public ImageThumbnailStartupScanner(ImageThumbnailService imageThumbnailService) {
        this.imageThumbnailService = imageThumbnailService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!imageThumbnailService.isEnabled()) {
            log.info("图片缩略图功能已关闭，不启动图片缩略图扫描线程");
            return;
        }
        if (!imageThumbnailService.isScanOnStartup()) {
            log.info("file-hub.thumbnail.scan-on-startup=false，不启动图片缩略图扫描线程");
            return;
        }
        Thread scanner = new Thread(() -> {
            try {
                imageThumbnailService.scanAndClean();
            } catch (Throwable e) {
                log.warn("启动图片缩略图扫描线程执行失败: reason={}", e.getMessage(), e);
            }
        }, "image-thumbnail-scanner");
        scanner.setDaemon(true);
        scanner.start();
        log.info("已启动后台线程扫描共享目录图片缩略图: thread={}", scanner.getName());
    }
}