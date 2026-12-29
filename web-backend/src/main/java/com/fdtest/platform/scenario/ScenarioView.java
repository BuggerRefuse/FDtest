package com.fdtest.platform.scenario;

import java.util.Map;

public record ScenarioView(
        String id,
        String name,
        String category,
        String owasp,
        Map<String, String> techStack,
        String compose,
        String appService,
        int appPort,
        String memoryLimit,
        String flagType,
        String verifyPath,
        String difficulty,
        String hint,
        int timeoutMinutes,
        boolean ready,
        boolean solved) {

    public static ScenarioView from(ScenarioDefinition definition, boolean solved) {
        ScenarioMeta meta = definition.meta();
        return new ScenarioView(
                meta.id(), meta.name(), meta.category(), meta.owasp(), meta.techStack(),
                meta.compose(), meta.appService(), meta.appPort(), meta.memoryLimit(),
                meta.flagType(), meta.verifyPath(), meta.difficulty(), meta.hint(),
                meta.timeoutMinutes(), definition.ready(), solved);
    }
}