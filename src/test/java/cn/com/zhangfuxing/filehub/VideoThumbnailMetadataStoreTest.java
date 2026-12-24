package cn.com.zhangfuxing.filehub;

import cn.com.zhangfuxing.filehub.store.VideoThumbnailMetadataStore;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class VideoThumbnailMetadataStoreTest {

    @Test
    void migratesLegacyTableAndPersistsFrameTimeAndCustomFlag() throws Exception {
        Path dir = Files.createTempDirectory("file-hub-thumbnail-meta-test-");
        Path db = dir.resolve("metadata.db");
        String jdbcUrl = "jdbc:sqlite:" + db.toString().replace('\\', '/');
        try (Connection connection = DriverManager.getConnection(jdbcUrl);
             PreparedStatement create = connection.prepareStatement("""
                     CREATE TABLE video_thumbnail (
                         root           VARCHAR(128)  NOT NULL,
                         rel_path       VARCHAR(2048) NOT NULL,
                         source_size    BIGINT        NOT NULL,
                         source_mtime   BIGINT        NOT NULL,
                         thumbnail_file VARCHAR(255),
                         width          INTEGER       NOT NULL,
                         height         INTEGER       NOT NULL,
                         status         VARCHAR(16)   NOT NULL,
                         generated_at   BIGINT        NOT NULL,
                         PRIMARY KEY (root, rel_path)
                     )
                     """)) {
            create.execute();
            try (PreparedStatement insert = connection.prepareStatement("""
                    INSERT INTO video_thumbnail
                        (root, rel_path, source_size, source_mtime, thumbnail_file,
                         width, height, status, generated_at)
                    VALUES ('local', 'legacy.mp4', 100, 200, 'legacy.jpg', 320, 180, 'READY', 300)
                    """)) {
                insert.execute();
            }
        }

        try (VideoThumbnailMetadataStore store = new VideoThumbnailMetadataStore(db)) {
            List<String> columns = tableColumns(db);
            assertThat(columns).contains("frame_time_ms", "custom_time", "extractor");

            VideoThumbnailMetadataStore.Metadata legacy = store.find("local", "legacy.mp4").orElseThrow();
            assertThat(legacy.thumbnailFile()).isEqualTo("legacy.jpg");
            assertThat(legacy.frameTimeMs()).isNull();
            assertThat(legacy.customTime()).isFalse();

            VideoThumbnailMetadataStore.Metadata updated = new VideoThumbnailMetadataStore.Metadata(
                    "local", "legacy.mp4", 100, 200, "legacy.jpg", 320, 180,
                    VideoThumbnailMetadataStore.STATUS_READY, 301, 1250L, true, "ffmpeg+jcodec");
            store.upsert(updated);
            VideoThumbnailMetadataStore.Metadata saved = store.find("local", "legacy.mp4").orElseThrow();
            assertThat(saved.frameTimeMs()).isEqualTo(1250L);
            assertThat(saved.customTime()).isTrue();
            assertThat(saved.generatedAt()).isEqualTo(301L);
            assertThat(saved.extractor()).isEqualTo("ffmpeg+jcodec");
            assertThat(legacy.extractor()).isNull();

            store.upsert(new VideoThumbnailMetadataStore.Metadata(
                    "local", "new.mp4", 10, 20, null, 0, 0,
                    VideoThumbnailMetadataStore.STATUS_FAILED, 400, 500L, false, "jcodec"));
            VideoThumbnailMetadataStore.Metadata failed = store.find("local", "new.mp4").orElseThrow();
            assertThat(failed.ready()).isFalse();
            assertThat(failed.frameTimeMs()).isEqualTo(500L);
            assertThat(failed.customTime()).isFalse();
            assertThat(failed.extractor()).isEqualTo("jcodec");
        }
    }

    private static List<String> tableColumns(Path db) throws Exception {
        List<String> columns = new ArrayList<>();
        try (Connection connection = DriverManager.getConnection("jdbc:sqlite:" + db.toString().replace('\\', '/'));
             PreparedStatement statement = connection.prepareStatement("PRAGMA table_info(video_thumbnail)");
             ResultSet rs = statement.executeQuery()) {
            while (rs.next()) {
                columns.add(rs.getString("name"));
            }
        }
        return columns;
    }
}