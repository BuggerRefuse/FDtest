package com.fdtest.scheduler.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "app.scheduler")
public class SchedulerProperties {

    private String challengesRoot = "../challenges";
    private String stateFile = "./data/instances.json";
    private int maxInstancesPerUser = 3;
    private int maxInstancesTotal = 20;
    private int composeUpTimeoutSeconds = 600;
    private int composeDownTimeoutSeconds = 30;
    private int proxyConnectTimeoutMs = 3000;
    private int proxyReadTimeoutMs = 15000;
    private String proxyHost = "127.0.0.1";

    public String getChallengesRoot() {
        return challengesRoot;
    }

    public void setChallengesRoot(String challengesRoot) {
        this.challengesRoot = challengesRoot;
    }

    public String getStateFile() {
        return stateFile;
    }

    public void setStateFile(String stateFile) {
        this.stateFile = stateFile;
    }

    public int getMaxInstancesPerUser() {
        return maxInstancesPerUser;
    }

    public void setMaxInstancesPerUser(int maxInstancesPerUser) {
        this.maxInstancesPerUser = maxInstancesPerUser;
    }

    public int getMaxInstancesTotal() {
        return maxInstancesTotal;
    }

    public void setMaxInstancesTotal(int maxInstancesTotal) {
        this.maxInstancesTotal = maxInstancesTotal;
    }

    public int getComposeUpTimeoutSeconds() {
        return composeUpTimeoutSeconds;
    }

    public void setComposeUpTimeoutSeconds(int composeUpTimeoutSeconds) {
        this.composeUpTimeoutSeconds = composeUpTimeoutSeconds;
    }

    public int getComposeDownTimeoutSeconds() {
        return composeDownTimeoutSeconds;
    }

    public void setComposeDownTimeoutSeconds(int composeDownTimeoutSeconds) {
        this.composeDownTimeoutSeconds = composeDownTimeoutSeconds;
    }

    public int getProxyConnectTimeoutMs() {
        return proxyConnectTimeoutMs;
    }

    public void setProxyConnectTimeoutMs(int proxyConnectTimeoutMs) {
        this.proxyConnectTimeoutMs = proxyConnectTimeoutMs;
    }

    public int getProxyReadTimeoutMs() {
        return proxyReadTimeoutMs;
    }

    public void setProxyReadTimeoutMs(int proxyReadTimeoutMs) {
        this.proxyReadTimeoutMs = proxyReadTimeoutMs;
    }

    public String getProxyHost() {
        return proxyHost;
    }

    public void setProxyHost(String proxyHost) {
        this.proxyHost = proxyHost;
    }
}