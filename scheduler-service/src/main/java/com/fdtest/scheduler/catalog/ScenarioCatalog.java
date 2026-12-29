package com.fdtest.scheduler.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fdtest.scheduler.config.SchedulerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class ScenarioCatalog {

    private static final Logger log = LoggerFactory.getLogger(ScenarioCatalog.class);
    private static final Pattern SCENARIO_ID = Pattern.compile("^[a-z0-9-]+$");

    private final SchedulerProperties properties;
    private final ObjectMapper objectMapper;

    public ScenarioCatalog(SchedulerProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public Optional<ScenarioSpec> find(String scenarioId) {
        if (scenarioId == null || !SCENARIO_ID.matcher(scenarioId).matches()) {
            return Optional.empty();
        }
        Path root = resolveRoot();
        Path directory = root.resolve(scenarioId).normalize();
        if (!directory.startsWith(root) || !Files.isDirectory(directory)) {
            return Optional.empty();
        }
        Path metaFile = directory.resolve("meta.json");
        if (!Files.isRegularFile(metaFile)) {
            return Optional.empty();
        }
        try {
            ScenarioMeta meta = objectMapper.readValue(metaFile.toFile(), ScenarioMeta.class);
            if (!meta.isValid() || !scenarioId.equals(meta.id())) {
                log.warn("invalid scenario metadata in {}", directory);
                return Optional.empty();
            }
            Path composePath = directory.resolve(meta.compose()).normalize();
            if (!composePath.startsWith(directory)) {
                log.warn("invalid compose path in {}", directory);
                return Optional.empty();
            }
            boolean ready = Files.isRegularFile(composePath)
                    && Files.isRegularFile(directory.resolve("Dockerfile"));
            return Optional.of(new ScenarioSpec(meta, directory, composePath, ready));
        } catch (IOException ex) {
            log.warn("failed to read scenario metadata in {}: {}", directory, ex.getMessage());
            return Optional.empty();
        }
    }

    public Path resolveRoot() {
        Path configured = Paths.get(properties.getChallengesRoot());
        if (configured.isAbsolute()) {
            return configured.normalize();
        }
        Path workingDir = Paths.get("").toAbsolutePath();
        Path candidate = workingDir.resolve(configured).normalize();
        if (Files.isDirectory(candidate)) {
            return candidate;
        }
        Path direct = workingDir.resolve("challenges").normalize();
        if (Files.isDirectory(direct)) {
            return direct;
        }
        Path parent = workingDir.getParent();
        if (parent != null) {
            Path sibling = parent.resolve("challenges").normalize();
            if (Files.isDirectory(sibling)) {
                return sibling;
            }
        }
        return candidate;
    }
}