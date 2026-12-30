package com.cnsrange.csrf.service;

import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 管理员口令：应用启动时用 SecureRandom 生成 256 位随机值，仅保存在本进程内存中。
 *
 * <p>口令不来自环境变量、不写入文件、不打印日志、不出现在任何 HTTP 响应或页面中。
 * 唯一使用者是应用内的管理员预览机器人；普通解题者无法通过接口获得或猜测它。</p>
 */
@Service
public class AdminCredentialService {

    private final String password;
    private final byte[] passwordDigest;

    public AdminCredentialService() {
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        this.password = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        this.passwordDigest = sha256(password);
    }

    /** 恒定时间比较（先哈希再比较，避免长度侧信道）。 */
    public boolean matches(String candidate) {
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(passwordDigest, sha256(candidate));
    }

    /**
     * 仅供 {@code AdminPreviewBot} 在浏览器登录表单中填写使用；任何 Controller 都不得调用。
     */
    public String passwordForBrowser() {
        return password;
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
