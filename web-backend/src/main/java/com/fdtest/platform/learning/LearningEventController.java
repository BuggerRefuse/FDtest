package com.fdtest.platform.learning;

import com.fdtest.platform.common.ApiResponse;
import com.fdtest.platform.common.PageResult;
import com.fdtest.platform.instance.Actor;
import com.fdtest.platform.common.BusinessException;
import com.fdtest.platform.progress.ProgressService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class LearningEventController {

    private final LearningEventService service;
    private final ProgressService progressService;
    private final String internalToken;

    public LearningEventController(LearningEventService service,
                                   ProgressService progressService,
                                   @Value("${app.internal.token:fdtest-internal-dev-token}") String internalToken) {
        this.service = service;
        this.progressService = progressService;
        this.internalToken = internalToken;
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

    @PostMapping("/api/logs/page-view")
    public ApiResponse<LearningEventView> pageView(
            @RequestBody Map<String, Object> body,
            Authentication authentication) {
        Actor actor = Actor.from(authentication);
        if (body == null) {
            throw new BusinessException(400, "request body is required");
        }
        String sceneId = stringValue(body.get("sceneId"));
        if (sceneId == null || sceneId.isBlank()) {
            throw new BusinessException(400, "sceneId is required");
        }
        sceneId = sceneId.trim();
        if (sceneId.length() > 64) {
            throw new BusinessException(400, "sceneId is too long");
        }
        String path = stringValue(body.get("path"));
        if (path != null && path.length() > 255) {
            path = path.substring(0, 255);
        }
        int dwellSeconds = parseDwellSeconds(body.get("dwellSeconds"));
        if (dwellSeconds > 0) {
            progressService.addSceneTime(actor.id(), sceneId, dwellSeconds);
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("path", path == null ? "" : path);
        payload.put("dwellSeconds", dwellSeconds);
        LearningEvent saved = service.record(
                actor.id(), actor.username(), sceneId, "page_view", payload,
                "info", null, null, "frontend", null, null);
        return ApiResponse.ok(service.toView(saved));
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
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestParam Long userId,
            @RequestParam(required = false) String sceneId) {
        requireInternalToken(token);
        return ApiResponse.ok(service.behaviorLogs(userId, sceneId));
    }

    @PostMapping("/internal/agent-events")
    public ApiResponse<LearningEventView> internalEvents(
            @RequestHeader(value = "X-Internal-Token", required = false) String token,
            @RequestBody Map<String, Object> body) {
        requireInternalToken(token);
        LearningEvent saved = service.recordAgentEvent(body);
        if ("agent_complete".equals(saved.getEventType()) && penaltyEnabled(body.get("scorePenalty"))
                && saved.getSceneId() != null && !saved.getSceneId().isBlank()) {
            progressService.applyAgentCompletionPenalty(saved.getUserId(), saved.getSceneId());
        }
        return ApiResponse.ok(service.toView(saved));
    }

    private boolean penaltyEnabled(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof Boolean flag) {
            return flag;
        }
        return !"false".equalsIgnoreCase(String.valueOf(value).trim());
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private int parseDwellSeconds(Object value) {
        if (value == null) {
            return 0;
        }
        try {
            double parsed = value instanceof Number number
                    ? number.doubleValue()
                    : Double.parseDouble(String.valueOf(value).trim());
            if (!Double.isFinite(parsed) || parsed <= 0) {
                return 0;
            }
            return (int) Math.min(Math.round(parsed), ProgressService.MAX_SCENE_TIME_PER_REPORT);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private void requireInternalToken(String token) {
        if (token == null || !MessageDigest.isEqual(
                token.getBytes(StandardCharsets.UTF_8),
                internalToken.getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(403, "invalid internal token");
        }
    }
}
