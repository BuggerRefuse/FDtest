package com.cnsrange.csrf.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 容器健康检查，不包含任何管理员会话或 Flag 信息。 */
@RestController
public class HealthController {

    @GetMapping("/healthz")
    public Map<String, Object> health() {
        return Map.of("status", "UP", "service", "noticehub");
    }
}
