package com.fdtest.platform.learning;

import com.fdtest.platform.common.ApiResponse;
import com.fdtest.platform.common.PageResult;
import com.fdtest.platform.instance.Actor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
public class LearningEventController {

    private final LearningEventService service;

    public LearningEventController(LearningEventService service) {
        this.service = service;
    }

    @GetMapping("/api/logs")
    public ApiResponse<PageResult<LearningEventView>> logs(
            @RequestParam(required = false) Long userId,
            @RequestParam(required = false) String sceneId,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            Authentication authentication) {
        Actor actor = Actor.from(authentication);
        boolean admin = "ADMIN".equalsIgnoreCase(actor.role());
        return ApiResponse.ok(service.search(actor.id(), admin, userId, sceneId, eventType, result,
                from, to, page, size));
    }

    @GetMapping("/api/agent/behavior-logs")
    public ApiResponse<List<BehaviorLogView>> behaviorLogs(
            @RequestParam(required = false) String sceneId,
            Authentication authentication) {
        Actor actor = Actor.from(authentication);
        return ApiResponse.ok(service.behaviorLogs(actor.id(), sceneId));
    }

    @GetMapping("/internal/behavior-logs")
    public ApiResponse<List<BehaviorLogView>> internalBehaviorLogs(
            @RequestParam Long userId,
            @RequestParam(required = false) String sceneId) {
        return ApiResponse.ok(service.behaviorLogs(userId, sceneId));
    }

    @PostMapping("/internal/agent-events")
    public ApiResponse<LearningEventView> internalEvents(@RequestBody Map<String, Object> body) {
        LearningEvent saved = service.recordAgentEvent(body);
        return ApiResponse.ok(service.toView(saved));
    }
}