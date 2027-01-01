package cn.com.zhangfuxing.filehub.service;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证外部 ffmpeg 快速缩放 JPEG；本机未安装 ffmpeg 时自动跳过，不阻塞其他环境的测试。
 */
class FfmpegImageScalerTest {

    @Test
    void qualityMappingAndFileNameDetection() {
        assertThat(FfmpegImageScaler.qualityToQscale(0.85f)).isEqualTo(4);
        assertThat(FfmpegImageScaler.qualityToQscale(0.8f)).isEqualTo(5);
        assertThat(FfmpegImageScaler.qualityToQscale(0f)).isEqualTo(FfmpegImageScaler.qualityToQscale(0.8f));
        assertThat(FfmpegImageScaler.qualityToQscale(1f)).isEqualTo(2);
        assertThat(FfmpegImageScaler.qualityToQscale(-1f)).isEqualTo(5);
        assertThat(FfmpegImageScaler.qualityToQscale(2f)).isEqualTo(2);

        assertThat(FfmpegImageScaler.isJpegFileName("a.jpg")).isTrue();
        assertThat(FfmpegImageScaler.isJpegFileName("A.JPEG")).isTrue();
        assertThat(FfmpegImageScaler.isJpegFileName("a.jfif")).isTrue();
        assertThat(FfmpegImageScaler.isJpegFileName("a.png")).isFalse();
        assertThat(FfmpegImageScaler.isJpegFileName(null)).isFalse();
    }

    @Test
    void buildCommandScalesWithinTargetAndOutputsJpegPipe() {
        FfmpegImageScaler scaler = new FfmpegImageScaler("ffmpeg", Duration.ofSeconds(5));
        List<String> command = scaler.buildCommand(Path.of("a b.jpg"), 320, 5);
        assertThat(command.get(0)).isEqualTo("ffmpeg");
        assertThat(command).contains("-i", "image2pipe", "mjpeg", "-");
        String filter = command.get(command.indexOf("-vf") + 1);
        assertThat(filter).contains("min(320,iw)").contains("force_original_aspect_ratio=decrease")
                .contains("format=yuvj420p");
        assertThat(command.get(command.indexOf("-q:v") + 1)).isEqualTo("5");
        assertThat(command.get(command.indexOf("-frames:v") + 1)).isEqualTo("1");
        assertThat(Path.of(command.get(command.indexOf("-i") + 1)).isAbsolute()).isTrue();
    }

    @Test
    void scalesJpegThroughFfmpegAndReturnsNullForInvalidInput() throws Exception {
        String executable = resolveFfmpeg();
        Assumptions.assumeTrue(executable != null, "未找到 ffmpeg，跳过外部 ffmpeg 图片缩放测试");

        Path dir = Files.createTempDirectory("file-hub-ffmpeg-image-test-");
        try {
            Path source = dir.resolve("source.jpg");
            createJpeg(source, 1200, 800);
            FfmpegImageScaler scaler = new FfmpegImageScaler(executable, Duration.ofSeconds(20));

            FfmpegImageScaler.ScaledJpeg scaled = scaler.scaleJpeg(source, 320, 0.85f);
            assertThat(scaled).isNotNull();
            assertThat(Math.max(scaled.width(), scaled.height())).isBetween(318, 320);
            assertThat(scaled.width()).isEqualTo(320);
            assertThat(scaled.height()).isBetween(212, 214);
            BufferedImage decoded = ImageIO.read(new java.io.ByteArrayInputStream(scaled.bytes()));
            assertThat(decoded).isNotNull();
            assertThat(decoded.getWidth()).isEqualTo(scaled.width());
            assertThat(decoded.getHeight()).isEqualTo(scaled.height());
            // 源图左半红色、右半蓝色，确认输出内容方向未错乱
            Color left = new Color(decoded.getRGB(decoded.getWidth() / 4, decoded.getHeight() / 2));
            Color right = new Color(decoded.getRGB(decoded.getWidth() * 3 / 4, decoded.getHeight() / 2));
            assertThat(left.getRed()).isGreaterThan(150);
            assertThat(left.getBlue()).isLessThan(120);
            assertThat(right.getBlue()).isGreaterThan(150);
            assertThat(right.getRed()).isLessThan(120);

            // 目标尺寸大于原图时不放大，保持原尺寸
            FfmpegImageScaler.ScaledJpeg notUpscaled = scaler.scaleJpeg(source, 2560, 0.85f);
            assertThat(notUpscaled).isNotNull();
            assertThat(notUpscaled.width()).isEqualTo(1200);
            assertThat(notUpscaled.height()).isEqualTo(800);

            // 奇数尺寸源图缩放后宽高为偶数且不超过目标
            Path odd = dir.resolve("odd.png");
            createPng(odd, 301, 201);
            Path oddJpeg = dir.resolve("odd.jpg");
            ImageIO.write(ImageIO.read(odd.toFile()), "jpg", oddJpeg.toFile());
            FfmpegImageScaler.ScaledJpeg oddScaled = scaler.scaleJpeg(oddJpeg, 320, 0.8f);
            assertThat(oddScaled).isNotNull();
            assertThat(Math.max(oddScaled.width(), oddScaled.height())).isLessThanOrEqualTo(320);
            assertThat(oddScaled.width() % 2).isZero();
            assertThat(oddScaled.height() % 2).isZero();

            // 损坏文件与不存在的文件返回 null（由调用方回退内置解码）
            Path broken = dir.resolve("broken.jpg");
            Files.write(broken, new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
            assertThat(scaler.scaleJpeg(broken, 320, 0.85f)).isNull();
            assertThat(scaler.scaleJpeg(dir.resolve("missing.jpg"), 320, 0.85f)).isNull();
        } finally {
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

    private static void createPng(Path file, int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        ImageIO.write(image, "png", file.toFile());
    }

    private static String resolveFfmpeg() {
        String env = System.getenv("FFMPEG_PATH");
        if (env != null && !env.isBlank() && Files.isRegularFile(Path.of(env))) {
            return env;
        }
        String prop = System.getProperty("file-hub.test.ffmpeg");
        if (prop != null && !prop.isBlank() && Files.isRegularFile(Path.of(prop))) {
            return prop;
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
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (Exception ignored) {
                }
            });
        }
    }
}
