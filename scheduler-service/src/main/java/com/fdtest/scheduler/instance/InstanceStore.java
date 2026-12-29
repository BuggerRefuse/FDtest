package com.fdtest.scheduler.instance;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fdtest.scheduler.config.SchedulerProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class InstanceStore {

    private static final Logger log = LoggerFactory.getLogger(InstanceStore.class);

    private final SchedulerProperties properties;
    private final ObjectMapper objectMapper;
    private final Map<String, InstanceRecord> instances = new ConcurrentHashMap<>();

    public InstanceStore(SchedulerProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void load() {
        Path file = resolveStateFile();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            List<InstanceRecord> loaded = objectMapper.readValue(file.toFile(), new TypeReference<>() {
            });
            for (InstanceRecord record : loaded) {
                if (record != null && record.getInstanceId() != null) {
                    instances.put(record.getInstanceId(), record);
                }
            }
            log.info("loaded {} scheduler instance records", instances.size());
        } catch (IOException ex) {
            log.warn("failed to load scheduler state from {}: {}", file, ex.getMessage());
        }
    }

    public InstanceRecord get(String instanceId) {
        return instances.get(instanceId);
    }

    public List<InstanceRecord> list() {
        return new ArrayList<>(instances.values());
    }

    public Collection<InstanceRecord> values() {
        return instances.values();
    }

    public void put(InstanceRecord record) {
        instances.put(record.getInstanceId(), record);
        save();
    }

    public void remove(String instanceId) {
        if (instances.remove(instanceId) != null) {
            save();
        }
    }

    public synchronized void save() {
        Path file = resolveStateFile();
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            objectMapper.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), list());
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            log.warn("failed to persist scheduler state to {}: {}", file, ex.getMessage());
        }
    }

    @PreDestroy
    public void flush() {
        save();
    }

    private Path resolveStateFile() {
        Path configured = Paths.get(properties.getStateFile());
        if (!configured.isAbsolute()) {
            configured = Paths.get("").toAbsolutePath().resolve(configured);
        }
        return configured.normalize();
    }
}