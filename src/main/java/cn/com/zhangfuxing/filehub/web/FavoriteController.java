package cn.com.zhangfuxing.filehub.web;

import cn.com.zhangfuxing.filehub.auth.PermissionService;
import cn.com.zhangfuxing.filehub.auth.RootPermission;
import cn.com.zhangfuxing.filehub.exception.InvalidDownloadRequestException;
import cn.com.zhangfuxing.filehub.service.FavoriteService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 收藏 / 常用目录：GET 列表、POST 添加、DELETE 移除；认证开启时按登录用户隔离，并按共享目录 READ 权限过滤。
 */
@RestController
@RequestMapping("/api/admin/favorites")
public class FavoriteController {

    private final FavoriteService favoriteService;
    private final PermissionService permissionService;

    public FavoriteController(FavoriteService favoriteService, PermissionService permissionService) {
        this.favoriteService = favoriteService;
        this.permissionService = permissionService;
    }

    @GetMapping
    public List<FavoriteService.Favorite> list() {
        List<FavoriteService.Favorite> favorites =
                favoriteService.list(permissionService.rootsWithPermission(RootPermission.READ));
        if (!permissionService.isAuthEnabled()) {
            return favorites;
        }
        return favorites.stream()
                .filter(f -> permissionService.hasPathPermission(f.root(), f.path(), RootPermission.READ))
                .toList();
    }

    @PostMapping
    public FavoriteService.Favorite add(@RequestBody FavoriteRequest request) {
        if (request == null || request.root() == null || request.root().isBlank()
                || request.path() == null || request.path().isBlank()) {
            throw new InvalidDownloadRequestException("root 与 path 不能为空");
        }
        permissionService.requirePath(request.root().trim(), request.path(), RootPermission.READ);
        return favoriteService.add(request.root(), request.path());
    }

    @DeleteMapping
    public ResponseEntity<Void> remove(@RequestParam String root, @RequestParam String path) {
        permissionService.requirePath(root, path, RootPermission.READ);
        favoriteService.remove(root, path);
        return ResponseEntity.noContent().build();
    }

    public record FavoriteRequest(String root, String path) {
    }
}
