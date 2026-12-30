package com.fdtest.platform.learning;

import java.time.LocalDateTime;

public record BehaviorLogView(
        String eventId,
        String eventType,
        String sceneId,
        Object payload,
        boolean passed,
        String result,
        LocalDateTime submitTime,
        String instanceId
) {
}