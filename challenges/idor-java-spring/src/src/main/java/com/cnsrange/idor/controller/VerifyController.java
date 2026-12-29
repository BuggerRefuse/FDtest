package com.cnsrange.idor.controller;

import com.cnsrange.idor.service.FlagService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 通关校验：仅比较提交值与运行时 Flag，只返回 {@code {"passed": true|false}}，绝不回显期望值。
 *
 * <p>请求体按原始文本读取，任何非法 JSON、缺失、空值或非字符串 {@code flag} 都统一返回 passed=false，
 * 不把解析异常或期望值暴露给调用方。</p>
 */
@RestController
public class VerifyController {

    private final ObjectMapper objectMapper;
    private final FlagService flagService;

    public VerifyController(ObjectMapper objectMapper, FlagService flagService) {
        this.objectMapper = objectMapper;
        this.flagService = flagService;
    }

    @PostMapping("/verify")
    public ResponseEntity<Map<String, Object>> verify(@RequestBody(required = false) String body) {
        String submitted = extractFlag(body);
        if (submitted == null) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("passed", false));
        }

        String expected = flagService.expectedFlag();
        if (expected == null || expected.isEmpty()) {
            return ResponseEntity.status(503).cacheControl(CacheControl.noStore()).body(Map.of("passed", false));
        }

        boolean passed = constantTimeEquals(submitted, expected);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("passed", passed));
    }

    private String extractFlag(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root == null || !root.isObject()) {
                return null;
            }
            JsonNode flagNode = root.get("flag");
            if (flagNode == null || !flagNode.isTextual()) {
                return null;
            }
            String value = flagNode.asText();
            if (value.isBlank()) {
                return null;
            }
            return value.trim();
        } catch (IOException ex) {
            return null;
        }
    }

    /** 对两份输入取 SHA-256 后做恒定时间比较，避免直接比较明文长度/前缀。 */
    private boolean constantTimeEquals(String left, String right) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] leftHash = digest.digest(left.getBytes(StandardCharsets.UTF_8));
            byte[] rightHash = digest.digest(right.getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(leftHash, rightHash);
        } catch (NoSuchAlgorithmException ex) {
            return false;
        }
    }
}
