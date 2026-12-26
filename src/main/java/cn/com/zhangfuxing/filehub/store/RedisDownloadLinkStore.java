package cn.com.zhangfuxing.filehub.store;

import cn.com.zhangfuxing.filehub.domain.DownloadLink;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Redis Hash 存储：key = prefix + code，value 为字段哈希，通过 PEXPIREAT 设置物理过期。
 */
public class RedisDownloadLinkStore implements DownloadLinkStore {

    private static final Logger log = LoggerFactory.getLogger(RedisDownloadLinkStore.class);

    private static final String F_CODE = "code";
    private static final String F_ROOT = "root";
    private static final String F_RELATIVE_PATH = "relativePath";
    private static final String F_FILE_NAME = "fileName";
    private static final String F_CONTENT_TYPE = "contentType";
    private static final String F_MD5 = "md5";
    private static final String F_FILE_SIZE = "fileSize";
    private static final String F_CREATED_AT = "createdAt";
    private static final String F_EXPIRE_AT = "expireAt";
    private static final String F_PASSWORD_HASH = "passwordHash";

    private static final String SAVE_SCRIPT_TEXT = """
            if redis.call('EXISTS', KEYS[1]) == 1 then
                return 0
            end
            redis.call('HSET', KEYS[1], unpack(ARGV, 1, #ARGV - 2))
            local expireAt = ARGV[#ARGV]
            local code = ARGV[#ARGV - 1]
            redis.call('PEXPIREAT', KEYS[1], expireAt)
            redis.call('SADD', KEYS[2], code)
            local indexTtl = redis.call('PTTL', KEYS[2])
            local linkTtl = redis.call('PTTL', KEYS[1])
            if indexTtl == -1 or indexTtl < linkTtl then
                redis.call('PEXPIREAT', KEYS[2], expireAt)
            end
            return 1
            """;

    private static final String DELETE_BY_ROOT_SCRIPT_TEXT = """
            local members = redis.call('SMEMBERS', KEYS[1])
            local deleted = 0
            for i = 1, #members do
                if redis.call('DEL', ARGV[1] .. members[i]) == 1 then
                    deleted = deleted + 1
                end
            end
            redis.call('DEL', KEYS[1])
            return deleted
            """;

    private static final RedisScript<Long> SAVE_SCRIPT = new DefaultRedisScript<>(SAVE_SCRIPT_TEXT, Long.class);

    private static final RedisScript<Long> DELETE_BY_ROOT_SCRIPT =
            new DefaultRedisScript<>(DELETE_BY_ROOT_SCRIPT_TEXT, Long.class);

    private final StringRedisTemplate redisTemplate;

    private final String keyPrefix;

    public RedisDownloadLinkStore(StringRedisTemplate redisTemplate, String keyPrefix) {
        this.redisTemplate = redisTemplate;
        this.keyPrefix = keyPrefix == null ? "" : keyPrefix;
    }

    @Override
    public boolean saveIfAbsent(DownloadLink link) {
        List<String> args = new ArrayList<>(21);
        addPair(args, F_CODE, link.code());
        addPair(args, F_ROOT, link.root());
        addPair(args, F_RELATIVE_PATH, link.relativePath());
        addPair(args, F_FILE_NAME, link.fileName());
        addPair(args, F_CONTENT_TYPE, link.contentType());
        addPair(args, F_MD5, link.md5());
        addPair(args, F_FILE_SIZE, Long.toString(link.fileSize()));
        addPair(args, F_CREATED_AT, Long.toString(link.createdAt().toEpochMilli()));
        addPair(args, F_EXPIRE_AT, Long.toString(link.expireAt().toEpochMilli()));
        addPair(args, F_PASSWORD_HASH, link.passwordHash());
        args.add(link.code());
        args.add(Long.toString(link.expireAt().toEpochMilli()));
        Long result = redisTemplate.execute(SAVE_SCRIPT,
                List.of(key(link.code()), rootIndexKey(link.root())), args.toArray());
        return Long.valueOf(1L).equals(result);
    }

    @Override
    public Optional<DownloadLink> find(String code) {
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(key(code));
        if (entries == null || entries.isEmpty()) {
            return Optional.empty();
        }
        String storedCode = value(entries, F_CODE);
        String root = value(entries, F_ROOT);
        String relativePath = value(entries, F_RELATIVE_PATH);
        String expireAtRaw = value(entries, F_EXPIRE_AT);
        if (storedCode == null || root == null || relativePath == null || expireAtRaw == null) {
            log.warn("Redis 中下载记录字段不完整，code={}", code);
            return Optional.empty();
        }
        try {
            DownloadLink link = new DownloadLink(
                    storedCode,
                    root,
                    relativePath,
                    emptyToNull(value(entries, F_FILE_NAME)),
                    emptyToNull(value(entries, F_CONTENT_TYPE)),
                    emptyToNull(value(entries, F_MD5)),
                    Long.parseLong(value(entries, F_FILE_SIZE)),
                    Instant.ofEpochMilli(Long.parseLong(value(entries, F_CREATED_AT))),
                    Instant.ofEpochMilli(Long.parseLong(expireAtRaw)),
                    emptyToNull(value(entries, F_PASSWORD_HASH)));
            return Optional.of(link);
        } catch (RuntimeException e) {
            log.warn("Redis 中下载记录格式非法，code={}", code, e);
            return Optional.empty();
        }
    }

    @Override
    public List<DownloadLink> findAll() {
        java.util.Set<String> keys = redisTemplate.keys(keyPrefix + "*");
        if (keys == null || keys.isEmpty()) {
            return List.of();
        }
        List<DownloadLink> links = new ArrayList<>();
        for (String fullKey : keys) {
            if (fullKey == null || !fullKey.startsWith(keyPrefix)) {
                continue;
            }
            String code = fullKey.substring(keyPrefix.length());
            // 共享目录索引集合的 key（__root__:xxx）不是链接记录，跳过
            if (code.startsWith("__root__:")) {
                continue;
            }
            find(code).ifPresent(links::add);
        }
        links.sort(java.util.Comparator.comparing(DownloadLink::createdAt).reversed());
        return links;
    }

    @Override
    public boolean delete(String code) {
        return Boolean.TRUE.equals(redisTemplate.delete(key(code)));
    }

    @Override
    public int deleteByRoot(String root) {
        if (root == null || root.isBlank()) {
            return 0;
        }
        Long deleted = redisTemplate.execute(DELETE_BY_ROOT_SCRIPT,
                List.of(rootIndexKey(root.trim())), keyPrefix);
        return deleted == null ? 0 : Math.toIntExact(deleted);
    }

    @Override
    public int deleteExpired(Instant now) {
        // Redis 通过 key TTL 物理过期
        return 0;
    }

    private String key(String code) {
        return keyPrefix + code;
    }

    private String rootIndexKey(String root) {
        return keyPrefix + "__root__:" + root;
    }

    private static void addPair(List<String> args, String field, String value) {
        args.add(field);
        args.add(value == null ? "" : value);
    }

    private static String value(Map<Object, Object> entries, String field) {
        Object value = entries.get(field);
        return value == null ? null : value.toString();
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}