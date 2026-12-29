package com.fdtest.scheduler.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

@Configuration
public class SchedulerConfig {

    @Bean(name = "launchExecutor", destroyMethod = "shutdownNow")
    public ExecutorService launchExecutor() {
        AtomicInteger counter = new AtomicInteger();
        return Executors.newFixedThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "instance-launcher-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }
}