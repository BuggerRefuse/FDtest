package com.fdtest.platform.progress;

import com.fdtest.platform.common.ApiResponse;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/progress")
public class ProgressController {

    private final ProgressService progressService;

    public ProgressController(ProgressService progressService) {
        this.progressService = progressService;
    }

    @GetMapping
    public ApiResponse<ProgressSummaryView> summary(Authentication authentication) {
        Long userId = (Long) authentication.getDetails();
        return ApiResponse.ok(progressService.summary(userId));
    }
}