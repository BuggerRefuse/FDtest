package com.cnsrange.sqli.controller;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 通关校验接口与健康检查。
 *
 * <p>POST /verify  body: {"flag": "..."}  →  {"passed": true|false}</p>
 *
 * <p>期望的 flag 不写死在代码里：应用镜像启动时从环境变量 FLAG 读取，
 * 由 entrypoint 自举写入 MySQL 的 secret_flags 表；/verify 每次从数据库读取当前值做恒定时间比较。</p>
 */
@RestController
public class VerifyController {

    private final JdbcTemplate jdbcTemplate;

    public VerifyController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostMapping("/verify")
    public ResponseEntity<Map<String, Object>> verify(@RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> result = new LinkedHashMap<>();

        Object raw = body == null ? null : body.get("flag");
        String submitted = raw instanceof String s ? s.trim() : null;

        String expected;
        try {
            expected = jdbcTemplate.queryForObject("SELECT flag FROM secret_flags WHERE id = 1", String.class);
        } catch (DataAccessException ex) {
            result.put("passed", false);
            result.put("error", "flag 尚未初始化或数据库不可用");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(result);
        }

        boolean passed = expected != null && submitted != null && !submitted.isEmpty()
                && MessageDigest.isEqual(
                        expected.trim().getBytes(StandardCharsets.UTF_8),
                        submitted.getBytes(StandardCharsets.UTF_8));
        result.put("passed", passed);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/healthz")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            result.put("status", "UP");
            result.put("db", "UP");
            return ResponseEntity.ok(result);
        } catch (DataAccessException ex) {
            result.put("status", "DOWN");
            result.put("db", "DOWN");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(result);
        }
    }
}
