package cn.com.zhangfuxing.filehub.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 调用外部 ffmpeg 可执行文件抽取视频帧。
 * <p>
 * ffmpeg 通过 stdout 管道输出一帧 PNG（{@code image2pipe}），按需缩放到不超过目标边长，
 * 因此支持 HEVC / AV1 / 10bit 等内置 JCodec 无法解码的编码。
 * 每次抽帧启动一个独立子进程；超时会强制终止子进程并返回 null，
 * 由调用方决定是否回退到其他抽帧工具。
 */
public final class FfmpegFrameExtractor {

    private static final Logger log = LoggerFactory.getLogger(FfmpegFrameExtractor.class);

    public static final String DEFAULT_EXECUTABLE = "ffmpeg";

    private static final long DEFAULT_TIMEOUT_MILLIS = 30_000L;
    private static final int MAX_STDOUT_BYTES = 16 * 1024 * 1024;
    private static final int MAX_STDERR_BYTES = 4 * 1024;

    private final String executable;
    private final long timeoutMillis;
    private final AtomicBoolean launchFailureLogged = new AtomicBoolean(false);

    public FfmpegFrameExtractor(String executable, Duration timeout) {
        String trimmed = executable == null ? "" : executable.trim();
        this.executable = trimmed.isEmpty() ? DEFAULT_EXECUTABLE : trimmed;
        long millis = timeout == null ? DEFAULT_TIMEOUT_MILLIS : timeout.toMillis();
        this.timeoutMillis = millis > 0 ? millis : DEFAULT_TIMEOUT_MILLIS;
    }

    public String executable() {
        return executable;
    }

    public long timeoutMillis() {
        return timeoutMillis;
    }

    /**
     * 抽取单帧图片；失败（找不到可执行文件、超时、非零退出、无输出或无法解析）时返回 null。
     * timeMs 为 0 时取第一帧，大于 0 时在输入前 seek 到对应时间点（ffmpeg 默认准确 seek）。
     * 返回的图片最大边长不超过 maxDimension（源图本身更小时不放大）。
     */
    public BufferedImage extractFrame(Path videoPath, long timeMs, int maxDimension) {
        int size = Math.max(1, maxDimension);
        List<String> command = buildCommand(videoPath, timeMs, size);
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(false);
            process = builder.start();
            Process running = process;
            ByteArrayOutputStream stdout = new ByteArrayOutputStream();
            ByteArrayOutputStream stderr = new ByteArrayOutputStream();
            Thread stdoutReader = Thread.ofVirtual()
                    .name("ffmpeg-stdout-" + running.pid())
                    .start(() -> drain(running.getInputStream(), stdout, MAX_STDOUT_BYTES));
            Thread stderrReader = Thread.ofVirtual()
                    .name("ffmpeg-stderr-" + running.pid())
                    .start(() -> drain(running.getErrorStream(), stderr, MAX_STDERR_BYTES));

            boolean finished = process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
            stdoutReader.join(2_000);
            stderrReader.join(1_000);
            if (!finished) {
                log.debug("ffmpeg 抽帧超时（{}ms），已终止进程: file={}, timeMs={}",
                        timeoutMillis, videoPath, timeMs);
                return null;
            }
            int exitCode = process.exitValue();
            byte[] frameBytes = stdout.toByteArray();
            if (exitCode != 0 || frameBytes.length == 0) {
                log.debug("ffmpeg 抽帧失败: file={}, timeMs={}, exit={}, stderr={}",
                        videoPath, timeMs, exitCode,
                        stderr.toString(StandardCharsets.UTF_8).trim());
                return null;
            }
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(frameBytes));
            if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
                log.debug("ffmpeg 输出无法解析为图片: file={}, timeMs={}, bytes={}",
                        videoPath, timeMs, frameBytes.length);
                return null;
            }
            return image;
        } catch (InterruptedException e) {
            if (process != null) {
                process.destroyForcibly();
            }
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException e) {
            if (launchFailureLogged.compareAndSet(false, true)) {
                log.warn("无法启动 ffmpeg 抽帧程序（executable={}），该次抽帧将按优先级回退/失败: {}",
                        executable, e.getMessage());
            } else {
                log.debug("无法启动 ffmpeg 抽帧程序: executable={}, file={}, reason={}",
                        executable, videoPath, e.getMessage());
            }
            return null;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    List<String> buildCommand(Path videoPath, long timeMs, int maxDimension) {
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.add("-hide_banner");
        command.add("-nostdin");
        command.add("-loglevel");
        command.add("error");
        if (timeMs > 0) {
            command.add("-ss");
            command.add(formatSeconds(timeMs));
        }
        command.add("-i");
        command.add(videoPath.toAbsolutePath().toString());
        command.add("-map");
        command.add("0:v:0");
        command.add("-frames:v");
        command.add("1");
        command.add("-vf");
        command.add("scale='min(" + maxDimension + ",iw)':'min(" + maxDimension + ",ih)'"
                + ":force_original_aspect_ratio=decrease");
        command.add("-f");
        command.add("image2pipe");
        command.add("-c:v");
        command.add("png");
        command.add("-");
        return command;
    }

    private static String formatSeconds(long timeMs) {
        return BigDecimal.valueOf(timeMs).movePointLeft(3).stripTrailingZeros().toPlainString();
    }

    private static void drain(InputStream input, ByteArrayOutputStream output, int limit) {
        byte[] buffer = new byte[8192];
        try (input) {
            int read;
            while ((read = input.read(buffer)) != -1) {
                int remaining = limit - output.size();
                if (remaining > 0) {
                    output.write(buffer, 0, Math.min(read, remaining));
                }
            }
        } catch (IOException ignored) {
            // 进程被终止或管道关闭时无需处理
        }
    }
}
