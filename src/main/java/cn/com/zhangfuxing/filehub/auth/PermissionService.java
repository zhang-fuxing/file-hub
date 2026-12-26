package cn.com.zhangfuxing.filehub.auth;

import cn.com.zhangfuxing.filehub.exception.ForbiddenException;
import cn.com.zhangfuxing.filehub.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 权限校验：共享目录级权限 + 可选的子目录规则。
 * 子目录规则按最长前缀匹配覆盖共享目录级权限（规则 mask 可为 0 表示该子路径无任何权限）。
 */
@Service
public class PermissionService {

    private final AuthService authService;

    public PermissionService(AuthService authService) {
        this.authService = authService;
    }

    public boolean isAuthEnabled() {
        return authService.isEnabled();
    }

    /** 仅管理员可调用的管理操作；关闭认证时保持原开放行为。 */
    public void requireAdmin() {
        if (!authService.isEnabled()) {
            return;
        }
        AuthUser user = authService.currentUser();
        if (!user.isAdmin()) {
            throw new ForbiddenException("需要管理员权限");
        }
    }

    /** 用户管理相关接口只在开启认证后存在。 */
    public void requireAuthEnabledAdmin() {
        if (!authService.isEnabled()) {
            throw new ResourceNotFoundException("认证功能未开启");
        }
        requireAdmin();
    }

    /**
     * 共享目录级权限校验（不感知子目录规则）：用于不针对具体路径的目录级操作。
     */
    public void requireRoot(String root, RootPermission permission) {
        if (!authService.isEnabled()) {
            return;
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return;
        }
        String rootName = root == null ? "" : root.trim();
        if (rootName.isEmpty() || !user.hasPermission(rootName, permission)) {
            throw new ForbiddenException("没有该共享目录的" + permissionLabel(permission) + "权限");
        }
    }

    /**
     * 路径级权限校验：按最长前缀子目录规则计算该路径的有效权限；未命中规则时沿用共享目录级权限。
     */
    public void requirePath(String root, String path, RootPermission permission) {
        if (!authService.isEnabled()) {
            return;
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return;
        }
        String rootName = root == null ? "" : root.trim();
        String normalized = AuthUser.normalizePath(path);
        if (rootName.isEmpty() || !user.hasPermission(rootName, normalized, permission)) {
            throw new ForbiddenException("没有该路径的" + permissionLabel(permission) + "权限");
        }
    }

    /**
     * 目录整体操作（删除/重命名/移动/复制/打包）的权限校验：要求该路径本身拥有权限，
     * 且其下所有子目录规则也都授予同一权限，避免通过整体操作绕过子目录限制。
     */
    public void requirePathTree(String root, String path, RootPermission permission) {
        requirePath(root, path, permission);
        if (!authService.isEnabled()) {
            return;
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return;
        }
        String rootName = root == null ? "" : root.trim();
        String normalized = AuthUser.normalizePath(path);
        Map<String, Integer> rules = user.pathPermissions().get(rootName);
        if (rules == null || rules.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Integer> rule : rules.entrySet()) {
            String prefix = rule.getKey();
            if (prefix.isEmpty() || prefix.equals(normalized)) {
                continue;
            }
            if (normalized.isEmpty() || prefix.startsWith(normalized + "/")) {
                if (!permission.granted(rule.getValue())) {
                    throw new ForbiddenException("该目录包含受限子目录规则，无法整体执行"
                            + permissionLabel(permission) + "操作");
                }
            }
        }
    }

    /** 浏览/列目录入口校验：目录本身可读，或存在可读子目录规则（用于逐级进入被授权子目录）。 */
    public void requireBrowse(String root, String path) {
        if (!authService.isEnabled()) {
            return;
        }
        String rootName = root == null ? "" : root.trim();
        if (!canBrowsePath(rootName, path, true)) {
            throw new ForbiddenException(rootName.isEmpty()
                    ? "没有该共享目录的读取权限" : "没有该路径的读取权限");
        }
    }

    public boolean hasRootPermission(String root, RootPermission permission) {
        if (!authService.isEnabled()) {
            return true;
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return true;
        }
        return root != null && user.hasPermission(root.trim(), permission);
    }

    /** 指定路径是否拥有某权限（按子目录规则覆盖计算）。 */
    public boolean hasPathPermission(String root, String path, RootPermission permission) {
        if (!authService.isEnabled()) {
            return true;
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return true;
        }
        return root != null && user.hasPermission(root.trim(), AuthUser.normalizePath(path), permission);
    }

    /**
     * 浏览/列目录时的可见性：路径本身可读，或该路径下存在可读的子目录规则（用于逐级进入被授权的子目录）。
     * 文件路径没有下级，仅当本身可读时可见。
     */
    public boolean canBrowsePath(String root, String path, boolean directory) {
        if (!authService.isEnabled()) {
            return true;
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return true;
        }
        if (root == null || root.isBlank()) {
            return false;
        }
        String rootName = root.trim();
        String normalized = AuthUser.normalizePath(path);
        if (user.hasPermission(rootName, normalized, RootPermission.READ)) {
            return true;
        }
        if (!directory) {
            return false;
        }
        Map<String, Integer> rules = user.pathPermissions().get(rootName);
        if (rules == null || rules.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, Integer> rule : rules.entrySet()) {
            String prefix = rule.getKey();
            boolean descendant = !prefix.isEmpty()
                    && (normalized.isEmpty() || prefix.startsWith(normalized + "/"));
            if (descendant && RootPermission.READ.granted(rule.getValue())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 返回当前用户拥有指定权限的共享目录集合（含仅通过子目录规则获得权限的目录）；返回 null 表示不限制。
     */
    public Set<String> rootsWithPermission(RootPermission permission) {
        if (!authService.isEnabled()) {
            return null;
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return null;
        }
        Set<String> roots = new LinkedHashSet<>();
        for (Map.Entry<String, Integer> entry : user.rootPermissions().entrySet()) {
            if (permission.granted(entry.getValue())) {
                roots.add(entry.getKey());
            }
        }
        for (Map.Entry<String, Map<String, Integer>> entry : user.pathPermissions().entrySet()) {
            for (Integer mask : entry.getValue().values()) {
                if (mask != null && permission.granted(mask)) {
                    roots.add(entry.getKey());
                    break;
                }
            }
        }
        return Collections.unmodifiableSet(roots);
    }

    public List<String> permissionNames(String root) {
        if (!authService.isEnabled()) {
            return RootPermission.names(RootPermission.allMask());
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return RootPermission.names(RootPermission.allMask());
        }
        String rootName = root == null ? "" : root.trim();
        int mask = user.rootPermissions().getOrDefault(rootName, 0);
        return RootPermission.names(mask);
    }

    public Map<String, List<String>> currentUserRootPermissions() {
        if (!authService.isEnabled()) {
            return Map.of();
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return Map.of();
        }
        Map<String, List<String>> result = new java.util.LinkedHashMap<>();
        for (Map.Entry<String, Integer> entry : user.rootPermissions().entrySet()) {
            result.put(entry.getKey(), RootPermission.names(entry.getValue()));
        }
        return result;
    }

    private static String permissionLabel(RootPermission permission) {
        return switch (permission) {
            case READ -> "读取";
            case WRITE -> "写入";
            case DELETE -> "删除";
        };
    }
}
