package com.fdtest.platform.scenario;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ScenarioCatalogServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void listsValidScenariosAndMarksReadyOnlyWithComposeAndDockerfile() throws Exception {
        writeScenario("ready-scene", true);
        writeScenario("pending-scene", false);
        Path broken = Files.createDirectories(tempDir.resolve("broken-scene"));
        Files.writeString(broken.resolve("meta.json"), "{\"id\":\"broken-scene\"}");
        Files.createDirectories(tempDir.resolve("_template"));
        Files.writeString(tempDir.resolve("_template/meta.json"), "{\"id\":\"_template\"}");

        ScenarioProperties properties = new ScenarioProperties();
        properties.setRoot(tempDir.toString());
        ScenarioCatalogService service = new ScenarioCatalogService(properties, new ObjectMapper());

        List<ScenarioDefinition> result = service.list();

        assertThat(result).extracting(item -> item.meta().id())
                .containsExactly("pending-scene", "ready-scene");
        assertThat(service.find("ready-scene")).get().extracting(ScenarioDefinition::ready).isEqualTo(true);
        assertThat(service.find("pending-scene")).get().extracting(ScenarioDefinition::ready).isEqualTo(false);
        assertThat(service.find("broken-scene")).isEmpty();
        assertThat(service.find("../ready-scene")).isEmpty();
    }

    private void writeScenario(String id, boolean ready) throws Exception {
        Path directory = Files.createDirectories(tempDir.resolve(id));
        String meta = """
                {
                  "id": "%s",
                  "name": "Scene %s",
                  "category": "SQL注入",
                  "owasp": "A03:2021",
                  "techStack": {"language": "Java", "framework": "Spring Boot", "server": "Tomcat"},
                  "compose": "docker-compose.yml",
                  "appService": "app",
                  "appPort": 8080,
                  "memoryLimit": "512m",
                  "flagType": "env",
                  "verifyPath": "/verify",
                  "difficulty": "easy",
                  "hint": "hint",
                  "timeoutMinutes": 30
                }
                """.formatted(id, id);
        Files.writeString(directory.resolve("meta.json"), meta);
        if (ready) {
            Files.writeString(directory.resolve("docker-compose.yml"), "services: {}");
            Files.writeString(directory.resolve("Dockerfile"), "FROM scratch");
        }
    }
}