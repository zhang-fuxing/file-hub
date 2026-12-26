package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.db.DatabaseType;
import cn.com.zhangfuxing.filehub.db.MetadataDatabase;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.exception.OperationFailedException;
import cn.com.zhangfuxing.filehub.exception.ResourceNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.zip.GZIPOutputStream;

/**
 * 元数据库备份：把当前元数据库导出为 gzip 压缩文件保存在备份目录，并可按保留份数清理旧备份。
 * SQLite 使用 VACUUM INTO 生成一致性快照（不停服），PostgreSQL 调用 pg_dump 导出 SQL。
 */
@Service
public class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);

    public static final String SQLITE_PREFIX = "file-hub-meta-";
    public static final String SQLITE_SUFFIX = ".db.gz";
    public static final String POSTGRES_PREFIX = "file-hub-pg-";
    public static final String POSTGRES_SUFFIX = ".sql.gz";

    private static final DateTimeFormatter NAME_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
            .withZone(ZoneId.systemDefault());
    private static final Pattern NAME_PATTERN = Pattern.compile(
            "file-hub-(meta|pg)-\\d{8}-\\d{6}-\\d{3}\\.(db|sql)\\.gz");
    private static final long PG_DUMP_TIMEOUT_SECONDS = 300;

    private final MetadataDatabase database;
    private final FileHubProperties properties;
    private final Clock clock;

    public BackupService(MetadataDatabase database, FileHubProperties properties, Clock clock) {
        this.database = database;
        this.properties = properties;
        this.clock = clock;
    }

    public Path backupDirectory() {
        String configured = properties.getBackup().getDirectory();
        if (!StringUtils.hasText(configured)) {
            configured = "./metadata/backups";
        }
        return Path.of(configured.trim()).toAbsolutePath().normalize();
    }

    /**
     * 执行一次备份并清理超出保留份数的旧备份；返回新备份信息。
     */
    public synchronized BackupFile createBackup(String trigger) {
        Path dir = backupDirectory();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new OperationFailedException("创建备份目录失败：" + e.getMessage());
        }
        Instant now = clock.instant();
        String timestamp = NAME_TIME.format(now);
        BackupFile created;
        if (database.type() == DatabaseType.POSTGRESQL) {
            created = createPostgresBackup(dir, timestamp, now);
        } else {
            created = createSqliteBackup(dir, timestamp, now);
        }
        log.info("元数据库备份完成，source={}，file={}，size={}，trigger={}",
                database.type(), created.name(), created.size(), trigger);
        prune(dir);
        return created;
    }

    public List<BackupFile> listBackups() {
        Path dir = backupDirectory();
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<BackupFile> files = new ArrayList<>();
        try (var stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(name -> NAME_PATTERN.matcher(name).matches())
                    .forEach(name -> {
                        try {
                            Path path = dir.resolve(name);
                            files.add(new BackupFile(name, Files.size(path),
                                    Files.getLastModifiedTime(path).toInstant()));
                        } catch (IOException ignored) {
                            // 文件刚被清理或不可读，跳过
                        }
                    });
        } catch (IOException e) {
            throw new OperationFailedException("读取备份目录失败：" + e.getMessage());
        }
        files.sort(Comparator.comparing(BackupFile::createdAt).reversed()
                .thenComparing(BackupFile::name, Comparator.reverseOrder()));
        return files;
    }

    public void deleteBackup(String name) {
        if (name == null || !NAME_PATTERN.matcher(name).matches()) {
            throw new InvalidDownloadRequestException("备份文件名不合法");
        }
        Path dir = backupDirectory();
        Path target = dir.resolve(name).normalize();
        if (!target.startsWith(dir)) {
            throw new InvalidDownloadRequestException("备份文件名不合法");
        }
        try {
            if (!Files.deleteIfExists(target)) {
                throw new ResourceNotFoundException("备份文件不存在");
            }
        } catch (IOException e) {
            throw new OperationFailedException("删除备份失败：" + e.getMessage());
        }
    }

    private BackupFile createSqliteBackup(Path dir, String timestamp, Instant now) {
        Path snapshot = dir.resolve(".snapshot-" + timestamp + ".db");
        Path gzTemp = dir.resolve(".tmp-" + timestamp + ".gz");
        String name = SQLITE_PREFIX + timestamp + SQLITE_SUFFIX;
        Path target = dir.resolve(name);
        try {
            Files.deleteIfExists(snapshot);
            String escaped = snapshot.toString().replace("'", "''");
            JdbcTemplate jdbc = new JdbcTemplate(database.dataSource());
            jdbc.execute("VACUUM INTO '" + escaped + "'");
            gzip(snapshot, gzTemp);
            Files.move(gzTemp, target, StandardCopyOption.REPLACE_EXISTING);
            long size = Files.size(target);
            Files.setLastModifiedTime(target, java.nio.file.attribute.FileTime.from(now));
            return new BackupFile(name, size, now);
        } catch (Exception e) {
            throw new OperationFailedException("SQLite 元数据库备份失败：" + e.getMessage());
        } finally {
            deleteQuietly(snapshot);
            deleteQuietly(gzTemp);
        }
    }

    private BackupFile createPostgresBackup(Path dir, String timestamp, Instant now) {
        String url = properties.getDatabase().getUrl();
        String username = properties.getDatabase().getUsername();
        String password = properties.getDatabase().getPassword();
        String executable = properties.getBackup().getPgDumpExecutable();
        if (!StringUtils.hasText(executable)) {
            executable = "pg_dump";
        }
        PgConnectionInfo info = PgConnectionInfo.parse(url);
        String name = POSTGRES_PREFIX + timestamp + POSTGRES_SUFFIX;
        Path target = dir.resolve(name);
        Path gzTemp = dir.resolve(".tmp-" + timestamp + ".gz");
        Path errTemp = dir.resolve(".tmp-" + timestamp + ".err");
        Process process = null;
        try {
            List<String> command = new ArrayList<>();
            command.add(executable.trim());
            command.add("-h");
            command.add(info.host());
            command.add("-p");
            command.add(String.valueOf(info.port()));
            command.add("-U");
            command.add(StringUtils.hasText(username) ? username.trim() : info.database());
            command.add("--no-owner");
            command.add("--no-privileges");
            command.add(info.database());
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectError(errTemp.toFile());
            if (StringUtils.hasText(password)) {
                builder.environment().put("PGPASSWORD", password);
            }
            process = builder.start();
            Process running = process;
            try (InputStream in = running.getInputStream();
                 OutputStream out = new GZIPOutputStream(Files.newOutputStream(gzTemp))) {
                in.transferTo(out);
            }
            if (!process.waitFor(PG_DUMP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new OperationFailedException("pg_dump 执行超时");
            }
            if (process.exitValue() != 0) {
                String error = Files.exists(errTemp)
                        ? Files.readString(errTemp, java.nio.charset.StandardCharsets.UTF_8).trim() : "";
                throw new OperationFailedException("pg_dump 执行失败（退出码 " + process.exitValue() + "）："
                        + (error.isEmpty() ? "无错误输出" : error));
            }
            Files.move(gzTemp, target, StandardCopyOption.REPLACE_EXISTING);
            long size = Files.size(target);
            Files.setLastModifiedTime(target, java.nio.file.attribute.FileTime.from(now));
            return new BackupFile(name, size, now);
        } catch (OperationFailedException e) {
            throw e;
        } catch (Exception e) {
            throw new OperationFailedException("PostgreSQL 元数据库备份失败：" + e.getMessage());
        } finally {
            deleteQuietly(gzTemp);
            deleteQuietly(errTemp);
        }
    }

    private void prune(Path dir) {
        int keep = properties.getBackup().getRetentionCount();
        if (keep <= 0) {
            return;
        }
        List<BackupFile> files = listBackups();
        for (int i = keep; i < files.size(); i++) {
            String name = files.get(i).name();
            if (!NAME_PATTERN.matcher(name).matches()) {
                continue;
            }
            try {
                Files.deleteIfExists(dir.resolve(name));
                log.info("已清理超出保留份数的旧备份：file={}", name);
            } catch (IOException e) {
                log.warn("清理旧备份失败：file={}，error={}", name, e.getMessage());
            }
        }
    }

    private static void gzip(Path source, Path target) throws IOException {
        try (InputStream in = Files.newInputStream(source);
             OutputStream out = new GZIPOutputStream(Files.newOutputStream(target))) {
            in.transferTo(out);
        }
    }

    private static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // 清理临时文件失败不影响主流程
        }
    }

    public record BackupFile(String name, long size, Instant createdAt) {
    }

    private record PgConnectionInfo(String host, int port, String database) {

        static PgConnectionInfo parse(String url) {
            if (!StringUtils.hasText(url) || !url.trim().startsWith("jdbc:postgresql://")) {
                throw new OperationFailedException("PostgreSQL 备份需要配置 jdbc:postgresql:// 形式的 database.url");
            }
            String rest = url.trim().substring("jdbc:postgresql://".length());
            int query = rest.indexOf('?');
            if (query >= 0) {
                rest = rest.substring(0, query);
            }
            String hostPort = rest;
            String database = "";
            int slash = rest.indexOf('/');
            if (slash >= 0) {
                hostPort = rest.substring(0, slash);
                database = rest.substring(slash + 1);
            }
            if (database.isEmpty()) {
                throw new OperationFailedException("PostgreSQL 备份无法从 database.url 解析数据库名");
            }
            String host = "127.0.0.1";
            int port = 5432;
            int comma = hostPort.indexOf(',');
            if (comma >= 0) {
                hostPort = hostPort.substring(0, comma);
            }
            int colon = hostPort.lastIndexOf(':');
            if (colon > 0) {
                host = hostPort.substring(0, colon);
                try {
                    port = Integer.parseInt(hostPort.substring(colon + 1));
                } catch (NumberFormatException e) {
                    throw new OperationFailedException("PostgreSQL 备份无法解析 database.url 端口");
                }
            } else if (!hostPort.isEmpty()) {
                host = hostPort;
            }
            return new PgConnectionInfo(host, port, database);
        }
    }
}
