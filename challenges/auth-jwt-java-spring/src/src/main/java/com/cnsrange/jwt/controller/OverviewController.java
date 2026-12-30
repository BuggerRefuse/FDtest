package com.cnsrange.jwt.controller;

import com.cnsrange.jwt.config.JwtAuthFilter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RestController;

/**
 * 值班概览接口：给控制台首页提供静态示例数据（与漏洞无关的业务数据，不含任何秘密）。
 */
@RestController
public class OverviewController {

    @GetMapping("/api/overview")
    public ResponseEntity<Map<String, Object>> overview(
            @RequestAttribute(name = JwtAuthFilter.ATTR_SUBJECT, required = false) String subject,
            @RequestAttribute(name = JwtAuthFilter.ATTR_ROLE, required = false) String role) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("viewer", Map.of("username", subject == null ? "" : subject, "role", role == null ? "" : role));
        body.put("services", List.of(
                Map.of("name", "网关 Lumen-GW", "status", "UP", "latencyMs", 12),
                Map.of("name", "计费对账服务", "status", "UP", "latencyMs", 48),
                Map.of("name", "消息队列 MQ-2", "status", "DEGRADED", "latencyMs", 210)
        ));
        body.put("alerts", List.of(
                Map.of("time", "09:12", "level", "warning", "text", "MQ-2 消费者堆积 1,204 条，已通知值班"),
                Map.of("time", "08:40", "level", "info", "text", "计费对账批量任务 #B-2291 完成，耗时 3m12s"),
                Map.of("time", "07:55", "level", "info", "text", "Lumen-GW 证书链检查通过，剩余有效期 62 天")
        ));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}