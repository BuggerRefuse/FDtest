package com.fdtest.scheduler.instance;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.fdtest.scheduler.auth.Actor;
import com.fdtest.scheduler.catalog.ScenarioCatalog;
import com.fdtest.scheduler.catalog.ScenarioMeta;
import com.fdtest.scheduler.catalog.ScenarioSpec;
import com.fdtest.scheduler.config.SchedulerProperties;
import com.fdtest.scheduler.docker.DockerComposeService;
import com.fdtest.scheduler.web.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InstanceServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void createsOwnsReusesAndReleasesInstances() {
        SchedulerProperties properties = new SchedulerProperties();
        properties.setStateFile(tempDir.resolve("state.json").toString());
        properties.setMaxInstancesPerUser(1);
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        InstanceStore store = new InstanceStore(properties, mapper);
        ScenarioCatalog catalog = mock(ScenarioCatalog.class);
        DockerComposeService docker = mock(DockerComposeService.class);

        Path compose = tempDir.resolve("docker-compose.yml");
        ScenarioMeta meta = new ScenarioMeta("sqli-java-spring", "docker-compose.yml", "app",
                8080, 30, "/verify");
        ScenarioSpec spec = new ScenarioSpec(meta, tempDir, compose, true);
        when(catalog.find("sqli-java-spring")).thenReturn(Optional.of(spec));
        when(docker.resolveHostPort(anyString(), any(), anyString(), anyInt())).thenReturn(18080);

        InstanceService service = new InstanceService(properties, catalog, docker, store, command -> command.run());
        Actor owner = new Actor(1L, "owner", "USER");
        Actor other = new Actor(2L, "other", "USER");

        SchedulerInstanceView created = service.create(owner, new LaunchRequest("sqli-java-spring"));
        assertNotNull(created.instanceId());
        assertTrue(created.instanceId().startsWith("inst-"));
        assertEquals("running", created.status());
        assertEquals("/instance/" + created.instanceId() + "/", created.accessUrl());
        assertTrue(created.createdAt().startsWith("20"));
        assertFalse(created.toString().contains("flag{"));

        SchedulerInstanceView duplicate = service.create(owner, new LaunchRequest("sqli-java-spring"));
        assertEquals(created.instanceId(), duplicate.instanceId());
        verify(docker, times(1)).composeUp(anyString(), eq(compose), anyString(), any(Duration.class));

        List<SchedulerInstanceView> ownerList = service.list(owner);
        assertEquals(1, ownerList.size());
        assertTrue(service.list(other).isEmpty());

        ApiException hidden = assertThrows(ApiException.class, () -> service.get(other, created.instanceId()));
        assertEquals(404, hidden.getStatus());

        ApiException quota = assertThrows(ApiException.class, () -> {
            ScenarioMeta another = new ScenarioMeta("xss-node-express", "docker-compose.yml", "app",
                    3000, 30, "/verify");
            when(catalog.find("xss-node-express")).thenReturn(Optional.of(
                    new ScenarioSpec(another, tempDir, compose, true)));
            service.create(owner, new LaunchRequest("xss-node-express"));
        });
        assertEquals(429, quota.getStatus());

        service.delete(owner, created.instanceId());
        verify(docker, times(1)).composeDown(anyString(), eq(compose), any(Duration.class));
        assertTrue(service.list(owner).isEmpty());
        assertThrows(ApiException.class, () -> service.get(owner, created.instanceId()));
    }

    @Test
    void rejectsNotReadyScenario() {
        SchedulerProperties properties = new SchedulerProperties();
        properties.setStateFile(tempDir.resolve("state.json").toString());
        InstanceStore store = new InstanceStore(properties, new ObjectMapper().registerModule(new JavaTimeModule()));
        ScenarioCatalog catalog = mock(ScenarioCatalog.class);
        DockerComposeService docker = mock(DockerComposeService.class);
        ScenarioMeta meta = new ScenarioMeta("xss-node-express", "docker-compose.yml", "app",
                3000, 30, "/verify");
        when(catalog.find("xss-node-express")).thenReturn(Optional.of(
                new ScenarioSpec(meta, tempDir, tempDir.resolve("docker-compose.yml"), false)));

        InstanceService service = new InstanceService(properties, catalog, docker, store, command -> command.run());
        ApiException error = assertThrows(ApiException.class,
                () -> service.create(new Actor(1L, "u", "USER"), new LaunchRequest("xss-node-express")));
        assertEquals(409, error.getStatus());
    }

    @Test
    void returnsStartingBeforeBackgroundLaunchCompletes() {
        SchedulerProperties properties = new SchedulerProperties();
        properties.setStateFile(tempDir.resolve("async-state.json").toString());
        ObjectMapper mapper = new ObjectMapper();
        mapper.registerModule(new JavaTimeModule());
        InstanceStore store = new InstanceStore(properties, mapper);
        ScenarioCatalog catalog = mock(ScenarioCatalog.class);
        DockerComposeService docker = mock(DockerComposeService.class);
        Path compose = tempDir.resolve("docker-compose.yml");
        ScenarioMeta meta = new ScenarioMeta("deserialize-python-django", "docker-compose.yml", "app",
                8000, 30, "/verify");
        when(catalog.find("deserialize-python-django")).thenReturn(Optional.of(
                new ScenarioSpec(meta, tempDir, compose, true)));
        when(docker.resolveHostPort(anyString(), any(), anyString(), anyInt())).thenReturn(18000);

        java.util.List<Runnable> tasks = new java.util.ArrayList<>();
        InstanceService service = new InstanceService(properties, catalog, docker, store, tasks::add);
        Actor owner = new Actor(1L, "owner", "USER");

        SchedulerInstanceView created = service.create(owner, new LaunchRequest("deserialize-python-django"));
        assertEquals("starting", created.status());
        assertEquals(1, tasks.size());

        tasks.get(0).run();
        SchedulerInstanceView running = service.get(owner, created.instanceId());
        assertEquals("running", running.status());
        verify(docker, times(1)).composeUp(anyString(), eq(compose), anyString(), any(Duration.class));
    }
}