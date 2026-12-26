package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.auth.PasswordHasher;
import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.domain.DownloadLink;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 分享链接提取密码：密码哈希（PBKDF2，与登录密码同格式）、解锁令牌（HMAC 无状态令牌）与失败限流。
 * 令牌格式：{expireAtEpochMillis}.{HMAC-SHA256(code + ":" + expireAtEpochMillis) 的 Base64URL}。
 */
@Service
public class SharePasswordService {

    private static final Logger log = LoggerFactory.getLogger(SharePasswordService.class);

    public static final String COOKIE_PREFIX = "fh_share_";

    private static final int MIN_PASSWORD_LENGTH = 4;
    private static final int MAX_PASSWORD_LENGTH = 64;
    private static final int MAX_FAILURES = 5;
    private static final Duration LOCK_DURATION = Duration.ofMinutes(5);
    private static final int SECRET_BYTES = 32;

    private final byte[] tokenSecret;
    private final Duration unlockTtl;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<String, Attempt> attempts = new ConcurrentHashMap<>();

    public SharePasswordService(FileHubProperties properties, Clock clock) {
        String configured = properties.getShare() == null ? null : properties.getShare().getTokenSecret();
        if (StringUtils.hasText(configured)) {
            this.tokenSecret = configured.trim().getBytes(StandardCharsets.UTF_8);
        } else {
            byte[] random = new byte[SECRET_BYTES];
            secureRandom.nextBytes(random);
            this.tokenSecret = random;
            log.info("未配置 file-hub.share.token-secret，已随机生成解锁令牌密钥（重启后已解锁的令牌失效）");
        }
        Duration ttl = properties.getShare() == null ? null : properties.getShare().getUnlockTtl();
        this.unlockTtl = ttl == null || ttl.isNegative() || ttl.isZero() ? Duration.ofMinutes(30) : ttl;
        this.clock = clock;
    }

    /**
     * 校验密码格式并返回入库哈希；密码为空（null/空串）时返回 null 表示不设密码。
     */
    public String hashForStorage(String rawPassword) {
        if (rawPassword == null || rawPassword.isEmpty()) {
            return null;
        }
        if (!StringUtils.hasText(rawPassword)) {
            throw new InvalidDownloadRequestException("提取密码不能全为空白字符");
        }
        if (rawPassword.length() < MIN_PASSWORD_LENGTH || rawPassword.length() > MAX_PASSWORD_LENGTH) {
            throw new InvalidDownloadRequestException("提取密码长度需为 " + MIN_PASSWORD_LENGTH + "-"
                    + MAX_PASSWORD_LENGTH + " 位");
        }
        return PasswordHasher.hash(rawPassword);
    }

    public boolean verifyPassword(DownloadLink link, String rawPassword) {
        if (link == null || !link.passwordProtected() || rawPassword == null) {
            return false;
        }
        return PasswordHasher.verify(rawPassword, link.passwordHash());
    }

    /**
     * 为已通过密码校验的分享签发访问令牌，有效期取 unlock-ttl 与分享过期时间的较早者。
     */
    public IssuedToken issueToken(DownloadLink link) {
        Instant now = clock.instant();
        Instant expireAt = now.plus(unlockTtl);
        if (link.expireAt() != null && link.expireAt().isBefore(expireAt)) {
            expireAt = link.expireAt();
        }
        long expireMillis = expireAt.toEpochMilli();
        String signature = sign(link.code() + ":" + expireMillis);
        long maxAgeSeconds = Math.max(1, Duration.between(now, expireAt).getSeconds());
        return new IssuedToken(expireMillis + "." + signature, expireAt, maxAgeSeconds);
    }

    public boolean isTokenValid(DownloadLink link, String token) {
        if (link == null || token == null || token.isBlank()) {
            return false;
        }
        int dot = token.indexOf('.');
        if (dot <= 0 || dot == token.length() - 1) {
            return false;
        }
        long expireMillis;
        try {
            expireMillis = Long.parseLong(token.substring(0, dot));
        } catch (NumberFormatException e) {
            return false;
        }
        if (expireMillis <= clock.instant().toEpochMilli()) {
            return false;
        }
        String expected = sign(link.code() + ":" + expireMillis);
        byte[] actualBytes = token.substring(dot + 1).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actualBytes);
    }

    public boolean isLocked(String code, String clientIp) {
        Attempt attempt = attempts.get(attemptKey(code, clientIp));
        if (attempt == null) {
            return false;
        }
        synchronized (attempt) {
            if (attempt.lockUntil != null && attempt.lockUntil.isAfter(clock.instant())) {
                return true;
            }
            if (attempt.lockUntil != null) {
                attempt.lockUntil = null;
                attempt.failures = 0;
            }
            return false;
        }
    }

    public void recordFailure(String code, String clientIp) {
        Attempt attempt = attempts.computeIfAbsent(attemptKey(code, clientIp), key -> new Attempt());
        synchronized (attempt) {
            Instant now = clock.instant();
            if (attempt.lockUntil != null && !attempt.lockUntil.isAfter(now)) {
                attempt.lockUntil = null;
                attempt.failures = 0;
            }
            attempt.failures++;
            if (attempt.failures >= MAX_FAILURES) {
                attempt.lockUntil = now.plus(LOCK_DURATION);
                attempt.failures = 0;
            }
        }
        cleanupIfLarge();
    }

    public void clearFailures(String code, String clientIp) {
        attempts.remove(attemptKey(code, clientIp));
    }

    /**
     * 客户端 IP：优先 X-Forwarded-For 首个地址、X-Real-IP，其次 remoteAddr。
     */
    public static String resolveClientIp(jakarta.servlet.http.HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (StringUtils.hasText(forwarded)) {
            int comma = forwarded.indexOf(',');
            String first = (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
            if (!first.isEmpty()) {
                return first;
            }
        }
        String realIp = request.getHeader("X-Real-IP");
        if (StringUtils.hasText(realIp)) {
            return realIp.trim();
        }
        return request.getRemoteAddr();
    }

    private String sign(String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(tokenSecret, "HmacSHA256"));
            byte[] digest = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException("生成分享解锁令牌失败", e);
        }
    }

    private void cleanupIfLarge() {
        if (attempts.size() <= 10_000) {
            return;
        }
        Instant now = clock.instant();
        attempts.entrySet().removeIf(entry -> {
            Attempt attempt = entry.getValue();
            synchronized (attempt) {
                return (attempt.lockUntil == null || !attempt.lockUntil.isAfter(now)) && attempt.failures == 0;
            }
        });
    }

    private static String attemptKey(String code, String clientIp) {
        return code + "|" + (clientIp == null ? "" : clientIp);
    }

    private static final class Attempt {
        private int failures;
        private Instant lockUntil;
    }

    public record IssuedToken(String token, Instant expiresAt, long maxAgeSeconds) {
    }
}
