package com.cnsrange.ssrf.controller;

import com.cnsrange.ssrf.service.FlagStore;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;

/**
 * 通关校验：只比较提交值与 Redis 中的期望 Flag，不回显期望值。
 * 期望 Flag 从内网 Redis 读取（应用进程环境中已无 FLAG 变量）。
 */
@RestController
public class VerifyController {

    private final FlagStore flagStore;

    public VerifyController(FlagStore flagStore) {
        this.flagStore = flagStore;
    }

    @PostMapping("/verify")
    public ResponseEntity<Map<String, Object>> verify(
            @RequestBody(required = false) Map<String, Object> body) {
        String submitted = null;
        if (body != null) {
            Object raw = body.get("flag");
            if (raw instanceof String value) {
                submitted = value.trim();
            }
        }
        if (submitted == null || submitted.isEmpty()) {
            return ResponseEntity.ok(Map.of("passed", false));
        }

        String expected = flagStore.currentFlag();
        if (expected == null || expected.isEmpty()) {
            return ResponseEntity.status(503).body(Map.of(
                    "passed", false,
                    "error", "校验服务暂不可用，请稍后重试"
            ));
        }

        boolean passed = constantTimeEquals(submitted, expected);
        return ResponseEntity.ok(Map.of("passed", passed));
    }

    /** 对两份输入取 SHA-256 后做恒定时间比较，避免直接比较明文长度/前缀。 */
    private boolean constantTimeEquals(String left, String right) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] leftHash = digest.digest(left.getBytes(StandardCharsets.UTF_8));
            byte[] rightHash = digest.digest(right.getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(leftHash, rightHash);
        } catch (NoSuchAlgorithmException e) {
            return false;
        }
    }
}
