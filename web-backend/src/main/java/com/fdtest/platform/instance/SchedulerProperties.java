package com.fdtest.platform.instance;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.scheduler")
public class SchedulerProperties {

    private String baseUrl = "http://localhost:8082";
    private int connectTimeoutMs = 3000;
    private int readTimeoutMs = 10000;
    private String instanceProxyPrefix = "/instance";

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    public String getInstanceProxyPrefix() {
        return instanceProxyPrefix;
    }

    public void setInstanceProxyPrefix(String instanceProxyPrefix) {
        this.instanceProxyPrefix = instanceProxyPrefix;
    }
}