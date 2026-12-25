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
        Map<String, Integer> rootPermissions) {

    public static final String ROLE_ADMIN = "ADMIN";
    public static final String ROLE_USER = "USER";

    public AuthUser {
        rootPermissions = rootPermissions == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(rootPermissions));
    }

    public static AuthUser anonymousAdmin() {
        return new AuthUser(0L, "anonymous", "匿名管理员", ROLE_ADMIN, true, false, Collections.emptyMap());
    }

    public boolean isAdmin() {
        return ROLE_ADMIN.equalsIgnoreCase(role);
    }

    public boolean hasPermission(String rootName, RootPermission permission) {
        if (permission == null) {
            return false;
        }
        int mask = rootPermissions.getOrDefault(rootName, 0);
        return permission.granted(mask);
    }

    public Map<String, Integer> rootPermissions() {
        return rootPermissions;
    }
}