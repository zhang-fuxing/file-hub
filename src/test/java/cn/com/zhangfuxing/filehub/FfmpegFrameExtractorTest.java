package cn.com.zhangfuxing.filehub;

import cn.com.zhangfuxing.filehub.service.FfmpegFrameExtractor;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证外部 ffmpeg 抽帧；本机未安装 ffmpeg 时自动跳过，不阻塞其他环境的测试。
 */
class FfmpegFrameExtractorTest {

    @Test
    void extractsFrameFromGeneratedVideoAndReturnsNullForInvalidInput() throws Exception {
        String executable = resolveFfmpeg();
        Assumptions.assumeTrue(executable != null, "未找到 ffmpeg，跳过外部 ffmpeg 抽帧测试");

        Path dir = Files.createTempDirectory("file-hub-ffmpeg-test-");
        try {
            Path video = dir.resolve("colored.mp4");
            generateColoredVideo(executable, video);
            FfmpegFrameExtractor extractor = new FfmpegFrameExtractor(executable, Duration.ofSeconds(15));

            BufferedImage first = extractor.extractFrame(video, 0L, 320);
            assertThat(first).isNotNull();
            assertThat(first.getWidth()).isEqualTo(160);
            assertThat(first.getHeight()).isEqualTo(90);
            Color firstCenter = new Color(first.getRGB(first.getWidth() / 2, first.getHeight() / 2));
            assertThat(firstCenter.getRed()).isGreaterThan(150);
            assertThat(firstCenter.getGreen()).isLessThan(110);
            assertThat(firstCenter.getBlue()).isLessThan(110);

            BufferedImage second = extractor.extractFrame(video, 1_000L, 64);
            assertThat(second).isNotNull();
            assertThat(second.getWidth()).isLessThanOrEqualTo(64);
            assertThat(second.getHeight()).isLessThanOrEqualTo(64);
            Color secondCenter = new Color(second.getRGB(second.getWidth() / 2, second.getHeight() / 2));
            assertThat(secondCenter.getGreen()).isGreaterThan(150);
            assertThat(secondCenter.getRed()).isLessThan(120);

            Path broken = dir.resolve("broken.mp4");
            Files.write(broken, new byte[]{1, 2, 3, 4, 5, 6, 7, 8});
            assertThat(extractor.extractFrame(broken, 0L, 320)).isNull();
            assertThat(extractor.extractFrame(video, 60_000L, 320)).isNull();
        } finally {
            deleteRecursively(dir);
        }
    }

    private static void generateColoredVideo(String executable, Path output) throws Exception {
        Process process = new ProcessBuilder(
                executable, "-y", "-hide_banner", "-loglevel", "error",
                "-f", "lavfi", "-i", "color=c=red:s=160x90:r=25:d=1",
                "-f", "lavfi", "-i", "color=c=lime:s=160x90:r=25:d=1",
                "-f", "lavfi", "-i", "color=c=blue:s=160x90:r=25:d=1",
                "-filter_complex", "[0:v][1:v][2:v]concat=n=3:v=1:a=0,format=yuv420p",
                "-c:v", "libx264", "-preset", "ultrafast", "-movflags", "+faststart",
                output.toAbsolutePath().toString())
                .redirectErrorStream(true)
                .start();
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);
        if (!finished) {
            process.destroyForcibly();
        }
        assertThat(finished).as("生成 ffmpeg 测试视频超时").isTrue();
        assertThat(process.exitValue()).as("生成 ffmpeg 测试视频失败").isZero();
        assertThat(output).exists();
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

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        }
    }
}
