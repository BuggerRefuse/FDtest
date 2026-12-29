package com.fdtest.platform.instance;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record SchedulerInstance(
        @JsonProperty("instance_id") String instanceId,
        @JsonProperty("scene_id") String sceneId,
        @JsonProperty("access_url") String accessUrl,
        String status,
        @JsonProperty("created_at") String createdAt,
        @JsonProperty("expires_at") String expiresAt) {
}