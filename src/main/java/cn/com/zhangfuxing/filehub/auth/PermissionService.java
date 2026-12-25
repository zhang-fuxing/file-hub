package cn.com.zhangfuxing.filehub.auth;

import cn.com.zhangfuxing.filehub.exception.ForbiddenException;
import cn.com.zhangfuxing.filehub.exception.ResourceNotFoundException;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    /**
     * 返回当前用户拥有指定权限的共享目录集合；返回 null 表示不限制（认证关闭或管理员）。
     */
    public Set<String> rootsWithPermission(RootPermission permission) {
        if (!authService.isEnabled()) {
            return null;
        }
        AuthUser user = authService.currentUser();
        if (user.isAdmin()) {
            return null;
        }
        Set<String> roots = new java.util.LinkedHashSet<>();
        for (Map.Entry<String, Integer> entry : user.rootPermissions().entrySet()) {
            if (permission.granted(entry.getValue())) {
                roots.add(entry.getKey());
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
        java.util.Map<String, List<String>> result = new java.util.LinkedHashMap<>();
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