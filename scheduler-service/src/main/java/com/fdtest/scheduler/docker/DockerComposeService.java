package com.fdtest.scheduler.docker;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@Component
public class DockerComposeService {

    private static final Logger log = LoggerFactory.getLogger(DockerComposeService.class);
    private static final int MAX_CAPTURED_OUTPUT = 12000;

    public void composeUp(String project, Path composeFile, String flag, Duration timeout) {
        List<String> command = baseCommand(project, composeFile);
        command.add("up");
        command.add("-d");
        command.add("--build");
        Map<String, String> env = Map.of(
                "FLAG", flag,
                "HOST_PORT", "0",
                "COMPOSE_PROJECT_NAME", project,
                "COMPOSE_ANSI", "never",
                "DOCKER_CLI_HINTS", "false");
        CommandResult result = run(command, composeFile.getParent(), env, timeout, flag);
        if (result.timedOut()) {
            throw new DockerException("docker compose up timed out");
        }
        if (result.exitCode() != 0) {
            throw new DockerException("docker compose up failed: " + tail(result.output()));
        }
    }

    public int resolveHostPort(String project, Path composeFile, String service, int containerPort) {
        List<String> command = baseCommand(project, composeFile);
        command.add("port");
        command.add(service);
        command.add(String.valueOf(containerPort));
        Map<String, String> env = Map.of(
                "HOST_PORT", "0",
                "COMPOSE_PROJECT_NAME", project,
                "COMPOSE_ANSI", "never",
                "DOCKER_CLI_HINTS", "false");
        CommandResult result = run(command, composeFile.getParent(), env, Duration.ofSeconds(15), null);
        if (result.timedOut() || result.exitCode() != 0) {
            throw new DockerException("failed to resolve published port: " + tail(result.output()));
        }
        String output = result.output().trim();
        if (output.isEmpty()) {
            throw new DockerException("docker compose returned no published port");
        }
        String line = output.lines().filter(value -> !value.isBlank()).findFirst()
                .orElseThrow(() -> new DockerException("docker compose returned no published port"));
        int separator = line.lastIndexOf(':');
        String portText = separator >= 0 ? line.substring(separator + 1) : line;
        try {
            int port = Integer.parseInt(portText.trim());
            if (port < 1 || port > 65535) {
                throw new DockerException("invalid published port: " + line);
            }
            return port;
        } catch (NumberFormatException ex) {
            throw new DockerException("invalid published port: " + line, ex);
        }
    }

    public void composeDown(String project, Path composeFile, Duration timeout) {
        if (composeFile == null || !composeFile.toFile().isFile()) {
            return;
        }
        List<String> command = baseCommand(project, composeFile);
        command.add("down");
        command.add("--volumes");
        command.add("--remove-orphans");
        Map<String, String> env = Map.of(
                "COMPOSE_PROJECT_NAME", project,
                "COMPOSE_ANSI", "never",
                "DOCKER_CLI_HINTS", "false");
        CommandResult result = run(command, composeFile.getParent(), env, timeout, null);
        if (result.timedOut() || result.exitCode() != 0) {
            log.warn("docker compose down failed for project {}: {}", project, tail(result.output()));
        }
    }

    public List<ContainerStat> containerStats() {
        List<String> command = List.of("docker", "stats", "--no-stream",
                "--format", "{{.Name}}|{{.CPUPerc}}|{{.MemUsage}}|{{.MemPerc}}");
        CommandResult result;
        try {
            result = run(command, null, Map.of(), Duration.ofSeconds(10), null);
        } catch (RuntimeException ex) {
            log.debug("failed to collect docker stats: {}", ex.getMessage());
            return List.of();
        }
        if (result.timedOut() || result.exitCode() != 0) {
            return List.of();
        }
        List<ContainerStat> stats = new ArrayList<>();
        for (String line : result.output().split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("fdtest-")) {
                continue;
            }
            String[] parts = trimmed.split("\\|", -1);
            if (parts.length < 4) {
                continue;
            }
            stats.add(new ContainerStat(
                    parts[0].trim(),
                    parsePercent(parts[1]),
                    parts[2].trim(),
                    parsePercent(parts[3])));
        }
        return stats;
    }

    private double parsePercent(String value) {
        if (value == null) {
            return 0;
        }
        String cleaned = value.trim().replace("%", "");
        try {
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private List<String> baseCommand(String project, Path composeFile) {
        List<String> command = new ArrayList<>();
        command.add("docker");
        command.add("compose");
        command.add("-p");
        command.add(project);
        command.add("-f");
        command.add(composeFile.toAbsolutePath().normalize().toString());
        return command;
    }

    private CommandResult run(List<String> command, Path workingDirectory, Map<String, String> extraEnv,
                              Duration timeout, String secret) {
        ProcessBuilder builder = new ProcessBuilder(command);
        if (workingDirectory != null) {
            builder.directory(workingDirectory.toFile());
        }
        builder.redirectErrorStream(true);
        builder.environment().putAll(extraEnv);
        Process process;
        try {
            process = builder.start();
        } catch (IOException ex) {
            throw new DockerException("failed to execute docker: " + ex.getMessage(), ex);
        }

        StringBuilder output = new StringBuilder();
        AtomicReference<Throwable> readFailure = new AtomicReference<>();
        Thread reader = new Thread(() -> {
            try (InputStream stream = process.getInputStream()) {
                byte[] buffer = new byte[2048];
                int read;
                while ((read = stream.read(buffer)) != -1) {
                    String chunk = new String(buffer, 0, read, StandardCharsets.UTF_8);
                    synchronized (output) {
                        output.append(chunk);
                        if (output.length() > MAX_CAPTURED_OUTPUT) {
                            output.delete(0, output.length() - MAX_CAPTURED_OUTPUT);
                        }
                    }
                }
            } catch (IOException ex) {
                readFailure.set(ex);
            }
        }, "docker-output-reader");
        reader.setDaemon(true);
        reader.start();

        boolean finished;
        try {
            finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            process.destroyForcibly();
            throw new DockerException("docker command interrupted", ex);
        }
        if (!finished) {
            process.destroyForcibly();
        }
        try {
            process.waitFor(5, TimeUnit.SECONDS);
            reader.join(3000);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }

        String text;
        synchronized (output) {
            text = output.toString();
        }
        if (secret != null && !secret.isBlank()) {
            text = text.replace(secret, "***");
        }
        if (readFailure.get() != null) {
            log.debug("docker output reader ended with error: {}", readFailure.get().getMessage());
        }
        return new CommandResult(finished ? process.exitValue() : -1, text, !finished);
    }

    private String tail(String output) {
        if (output == null) {
            return "";
        }
        String normalized = output.replaceAll("\\s+", " ").trim();
        return normalized.length() <= 600 ? normalized : normalized.substring(normalized.length() - 600);
    }
}