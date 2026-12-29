package com.fdtest.scheduler.catalog;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ScenarioMeta(
        String id,
        String compose,
        String appService,
        Integer appPort,
        Integer timeoutMinutes,
        String verifyPath) {

    public boolean isValid() {
        return id != null && !id.isBlank()
                && compose != null && !compose.isBlank()
                && appService != null && !appService.isBlank()
                && appPort != null && appPort >= 1 && appPort <= 65535
                && timeoutMinutes != null && timeoutMinutes >= 1
                && verifyPath != null && verifyPath.startsWith("/");
    }
}