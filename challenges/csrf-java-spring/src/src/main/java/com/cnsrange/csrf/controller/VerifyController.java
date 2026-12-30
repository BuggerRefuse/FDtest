package com.cnsrange.csrf.controller;

import com.cnsrange.csrf.service.FlagStore;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 平台统一的通关校验接口，只返回布尔值，不回显期望 Flag。 */
@RestController
public class VerifyController {

    private final ObjectMapper objectMapper;
    private final FlagStore flagStore;

    public VerifyController(ObjectMapper objectMapper, FlagStore flagStore) {
        this.objectMapper = objectMapper;
        this.flagStore = flagStore;
    }

    @RequestMapping(value = "/verify", method = {RequestMethod.GET, RequestMethod.POST})
    public ResponseEntity<Map<String, Object>> verify(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).body(Map.of("passed", false));
        }
        boolean passed = false;
        try {
            JsonNode root = objectMapper.readTree(request.getInputStream());
            JsonNode flag = root == null ? null : root.get("flag");
            if (flag != null && flag.isTextual()) {
                passed = flagStore.verify(flag.textValue());
            }
        } catch (Exception ignored) {
            // 畸形 JSON、缺失请求体或读取失败统一按未通过处理。
        }
        return ResponseEntity.ok(Map.of("passed", passed));
    }
}
