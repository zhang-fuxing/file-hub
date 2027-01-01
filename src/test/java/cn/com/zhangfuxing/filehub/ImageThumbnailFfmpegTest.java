package cn.com.zhangfuxing.filehub;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.service.ImageThumbnailService;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证启用 ffmpeg 时缩略图/大图预览走外部快速缩放，以及 ffmpeg 启动失败时回退内置 ImageIO 解码。
 */
class ImageThumbnailFfmpegTest {

    @Test
    void previewAndThumbnailUseFfmpegWhenEnabledAndFallBackWhenLaunchFails() throws Exception {
        String executable = resolveFfmpeg();
        Assumptions.assumeTrue(executable != null, "未找到 ffmpeg，跳过 ffmpeg 缩略图/预览测试");

        Path dir = Files.createTempDirectory("file-hub-image-thumb-ffmpeg-");
        ImageThumbnailService service = null;
        ImageThumbnailService fallbackService = null;
        try {
            Path image = dir.resolve("big photo.jpg");
            createJpeg(image, 3200, 1600);

            FileHubProperties properties = new FileHubProperties();
            properties.getThumbnail().setDirectory(dir.resolve("thumbs").toString());
            properties.getThumbnail().getFfmpeg().setEnabled(true);
            properties.getThumbnail().getFfmpeg().setExecutable(executable);
            properties.getThumbnail().getFfmpeg().setTimeout(Duration.ofSeconds(20));
            properties.getThumbnail().getPreview().setRequestWait(Duration.ofSeconds(20));
            service = new ImageThumbnailService(properties, null);

            ImageThumbnailService.ThumbnailLookup preview =
                    service.requestPreview("media", "big photo.jpg", image, 2560);
            assertThat(preview.status()).isEqualTo(ImageThumbnailService.LookupStatus.READY);
            BufferedImage previewImage = ImageIO.read(new ByteArrayInputStream(preview.result().bytes()));
            assertThat(previewImage).isNotNull();
            assertThat(Math.max(previewImage.getWidth(), previewImage.getHeight())).isBetween(2558, 2560);
            assertThat(previewImage.getWidth() % 2).isZero();
            assertThat(previewImage.getHeight() % 2).isZero();
            // 源图左半红色、右半蓝色
            Color left = new Color(previewImage.getRGB(previewImage.getWidth() / 4, previewImage.getHeight() / 2));
            Color right = new Color(previewImage.getRGB(previewImage.getWidth() * 3 / 4, previewImage.getHeight() / 2));
            assertThat(left.getRed()).isGreaterThan(150);
            assertThat(right.getBlue()).isGreaterThan(150);

            ImageThumbnailService.ThumbnailLookup thumb =
                    service.requestThumbnail("media", "big photo.jpg", image, 320);
            assertThat(thumb.status()).isEqualTo(ImageThumbnailService.LookupStatus.READY);
            BufferedImage thumbImage = ImageIO.read(new ByteArrayInputStream(thumb.result().bytes()));
            assertThat(thumbImage).isNotNull();
            assertThat(thumbImage.getWidth()).isEqualTo(320);
            assertThat(thumbImage.getHeight()).isEqualTo(160);

            // ffmpeg 可执行文件不存在时启动失败，自动回退内置 ImageIO 解码，结果仍然可用
            FileHubProperties fallbackProperties = new FileHubProperties();
            fallbackProperties.getThumbnail().setDirectory(dir.resolve("thumbs-fallback").toString());
            fallbackProperties.getThumbnail().getFfmpeg().setEnabled(true);
            fallbackProperties.getThumbnail().getFfmpeg().setExecutable(dir.resolve("missing-ffmpeg.exe").toString());
            fallbackService = new ImageThumbnailService(fallbackProperties, null);
            ImageThumbnailService.ThumbnailLookup fallbackPreview =
                    fallbackService.requestPreview("media", "big photo.jpg", image, 1280);
            assertThat(fallbackPreview.status()).isEqualTo(ImageThumbnailService.LookupStatus.READY);
            BufferedImage fallbackImage = ImageIO.read(new ByteArrayInputStream(fallbackPreview.result().bytes()));
            assertThat(fallbackImage).isNotNull();
            assertThat(Math.max(fallbackImage.getWidth(), fallbackImage.getHeight())).isEqualTo(1280);
        } finally {
            if (service != null) {
                service.close();
            }
            if (fallbackService != null) {
                fallbackService.close();
            }
            deleteRecursively(dir);
        }
    }

    private static void createJpeg(Path file, int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(Color.RED);
            graphics.fillRect(0, 0, width / 2, height);
            graphics.setColor(Color.BLUE);
            graphics.fillRect(width / 2, 0, width - width / 2, height);
        } finally {
            graphics.dispose();
        }
        ImageIO.write(image, "jpg", file.toFile());
    }

    private static String resolveFfmpeg() {
        String env = System.getenv("FFMPEG_PATH");
        if (env != null && !env.isBlank() && Files.isRegularFile(Path.of(env))) {
            return env;
        }
        String[] candidates = {
                "D:/env/ffmpeg/bin/ffmpeg.exe",
                "D:/env/ffmpeg/bin/ffmpeg",
                "/usr/bin/ffmpeg",
                "/usr/local/bin/ffmpeg",
                "/opt/ffmpeg/bin/ffmpeg"
        };
        for (String candidate : candidates) {
            if (Files.isRegularFile(Path.of(candidate))) {
                return candidate;
            }
        }
        return null;
    }

    private static void deleteRecursively(Path dir) throws Exception {
        if (!Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                }
            });
        }
    }
}
