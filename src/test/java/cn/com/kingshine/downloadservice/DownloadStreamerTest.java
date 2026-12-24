package cn.com.kingshine.downloadservice;

import cn.com.kingshine.downloadservice.config.DownloadProperties;
import cn.com.kingshine.downloadservice.service.DownloadStreamer;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

class DownloadStreamerTest {

    @Test
    void writesRequestedSliceAndAppliesSpeedLimit() throws Exception {
        byte[] data = new byte[2000];
        for (int i = 0; i < data.length; i++) {
            data[i] = (byte) (i * 17 + 3);
        }
        Path file = Files.createTempFile("download-streamer-", ".bin");
        Files.write(file, data);

        DownloadProperties properties = new DownloadProperties();
        properties.getStream().setBufferSize(DataSize.ofBytes(256));
        properties.getStream().setEnableSpeedLimit(true);
        properties.getStream().setBytesPerSecond(20_000);
        DownloadStreamer streamer = new DownloadStreamer(properties);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        long start = System.nanoTime();
        // 2000 字节按 20000 B/s 理论耗时约 100ms
        streamer.write(file, 500, 2000, output);
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertThat(output.toByteArray()).isEqualTo(Arrays.copyOfRange(data, 500, 2000));
        assertThat(elapsedMillis).isGreaterThanOrEqualTo(60);
    }
}