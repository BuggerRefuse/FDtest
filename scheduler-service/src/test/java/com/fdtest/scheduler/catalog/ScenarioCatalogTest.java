package com.fdtest.scheduler.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fdtest.scheduler.config.SchedulerProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScenarioCatalogTest {

    @TempDir
    Path tempDir;

    @Test
    void discoversReadyScenarioAndRejectsInvalidId() throws Exception {
        Path scenario = tempDir.resolve("sqli-java-spring");
        Files.createDirectories(scenario);
        Files.writeString(scenario.resolve("meta.json"), """
                {
                  "id": "sqli-java-spring",
                  "name": "SQL Injection",
                  "category": "SQLI",
                  "owasp": "A03:2025",
                  "techStack": {"language": "Java"},
                  "compose": "docker-compose.yml",
                  "appService": "app",
                  "appPort": 8080,
                  "memoryLimit": "768m",
                  "flagType": "env",
                  "verifyPath": "/verify",
                  "difficulty": "medium",
                  "timeoutMinutes": 30
                }
                """);
        Files.writeString(scenario.resolve("docker-compose.yml"), "services: {}\n");
        Files.writeString(scenario.resolve("Dockerfile"), "FROM scratch\n");

        SchedulerProperties properties = new SchedulerProperties();
        properties.setChallengesRoot(tempDir.toString());
        ScenarioCatalog catalog = new ScenarioCatalog(properties, new ObjectMapper());

        ScenarioSpec spec = catalog.find("sqli-java-spring").orElseThrow();
        assertTrue(spec.ready());
        assertTrue(spec.composeFile().endsWith("docker-compose.yml"));
        assertTrue(catalog.find("../sqli-java-spring").isEmpty());
        assertTrue(catalog.find("unknown").isEmpty());

        Files.delete(scenario.resolve("Dockerfile"));
        ScenarioSpec notReady = catalog.find("sqli-java-spring").orElseThrow();
        assertFalse(notReady.ready());
    }
}