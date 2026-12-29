package com.fdtest.scheduler.catalog;

import java.nio.file.Path;

public record ScenarioSpec(ScenarioMeta meta, Path directory, Path composeFile, boolean ready) {
}