package com.fdtest.scheduler.instance;

import com.fdtest.scheduler.auth.Actor;
import com.fdtest.scheduler.catalog.ScenarioCatalog;
import com.fdtest.scheduler.catalog.ScenarioMeta;
import com.fdtest.scheduler.catalog.ScenarioSpec;
import com.fdtest.scheduler.config.SchedulerProperties;
import com.fdtest.scheduler.docker.ContainerStat;
import com.fdtest.scheduler.docker.DockerComposeService;
import com.fdtest.scheduler.web.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

@Service
public class InstanceService {

    private static final Logger log = LoggerFactory.getLogger(InstanceService.class);
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final String STATUS_RUNNING = "running";
    private static final String STATUS_STARTING = "starting";
    private static final String STATUS_EXPIRED = "expired";

    private final SchedulerProperties properties;
    private final ScenarioCatalog catalog;
    private final DockerComposeService docker;
    private final InstanceStore store;
    private final Executor launchExecutor;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<String, Object> launchLocks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Object> instanceLocks = new ConcurrentHashMap<>();

    public InstanceService(SchedulerProperties properties, ScenarioCatalog catalog,
                           DockerComposeService docker, InstanceStore store,
                           @Qualifier("launchExecutor") Executor launchExecutor) {
        this.properties = properties;
        this.catalog = catalog;
        this.docker = docker;
        this.store = store;
        this.launchExecutor = launchExecutor;
    }

    public SchedulerInstanceView create(Actor actor, LaunchRequest request) {
        if (request == null || request.sceneId() == null || request.sceneId().isBlank()) {
            throw new ApiException(400, "scene_id is required");
        }
        String sceneId = request.sceneId().trim();
        Object lock = launchLocks.computeIfAbsent(actor.id() + ":" + sceneId, key -> new Object());
        synchronized (lock) {
            ScenarioSpec spec = catalog.find(sceneId)
                    .orElseThrow(() -> new ApiException(404, "scenario not found"));
            if (!spec.ready()) {
                throw new ApiException(409, "scenario artifacts not ready");
            }

            for (InstanceRecord existing : store.values()) {
                if (existing.getOwnerId() != actor.id() || !sceneId.equals(existing.getSceneId())) {
                    continue;
                }
                expireIfDue(existing);
                if (STATUS_RUNNING.equals(existing.getStatus()) || STATUS_STARTING.equals(existing.getStatus())) {
                    return toView(existing);
                }
            }

            long userActive = store.values().stream()
                    .filter(record -> record.getOwnerId() == actor.id() && isActive(record))
                    .count();
            if (userActive >= properties.getMaxInstancesPerUser()) {
                throw new ApiException(429, "instance quota exceeded");
            }
            long totalActive = store.values().stream().filter(this::isActive).count();
            if (totalActive >= properties.getMaxInstancesTotal()) {
                throw new ApiException(409, "insufficient resources for scenario");
            }

            ScenarioMeta meta = spec.meta();
            String instanceId = "inst-" + randomHex(8);
            String projectName = "fdtest-" + instanceId.substring("inst-".length());
            String flag = "flag{" + randomHex(16) + "}";
            LocalDateTime now = LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS);

            InstanceRecord record = new InstanceRecord();
            record.setInstanceId(instanceId);
            record.setSceneId(sceneId);
            record.setOwnerId(actor.id());
            record.setOwnerUsername(actor.username());
            record.setStatus(STATUS_STARTING);
            record.setAccessUrl("/instance/" + instanceId + "/");
            record.setCreatedAt(now);
            record.setExpiresAt(now.plusMinutes(meta.timeoutMinutes()));
            record.setProjectName(projectName);
            record.setComposeFile(spec.composeFile().toAbsolutePath().normalize().toString());
            record.setServiceName(meta.appService());
            record.setContainerPort(meta.appPort());
            store.put(record);
            launchExecutor.execute(() -> startInstance(record, spec, flag));
            return toView(record);
        }
    }

    private void startInstance(InstanceRecord record, ScenarioSpec spec, String flag) {
        ScenarioMeta meta = spec.meta();
        try {
            docker.composeUp(record.getProjectName(), spec.composeFile(), flag,
                    Duration.ofSeconds(properties.getComposeUpTimeoutSeconds()));
            int hostPort = docker.resolveHostPort(record.getProjectName(), spec.composeFile(),
                    meta.appService(), meta.appPort());
            synchronized (instanceLock(record.getInstanceId())) {
                if (store.get(record.getInstanceId()) != record
                        || !STATUS_STARTING.equals(record.getStatus())) {
                    safeComposeDown(record);
                    return;
                }
                record.setHostPort(hostPort);
                record.setStatus(STATUS_RUNNING);
                store.put(record);
            }
            log.info("instance {} started for scene {} on port {}",
                    record.getInstanceId(), record.getSceneId(), hostPort);
        } catch (RuntimeException ex) {
            log.error("failed to start instance {} for scene {}: {}",
                    record.getInstanceId(), record.getSceneId(), ex.getMessage());
            safeComposeDown(record);
            synchronized (instanceLock(record.getInstanceId())) {
                if (store.get(record.getInstanceId()) == record
                        && STATUS_STARTING.equals(record.getStatus())) {
                    record.setStatus("failed");
                    store.put(record);
                }
            }
        }
    }

    public List<SchedulerInstanceView> list(Actor actor) {
        return store.list().stream()
                .filter(record -> record.getOwnerId() == actor.id())
                .peek(this::expireIfDue)
                .sorted(Comparator.comparing(InstanceRecord::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(this::toView)
                .toList();
    }

    public Map<String, Object> stats(Actor actor) {
        if (!"ADMIN".equalsIgnoreCase(actor.role())) {
            throw new ApiException(403, "forbidden");
        }
        for (InstanceRecord record : store.list()) {
            try {
                expireIfDue(record);
            } catch (RuntimeException ex) {
                log.warn("failed to refresh instance {} during stats: {}", record.getInstanceId(), ex.getMessage());
            }
        }
        List<InstanceRecord> records = store.list().stream()
                .sorted(Comparator.comparing(InstanceRecord::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("totalInstances", records.size());
        data.put("activeInstances", records.stream().filter(this::isActive).count());
        data.put("maxInstancesPerUser", properties.getMaxInstancesPerUser());
        data.put("maxInstancesTotal", properties.getMaxInstancesTotal());
        data.put("instances", records.stream().map(this::toAdminView).toList());
        List<Map<String, Object>> containers = docker.containerStats().stream()
                .map(this::toContainerView)
                .toList();
        data.put("containers", containers);
        return data;
    }

    public SchedulerInstanceView get(Actor actor, String instanceId) {
        InstanceRecord record = requireOwned(actor, instanceId);
        expireIfDue(record);
        return toView(record);
    }

    public void delete(Actor actor, String instanceId) {
        InstanceRecord record = requireOwned(actor, instanceId);
        synchronized (instanceLock(instanceId)) {
            safeComposeDown(record);
            store.remove(instanceId);
        }
        log.info("instance {} released", instanceId);
    }

    public InstanceRecord requireProxyTarget(Actor actor, String instanceId) {
        InstanceRecord record = requireOwned(actor, instanceId);
        expireIfDue(record);
        String status = record.getStatus();
        if (STATUS_EXPIRED.equals(status) || "stopped".equals(status)) {
            throw new ApiException(404, "instance not found");
        }
        if (!STATUS_RUNNING.equals(status)) {
            throw new ApiException(409, "instance is not running");
        }
        if (record.getHostPort() == null || record.getHostPort() < 1) {
            throw new ApiException(503, "instance endpoint unavailable");
        }
        return record;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void failInterruptedLaunches() {
        for (InstanceRecord record : store.list()) {
            if (STATUS_STARTING.equals(record.getStatus())) {
                record.setStatus("failed");
                store.put(record);
                log.warn("marked interrupted instance {} as failed", record.getInstanceId());
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.scheduler.cleanup-interval-ms:30000}")
    public void cleanupExpired() {
        for (InstanceRecord record : store.list()) {
            try {
                expireIfDue(record);
            } catch (RuntimeException ex) {
                log.warn("failed to expire instance {}: {}", record.getInstanceId(), ex.getMessage());
            }
        }
    }

    private InstanceRecord requireOwned(Actor actor, String instanceId) {
        if (instanceId == null || instanceId.isBlank()) {
            throw new ApiException(404, "instance not found");
        }
        InstanceRecord record = store.get(instanceId);
        if (record == null || !Objects.equals(record.getOwnerId(), actor.id())) {
            throw new ApiException(404, "instance not found");
        }
        return record;
    }

    private void expireIfDue(InstanceRecord record) {
        if (record == null || record.getExpiresAt() == null) {
            return;
        }
        if (!isActive(record) || record.getExpiresAt().isAfter(LocalDateTime.now())) {
            return;
        }
        synchronized (instanceLock(record.getInstanceId())) {
            if (!isActive(record) || record.getExpiresAt().isAfter(LocalDateTime.now())) {
                return;
            }
            record.setStatus(STATUS_EXPIRED);
            store.put(record);
            safeComposeDown(record);
            log.info("instance {} expired", record.getInstanceId());
        }
    }

    private boolean isActive(InstanceRecord record) {
        return STATUS_RUNNING.equals(record.getStatus()) || STATUS_STARTING.equals(record.getStatus());
    }

    private void safeComposeDown(InstanceRecord record) {
        try {
            Path composeFile = record.getComposeFile() == null ? null : Paths.get(record.getComposeFile());
            docker.composeDown(record.getProjectName(), composeFile,
                    Duration.ofSeconds(properties.getComposeDownTimeoutSeconds()));
        } catch (RuntimeException ex) {
            log.warn("failed to stop compose project {}: {}", record.getProjectName(), ex.getMessage());
        }
    }

    private Object instanceLock(String instanceId) {
        return instanceLocks.computeIfAbsent(instanceId, key -> new Object());
    }

    private Map<String, Object> toAdminView(InstanceRecord record) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("instance_id", record.getInstanceId());
        view.put("scene_id", record.getSceneId());
        view.put("access_url", record.getAccessUrl());
        view.put("status", record.getStatus());
        view.put("owner_id", record.getOwnerId());
        view.put("owner_username", record.getOwnerUsername());
        view.put("host_port", record.getHostPort());
        view.put("created_at", format(record.getCreatedAt()));
        view.put("expires_at", format(record.getExpiresAt()));
        return view;
    }

    private Map<String, Object> toContainerView(ContainerStat stat) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("name", stat.name());
        view.put("cpuPercent", stat.cpuPercent());
        view.put("memoryUsage", stat.memoryUsage());
        view.put("memoryPercent", stat.memoryPercent());
        return view;
    }

    private SchedulerInstanceView toView(InstanceRecord record) {
        return new SchedulerInstanceView(
                record.getInstanceId(),
                record.getSceneId(),
                record.getAccessUrl(),
                record.getStatus(),
                format(record.getCreatedAt()),
                format(record.getExpiresAt()));
    }

    private String format(LocalDateTime value) {
        return value == null ? null : TIME_FORMAT.format(value);
    }

    private String randomHex(int bytes) {
        byte[] data = new byte[bytes];
        secureRandom.nextBytes(data);
        return HexFormat.of().formatHex(data);
    }
}