package cn.com.zhangfuxing.filehub.db;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Map;

/**
 * 元数据一次性迁移命令入口。配置了 file-hub.migration.source 时启用（仅命令行使用）：
 * <pre>
 * java -jar file-hub-0.0.1.jar --spring.main.web-application-type=none \
 *   --file-hub.database.type=postgresql --file-hub.database.url=jdbc:postgresql://... \
 *   --file-hub.database.username=... --file-hub.database.password=... \
 *   --file-hub.migration.source=D:/app/file-hub/metadata/file-hub-meta.db \
 *   [--file-hub.migration.dry-run=true]
 * </pre>
 * 迁移完成后退出应用；目标库表非空时拒绝执行。
 */
@Component
@ConditionalOnProperty(prefix = "file-hub.migration", name = "source")
public class MetadataMigrationRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MetadataMigrationRunner.class);

    private final MetadataDatabase database;
    private final ApplicationContext context;
    private final String source;
    private final boolean dryRun;

    public MetadataMigrationRunner(MetadataDatabase database, ApplicationContext context,
                                   @Value("${file-hub.migration.source:}") String source,
                                   @Value("${file-hub.migration.dry-run:false}") boolean dryRun) {
        this.database = database;
        this.context = context;
        this.source = source;
        this.dryRun = dryRun;
    }

    @Override
    public void run(ApplicationArguments args) {
        int exitCode = 0;
        try {
            Map<String, Integer> counts = MetadataMigrator.migrate(
                    Path.of(source.trim()).toAbsolutePath().normalize(), database, dryRun);
            log.info("元数据迁移{}完成，目标类型={}，源={}", dryRun ? "预检(dry-run)" : "",
                    database.type(), source);
            counts.forEach((table, count) -> System.out.println(table + "=" + count));
        } catch (Exception e) {
            exitCode = 1;
            log.error("元数据迁移失败：{}", e.getMessage(), e);
        }
        int code = exitCode;
        System.exit(SpringApplication.exit(context, () -> code));
    }
}
