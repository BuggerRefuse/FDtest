package com.fdtest.platform.scenario;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Stream;

@Service
public class ScenarioCatalogService {

    private static final Logger log = LoggerFactory.getLogger(ScenarioCatalogService.class);
    private static final Pattern SCENARIO_ID = Pattern.compile("^[a-z0-9-]+$");

    private final ScenarioProperties properties;
    private final ObjectMapper objectMapper;

    public ScenarioCatalogService(ScenarioProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public List<ScenarioDefinition> list() {
        Path root = resolveRoot();
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        List<ScenarioDefinition> result = new ArrayList<>();
        try (Stream<Path> paths = Files.list(root)) {
            paths.filter(Files::isDirectory)
                    .filter(path -> !path.getFileName().toString().startsWith("_"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .forEach(path -> readDefinition(path).ifPresent(result::add));
        } catch (IOException ex) {
            log.warn("failed to scan scenarios: {}", ex.getMessage());
            return List.of();
        }
        return result;
    }

    public Optional<ScenarioDefinition> find(String scenarioId) {
        if (scenarioId == null || !SCENARIO_ID.matcher(scenarioId).matches()) {
            return Optional.empty();
        }
        Path root = resolveRoot();
        Path directory = root.resolve(scenarioId).normalize();
        if (!directory.startsWith(root) || !Files.isDirectory(directory)) {
            return Optional.empty();
        }
        return readDefinition(directory);
    }

    public Path resolveRoot() {
        Path configured = Paths.get(properties.getRoot());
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
        return candidate;
    }

    private Optional<ScenarioDefinition> readDefinition(Path directory) {
        Path metaFile = directory.resolve("meta.json");
        if (!Files.isRegularFile(metaFile)) {
            return Optional.empty();
        }
        try {
            ScenarioMeta meta = objectMapper.readValue(metaFile.toFile(), ScenarioMeta.class);
            validate(meta, directory);
            boolean ready = isReady(directory, meta);
            return Optional.of(new ScenarioDefinition(meta, ready));
        } catch (Exception ex) {
            log.warn("skip invalid scenario {}: {}", directory.getFileName(), ex.getMessage());
            return Optional.empty();
        }
    }

    private void validate(ScenarioMeta meta, Path directory) {
        if (meta == null || meta.id() == null || !SCENARIO_ID.matcher(meta.id()).matches()) {
            throw new IllegalArgumentException("invalid id");
        }
        if (!meta.id().equals(directory.getFileName().toString())) {
            throw new IllegalArgumentException("id does not match directory");
        }
        requireText(meta.name(), "name");
        requireText(meta.category(), "category");
        requireText(meta.owasp(), "owasp");
        requireText(meta.compose(), "compose");
        requireText(meta.appService(), "appService");
        requireText(meta.memoryLimit(), "memoryLimit");
        requireText(meta.verifyPath(), "verifyPath");
        requireText(meta.difficulty(), "difficulty");
        if (meta.appPort() == null || meta.appPort() < 1 || meta.appPort() > 65535) {
            throw new IllegalArgumentException("invalid appPort");
        }
        if (meta.timeoutMinutes() == null || meta.timeoutMinutes() < 1) {
            throw new IllegalArgumentException("invalid timeoutMinutes");
        }
        if (!"env".equals(meta.flagType())) {
            throw new IllegalArgumentException("flagType must be env");
        }
        if (!meta.verifyPath().startsWith("/")) {
            throw new IllegalArgumentException("verifyPath must start with /");
        }
        if (meta.techStack() == null || meta.techStack().isEmpty()) {
            throw new IllegalArgumentException("techStack is required");
        }
    }

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }

    private boolean isReady(Path directory, ScenarioMeta meta) {
        Path normalizedDir = directory.toAbsolutePath().normalize();
        Path composePath = normalizedDir.resolve(meta.compose()).normalize();
        if (!composePath.startsWith(normalizedDir)) {
            log.warn("skip scenario {} with invalid compose path", meta.id());
            return false;
        }
        return Files.isRegularFile(composePath) && Files.isRegularFile(normalizedDir.resolve("Dockerfile"));
    }
}