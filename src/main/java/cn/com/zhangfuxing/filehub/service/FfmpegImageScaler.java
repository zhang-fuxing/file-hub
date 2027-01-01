package cn.com.zhangfuxing.filehub.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 调用外部 ffmpeg 快速缩放 JPEG 图片，供图片缩略图与大图预览生成使用。
 * <p>
 * 内置 ImageIO 的 JPEG 解码器对超大图片（如 8000x12000、4:4:4 采样）无论是否设置降采样
 * 都需要完整熵解码，单张耗时 8~10 秒；ffmpeg 解码同样图片约 1.4 秒，且缩放与 JPEG 编码
 * 在同一个滤镜链中完成。输出通过 stdout 管道返回 JPEG（{@code image2pipe}），长边不超过目标尺寸、
 * 保持宽高比且宽高为偶数（yuvj420p 要求）。
 * 每次缩放启动一个独立子进程；超时、非零退出或输出无法解析时返回 null，由调用方回退内置 ImageIO。
 */
public final class FfmpegImageScaler {

    private static final Logger log = LoggerFactory.getLogger(FfmpegImageScaler.class);

    public static final String DEFAULT_EXECUTABLE = "ffmpeg";

    /** 调用方未指定质量（如缩略图默认编码）时使用的 JPEG 质量。 */
    public static final float DEFAULT_QUALITY = 0.8f;

    private static final long DEFAULT_TIMEOUT_MILLIS = 30_000L;
    private static final int MAX_STDOUT_BYTES = 16 * 1024 * 1024;
    private static final int MAX_STDERR_BYTES = 4 * 1024;

    /** 缩放后的 JPEG 字节与输出像素尺寸。 */
    public record ScaledJpeg(byte[] bytes, int width, int height) {
    }

    private final String executable;
    private final long timeoutMillis;
    private final AtomicBoolean launchFailureLogged = new AtomicBoolean(false);

    public FfmpegImageScaler(String executable, Duration timeout) {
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

    /** 仅 JPEG 走 ffmpeg 快速路径；其它格式（含透明通道的 PNG 等）仍由内置 ImageIO 处理。 */
    public static boolean isJpegFileName(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".jfif");
    }

    /**
     * 把 JPEG 缩放为长边不超过 maxDimension 的 JPEG（不放大）。
     * quality 为 0~1 的 JPEG 质量（≤0 时使用 {@link #DEFAULT_QUALITY}）。
     * 失败（找不到可执行文件、超时、非零退出、无输出或无法解析）时返回 null。
     */
    public ScaledJpeg scaleJpeg(Path imagePath, int maxDimension, float quality) {
        int size = Math.max(1, maxDimension);
        int qscale = qualityToQscale(quality);
        List<String> command = buildCommand(imagePath, size, qscale);
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(false);
            process = builder.start();
            Process running = process;
            ByteArrayOutputStream stdout = new ByteArrayOutputStream();
            ByteArrayOutputStream stderr = new ByteArrayOutputStream();
            Thread stdoutReader = Thread.ofVirtual()
                    .name("ffmpeg-image-stdout-" + running.pid())
                    .start(() -> drain(running.getInputStream(), stdout, MAX_STDOUT_BYTES));
            Thread stderrReader = Thread.ofVirtual()
                    .name("ffmpeg-image-stderr-" + running.pid())
                    .start(() -> drain(running.getErrorStream(), stderr, MAX_STDERR_BYTES));

            boolean finished = process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
            }
            stdoutReader.join(2_000);
            stderrReader.join(1_000);
            byte[] jpeg = stdout.toByteArray();
            if (!finished) {
                log.debug("ffmpeg 缩放图片超时（{}ms），已终止进程: file={}", timeoutMillis, imagePath);
                return null;
            }
            int exitCode = process.exitValue();
            if (exitCode != 0 || jpeg.length == 0) {
                log.debug("ffmpeg 缩放图片失败: file={}, exit={}, stderr={}",
                        imagePath, exitCode, stderr.toString(StandardCharsets.UTF_8).trim());
                return null;
            }
            int[] dimensions = readDimensions(jpeg);
            if (dimensions == null) {
                log.debug("ffmpeg 输出无法解析为 JPEG: file={}, bytes={}", imagePath, jpeg.length);
                return null;
            }
            return new ScaledJpeg(jpeg, dimensions[0], dimensions[1]);
        } catch (InterruptedException e) {
            if (process != null) {
                process.destroyForcibly();
            }
            Thread.currentThread().interrupt();
            return null;
        } catch (IOException e) {
            if (launchFailureLogged.compareAndSet(false, true)) {
                log.warn("无法启动 ffmpeg 图片缩放程序（executable={}），图片生成将回退内置解码器: {}",
                        executable, e.getMessage());
            } else {
                log.debug("无法启动 ffmpeg 图片缩放程序: executable={}, file={}, reason={}",
                        executable, imagePath, e.getMessage());
            }
            return null;
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    List<String> buildCommand(Path imagePath, int maxDimension, int qscale) {
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.add("-hide_banner");
        command.add("-nostdin");
        command.add("-loglevel");
        command.add("error");
        command.add("-y");
        command.add("-i");
        command.add(imagePath.toAbsolutePath().toString());
        command.add("-map");
        command.add("0:v:0");
        command.add("-frames:v");
        command.add("1");
        command.add("-vf");
        // 长边缩到 maxDimension 以内且不放大；输出 yuvj420p + 偶数宽高，保证 mjpeg 编码器可写
        command.add("scale='min(" + maxDimension + ",iw)':'min(" + maxDimension + ",ih)'"
                + ":force_original_aspect_ratio=decrease:force_divisible_by=2:flags=lanczos"
                + ",format=yuvj420p");
        command.add("-q:v");
        command.add(Integer.toString(qscale));
        command.add("-f");
        command.add("image2pipe");
        command.add("-c:v");
        command.add("mjpeg");
        command.add("-");
        return command;
    }

    /**
     * JPEG 质量（0~1）换算为 ffmpeg mjpeg 的 qscale（2 最好、31 最差）。
     * mjpeg 的 qscale 与 libjpeg 质量并非线性，按经验映射：0.85→4（约 0.5MB/2560px 预览）、0.8→5。
     */
    static int qualityToQscale(float quality) {
        float clamped = quality > 0f ? Math.min(1f, quality) : DEFAULT_QUALITY;
        return Math.max(2, Math.min(31, Math.round(2f + (1f - clamped) * 16f)));
    }

    private static int[] readDimensions(byte[] jpeg) {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(jpeg))) {
            if (input == null) {
                return null;
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0) {
                    return null;
                }
                return new int[]{width, height};
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            return null;
        }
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
