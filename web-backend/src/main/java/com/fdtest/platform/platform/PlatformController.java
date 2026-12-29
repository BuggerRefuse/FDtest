package com.fdtest.platform.platform;

import com.fdtest.platform.audit.AuditService;
import com.fdtest.platform.common.ApiResponse;
import com.fdtest.platform.user.UserRepository;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/platform")
public class PlatformController {

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate stringRedisTemplate;
    private final UserRepository userRepository;
    private final AuditService auditService;

    public PlatformController(JdbcTemplate jdbcTemplate, StringRedisTemplate stringRedisTemplate,
                              UserRepository userRepository, AuditService auditService) {
        this.jdbcTemplate = jdbcTemplate;
        this.stringRedisTemplate = stringRedisTemplate;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("name", "FDtest Platform");
        data.put("version", "0.1.0");
        data.put("time", LocalDateTime.now());
        data.put("database", checkDatabase());
        data.put("redis", checkRedis());
        data.put("userCount", safeCount(userRepository::count));
        data.put("auditCount", safeCount(auditService::count));
        return ApiResponse.ok(data);
    }

    private boolean checkDatabase() {
        try {
            Integer value = jdbcTemplate.queryForObject("select 1", Integer.class);
            return value != null && value == 1;
        } catch (Exception ex) {
            return false;
        }
    }

    private boolean checkRedis() {
        try {
            String pong = stringRedisTemplate.execute((RedisCallback<String>) connection -> connection.ping());
            return "PONG".equalsIgnoreCase(pong);
        } catch (Exception ex) {
            return false;
        }
    }

    private long safeCount(CountSupplier supplier) {
        try {
            return supplier.get();
        } catch (Exception ex) {
            return 0L;
        }
    }

    @FunctionalInterface
    private interface CountSupplier {
        long get();
    }
}
