package cn.com.kingshine.downloadservice.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * download.* 配置。
 */
@ConfigurationProperties(prefix = "download")
public class DownloadProperties {

    private String baseUrl = "";

    private String apiToken = "";

    private Store store = new Store();

    private DynamicRoots dynamicRoots = new DynamicRoots();

    private List<Root> roots = new ArrayList<>();

    private String rootsMissingPolicy = "fail";

    private Expire expire = new Expire();

    private Code code = new Code();

    private Stream stream = new Stream();

    private Upload upload = new Upload();

    private Cleanup cleanup = new Cleanup();

    private Thumbnail thumbnail = new Thumbnail();

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiToken() {
        return apiToken;
    }

    public void setApiToken(String apiToken) {
        this.apiToken = apiToken;
    }

    public Store getStore() {
        return store;
    }

    public void setStore(Store store) {
        this.store = store;
    }

    public DynamicRoots getDynamicRoots() {
        return dynamicRoots;
    }

    public void setDynamicRoots(DynamicRoots dynamicRoots) {
        this.dynamicRoots = dynamicRoots;
    }

    public List<Root> getRoots() {
        return roots;
    }

    public void setRoots(List<Root> roots) {
        this.roots = roots;
    }

    public String getRootsMissingPolicy() {
        return rootsMissingPolicy;
    }

    public void setRootsMissingPolicy(String rootsMissingPolicy) {
        this.rootsMissingPolicy = rootsMissingPolicy;
    }

    public Expire getExpire() {
        return expire;
    }

    public void setExpire(Expire expire) {
        this.expire = expire;
    }

    public Code getCode() {
        return code;
    }

    public void setCode(Code code) {
        this.code = code;
    }

    public Stream getStream() {
        return stream;
    }

    public void setStream(Stream stream) {
        this.stream = stream;
    }

    public Upload getUpload() {
        return upload;
    }

    public void setUpload(Upload upload) {
        this.upload = upload;
    }

    public Cleanup getCleanup() {
        return cleanup;
    }

    public void setCleanup(Cleanup cleanup) {
        this.cleanup = cleanup;
    }

    public Thumbnail getThumbnail() {
        return thumbnail;
    }

    public void setThumbnail(Thumbnail thumbnail) {
        this.thumbnail = thumbnail;
    }

    public static class Store {

        private String type = "redis";

        private Redis redis = new Redis();

        private Sqlite sqlite = new Sqlite();

        private H2 h2 = new H2();

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public Redis getRedis() {
            return redis;
        }

        public void setRedis(Redis redis) {
            this.redis = redis;
        }

        public Sqlite getSqlite() {
            return sqlite;
        }

        public void setSqlite(Sqlite sqlite) {
            this.sqlite = sqlite;
        }

        public H2 getH2() {
            return h2;
        }

        public void setH2(H2 h2) {
            this.h2 = h2;
        }
    }

    public static class Redis {

        private String keyPrefix = "download:link:";

        public String getKeyPrefix() {
            return keyPrefix;
        }

        public void setKeyPrefix(String keyPrefix) {
            this.keyPrefix = keyPrefix;
        }
    }

    public static class Sqlite {

        private String path = "./data/download.db";

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }
    }

    public static class H2 {

        private String path = "./data/download";

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }
    }

    public static class DynamicRoots {

        private boolean enabled = false;

        private String file = "./config/dynamic-roots.yml";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getFile() {
            return file;
        }

        public void setFile(String file) {
            this.file = file;
        }
    }

    public static class Root {

        private String name;

        private String path;

        private String missingPolicy;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public String getMissingPolicy() {
            return missingPolicy;
        }

        public void setMissingPolicy(String missingPolicy) {
            this.missingPolicy = missingPolicy;
        }
    }

    public enum RootMissingPolicy {

        FAIL,
        CREATE,
        IGNORE;

        public static RootMissingPolicy from(String value) {
            return from(value, "download.roots-missing-policy");
        }

        public static RootMissingPolicy from(String value, String propertyName) {
            if (value == null) {
                return FAIL;
            }
            return switch (value.trim().toLowerCase(Locale.ROOT)) {
                case "fail" -> FAIL;
                case "create" -> CREATE;
                case "ignore" -> IGNORE;
                default -> throw new IllegalStateException(
                        propertyName + " 仅支持 fail、create、ignore，当前值: " + value);
            };
        }
    }

    public static class Expire {

        private Duration defaultTtl = Duration.ofHours(24);

        private Duration maxTtl = Duration.ofDays(7);

        public Duration getDefaultTtl() {
            return defaultTtl;
        }

        public void setDefaultTtl(Duration defaultTtl) {
            this.defaultTtl = defaultTtl;
        }

        public Duration getMaxTtl() {
            return maxTtl;
        }

        public void setMaxTtl(Duration maxTtl) {
            this.maxTtl = maxTtl;
        }
    }

    public static class Code {

        private int length = 10;

        public int getLength() {
            return length;
        }

        public void setLength(int length) {
            this.length = length;
        }
    }

    public static class Stream {

        private DataSize bufferSize = DataSize.ofKilobytes(64);

        private boolean enableSpeedLimit = false;

        private long bytesPerSecond = 0;

        public DataSize getBufferSize() {
            return bufferSize;
        }

        public void setBufferSize(DataSize bufferSize) {
            this.bufferSize = bufferSize;
        }

        public boolean isEnableSpeedLimit() {
            return enableSpeedLimit;
        }

        public void setEnableSpeedLimit(boolean enableSpeedLimit) {
            this.enableSpeedLimit = enableSpeedLimit;
        }

        public long getBytesPerSecond() {
            return bytesPerSecond;
        }

        public void setBytesPerSecond(long bytesPerSecond) {
            this.bytesPerSecond = bytesPerSecond;
        }
    }

    public static class Upload {

        private boolean enabled = true;

        private DataSize chunkSize = DataSize.ofMegabytes(32);

        private DataSize maxFileSize = DataSize.ofGigabytes(1024);

        private Duration sessionTtl = Duration.ofDays(7);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public DataSize getChunkSize() {
            return chunkSize;
        }

        public void setChunkSize(DataSize chunkSize) {
            this.chunkSize = chunkSize;
        }

        public DataSize getMaxFileSize() {
            return maxFileSize;
        }

        public void setMaxFileSize(DataSize maxFileSize) {
            this.maxFileSize = maxFileSize;
        }

        public Duration getSessionTtl() {
            return sessionTtl;
        }

        public void setSessionTtl(Duration sessionTtl) {
            this.sessionTtl = sessionTtl;
        }
    }

    public static class Cleanup {

        private boolean enabled = true;

        private String cron = "0 */10 * * * *";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getCron() {
            return cron;
        }

        public void setCron(String cron) {
            this.cron = cron;
        }
    }

    public static class Thumbnail {

        private boolean enabled = true;

        private boolean scanOnStartup = true;

        private String directory = "./data/thumbnails";

        private int size = 320;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isScanOnStartup() {
            return scanOnStartup;
        }

        public void setScanOnStartup(boolean scanOnStartup) {
            this.scanOnStartup = scanOnStartup;
        }

        public String getDirectory() {
            return directory;
        }

        public void setDirectory(String directory) {
            this.directory = directory;
        }

        public int getSize() {
            return size;
        }

        public void setSize(int size) {
            this.size = size;
        }
    }
}