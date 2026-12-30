package com.fdtest.platform.instance;

import com.fdtest.platform.common.BusinessException;
import com.fdtest.platform.learning.LearningEventService;
import com.fdtest.platform.progress.ProgressService;
import com.fdtest.platform.scenario.ScenarioCatalogService;
import com.fdtest.platform.scenario.ScenarioDefinition;
import com.fdtest.platform.scenario.ScenarioMeta;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
public class InstanceService {

    private final SchedulerClient schedulerClient;
    private final ScenarioCatalogService catalogService;
    private final ChallengeInstanceRepository instanceRepository;
    private final ProgressService progressService;
    private final LearningEventService learningEventService;

    public InstanceService(SchedulerClient schedulerClient, ScenarioCatalogService catalogService,
                           ChallengeInstanceRepository instanceRepository, ProgressService progressService,
                           LearningEventService learningEventService) {
        this.schedulerClient = schedulerClient;
        this.catalogService = catalogService;
        this.instanceRepository = instanceRepository;
        this.progressService = progressService;
        this.learningEventService = learningEventService;
    }

    @Transactional
    public InstanceView launch(Actor actor, String sceneId) {
        ScenarioDefinition definition = catalogService.find(sceneId)
                .orElseThrow(() -> new BusinessException(404, "scenario not found"));
        if (!definition.ready()) {
            throw new BusinessException(409, "scenario artifacts not ready");
        }
        SchedulerInstance created = schedulerClient.create(sceneId, actor);
        if (created == null || created.instanceId() == null || created.instanceId().isBlank()) {
            throw new BusinessException(502, "invalid scheduler create response");
        }
        ChallengeInstance existing = instanceRepository.findByInstanceId(created.instanceId()).orElse(null);
        if (existing != null) {
            if (!Objects.equals(existing.getUserId(), actor.id())) {
                throw new BusinessException(404, "instance not found");
            }
            updateFromRemote(existing, created);
            existing.setSceneId(sceneId);
            instanceRepository.save(existing);
            return InstanceView.from(existing);
        }
        LocalDateTime now = LocalDateTime.now();
        ChallengeInstance instance = new ChallengeInstance();
        instance.setInstanceId(created.instanceId());
        instance.setUserId(actor.id());
        instance.setUsername(actor.username());
        instance.setSceneId(sceneId);
        instance.setStatus(created.status() == null ? "running" : created.status());
        instance.setAccessUrl(created.accessUrl() == null
                ? "/instance/" + created.instanceId() + "/" : created.accessUrl());
        instance.setCreatedAt(now);
        instance.setExpiresAt(now.plusMinutes(definition.meta().timeoutMinutes()));
        instanceRepository.save(instance);
        return InstanceView.from(instance);
    }

    @Transactional
    public List<InstanceView> list(Actor actor) {
        List<SchedulerInstance> items = schedulerClient.list(actor);
        return items.stream()
                .map(item -> syncForActor(actor, item))
                .filter(Objects::nonNull)
                .map(InstanceView::from)
                .toList();
    }

    @Transactional
    public InstanceView get(Actor actor, String instanceId) {
        ChallengeInstance local = getOwned(actor, instanceId);
        SchedulerInstance remote = schedulerClient.get(instanceId, actor);
        if (remote != null) {
            updateFromRemote(local, remote);
        }
        markExpiredIfNeeded(local);
        instanceRepository.save(local);
        return InstanceView.from(local);
    }

    @Transactional
    public InstanceView release(Actor actor, String instanceId) {
        ChallengeInstance local = getOwned(actor, instanceId);
        schedulerClient.delete(instanceId, actor);
        local.setStatus("stopped");
        instanceRepository.save(local);
        return InstanceView.from(local);
    }

    @Transactional
    public InstanceView prepareAccess(Actor actor, String instanceId) {
        InstanceView current = get(actor, instanceId);
        if (!"running".equals(current.status())) {
            throw new BusinessException(409, "instance is not running");
        }
        return current;
    }

    @Transactional
    public SubmitFlagResult submitFlag(Actor actor, String sceneId, SubmitFlagRequest request) {
        ScenarioDefinition definition = catalogService.find(sceneId)
                .orElseThrow(() -> new BusinessException(404, "scenario not found"));
        ChallengeInstance instance = getOwned(actor, request.instanceId());
        if (!instance.getSceneId().equals(sceneId)) {
            throw new BusinessException(404, "instance not found for scenario");
        }
        markExpiredIfNeeded(instance);
        if (!"running".equals(instance.getStatus())) {
            throw new BusinessException(409, "instance is not running");
        }
        String flag = request.flag().trim();
        if (flag.isEmpty()) {
            throw new BusinessException(400, "flag is required");
        }
        ScenarioMeta meta = definition.meta();
        SchedulerVerifyResponse response = schedulerClient.verify(instance.getInstanceId(), meta.verifyPath(), flag, actor);
        boolean passed = response.passed();
        progressService.recordAttempt(actor.id(), sceneId, instance.getInstanceId(), passed);
        learningEventService.recordChallengeSubmit(actor, sceneId, instance.getInstanceId(), flag, passed);
        return new SubmitFlagResult(passed);
    }

    private ChallengeInstance syncForActor(Actor actor, SchedulerInstance remote) {
        if (remote == null || remote.instanceId() == null) {
            return null;
        }
        ChallengeInstance local = instanceRepository.findByInstanceId(remote.instanceId()).orElse(null);
        if (local != null && !Objects.equals(local.getUserId(), actor.id())) {
            return null;
        }
        if (local == null) {
            local = new ChallengeInstance();
            local.setInstanceId(remote.instanceId());
            local.setUserId(actor.id());
            local.setUsername(actor.username());
            local.setSceneId("unknown");
            local.setCreatedAt(LocalDateTime.now());
        }
        updateFromRemote(local, remote);
        return instanceRepository.save(local);
    }

    private void updateFromRemote(ChallengeInstance local, SchedulerInstance remote) {
        if (remote.sceneId() != null && !remote.sceneId().isBlank()) {
            local.setSceneId(remote.sceneId());
        }
        if (remote.status() != null && !remote.status().isBlank()) {
            local.setStatus(remote.status());
        }
        if (remote.accessUrl() != null && !remote.accessUrl().isBlank()) {
            local.setAccessUrl(remote.accessUrl());
        }
    }

    private ChallengeInstance getOwned(Actor actor, String instanceId) {
        ChallengeInstance instance = instanceRepository.findByInstanceId(instanceId)
                .orElseThrow(() -> new BusinessException(404, "instance not found"));
        if (!Objects.equals(instance.getUserId(), actor.id())) {
            throw new BusinessException(404, "instance not found");
        }
        return instance;
    }

    private void markExpiredIfNeeded(ChallengeInstance instance) {
        if (instance.getExpiresAt() != null && instance.getExpiresAt().isBefore(LocalDateTime.now())
                && "running".equals(instance.getStatus())) {
            instance.setStatus("expired");
        }
    }
}