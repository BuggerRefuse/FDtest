package com.fdtest.platform.instance;

import java.time.LocalDateTime;

public record InstanceView(
        String instanceId,
        String sceneId,
        String status,
        String accessUrl,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        LocalDateTime expiresAt) {

    public static InstanceView from(ChallengeInstance instance) {
        return new InstanceView(
                instance.getInstanceId(), instance.getSceneId(), instance.getStatus(),
                instance.getAccessUrl(), instance.getCreatedAt(), instance.getUpdatedAt(),
                instance.getExpiresAt());
    }
}