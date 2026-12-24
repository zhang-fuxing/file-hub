package cn.com.kingshine.downloadservice.service;

import cn.com.kingshine.downloadservice.config.DownloadProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.TimeUnit;

/**
 * 按 [start, start + length) 区间流式输出文件内容，支持可选的每连接限速。
 */
@Component
public class DownloadStreamer {

    private final DownloadProperties properties;

    public DownloadStreamer(DownloadProperties properties) {
        this.properties = properties;
    }

    public void write(Path path, long start, long length, OutputStream outputStream) throws IOException {
        if (length <= 0) {
            outputStream.flush();
            return;
        }
        int bufferSize = (int) properties.getStream().getBufferSize().toBytes();
        long bytesPerSecond = properties.getStream().isEnableSpeedLimit()
                ? properties.getStream().getBytesPerSecond()
                : 0L;
        ByteBuffer buffer = ByteBuffer.allocate(bufferSize);
        long sent = 0L;
        long startNanos = System.nanoTime();
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            channel.position(start);
            long remaining = length;
            while (remaining > 0) {
                int toRead = (int) Math.min(buffer.capacity(), remaining);
                buffer.clear();
                buffer.limit(toRead);
                int read = channel.read(buffer);
                if (read <= 0) {
                    // 文件在传输过程中被截断，结束响应，由客户端根据 Content-Length 发现内容不完整
                    break;
                }
                outputStream.write(buffer.array(), 0, read);
                remaining -= read;
                sent += read;
                throttle(sent, startNanos, bytesPerSecond);
            }
            outputStream.flush();
        }
    }

    private static void throttle(long sentBytes, long startNanos, long bytesPerSecond) throws IOException {
        if (bytesPerSecond <= 0) {
            return;
        }
        long expectedNanos = (long) (sentBytes * 1_000_000_000.0 / bytesPerSecond);
        long sleepNanos = expectedNanos - (System.nanoTime() - startNanos);
        if (sleepNanos <= 0) {
            return;
        }
        try {
            TimeUnit.NANOSECONDS.sleep(sleepNanos);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("下载限速等待被中断", e);
        }
    }
}