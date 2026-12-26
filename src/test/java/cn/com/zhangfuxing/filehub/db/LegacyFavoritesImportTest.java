package cn.com.zhangfuxing.filehub.db;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LegacyFavoritesImportTest {

    @Test
    void importsLegacyFavoritesJsonOnce() throws Exception {
        Path work = Files.createTempDirectory("file-hub-legacy-favorites-");
        Path file = work.resolve("favorites.json");
        Files.writeString(file, """
                {
                  "favorites": [
                    {"user":"default","root":"rootA","path":"docs","name":"docs","directory":true,"addedAt":"2026-01-02T03:04:05Z"},
                    {"user":"alice","root":"rootB","path":"sub/a.txt","name":"a.txt","directory":false,"addedAt":"2026-02-03T04:05:06Z"},
                    {"user":"default","root":"rootA","path":"docs","name":"docs","directory":true,"addedAt":"2026-03-01T00:00:00Z"},
                    {"root":"rootA","path":"","name":"invalid"}
                  ]
                }
                """);
        FileHubProperties properties = new FileHubProperties();
        properties.getFavorites().setFile(file.toString());
        properties.getDatabase().getSqlite().setPath(work.resolve("meta.db").toString());

        DatabaseConfiguration configuration = new DatabaseConfiguration();
        HikariDataSource dataSource = configuration.metadataDataSource(properties);
        try (MetadataDatabase database = configuration.metadataDatabase(dataSource, properties, new ObjectMapper())) {
            List<String> paths = database.jdbcTemplate().queryForList(
                    "SELECT path FROM favorite ORDER BY user_key, path", String.class);
            assertThat(paths).containsExactly("sub/a.txt", "docs");
            Long docCount = database.jdbcTemplate().queryForObject(
                    "SELECT COUNT(*) FROM favorite WHERE user_key = 'default' AND root = 'rootA' AND path = 'docs'",
                    Long.class);
            assertThat(docCount).isEqualTo(1L);

            LegacyDataImporter.importLegacyFavorites(database, properties, new ObjectMapper());
            Integer total = database.jdbcTemplate().queryForObject("SELECT COUNT(*) FROM favorite", Integer.class);
            assertThat(total).isEqualTo(2);
        }
    }
}
