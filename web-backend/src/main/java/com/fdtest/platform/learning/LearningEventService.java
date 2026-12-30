package com.fdtest.platform.learning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fdtest.platform.common.BusinessException;
import com.fdtest.platform.common.PageResult;
import com.fdtest.platform.instance.Actor;
import com.fdtest.platform.user.User;
import com.fdtest.platform.user.UserRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class LearningEventService {

    public static final Set<String> ATTEMPT_EVENT_TYPES = Set.of("challenge_submit", "flag_success");
    private static final Set<String> ALLOWED_AGENT_TYPES = Set.of("ai_chat", "hint_use", "agent_complete");
    private static final Set<String> ALLOWED_TYPES = Set.of(
            "challenge_submit", "flag_success", "ai_chat", "hint_use", "agent_complete",
            "page_view", "instance_launch", "instance_release");
    private static final Set<String> KNOWN_KEYS = Set.of(
            "eventId", "id", "ts", "timestamp", "type", "eventType", "userId", "user_id",
            "username", "sceneId", "scene_id", "instanceId", "instance_id", "result", "passed",
            "source", "payload");

    private final LearningEventRepository repository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    public LearningEventService(LearningEventRepository repository, UserRepository userRepository,
                                ObjectMapper objectMapper) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    public LearningEvent record(Long userId, String username, String sceneId, String eventType,
                                Object payload, String result, Boolean passed, String instanceId,
                                String source, LocalDateTime timestamp, String eventId) {
        String normalizedEventId = eventId == null || eventId.isBlank()
                ? "evt-" + UUID.randomUUID().toString().replace("-", "").substring(0, 16)
                : eventId.trim();
        if (normalizedEventId.length() > 64) {
            throw new BusinessException(400, "eventId is too long");
        }
        if (eventId != null && !eventId.isBlank() && repository.existsByEventId(normalizedEventId)) {
            throw new BusinessException(409, "event already exists");
        }
        LearningEvent event = new LearningEvent();
        event.setEventId(normalizedEventId);
        event.setUserId(userId);
        event.setUsername(username);
        event.setSceneId(sceneId);
        event.setEventType(eventType);
        event.setPayload(serializePayload(payload));
        event.setResult(result == null || result.isBlank() ? "info" : result);
        event.setPassed(passed);
        event.setInstanceId(instanceId);
        event.setSource(source == null ? "web-backend" : source);
        event.setCreatedAt(timestamp == null ? LocalDateTime.now() : timestamp);
        return repository.save(event);
    }

    public void recordChallengeSubmit(Actor actor, String sceneId, String instanceId, String flag, boolean passed) {
        String eventType = passed ? "flag_success" : "challenge_submit";
        record(actor.id(), actor.username(), sceneId, eventType, flag,
                passed ? "success" : "fail", passed, instanceId, "web-backend", null, null);
    }

    @SuppressWarnings("unchecked")
    public LearningEvent recordAgentEvent(Map<String, Object> body) {
        if (body == null || body.isEmpty()) {
            throw new BusinessException(400, "event body is required");
        }
        String type = firstString(body, "type", "eventType");
        if (type == null || !ALLOWED_AGENT_TYPES.contains(type)) {
            throw new BusinessException(400, "unsupported event type");
        }
        Long userId = firstLong(body, "userId", "user_id");
        if (userId == null || userId <= 0) {
            throw new BusinessException(400, "userId is required");
        }
        String sceneId = firstString(body, "sceneId", "scene_id");
        String instanceId = firstString(body, "instanceId", "instance_id");
        if (sceneId != null && sceneId.length() > 128) {
            throw new BusinessException(400, "sceneId is too long");
        }
        if (instanceId != null && instanceId.length() > 64) {
            throw new BusinessException(400, "instanceId is too long");
        }
        String username = userRepository.findById(userId)
                .map(User::getUsername)
                .orElseThrow(() -> new BusinessException(400, "user not found"));
        Boolean passed = body.get("passed") instanceof Boolean value ? value : null;
        String result = firstString(body, "result");
        if (result == null || result.isBlank()) {
            result = passed == null ? "info" : (passed ? "success" : "fail");
        }
        LocalDateTime timestamp = parseTimestamp(firstString(body, "ts", "timestamp"));
        String eventId = firstString(body, "eventId", "id");

        Map<String, Object> payload = new LinkedHashMap<>();
        Object explicitPayload = body.get("payload");
        if (explicitPayload != null) {
            payload.put("payload", explicitPayload);
        }
        for (Map.Entry<String, Object> entry : body.entrySet()) {
            if (!KNOWN_KEYS.contains(entry.getKey()) && entry.getValue() != null) {
                payload.put(entry.getKey(), entry.getValue());
            }
        }
        Object payloadValue = payload.isEmpty() ? null : payload;
        String source = firstString(body, "source");
        return record(userId, username, sceneId, type, payloadValue, result, passed, instanceId,
                source == null ? "agent-service" : source, timestamp, eventId);
    }

    public PageResult<LearningEventView> search(Long requesterId, boolean admin, Long userId, String sceneId,
                                                String eventType, String result, String from, String to,
                                                int page, int size) {
        Long effectiveUserId = admin ? userId : requesterId;
        if (eventType != null && !eventType.isBlank() && !ALLOWED_TYPES.contains(eventType.trim())) {
            throw new BusinessException(400, "unsupported event type");
        }
        LocalDateTime fromTime = parseQueryTime(from, false);
        LocalDateTime toTime = parseQueryTime(to, true);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 200);
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        Specification<LearningEvent> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (effectiveUserId != null) {
                predicates.add(cb.equal(root.get("userId"), effectiveUserId));
            }
            if (sceneId != null && !sceneId.isBlank()) {
                predicates.add(cb.equal(root.get("sceneId"), sceneId.trim()));
            }
            if (eventType != null && !eventType.isBlank()) {
                predicates.add(cb.equal(root.get("eventType"), eventType.trim()));
            }
            if (result != null && !result.isBlank()) {
                predicates.add(cb.equal(root.get("result"), result.trim()));
            }
            if (fromTime != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fromTime));
            }
            if (toTime != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), toTime));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        Page<LearningEvent> pageData = repository.findAll(spec, pageable);
        List<LearningEventView> items = pageData.getContent().stream()
                .map(event -> LearningEventView.from(event, objectMapper))
                .toList();
        return new PageResult<>(items, pageData.getTotalElements(), safePage, safeSize);
    }

    public LearningEventView toView(LearningEvent event) {
        return LearningEventView.from(event, objectMapper);
    }

    public List<BehaviorLogView> behaviorLogs(Long userId, String sceneId) {
        List<LearningEvent> events;
        if (sceneId == null || sceneId.isBlank()) {
            events = repository.findByUserIdAndEventTypeInOrderByCreatedAtAsc(userId, ATTEMPT_EVENT_TYPES);
        } else {
            events = repository.findByUserIdAndSceneIdAndEventTypeInOrderByCreatedAtAsc(
                    userId, sceneId.trim(), ATTEMPT_EVENT_TYPES);
        }
        return events.stream().map(this::toBehaviorLog).toList();
    }

    private BehaviorLogView toBehaviorLog(LearningEvent event) {
        boolean passed = Boolean.TRUE.equals(event.getPassed())
                || ("flag_success".equals(event.getEventType()) && "success".equals(event.getResult()));
        return new BehaviorLogView(
                event.getEventId(),
                event.getEventType(),
                event.getSceneId(),
                LearningEventView.parsePayload(event.getPayload(), objectMapper),
                passed,
                event.getResult(),
                event.getCreatedAt(),
                event.getInstanceId());
    }

    public LocalDateTime parseTimestamp(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            return LocalDateTime.parse(trimmed);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return OffsetDateTime.parse(trimmed).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
        }
        try {
            return LocalDateTime.ofInstant(Instant.parse(trimmed), ZoneId.systemDefault());
        } catch (DateTimeParseException ignored) {
        }
        throw new BusinessException(400, "invalid timestamp");
    }

    private LocalDateTime parseQueryTime(String value, boolean endOfDay) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            return LocalDateTime.parse(trimmed);
        } catch (DateTimeParseException ignored) {
        }
        try {
            return OffsetDateTime.parse(trimmed).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
        }
        try {
            LocalDate date = LocalDate.parse(trimmed);
            return endOfDay ? date.atTime(23, 59, 59) : date.atStartOfDay();
        } catch (DateTimeParseException ignored) {
        }
        throw new BusinessException(400, "invalid time filter");
    }

    private String serializePayload(Object payload) {
        if (payload == null) {
            return null;
        }
        if (payload instanceof String text) {
            return text;
        }
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException ex) {
            return String.valueOf(payload);
        }
    }

    private String firstString(Map<String, Object> body, String... keys) {
        for (String key : keys) {
            Object value = body.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value).trim();
            }
        }
        return null;
    }

    private Long firstLong(Map<String, Object> body, String... keys) {
        for (String key : keys) {
            Object value = body.get(key);
            if (value instanceof Number number) {
                return number.longValue();
            }
            if (value instanceof String text && !text.isBlank()) {
                try {
                    return Long.parseLong(text.trim());
                } catch (NumberFormatException ignored) {
                }
            }
        }
        return null;
    }
}
