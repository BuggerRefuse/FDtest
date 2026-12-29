package com.cnsrange.ssrf.controller;

import com.cnsrange.ssrf.service.RedisClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 健康检查：应用与依赖的 Redis 均可用时返回 200 {"status":"UP"}，否则 503 {"status":"DOWN"}。
 * 响应中不包含 Redis 地址、Flag 或任何内部路径。
 */
@RestController
public class HealthController {

    private final RedisClient redisClient;

    public HealthController(RedisClient redisClient) {
        this.redisClient = redisClient;
    }

    @GetMapping("/healthz")
    public ResponseEntity<Map<String, Object>> health() {
        if (redisClient.ping()) {
            return ResponseEntity.ok(Map.of("status", "UP"));
        }
        return ResponseEntity.status(503).body(Map.of("status", "DOWN"));
    }
}
