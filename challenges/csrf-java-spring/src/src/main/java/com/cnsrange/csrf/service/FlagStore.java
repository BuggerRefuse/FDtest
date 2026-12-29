package com.cnsrange.csrf.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * 运行时 Flag 的唯一持有者（内存）。
 *
 * <p>加载顺序：entrypoint 写入的受保护文件（0600）→ 环境变量 FLAG → 镜像内开发默认
 * /app/flag.txt。容器中由 entrypoint 在 exec Java 前 unset FLAG，因此 Java 进程环境不含 FLAG。
 * 受保护文件读入内存后立即删除，此后 Flag 只存在于本对象中。</p>
 *
 * <p>Flag 值只在 {@link #revealOnlyWhenPublic()} 中提供给「公告已公开」状态下的
 * /api/public/flag；其他接口、日志、健康检查与静态资源都不会接触它。</p>
 */
@Component
public class FlagStore {

    private static final Logger log = LoggerFactory.getLogger(FlagStore.class);
    private static final int MAX_FLAG_LENGTH = 512;

    private final String value;
    private final byte[] expectedDigest;

    public FlagStore(@Value("${range.flag-file:/home/range/.cns/flag}") String flagFile) {
        String loaded = readProtectedFlagFile(flagFile);
        if (loaded == null) {
            loaded = System.getenv("FLAG");
        }
        if (loaded == null) {
            loaded = readDevFallback();
        }
        if (loaded == null || loaded.isBlank()) {
            throw new IllegalStateException("未配置实例 Flag：需要 FLAG 环境变量或受保护文件");
        }
        loaded = loaded.trim();
        if (loaded.length() > MAX_FLAG_LENGTH) {
            throw new IllegalStateException("Flag 配置长度异常");
        }
        this.value = loaded;
        this.expectedDigest = sha256(loaded);
        log.info("实例 Flag 已加载到内存（值不输出）");
    }

    /**
     * 恒定时间校验：对候选值与期望值分别取 SHA-256 后使用 MessageDigest.isEqual 比较。
     * 不记录、不回显候选值或期望值。
     */
    public boolean verify(String candidate) {
        if (candidate == null) {
            return false;
        }
        String normalized = candidate.trim();
        if (normalized.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(expectedDigest, sha256(normalized));
    }

    /**
     * 仅在公告被管理员设为公开（publicFlag=true）后由 /api/public/flag 调用。
     * 这是 Flag 离开应用内存的唯一业务出口。
     */
    public String revealOnlyWhenPublic() {
        return value;
    }

    private String readProtectedFlagFile(String flagFile) {
        if (flagFile == null || flagFile.isBlank()) {
            return null;
        }
        Path path = Paths.get(flagFile);
        try {
            if (!Files.isRegularFile(path)) {
                return null;
            }
            String loaded = Files.readString(path, StandardCharsets.UTF_8);
            try {
                Files.deleteIfExists(path);
            } catch (IOException e) {
                log.warn("受保护 Flag 文件读入后未能删除（仅提示，不输出值）");
            }
            return loaded;
        } catch (IOException e) {
            log.warn("读取受保护 Flag 文件失败（不输出值）");
            return null;
        }
    }

    private String readDevFallback() {
        Path fallback = Paths.get("/app/flag.txt");
        try {
            if (Files.isRegularFile(fallback)) {
                return Files.readString(fallback, StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            log.warn("读取开发默认 flag.txt 失败（不输出值）");
        }
        return null;
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
