package com.fdtest.platform.learning;

import com.fdtest.platform.progress.ProgressService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyMap;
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
