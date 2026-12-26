package cn.com.zhangfuxing.filehub.auth;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public record AuthUser(
        long id,
        String username,
        String displayName,
        String role,
        boolean enabled,
        boolean mustChangePassword,
        Map<String, Integer> rootPermissions,
        Map<String, Map<String, Integer>> pathPermissions) {

    public static final String ROLE_ADMIN = "ADMIN";
    public static final String ROLE_USER = "USER";

    public AuthUser {
        rootPermissions = rootPermissions == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(rootPermissions));
        if (pathPermissions == null || pathPermissions.isEmpty()) {
            pathPermissions = Collections.emptyMap();
        } else {
            Map<String, Map<String, Integer>> copy = new LinkedHashMap<>();
            for (Map.Entry<String, Map<String, Integer>> entry : pathPermissions.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isEmpty()) {
                    continue;
                }
                copy.put(entry.getKey(), Collections.unmodifiableMap(new LinkedHashMap<>(entry.getValue())));
            }
            pathPermissions = Collections.unmodifiableMap(copy);
        }
    }

    /** 兼容旧调用：不携带子目录规则的 AuthUser。 */
    public AuthUser(long id, String username, String displayName, String role, boolean enabled,
                    boolean mustChangePassword, Map<String, Integer> rootPermissions) {
        this(id, username, displayName, role, enabled, mustChangePassword, rootPermissions, Collections.emptyMap());
    }

    public static AuthUser anonymousAdmin() {
        return new AuthUser(0L, "anonymous", "匿名管理员", ROLE_ADMIN, true, false, Collections.emptyMap(),
                Collections.emptyMap());
    }

    public boolean isAdmin() {
        return ROLE_ADMIN.equalsIgnoreCase(role);
    }

    /** 共享目录级权限（不包含子目录覆盖规则）。 */
    public boolean hasPermission(String rootName, RootPermission permission) {
        if (permission == null) {
            return false;
        }
        int mask = rootPermissions.getOrDefault(rootName, 0);
        return permission.granted(mask);
    }

    /**
     * 指定路径的有效权限：存在匹配该路径的最长子目录规则时覆盖共享目录级权限，否则沿用共享目录级权限。
     */
    public boolean hasPermission(String rootName, String path, RootPermission permission) {
        if (permission == null) {
            return false;
        }
        return permission.granted(effectiveMask(rootName, path));
    }

    public int effectiveMask(String rootName, String path) {
        int mask = rootPermissions.getOrDefault(rootName, 0);
        Map<String, Integer> rules = pathPermissions.get(rootName);
        if (rules == null || rules.isEmpty()) {
            return mask;
        }
        String normalized = normalizePath(path);
        String bestPrefix = null;
        for (String prefix : rules.keySet()) {
            if (prefix.isEmpty() || !pathMatchesPrefix(normalized, prefix)) {
                continue;
            }
            if (bestPrefix == null || prefix.length() > bestPrefix.length()) {
                bestPrefix = prefix;
            }
        }
        return bestPrefix == null ? mask : rules.getOrDefault(bestPrefix, 0);
    }

    public Map<String, Integer> rootPermissions() {
        return rootPermissions;
    }

    public Map<String, Map<String, Integer>> pathPermissions() {
        return pathPermissions;
    }

    /** 判断路径是否位于规则前缀或其子路径下。 */
    public static boolean pathMatchesPrefix(String normalizedPath, String prefix) {
        return normalizedPath.equals(prefix) || normalizedPath.startsWith(prefix + "/");
    }

    /** 规范化相对路径：统一 / 分隔、去掉首尾 / 与空白；空值返回空串。 */
    public static String normalizePath(String path) {
        if (path == null) {
            return "";
        }
        String value = path.trim().replace('\\', '/');
        while (value.startsWith("/")) {
            value = value.substring(1);
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value;
    }
}