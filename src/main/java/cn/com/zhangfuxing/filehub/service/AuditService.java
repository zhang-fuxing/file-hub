package cn.com.zhangfuxing.filehub.service;

import cn.com.zhangfuxing.filehub.auth.AuthService;
import cn.com.zhangfuxing.filehub.auth.AuthUser;
import cn.com.zhangfuxing.filehub.config.FileHubProperties;
import cn.com.zhangfuxing.filehub.db.MetadataDatabase;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 审计日志：记录登录、文件变更、回收站、分享、用户/权限与更新发布等关键操作，
 * 保存在元数据库 audit_log 表；可按条件分页查询，并按保留期自动清理。
 * 记录失败只输出日志，不影响业务操作。
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    public static final String SUCCESS = "SUCCESS";
    public static final String FAILURE = "FAILURE";
    public static final String DENIED = "DENIED";

    private static final int MAX_ACTION = 64;
    private static final int MAX_ACTOR = 128;
    private static final int MAX_ROOT = 128;
    private static final int MAX_PATH = 1024;
    private static final int MAX_DETAIL = 1024;
    private static final int MAX_OUTCOME = 16;
    private static final int MAX_IP = 64;

    private final AuthService authService;
    private final FileHubProperties properties;
    private final MetadataDatabase database;
    private final JdbcTemplate jdbcTemplate;

    public AuditService(AuthService authService, FileHubProperties properties, MetadataDatabase database) {
        this.authService = authService;
        this.properties = properties;
        this.database = database;
        this.jdbcTemplate = database.jdbcTemplate();
    }

    /**
     * 以当前登录用户（认证关闭时为 default）身份记录一条审计日志。
     */
    public void record(String action, String root, String path, String target, String outcome, String detail) {
        if (!properties.getAudit().isEnabled()) {
            return;
        }
        Actor actor = currentActor();
        insert(actor.actor(), actor.role(), action, root, path, target, outcome, detail);
    }

    /**
     * 捕获当前请求的用户身份，返回可在后台线程中安全记录审计日志的回调（不依赖请求线程上下文）。
     */
    public DeferredAudit defer() {
        Actor actor = currentActor();
        return (action, root, path, target, outcome, detail) -> {
            if (!properties.getAudit().isEnabled()) {
                return;
            }
            insert(actor.actor(), actor.role(), action, root, path, target, outcome, detail);
        };
    }

    @FunctionalInterface
    public interface DeferredAudit {
        void record(String action, String root, String path, String target, String outcome, String detail);
    }

    /**
     * 以显式指定用户身份记录（用于登录成功/失败等尚无当前会话的场景）。
     */
    public void recordAs(String actor, String role, String action, String root, String path, String target,
                         String outcome, String detail) {
        if (!properties.getAudit().isEnabled()) {
            return;
        }
        insert(StringUtils.hasText(actor) ? actor.trim() : "anonymous",
                role == null ? "" : role, action, root, path, target, outcome, detail);
    }

    private void insert(String actor, String role, String action, String root, String path, String target,
                        String outcome, String detail) {
        try {
            database.insertReturningId("""
                    INSERT INTO audit_log
                        (occurred_at, actor, actor_role, action, root, path, target, outcome, detail, client_ip)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    Instant.now().toEpochMilli(),
                    truncate(actor, MAX_ACTOR),
                    truncate(role, 32),
                    truncate(action, MAX_ACTION),
                    truncate(root, MAX_ROOT),
                    truncate(path, MAX_PATH),
                    truncate(target, MAX_PATH),
                    truncate(StringUtils.hasText(outcome) ? outcome : SUCCESS, MAX_OUTCOME),
                    truncate(detail, MAX_DETAIL),
                    truncate(clientIp(), MAX_IP));
        } catch (RuntimeException e) {
            log.warn("写入审计日志失败：action={}，error={}", action, e.getMessage());
        }
    }

    /**
     * 分页查询审计日志，最新在前。from / to 为毫秒时间戳（含边界）。
     */
    public AuditPage page(String action, String actor, String root, String outcome, Long from, Long to,
                          String keyword, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 200);
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        if (StringUtils.hasText(action)) {
            where.append(" AND action = ?");
            args.add(action.trim());
        }
        if (StringUtils.hasText(actor)) {
            where.append(" AND LOWER(actor) LIKE ? ESCAPE '\\'");
            args.add(likeValue(actor));
        }
        if (StringUtils.hasText(root)) {
            where.append(" AND root = ?");
            args.add(root.trim());
        }
        if (StringUtils.hasText(outcome)) {
            where.append(" AND outcome = ?");
            args.add(outcome.trim().toUpperCase(Locale.ROOT));
        }
        if (from != null) {
            where.append(" AND occurred_at >= ?");
            args.add(from);
        }
        if (to != null) {
            where.append(" AND occurred_at <= ?");
            args.add(to);
        }
        if (StringUtils.hasText(keyword)) {
            String pattern = likeValue(keyword);
            where.append(" AND (LOWER(actor) LIKE ? ESCAPE '\\'")
                    .append(" OR LOWER(COALESCE(root, '')) LIKE ? ESCAPE '\\'")
                    .append(" OR LOWER(COALESCE(path, '')) LIKE ? ESCAPE '\\'")
                    .append(" OR LOWER(COALESCE(target, '')) LIKE ? ESCAPE '\\'")
                    .append(" OR LOWER(COALESCE(detail, '')) LIKE ? ESCAPE '\\')");
            for (int i = 0; i < 5; i++) {
                args.add(pattern);
            }
        }
        Long total = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM audit_log" + where, Long.class,
                args.toArray());
        long totalCount = total == null ? 0L : total;
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(safeSize);
        pageArgs.add((long) (safePage - 1) * safeSize);
        List<AuditEntry> items = jdbcTemplate.query("""
                SELECT id, occurred_at, actor, actor_role, action, root, path, target, outcome, detail, client_ip
                FROM audit_log
                """ + where + " ORDER BY occurred_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, rowNum) -> new AuditEntry(
                        rs.getLong("id"),
                        Instant.ofEpochMilli(rs.getLong("occurred_at")),
                        rs.getString("actor"),
                        rs.getString("actor_role"),
                        rs.getString("action"),
                        rs.getString("root"),
                        rs.getString("path"),
                        rs.getString("target"),
                        rs.getString("outcome"),
                        rs.getString("detail"),
                        rs.getString("client_ip")),
                pageArgs.toArray());
        return new AuditPage(items, totalCount, safePage, safeSize);
    }

    /**
     * 按保留天数清理过期审计日志；保留天数 &lt;= 0 时不清理。返回删除条数。
     */
    public int cleanupExpired() {
        int days = properties.getAudit().getRetentionDays();
        if (days <= 0) {
            return 0;
        }
        long cutoff = Instant.now().minus(Duration.ofDays(days)).toEpochMilli();
        return jdbcTemplate.update("DELETE FROM audit_log WHERE occurred_at < ?", cutoff);
    }

    /**
     * 管理员手动清空审计日志：before 为空时清空全部，否则删除早于该时间（毫秒）的记录。
     */
    public int deleteBefore(Long before) {
        if (before == null) {
            return jdbcTemplate.update("DELETE FROM audit_log");
        }
        return jdbcTemplate.update("DELETE FROM audit_log WHERE occurred_at < ?", before);
    }

    private Actor currentActor() {
        if (!authService.isEnabled()) {
            return new Actor("default", "SYSTEM");
        }
        try {
            AuthUser user = authService.currentUser();
            return new Actor(user.username(), user.role());
        } catch (RuntimeException e) {
            return new Actor("anonymous", "ANONYMOUS");
        }
    }

    private static String clientIp() {
        try {
            Object attrs = RequestContextHolder.getRequestAttributes();
            if (!(attrs instanceof ServletRequestAttributes servletAttrs)) {
                return null;
            }
            HttpServletRequest request = servletAttrs.getRequest();
            String forwarded = request.getHeader("X-Forwarded-For");
            if (StringUtils.hasText(forwarded)) {
                int comma = forwarded.indexOf(',');
                return (comma >= 0 ? forwarded.substring(0, comma) : forwarded).trim();
            }
            String realIp = request.getHeader("X-Real-IP");
            if (StringUtils.hasText(realIp)) {
                return realIp.trim();
            }
            return request.getRemoteAddr();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String likeValue(String value) {
        String escaped = value.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private record Actor(String actor, String role) {
    }

    public record AuditEntry(long id, Instant occurredAt, String actor, String actorRole, String action,
                             String root, String path, String target, String outcome, String detail,
                             String clientIp) {
    }

    public record AuditPage(List<AuditEntry> items, long total, int page, int size) {
    }
}
