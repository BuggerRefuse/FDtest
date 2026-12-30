package com.fdtest.scheduler.docker;

public record ContainerStat(String name, double cpuPercent, String memoryUsage, double memoryPercent) {
}