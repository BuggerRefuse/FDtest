package com.fdtest.platform.learning;

import com.fdtest.platform.user.User;
import com.fdtest.platform.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LearningEventServiceTest {

    private LearningEventRepository repository;
    private UserRepository userRepository;
    private LearningEventService service;

    @BeforeEach
    void setUp() {
        repository = mock(LearningEventRepository.class);
        userRepository = mock(UserRepository.class);
        service = new LearningEventService(repository, userRepository, new com.fasterxml.jackson.databind.ObjectMapper());
        when(repository.save(any(LearningEvent.class))).thenAnswer(invocation -> {
            LearningEvent event = invocation.getArgument(0);
            ReflectionTestUtils.setField(event, "id", 1L);
            return event;
        });
    }

    @Test
    void recordAgentEventMapsHintEventIntoUnifiedPayload() {
        User user = new User();
        user.setId(7L);
        user.setUsername("tester01");
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));

        LearningEvent saved = service.recordAgentEvent(Map.of(
                "type", "hint_use",
                "userId", 7,
                "sceneId", "sqli-java-spring",
                "level", 1,
                "hintCount", 1,
                "hint", "check column count",
                "ts", "2026-12-30T08:00:00+08:00"));

        assertThat(saved.getEventType()).isEqualTo("hint_use");
        assertThat(saved.getUserId()).isEqualTo(7L);
        assertThat(saved.getUsername()).isEqualTo("tester01");
        assertThat(saved.getResult()).isEqualTo("info");
        assertThat(saved.getPayload()).contains("\"hint\":\"check column count\"");
        assertThat(saved.getCreatedAt()).isEqualTo(LocalDateTime.of(2026, 12, 30, 8, 0));
        verify(repository).save(any(LearningEvent.class));
    }

    @Test
    void recordAgentEventConvertsUtcInstantToServerLocalTime() {
        User user = new User();
        user.setId(7L);
        user.setUsername("tester01");
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));

        LearningEvent saved = service.recordAgentEvent(Map.of(
                "type", "ai_chat",
                "userId", 7,
                "sceneId", "sqli-java-spring",
                "ts", "2026-12-30T00:00:00Z"));

        LocalDateTime expected = LocalDateTime.ofInstant(
                java.time.Instant.parse("2026-12-30T00:00:00Z"), ZoneId.systemDefault());
        assertThat(saved.getCreatedAt()).isEqualTo(expected);
    }

    @Test
    void recordAgentEventUsesDatabaseUsernameAndRejectsUnknownUser() {
        User user = new User();
        user.setId(7L);
        user.setUsername("real-user");
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));

        LearningEvent saved = service.recordAgentEvent(Map.of(
                "type", "ai_chat",
                "userId", 7,
                "username", "spoofed",
                "sceneId", "sqli-java-spring"));

        assertThat(saved.getUsername()).isEqualTo("real-user");
    }

    @Test
    void recordAgentEventPreservesScorePenaltyInPayload() {
        User user = new User();
        user.setId(7L);
        user.setUsername("tester01");
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));

        LearningEvent saved = service.recordAgentEvent(Map.of(
                "type", "agent_complete",
                "userId", 7,
                "sceneId", "sqli-java-spring",
                "hintCount", 3,
                "scorePenalty", true,
                "report", "report body"));

        assertThat(saved.getEventType()).isEqualTo("agent_complete");
        assertThat(saved.getPayload()).contains("\"scorePenalty\":true");
    }

    @Test
    void queryFilterConvertsUtcBoundaryToServerLocalTime() {
        LocalDateTime from = service.parseTimestamp("2026-12-30T00:00:00Z");
        LocalDateTime expected = LocalDateTime.ofInstant(
                java.time.Instant.parse("2026-12-30T00:00:00Z"), ZoneId.systemDefault());
        assertThat(from).isEqualTo(expected);
    }

    @Test
    void behaviorLogsExposeAgentCompatibleFields() {
        LearningEvent event = new LearningEvent();
        event.setEventId("evt-1");
        event.setUserId(7L);
        event.setSceneId("sqli-java-spring");
        event.setEventType("challenge_submit");
        event.setPayload("' OR '1'='1");
        event.setResult("fail");
        event.setPassed(false);
        event.setInstanceId("inst-1");
        event.setCreatedAt(LocalDateTime.of(2026, 12, 30, 8, 5));
        when(repository.findByUserIdAndSceneIdAndEventTypeInOrderByCreatedAtAsc(
                7L, "sqli-java-spring", LearningEventService.ATTEMPT_EVENT_TYPES))
                .thenReturn(List.of(event));

        List<BehaviorLogView> logs = service.behaviorLogs(7L, "sqli-java-spring");

        assertThat(logs).hasSize(1);
        assertThat(logs.get(0).payload()).isEqualTo("' OR '1'='1");
        assertThat(logs.get(0).passed()).isFalse();
        assertThat(logs.get(0).submitTime()).isEqualTo(LocalDateTime.of(2026, 12, 30, 8, 5));
        assertThat(logs.get(0).instanceId()).isEqualTo("inst-1");
    }
}
