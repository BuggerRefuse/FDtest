package com.fdtest.platform.instance;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SchedulerVerifyResponse(boolean passed) {
}