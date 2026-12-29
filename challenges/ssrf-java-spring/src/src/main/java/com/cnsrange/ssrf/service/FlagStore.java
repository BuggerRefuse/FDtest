package com.cnsrange.ssrf.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 实例 Flag 存放于内网 Redis 的单个字符串键（默认 range:flag）。
 * 应用进程环境中的 FLAG 已在 entrypoint 启动 Java 前 unset，这里不再从环境变量读取。
 */
@Component
public class FlagStore {

    private final RedisClient redisClient;
    private final String flagKey;

    public FlagStore(RedisClient redisClient,
                     @Value("${app.redis.flag-key:range:flag}") String flagKey) {
        this.redisClient = redisClient;
        this.flagKey = flagKey;
    }

    /** 读取当前实例的期望 Flag；Redis 不可用或键不存在时返回 null。 */
    public String currentFlag() {
        return redisClient.get(flagKey);
    }
}
