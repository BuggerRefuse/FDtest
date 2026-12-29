package com.cnsrange.jwt.controller;

import com.cnsrange.jwt.config.JwtAuthFilter;
import com.cnsrange.jwt.service.FlagService;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理接口：仅角色为 {@code ADMIN} 的令牌可以读取实例 Flag。
 *
 * <p>⚠ 故意保留的漏洞点：这里直接根据令牌里的 {@code role} 声明授权，而这个声明是否可信
 * 完全取决于 {@code JwtService.parse} 是否正确验签（见 {@code JwtService#parse} 的 alg=none 分支）。</p>
 */
@RestController
public class AdminController {

    private final FlagService flagService;

    public AdminController(FlagService flagService) {
        this.flagService = flagService;
    }

    @GetMapping("/api/admin/flag")
    public ResponseEntity<Map<String, Object>> adminFlag(
            @RequestAttribute(name = JwtAuthFilter.ATTR_ROLE, required = false) String role) {
        if (!"ADMIN".equals(role)) {
            return ResponseEntity.status(403)
                    .cacheControl(CacheControl.noStore())
                    .body(Map.of("error", "仅管理员可访问管理控制台。"));
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("flag", flagService.expectedFlag()));
    }
}