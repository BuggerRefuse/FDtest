package com.fdtest.platform.scenario;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Map;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ScenarioMeta(
        String id,
        String name,
        String category,
        String owasp,
        Map<String, String> techStack,
        String compose,
        String appService,
        Integer appPort,
        String memoryLimit,
        String flagType,
        String verifyPath,
        String difficulty,
        String hint,
        Integer timeoutMinutes) {
}