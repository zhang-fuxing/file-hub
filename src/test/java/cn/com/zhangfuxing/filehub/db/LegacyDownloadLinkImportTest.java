package cn.com.zhangfuxing.filehub.db;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.domain.DownloadLink;
import cn.com.zhangfuxing.filehub.store.JdbcDownloadLinkStore;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class LegacyDownloadLinkImportTest {

    @Test
    void importsLegacyDownloadLinkTableOnce() throws Exception {
        Path work = Files.createTempDirectory("file-hub-legacy-links-");
        Path legacy = work.resolve("ds-link.db");
        createLegacyLinkDb(legacy);

        FileHubProperties properties = new FileHubProperties();
        properties.getStore().setType("sqlite");
        properties.getStore().getSqlite().setPath(legacy.toString());
        properties.getDatabase().getSqlite().setPath(work.resolve("meta.db").toString());

        DatabaseConfiguration configuration = new DatabaseConfiguration();
        HikariDataSource dataSource = configuration.metadataDataSource(properties);
        try (MetadataDatabase database = configuration.metadataDatabase(dataSource, properties, new ObjectMapper())) {
            assertThat(count(database)).isEqualTo(2);
            JdbcDownloadLinkStore store = new JdbcDownloadLinkStore(database.dataSource());
            DownloadLink link = store.find("CODE000001").orElseThrow();
            assertThat(link.root()).isEqualTo("rootA");
            assertThat(link.relativePath()).isEqualTo("docs/a.txt");
            assertThat(link.fileSize()).isEqualTo(12L);
            assertThat(link.expireAt()).isEqualTo(Instant.ofEpochMilli(9_999_999_999_999L));

            LegacyDataImporter.importLegacyDownloadLinks(database, properties);
            assertThat(count(database)).isEqualTo(2);
        }
    }

    private static long count(MetadataDatabase database) {
        Long value = database.jdbcTemplate().queryForObject("SELECT COUNT(*) FROM download_link", Long.class);
        return value == null ? 0 : value;
    }

    private static void createLegacyLinkDb(Path file) throws Exception {
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + file.toString().replace('\\', '/'));
             Statement st = conn.createStatement()) {
            st.execute("""
                    CREATE TABLE download_link (
                        code VARCHAR(32) PRIMARY KEY,
                        root VARCHAR(64) NOT NULL,
                        rel_path VARCHAR(1024) NOT NULL,
                        file_name VARCHAR(255),
                        content_type VARCHAR(128),
                        md5 VARCHAR(32),
                        file_size BIGINT NOT NULL,
                        created_at BIGINT NOT NULL,
                        expire_at BIGINT NOT NULL
                    )
                    """);
            st.execute("CREATE INDEX idx_download_link_expire_at ON download_link (expire_at)");
            st.execute("CREATE INDEX idx_download_link_root ON download_link (root)");
            st.execute("""
                    INSERT INTO download_link VALUES
                    ('CODE000001', 'rootA', 'docs/a.txt', 'a.txt', 'text/plain', 'md5a', 12, 1000, 9999999999999)
                    """);
            st.execute("""
                    INSERT INTO download_link VALUES
                    ('CODE000002', 'rootB', 'b.bin', 'b.bin', 'application/octet-stream', 'md5b', 34, 2000, 9999999999999)
                    """);
        }
    }
}
