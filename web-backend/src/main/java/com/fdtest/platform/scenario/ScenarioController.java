package com.fdtest.platform.scenario;

import com.fdtest.platform.common.ApiResponse;
import com.fdtest.platform.common.BusinessException;
import com.fdtest.platform.progress.ProgressService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/api/scenarios")
public class ScenarioController {

    private final ScenarioCatalogService catalogService;
    private final ProgressService progressService;

    public ScenarioController(ScenarioCatalogService catalogService, ProgressService progressService) {
        this.catalogService = catalogService;
        this.progressService = progressService;
    }

    @GetMapping
    public ApiResponse<List<ScenarioView>> list(Authentication authentication) {
        Long userId = (Long) authentication.getDetails();
        Set<String> solved = progressService.solvedSceneIds(userId);
        List<ScenarioView> items = catalogService.list().stream()
                .map(definition -> ScenarioView.from(definition, solved.contains(definition.meta().id())))
                .toList();
        return ApiResponse.ok(items);
    }

    @GetMapping("/{scenarioId}")
    public ApiResponse<ScenarioView> detail(@PathVariable String scenarioId, Authentication authentication) {
        ScenarioDefinition definition = catalogService.find(scenarioId)
                .orElseThrow(() -> new BusinessException(404, "scenario not found"));
        Long userId = (Long) authentication.getDetails();
        boolean solved = progressService.solvedSceneIds(userId).contains(scenarioId);
        return ApiResponse.ok(ScenarioView.from(definition, solved));
    }
}