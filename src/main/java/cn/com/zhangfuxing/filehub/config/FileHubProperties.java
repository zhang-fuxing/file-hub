package cn.com.zhangfuxing.filehub.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * file-hub.* 配置。
 */
@ConfigurationProperties(prefix = "file-hub")
public class FileHubProperties {

    private String baseUrl = "";

    private String apiToken = "";

    private Store store = new Store();

    private Database database = new Database();

    private DynamicRoots dynamicRoots = new DynamicRoots();

    private List<Root> roots = new ArrayList<>();

    private String rootsMissingPolicy = "fail";

    private Expire expire = new Expire();

    private Code code = new Code();

    private Stream stream = new Stream();

    private Upload upload = new Upload();

    private Archive archive = new Archive();

    private Cleanup cleanup = new Cleanup();

    private Thumbnail thumbnail = new Thumbnail();

    private Auth auth = new Auth();

    private Trash trash = new Trash();

    private Updates updates = new Updates();

    private Favorites favorites = new Favorites();

    private Audit audit = new Audit();

    private Storage storage = new Storage();

    private Share share = new Share();

    private Backup backup = new Backup();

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

    public Database getDatabase() {
        return database;
    }

    public void setDatabase(Database database) {
        this.database = database;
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

    public Archive getArchive() {
        return archive;
    }

    public void setArchive(Archive archive) {
        this.archive = archive;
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

    public Auth getAuth() {
        return auth;
    }

    public void setAuth(Auth auth) {
        this.auth = auth;
    }

    public Trash getTrash() {
        return trash;
    }

    public void setTrash(Trash trash) {
        this.trash = trash;
    }

    public Updates getUpdates() {
        return updates;
    }

    public void setUpdates(Updates updates) {
        this.updates = updates;
    }

    public Favorites getFavorites() {
        return favorites;
    }

    public void setFavorites(Favorites favorites) {
        this.favorites = favorites;
    }

    public Audit getAudit() {
        return audit;
    }

    public void setAudit(Audit audit) {
        this.audit = audit;
    }

    public Storage getStorage() {
        return storage;
    }

    public void setStorage(Storage storage) {
        this.storage = storage;
    }

    public Share getShare() {
        return share;
    }

    public void setShare(Share share) {
        this.share = share;
    }

    public Backup getBackup() {
        return backup;
    }

    public void setBackup(Backup backup) {
        this.backup = backup;
    }

    /**
     * 审计日志：记录登录、文件变更、回收站、分享、用户/权限与更新发布等关键操作。
     */
    public static class Audit {

        private boolean enabled = true;

        /** 保留天数，小于等于 0 表示永久保留（不自动清理）。 */
        private int retentionDays = 90;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getRetentionDays() {
            return retentionDays;
        }

        public void setRetentionDays(int retentionDays) {
            this.retentionDays = retentionDays;
        }
    }

    /**
     * 存储面板：统计各共享目录占用，结果缓存若干秒。
     */
    public static class Storage {

        private int cacheSeconds = 60;

        public int getCacheSeconds() {
            return cacheSeconds;
        }

        public void setCacheSeconds(int cacheSeconds) {
            this.cacheSeconds = cacheSeconds;
        }
    }

    /**
     * 分享链接：密码保护分享的解锁令牌签发与有效期配置。
     */
    public static class Share {

        /** 解锁令牌 HMAC 密钥；留空时启动随机生成（重启后已签发令牌失效）。 */
        private String tokenSecret = "";

        /** 输入提取密码后签发的访问令牌有效期，且不超过分享本身过期时间。 */
        private Duration unlockTtl = Duration.ofMinutes(30);

        public String getTokenSecret() {
            return tokenSecret;
        }

        public void setTokenSecret(String tokenSecret) {
            this.tokenSecret = tokenSecret;
        }

        public Duration getUnlockTtl() {
            return unlockTtl;
        }

        public void setUnlockTtl(Duration unlockTtl) {
            this.unlockTtl = unlockTtl;
        }
    }

    /**
     * 自动备份：定时把元数据库导出为压缩文件（SQLite 使用 VACUUM INTO 快照，PostgreSQL 使用 pg_dump），
     * 按保留份数清理旧备份；也可在 Web 管理页「备份」中手动触发。
     */
    public static class Backup {

        /** 是否启用定时自动备份（手动备份不受此开关限制）。 */
        private boolean enabled = false;

        /** 备份文件保存目录。 */
        private String directory = "./metadata/backups";

        /** 自动备份 cron 表达式（默认每天 03:30）。 */
        private String cron = "0 30 3 * * *";

        /** 保留最近多少份备份，<=0 表示不自动清理。 */
        private int retentionCount = 7;

        /** PostgreSQL 模式下 pg_dump 可执行文件路径；留空时按系统 PATH 查找 pg_dump。 */
        private String pgDumpExecutable = "";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getDirectory() {
            return directory;
        }

        public void setDirectory(String directory) {
            this.directory = directory;
        }

        public String getCron() {
            return cron;
        }

        public void setCron(String cron) {
            this.cron = cron;
        }

        public int getRetentionCount() {
            return retentionCount;
        }

        public void setRetentionCount(int retentionCount) {
            this.retentionCount = retentionCount;
        }

        public String getPgDumpExecutable() {
            return pgDumpExecutable;
        }

        public void setPgDumpExecutable(String pgDumpExecutable) {
            this.pgDumpExecutable = pgDumpExecutable;
        }
    }

    /**
     * 收藏 / 常用目录存储：按用户保存在单个 JSON 文件中。
     */
    public static class Favorites {

        private String file = "./metadata/favorites.json";

        public String getFile() {
            return file;
        }

        public void setFile(String file) {
            this.file = file;
        }
    }

    /**
     * 回收站：删除的条目移入各共享目录的 .file-hub/trash 下，可按保留期自动清理并还原。
     */
    public static class Trash {

        private boolean enabled = true;

        /** 保留天数，小于等于 0 表示永久保留（不自动清理）。 */
        private int retentionDays = 7;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getRetentionDays() {
            return retentionDays;
        }

        public void setRetentionDays(int retentionDays) {
            this.retentionDays = retentionDays;
        }
    }

    /**
     * 客户端更新：更新包与元数据统一放在 directory 下（默认 ./metadata/updates）。
     * 元数据文件为 &lt;platform&gt;.json，资源文件为 &lt;platform&gt;/&lt;fileName&gt;。
     */
    public static class Updates {

        private String directory = "./metadata/updates";

        public String getDirectory() {
            return directory;
        }

        public void setDirectory(String directory) {
            this.directory = directory;
        }
    }

    public static class Auth {

        private boolean enabled = false;

        private String dbPath = "./data/auth.db";

        private Duration sessionTtl = Duration.ofDays(7);

        private String bootstrapAdminUsername = "admin";

        private String bootstrapAdminPassword = "";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getDbPath() {
            return dbPath;
        }

        public void setDbPath(String dbPath) {
            this.dbPath = dbPath;
        }

        public Duration getSessionTtl() {
            return sessionTtl;
        }

        public void setSessionTtl(Duration sessionTtl) {
            this.sessionTtl = sessionTtl;
        }

        public String getBootstrapAdminUsername() {
            return bootstrapAdminUsername;
        }

        public void setBootstrapAdminUsername(String bootstrapAdminUsername) {
            this.bootstrapAdminUsername = bootstrapAdminUsername;
        }

        public String getBootstrapAdminPassword() {
            return bootstrapAdminPassword;
        }

        public void setBootstrapAdminPassword(String bootstrapAdminPassword) {
            this.bootstrapAdminPassword = bootstrapAdminPassword;
        }
    }

    public static class Store {

        /** default | redis（旧值 sqlite / h2 兼容接受，等价于 default） */
        private String type = "default";

        private Redis redis = new Redis();

        private Sqlite sqlite = new Sqlite();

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
    }

    /**
     * 统一元数据库：SQLite（默认，零配置）或 PostgreSQL（可选生产后端）。
     * 保存认证、下载记录、收藏、回收站等元数据；文件内容仍在共享目录中。
     */
    public static class Database {

        /** sqlite | postgresql */
        private String type = "sqlite";

        /** PostgreSQL JDBC URL，例如 jdbc:postgresql://127.0.0.1:5432/file-hub */
        private String url = "";

        private String username = "";

        private String password = "";

        /** PostgreSQL 连接池最大连接数；SQLite 固定单连接写入串行化 */
        private int maximumPoolSize = 10;

        private Sqlite sqlite = new Sqlite();

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public int getMaximumPoolSize() {
            return maximumPoolSize;
        }

        public void setMaximumPoolSize(int maximumPoolSize) {
            this.maximumPoolSize = maximumPoolSize;
        }

        public Sqlite getSqlite() {
            return sqlite;
        }

        public void setSqlite(Sqlite sqlite) {
            this.sqlite = sqlite;
        }

        public static class Sqlite {

            /**
             * 统一元数据 SQLite 文件。留空时兼容旧配置：store.type=default（旧值 sqlite/h2）
             * 沿用 store.sqlite.path；否则默认 ./metadata/file-hub-meta.db。
             */
            private String path = "";

            public String getPath() {
                return path;
            }

            public void setPath(String path) {
                this.path = path;
            }
        }
    }

    public static class Redis {

        private String keyPrefix = "file-hub:link:";

        public String getKeyPrefix() {
            return keyPrefix;
        }

        public void setKeyPrefix(String keyPrefix) {
            this.keyPrefix = keyPrefix;
        }
    }

    public static class Sqlite {

        private String path = "./data/file-hub.db";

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
            return from(value, "file-hub.roots-missing-policy");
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

    /**
     * 压缩包解压配置：zip/tar/gz/tgz 由内置 Java 实现处理；
     * rar/7z/加密/分卷等压缩包调用 7-Zip 可执行文件。
     */
    public static class Archive {

        private String sevenZipExecutable = "";

        private int maxEntries = 10000;

        private DataSize maxTotalSize = DataSize.ofGigabytes(10);

        private Duration timeout = Duration.ofMinutes(10);

        public String getSevenZipExecutable() {
            return sevenZipExecutable;
        }

        public void setSevenZipExecutable(String sevenZipExecutable) {
            this.sevenZipExecutable = sevenZipExecutable;
        }

        public int getMaxEntries() {
            return maxEntries;
        }

        public void setMaxEntries(int maxEntries) {
            this.maxEntries = maxEntries;
        }

        public DataSize getMaxTotalSize() {
            return maxTotalSize;
        }

        public void setMaxTotalSize(DataSize maxTotalSize) {
            this.maxTotalSize = maxTotalSize;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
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

        private String directory = "./metadata/thumbnails";

        private int size = 320;

        /** 服务端同时解码/生成缩略图的最大并发数（保护 CPU 与大图内存） */
        private int maxConcurrency = 2;

        /** 缩略图请求在缺少缓存时等待后台生成的最长时间，超时返回 503 由客户端重试 */
        private Duration requestWait = Duration.ofSeconds(8);

        /** 不支持或无法生成缩略图时回退原图的最大文件大小，超过则不再下发原图 */
        private DataSize fallbackMaxBytes = DataSize.ofMegabytes(2);

        private Ffmpeg ffmpeg = new Ffmpeg();

        private Folder folder = new Folder();

        private Preview preview = new Preview();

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

        public int getMaxConcurrency() {
            return maxConcurrency;
        }

        public void setMaxConcurrency(int maxConcurrency) {
            this.maxConcurrency = maxConcurrency;
        }

        public Duration getRequestWait() {
            return requestWait;
        }

        public void setRequestWait(Duration requestWait) {
            this.requestWait = requestWait;
        }

        public DataSize getFallbackMaxBytes() {
            return fallbackMaxBytes;
        }

        public void setFallbackMaxBytes(DataSize fallbackMaxBytes) {
            this.fallbackMaxBytes = fallbackMaxBytes;
        }

        public Ffmpeg getFfmpeg() {
            return ffmpeg;
        }

        public void setFfmpeg(Ffmpeg ffmpeg) {
            this.ffmpeg = ffmpeg;
        }

        public Folder getFolder() {
            return folder;
        }

        public void setFolder(Folder folder) {
            this.folder = folder;
        }

        public Preview getPreview() {
            return preview;
        }

        public void setPreview(Preview preview) {
            this.preview = preview;
        }
    }

    /**
     * 大图预览配置：图片查看器（轮播）按需生成屏幕级大图 JPEG 变体，避免直接下载并解码原图。
     * 持久化在 thumbnail.directory/previews 下，按原图大小/修改时间自动失效。
     */
    public static class Preview {

        private boolean enabled = true;

        /** 预览图最大边长（像素）；客户端请求更大尺寸时按该上限返回 */
        private int size = 2560;

        /** 预览图 JPEG 压缩质量（0~1） */
        private float quality = 0.85f;

        /** 大图预览生成的最大并发数（独立线程池，避免与列表缩略图互相排队） */
        private int maxConcurrency = 3;

        /** 预览图尚未生成时请求最多等待的时间（虚拟线程下阻塞等待成本低；超时返回 503 由客户端重试） */
        private Duration requestWait = Duration.ofSeconds(20);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getSize() {
            return size;
        }

        public void setSize(int size) {
            this.size = size;
        }

        public float getQuality() {
            return quality;
        }

        public void setQuality(float quality) {
            this.quality = quality;
        }

        public int getMaxConcurrency() {
            return maxConcurrency;
        }

        public void setMaxConcurrency(int maxConcurrency) {
            this.maxConcurrency = maxConcurrency;
        }

        public Duration getRequestWait() {
            return requestWait;
        }

        public void setRequestWait(Duration requestWait) {
            this.requestWait = requestWait;
        }
    }

    /**
     * 文件夹缩略图配置：默认关闭；开启后使用文件夹内第一张图片作为封面。
     */
    public static class Folder {

        private boolean enabled = false;

        private boolean recursive = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isRecursive() {
            return recursive;
        }

        public void setRecursive(boolean recursive) {
            this.recursive = recursive;
        }
    }

    /**
     * 外部 ffmpeg 抽帧配置：默认关闭，关闭时使用内置 JCodec；启用后按 priority 顺序尝试抽帧工具。
     */
    public static class Ffmpeg {

        private boolean enabled = false;

        private String executable = "";

        private List<String> priority = new ArrayList<>(List.of("ffmpeg", "jcodec"));

        private Duration timeout = Duration.ofSeconds(30);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getExecutable() {
            return executable;
        }

        public void setExecutable(String executable) {
            this.executable = executable;
        }

        public List<String> getPriority() {
            return priority;
        }

        public void setPriority(List<String> priority) {
            this.priority = priority;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }
    }
}