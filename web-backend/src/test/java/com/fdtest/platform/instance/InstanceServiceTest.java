package com.fdtest.platform.instance;

import com.fdtest.platform.common.BusinessException;
import com.fdtest.platform.learning.LearningEventService;
import com.fdtest.platform.progress.ProgressService;
import com.fdtest.platform.scenario.ScenarioCatalogService;
import com.fdtest.platform.scenario.ScenarioDefinition;
import com.fdtest.platform.scenario.ScenarioMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InstanceServiceTest {

    private SchedulerClient schedulerClient;
    private ScenarioCatalogService catalogService;
    private ChallengeInstanceRepository instanceRepository;
    private ProgressService progressService;
    private LearningEventService learningEventService;
    private InstanceService instanceService;

    private final Actor actor = new Actor(1L, "tester01", "USER");

    @BeforeEach
    void setUp() {
        schedulerClient = mock(SchedulerClient.class);
        catalogService = mock(ScenarioCatalogService.class);
        instanceRepository = mock(ChallengeInstanceRepository.class);
        progressService = mock(ProgressService.class);
        learningEventService = mock(LearningEventService.class);
        instanceService = new InstanceService(schedulerClient, catalogService, instanceRepository,
                progressService, learningEventService);
    }

    @Test
    void launchRejectsScenarioWhoseArtifactsAreNotReady() {
        when(catalogService.find("scene-a")).thenReturn(Optional.of(new ScenarioDefinition(meta("scene-a"), false)));

        assertThatThrownBy(() -> instanceService.launch(actor, "scene-a"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(409));
        verifyNoInteractions(schedulerClient);
    }

    @Test
    void launchStoresSchedulerInstanceWithOwnership() {
        when(catalogService.find("scene-a")).thenReturn(Optional.of(new ScenarioDefinition(meta("scene-a"), true)));
        when(schedulerClient.create("scene-a", actor)).thenReturn(
                new SchedulerInstance("inst-1", "scene-a", "/instance/inst-1/", "running", null, null));

        InstanceView result = instanceService.launch(actor, "scene-a");

        assertThat(result.instanceId()).isEqualTo("inst-1");
        assertThat(result.sceneId()).isEqualTo("scene-a");
        assertThat(result.accessUrl()).isEqualTo("/instance/inst-1/");
        verify(instanceRepository).save(any(ChallengeInstance.class));
    }

    @Test
    void launchReusesExistingLocalInstanceWhenSchedulerReturnsActiveInstance() {
        when(catalogService.find("scene-a")).thenReturn(Optional.of(new ScenarioDefinition(meta("scene-a"), true)));
        ChallengeInstance existing = instance("inst-1", 1L, "scene-a", "starting");
        when(instanceRepository.findByInstanceId("inst-1")).thenReturn(Optional.of(existing));
        when(schedulerClient.create("scene-a", actor)).thenReturn(
                new SchedulerInstance("inst-1", "scene-a", "/instance/inst-1/", "running", null, null));

        InstanceView result = instanceService.launch(actor, "scene-a");

        assertThat(result.instanceId()).isEqualTo("inst-1");
        assertThat(result.status()).isEqualTo("running");
        assertThat(result.createdAt()).isEqualTo(existing.getCreatedAt());
        verify(instanceRepository).save(existing);
    }

    @Test
    void submitRejectsInstanceOwnedByAnotherUser() {
        when(catalogService.find("scene-a")).thenReturn(Optional.of(new ScenarioDefinition(meta("scene-a"), true)));
        ChallengeInstance instance = instance("inst-1", 2L, "scene-a", "running");
        when(instanceRepository.findByInstanceId("inst-1")).thenReturn(Optional.of(instance));

        assertThatThrownBy(() -> instanceService.submitFlag(actor, "scene-a",
                new SubmitFlagRequest("inst-1", "flag{test}")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(404));
        verifyNoInteractions(schedulerClient, progressService);
    }

    @Test
    void submitRecordsSuccessfulVerification() {
        when(catalogService.find("scene-a")).thenReturn(Optional.of(new ScenarioDefinition(meta("scene-a"), true)));
        ChallengeInstance instance = instance("inst-1", 1L, "scene-a", "running");
        when(instanceRepository.findByInstanceId("inst-1")).thenReturn(Optional.of(instance));
        when(schedulerClient.verify("inst-1", "/verify", "flag{ok}", actor))
                .thenReturn(new SchedulerVerifyResponse(true));
        when(progressService.recordAttempt(1L, "scene-a", "inst-1", true)).thenReturn(true);

        SubmitFlagResult result = instanceService.submitFlag(actor, "scene-a",
                new SubmitFlagRequest("inst-1", " flag{ok} "));

        assertThat(result.passed()).isTrue();
        verify(progressService).recordAttempt(1L, "scene-a", "inst-1", true);
        verify(learningEventService).recordChallengeSubmit(actor, "scene-a", "inst-1", "flag{ok}", true);
    }

    @Test
    void submitRejectsExpiredInstanceWithoutCallingScheduler() {
        when(catalogService.find("scene-a")).thenReturn(Optional.of(new ScenarioDefinition(meta("scene-a"), true)));
        ChallengeInstance instance = instance("inst-1", 1L, "scene-a", "running");
        instance.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        when(instanceRepository.findByInstanceId("inst-1")).thenReturn(Optional.of(instance));

        assertThatThrownBy(() -> instanceService.submitFlag(actor, "scene-a",
                new SubmitFlagRequest("inst-1", "flag{late}")))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo(409));
        verify(schedulerClient, never()).verify(any(), any(), any(), any());
        verify(progressService, never()).recordAttempt(any(), any(), any(), eq(true));
    }

    private ScenarioMeta meta(String id) {
        return new ScenarioMeta(id, "Scene", "SQL注入", "A03:2021",
                Map.of("language", "Java", "framework", "Spring Boot", "server", "Tomcat"),
                "docker-compose.yml", "app", 8080, "512m", "env", "/verify",
                "easy", "hint", 30);
    }

    private ChallengeInstance instance(String instanceId, Long userId, String sceneId, String status) {
        ChallengeInstance instance = new ChallengeInstance();
        instance.setInstanceId(instanceId);
        instance.setUserId(userId);
        instance.setUsername("tester01");
        instance.setSceneId(sceneId);
        instance.setStatus(status);
        instance.setAccessUrl("/instance/" + instanceId + "/");
        instance.setCreatedAt(LocalDateTime.now());
        instance.setExpiresAt(LocalDateTime.now().plusMinutes(30));
        return instance;
    }
}