package com.fdtest.platform.learning;

import com.fdtest.platform.progress.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LearningEventControllerTest {

    private LearningEventService service;
    private ProgressService progressService;
    private LearningEventController controller;

    @BeforeEach
    void setUp() {
        service = mock(LearningEventService.class);
        progressService = mock(ProgressService.class);
        controller = new LearningEventController(service, progressService, "internal-token");
    }

    @Test
    void agentCompleteEventAppliesScenePenalty() {
        Map<String, Object> body = Map.of(
                "type", "agent_complete",
                "userId", 7,
                "sceneId", "sqli-java-spring",
                "scorePenalty", true);
        when(service.recordAgentEvent(body)).thenReturn(savedEvent("agent_complete"));

        controller.internalEvents("internal-token", body);

        verify(progressService).applyAgentCompletionPenalty(7L, "sqli-java-spring");
    }

    @Test
    void agentCompleteEventWithoutPenaltyFlagSkipsDeduction() {
        Map<String, Object> body = new HashMap<>(Map.of(
                "type", "agent_complete",
                "userId", 7,
                "sceneId", "sqli-java-spring"));
        body.put("scorePenalty", false);
        when(service.recordAgentEvent(anyMap())).thenReturn(savedEvent("agent_complete"));

        controller.internalEvents("internal-token", body);

        verify(progressService, never()).applyAgentCompletionPenalty(7L, "sqli-java-spring");
    }

    @Test
    void pageViewRecordsEventAndAddsSceneTime() {
        Authentication auth = mock(Authentication.class);
        when(auth.getDetails()).thenReturn(7L);
        when(auth.getName()).thenReturn("tester01");
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_USER"))).when(auth).getAuthorities();
        Map<String, Object> body = Map.of(
                "sceneId", "sqli-java-spring",
                "dwellSeconds", 45,
                "path", "/scenarios?scene=sqli-java-spring");
        when(service.record(eq(7L), eq("tester01"), eq("sqli-java-spring"), eq("page_view"),
                any(), eq("info"), isNull(), isNull(), eq("frontend"), isNull(), isNull()))
                .thenReturn(savedEvent("page_view"));

        controller.pageView(body, auth);

        verify(progressService).addSceneTime(7L, "sqli-java-spring", 45);
        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(service).record(eq(7L), eq("tester01"), eq("sqli-java-spring"), eq("page_view"),
                payloadCaptor.capture(), eq("info"), isNull(), isNull(),
                eq("frontend"), isNull(), isNull());
        Map<?, ?> payload = (Map<?, ?>) payloadCaptor.getValue();
        assertThat(payload.get("dwellSeconds")).isEqualTo(45);
        assertThat(payload.get("path")).isEqualTo("/scenarios?scene=sqli-java-spring");
    }

    @Test
    void nonCompleteEventDoesNotApplyPenalty() {
        Map<String, Object> body = Map.of(
                "type", "hint_use",
                "userId", 7,
                "sceneId", "sqli-java-spring");
        when(service.recordAgentEvent(body)).thenReturn(savedEvent("hint_use"));

        controller.internalEvents("internal-token", body);

        verify(progressService, never()).applyAgentCompletionPenalty(7L, "sqli-java-spring");
    }

    private LearningEvent savedEvent(String type) {
        LearningEvent event = new LearningEvent();
        event.setEventType(type);
        event.setUserId(7L);
        event.setSceneId("sqli-java-spring");
        return event;
    }
}
