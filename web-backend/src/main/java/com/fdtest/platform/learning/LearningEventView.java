package com.fdtest.platform.learning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;

public record LearningEventView(
        String eventId,
        Long userId,
        String username,
        LocalDateTime timestamp,
        String eventType,
        String sceneId,
        String instanceId,
        Object payload,
        String result,
        Boolean passed,
        String source
) {

    public static LearningEventView from(LearningEvent event, ObjectMapper objectMapper) {
        return new LearningEventView(
                event.getEventId(),
                event.getUserId(),
                event.getUsername(),
                event.getCreatedAt(),
                event.getEventType(),
                event.getSceneId(),
                event.getInstanceId(),
                parsePayload(event.getPayload(), objectMapper),
                event.getResult(),
                event.getPassed(),
                event.getSource());
    }

    static Object parsePayload(String raw, ObjectMapper objectMapper) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if ((trimmed.startsWith("{") && trimmed.endsWith("}"))
                || (trimmed.startsWith("[") && trimmed.endsWith("]"))) {
            try {
                return objectMapper.readValue(trimmed, Object.class);
            } catch (JsonProcessingException ignored) {
                return raw;
            }
        }
        return raw;
    }
}