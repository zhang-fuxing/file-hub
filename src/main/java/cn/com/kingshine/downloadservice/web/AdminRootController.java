package cn.com.kingshine.downloadservice.web;

import cn.com.kingshine.downloadservice.config.RootPathRegistry;
import cn.com.kingshine.downloadservice.exception.InvalidDownloadRequestException;
import cn.com.kingshine.downloadservice.service.RootManagementService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 共享目录管理接口：列出静态/动态目录，动态目录支持新增、修改、删除（无认证，仅用于内网/受信任环境）。
 */
@RestController
@RequestMapping("/api/admin/roots")
public class AdminRootController {

    private final RootPathRegistry rootPathRegistry;
    private final RootManagementService rootManagementService;

    public AdminRootController(RootPathRegistry rootPathRegistry, RootManagementService rootManagementService) {
        this.rootPathRegistry = rootPathRegistry;
        this.rootManagementService = rootManagementService;
    }

    @GetMapping
    public List<RootPathRegistry.RootInfo> roots() {
        return rootPathRegistry.rootInfos();
    }

    @GetMapping("/options")
    public RootManagementService.RootOptions options() {
        return rootManagementService.options();
    }

    @PostMapping
    public ResponseEntity<RootManagementService.RootChangeResult> add(
            @RequestBody(required = false) CreateRootRequest request) {
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        RootManagementService.RootChangeResult result =
                rootManagementService.add(request.name(), request.path(), request.missingPolicy());
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @PutMapping("/{name}")
    public RootManagementService.RootChangeResult update(@PathVariable String name,
                                                         @RequestBody(required = false) UpdateRootRequest request) {
        if (request == null) {
            throw new InvalidDownloadRequestException("请求体不能为空");
        }
        return rootManagementService.update(name, request.path(), request.missingPolicy());
    }

    @DeleteMapping("/{name}")
    public RootManagementService.RootChangeResult delete(@PathVariable String name) {
        return rootManagementService.delete(name);
    }

    public record CreateRootRequest(String name, String path, String missingPolicy) {
    }

    public record UpdateRootRequest(String path, String missingPolicy) {
    }
}