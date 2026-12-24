package cn.com.kingshine.downloadservice.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

import java.net.URI;

/**
 * 将 /admin 入口转发到静态管理页面 index.html。
 * 页面资源使用相对路径，因此 /admin 必须先重定向到 /admin/；
 * 使用相对 Location 以兼容 Nginx 的 /download 前缀（无论是否剥离前缀都能跳到正确地址）。
 */
@Controller
public class AdminPageController {

    @GetMapping("/admin")
    public ResponseEntity<Void> adminRedirect() {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create("admin/"))
                .build();
    }

    @GetMapping("/admin/")
    public String adminIndex() {
        return "forward:/admin/index.html";
    }
}