package com.fdtest.platform.admin;

import com.fdtest.platform.audit.AuditService;
import com.fdtest.platform.common.ApiResponse;
import com.fdtest.platform.common.BusinessException;
import com.fdtest.platform.instance.Actor;
import com.fdtest.platform.instance.ChallengeInstance;
import com.fdtest.platform.instance.ChallengeInstanceRepository;
import com.fdtest.platform.instance.SchedulerClient;
import com.fdtest.platform.learning.LearningEventRepository;
import com.fdtest.platform.progress.ChallengeProgressRepository;
import com.fdtest.platform.user.UserRepository;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/resources")
public class AdminResourceController {

    private final JdbcTemplate jdbcTemplate;
    private final StringRedisTemplate stringRedisTemplate;
    private final UserRepository userRepository;
    private final ChallengeInstanceRepository instanceRepository;
    private final ChallengeProgressRepository progressRepository;
    private final LearningEventRepository learningEventRepository;
    private final AuditService auditService;
    private final SchedulerClient schedulerClient;

    public AdminResourceController(JdbcTemplate jdbcTemplate, StringRedisTemplate stringRedisTemplate,
                                   UserRepository userRepository, ChallengeInstanceRepository instanceRepository,
                                   ChallengeProgressRepository progressRepository,
                                   LearningEventRepository learningEventRepository, AuditService auditService,
                                   SchedulerClient schedulerClient) {
        this.jdbcTemplate = jdbcTemplate;
        this.stringRedisTemplate = stringRedisTemplate;
        this.userRepository = userRepository;
        this.instanceRepository = instanceRepository;
        this.progressRepository = progressRepository;
        this.learningEventRepository = learningEventRepository;
        this.auditService = auditService;
        this.schedulerClient = schedulerClient;
    }

    @GetMapping
    public ApiResponse<Map<String, Object>> overview(Authentication authentication) {
        Actor actor = Actor.from(authentication);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("generatedAt", LocalDateTime.now());
        data.put("database", Map.of("status", checkDatabase() ? "UP" : "DOWN"));
        data.put("redis", Map.of("status", checkRedis() ? "UP" : "DOWN"));
        data.put("users", Map.of(
                "total", safeCount(userRepository::count),
                "admins", safeCount(() -> userRepository.countByRole("ADMIN"))));
        data.put("progress", Map.of(
                "records", safeCount(progressRepository::count),
                "solved", safeCount(progressRepository::countBySolvedTrue)));
        data.put("events", Map.of("total", safeCount(learningEventRepository::count)));
        data.put("auditLogs", Map.of("total", safeCount(auditService::count)));
        data.put("instances", localInstanceStats());
        data.put("scheduler", schedulerStats(actor));
        return ApiResponse.ok(data);
    }

    private Map<String, Object> localInstanceStats() {
        List<ChallengeInstance> all = instanceRepository.findAll();
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (String status : List.of("running", "starting", "failed", "expired", "stopped")) {
            byStatus.put(status, 0L);
        }
        for (ChallengeInstance instance : all) {
            String status = instance.getStatus() == null ? "unknown" : instance.getStatus();
            byStatus.merge(status, 1L, Long::sum);
        }
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("localTotal", all.size());
        stats.put("byStatus", byStatus);
        return stats;
    }

    private Map<String, Object> schedulerStats(Actor actor) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            Map<String, Object> stats = schedulerClient.stats(actor);
            result.put("available", true);
            result.putAll(stats);
        } catch (BusinessException ex) {
            result.put("available", false);
            result.put("error", ex.getMessage());
            result.put("totalInstances", 0);
            result.put("activeInstances", 0);
            result.put("instances", List.of());
            result.put("containers", List.of());
        }
        return result;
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