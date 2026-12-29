package com.fdtest.platform.instance;

import com.fdtest.platform.audit.Audit;
import com.fdtest.platform.common.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

@RestController
@RequestMapping("/api")
public class InstanceController {

    private final InstanceService instanceService;

    public InstanceController(InstanceService instanceService) {
        this.instanceService = instanceService;
    }

    @Audit(action = "LAUNCH_SCENARIO", resource = "scenario")
    @PostMapping("/scenarios/{sceneId}/launch")
    public ApiResponse<InstanceView> launch(@PathVariable String sceneId, Authentication authentication) {
        return ApiResponse.ok(instanceService.launch(Actor.from(authentication), sceneId));
    }

    @GetMapping("/instances")
    public ApiResponse<List<InstanceView>> list(Authentication authentication) {
        return ApiResponse.ok(instanceService.list(Actor.from(authentication)));
    }

    @GetMapping("/instances/{instanceId}")
    public ApiResponse<InstanceView> get(@PathVariable String instanceId, Authentication authentication) {
        return ApiResponse.ok(instanceService.get(Actor.from(authentication), instanceId));
    }

    @Audit(action = "RELEASE_INSTANCE", resource = "instance")
    @DeleteMapping("/instances/{instanceId}")
    public ApiResponse<InstanceView> release(@PathVariable String instanceId, Authentication authentication) {
        return ApiResponse.ok(instanceService.release(Actor.from(authentication), instanceId));
    }

    @PostMapping("/instances/{instanceId}/access")
    public ResponseEntity<ApiResponse<InstanceAccessView>> access(@PathVariable String instanceId,
                                                                   Authentication authentication,
                                                                   HttpServletRequest request) {
        InstanceView instance = instanceService.prepareAccess(Actor.from(authentication), instanceId);
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        String token = authorization == null ? "" : authorization.substring(7);
        Duration maxAge = Duration.between(LocalDateTime.now(), instance.expiresAt());
        if (maxAge.isNegative() || maxAge.isZero()) {
            maxAge = Duration.ofMinutes(1);
        }
        ResponseCookie cookie = ResponseCookie.from("FD_SESSION", token)
                .httpOnly(true)
                .path("/instance")
                .sameSite("Lax")
                .maxAge(maxAge)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(ApiResponse.ok(new InstanceAccessView(instance.accessUrl())));
    }

    @Audit(action = "SUBMIT_FLAG", resource = "scenario")
    @PostMapping("/scenarios/{sceneId}/submit")
    public ApiResponse<SubmitFlagResult> submit(@PathVariable String sceneId,
                                                @Valid @RequestBody SubmitFlagRequest request,
                                                Authentication authentication) {
        return ApiResponse.ok(instanceService.submitFlag(Actor.from(authentication), sceneId, request));
    }
}